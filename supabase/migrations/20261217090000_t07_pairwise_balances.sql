-- T07: read-only financial calculations. No payment or membership write endpoints.
-- Positive signed amounts mean low_member_id owes high_member_id.
CREATE FUNCTION unisplit_security.revision_balance_effects(p_house uuid, p_revision uuid)
RETURNS TABLE(low_member_id uuid, high_member_id uuid, signed_minor numeric)
LANGUAGE sql STABLE SET search_path = '' AS $$
 SELECT least(s.member_id,r.payer_member_id), greatest(s.member_id,r.payer_member_id),
        CASE WHEN s.member_id < r.payer_member_id THEN s.amount_minor::numeric ELSE -s.amount_minor::numeric END
 FROM public.expense_revisions r
 JOIN public.expense_splits s ON s.household_id=r.household_id AND s.revision_id=r.id
 WHERE r.household_id=p_house AND r.id=p_revision AND r.status='active'
   AND s.member_id<>r.payer_member_id AND s.amount_minor<>0
$$;

-- Settlements affect the ledger at confirmation; reversals at their own creation.
CREATE FUNCTION unisplit_security.settlement_balance_effects(p_house uuid)
RETURNS TABLE(effective_month date, low_member_id uuid, high_member_id uuid, signed_minor numeric)
LANGUAGE sql STABLE SET search_path = '' AS $$
 SELECT date_trunc('month',s.resolved_at AT TIME ZONE 'Europe/Istanbul')::date,
        least(s.payer_member_id,s.receiver_member_id), greatest(s.payer_member_id,s.receiver_member_id),
        CASE WHEN s.payer_member_id<s.receiver_member_id THEN -s.amount_minor::numeric ELSE s.amount_minor::numeric END
 FROM public.settlements s WHERE s.household_id=p_house AND s.status='confirmed'
 UNION ALL
 SELECT date_trunc('month',v.created_at AT TIME ZONE 'Europe/Istanbul')::date,
        least(s.payer_member_id,s.receiver_member_id), greatest(s.payer_member_id,s.receiver_member_id),
        CASE WHEN s.payer_member_id<s.receiver_member_id THEN v.amount_minor::numeric ELSE -v.amount_minor::numeric END
 FROM public.settlement_reversals v
 JOIN public.settlements s ON s.household_id=v.household_id AND s.id=v.original_settlement_id
 WHERE v.household_id=p_house AND s.status='confirmed'
$$;

CREATE FUNCTION unisplit_security.pairwise_balances(p_house uuid)
RETURNS TABLE(low_member_id uuid, high_member_id uuid, signed_minor bigint)
LANGUAGE sql STABLE SET search_path = '' AS $$
 WITH effects AS (
  SELECT x.* FROM public.expenses e
  CROSS JOIN LATERAL unisplit_security.revision_balance_effects(e.household_id,e.current_revision_id) x
  WHERE e.household_id=p_house
  UNION ALL
  SELECT s.low_member_id,s.high_member_id,s.signed_minor
  FROM unisplit_security.settlement_balance_effects(p_house) s
 )
 SELECT low_member_id,high_member_id,sum(signed_minor)::bigint
 FROM effects GROUP BY low_member_id,high_member_id HAVING sum(signed_minor)<>0
$$;

CREATE FUNCTION unisplit_security.directed_balance(p_house uuid,p_debtor uuid,p_creditor uuid)
RETURNS TABLE(signed_minor bigint)
LANGUAGE sql STABLE SET search_path = '' AS $$
 SELECT coalesce((SELECT CASE WHEN p_debtor<p_creditor THEN b.signed_minor::numeric ELSE -b.signed_minor::numeric END
  FROM unisplit_security.pairwise_balances(p_house) b
  WHERE b.low_member_id=least(p_debtor,p_creditor) AND b.high_member_id=greatest(p_debtor,p_creditor)
    AND p_debtor<>p_creditor),0)::bigint
$$;

CREATE FUNCTION unisplit_security.member_balances(p_house uuid)
RETURNS TABLE(member_id uuid,net_receivable_minor bigint)
LANGUAGE sql STABLE SET search_path = '' AS $$
 WITH pairs AS MATERIALIZED (SELECT * FROM unisplit_security.pairwise_balances(p_house)),
 ids AS (
  SELECT m.id FROM public.household_members m WHERE m.household_id=p_house AND m.left_at IS NULL
  UNION SELECT low_member_id FROM pairs UNION SELECT high_member_id FROM pairs
 ), effects AS (
  SELECT low_member_id AS id,-signed_minor::numeric AS amount FROM pairs
  UNION ALL SELECT high_member_id,signed_minor::numeric FROM pairs
 )
 SELECT ids.id,coalesce(sum(e.amount),0)::bigint FROM ids LEFT JOIN effects e ON e.id=ids.id GROUP BY ids.id
