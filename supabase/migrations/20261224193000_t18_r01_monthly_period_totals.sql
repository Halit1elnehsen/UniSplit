-- ============================================================================
-- T18-R01: Monthly house total & current member's share in period balances
-- ============================================================================
-- Rules preserved:
--   - Exact integer kurus (bigint); no floating point.
--   - Monthly boundaries follow Europe/Istanbul report_periods (expense_period_postings).
--   - Paid (settled) expenses remain included (active revisions in period postings).
--   - Cancelled expenses are excluded (initial + cancellation delta cancel out).
--   - Closed periods remain immutable; adjustments to prior-month expenses post
--     their exact amount and per-member share delta into the current open month.
--   - Months with no expenses return 0 for both monthly_house_total_minor and my_share_minor.
--   - Same 3-argument signature, OWNER TO postgres, authenticated-only EXECUTE.

CREATE OR REPLACE FUNCTION public.get_household_period_balances(
    p_household_id uuid,
    p_year integer,
    p_month integer
)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_actor_member uuid;
    v_pairs jsonb;
    v_members jsonb;
    v_monthly_house_total bigint := 0;
    v_my_share bigint := 0;
BEGIN
    IF v_user IS NULL THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_household_id IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    v_actor_member := unisplit_security.active_household_member(p_household_id, v_user);
    IF v_actor_member IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF p_year IS NULL OR p_month IS NULL OR p_year NOT BETWEEN 2020 AND 2100 OR p_month NOT BETWEEN 1 AND 12 THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    WITH pairs AS MATERIALIZED (
        SELECT * FROM unisplit_security.period_pairwise_balances(p_household_id, make_date(p_year, p_month, 1))
    ),
    ids AS (
        SELECT m.id FROM public.household_members m WHERE m.household_id = p_household_id AND m.left_at IS NULL
        UNION SELECT low_member_id FROM pairs
        UNION SELECT high_member_id FROM pairs
    ),
    effects AS (
        SELECT low_member_id AS id, -opening_minor::numeric AS o, -movement_minor::numeric AS m, -closing_minor::numeric AS c FROM pairs
        UNION ALL
        SELECT high_member_id, opening_minor::numeric, movement_minor::numeric, closing_minor::numeric FROM pairs
    ),
    nets AS (
        SELECT ids.id,
               coalesce(sum(e.o), 0)::bigint AS o,
               coalesce(sum(e.m), 0)::bigint AS m,
               coalesce(sum(e.c), 0)::bigint AS c
          FROM ids
          LEFT JOIN effects e ON e.id = ids.id
         GROUP BY ids.id
    )
    SELECT (SELECT coalesce(jsonb_agg(to_jsonb(p) ORDER BY p.low_member_id, p.high_member_id), '[]'::jsonb) FROM pairs p),
           (SELECT coalesce(jsonb_agg(jsonb_build_object(
               'member_id', id,
               'opening_net_minor', o,
               'movement_net_minor', m,
               'closing_net_minor', c
           ) ORDER BY id), '[]'::jsonb) FROM nets)
      INTO v_pairs, v_members;

    SELECT coalesce(sum(p.delta_amount_minor::numeric), 0)::bigint,
           coalesce(
               sum(
                   coalesce(cur_s.amount_minor::numeric, 0)
                   - coalesce(prev_s.amount_minor::numeric, 0)
               ),
               0
           )::bigint
      INTO v_monthly_house_total, v_my_share
      FROM public.expense_period_postings p
      JOIN public.report_periods rp
        ON rp.household_id = p.household_id
       AND rp.id = p.period_id
      JOIN public.expense_revisions cur_r
        ON cur_r.household_id = p.household_id
       AND cur_r.id = p.revision_id
      LEFT JOIN public.expense_splits cur_s
        ON cur_s.household_id = p.household_id
       AND cur_s.revision_id = p.revision_id
       AND cur_s.member_id = v_actor_member
       AND cur_r.status = 'active'
      LEFT JOIN public.expense_revisions prev_r
        ON prev_r.household_id = p.household_id
       AND prev_r.id = p.previous_revision_id
      LEFT JOIN public.expense_splits prev_s
        ON prev_s.household_id = p.household_id
       AND prev_s.revision_id = p.previous_revision_id
       AND prev_s.member_id = v_actor_member
       AND prev_r.status = 'active'
     WHERE p.household_id = p_household_id
       AND rp.period_year = p_year
       AND rp.period_month = p_month;

    RETURN jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'household_id', p_household_id,
            'year', p_year,
            'month', p_month,
            'monthly_house_total_minor', v_monthly_house_total,
            'my_share_minor', v_my_share,
            'pairs', v_pairs,
            'members', v_members
        )
    );
END;
$$;

ALTER FUNCTION public.get_household_period_balances(uuid, integer, integer) OWNER TO postgres;
REVOKE ALL ON FUNCTION public.get_household_period_balances(uuid, integer, integer) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.get_household_period_balances(uuid, integer, integer) TO authenticated;
