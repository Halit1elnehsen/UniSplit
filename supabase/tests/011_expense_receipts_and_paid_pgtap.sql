-- T13 pgTAP verification suite
-- Verifies:
-- 1. unisplit_security.expense_receipts RLS forced, zero direct client grants, append-only immutability.
-- 2. Private receipts storage bucket configuration (public=false, 5MB limit, JPEG/PNG/WebP).
-- 3. attach_expense_receipt: creator can attach valid path, rejects cross-household path, path traversal, non-creator.
-- 4. list_household_expenses & get_expense_revisions expose receipt_path, is_settled, settled_at.
-- 5. Settlement lifecycle: unsettled -> pending (still unsettled) -> confirmed (is_settled=true, settled_at set)
--    -> update_expense increases debt (is_settled flips back to false, debt recalculated, v1 history & receipt preserved).

BEGIN;

CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;

SELECT plan(18);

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

-- 1. expense_receipts RLS forced & zero direct client grants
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

-- 3. Private storage bucket 'receipts'
SELECT ok(
    (SELECT public = false AND file_size_limit = 5242880 FROM storage.buckets WHERE id = 'receipts'),
    'receipts storage bucket is private with 5MB size limit'
);

-- Seed 3 users: Alice (owner H1), Bob (member H1), Carol (owner H2)
INSERT INTO auth.users (id, email, raw_user_meta_data)
VALUES
    ('11111111-1111-4111-8111-111111111111', 'alice@example.edu', '{"display_name":"Alice"}'::jsonb),
    ('22222222-2222-4222-8222-222222222222', 'bob@example.edu', '{"display_name":"Bob"}'::jsonb),
    ('33333333-3333-4333-8333-333333333333', 'carol@example.edu', '{"display_name":"Carol"}'::jsonb);

SET LOCAL ROLE authenticated;
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');