$$;

-- Internal gates for T08 and subsequent membership work. Call under the shared
-- household lock after rechecking authorization. No client EXECUTE is granted.
CREATE FUNCTION unisplit_security.payment_capacity(p_house uuid,p_debtor uuid,p_creditor uuid)
RETURNS TABLE(available_minor bigint)
LANGUAGE plpgsql STABLE SET search_path = '' AS $$
DECLARE debt numeric; reserved numeric;
BEGIN
 IF p_debtor IS NULL OR p_creditor IS NULL OR p_debtor=p_creditor THEN
  RAISE EXCEPTION 'Invalid balance pair' USING ERRCODE='22023';
 END IF;
 SELECT signed_minor INTO debt FROM unisplit_security.directed_balance(p_house,p_debtor,p_creditor);
 SELECT coalesce(sum(s.amount_minor::numeric),0) INTO reserved FROM public.settlements s
 WHERE s.household_id=p_house AND s.payer_member_id=p_debtor AND s.receiver_member_id=p_creditor AND s.status='pending';
 IF reserved>greatest(debt,0) THEN RAISE EXCEPTION 'Invalid reservation balance' USING ERRCODE='23514'; END IF;
 RETURN QUERY SELECT (greatest(debt,0)-reserved)::bigint;
END;
$$;

CREATE FUNCTION unisplit_security.member_departure_check(p_house uuid,p_member uuid)
RETURNS TABLE(can_leave boolean)
LANGUAGE sql STABLE SET search_path = '' AS $$
 SELECT EXISTS(SELECT 1 FROM public.household_members m WHERE m.household_id=p_house AND m.id=p_member
               AND m.left_at IS NULL AND m.role<>'owner')
 AND NOT EXISTS(SELECT 1 FROM unisplit_security.pairwise_balances(p_house) b
                WHERE p_member IN (b.low_member_id,b.high_member_id))
 AND NOT EXISTS(SELECT 1 FROM public.settlements s WHERE s.household_id=p_house AND s.status='pending'
                AND p_member IN (s.payer_member_id,s.receiver_member_id))
$$;

-- Posting periods, rather than expense dates, place adjustments in the current
-- month. A revision can change pair effects even when its amount delta is zero.
CREATE FUNCTION unisplit_security.period_pairwise_balances(p_house uuid,p_month date)
RETURNS TABLE(low_member_id uuid,high_member_id uuid,opening_minor bigint,movement_minor bigint,closing_minor bigint)
LANGUAGE sql STABLE SET search_path = '' AS $$
 WITH effects AS (
  SELECT make_date(r.period_year,r.period_month,1) AS month, x.low_member_id,x.high_member_id,x.signed_minor
  FROM public.expense_period_postings p
  JOIN public.report_periods r ON r.household_id=p.household_id AND r.id=p.period_id
  CROSS JOIN LATERAL (
   SELECT * FROM unisplit_security.revision_balance_effects(p.household_id,p.revision_id)
   UNION ALL
   SELECT old.low_member_id,old.high_member_id,-old.signed_minor
   FROM unisplit_security.revision_balance_effects(p.household_id,p.previous_revision_id) old
  ) x
  WHERE p.household_id=p_house AND make_date(r.period_year,r.period_month,1)<=p_month
  UNION ALL
  SELECT s.effective_month,s.low_member_id,s.high_member_id,s.signed_minor
  FROM unisplit_security.settlement_balance_effects(p_house) s WHERE s.effective_month<=p_month
 )
 SELECT low_member_id,high_member_id,
  coalesce(sum(signed_minor) FILTER (WHERE month<p_month),0)::bigint,
  coalesce(sum(signed_minor) FILTER (WHERE month=p_month),0)::bigint,
  sum(signed_minor)::bigint
 FROM effects GROUP BY low_member_id,high_member_id
 HAVING coalesce(sum(signed_minor) FILTER (WHERE month<p_month),0)<>0
     OR coalesce(sum(signed_minor) FILTER (WHERE month=p_month),0)<>0
$$;

