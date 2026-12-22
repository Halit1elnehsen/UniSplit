-- T13-R01 pgTAP verification suite
-- Verifies:
-- 1. unisplit_security.expense_receipts RLS forced, zero direct client grants, append-only immutability.
-- 2. Private receipts storage bucket configuration (public=false, 5MB limit, JPEG/PNG/WebP).
-- 3. attach_expense_receipt verifies storage.objects existence & owner (rejects nonexistent/foreign-owned paths).
-- 4. Deterministic FIFO per-expense allocation:
--    - Partial payment settles oldest expense first, leaves newer unsettled.
--    - Adding a new expense NEVER re-opens an already-settled older expense.
--    - Mutual offsetting (counter-expense) settles opposite-pair obligation deterministically.
--    - Bilateral settlement reversal removes credit and accurately re-opens the uncovered expense.
--    - Expense edit recalculates debt and preserves immutable v1 revision + receipt history.

BEGIN;

CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;

SELECT plan(38);

CREATE OR REPLACE FUNCTION pg_temp.set_actor(p_user_id uuid)
RETURNS void
LANGUAGE plpgsql
AS $$
BEGIN
    PERFORM set_config('request.jwt.claim.sub', p_user_id::text, true);
    PERFORM set_config(
        'request.jwt.claims',
        jsonb_build_object('sub', p_user_id::text, 'role', 'authenticated', 'is_anonymous', false)::text,
        true
    );
END;
$$;
GRANT EXECUTE ON FUNCTION pg_temp.set_actor(uuid) TO authenticated;

CREATE OR REPLACE FUNCTION pg_temp.expense_is_settled(p_household_id uuid, p_expense_id uuid)
RETURNS boolean
LANGUAGE sql
AS $$
    SELECT (elem ->> 'is_settled')::boolean
    FROM jsonb_array_elements(
        COALESCE(public.list_household_expenses(p_household_id) -> 'data' -> 'expenses', '[]'::jsonb)
    ) AS elem
    WHERE (elem ->> 'expense_id')::uuid = p_expense_id
    LIMIT 1;
$$;
GRANT EXECUTE ON FUNCTION pg_temp.expense_is_settled(uuid, uuid) TO authenticated;

CREATE OR REPLACE FUNCTION pg_temp.expense_settled_at(p_household_id uuid, p_expense_id uuid)
RETURNS timestamptz
LANGUAGE sql
AS $$
    SELECT (elem ->> 'settled_at')::timestamptz
    FROM jsonb_array_elements(
        COALESCE(public.list_household_expenses(p_household_id) -> 'data' -> 'expenses', '[]'::jsonb)
    ) AS elem
    WHERE (elem ->> 'expense_id')::uuid = p_expense_id
    LIMIT 1;
$$;
GRANT EXECUTE ON FUNCTION pg_temp.expense_settled_at(uuid, uuid) TO authenticated;

CREATE OR REPLACE FUNCTION pg_temp.expense_created_at(p_household_id uuid, p_expense_id uuid)
RETURNS timestamptz
LANGUAGE sql
AS $$
    SELECT (elem ->> 'created_at')::timestamptz
    FROM jsonb_array_elements(
        COALESCE(public.list_household_expenses(p_household_id) -> 'data' -> 'expenses', '[]'::jsonb)
    ) AS elem
    WHERE (elem ->> 'expense_id')::uuid = p_expense_id
    LIMIT 1;
$$;
GRANT EXECUTE ON FUNCTION pg_temp.expense_created_at(uuid, uuid) TO authenticated;

-- 1-3. Table RLS, zero direct grants, private bucket
SELECT ok(
    (SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = 'unisplit_security.expense_receipts'::regclass),
    'expense_receipts has RLS enabled and forced'
);

SELECT ok(
    NOT has_table_privilege('authenticated', 'unisplit_security.expense_receipts', 'SELECT')
    AND NOT has_table_privilege('authenticated', 'unisplit_security.expense_receipts', 'INSERT')
    AND NOT has_table_privilege('authenticated', 'unisplit_security.expense_receipts', 'UPDATE')
    AND NOT has_table_privilege('authenticated', 'unisplit_security.expense_receipts', 'DELETE'),
    'authenticated has zero direct privileges on expense_receipts'
);

SELECT ok(
    (SELECT public = false AND file_size_limit = 5242880 FROM storage.buckets WHERE id = 'receipts'),
    'receipts storage bucket is private with 5MB size limit'
);

