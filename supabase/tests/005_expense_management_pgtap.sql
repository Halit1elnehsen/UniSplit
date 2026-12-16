BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;
SET LOCAL search_path = public, extensions;
SELECT plan(20);

-- Synthetic fixtures: 4 users (u1 owner, u2 member, u3 member in House A; u4 owner in House B; u5 departed from House A)
INSERT INTO auth.users (id, instance_id, aud, role, email, encrypted_password, created_at, updated_at)
SELECT md5('t06-u' || n)::uuid, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated',
       't06-u' || n || '@example.invalid', 'not_a_real_hash', now(), now()
FROM generate_series(1, 5) n;

INSERT INTO public.households (id, name, created_by) VALUES
    (md5('t06-h1')::uuid, 'T06 House A', md5('t06-u1')::uuid),
    (md5('t06-h2')::uuid, 'T06 House B', md5('t06-u4')::uuid);

INSERT INTO public.household_members (id, household_id, user_id, role, joined_at, left_at) VALUES
    ('10000000-0000-4000-8000-000000000001'::uuid, md5('t06-h1')::uuid, md5('t06-u1')::uuid, 'owner', '2026-01-01', NULL),
    ('10000000-0000-4000-8000-000000000002'::uuid, md5('t06-h1')::uuid, md5('t06-u2')::uuid, 'member', '2026-01-01', NULL),
    ('10000000-0000-4000-8000-000000000003'::uuid, md5('t06-h1')::uuid, md5('t06-u3')::uuid, 'member', '2026-01-01', NULL),
    ('20000000-0000-4000-8000-000000000001'::uuid, md5('t06-h2')::uuid, md5('t06-u4')::uuid, 'owner', '2026-01-01', NULL),
    ('10000000-0000-4000-8000-000000000005'::uuid, md5('t06-h1')::uuid, md5('t06-u5')::uuid, 'member', '2026-01-01', '2026-02-01');

-- Pre-create one closed past period (2025-11) for House A
INSERT INTO public.report_periods (household_id, period_year, period_month, status, closed_at)
VALUES (md5('t06-h1')::uuid, 2025, 11, 'closed', now());

CREATE FUNCTION pg_temp.call_as(p_user integer, p_sql text, p_anon boolean DEFAULT false)
RETURNS jsonb LANGUAGE plpgsql AS $$
DECLARE
    v_res jsonb;
    v_prev text := current_user;
BEGIN
    PERFORM set_config('request.jwt.claim.sub', coalesce(md5('t06-u' || p_user)::uuid::text, ''), true);
    PERFORM set_config('request.jwt.claims', jsonb_build_object(
        'sub', md5('t06-u' || p_user)::uuid,
        'role', 'authenticated',
        'is_anonymous', p_anon
    )::text, true);
    PERFORM set_config('role', 'authenticated', true);
    EXECUTE p_sql INTO v_res;
    PERFORM set_config('role', v_prev, true);
    RETURN v_res;
END;
$$;

-- E01: T06 RPC security attributes (SECURITY DEFINER, postgres owner, search_path="", authenticated only)
SELECT ok(
    (SELECT count(*) = 4
       FROM pg_proc p
       JOIN pg_namespace n ON n.oid = p.pronamespace
      WHERE n.nspname = 'public'
        AND p.proname IN ('list_categories', 'create_expense', 'list_household_expenses', 'get_expense_revisions')
        AND p.prosecdef = true
        AND p.proowner = 'postgres'::regrole
        AND coalesce(p.proconfig @> ARRAY['search_path=""'], false)
        AND has_function_privilege('authenticated', p.oid, 'EXECUTE')
        AND NOT has_function_privilege('anon', p.oid, 'EXECUTE')
        AND NOT has_function_privilege('public', p.oid, 'EXECUTE')),
    'E01 T06 RPCs are hardened SECURITY DEFINER and authenticated-only'
);

-- E02: update_expense and cancel_expense deny anon (opened to authenticated in T08)
SELECT ok(
    NOT EXISTS (
        SELECT 1
          FROM pg_proc p
          JOIN pg_namespace n ON n.oid = p.pronamespace
         WHERE n.nspname = 'public'
           AND p.proname IN ('update_expense', 'cancel_expense')
           AND (has_function_privilege('anon', p.oid, 'EXECUTE')
                OR has_function_privilege('public', p.oid, 'EXECUTE'))
    ),
    'E02 update_expense and cancel_expense remain denied to anon and PUBLIC'
);