CREATE FUNCTION public.get_household_balances(p_household_id uuid) RETURNS jsonb
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = '' AS $$
DECLARE v_user uuid:=unisplit_security.household_actor(); v_pairs jsonb; v_members jsonb;
BEGIN
 IF v_user IS NULL THEN RETURN unisplit_security.household_error('AUTH_REQUIRED'); END IF;
 IF p_household_id IS NULL OR unisplit_security.active_household_member(p_household_id,v_user) IS NULL THEN
  RETURN unisplit_security.household_error('FORBIDDEN');
 END IF;
 SELECT coalesce(jsonb_agg(jsonb_build_object(
  'debtor_member_id',CASE WHEN b.signed_minor>0 THEN b.low_member_id ELSE b.high_member_id END,
  'creditor_member_id',CASE WHEN b.signed_minor>0 THEN b.high_member_id ELSE b.low_member_id END,
  'amount_minor',abs(b.signed_minor::numeric)::bigint) ORDER BY b.low_member_id,b.high_member_id),'[]'::jsonb)
 INTO v_pairs FROM unisplit_security.pairwise_balances(p_household_id) b;
 SELECT coalesce(jsonb_agg(jsonb_build_object('member_id',m.member_id,'net_receivable_minor',m.net_receivable_minor)
  ORDER BY m.member_id),'[]'::jsonb)
 INTO v_members FROM unisplit_security.member_balances(p_household_id) m;
 RETURN jsonb_build_object('ok',true,'data',jsonb_build_object('household_id',p_household_id,'pairs',v_pairs,'members',v_members));
END;
$$;

CREATE FUNCTION public.get_household_period_balances(p_household_id uuid,p_year integer,p_month integer) RETURNS jsonb
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = '' AS $$
DECLARE v_user uuid:=unisplit_security.household_actor(); v_pairs jsonb; v_members jsonb;
BEGIN
 IF v_user IS NULL THEN RETURN unisplit_security.household_error('AUTH_REQUIRED'); END IF;
 IF p_household_id IS NULL OR unisplit_security.active_household_member(p_household_id,v_user) IS NULL THEN
  RETURN unisplit_security.household_error('FORBIDDEN');
 END IF;
 IF p_year IS NULL OR p_month IS NULL OR p_year NOT BETWEEN 2020 AND 2100 OR p_month NOT BETWEEN 1 AND 12 THEN
  RETURN unisplit_security.household_error('INVALID_INPUT');
 END IF;
 WITH pairs AS MATERIALIZED (SELECT * FROM unisplit_security.period_pairwise_balances(p_household_id,make_date(p_year,p_month,1))),
 ids AS (
  SELECT m.id FROM public.household_members m WHERE m.household_id=p_household_id AND m.left_at IS NULL
  UNION SELECT low_member_id FROM pairs UNION SELECT high_member_id FROM pairs
 ), effects AS (
  SELECT low_member_id AS id,-opening_minor::numeric AS o,-movement_minor::numeric AS m,-closing_minor::numeric AS c FROM pairs
  UNION ALL SELECT high_member_id,opening_minor::numeric,movement_minor::numeric,closing_minor::numeric FROM pairs
 ), nets AS (
  SELECT ids.id,coalesce(sum(e.o),0)::bigint AS o,coalesce(sum(e.m),0)::bigint AS m,coalesce(sum(e.c),0)::bigint AS c
  FROM ids LEFT JOIN effects e ON e.id=ids.id GROUP BY ids.id
 )
 SELECT (SELECT coalesce(jsonb_agg(to_jsonb(p) ORDER BY p.low_member_id,p.high_member_id),'[]'::jsonb) FROM pairs p),
        (SELECT coalesce(jsonb_agg(jsonb_build_object('member_id',id,'opening_net_minor',o,'movement_net_minor',m,'closing_net_minor',c)
         ORDER BY id),'[]'::jsonb) FROM nets)
 INTO v_pairs,v_members;
 RETURN jsonb_build_object('ok',true,'data',jsonb_build_object('household_id',p_household_id,'year',p_year,
  'month',p_month,'pairs',v_pairs,'members',v_members));
END;
$$;

ALTER FUNCTION public.get_household_balances(uuid) OWNER TO postgres;
ALTER FUNCTION public.get_household_period_balances(uuid,integer,integer) OWNER TO postgres;
REVOKE ALL ON FUNCTION unisplit_security.revision_balance_effects(uuid,uuid),
 unisplit_security.settlement_balance_effects(uuid),unisplit_security.pairwise_balances(uuid),
 unisplit_security.directed_balance(uuid,uuid,uuid),unisplit_security.member_balances(uuid),
 unisplit_security.payment_capacity(uuid,uuid,uuid),unisplit_security.member_departure_check(uuid,uuid),
 unisplit_security.period_pairwise_balances(uuid,date) FROM PUBLIC,anon,authenticated;
REVOKE ALL ON FUNCTION public.get_household_balances(uuid),
 public.get_household_period_balances(uuid,integer,integer) FROM PUBLIC,anon,authenticated;
GRANT EXECUTE ON FUNCTION public.get_household_balances(uuid),
 public.get_household_period_balances(uuid,integer,integer) TO authenticated;
