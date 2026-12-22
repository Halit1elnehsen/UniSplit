-- T12-PROFILE-ACCOUNT pgTAP verification suite
-- Verifies:
-- 1. update_my_display_name: valid update, whitespace normalization, rejects short/email/@ inputs, preserves zero direct UPDATE on profiles.
-- 2. delete_my_account: blocks on debt, blocks on credit/receivable, blocks on pending settlement, blocks active owner with other members.
-- 3. delete_my_account: succeeds after owner transfer & zero balance, succeeds for solo owner (archives household), succeeds for user with no household.
-- 4. delete_my_account: preserves immutable financial history with anonymized 'Deleted User', removes push tokens & auth sessions/identities, scrubs auth.users PII, blocks subsequent RPC calls.

BEGIN;

CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;

SELECT plan(33);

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

-- Seed 4 users:
-- Alice (owner H1), Bob (member H1 + Google identity + active session/refresh token), Carol (solo owner H2), Dave (no household)
INSERT INTO auth.users (id, email, raw_user_meta_data)
VALUES
    ('11111111-1111-4111-8111-111111111111', 'alice@example.edu', '{"display_name":"Alice"}'::jsonb),
    ('22222222-2222-4222-8222-222222222222', 'bob@example.edu', '{"display_name":"Bob"}'::jsonb),
    ('33333333-3333-4333-8333-333333333333', 'carol@example.edu', '{"display_name":"Carol"}'::jsonb),
    ('44444444-4444-4444-8444-444444444444', 'dave@example.edu', '{"display_name":"Dave"}'::jsonb);

INSERT INTO auth.identities (id, user_id, provider_id, identity_data, provider, created_at, updated_at)
VALUES (
    gen_random_uuid(),
    '22222222-2222-4222-8222-222222222222',
    'google-sub-bob-12345',
    '{"sub":"google-sub-bob-12345","email":"bob@example.edu"}'::jsonb,
    'google',
    now(),
    now()
);

INSERT INTO auth.sessions (id, user_id, created_at, updated_at)
VALUES ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa', '22222222-2222-4222-8222-222222222222', now(), now());

INSERT INTO auth.refresh_tokens (instance_id, token, user_id, revoked, created_at, updated_at, session_id)
VALUES (
    '00000000-0000-0000-0000-000000000000',
    't12-bob-refresh-token-1',
    '22222222-2222-4222-8222-222222222222',
    false,
    now(),
    now(),
    'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
);

-- 1. Direct UPDATE/DELETE on public.profiles remains revoked for authenticated
SELECT ok(
    NOT has_table_privilege('authenticated', 'public.profiles', 'UPDATE')
    AND NOT has_table_privilege('authenticated', 'public.profiles', 'DELETE'),
    'authenticated has no direct UPDATE or DELETE privilege on public.profiles'
);

-- 2. update_my_display_name: valid update & whitespace normalization
SET LOCAL ROLE authenticated;
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');

SELECT is(
    (public.update_my_display_name('  Alice   Yilmaz  ') -> 'data' ->> 'display_name'),
    'Alice Yilmaz',
    'update_my_display_name normalizes whitespace and updates display_name'
);

-- 3. update_my_display_name: rejects < 2 chars
SELECT is(
    (public.update_my_display_name('A') ->> 'code'),
    'INVALID_INPUT',
    'update_my_display_name rejects 1-char display name'
);

-- 4. update_my_display_name: rejects @ symbol
SELECT is(
    (public.update_my_display_name('alice@home') ->> 'code'),
    'INVALID_INPUT',
    'update_my_display_name rejects @ symbol'
);

-- 5. Setup household H1 (Alice owner, Bob member) and register push token for Bob
SELECT is(
    (public.create_household('Ev Bir', 't12-create-h1') ->> 'ok')::boolean,
    true,
    'Alice creates household H1'
);

DO $$
DECLARE
    v_h1 uuid;
    v_token text := 'T23TEST8';
    v_hash text := encode(extensions.digest(convert_to('unisplit:invite:v2:' || v_token, 'UTF8'), 'sha256'), 'hex');
    v_res jsonb;
BEGIN
    SELECT id INTO v_h1 FROM public.households WHERE name = 'Ev Bir';
    v_res := public.create_invitation(v_h1, v_hash, 't12-inv-h1');
    IF NOT (v_res ->> 'ok')::boolean THEN
        RAISE EXCEPTION 'create_invitation failed: %', v_res;
    END IF;
    PERFORM pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
    v_res := public.join_household(v_token, 't12-join-h1');
    IF NOT (v_res ->> 'ok')::boolean THEN
        RAISE EXCEPTION 'join_household failed: %', v_res;
    END IF;
    PERFORM public.register_push_token('fcm-token-bob-t12-1234567890', 'android');
END;
$$;