-- E03: list_categories returns 6 localized categories for tr/ar/en and rejects bad locale
SELECT ok(
    (pg_temp.call_as(1, $$SELECT public.list_categories('tr')$$) ->> 'ok') = 'true'
    AND jsonb_array_length(pg_temp.call_as(1, $$SELECT public.list_categories('ar')$$) #> '{data,categories}') = 6
    AND jsonb_array_length(pg_temp.call_as(1, $$SELECT public.list_categories('en')$$) #> '{data,categories}') = 6
    AND (pg_temp.call_as(1, $$SELECT public.list_categories('de')$$) ->> 'code') = 'INVALID_INPUT',
    'E03 list_categories supports tr/ar/en and rejects invalid locale'
);

-- E04: Equal split with remainder (100 / 3 = 34, 33, 33 in ascending member_id UUID order)
SELECT ok(
    (
        WITH res AS (
            SELECT pg_temp.call_as(
                1,
                format(
                    $$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='groceries'), 100, %L::date, 'equal', %L::jsonb, 'Market', 'k-equal-1')$$,
                    md5('t06-h1')::uuid,
                    '10000000-0000-4000-8000-000000000002'::uuid,
                    (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
                    '["10000000-0000-4000-8000-000000000003","10000000-0000-4000-8000-000000000001","10000000-0000-4000-8000-000000000002"]'
                )
            ) AS r
        )
        SELECT (r ->> 'ok') = 'true'
           AND (r #>> '{data,splits,0,member_id}') = '10000000-0000-4000-8000-000000000001'
           AND (r #>> '{data,splits,0,amount_minor}')::bigint = 34
           AND (r #>> '{data,splits,1,amount_minor}')::bigint = 33
           AND (r #>> '{data,splits,2,amount_minor}')::bigint = 33
        FROM res
    ),
    'E04 equal split distributes kurus remainder deterministically by member_id ASC'
);

-- E05: Atomic side effects created (audit log, period posting, notifications for other active members only)
SELECT ok(
    (SELECT count(*) = 1 FROM public.audit_logs WHERE household_id = md5('t06-h1')::uuid AND action = 'expense_created')
    AND (SELECT count(*) = 1 FROM public.expense_period_postings WHERE household_id = md5('t06-h1')::uuid AND posting_type = 'initial' AND delta_amount_minor = 100)
    AND (SELECT count(*) = 2 FROM public.notifications WHERE household_id = md5('t06-h1')::uuid AND event_type = 'expense_created')
    AND NOT EXISTS (SELECT 1 FROM public.notifications WHERE recipient_member_id = '10000000-0000-4000-8000-000000000001'::uuid),
    'E05 create_expense atomically writes audit log, initial posting, and other-member notifications'
);

-- E06: Payer does not need to be a participant (A1 approved rule)
SELECT ok(
    (pg_temp.call_as(
        2,
        format(
            $$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='utilities'), 500, %L::date, 'equal', %L::jsonb, 'Bill', 'k-payer-nonpart')$$,
            md5('t06-h1')::uuid,
            '10000000-0000-4000-8000-000000000001'::uuid,
            (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
            '["10000000-0000-4000-8000-000000000002","10000000-0000-4000-8000-000000000003"]'
        )
    ) ->> 'ok') = 'true',
    'E06 active member can choose another active member as non-participating payer'
);

-- E07: Custom split with exact sum succeeds
SELECT ok(
    (pg_temp.call_as(
        1,
        format(
            $$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='internet'), 1000, %L::date, 'custom', %L::jsonb, 'Fiber', 'k-custom-ok')$$,
            md5('t06-h1')::uuid,
            '10000000-0000-4000-8000-000000000001'::uuid,
            (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
            '[{"member_id":"10000000-0000-4000-8000-000000000001","amount_minor":600},{"member_id":"10000000-0000-4000-8000-000000000002","amount_minor":400}]'
        )
    ) ->> 'ok') = 'true',
    'E07 custom split succeeds when sum matches amount_minor'
);

-- E08: Custom split rejects mismatched sum, float amount, duplicate member
SELECT ok(
    (pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='internet'), 1000, %L::date, 'custom', '[{"member_id":"10000000-0000-4000-8000-000000000001","amount_minor":999}]'::jsonb, '', 'k-bad-sum')$$, md5('t06-h1')::uuid, '10000000-0000-4000-8000-000000000001'::uuid, (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) ->> 'code') = 'INVALID_INPUT'
    AND (pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='internet'), 100, %L::date, 'custom', '[{"member_id":"10000000-0000-4000-8000-000000000001","amount_minor":100.5}]'::jsonb, '', 'k-bad-float')$$, md5('t06-h1')::uuid, '10000000-0000-4000-8000-000000000001'::uuid, (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) ->> 'code') = 'INVALID_INPUT'
    AND (pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='internet'), 100, %L::date, 'equal', '["10000000-0000-4000-8000-000000000001","10000000-0000-4000-8000-000000000001"]'::jsonb, '', 'k-dup-mem')$$, md5('t06-h1')::uuid, '10000000-0000-4000-8000-000000000001'::uuid, (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) ->> 'code') = 'INVALID_INPUT',
    'E08 custom/equal split rejects mismatched sum, non-integer amounts, and duplicate members'
);

