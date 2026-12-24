BEGIN;

SELECT plan(5);

CREATE OR REPLACE FUNCTION pg_temp.set_actor(p_user uuid) RETURNS void
LANGUAGE plpgsql AS $$
BEGIN
    PERFORM set_config('request.jwt.claim.sub', p_user::text, true);
    PERFORM set_config(
        'request.jwt.claims',
        jsonb_build_object('sub', p_user::text, 'role', 'authenticated', 'is_anonymous', false)::text,
        true
    );
END;
$$;

INSERT INTO auth.users (id, instance_id, aud, role, email, encrypted_password, raw_user_meta_data, created_at, updated_at)
VALUES
    ('c8000000-0000-4000-8000-000000000001'::uuid, '00000000-0000-4000-8000-000000000000'::uuid, 'authenticated', 'authenticated', 't18.u1@example.test', 'x', '{"display_name":"T18 Alice"}'::jsonb, now(), now()),
    ('c8000000-0000-4000-8000-000000000002'::uuid, '00000000-0000-4000-8000-000000000000'::uuid, 'authenticated', 'authenticated', 't18.u2@example.test', 'x', '{"display_name":"T18 Bob"}'::jsonb, now(), now());

SELECT pg_temp.set_actor('c8000000-0000-4000-8000-000000000001'::uuid);
SELECT public.create_household('T18 Ev', 't18-h1') AS r_h1 \gset
SELECT (:'r_h1'::jsonb #>> '{data,household_id}')::uuid AS h1_id \gset
SELECT (:'r_h1'::jsonb #>> '{data,member_id}')::uuid AS m1_id \gset

SELECT encode(extensions.digest(convert_to('unisplit:invite:v2:T18JOIN2', 'UTF8'), 'sha256'), 'hex') AS inv2_hash \gset
SELECT public.create_invitation(:'h1_id'::uuid, :'inv2_hash', 't18-inv-2') AS r_i2 \gset
SELECT pg_temp.set_actor('c8000000-0000-4000-8000-000000000002'::uuid);
SELECT public.join_household('T18JOIN2', 't18-j2') AS r_j2 \gset
SELECT (:'r_j2'::jsonb #>> '{data,member_id}')::uuid AS m2_id \gset

SELECT pg_temp.set_actor('c8000000-0000-4000-8000-000000000001'::uuid);
SELECT (SELECT id FROM public.categories WHERE code = 'groceries') AS cat_id \gset
SELECT (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date AS today_ist \gset

-- Expense 1: 200 TL split equally -> Bob owes Alice 100 TL
SELECT public.create_expense(
    :'h1_id'::uuid, :'m1_id'::uuid, :'cat_id'::uuid, 20000, :'today_ist'::date,
    'equal', jsonb_build_array(:'m1_id'::text, :'m2_id'::text), 'Market 1', 't18-exp-1'
) AS r_e1 \gset
SELECT (:'r_e1'::jsonb #>> '{data,expense_id}')::uuid AS e1_id \gset

-- Expense 2: 100 TL split equally -> Bob owes Alice 50 TL (will stay unsettled)
SELECT public.create_expense(
    :'h1_id'::uuid, :'m1_id'::uuid, :'cat_id'::uuid, 10000, :'today_ist'::date,
    'equal', jsonb_build_array(:'m1_id'::text, :'m2_id'::text), 'Market 2', 't18-exp-2'
) AS r_e2 \gset
SELECT (:'r_e2'::jsonb #>> '{data,expense_id}')::uuid AS e2_id \gset

-- T01: Unsettled expense E1 CAN be edited cleanly (version 1 -> 2)
SELECT public.update_expense(
    :'h1_id'::uuid, :'e1_id'::uuid, 1, :'m1_id'::uuid, :'cat_id'::uuid, 20000, :'today_ist'::date,
    'equal', jsonb_build_array(:'m1_id'::text, :'m2_id'::text), 'Market 1 Rev', 'Fix title', 't18-upd-e1-open'
) AS r_upd_open \gset
SELECT ok(
    (:'r_upd_open'::jsonb ->> 'ok') = 'true'
    AND (:'r_upd_open'::jsonb #>> '{data,version}') = '2',
    'T01 unsettled expense E1 can be edited normally'
);

-- Bob pays 100 TL to Alice -> FIFO settles E1 completely while E2 remains unsettled
SELECT pg_temp.set_actor('c8000000-0000-4000-8000-000000000002'::uuid);
SELECT public.request_settlement(:'h1_id'::uuid, :'m1_id'::uuid, 10000, 'Odeme 1', 't18-set-1') AS r_s1 \gset
SELECT (:'r_s1'::jsonb #>> '{data,settlement_id}')::uuid AS s1_id \gset
SELECT pg_temp.set_actor('c8000000-0000-4000-8000-000000000001'::uuid);
SELECT public.confirm_settlement(:'h1_id'::uuid, :'s1_id'::uuid, 't18-conf-1') AS r_c1 \gset

-- T02: Completely settled expense E1 CANNOT be edited (EXPENSE_ALREADY_SETTLED)
SELECT public.update_expense(
    :'h1_id'::uuid, :'e1_id'::uuid, 2, :'m1_id'::uuid, :'cat_id'::uuid, 24000, :'today_ist'::date,
    'equal', jsonb_build_array(:'m1_id'::text, :'m2_id'::text), 'Should Fail', 'Late edit', 't18-upd-e1-paid'
) AS r_upd_paid \gset
SELECT ok(
    (:'r_upd_paid'::jsonb ->> 'ok') = 'false'
    AND (:'r_upd_paid'::jsonb ->> 'code') = 'EXPENSE_ALREADY_SETTLED'
    AND (SELECT r.version FROM public.expenses e JOIN public.expense_revisions r ON r.id = e.current_revision_id WHERE e.id = :'e1_id'::uuid) = 2,
    'T02 completely settled expense E1 rejects update_expense with EXPENSE_ALREADY_SETTLED'
);

-- T03: Unsettled expense E2 in the same household CAN still be edited cleanly
SELECT public.update_expense(
    :'h1_id'::uuid, :'e2_id'::uuid, 1, :'m1_id'::uuid, :'cat_id'::uuid, 12000, :'today_ist'::date,
    'equal', jsonb_build_array(:'m1_id'::text, :'m2_id'::text), 'Market 2 Rev', 'Price update', 't18-upd-e2-open'
) AS r_upd_e2 \gset
SELECT ok(
    (:'r_upd_e2'::jsonb ->> 'ok') = 'true'
    AND (:'r_upd_e2'::jsonb #>> '{data,version}') = '2',
    'T03 unsettled expense E2 remains editable while E1 is settled'
);

-- T04: Core schema invariants preserved (18 public tables, 8 unisplit_security helpers)
SELECT ok(
    (SELECT count(*) = 18 FROM pg_tables WHERE schemaname = 'public')
    AND (SELECT count(*) = 8 FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace WHERE n.nspname = 'unisplit_security' AND p.prosecdef),
    'T04 schema invariants preserved (18 public tables, 8 SECURITY DEFINER helpers)'
);

-- T05: update_expense EXECUTE privilege remains authenticated-only
SELECT ok(
    has_function_privilege('authenticated', 'public.update_expense(uuid, uuid, integer, uuid, uuid, bigint, date, text, jsonb, text, text, text)', 'EXECUTE')
    AND NOT has_function_privilege('anon', 'public.update_expense(uuid, uuid, integer, uuid, uuid, bigint, date, text, jsonb, text, text, text)', 'EXECUTE'),
    'T05 update_expense EXECUTE privilege is authenticated-only'
);

SELECT * FROM finish();
ROLLBACK;