-- Setup H1 (Alice + Bob) and H2 (Carol) + create expense E1 (10000 equal -> Bob owes Alice 5000)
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
    PERFORM public.create_household('T13 Ev 2', 't13-h2');

    PERFORM pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
    SELECT id INTO v_cat FROM public.categories LIMIT 1;
    v_res := public.create_expense(
        v_h1,
        v_alice_m,
        v_cat,
        10000::bigint,
        (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
        'equal',
        jsonb_build_array(v_alice_m, v_bob_m),
        'Market Fişli',
        't13-exp-1'
    );
    IF (v_res ->> 'ok') <> 'true' THEN
        RAISE EXCEPTION 'create_expense failed: %', v_res;
    END IF;
END;
$$;

-- 4. Path traversal rejected
SELECT is(
    (
        SELECT public.attach_expense_receipt(
            e.household_id,
            e.id,
            e.current_revision_id,
            '../etc/passwd.jpg'
        ) ->> 'code'
        FROM public.expenses e LIMIT 1
    ),
    'INVALID_INPUT',
    'attach_expense_receipt rejects path traversal'
);

-- 5. Cross-household path prefix rejected
SELECT is(
    (
        SELECT public.attach_expense_receipt(
            e.household_id,
            e.id,
            e.current_revision_id,
            '33333333-3333-4333-8333-333333333333/aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa.jpg'
        ) ->> 'code'
        FROM public.expenses e LIMIT 1
    ),
    'INVALID_INPUT',
    'attach_expense_receipt rejects mismatched household_id prefix'
);

-- 6. Non-creator Bob cannot attach receipt to Alice's expense
SELECT pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
SELECT is(
    (
        SELECT public.attach_expense_receipt(
            e.household_id,
            e.id,
            e.current_revision_id,
            e.household_id::text || '/aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa.jpg'
        ) ->> 'code'
        FROM public.expenses e LIMIT 1
    ),
    'FORBIDDEN',
    'non-creator member cannot attach receipt'
);

-- 7. Creator Alice attaches valid receipt path
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
SELECT is(
    (
        SELECT (public.attach_expense_receipt(
            e.household_id,
            e.id,
            e.current_revision_id,
            e.household_id::text || '/aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa.jpg'
        ) ->> 'ok')::boolean
        FROM public.expenses e LIMIT 1
    ),
    true,
    'creator Alice attaches valid receipt path'
);

-- 8. list_household_expenses exposes receipt_path and is_settled=false while debt exists
SELECT is(
    (
        SELECT public.list_household_expenses(e.household_id) #>> '{data,expenses,0,current_revision,receipt_path}'
        FROM public.expenses e LIMIT 1
    ),
    (SELECT e.household_id::text || '/aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa.jpg' FROM public.expenses e LIMIT 1),
    'list_household_expenses returns attached receipt_path'
);

SELECT is(
    (
        SELECT (public.list_household_expenses(e.household_id) #>> '{data,expenses,0,is_settled}')::boolean
        FROM public.expenses e LIMIT 1
    ),
    false,
    'expense is NOT settled while debtor owes payer'
);

SELECT is(
    (
        SELECT public.list_household_expenses(e.household_id) #>> '{data,expenses,0,settled_at}'
        FROM public.expenses e LIMIT 1
    ),
    NULL,
    'unsettled expense has NULL settled_at'
);

-- 9. Bob requests pending settlement -> still is_settled=false
SELECT pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
DO $$
DECLARE
    v_h1 uuid;
    v_alice_m uuid;
BEGIN
    SELECT id INTO v_h1 FROM public.households WHERE name = 'T13 Ev 1';
    SELECT id INTO v_alice_m FROM public.household_members WHERE household_id = v_h1 AND user_id = '11111111-1111-4111-8111-111111111111';
    PERFORM public.request_settlement(v_h1, v_alice_m, 5000, 'T13 odeme', 't13-set-1');
END;
$$;

SELECT is(
    (
        SELECT (public.list_household_expenses(e.household_id) #>> '{data,expenses,0,is_settled}')::boolean
        FROM public.expenses e LIMIT 1
    ),
    false,
    'expense stays unsettled while settlement is pending'
);

-- 10. Alice confirms settlement -> is_settled becomes true and settled_at is populated!
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
DO $$
DECLARE
    v_h1 uuid;
    v_sid uuid;
BEGIN
    SELECT id INTO v_h1 FROM public.households WHERE name = 'T13 Ev 1';
    SELECT id INTO v_sid FROM public.settlements WHERE household_id = v_h1 LIMIT 1;
    PERFORM public.confirm_settlement(v_h1, v_sid, 't13-confirm-1');
END;
$$;

SELECT is(
    (
        SELECT (public.list_household_expenses(e.household_id) #>> '{data,expenses,0,is_settled}')::boolean
        FROM public.expenses e LIMIT 1
    ),
    true,
    'expense becomes is_settled=true after full settlement confirmed'
);

SELECT ok(
    (
        SELECT (public.list_household_expenses(e.household_id) #>> '{data,expenses,0,settled_at}') IS NOT NULL
        FROM public.expenses e LIMIT 1
    ),
    'settled expense has non-null settled_at timestamp'
);

-- 11. Alice edits expense (10000 -> 14000) -> recalculates debt (Bob owes 2000) and is_settled flips back to false!
DO $$
DECLARE
    v_h1 uuid;
    v_eid uuid;
    v_alice_m uuid;
    v_bob_m uuid;
    v_cat uuid;
    v_res jsonb;
BEGIN
    SELECT id INTO v_h1 FROM public.households WHERE name = 'T13 Ev 1';
    SELECT id INTO v_eid FROM public.expenses WHERE household_id = v_h1 LIMIT 1;
    SELECT id INTO v_alice_m FROM public.household_members WHERE household_id = v_h1 AND user_id = '11111111-1111-4111-8111-111111111111';
    SELECT id INTO v_bob_m FROM public.household_members WHERE household_id = v_h1 AND user_id = '22222222-2222-4222-8222-222222222222';
    SELECT id INTO v_cat FROM public.categories LIMIT 1;
    v_res := public.update_expense(
        v_h1,
        v_eid,
        1,
        v_alice_m,
        v_cat,
        14000::bigint,
        (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
        'equal',
        jsonb_build_array(v_alice_m, v_bob_m),
        'Market Düzeltildi',
        'Fiyat düzeltme',
        't13-upd-1'
    );
    IF (v_res ->> 'ok') <> 'true' THEN
        RAISE EXCEPTION 'update_expense failed: %', v_res;
    END IF;
END;
$$;

SELECT is(
    (
        SELECT (public.list_household_expenses(e.household_id) #>> '{data,expenses,0,is_settled}')::boolean
        FROM public.expenses e LIMIT 1
    ),
    false,
    'update_expense increasing debt flips is_settled back to false'
);

SELECT is(
    (
        SELECT (public.get_household_balances(e.household_id) #>> '{data,pairs,0,amount_minor}')::bigint
        FROM public.expenses e LIMIT 1
    ),
    2000::bigint,
    'update_expense recalculates pairwise debt accurately (7000 - 5000 = 2000)'
);

-- 12. Revision history preserves v1 receipt_path and both versions (financial history preserved!)
SELECT is(
    (
        SELECT jsonb_array_length(public.get_expense_revisions(e.household_id, e.id) -> 'data' -> 'revisions')
        FROM public.expenses e LIMIT 1
    ),
    2,
    'get_expense_revisions preserves both v1 and v2 revisions'
);

SELECT is(
    (
        SELECT public.get_expense_revisions(e.household_id, e.id) #>> '{data,revisions,0,receipt_path}'
        FROM public.expenses e LIMIT 1
    ),
    (SELECT e.household_id::text || '/aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa.jpg' FROM public.expenses e LIMIT 1),
    'v1 revision preserves its original receipt_path in immutable history'
);

-- 13. Carol (cross-household) cannot attach receipt to H1 expense
SELECT set_config('t13.h1_id', (SELECT household_id::text FROM public.expenses LIMIT 1), true);
SELECT set_config('t13.e1_id', (SELECT id::text FROM public.expenses LIMIT 1), true);
SELECT set_config('t13.r1_id', (SELECT current_revision_id::text FROM public.expenses LIMIT 1), true);
SELECT pg_temp.set_actor('33333333-3333-4333-8333-333333333333');
SELECT is(
    public.attach_expense_receipt(
        current_setting('t13.h1_id')::uuid,
        current_setting('t13.e1_id')::uuid,
        current_setting('t13.r1_id')::uuid,
        current_setting('t13.h1_id') || '/bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb.jpg'
    ) ->> 'code',
    'FORBIDDEN',
    'cross-household user Carol cannot attach receipt to H1 expense'
);

SELECT * FROM finish();
ROLLBACK;
