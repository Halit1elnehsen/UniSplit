-- T18-R01: Monthly house total & current member share in get_household_period_balances
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;
SET LOCAL search_path = public, extensions;
SELECT plan(14);

INSERT INTO auth.users(id, email, raw_user_meta_data, is_anonymous)
SELECT md5('t18r01-user-' || n)::uuid, 't18r01-' || n || '@example.invalid', '{}', false
FROM generate_series(1, 4) n;

CREATE FUNCTION pg_temp.call_as(p_n integer, p_sql text) RETURNS jsonb
LANGUAGE plpgsql AS $$
DECLARE
    result jsonb;
    previous text := current_user;
BEGIN
    PERFORM set_config('request.jwt.claim.sub', md5('t18r01-user-' || p_n)::uuid::text, true);
    PERFORM set_config('request.jwt.claims', jsonb_build_object('sub', md5('t18r01-user-' || p_n)::uuid, 'is_anonymous', false)::text, true);
    PERFORM set_config('role', 'authenticated', true);
    EXECUTE p_sql INTO result;
    PERFORM set_config('role', previous, true);
    RETURN result;
END;
$$;

DO $$
DECLARE
    v_today date := (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date;
    v_year integer := extract(year FROM v_today)::integer;
    v_month integer := extract(month FROM v_today)::integer;
    v_prev_month_date date := (date_trunc('month', v_today) - interval '1 month')::date;
    v_prev_year integer := extract(year FROM v_prev_month_date)::integer;
    v_prev_month integer := extract(month FROM v_prev_month_date)::integer;
    v_house uuid;
    v_m1 uuid;
    v_m2 uuid;
    v_m3 uuid;
    v_cat uuid;
    v_r jsonb;
    v_invite text;
    v_exp_paid uuid;
    v_exp_cancel uuid;
    v_exp_edit uuid;
    v_exp_prior uuid;
    v_settlement uuid;
BEGIN
    SELECT id INTO v_cat FROM public.categories WHERE code = 'groceries' LIMIT 1;

    -- Create household with 3 active members
    v_r := pg_temp.call_as(1, 'SELECT public.create_household(''T18R01 House'', ''t18r01-create-house'')');
    v_house := (v_r->'data'->>'household_id')::uuid;
    v_m1 := (v_r->'data'->>'member_id')::uuid;

    v_r := pg_temp.call_as(1, format(
        'SELECT public.create_invitation(%L::uuid, %L, ''t18r01-inv-1'')',
        v_house, encode(extensions.digest(convert_to('unisplit:invite:v2:T18R01A2', 'UTF8'), 'sha256'), 'hex')
    ));
    v_r := pg_temp.call_as(2, 'SELECT public.join_household(''T18R01A2'', ''t18r01-join-2'')');
    v_m2 := (v_r->'data'->>'member_id')::uuid;

    v_r := pg_temp.call_as(1, format(
        'SELECT public.create_invitation(%L::uuid, %L, ''t18r01-inv-2'')',
        v_house, encode(extensions.digest(convert_to('unisplit:invite:v2:T18R01A3', 'UTF8'), 'sha256'), 'hex')
    ));
    v_r := pg_temp.call_as(3, 'SELECT public.join_household(''T18R01A3'', ''t18r01-join-3'')');
    v_m3 := (v_r->'data'->>'member_id')::uuid;

    -- Save context in temp table for assertions
    CREATE TEMP TABLE t18r01_ctx (
        house_id uuid, m1 uuid, m2 uuid, m3 uuid,
        cur_year int, cur_month int, prev_year int, prev_month int,
        empty_res jsonb,
        after_paid_m1 jsonb, after_paid_m2 jsonb, after_paid_m3 jsonb,
        after_cancel_m1 jsonb,
        after_edit_m1 jsonb, after_edit_m2 jsonb,
        prior_closed_m1 jsonb, cur_after_prior_edit_m1 jsonb,
        foreign_res jsonb
    );

    INSERT INTO t18r01_ctx(house_id, m1, m2, m3, cur_year, cur_month, prev_year, prev_month)
    VALUES (v_house, v_m1, v_m2, v_m3, v_year, v_month, v_prev_year, v_prev_month);

    -- 1. Empty month -> 0 / 0
    UPDATE t18r01_ctx SET empty_res = pg_temp.call_as(
        1, format('SELECT public.get_household_period_balances(%L::uuid, %s, %s)', v_house, v_year, v_month)
    );

    -- 2. Equal split 10001 kurus across 3 members + settle it completely
    v_r := pg_temp.call_as(1, format(
        'SELECT public.create_expense(%L::uuid, %L::uuid, %L::uuid, 10001, %L::date, ''equal'', %L::jsonb, ''Equal Paid'', ''t18r01-exp-paid'')',
        v_house, v_m1, v_cat, v_today, jsonb_build_array(v_m1, v_m2, v_m3)
    ));
    v_exp_paid := (v_r->'data'->>'expense_id')::uuid;

    -- Settle m2 and m3 debts to m1 so v_exp_paid is completely settled
    v_r := pg_temp.call_as(2, format(
        'SELECT public.request_settlement(%L::uuid, %L::uuid, %s, ''pay m2'', ''t18r01-set-m2'')',
        v_house, v_m1,
        (SELECT amount_minor FROM public.expense_splits s JOIN public.expenses e ON e.current_revision_id = s.revision_id WHERE e.id = v_exp_paid AND s.member_id = v_m2)
    ));
    v_settlement := (v_r->'data'->>'settlement_id')::uuid;
    PERFORM pg_temp.call_as(1, format('SELECT public.confirm_settlement(%L::uuid, %L::uuid, ''t18r01-conf-m2'')', v_house, v_settlement));

    v_r := pg_temp.call_as(3, format(
        'SELECT public.request_settlement(%L::uuid, %L::uuid, %s, ''pay m3'', ''t18r01-set-m3'')',
        v_house, v_m1,
        (SELECT amount_minor FROM public.expense_splits s JOIN public.expenses e ON e.current_revision_id = s.revision_id WHERE e.id = v_exp_paid AND s.member_id = v_m3)
    ));
    v_settlement := (v_r->'data'->>'settlement_id')::uuid;
    PERFORM pg_temp.call_as(1, format('SELECT public.confirm_settlement(%L::uuid, %L::uuid, ''t18r01-conf-m3'')', v_house, v_settlement));

    -- Add custom split expense (m1=3000, m2=7000; m3 NOT included)
    PERFORM pg_temp.call_as(2, format(
        'SELECT public.create_expense(%L::uuid, %L::uuid, %L::uuid, 10000, %L::date, ''custom'', %L::jsonb, ''Custom'', ''t18r01-exp-custom'')',
        v_house, v_m2, v_cat, v_today,
        jsonb_build_array(
            jsonb_build_object('member_id', v_m1, 'amount_minor', 3000),
            jsonb_build_object('member_id', v_m2, 'amount_minor', 7000)
        )
    ));

    UPDATE t18r01_ctx SET
        after_paid_m1 = pg_temp.call_as(1, format('SELECT public.get_household_period_balances(%L::uuid, %s, %s)', v_house, v_year, v_month)),
        after_paid_m2 = pg_temp.call_as(2, format('SELECT public.get_household_period_balances(%L::uuid, %s, %s)', v_house, v_year, v_month)),
        after_paid_m3 = pg_temp.call_as(3, format('SELECT public.get_household_period_balances(%L::uuid, %s, %s)', v_house, v_year, v_month));

    -- 3. Create and cancel an expense -> cancelled expense must be excluded
    v_r := pg_temp.call_as(1, format(
        'SELECT public.create_expense(%L::uuid, %L::uuid, %L::uuid, 6000, %L::date, ''equal'', %L::jsonb, ''To Cancel'', ''t18r01-exp-cancel'')',
        v_house, v_m1, v_cat, v_today, jsonb_build_array(v_m1, v_m2)
    ));
    v_exp_cancel := (v_r->'data'->>'expense_id')::uuid;
    PERFORM pg_temp.call_as(1, format(
        'SELECT public.cancel_expense(%L::uuid, %L::uuid, 1, ''mistake'', ''t18r01-do-cancel'')',
        v_house, v_exp_cancel
    ));
    UPDATE t18r01_ctx SET
        after_cancel_m1 = pg_temp.call_as(1, format('SELECT public.get_household_period_balances(%L::uuid, %s, %s)', v_house, v_year, v_month));

    -- 4. Create an unsettled expense (paid by m2, 4000: m1=2000, m2=2000) and edit it to (9000: m1=5000, m2=4000)
    v_r := pg_temp.call_as(2, format(
        'SELECT public.create_expense(%L::uuid, %L::uuid, %L::uuid, 4000, %L::date, ''equal'', %L::jsonb, ''Editable'', ''t18r01-exp-edit'')',
        v_house, v_m2, v_cat, v_today, jsonb_build_array(v_m1, v_m2)
    ));
    v_exp_edit := (v_r->'data'->>'expense_id')::uuid;
    v_r := pg_temp.call_as(2, format(
        'SELECT public.update_expense(%L::uuid, %L::uuid, 1, %L::uuid, %L::uuid, 9000, %L::date, ''custom'', %L::jsonb, ''Edited'', ''fix'', ''t18r01-do-edit'')',
        v_house, v_exp_edit, v_m2, v_cat, v_today,
        jsonb_build_array(
            jsonb_build_object('member_id', v_m1, 'amount_minor', 5000),
            jsonb_build_object('member_id', v_m2, 'amount_minor', 4000)
        )
    ));
    IF (v_r->>'ok') IS DISTINCT FROM 'true' THEN
        RAISE EXCEPTION 'Expected update_expense to succeed, got: %', v_r;
    END IF;
    UPDATE t18r01_ctx SET
        after_edit_m1 = pg_temp.call_as(1, format('SELECT public.get_household_period_balances(%L::uuid, %s, %s)', v_house, v_year, v_month)),
        after_edit_m2 = pg_temp.call_as(2, format('SELECT public.get_household_period_balances(%L::uuid, %s, %s)', v_house, v_year, v_month));

    -- 5. Prior-month unsettled expense (paid by m2) created while prior month is open, then prior month closes,
    --    then edited in current month -> closed prior month stays immutable, delta posts to current month.
    v_r := pg_temp.call_as(2, format(
        'SELECT public.create_expense(%L::uuid, %L::uuid, %L::uuid, 8000, %L::date, ''equal'', %L::jsonb, ''Prior Month'', ''t18r01-exp-prior'')',
        v_house, v_m2, v_cat, v_prev_month_date, jsonb_build_array(v_m1, v_m2)
    ));
    v_exp_prior := (v_r->'data'->>'expense_id')::uuid;
    UPDATE public.report_periods
       SET status = 'closed', closed_at = now()
     WHERE household_id = v_house AND period_year = v_prev_year AND period_month = v_prev_month;

    v_r := pg_temp.call_as(2, format(
        'SELECT public.update_expense(%L::uuid, %L::uuid, 1, %L::uuid, %L::uuid, 10000, %L::date, ''equal'', %L::jsonb, ''Prior Edited'', ''adj'', ''t18r01-do-prior-edit'')',
        v_house, v_exp_prior, v_m2, v_cat, v_prev_month_date, jsonb_build_array(v_m1, v_m2)
    ));
    IF (v_r->>'ok') IS DISTINCT FROM 'true' THEN
        RAISE EXCEPTION 'Expected prior update_expense to succeed, got: %', v_r;
    END IF;

    UPDATE t18r01_ctx SET
        prior_closed_m1 = pg_temp.call_as(1, format('SELECT public.get_household_period_balances(%L::uuid, %s, %s)', v_house, v_prev_year, v_prev_month)),
        cur_after_prior_edit_m1 = pg_temp.call_as(1, format('SELECT public.get_household_period_balances(%L::uuid, %s, %s)', v_house, v_year, v_month)),
        foreign_res = pg_temp.call_as(4, format('SELECT public.get_household_period_balances(%L::uuid, %s, %s)', v_house, v_year, v_month));
END;
$$;

SELECT is((SELECT (empty_res->'data'->>'monthly_house_total_minor')::bigint FROM t18r01_ctx), 0::bigint, 'empty month house total is 0');
SELECT is((SELECT (empty_res->'data'->>'my_share_minor')::bigint FROM t18r01_ctx), 0::bigint, 'empty month my share is 0');

SELECT is((SELECT (after_paid_m1->'data'->>'monthly_house_total_minor')::bigint FROM t18r01_ctx), 20001::bigint, 'paid + active expenses included in monthly house total');
SELECT is(
    (SELECT (after_paid_m1->'data'->>'my_share_minor')::bigint
          + (after_paid_m2->'data'->>'my_share_minor')::bigint
          + (after_paid_m3->'data'->>'my_share_minor')::bigint FROM t18r01_ctx),
    20001::bigint,
    'sum of member shares equals monthly house total including kurus remainder'
);
SELECT ok(
    (SELECT (after_paid_m3->'data'->>'my_share_minor')::bigint IN (3333, 3334) FROM t18r01_ctx),
    'non-participant gets 0 from custom split and exact share from paid equal split'
);

SELECT is((SELECT (after_cancel_m1->'data'->>'monthly_house_total_minor')::bigint FROM t18r01_ctx), 20001::bigint, 'cancelled expense excluded from monthly house total');
SELECT is(
    (SELECT (after_cancel_m1->'data'->>'my_share_minor')::bigint FROM t18r01_ctx),
    (SELECT (after_paid_m1->'data'->>'my_share_minor')::bigint FROM t18r01_ctx),
    'cancelled expense excluded from my share'
);

SELECT is((SELECT (after_edit_m1->'data'->>'monthly_house_total_minor')::bigint FROM t18r01_ctx), 29001::bigint, 'edited expense updates monthly house total without double counting');
SELECT is(
    (SELECT (after_edit_m1->'data'->>'my_share_minor')::bigint - (after_paid_m1->'data'->>'my_share_minor')::bigint FROM t18r01_ctx),
    5000::bigint,
    'edited expense reflects updated custom share for member 1'
);
SELECT is(
    (SELECT (after_edit_m2->'data'->>'my_share_minor')::bigint - (after_paid_m2->'data'->>'my_share_minor')::bigint FROM t18r01_ctx),
    4000::bigint,
    'edited expense reflects updated custom share for member 2'
);

SELECT is((SELECT (prior_closed_m1->'data'->>'monthly_house_total_minor')::bigint FROM t18r01_ctx), 8000::bigint, 'closed prior month house total stays immutable');
SELECT is((SELECT (prior_closed_m1->'data'->>'my_share_minor')::bigint FROM t18r01_ctx), 4000::bigint, 'closed prior month my share stays immutable');
SELECT is((SELECT (cur_after_prior_edit_m1->'data'->>'monthly_house_total_minor')::bigint FROM t18r01_ctx), 31001::bigint, 'prior month edit delta (+2000) posts to current open month');
SELECT is((SELECT foreign_res->>'code' FROM t18r01_ctx), 'FORBIDDEN', 'foreign user denied period totals');

SELECT * FROM finish();
ROLLBACK;