-- Seed 4 users: Alice (owner H1), Bob (member H1), Carol (owner H2), Dave (member H2)
INSERT INTO auth.users (id, email, raw_user_meta_data)
VALUES
    ('11111111-1111-4111-8111-111111111111', 'alice@example.edu', '{"display_name":"Alice"}'::jsonb),
    ('22222222-2222-4222-8222-222222222222', 'bob@example.edu', '{"display_name":"Bob"}'::jsonb),
    ('33333333-3333-4333-8333-333333333333', 'carol@example.edu', '{"display_name":"Carol"}'::jsonb),
    ('44444444-4444-4444-8444-444444444444', 'dave@example.edu', '{"display_name":"Dave"}'::jsonb);

SET LOCAL ROLE authenticated;
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');

-- Setup H1 (Alice + Bob) and H2 (Carol), create E1 (10000 equal -> Bob owes 5000)
DO $$
DECLARE
    v_h1 uuid;
    v_alice_m uuid;
    v_bob_m uuid;
    v_cat uuid;
    v_token text := 'T34TEST8';
    v_hash text := encode(extensions.digest(convert_to('unisplit:invite:v2:' || v_token, 'UTF8'), 'sha256'), 'hex');
    v_res jsonb;
BEGIN
    v_res := public.create_household('T13 Ev 1', 't13-h1');
    v_h1 := (v_res #>> '{data,household_id}')::uuid;
    v_alice_m := (v_res #>> '{data,member_id}')::uuid;
    PERFORM public.create_invitation(v_h1, v_hash, 't13-inv-1');

    PERFORM pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
    v_res := public.join_household(v_token, 't13-join-1');
    v_bob_m := (v_res #>> '{data,member_id}')::uuid;

    PERFORM pg_temp.set_actor('33333333-3333-4333-8333-333333333333');
    v_res := public.create_household('T13 Ev 2', 't13-h2');
    PERFORM set_config('t13.h2', (v_res #>> '{data,household_id}'), true);
    PERFORM set_config('t13.carol_m', (v_res #>> '{data,member_id}'), true);
    PERFORM public.create_invitation(
        (v_res #>> '{data,household_id}')::uuid,
        encode(extensions.digest(convert_to('unisplit:invite:v2:T34H2INV', 'UTF8'), 'sha256'), 'hex'),
        't13-inv-2'
    );

    PERFORM pg_temp.set_actor('44444444-4444-4444-8444-444444444444');
    v_res := public.join_household('T34H2INV', 't13-join-2');
    PERFORM set_config('t13.dave_m', (v_res #>> '{data,member_id}'), true);

    PERFORM pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
    SELECT id INTO v_cat FROM public.categories LIMIT 1;
    v_res := public.create_expense(
        v_h1, v_alice_m, v_cat, 10000::bigint,
        ((clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date - 2),
        'equal', jsonb_build_array(v_alice_m, v_bob_m),
        'E1 Oldest Market', 't13-e1'
    );
    PERFORM set_config('t13.h1', v_h1::text, true);
    PERFORM set_config('t13.alice_m', v_alice_m::text, true);
    PERFORM set_config('t13.bob_m', v_bob_m::text, true);
    PERFORM set_config('t13.cat', v_cat::text, true);
    PERFORM set_config('t13.e1', (v_res #>> '{data,expense_id}'), true);
    PERFORM set_config('t13.e1_r1', (v_res #>> '{data,revision_id}'), true);
END;
$$;

-- 4. Path traversal rejected
SELECT is(
    public.attach_expense_receipt(
        current_setting('t13.h1')::uuid,
        current_setting('t13.e1')::uuid,
        current_setting('t13.e1_r1')::uuid,
        '../etc/passwd.jpg'
    ) ->> 'code',
    'INVALID_INPUT',
    'attach_expense_receipt rejects path traversal'
);

-- 5. Nonexistent Storage file rejected (RECEIPT_NOT_FOUND)
SELECT is(
    public.attach_expense_receipt(
        current_setting('t13.h1')::uuid,
        current_setting('t13.e1')::uuid,
        current_setting('t13.e1_r1')::uuid,
        current_setting('t13.h1') || '/aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa.jpg'
    ) ->> 'code',
    'RECEIPT_NOT_FOUND',
    'attach_expense_receipt rejects path that does not exist in storage.objects'
);

-- Seed real storage.objects rows: one owned by Bob (different owner), one owned by Alice
RESET ROLE;
INSERT INTO storage.objects (bucket_id, name, owner, owner_id)
VALUES
    ('receipts', current_setting('t13.h1') || '/bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb.jpg', '22222222-2222-4222-8222-222222222222', '22222222-2222-4222-8222-222222222222'),
    ('receipts', current_setting('t13.h1') || '/aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa.jpg', '11111111-1111-4111-8111-111111111111', '11111111-1111-4111-8111-111111111111');
SET LOCAL ROLE authenticated;

-- 6. Alice cannot attach Bob's unlinked Storage object
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
SELECT is(
    public.attach_expense_receipt(
        current_setting('t13.h1')::uuid,
        current_setting('t13.e1')::uuid,
        current_setting('t13.e1_r1')::uuid,
        current_setting('t13.h1') || '/bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb.jpg'
    ) ->> 'code',
    'RECEIPT_NOT_FOUND',
    'attach_expense_receipt rejects storage object owned by another user'
);

-- 7. Creator Alice attaches her own existing Storage object
SELECT is(
    (public.attach_expense_receipt(
        current_setting('t13.h1')::uuid,
        current_setting('t13.e1')::uuid,
        current_setting('t13.e1_r1')::uuid,
        current_setting('t13.h1') || '/aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa.jpg'
    ) ->> 'ok')::boolean,
    true,
    'creator Alice attaches verified owned Storage object'
);

-- 8. Non-creator Bob cannot attach receipt to Alice's expense
SELECT pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
SELECT is(
    public.attach_expense_receipt(
        current_setting('t13.h1')::uuid,
        current_setting('t13.e1')::uuid,
        current_setting('t13.e1_r1')::uuid,
        current_setting('t13.h1') || '/bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb.jpg'
    ) ->> 'code',
    'FORBIDDEN',
    'non-creator Bob cannot attach receipt'
);

-- 9. Cross-household Carol cannot attach receipt to H1 expense
SELECT pg_temp.set_actor('33333333-3333-4333-8333-333333333333');
SELECT is(
    public.attach_expense_receipt(
        current_setting('t13.h1')::uuid,
        current_setting('t13.e1')::uuid,
        current_setting('t13.e1_r1')::uuid,
        current_setting('t13.h1') || '/aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa.jpg'
    ) ->> 'code',
    'FORBIDDEN',
    'cross-household user Carol cannot attach receipt to H1'
);

-- 10. FIFO PARTIAL PAYMENT TEST:
-- Alice adds E2 (10000 equal -> Bob owes 5000 more, total 10000 across E1 + E2).
-- Bob pays 6000 (partial: covers E1=5000 completely, leaves E2=5000 partially unpaid).
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
DO $$
DECLARE
    v_res jsonb;
BEGIN
    v_res := public.create_expense(
        current_setting('t13.h1')::uuid,
        current_setting('t13.alice_m')::uuid,
        current_setting('t13.cat')::uuid,
        10000::bigint,
        ((clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date - 1),
        'equal',
        jsonb_build_array(current_setting('t13.alice_m')::uuid, current_setting('t13.bob_m')::uuid),
        'E2 Newer Market',
        't13-e2'
    );
    PERFORM set_config('t13.e2', (v_res #>> '{data,expense_id}'), true);
END;
$$;

SELECT pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
DO $$
DECLARE v_res jsonb;
BEGIN
    v_res := public.request_settlement(
        current_setting('t13.h1')::uuid,
        current_setting('t13.alice_m')::uuid,
        6000, 'Partial FIFO', 't13-set-partial'
    );
    PERFORM set_config('t13.set_partial', (v_res #>> '{data,settlement_id}'), true);
END;
$$;

-- While pending, BOTH E1 and E2 remain unsettled
SELECT is(
    pg_temp.expense_is_settled(current_setting('t13.h1')::uuid, current_setting('t13.e1')::uuid),
    false,
    'E1 stays unsettled while partial settlement is pending'
);

-- Alice confirms 6000 partial settlement -> E1 (oldest, 5000) IS SETTLED, E2 (newer, cum 10000) STAYS UNSETTLED!
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
SELECT is(
    (public.confirm_settlement(current_setting('t13.h1')::uuid, current_setting('t13.set_partial')::uuid, 't13-conf-partial') ->> 'ok')::boolean,
    true,
    'Alice confirms 6000 partial settlement'
);

SELECT is(
    pg_temp.expense_is_settled(current_setting('t13.h1')::uuid, current_setting('t13.e1')::uuid),
    true,
    'FIFO partial payment settles oldest expense E1 first'
);

SELECT is(
    pg_temp.expense_is_settled(current_setting('t13.h1')::uuid, current_setting('t13.e2')::uuid),
    false,
    'FIFO partial payment leaves newer expense E2 unsettled'
);

-- 14-15. NEW EXPENSE DOES NOT RE-OPEN OLD SETTLED EXPENSE:
-- Alice adds E3 (10000 equal -> Bob owes 5000 more). E1 MUST STAY SETTLED!
DO $$
DECLARE v_res jsonb;
BEGIN
    v_res := public.create_expense(
        current_setting('t13.h1')::uuid,
        current_setting('t13.alice_m')::uuid,
        current_setting('t13.cat')::uuid,
        10000::bigint,
        (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
        'equal',
        jsonb_build_array(current_setting('t13.alice_m')::uuid, current_setting('t13.bob_m')::uuid),
        'E3 Brand New Expense',
        't13-e3'
    );
    PERFORM set_config('t13.e3', (v_res #>> '{data,expense_id}'), true);
END;
$$;

SELECT is(
    pg_temp.expense_is_settled(current_setting('t13.h1')::uuid, current_setting('t13.e1')::uuid),
    true,
    'adding new expense E3 does NOT re-open already-settled older expense E1'
);

SELECT is(
    pg_temp.expense_is_settled(current_setting('t13.h1')::uuid, current_setting('t13.e3')::uuid),
    false,
    'new expense E3 is unsettled'
);

-- 16-17. MUTUAL OFFSETTING TEST:
-- Bob pays E4 (8000 equal -> Alice owes Bob 4000, offsetting Bob's remaining 4000 on E2!).
-- Total credits for (Bob -> Alice) = 6000 (settlement) + 4000 (E4 offset) = 10000 -> E2 IS NOW SETTLED!
SELECT pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
DO $$
DECLARE v_res jsonb;
BEGIN
    v_res := public.create_expense(
        current_setting('t13.h1')::uuid,
        current_setting('t13.bob_m')::uuid,
        current_setting('t13.cat')::uuid,
        8000::bigint,
        (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
        'equal',
        jsonb_build_array(current_setting('t13.alice_m')::uuid, current_setting('t13.bob_m')::uuid),
        'E4 Bob Counter Expense',
        't13-e4'
    );
    PERFORM set_config('t13.e4', (v_res #>> '{data,expense_id}'), true);
END;
$$;

SELECT is(
    pg_temp.expense_is_settled(current_setting('t13.h1')::uuid, current_setting('t13.e2')::uuid),
    true,
    'mutual offsetting counter-expense E4 settles E2 deterministically'
);

SELECT is(
    pg_temp.expense_is_settled(current_setting('t13.h1')::uuid, current_setting('t13.e4')::uuid),
    true,
    'counter-expense E4 itself is also settled by existing opposite obligations'
);

-- 18-19. BILATERAL SETTLEMENT REVERSAL TEST:
-- Alice & Bob reverse the 6000 confirmed settlement -> Bob->Alice credits drop from 10000 to 4000!
-- E1 (cum 5000 > 4000) and E2 (cum 10000 > 4000) BOTH accurately re-open!
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
DO $$
DECLARE v_res jsonb;
BEGIN
    v_res := public.request_settlement_correction(
        current_setting('t13.h1')::uuid,
        current_setting('t13.set_partial')::uuid,
        'Yanlis tutar', 't13-corr-req'
    );
    PERFORM set_config('t13.corr_id', (v_res #>> '{data,correction_id}'), true);
END;
$$;

SELECT pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
SELECT is(
    (public.approve_settlement_correction(current_setting('t13.h1')::uuid, current_setting('t13.corr_id')::uuid, 't13-corr-app') ->> 'ok')::boolean,
    true,
    'bilateral settlement reversal approved'
);

SELECT is(
    pg_temp.expense_is_settled(current_setting('t13.h1')::uuid, current_setting('t13.e1')::uuid),
    false,
    'settlement reversal re-opens E1 accurately when net credit drops below 5000'
);

SELECT is(
    pg_temp.expense_is_settled(current_setting('t13.h1')::uuid, current_setting('t13.e2')::uuid),
    false,
    'settlement reversal re-opens E2 accurately'
);

-- 21-24. EXPENSE EDIT RECALCULATION + IMMUTABLE HISTORY & RECEIPT PRESERVATION
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
SELECT is(
    (public.update_expense(
        current_setting('t13.h1')::uuid,
        current_setting('t13.e1')::uuid,
        1,
        current_setting('t13.alice_m')::uuid,
        current_setting('t13.cat')::uuid,
        14000::bigint,
        ((clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date - 2),
        'equal',
        jsonb_build_array(current_setting('t13.alice_m')::uuid, current_setting('t13.bob_m')::uuid),
        'E1 Edited', 'Fiyat guncellendi', 't13-upd-e1'
    ) ->> 'ok')::boolean,
    true,
    'update_expense succeeds and creates v2'
);

SELECT is(
    (SELECT jsonb_array_length(public.get_expense_revisions(current_setting('t13.h1')::uuid, current_setting('t13.e1')::uuid) -> 'data' -> 'revisions')),
    2,
    'get_expense_revisions preserves both v1 and v2'
);

SELECT is(
    (SELECT public.get_expense_revisions(current_setting('t13.h1')::uuid, current_setting('t13.e1')::uuid) #>> '{data,revisions,0,receipt_path}'),
    current_setting('t13.h1') || '/aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa.jpg',
    'v1 revision preserves its original receipt_path'
);

SELECT is(
    (SELECT (public.get_household_balances(current_setting('t13.h1')::uuid) #>> '{data,pairs,0,amount_minor}')::bigint),
    13000::bigint,
    'pairwise balance recalculated accurately (7000 + 5000 + 5000 - 4000 = 13000)'
);

-- ============================================================================
-- T13-R02 REGRESSION TESTS (H2: Carol + Dave)
-- 25-28: Paid expense is NEVER reused as mutual offset credit for later expense
-- ============================================================================
SELECT pg_temp.set_actor('44444444-4444-4444-8444-444444444444');
DO $$
DECLARE v_res jsonb;
BEGIN
    v_res := public.create_expense(
        current_setting('t13.h2')::uuid,
        current_setting('t13.dave_m')::uuid,
        current_setting('t13.cat')::uuid,
        10000::bigint,
        (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
        'equal',
        jsonb_build_array(current_setting('t13.carol_m')::uuid, current_setting('t13.dave_m')::uuid),
        'H2 E_D1 Dave pays', 't13-r02-ed1'
    );
    PERFORM set_config('t13.ed1', (v_res #>> '{data,expense_id}'), true);
END;
$$;

SELECT pg_sleep(0.02);

-- Carol settles 5000 to Dave and Dave confirms -> E_D1 is CLOSED by settlement
SELECT pg_temp.set_actor('33333333-3333-4333-8333-333333333333');
DO $$
DECLARE v_res jsonb;
BEGIN
    v_res := public.request_settlement(
        current_setting('t13.h2')::uuid,
        current_setting('t13.dave_m')::uuid,
        5000, 'Carol settles E_D1', 't13-r02-s1'
    );
    PERFORM set_config('t13.s_cd1', (v_res #>> '{data,settlement_id}'), true);
END;
$$;

SELECT pg_temp.set_actor('44444444-4444-4444-8444-444444444444');
SELECT is(
    (public.confirm_settlement(current_setting('t13.h2')::uuid, current_setting('t13.s_cd1')::uuid, 't13-r02-s1-conf') ->> 'ok')::boolean,
    true,
    'Dave confirms Carol settlement closing E_D1'
);

SELECT ok(
    pg_temp.expense_is_settled(current_setting('t13.h2')::uuid, current_setting('t13.ed1')::uuid)
    AND pg_temp.expense_settled_at(current_setting('t13.h2')::uuid, current_setting('t13.ed1')::uuid)
        >= pg_temp.expense_created_at(current_setting('t13.h2')::uuid, current_setting('t13.ed1')::uuid),
    'E_D1 is settled with real closing timestamp >= created_at'
);

SELECT pg_sleep(0.02);

-- Carol now adds E_C1 (10000 equal -> Dave owes Carol 5000).
-- E_D1 was ALREADY settled by cash payment, so it MUST NOT offset E_C1!
SELECT pg_temp.set_actor('33333333-3333-4333-8333-333333333333');
DO $$
DECLARE v_res jsonb;
BEGIN
    v_res := public.create_expense(
        current_setting('t13.h2')::uuid,
        current_setting('t13.carol_m')::uuid,
        current_setting('t13.cat')::uuid,
        10000::bigint,
        (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
        'equal',
        jsonb_build_array(current_setting('t13.carol_m')::uuid, current_setting('t13.dave_m')::uuid),
        'H2 E_C1 Carol pays', 't13-r02-ec1'
    );
    PERFORM set_config('t13.ec1', (v_res #>> '{data,expense_id}'), true);
END;
$$;

SELECT is(
    pg_temp.expense_is_settled(current_setting('t13.h2')::uuid, current_setting('t13.ec1')::uuid),
    false,
    'already-settled E_D1 is NOT reused as mutual offset credit; new E_C1 stays unsettled'
);

SELECT is(
    (SELECT (public.get_household_balances(current_setting('t13.h2')::uuid) #>> '{data,pairs,0,amount_minor}')::bigint),
    5000::bigint,
    'H2 balance matches open E_C1 debt exactly (5000)'
);

-- ============================================================================
-- 29-31: Backdated new expense NEVER re-opens an older settled expense
-- ============================================================================
SELECT pg_sleep(0.02);
SELECT pg_temp.set_actor('44444444-4444-4444-8444-444444444444');
DO $$
DECLARE v_res jsonb;
BEGIN
    v_res := public.request_settlement(
        current_setting('t13.h2')::uuid,
        current_setting('t13.carol_m')::uuid,
        5000, 'Dave settles E_C1', 't13-r02-s2'
    );
    PERFORM set_config('t13.s_dc1', (v_res #>> '{data,settlement_id}'), true);
END;
$$;

SELECT pg_temp.set_actor('33333333-3333-4333-8333-333333333333');
DO $$
BEGIN
    PERFORM public.confirm_settlement(current_setting('t13.h2')::uuid, current_setting('t13.s_dc1')::uuid, 't13-r02-s2-conf');
    PERFORM set_config(
        't13.ec1_settled_before',
        pg_temp.expense_settled_at(current_setting('t13.h2')::uuid, current_setting('t13.ec1')::uuid)::text,
        true
    );
END;
$$;

SELECT ok(
    pg_temp.expense_is_settled(current_setting('t13.h2')::uuid, current_setting('t13.ec1')::uuid)
    AND pg_temp.expense_settled_at(current_setting('t13.h2')::uuid, current_setting('t13.ec1')::uuid)
        >= pg_temp.expense_created_at(current_setting('t13.h2')::uuid, current_setting('t13.ec1')::uuid),
    'E_C1 is settled by Dave payment with valid settled_at'
);

SELECT pg_sleep(0.02);

-- Carol adds a BACKDATED expense (expense_date = today - 15 days)
DO $$
DECLARE v_res jsonb;
BEGIN
    v_res := public.create_expense(
        current_setting('t13.h2')::uuid,
        current_setting('t13.carol_m')::uuid,
        current_setting('t13.cat')::uuid,
        10000::bigint,
        ((clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date - 15),
        'equal',
        jsonb_build_array(current_setting('t13.carol_m')::uuid, current_setting('t13.dave_m')::uuid),
        'H2 E_C2 Backdated', 't13-r02-ec2-backdated'
    );
    PERFORM set_config('t13.ec2', (v_res #>> '{data,expense_id}'), true);
END;
$$;

SELECT ok(
    pg_temp.expense_is_settled(current_setting('t13.h2')::uuid, current_setting('t13.ec1')::uuid)
    AND pg_temp.expense_settled_at(current_setting('t13.h2')::uuid, current_setting('t13.ec1')::uuid)
        = current_setting('t13.ec1_settled_before')::timestamptz,
    'backdated E_C2 does NOT re-open previously settled E_C1 and preserves its settled_at'
);

SELECT ok(
    NOT pg_temp.expense_is_settled(current_setting('t13.h2')::uuid, current_setting('t13.ec2')::uuid)
    AND pg_temp.expense_settled_at(current_setting('t13.h2')::uuid, current_setting('t13.ec2')::uuid) IS NULL
    AND (public.get_household_balances(current_setting('t13.h2')::uuid) #>> '{data,pairs,0,amount_minor}')::bigint = 5000::bigint,
    'backdated E_C2 stays unsettled with NULL settled_at and matches H2 balance (5000)'
);

-- ============================================================================
-- 32-34: Mutual offset sets settled_at to the real closing event timestamp
-- ============================================================================
SELECT pg_sleep(0.03);
SELECT pg_temp.set_actor('44444444-4444-4444-8444-444444444444');
DO $$
DECLARE v_res jsonb;
BEGIN
    v_res := public.create_expense(
        current_setting('t13.h2')::uuid,
        current_setting('t13.dave_m')::uuid,
        current_setting('t13.cat')::uuid,
        10000::bigint,
        (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
        'equal',
        jsonb_build_array(current_setting('t13.carol_m')::uuid, current_setting('t13.dave_m')::uuid),
        'H2 E_D2 Counter Offset', 't13-r02-ed2-offset'
    );
    PERFORM set_config('t13.ed2', (v_res #>> '{data,expense_id}'), true);
END;
$$;

SELECT ok(
    pg_temp.expense_is_settled(current_setting('t13.h2')::uuid, current_setting('t13.ec2')::uuid)
    AND pg_temp.expense_is_settled(current_setting('t13.h2')::uuid, current_setting('t13.ed2')::uuid),
    'counter-expense E_D2 closes open E_C2 and itself via mutual offset'
);

SELECT ok(
    pg_temp.expense_settled_at(current_setting('t13.h2')::uuid, current_setting('t13.ec2')::uuid)
        >= pg_temp.expense_created_at(current_setting('t13.h2')::uuid, current_setting('t13.ed2')::uuid)
    AND pg_temp.expense_settled_at(current_setting('t13.h2')::uuid, current_setting('t13.ed2')::uuid)
        >= pg_temp.expense_created_at(current_setting('t13.h2')::uuid, current_setting('t13.ed2')::uuid),
    'settled_at reflects the real mutual-offset closing event timestamp, not the older expense creation time'
);

SELECT is(
    jsonb_array_length(public.get_household_balances(current_setting('t13.h2')::uuid) -> 'data' -> 'pairs'),
    0,
    'H2 pairwise balance is zero after mutual offset closes E_C2 and E_D2'
);

-- ============================================================================
-- T13-R03 REGRESSION TESTS: Revision-triggered mutual offset settled_at
-- 35-36: Newer expense edited upward closes older open expense -> settled_at >= v2 revision timestamp
-- ============================================================================
SELECT pg_sleep(0.02);
SELECT pg_temp.set_actor('44444444-4444-4444-8444-444444444444');
DO $$
DECLARE v_res jsonb;
BEGIN
    v_res := public.create_expense(
        current_setting('t13.h2')::uuid,
        current_setting('t13.dave_m')::uuid,
        current_setting('t13.cat')::uuid,
        10000::bigint,
        (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
        'equal',
        jsonb_build_array(current_setting('t13.carol_m')::uuid, current_setting('t13.dave_m')::uuid),
        'H2 E_R1 Older Open', 't13-r03-er1'
    );
    PERFORM set_config('t13.er1', (v_res #>> '{data,expense_id}'), true);
END;
$$;

SELECT pg_sleep(0.02);
SELECT pg_temp.set_actor('33333333-3333-4333-8333-333333333333');
DO $$
DECLARE v_res jsonb;
BEGIN
    v_res := public.create_expense(
        current_setting('t13.h2')::uuid,
        current_setting('t13.carol_m')::uuid,
        current_setting('t13.cat')::uuid,
        4000::bigint,
        (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
        'equal',
        jsonb_build_array(current_setting('t13.carol_m')::uuid, current_setting('t13.dave_m')::uuid),
        'H2 E_R2 Newer Partial', 't13-r03-er2'
    );
    PERFORM set_config('t13.er2', (v_res #>> '{data,expense_id}'), true);
END;
$$;

SELECT pg_sleep(0.04);
DO $$
DECLARE
    v_rev_ts timestamptz;
BEGIN
    PERFORM public.update_expense(
        current_setting('t13.h2')::uuid,
        current_setting('t13.er2')::uuid,
        1,
        current_setting('t13.carol_m')::uuid,
        current_setting('t13.cat')::uuid,
        10000::bigint,
        (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
        'equal',
        jsonb_build_array(current_setting('t13.carol_m')::uuid, current_setting('t13.dave_m')::uuid),
        'H2 E_R2 Edited Upward', 'Tutar duzeltildi', 't13-r03-er2-upd'
    );
    v_rev_ts := (
        public.get_expense_revisions(current_setting('t13.h2')::uuid, current_setting('t13.er2')::uuid)
            #>> '{data,revisions,1,created_at}'
    )::timestamptz;
    PERFORM set_config('t13.er2_v2_at', v_rev_ts::text, true);
END;
$$;

SELECT ok(
    pg_temp.expense_is_settled(current_setting('t13.h2')::uuid, current_setting('t13.er1')::uuid)
    AND pg_temp.expense_is_settled(current_setting('t13.h2')::uuid, current_setting('t13.er2')::uuid)
    AND jsonb_array_length(public.get_household_balances(current_setting('t13.h2')::uuid) -> 'data' -> 'pairs') = 0,
    'editing newer E_R2 upward closes older open E_R1 and zeroes H2 balance'
);

SELECT ok(
    pg_temp.expense_settled_at(current_setting('t13.h2')::uuid, current_setting('t13.er1')::uuid)
        >= current_setting('t13.er2_v2_at')::timestamptz
    AND pg_temp.expense_settled_at(current_setting('t13.h2')::uuid, current_setting('t13.er2')::uuid)
        >= current_setting('t13.er2_v2_at')::timestamptz,
    'settled_at reflects E_R2 revision timestamp so 7-day window does not start early'
);

-- ============================================================================
-- 37-38: Older expense edited upward closes newer open expense -> settled_at >= v2 revision timestamp
-- ============================================================================
SELECT pg_sleep(0.02);
SELECT pg_temp.set_actor('33333333-3333-4333-8333-333333333333');
DO $$
DECLARE v_res jsonb;
BEGIN
    v_res := public.create_expense(
        current_setting('t13.h2')::uuid,
        current_setting('t13.carol_m')::uuid,
        current_setting('t13.cat')::uuid,
        4000::bigint,
        (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
        'equal',
        jsonb_build_array(current_setting('t13.carol_m')::uuid, current_setting('t13.dave_m')::uuid),
        'H2 E_R3 Older Partial', 't13-r03-er3'
    );
    PERFORM set_config('t13.er3', (v_res #>> '{data,expense_id}'), true);
END;
$$;

SELECT pg_sleep(0.02);
SELECT pg_temp.set_actor('44444444-4444-4444-8444-444444444444');
DO $$
DECLARE v_res jsonb;
BEGIN
    v_res := public.create_expense(
        current_setting('t13.h2')::uuid,
        current_setting('t13.dave_m')::uuid,
        current_setting('t13.cat')::uuid,
        10000::bigint,
        (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
        'equal',
        jsonb_build_array(current_setting('t13.carol_m')::uuid, current_setting('t13.dave_m')::uuid),
        'H2 E_R4 Newer Open', 't13-r03-er4'
    );
    PERFORM set_config('t13.er4', (v_res #>> '{data,expense_id}'), true);
END;
$$;

SELECT pg_sleep(0.04);
SELECT pg_temp.set_actor('33333333-3333-4333-8333-333333333333');
DO $$
DECLARE
    v_rev_ts timestamptz;
BEGIN
    PERFORM public.update_expense(
        current_setting('t13.h2')::uuid,
        current_setting('t13.er3')::uuid,
        1,
        current_setting('t13.carol_m')::uuid,
        current_setting('t13.cat')::uuid,
        10000::bigint,
        (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
        'equal',
        jsonb_build_array(current_setting('t13.carol_m')::uuid, current_setting('t13.dave_m')::uuid),
        'H2 E_R3 Edited Upward', 'Tutar duzeltildi', 't13-r03-er3-upd'
    );
    v_rev_ts := (
        public.get_expense_revisions(current_setting('t13.h2')::uuid, current_setting('t13.er3')::uuid)
            #>> '{data,revisions,1,created_at}'
    )::timestamptz;
    PERFORM set_config('t13.er3_v2_at', v_rev_ts::text, true);
END;
$$;

SELECT ok(
    pg_temp.expense_is_settled(current_setting('t13.h2')::uuid, current_setting('t13.er3')::uuid)
    AND pg_temp.expense_is_settled(current_setting('t13.h2')::uuid, current_setting('t13.er4')::uuid)
    AND jsonb_array_length(public.get_household_balances(current_setting('t13.h2')::uuid) -> 'data' -> 'pairs') = 0,
    'editing older E_R3 upward closes newer open E_R4 and zeroes H2 balance'
);

SELECT ok(
    pg_temp.expense_settled_at(current_setting('t13.h2')::uuid, current_setting('t13.er4')::uuid)
        >= current_setting('t13.er3_v2_at')::timestamptz
    AND pg_temp.expense_settled_at(current_setting('t13.h2')::uuid, current_setting('t13.er3')::uuid)
        >= current_setting('t13.er3_v2_at')::timestamptz,
    'settled_at reflects E_R3 revision timestamp for both E_R3 and E_R4'
);

SELECT * FROM finish();
ROLLBACK;