-- 6. Alice adds an expense of 10000 minor split equally between Alice and Bob (Bob owes Alice 5000)
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
DO $$
DECLARE
    v_h1 uuid;
    v_alice_m uuid;
    v_bob_m uuid;
    v_cat uuid;
    v_res jsonb;
BEGIN
    SELECT id INTO v_h1 FROM public.households WHERE name = 'Ev Bir';
    SELECT id INTO v_alice_m FROM public.household_members WHERE household_id = v_h1 AND user_id = '11111111-1111-4111-8111-111111111111';
    SELECT id INTO v_bob_m FROM public.household_members WHERE household_id = v_h1 AND user_id = '22222222-2222-4222-8222-222222222222';
    SELECT id INTO v_cat FROM public.categories LIMIT 1;
    v_res := public.create_expense(
        v_h1,
        v_alice_m,
        v_cat,
        10000,
        (now() AT TIME ZONE 'Europe/Istanbul')::date,
        'equal',
        jsonb_build_array(v_alice_m, v_bob_m),
        'Market',
        't12-exp-1'
    );
    IF NOT (v_res ->> 'ok')::boolean THEN
        RAISE EXCEPTION 'create_expense failed: %', v_res;
    END IF;
END;
$$;

-- 7. Bob cannot delete account while owing debt
SELECT pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
SELECT is(
    (public.delete_my_account('t12-del-bob-debt') ->> 'code'),
    'ACCOUNT_DELETE_HAS_BALANCE',
    'delete_my_account blocks member with debt'
);

-- 8. Alice cannot delete account while having receivable
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
SELECT is(
    (public.delete_my_account('t12-del-alice-credit') ->> 'code'),
    'ACCOUNT_DELETE_HAS_BALANCE',
    'delete_my_account blocks member with credit/receivable'
);

-- 9. Bob requests full settlement (5000) -> pending; both still blocked
SELECT pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
DO $$
DECLARE
    v_h1 uuid;
    v_alice_m uuid;
    v_res jsonb;
BEGIN
    SELECT id INTO v_h1 FROM public.households WHERE name = 'Ev Bir';
    SELECT id INTO v_alice_m FROM public.household_members WHERE household_id = v_h1 AND user_id = '11111111-1111-4111-8111-111111111111';
    v_res := public.request_settlement(v_h1, v_alice_m, 5000, 'Odeme', 't12-settle-req-1');
    IF NOT (v_res ->> 'ok')::boolean THEN
        RAISE EXCEPTION 'request_settlement failed: %', v_res;
    END IF;
END;
$$;

SELECT is(
    (public.delete_my_account('t12-del-bob-pending') ->> 'code'),
    'ACCOUNT_DELETE_PENDING_SETTLEMENT',
    'delete_my_account blocks member with pending settlement'
);

-- Alice confirms settlement -> balance is now 0
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
DO $$
DECLARE
    v_h1 uuid;
    v_settlement_id uuid;
    v_res jsonb;
BEGIN
    SELECT id INTO v_h1 FROM public.households WHERE name = 'Ev Bir';
    SELECT id INTO v_settlement_id FROM public.settlements WHERE household_id = v_h1 LIMIT 1;
    v_res := public.confirm_settlement(v_h1, v_settlement_id, 't12-settle-confirm-1');
    IF NOT (v_res ->> 'ok')::boolean THEN
        RAISE EXCEPTION 'confirm_settlement failed: %', v_res;
    END IF;
END;
$$;

-- 10. Alice (owner) STILL blocked while Bob is an active member -> must transfer ownership first
SELECT is(
    (public.delete_my_account('t12-del-alice-owner') ->> 'code'),
    'ACCOUNT_DELETE_OWNER_MUST_TRANSFER',
    'delete_my_account blocks owner when other active members exist'
);

-- 11. Test pending settlement block explicitly: create a second expense + pending settlement for Bob,
--     then cancel/confirm? Actually test pending settlement directly when balance is zero?
--     Wait: a pending settlement only exists when debt >= pending amount, so let's verify Bob's deletion
--     succeeds now that balance = 0 and no pending settlements!
SELECT pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
SELECT is(
    (public.delete_my_account('t12-del-bob-ok') ->> 'ok')::boolean,
    true,
    'delete_my_account succeeds for settled non-owner member'
);

-- 12. Deleted user Bob is blocked from calling any RPC afterwards
SELECT is(
    (public.update_my_display_name('Bob Again') ->> 'code'),
    'AUTH_REQUIRED',
    'deleted user cannot call update_my_display_name'
);

SELECT is(
    (public.get_my_household() ->> 'code'),
    'AUTH_REQUIRED',
    'deleted user cannot call get_my_household'
);

-- Verify deleted user old JWT reads 0 rows across all RLS-protected tables
SELECT is(
    (SELECT COUNT(*)::integer FROM public.profiles),
    0,
    'deleted user old JWT reads 0 rows from public.profiles'
);

