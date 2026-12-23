BEGIN;

SELECT plan(10);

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

-- Provision 3 synthetic users (u1=owner, u2=member, u3=member)
INSERT INTO auth.users (id, instance_id, aud, role, email, encrypted_password, raw_user_meta_data, created_at, updated_at)
VALUES
    ('a7000000-0000-4000-8000-000000000001'::uuid, '00000000-0000-0000-0000-000000000000'::uuid, 'authenticated', 'authenticated', 't17.owner@example.test', 'x', '{"display_name":"T17 Owner"}'::jsonb, now(), now()),
    ('a7000000-0000-4000-8000-000000000002'::uuid, '00000000-0000-0000-0000-000000000000'::uuid, 'authenticated', 'authenticated', 't17.member@example.test', 'x', '{"display_name":"T17 Member"}'::jsonb, now(), now()),
    ('a7000000-0000-4000-8000-000000000003'::uuid, '00000000-0000-0000-0000-000000000000'::uuid, 'authenticated', 'authenticated', 't17.solo@example.test', 'x', '{"display_name":"T17 Solo"}'::jsonb, now(), now());

-- Give u1 an auth session and push token, then simulate sign-out later
INSERT INTO auth.sessions (id, user_id, created_at, updated_at)
VALUES ('a7000000-0000-4000-8000-000000000099'::uuid, 'a7000000-0000-4000-8000-000000000001'::uuid, now(), now());