-- E09: Amount bounds (1..10,000,000 kurus) enforced
SELECT ok(
    (pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='other'), 1, %L::date, 'equal', '["10000000-0000-4000-8000-000000000001"]'::jsonb, 'Min', 'k-min')$$, md5('t06-h1')::uuid, '10000000-0000-4000-8000-000000000001'::uuid, (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) ->> 'ok') = 'true'
    AND (pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='other'), 10000000, %L::date, 'equal', '["10000000-0000-4000-8000-000000000001"]'::jsonb, 'Max', 'k-max')$$, md5('t06-h1')::uuid, '10000000-0000-4000-8000-000000000001'::uuid, (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) ->> 'ok') = 'true'
    AND (pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='other'), 0, %L::date, 'equal', '["10000000-0000-4000-8000-000000000001"]'::jsonb, 'Zero', 'k-zero')$$, md5('t06-h1')::uuid, '10000000-0000-4000-8000-000000000001'::uuid, (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) ->> 'code') = 'INVALID_INPUT'
    AND (pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='other'), 10000001, %L::date, 'equal', '["10000000-0000-4000-8000-000000000001"]'::jsonb, 'Over', 'k-over')$$, md5('t06-h1')::uuid, '10000000-0000-4000-8000-000000000001'::uuid, (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) ->> 'code') = 'INVALID_INPUT',
    'E09 expense amount min (1) and max (10,000,000) boundaries enforced'
);

-- E10: Future date rejected (A2 approved rule)
SELECT is(
    pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='other'), 100, %L::date, 'equal', '["10000000-0000-4000-8000-000000000001"]'::jsonb, 'Future', 'k-future')$$, md5('t06-h1')::uuid, '10000000-0000-4000-8000-000000000001'::uuid, ((clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date + 1))) ->> 'code',
    'INVALID_INPUT',
    'E10 future expense_date rejected'
);

-- E11: Backdated expense into closed period rejected with PERIOD_CLOSED
SELECT is(
    pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='other'), 100, '2025-11-15'::date, 'equal', '["10000000-0000-4000-8000-000000000001"]'::jsonb, 'Closed', 'k-closed')$$, md5('t06-h1')::uuid, '10000000-0000-4000-8000-000000000001'::uuid)) ->> 'code',
    'PERIOD_CLOSED',
    'E11 backdated expense into closed period rejected with PERIOD_CLOSED'
);

-- E12: Backdated expense into open past period succeeds
SELECT is(
    pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='other'), 250, '2025-12-10'::date, 'equal', '["10000000-0000-4000-8000-000000000001"]'::jsonb, 'OpenPast', 'k-open-past')$$, md5('t06-h1')::uuid, '10000000-0000-4000-8000-000000000001'::uuid)) ->> 'ok',
    'true',
    'E12 backdated expense into open past period succeeds'
);

-- E13: Idempotent replay returns identical expense_id; different payload returns IDEMPOTENCY_CONFLICT
SELECT ok(
    (pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='other'), 250, '2025-12-10'::date, 'equal', '["10000000-0000-4000-8000-000000000001"]'::jsonb, 'OpenPast', 'k-open-past')$$, md5('t06-h1')::uuid, '10000000-0000-4000-8000-000000000001'::uuid)) ->> 'ok') = 'true'
    AND (pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='other'), 300, '2025-12-10'::date, 'equal', '["10000000-0000-4000-8000-000000000001"]'::jsonb, 'OpenPast', 'k-open-past')$$, md5('t06-h1')::uuid, '10000000-0000-4000-8000-000000000001'::uuid)) ->> 'code') = 'IDEMPOTENCY_CONFLICT',
    'E13 idempotency replay and conflict detection work'
);

