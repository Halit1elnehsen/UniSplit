-- T18: Block editing completely settled (paid) expenses at the database layer.
-- Unsettled expenses retain full edit capability.
-- Preserves all T02/T03/T08/T13 invariants:
--   * 18 public tables, 8 unisplit_security SECURITY DEFINER helpers.
--   * Exact 12-argument public.update_expense signature and authenticated-only EXECUTE grant.

CREATE OR REPLACE FUNCTION public.update_expense(
    p_household_id uuid,
    p_expense_id uuid,
    p_expected_version integer,
    p_payer_member_id uuid,
    p_category_id uuid,
    p_amount_minor bigint,
    p_expense_date date,
    p_split_mode text,
    p_splits jsonb,
    p_description text,
    p_reason text,
    p_idempotency_key text
)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_actor_member uuid;
    v_mode text := lower(trim(coalesce(p_split_mode, '')));
    v_desc text := trim(coalesce(p_description, ''));
    v_reason text := trim(coalesce(p_reason, ''));
    v_today_istanbul date := (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date;
    v_member_ids uuid[] := ARRAY[]::uuid[];
    v_split_amounts bigint[] := ARRAY[]::bigint[];
    v_elem jsonb;
    v_mid uuid;
    v_amt_text text;
    v_amt bigint;
    v_idx integer;
    v_count integer;
    v_base bigint;
    v_rem bigint;
    v_sum bigint := 0;
    v_norm_splits jsonb;
    v_hash text;
    v_replay jsonb;
    v_created_by uuid;
    v_curr_rev_id uuid;
    v_curr_version integer;
    v_curr_status text;
    v_curr_amount bigint;
    v_new_rev_id uuid;
    v_year smallint;
    v_month smallint;
    v_period_id uuid;
    v_period_status text;
    v_response jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_household_id IS NULL
       OR p_expense_id IS NULL
       OR p_expected_version IS NULL OR p_expected_version < 1
       OR p_payer_member_id IS NULL
       OR p_category_id IS NULL
       OR p_amount_minor IS NULL OR p_amount_minor NOT BETWEEN 1 AND 10000000
       OR p_expense_date IS NULL
       OR p_expense_date > v_today_istanbul
       OR extract(year FROM p_expense_date)::integer NOT BETWEEN 2020 AND 2100
       OR v_mode NOT IN ('equal', 'custom')
       OR p_splits IS NULL OR jsonb_typeof(p_splits) <> 'array'
       OR jsonb_array_length(p_splits) NOT BETWEEN 1 AND 20
       OR length(v_desc) > 500
       OR length(v_reason) NOT BETWEEN 1 AND 500
       OR NOT unisplit_security.valid_household_key(p_idempotency_key) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.categories WHERE id = p_category_id) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    IF v_mode = 'equal' THEN
        FOR v_elem IN SELECT value FROM jsonb_array_elements(p_splits) LOOP
            IF jsonb_typeof(v_elem) <> 'string' THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END IF;
            BEGIN
                v_mid := (v_elem #>> '{}')::uuid;
            EXCEPTION WHEN invalid_text_representation THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END;
            IF v_mid = ANY(v_member_ids) THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END IF;
            v_member_ids := array_append(v_member_ids, v_mid);
        END LOOP;
        SELECT array_agg(m ORDER BY m ASC) INTO v_member_ids FROM unnest(v_member_ids) AS m;
        v_count := array_length(v_member_ids, 1);
        v_base := p_amount_minor / v_count;
        v_rem := p_amount_minor % v_count;
        FOR v_idx IN 1..v_count LOOP
            v_split_amounts := array_append(v_split_amounts, v_base + CASE WHEN v_idx <= v_rem THEN 1 ELSE 0 END);
        END LOOP;
    ELSE
        FOR v_elem IN SELECT value FROM jsonb_array_elements(p_splits) LOOP
            IF jsonb_typeof(v_elem) <> 'object'
               OR NOT (v_elem ? 'member_id') OR NOT (v_elem ? 'amount_minor')
               OR jsonb_typeof(v_elem -> 'member_id') <> 'string'
               OR jsonb_typeof(v_elem -> 'amount_minor') <> 'number' THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END IF;
            BEGIN
                v_mid := (v_elem ->> 'member_id')::uuid;
            EXCEPTION WHEN invalid_text_representation THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END;
            v_amt_text := v_elem ->> 'amount_minor';
            IF v_amt_text !~ '^[0-9]+$' THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END IF;
            BEGIN
                v_amt := v_amt_text::bigint;
            EXCEPTION WHEN numeric_value_out_of_range THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END;
            IF v_amt NOT BETWEEN 0 AND 10000000 OR v_mid = ANY(v_member_ids) THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END IF;
            v_member_ids := array_append(v_member_ids, v_mid);
            v_split_amounts := array_append(v_split_amounts, v_amt);
        END LOOP;
        SELECT array_agg(s.mid ORDER BY s.mid ASC), array_agg(s.amt ORDER BY s.mid ASC)
          INTO v_member_ids, v_split_amounts
          FROM unnest(v_member_ids, v_split_amounts) AS s(mid, amt);
        v_count := array_length(v_member_ids, 1);
        FOR v_idx IN 1..v_count LOOP
            BEGIN
                v_sum := v_sum + v_split_amounts[v_idx];
            EXCEPTION WHEN numeric_value_out_of_range THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END;
        END LOOP;
        IF v_sum <> p_amount_minor THEN
            RETURN unisplit_security.household_error('INVALID_INPUT');
        END IF;
    END IF;

    SELECT jsonb_agg(jsonb_build_object('member_id', s.mid, 'amount_minor', s.amt) ORDER BY s.mid ASC)
      INTO v_norm_splits
      FROM unnest(v_member_ids, v_split_amounts) AS s(mid, amt);

    PERFORM unisplit_security.lock_household_actor(v_user);
    v_actor_member := unisplit_security.active_household_member(p_household_id, v_user);
    IF v_actor_member IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF NOT unisplit_security.lock_household(p_household_id) THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    v_actor_member := unisplit_security.active_household_member(p_household_id, v_user);
    IF v_actor_member IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    v_hash := unisplit_security.household_hash(
        jsonb_build_object(
            'household_id', p_household_id, 'expense_id', p_expense_id,
            'expected_version', p_expected_version, 'payer_member_id', p_payer_member_id,
            'category_id', p_category_id, 'amount_minor', p_amount_minor,
            'expense_date', p_expense_date, 'split_mode', v_mode,
            'splits', v_norm_splits, 'description', v_desc, 'reason', v_reason
        )
    );
    v_replay := unisplit_security.household_replay(v_user, 'update_expense', p_idempotency_key, v_hash);
    IF v_replay IS NOT NULL THEN
        RETURN v_replay;
    END IF;

    SELECT e.created_by_member_id, e.current_revision_id, r.version, r.status, r.amount_minor
      INTO v_created_by, v_curr_rev_id, v_curr_version, v_curr_status, v_curr_amount
      FROM public.expenses e
      JOIN public.expense_revisions r ON r.id = e.current_revision_id
     WHERE e.id = p_expense_id
       AND e.household_id = p_household_id
       FOR UPDATE OF e;

    IF NOT FOUND THEN
        RETURN unisplit_security.household_error('NOT_FOUND');
    END IF;
    IF v_created_by <> v_actor_member THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF v_curr_status <> 'active' THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;
    IF v_curr_version <> p_expected_version THEN
        RETURN unisplit_security.household_error('VERSION_CONFLICT');
    END IF;

    -- T18: Completely settled (paid) expenses are immutable and cannot be edited.
    IF EXISTS (
        SELECT 1
          FROM unisplit_security.expense_settlement_status(p_household_id) ss
         WHERE ss.expense_id = p_expense_id
           AND ss.is_settled = true
    ) THEN
        RETURN unisplit_security.household_error('EXPENSE_ALREADY_SETTLED');
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.household_members WHERE household_id = p_household_id AND id = p_payer_member_id AND left_at IS NULL)
       OR (SELECT count(*) FROM public.household_members WHERE household_id = p_household_id AND id = ANY(v_member_ids) AND left_at IS NULL) <> v_count THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    -- Adjustment posts into the current Europe/Istanbul open month (closed periods stay immutable).
    v_year := extract(year FROM v_today_istanbul)::smallint;
    v_month := extract(month FROM v_today_istanbul)::smallint;

    BEGIN
        INSERT INTO public.report_periods (household_id, period_year, period_month, status)
        VALUES (p_household_id, v_year, v_month, 'open')
        ON CONFLICT (household_id, period_year, period_month) DO NOTHING;

        SELECT id, status INTO v_period_id, v_period_status
          FROM public.report_periods
         WHERE household_id = p_household_id AND period_year = v_year AND period_month = v_month
           FOR UPDATE;

        IF v_period_status <> 'open' THEN
            RETURN unisplit_security.household_error('PERIOD_CLOSED');
        END IF;

        INSERT INTO public.expense_revisions (
            household_id, expense_id, version, payer_member_id, amount_minor, category_id,
            expense_date, description, reason, changed_by_member_id, status
        )
        VALUES (
            p_household_id, p_expense_id, v_curr_version + 1, p_payer_member_id, p_amount_minor, p_category_id,
            p_expense_date, v_desc, v_reason, v_actor_member, 'active'
        )
        RETURNING id INTO v_new_rev_id;

        UPDATE public.expenses SET current_revision_id = v_new_rev_id WHERE id = p_expense_id;

        INSERT INTO public.expense_splits (household_id, revision_id, member_id, amount_minor)
        SELECT p_household_id, v_new_rev_id, s.mid, s.amt
          FROM unnest(v_member_ids, v_split_amounts) AS s(mid, amt);

        INSERT INTO public.expense_period_postings (
            household_id, period_id, expense_id, revision_id, previous_revision_id,
            posting_type, delta_amount_minor
        )
        VALUES (
            p_household_id, v_period_id, p_expense_id, v_new_rev_id, v_curr_rev_id,
            'adjustment', p_amount_minor - v_curr_amount
        );

        -- Reject and roll back if this edit invalidates any pending settlement reservation.
        PERFORM unisplit_security.verify_household_reservations(p_household_id);
    EXCEPTION WHEN check_violation THEN
        RETURN unisplit_security.household_error('PENDING_CONFLICT');
    END;

    INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id, details)
    VALUES (
        p_household_id, v_actor_member, 'expense_updated', p_expense_id,
        jsonb_build_object('revision_id', v_new_rev_id, 'version', v_curr_version + 1, 'amount_minor', p_amount_minor)
    );

    v_response := jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'expense_id', p_expense_id,
            'revision_id', v_new_rev_id,
            'version', v_curr_version + 1,
            'period_id', v_period_id,
            'amount_minor', p_amount_minor,
            'splits', v_norm_splits
        )
    );
    RETURN unisplit_security.household_save(v_user, 'update_expense', p_idempotency_key, v_hash, v_response);
END;
$$;

ALTER FUNCTION public.update_expense(uuid, uuid, integer, uuid, uuid, bigint, date, text, jsonb, text, text, text) OWNER TO postgres;
REVOKE ALL ON FUNCTION public.update_expense(uuid, uuid, integer, uuid, uuid, bigint, date, text, jsonb, text, text, text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.update_expense(uuid, uuid, integer, uuid, uuid, bigint, date, text, jsonb, text, text, text) TO authenticated;