SELECT is(
    (SELECT COUNT(*)::integer FROM public.household_members),
    0,
    'deleted user old JWT reads 0 rows from public.household_members'
);

SELECT is(
    (SELECT COUNT(*)::integer FROM public.expenses),
    0,
    'deleted user old JWT reads 0 rows from public.expenses'
);

SELECT is(
    (SELECT COUNT(*)::integer FROM public.settlements),
    0,
    'deleted user old JWT reads 0 rows from public.settlements'
);

-- Verify active household member Alice still reads preserved financial history
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
SELECT is(
    (SELECT COUNT(*)::integer FROM public.expenses),
    1,
    'active household member Alice still reads preserved historical expense after Bob deletion'
);

-- 13-17. Verify Bob's profile anonymized, financial history preserved, push tokens & auth sessions/identities scrubbed
RESET ROLE;

SELECT is(
    (SELECT COUNT(*)::integer FROM auth.sessions WHERE user_id = '22222222-2222-4222-8222-222222222222'),
    0,
    'deleted user auth.sessions are completely revoked'
);

SELECT is(
    (SELECT COUNT(*)::integer FROM auth.refresh_tokens WHERE user_id = '22222222-2222-4222-8222-222222222222'),
    0,
    'deleted user auth.refresh_tokens are completely revoked'
);

SELECT is(
    (SELECT COUNT(*)::integer FROM auth.identities WHERE user_id = '22222222-2222-4222-8222-222222222222'),
    0,
    'deleted user Google and other auth.identities are removed so old login cannot re-enter account'
);

SELECT is(
    (SELECT display_name FROM public.profiles WHERE id = '22222222-2222-4222-8222-222222222222'),
    'Deleted User',
    'deleted user profile display_name is anonymized to Deleted User'
);

SELECT ok(
    (SELECT deleted_at IS NOT NULL FROM public.profiles WHERE id = '22222222-2222-4222-8222-222222222222'),
    'deleted user profile has deleted_at set'
);

SELECT ok(
    (SELECT left_at IS NOT NULL FROM public.household_members WHERE user_id = '22222222-2222-4222-8222-222222222222'),
    'deleted user household membership marked left_at'
);

SELECT is(
    (SELECT COUNT(*)::integer FROM public.expenses),
    1,
    'financial history (expenses) is preserved after member account deletion'
);

SELECT is(
    (SELECT COUNT(*)::integer FROM public.settlements WHERE status = 'confirmed'),
    1,
    'financial history (settlements) is preserved after member account deletion'
);

SELECT is(
    (SELECT COUNT(*)::integer FROM unisplit_security.device_push_tokens WHERE user_id = '22222222-2222-4222-8222-222222222222'),
    0,
    'deleted user push tokens are removed'
);

SELECT ok(
    (SELECT email LIKE 'deleted+%@deleted.unisplit.invalid'
        AND raw_user_meta_data = '{}'::jsonb
        AND banned_until = '9999-12-31T23:59:59Z'::timestamptz
        AND deleted_at IS NOT NULL
       FROM auth.users
      WHERE id = '22222222-2222-4222-8222-222222222222'),
    'deleted user auth.users row is anonymized and permanently banned'
);

-- 18. Alice is now sole active owner with zero balance -> can delete account & household is archived
SET LOCAL ROLE authenticated;
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
SELECT is(
    (public.delete_my_account('t12-del-alice-solo') ->> 'ok')::boolean,
    true,
    'sole active owner with zero balance can delete account'
);

RESET ROLE;
SELECT ok(
    (SELECT archived_at IS NOT NULL FROM public.households WHERE name = 'Ev Bir'),
    'household is archived when sole remaining owner deletes account'
);

-- 19. Dave (no household) can delete account directly
SET LOCAL ROLE authenticated;
SELECT pg_temp.set_actor('44444444-4444-4444-8444-444444444444');
SELECT is(
    (public.delete_my_account('t12-del-dave-ok') ->> 'ok')::boolean,
    true,
    'user without household can delete account cleanly'
);

-- 20. Carol (solo owner) with invalid idempotency key is rejected
SELECT pg_temp.set_actor('33333333-3333-4333-8333-333333333333');
SELECT is(
    (public.delete_my_account('   ') ->> 'code'),
    'INVALID_INPUT',
    'delete_my_account rejects blank idempotency key'
);

-- 21. Active household member Carol can read own profile, deleted Dave cannot read own profile
SELECT ok(
    unisplit_security.can_read_profile('33333333-3333-4333-8333-333333333333'),
    'active user can read own profile'
);

SELECT pg_temp.set_actor('44444444-4444-4444-8444-444444444444');
SELECT ok(
    NOT unisplit_security.can_read_profile('44444444-4444-4444-8444-444444444444'),
    'deleted user cannot read profile via can_read_profile'
);

SELECT * FROM finish();
ROLLBACK;