-- E14: Cross-household outsider denied for create, list, and revisions
SELECT ok(
    (pg_temp.call_as(4, format($$SELECT public.create_expense(%L::uuid, %L::uuid, (SELECT id FROM public.categories WHERE code='other'), 100, %L::date, 'equal', '["10000000-0000-4000-8000-000000000001"]'::jsonb, '', 'k-out')$$, md5('t06-h1')::uuid, '10000000-0000-4000-8000-000000000001'::uuid, (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) ->> 'code') = 'FORBIDDEN'
    AND (pg_temp.call_as(4, format($$SELECT public.list_household_expenses(%L::uuid, 50, 0)$$, md5('t06-h1')::uuid)) ->> 'code') = 'FORBIDDEN'
    AND (pg_temp.call_as(4, format($$SELECT public.get_expense_revisions(%L::uuid, %L::uuid)$$, md5('t06-h1')::uuid, (SELECT id FROM public.expenses WHERE household_id = md5('t06-h1')::uuid LIMIT 1))) ->> 'code') = 'FORBIDDEN',
    'E14 outsider is forbidden from creating or reading House A expenses'
);

-- E15: Foreign or departed payer/participant rejected
SELECT ok(
    (pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, '20000000-0000-4000-8000-000000000001'::uuid, (SELECT id FROM public.categories WHERE code='other'), 100, %L::date, 'equal', '["10000000-0000-4000-8000-000000000001"]'::jsonb, '', 'k-foreign-payer')$$, md5('t06-h1')::uuid, (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) ->> 'code') = 'INVALID_INPUT'
    AND (pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, '10000000-0000-4000-8000-000000000001'::uuid, (SELECT id FROM public.categories WHERE code='other'), 100, %L::date, 'equal', '["10000000-0000-4000-8000-000000000005"]'::jsonb, '', 'k-departed-part')$$, md5('t06-h1')::uuid, (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) ->> 'code') = 'INVALID_INPUT',
    'E15 foreign payer and departed participant rejected'
);

-- E16: Anonymous session rejected with AUTH_REQUIRED
SELECT is(
    pg_temp.call_as(1, $$SELECT public.list_categories('tr')$$, true) ->> 'code',
    'AUTH_REQUIRED',
    'E16 anonymous session rejected with AUTH_REQUIRED'
);

-- E17: list_household_expenses returns active expenses with current_revision and splits
SELECT ok(
    (pg_temp.call_as(1, format($$SELECT public.list_household_expenses(%L::uuid, 50, 0)$$, md5('t06-h1')::uuid)) ->> 'ok') = 'true'
    AND jsonb_array_length(pg_temp.call_as(1, format($$SELECT public.list_household_expenses(%L::uuid, 50, 0)$$, md5('t06-h1')::uuid)) #> '{data,expenses}') = 6,
    'E17 list_household_expenses returns all 6 created expenses'
);

-- E18: get_expense_revisions returns revision v1 for active member
SELECT ok(
    (pg_temp.call_as(2, format($$SELECT public.get_expense_revisions(%L::uuid, (SELECT id FROM public.expenses WHERE household_id=%L::uuid LIMIT 1))$$, md5('t06-h1')::uuid, md5('t06-h1')::uuid)) ->> 'ok') = 'true'
    AND jsonb_array_length(pg_temp.call_as(2, format($$SELECT public.get_expense_revisions(%L::uuid, (SELECT id FROM public.expenses WHERE household_id=%L::uuid LIMIT 1))$$, md5('t06-h1')::uuid, md5('t06-h1')::uuid)) #> '{data,revisions}') = 1,
    'E18 active member can read expense revision history'
);

-- E19: Departed member cannot read post-departure expense revisions
SELECT is(
    pg_temp.call_as(5, format($$SELECT public.get_expense_revisions(%L::uuid, %L::uuid)$$, md5('t06-h1')::uuid, (SELECT id FROM public.expenses WHERE household_id = md5('t06-h1')::uuid LIMIT 1))) ->> 'code',
    'FORBIDDEN',
    'E19 departed member cannot read post-departure expense revisions'
);

-- E20: Direct client write privileges on expense tables remain revoked
SELECT ok(
    NOT has_table_privilege('authenticated', 'public.expenses', 'INSERT,UPDATE,DELETE')
    AND NOT has_table_privilege('authenticated', 'public.expense_revisions', 'INSERT,UPDATE,DELETE')
    AND NOT has_table_privilege('authenticated', 'public.expense_splits', 'INSERT,UPDATE,DELETE')
    AND NOT has_table_privilege('authenticated', 'public.expense_period_postings', 'INSERT,UPDATE,DELETE')
    AND NOT has_table_privilege('authenticated', 'public.report_periods', 'INSERT,UPDATE,DELETE'),
    'E20 direct client writes on expense and period tables remain revoked'
);

SELECT * FROM finish();
ROLLBACK;