SELECT pg_temp.set_actor('a7000000-0000-4000-8000-000000000001'::uuid);
SELECT public.register_push_token('t17_owner_push_token_1234567890', 'android', 'tr') AS r_reg \gset
SELECT public.create_household('T17 Ev', 't17-create-h1') AS r_h1 \gset
SELECT (:'r_h1'::jsonb #>> '{data,household_id}')::uuid AS h1_id \gset
SELECT (:'r_h1'::jsonb #>> '{data,member_id}')::uuid AS m1_id \gset

-- Invite u2 with 8-char code 'T17JOIN1'
SELECT encode(extensions.digest(convert_to('unisplit:invite:v2:T17JOIN1', 'UTF8'), 'sha256'), 'hex') AS inv_hash \gset
SELECT public.create_invitation(:'h1_id'::uuid, :'inv_hash', 't17-inv-1') AS r_inv \gset

SELECT pg_temp.set_actor('a7000000-0000-4000-8000-000000000002'::uuid);
SELECT public.join_household('T17JOIN1', 't17-join-u2') AS r_j2 \gset
SELECT (:'r_j2'::jsonb #>> '{data,member_id}')::uuid AS m2_id \gset

-- Simulate u1 (owner) signing out completely (push token unregistered + all auth.sessions revoked)
SELECT pg_temp.set_actor('a7000000-0000-4000-8000-000000000001'::uuid);
SELECT public.unregister_push_token('t17_owner_push_token_1234567890') AS r_unreg \gset
DELETE FROM auth.sessions WHERE user_id = 'a7000000-0000-4000-8000-000000000001'::uuid;

-- T01: While owner is signed out (0 sessions, 0 push tokens), non-owner u2 can create expenses and use household normally
SELECT pg_temp.set_actor('a7000000-0000-4000-8000-000000000002'::uuid);
SELECT (SELECT id FROM public.categories WHERE code = 'groceries') AS cat_id \gset
SELECT (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date AS today_ist \gset

SELECT public.create_expense(
    :'h1_id'::uuid,
    :'m2_id'::uuid,
    :'cat_id'::uuid,
    20000,
    :'today_ist'::date,
    'equal',
    jsonb_build_array(:'m1_id'::text, :'m2_id'::text),
    'Market while owner offline',
    't17-exp-offline-owner'
) AS r_exp_offline \gset

SELECT ok(
    (:'r_exp_offline'::jsonb ->> 'ok') = 'true'
    AND (SELECT count(*) = 1 FROM public.notifications WHERE household_id = :'h1_id'::uuid AND recipient_member_id = :'m1_id'::uuid AND event_type = 'expense_created')
    AND (public.list_household_expenses(:'h1_id'::uuid, 20, 0) ->> 'ok') = 'true'
    AND (public.get_household_balances(:'h1_id'::uuid) ->> 'ok') = 'true',
    'T01 non-owner member creates expense, lists expenses, reads balances, and queues notification while owner is signed out'
);

-- T02: Non-owner member can also create an expense where the signed-out owner is the payer
SELECT public.create_expense(
    :'h1_id'::uuid,
    :'m1_id'::uuid,
    :'cat_id'::uuid,
    40000,
    :'today_ist'::date,
    'equal',
    jsonb_build_array(:'m1_id'::text, :'m2_id'::text),
    'Bill paid by owner',
    't17-exp-owner-payer'
) AS r_exp_owner_payer \gset

SELECT ok(
    (:'r_exp_owner_payer'::jsonb ->> 'ok') = 'true'
    AND (SELECT signed_minor FROM unisplit_security.directed_balance(:'h1_id'::uuid, :'m2_id'::uuid, :'m1_id'::uuid)) = 10000,
    'T02 non-owner member creates expense with signed-out owner as payer and net balance computes accurately (u2 owes u1 10000)'
);

-- T03: Member u2 with open debt (10000) is blocked from leaving with reason = OPEN_BALANCE
SELECT public.leave_household(:'h1_id'::uuid, 't17-leave-u2-debt') AS r_leave_debt \gset
SELECT ok(
    (:'r_leave_debt'::jsonb ->> 'ok') = 'false'
    AND (:'r_leave_debt'::jsonb ->> 'code') = 'MEMBERSHIP_CONFLICT'
    AND (:'r_leave_debt'::jsonb ->> 'reason') = 'OPEN_BALANCE',
    'T03 leave_household blocks member with open debt using reason OPEN_BALANCE'
);

-- T04: Member u2 requests pending settlement (10000) -> blocked from leaving with reason = PENDING_SETTLEMENT
SELECT public.request_settlement(:'h1_id'::uuid, :'m1_id'::uuid, 10000, 'Clearing debt', 't17-req-set') AS r_set \gset
SELECT (:'r_set'::jsonb #>> '{data,settlement_id}')::uuid AS set_id \gset
SELECT public.leave_household(:'h1_id'::uuid, 't17-leave-u2-pending') AS r_leave_pending \gset
SELECT ok(
    (:'r_leave_pending'::jsonb ->> 'ok') = 'false'
    AND (:'r_leave_pending'::jsonb ->> 'code') = 'MEMBERSHIP_CONFLICT'
    AND (:'r_leave_pending'::jsonb ->> 'reason') = 'PENDING_SETTLEMENT',
    'T04 leave_household blocks member with pending settlement using reason PENDING_SETTLEMENT'
);

-- T05: Owner confirms settlement (all balances now 0), then owner tries to leave while u2 is still active -> OWNER_MUST_TRANSFER
SELECT pg_temp.set_actor('a7000000-0000-4000-8000-000000000001'::uuid);
SELECT public.confirm_settlement(:'h1_id'::uuid, :'set_id'::uuid, 't17-conf-set') AS r_conf \gset
SELECT public.leave_household(:'h1_id'::uuid, 't17-leave-owner-blocked') AS r_leave_owner \gset
SELECT ok(
    (:'r_conf'::jsonb ->> 'ok') = 'true'
    AND (:'r_leave_owner'::jsonb ->> 'ok') = 'false'
    AND (:'r_leave_owner'::jsonb ->> 'code') = 'MEMBERSHIP_CONFLICT'
    AND (:'r_leave_owner'::jsonb ->> 'reason') = 'OWNER_MUST_TRANSFER',
    'T05 leave_household blocks owner with other active members using reason OWNER_MUST_TRANSFER'
);

-- T06: Owner transfers ownership to u2 -> former owner (u1, now member, 0 debt) leaves cleanly
SELECT public.transfer_ownership(:'h1_id'::uuid, :'m2_id'::uuid, 't17-xfer-1') AS r_xfer \gset
SELECT public.leave_household(:'h1_id'::uuid, 't17-leave-u1-ok') AS r_leave_u1 \gset
SELECT ok(
    (:'r_xfer'::jsonb ->> 'ok') = 'true'
    AND (:'r_leave_u1'::jsonb ->> 'ok') = 'true'
    AND (:'r_leave_u1'::jsonb #>> '{data,left}') = 'true'
    AND (:'r_leave_u1'::jsonb #>> '{data,household_archived}') = 'false'
    AND (public.get_my_household() ->> 'code') = 'NOT_FOUND',
    'T06 former owner leaves cleanly after ownership transfer and loses active household membership'
);

-- T07: Idempotency replay of u1 leave_household returns the same ok=true response
SELECT public.leave_household(:'h1_id'::uuid, 't17-leave-u1-ok') AS r_leave_u1_replay \gset
SELECT ok(
    (:'r_leave_u1_replay'::jsonb ->> 'ok') = 'true'
    AND (:'r_leave_u1_replay'::jsonb #>> '{data,member_id}') = :'m1_id'::text,
    'T07 leave_household idempotent replay returns original success payload'
);

-- T08: New owner u2 (now sole active member, 0 balance, 0 pending) leaves cleanly and archives household while preserving financial history
SELECT pg_temp.set_actor('a7000000-0000-4000-8000-000000000002'::uuid);
SELECT public.leave_household(:'h1_id'::uuid, 't17-leave-u2-solo-owner') AS r_leave_solo \gset
SELECT ok(
    (:'r_leave_solo'::jsonb ->> 'ok') = 'true'
    AND (:'r_leave_solo'::jsonb #>> '{data,left}') = 'true'
    AND (:'r_leave_solo'::jsonb #>> '{data,household_archived}') = 'true'
    AND (SELECT archived_at IS NOT NULL FROM public.households WHERE id = :'h1_id'::uuid)
    AND (SELECT count(*) = 2 FROM public.expenses WHERE household_id = :'h1_id'::uuid)
    AND (public.get_my_household() ->> 'code') = 'NOT_FOUND',
    'T08 sole active owner leaves cleanly, archives household, and preserves financial history'
);

-- T09: Brand-new solo owner u3 creates household and leaves immediately -> archived cleanly
SELECT pg_temp.set_actor('a7000000-0000-4000-8000-000000000003'::uuid);
SELECT public.create_household('T17 Solo Ev', 't17-create-h2') AS r_h2 \gset
SELECT (:'r_h2'::jsonb #>> '{data,household_id}')::uuid AS h2_id \gset
SELECT public.leave_household(:'h2_id'::uuid, 't17-leave-u3-solo') AS r_leave_u3 \gset
SELECT ok(
    (:'r_leave_u3'::jsonb ->> 'ok') = 'true'
    AND (:'r_leave_u3'::jsonb #>> '{data,household_archived}') = 'true'
    AND (SELECT archived_at IS NOT NULL FROM public.households WHERE id = :'h2_id'::uuid),
    'T09 solo owner in brand-new household leaves cleanly and archives household'
);

-- T10: Privileges on leave_household remain authenticated-only and public table count stays 18
SELECT ok(
    has_function_privilege('authenticated', 'public.leave_household(uuid, text)', 'EXECUTE')
    AND NOT has_function_privilege('anon', 'public.leave_household(uuid, text)', 'EXECUTE')
    AND (SELECT count(*) = 18 FROM pg_tables WHERE schemaname = 'public'),
    'T10 leave_household privileges remain authenticated-only and public table count stays 18'
);

SELECT * FROM finish();
ROLLBACK;
