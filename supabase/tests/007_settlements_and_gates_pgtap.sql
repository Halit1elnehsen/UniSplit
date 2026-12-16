BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;
SET LOCAL search_path = public, extensions;
SELECT plan(25);

-- Synthetic users: u1 (owner), u2 (member), u3 (member) in House A; u4 (outsider) in House B
INSERT INTO auth.users (id, instance_id, aud, role, email, encrypted_password, created_at, updated_at)
SELECT md5('t08-u' || n)::uuid, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated',
       't08-u' || n || '@example.invalid', 'not_a_real_hash', now(), now()
FROM generate_series(1, 4) n;

INSERT INTO public.households (id, name, created_by) VALUES
    (md5('t08-h1')::uuid, 'T08 House A', md5('t08-u1')::uuid),
    (md5('t08-h2')::uuid, 'T08 House B', md5('t08-u4')::uuid);

INSERT INTO public.household_members (id, household_id, user_id, role, joined_at, left_at) VALUES
    ('30000000-0000-4000-8000-000000000001'::uuid, md5('t08-h1')::uuid, md5('t08-u1')::uuid, 'owner', '2026-01-01', NULL),
    ('30000000-0000-4000-8000-000000000002'::uuid, md5('t08-h1')::uuid, md5('t08-u2')::uuid, 'member', '2026-01-01', NULL),
    ('30000000-0000-4000-8000-000000000003'::uuid, md5('t08-h1')::uuid, md5('t08-u3')::uuid, 'member', '2026-01-01', NULL),
    ('40000000-0000-4000-8000-000000000001'::uuid, md5('t08-h2')::uuid, md5('t08-u4')::uuid, 'owner', '2026-01-01', NULL);

CREATE FUNCTION pg_temp.call_as(p_user integer, p_sql text)
RETURNS jsonb LANGUAGE plpgsql AS $$
DECLARE
    v_res jsonb;
    v_prev text := current_user;
BEGIN
    PERFORM set_config('request.jwt.claim.sub', md5('t08-u' || p_user)::uuid::text, true);
    PERFORM set_config('request.jwt.claims', jsonb_build_object(
        'sub', md5('t08-u' || p_user)::uuid, 'role', 'authenticated', 'is_anonymous', false
    )::text, true);
    PERFORM set_config('role', 'authenticated', true);
    EXECUTE p_sql INTO v_res;
    PERFORM set_config('role', v_prev, true);
    RETURN v_res;
END;
$$;

-- T01: All 10 T08 RPCs hardened SECURITY DEFINER + authenticated only; internal helper revoked
SELECT ok(
    (SELECT count(*) = 10
       FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
      WHERE n.nspname = 'public'
        AND p.proname IN (
            'request_settlement', 'confirm_settlement', 'reject_settlement', 'cancel_settlement',
            'request_settlement_correction', 'approve_settlement_correction', 'list_household_settlements',
            'leave_household', 'update_expense', 'cancel_expense'
        )
        AND p.prosecdef = true
        AND p.proowner = 'postgres'::regrole
        AND coalesce(p.proconfig @> ARRAY['search_path=""'], false)
        AND has_function_privilege('authenticated', p.oid, 'EXECUTE')
        AND NOT has_function_privilege('anon', p.oid, 'EXECUTE')
        AND NOT has_function_privilege('public', p.oid, 'EXECUTE'))
    AND NOT has_function_privilege('authenticated', 'unisplit_security.verify_household_reservations(uuid)', 'EXECUTE'),
    'T01 all T08 RPCs are hardened SECURITY DEFINER and authenticated-only'
);

-- Seed initial expense: u1 pays 200 split equally between u1 (100) and u2 (100) => u2 owes u1 100
SELECT pg_temp.call_as(
    1,
    format(
        $$SELECT public.create_expense(%L::uuid, '30000000-0000-4000-8000-000000000001'::uuid, (SELECT id FROM public.categories WHERE code='groceries'), 200, %L::date, 'equal', '["30000000-0000-4000-8000-000000000001","30000000-0000-4000-8000-000000000002"]'::jsonb, 'Init', 't08-exp-1')$$,
        md5('t08-h1')::uuid,
        (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date
    )
) AS r_seed \gset

-- T02: Partial settlement request (40 of 100) reserves capacity without reducing debt
SELECT pg_temp.call_as(2, format($$SELECT public.request_settlement(%L::uuid, '30000000-0000-4000-8000-000000000001'::uuid, 40, 'Part 1', 't08-req-1')$$, md5('t08-h1')::uuid)) AS r_t02 \gset
SELECT ok(
    (:'r_t02'::jsonb ->> 'ok') = 'true'
    AND (SELECT signed_minor FROM unisplit_security.directed_balance(md5('t08-h1')::uuid, '30000000-0000-4000-8000-000000000002'::uuid, '30000000-0000-4000-8000-000000000001'::uuid)) = 100
    AND (SELECT available_minor FROM unisplit_security.payment_capacity(md5('t08-h1')::uuid, '30000000-0000-4000-8000-000000000002'::uuid, '30000000-0000-4000-8000-000000000001'::uuid)) = 60,
    'T02 partial pending settlement reserves capacity without reducing debt'
);

-- T03: Second request exceeding remaining capacity (61 > 60) rejected
SELECT is(
    pg_temp.call_as(2, format($$SELECT public.request_settlement(%L::uuid, '30000000-0000-4000-8000-000000000001'::uuid, 61, 'Over', 't08-req-over')$$, md5('t08-h1')::uuid)) ->> 'code',
    'PAYMENT_EXCEEDS_DEBT',
    'T03 settlement exceeding available reserved capacity rejected'
);

-- T04: Payer cannot confirm own settlement; receiver cannot cancel payer's settlement
SELECT ok(
    (pg_temp.call_as(2, format($$SELECT public.confirm_settlement(%L::uuid, %L::uuid, 't08-self-conf')$$, md5('t08-h1')::uuid, (SELECT id FROM public.settlements WHERE household_id = md5('t08-h1')::uuid LIMIT 1))) ->> 'code') = 'FORBIDDEN'
    AND (pg_temp.call_as(1, format($$SELECT public.cancel_settlement(%L::uuid, %L::uuid, 'no', 't08-recv-can')$$, md5('t08-h1')::uuid, (SELECT id FROM public.settlements WHERE household_id = md5('t08-h1')::uuid LIMIT 1))) ->> 'code') = 'FORBIDDEN',
    'T04 payer cannot confirm and receiver cannot cancel pending settlement'
);

-- T05: Payer cancels pending settlement -> reservation released, debt unchanged
SELECT pg_temp.call_as(2, format($$SELECT public.cancel_settlement(%L::uuid, %L::uuid, 'typo', 't08-can-1')$$, md5('t08-h1')::uuid, (SELECT id FROM public.settlements WHERE household_id = md5('t08-h1')::uuid AND status = 'pending' LIMIT 1))) AS r_t05 \gset
SELECT ok(
    (:'r_t05'::jsonb ->> 'ok') = 'true'
    AND (SELECT available_minor FROM unisplit_security.payment_capacity(md5('t08-h1')::uuid, '30000000-0000-4000-8000-000000000002'::uuid, '30000000-0000-4000-8000-000000000001'::uuid)) = 100,
    'T05 payer cancel releases reservation with zero debt change'
);

-- T06: Receiver rejects pending settlement -> reservation released, debt unchanged
SELECT pg_temp.call_as(2, format($$SELECT public.request_settlement(%L::uuid, '30000000-0000-4000-8000-000000000001'::uuid, 40, 'Retry', 't08-req-2')$$, md5('t08-h1')::uuid)) AS r_t06a \gset
SELECT pg_temp.call_as(1, format($$SELECT public.reject_settlement(%L::uuid, %L::uuid, 'not received', 't08-rej-1')$$, md5('t08-h1')::uuid, (SELECT id FROM public.settlements WHERE household_id = md5('t08-h1')::uuid AND status = 'pending' LIMIT 1))) AS r_t06b \gset
SELECT ok(
    (:'r_t06a'::jsonb ->> 'ok') = 'true'
    AND (:'r_t06b'::jsonb ->> 'ok') = 'true'
    AND (SELECT available_minor FROM unisplit_security.payment_capacity(md5('t08-h1')::uuid, '30000000-0000-4000-8000-000000000002'::uuid, '30000000-0000-4000-8000-000000000001'::uuid)) = 100,
    'T06 receiver reject releases reservation with zero debt change'
);

-- T07: Receiver confirms partial settlement (40) -> debt drops from 100 to 60
SELECT pg_temp.call_as(2, format($$SELECT public.request_settlement(%L::uuid, '30000000-0000-4000-8000-000000000001'::uuid, 40, 'Part', 't08-req-3')$$, md5('t08-h1')::uuid)) AS r_t07a \gset
SELECT pg_temp.call_as(1, format($$SELECT public.confirm_settlement(%L::uuid, %L::uuid, 't08-conf-1')$$, md5('t08-h1')::uuid, (SELECT id FROM public.settlements WHERE household_id = md5('t08-h1')::uuid AND status = 'pending' LIMIT 1))) AS r_t07b \gset
SELECT ok(
    (:'r_t07a'::jsonb ->> 'ok') = 'true'
    AND (:'r_t07b'::jsonb ->> 'ok') = 'true'
    AND (SELECT signed_minor FROM unisplit_security.directed_balance(md5('t08-h1')::uuid, '30000000-0000-4000-8000-000000000002'::uuid, '30000000-0000-4000-8000-000000000001'::uuid)) = 60,
    'T07 confirmed partial settlement reduces pairwise debt to 60'
);

-- T08: Confirm remaining 60 -> pairwise debt drops to 0
SELECT pg_temp.call_as(2, format($$SELECT public.request_settlement(%L::uuid, '30000000-0000-4000-8000-000000000001'::uuid, 60, 'Rest', 't08-req-4')$$, md5('t08-h1')::uuid)) AS r_t08a \gset
SELECT pg_temp.call_as(1, format($$SELECT public.confirm_settlement(%L::uuid, %L::uuid, 't08-conf-2')$$, md5('t08-h1')::uuid, (SELECT id FROM public.settlements WHERE household_id = md5('t08-h1')::uuid AND status = 'pending' LIMIT 1))) AS r_t08b \gset
SELECT ok(
    (:'r_t08a'::jsonb ->> 'ok') = 'true'
    AND (:'r_t08b'::jsonb ->> 'ok') = 'true'
    AND (SELECT signed_minor FROM unisplit_security.directed_balance(md5('t08-h1')::uuid, '30000000-0000-4000-8000-000000000002'::uuid, '30000000-0000-4000-8000-000000000001'::uuid)) = 0,
    'T08 full remaining settlement brings pairwise debt to 0'
);

-- T09: Bilateral correction request (1 approval) creates zero financial effect
SELECT pg_temp.call_as(1, format($$SELECT public.request_settlement_correction(%L::uuid, %L::uuid, 'wrong amount', 't08-corr-1')$$, md5('t08-h1')::uuid, (SELECT id FROM public.settlements WHERE household_id = md5('t08-h1')::uuid AND status = 'confirmed' AND amount_minor = 60 LIMIT 1))) AS r_t09 \gset
SELECT ok(
    (:'r_t09'::jsonb ->> 'ok') = 'true'
    AND (SELECT signed_minor FROM unisplit_security.directed_balance(md5('t08-h1')::uuid, '30000000-0000-4000-8000-000000000002'::uuid, '30000000-0000-4000-8000-000000000001'::uuid)) = 0
    AND (SELECT count(*) = 0 FROM public.settlement_reversals WHERE household_id = md5('t08-h1')::uuid),
    'T09 single-party correction request has zero financial effect'
);

-- T10: Same party cannot approve twice
SELECT is(
    pg_temp.call_as(1, format($$SELECT public.approve_settlement_correction(%L::uuid, %L::uuid, 't08-dup-app')$$, md5('t08-h1')::uuid, (SELECT id FROM public.settlement_corrections WHERE household_id = md5('t08-h1')::uuid LIMIT 1))) ->> 'code',
    'FORBIDDEN',
    'T10 same party cannot provide second approval'
);

-- T11: Second distinct party approves -> single full reversal created and debt restored to 60
SELECT pg_temp.call_as(2, format($$SELECT public.approve_settlement_correction(%L::uuid, %L::uuid, 't08-app-2')$$, md5('t08-h1')::uuid, (SELECT id FROM public.settlement_corrections WHERE household_id = md5('t08-h1')::uuid LIMIT 1))) AS r_t11 \gset
SELECT ok(
    (:'r_t11'::jsonb ->> 'ok') = 'true'
    AND (SELECT count(*) = 1 FROM public.settlement_reversals WHERE household_id = md5('t08-h1')::uuid AND amount_minor = 60)
    AND (SELECT signed_minor FROM unisplit_security.directed_balance(md5('t08-h1')::uuid, '30000000-0000-4000-8000-000000000002'::uuid, '30000000-0000-4000-8000-000000000001'::uuid)) = 60,
    'T11 second distinct party approval creates full reversal and restores debt to 60'
);

-- T12: Already reversed settlement cannot be corrected again
SELECT is(
    pg_temp.call_as(2, format($$SELECT public.request_settlement_correction(%L::uuid, %L::uuid, 'again', 't08-corr-again')$$, md5('t08-h1')::uuid, (SELECT id FROM public.settlements WHERE household_id = md5('t08-h1')::uuid AND status = 'confirmed' AND amount_minor = 60 LIMIT 1))) ->> 'code',
    'INVALID_INPUT',
    'T12 already reversed settlement cannot be reversed again'
);

-- Create pending reservation of 60 (u2 -> u1) for T13..T16 gate tests
SELECT pg_temp.call_as(2, format($$SELECT public.request_settlement(%L::uuid, '30000000-0000-4000-8000-000000000001'::uuid, 60, 'Pending lock', 't08-req-lock')$$, md5('t08-h1')::uuid)) AS r_lock \gset

-- T13: update_expense with stale expected_version returns VERSION_CONFLICT
SELECT is(
    pg_temp.call_as(1, format($$SELECT public.update_expense(%L::uuid, %L::uuid, 99, '30000000-0000-4000-8000-000000000001'::uuid, (SELECT id FROM public.categories WHERE code='groceries'), 220, %L::date, 'equal', '["30000000-0000-4000-8000-000000000001","30000000-0000-4000-8000-000000000002"]'::jsonb, 'Upd', 'fix', 't08-upd-ver')$$, md5('t08-h1')::uuid, (SELECT id FROM public.expenses WHERE household_id = md5('t08-h1')::uuid LIMIT 1), (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) ->> 'code',
    'VERSION_CONFLICT',
    'T13 update_expense rejects stale expected_version with VERSION_CONFLICT'
);

-- T14: update_expense by non-creator returns FORBIDDEN
SELECT is(
    pg_temp.call_as(2, format($$SELECT public.update_expense(%L::uuid, %L::uuid, 1, '30000000-0000-4000-8000-000000000001'::uuid, (SELECT id FROM public.categories WHERE code='groceries'), 220, %L::date, 'equal', '["30000000-0000-4000-8000-000000000001","30000000-0000-4000-8000-000000000002"]'::jsonb, 'Upd', 'fix', 't08-upd-forb')$$, md5('t08-h1')::uuid, (SELECT id FROM public.expenses WHERE household_id = md5('t08-h1')::uuid LIMIT 1), (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) ->> 'code',
    'FORBIDDEN',
    'T14 update_expense enforces creator-only permission'
);

-- T15: update_expense reducing debt below pending reservation returns PENDING_CONFLICT and rolls back
SELECT pg_temp.call_as(1, format($$SELECT public.update_expense(%L::uuid, %L::uuid, 1, '30000000-0000-4000-8000-000000000001'::uuid, (SELECT id FROM public.categories WHERE code='groceries'), 100, %L::date, 'equal', '["30000000-0000-4000-8000-000000000001","30000000-0000-4000-8000-000000000002"]'::jsonb, 'Lower', 'fix', 't08-upd-pend')$$, md5('t08-h1')::uuid, (SELECT id FROM public.expenses WHERE household_id = md5('t08-h1')::uuid LIMIT 1), (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) AS r_t15 \gset
SELECT ok(
    (:'r_t15'::jsonb ->> 'code') = 'PENDING_CONFLICT'
    AND (SELECT count(*) = 1 FROM public.expense_revisions WHERE household_id = md5('t08-h1')::uuid),
    'T15 update_expense invalidating pending reservation returns PENDING_CONFLICT cleanly'
);

-- T16: cancel_expense invalidating pending reservation returns PENDING_CONFLICT and rolls back
SELECT pg_temp.call_as(1, format($$SELECT public.cancel_expense(%L::uuid, %L::uuid, 1, 'cancel try', 't08-can-pend')$$, md5('t08-h1')::uuid, (SELECT id FROM public.expenses WHERE household_id = md5('t08-h1')::uuid LIMIT 1))) AS r_t16 \gset
SELECT ok(
    (:'r_t16'::jsonb ->> 'code') = 'PENDING_CONFLICT'
    AND (SELECT count(*) = 1 FROM public.expense_revisions WHERE household_id = md5('t08-h1')::uuid),
    'T16 cancel_expense invalidating pending reservation returns PENDING_CONFLICT cleanly'
);

-- T17: After cancelling pending settlement, update_expense (v1->v2) succeeds cleanly
SELECT pg_temp.call_as(2, format($$SELECT public.cancel_settlement(%L::uuid, %L::uuid, 'release', 't08-can-rel')$$, md5('t08-h1')::uuid, (SELECT id FROM public.settlements WHERE household_id = md5('t08-h1')::uuid AND status = 'pending' LIMIT 1))) AS r_t17a \gset
SELECT pg_temp.call_as(1, format($$SELECT public.update_expense(%L::uuid, %L::uuid, 1, '30000000-0000-4000-8000-000000000001'::uuid, (SELECT id FROM public.categories WHERE code='groceries'), 160, %L::date, 'equal', '["30000000-0000-4000-8000-000000000001","30000000-0000-4000-8000-000000000002"]'::jsonb, 'Lower', 'adjusted', 't08-upd-ok')$$, md5('t08-h1')::uuid, (SELECT id FROM public.expenses WHERE household_id = md5('t08-h1')::uuid LIMIT 1), (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) AS r_t17b \gset
SELECT ok(
    (:'r_t17a'::jsonb ->> 'ok') = 'true'
    AND (:'r_t17b'::jsonb ->> 'ok') = 'true'
    AND (SELECT signed_minor FROM unisplit_security.directed_balance(md5('t08-h1')::uuid, '30000000-0000-4000-8000-000000000002'::uuid, '30000000-0000-4000-8000-000000000001'::uuid)) = 40,
    'T17 update_expense succeeds once pending reservation is released and updates debt'
);

-- T18: Clear remaining 40 debt and verify cancel_expense works when no pending conflict exists
SELECT pg_temp.call_as(2, format($$SELECT public.request_settlement(%L::uuid, '30000000-0000-4000-8000-000000000001'::uuid, 40, 'Clear', 't08-req-clr')$$, md5('t08-h1')::uuid)) AS r_t18a \gset
SELECT pg_temp.call_as(1, format($$SELECT public.confirm_settlement(%L::uuid, %L::uuid, 't08-conf-clr')$$, md5('t08-h1')::uuid, (SELECT id FROM public.settlements WHERE household_id = md5('t08-h1')::uuid AND status = 'pending' LIMIT 1))) AS r_t18b \gset
SELECT pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, '30000000-0000-4000-8000-000000000001'::uuid, (SELECT id FROM public.categories WHERE code='other'), 100, %L::date, 'equal', '["30000000-0000-4000-8000-000000000001","30000000-0000-4000-8000-000000000003"]'::jsonb, 'Temp', 't08-exp-tmp')$$, md5('t08-h1')::uuid, (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) AS r_t18c \gset
SELECT pg_temp.call_as(1, format($$SELECT public.cancel_expense(%L::uuid, %L::uuid, 1, 'mistake', 't08-can-exp-ok')$$, md5('t08-h1')::uuid, (:'r_t18c'::jsonb #>> '{data,expense_id}')::uuid)) AS r_t18d \gset
SELECT ok(
    (:'r_t18a'::jsonb ->> 'ok') = 'true'
    AND (:'r_t18b'::jsonb ->> 'ok') = 'true'
    AND (:'r_t18c'::jsonb ->> 'ok') = 'true'
    AND (:'r_t18d'::jsonb ->> 'ok') = 'true',
    'T18 cancel_expense succeeds cleanly when no pending reservation is violated'
);

-- T19: leave_household blocked for owner (u1)
SELECT is(
    pg_temp.call_as(1, format($$SELECT public.leave_household(%L::uuid, 't08-leave-owner')$$, md5('t08-h1')::uuid)) ->> 'code',
    'MEMBERSHIP_CONFLICT',
    'T19 owner cannot leave without transferring ownership'
);

-- T20: Member u2 with 0 pairwise debt and 0 pending settlements leaves cleanly
SELECT pg_temp.call_as(2, format($$SELECT public.leave_household(%L::uuid, 't08-leave-u2')$$, md5('t08-h1')::uuid)) AS r_t20 \gset
SELECT ok(
    (:'r_t20'::jsonb ->> 'ok') = 'true'
    AND (pg_temp.call_as(2, format($$SELECT public.list_household_settlements(%L::uuid, 50, 0)$$, md5('t08-h1')::uuid)) ->> 'code') = 'FORBIDDEN',
    'T20 zero-debt non-owner leaves cleanly and loses active RPC access'
);

-- T21: Correction request blocked when one party (u2) has departed (A3 approved decision)
SELECT is(
    pg_temp.call_as(1, format($$SELECT public.request_settlement_correction(%L::uuid, %L::uuid, 'after leave', 't08-corr-left')$$, md5('t08-h1')::uuid, (SELECT id FROM public.settlements WHERE household_id = md5('t08-h1')::uuid AND status = 'confirmed' AND amount_minor = 40 LIMIT 1))) ->> 'code',
    'MEMBERSHIP_CONFLICT',
    'T21 correction request blocked when a party has departed the household'
);

-- T22: Direct client writes remain revoked and get_monthly_report remains closed for T10
SELECT ok(
    NOT has_table_privilege('authenticated', 'public.settlements', 'INSERT,UPDATE,DELETE')
    AND NOT has_table_privilege('authenticated', 'public.settlement_corrections', 'INSERT,UPDATE,DELETE')
    AND NOT has_table_privilege('authenticated', 'public.correction_approvals', 'INSERT,UPDATE,DELETE')
    AND NOT has_table_privilege('authenticated', 'public.settlement_reversals', 'INSERT,UPDATE,DELETE')
    AND NOT EXISTS (
        SELECT 1 FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
         WHERE n.nspname = 'public' AND p.proname = 'get_monthly_report'
           AND (has_function_privilege('anon', p.oid, 'EXECUTE')
                OR has_function_privilege('authenticated', p.oid, 'EXECUTE'))
    ),
    'T22 direct settlement writes remain revoked and get_monthly_report remains closed'
);

-- T23 (T08-R01 Scenario 1): Counter-expense via create_expense that would invalidate a pending
-- settlement reservation returns PENDING_CONFLICT and rolls back completely.
SELECT pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, '30000000-0000-4000-8000-000000000001'::uuid, (SELECT id FROM public.categories WHERE code='groceries'), 200, %L::date, 'equal', '["30000000-0000-4000-8000-000000000001","30000000-0000-4000-8000-000000000003"]'::jsonb, 'u3 owes u1 100', 't08-r01-s1-init')$$, md5('t08-h1')::uuid, (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) AS r_t23a \gset
SELECT pg_temp.call_as(3, format($$SELECT public.request_settlement(%L::uuid, '30000000-0000-4000-8000-000000000001'::uuid, 60, 'Pending 60', 't08-r01-s1-req')$$, md5('t08-h1')::uuid)) AS r_t23b \gset
SELECT count(*)::int AS exp_before_t23 FROM public.expenses WHERE household_id = md5('t08-h1')::uuid \gset
SELECT pg_temp.call_as(3, format($$SELECT public.create_expense(%L::uuid, '30000000-0000-4000-8000-000000000003'::uuid, (SELECT id FROM public.categories WHERE code='groceries'), 200, %L::date, 'equal', '["30000000-0000-4000-8000-000000000001","30000000-0000-4000-8000-000000000003"]'::jsonb, 'Counter 200', 't08-r01-s1-counter')$$, md5('t08-h1')::uuid, (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) AS r_t23c \gset
SELECT ok(
    (:'r_t23a'::jsonb ->> 'ok') = 'true'
    AND (:'r_t23b'::jsonb ->> 'ok') = 'true'
    AND (:'r_t23c'::jsonb ->> 'code') = 'PENDING_CONFLICT'
    AND (SELECT count(*)::int FROM public.expenses WHERE household_id = md5('t08-h1')::uuid) = :exp_before_t23
    AND (SELECT available_minor FROM unisplit_security.payment_capacity(md5('t08-h1')::uuid, '30000000-0000-4000-8000-000000000003'::uuid, '30000000-0000-4000-8000-000000000001'::uuid)) = 40,
    'T23 counter-expense create_expense invalidating pending reservation returns PENDING_CONFLICT and rolls back'
);

-- T24 (T08-R01 Scenario 2): Bilateral reversal via approve_settlement_correction that would
-- invalidate a reverse-direction pending settlement returns PENDING_CONFLICT and rolls back completely.
-- Confirm u3->u1 60 + confirm remaining 40 (total 100 confirmed), then u3 pays 200 equal (u1 owes u3 100),
-- u1 requests pending 60 to u3, u3 requests correction on the 60 settlement -> u1 approve must return PENDING_CONFLICT!
SELECT pg_temp.call_as(1, format($$SELECT public.confirm_settlement(%L::uuid, %L::uuid, 't08-r01-s2-conf1')$$, md5('t08-h1')::uuid, (:'r_t23b'::jsonb #>> '{data,settlement_id}')::uuid)) AS r_t24a \gset
SELECT pg_temp.call_as(3, format($$SELECT public.request_settlement(%L::uuid, '30000000-0000-4000-8000-000000000001'::uuid, 40, 'Rest 40', 't08-r01-s2-req2')$$, md5('t08-h1')::uuid)) AS r_t24b \gset
SELECT pg_temp.call_as(1, format($$SELECT public.confirm_settlement(%L::uuid, %L::uuid, 't08-r01-s2-conf2')$$, md5('t08-h1')::uuid, (:'r_t24b'::jsonb #>> '{data,settlement_id}')::uuid)) AS r_t24c \gset
SELECT pg_temp.call_as(3, format($$SELECT public.create_expense(%L::uuid, '30000000-0000-4000-8000-000000000003'::uuid, (SELECT id FROM public.categories WHERE code='groceries'), 200, %L::date, 'equal', '["30000000-0000-4000-8000-000000000001","30000000-0000-4000-8000-000000000003"]'::jsonb, 'u1 owes u3 100', 't08-r01-s2-revexp')$$, md5('t08-h1')::uuid, (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date)) AS r_t24d \gset
SELECT pg_temp.call_as(1, format($$SELECT public.request_settlement(%L::uuid, '30000000-0000-4000-8000-000000000003'::uuid, 60, 'Reverse pending 60', 't08-r01-s2-revreq')$$, md5('t08-h1')::uuid)) AS r_t24e \gset
SELECT pg_temp.call_as(3, format($$SELECT public.request_settlement_correction(%L::uuid, %L::uuid, 'Try reverse 60', 't08-r01-s2-corr')$$, md5('t08-h1')::uuid, (:'r_t23b'::jsonb #>> '{data,settlement_id}')::uuid)) AS r_t24f \gset
SELECT pg_temp.call_as(1, format($$SELECT public.approve_settlement_correction(%L::uuid, %L::uuid, 't08-r01-s2-app')$$, md5('t08-h1')::uuid, (:'r_t24f'::jsonb #>> '{data,correction_id}')::uuid)) AS r_t24g \gset
SELECT ok(
    (:'r_t24e'::jsonb ->> 'ok') = 'true'
    AND (:'r_t24f'::jsonb ->> 'ok') = 'true'
    AND (:'r_t24g'::jsonb ->> 'code') = 'PENDING_CONFLICT'
    AND NOT EXISTS (SELECT 1 FROM public.settlement_reversals WHERE correction_id = (:'r_t24f'::jsonb #>> '{data,correction_id}')::uuid)
    AND (SELECT count(*) = 1 FROM public.correction_approvals WHERE correction_id = (:'r_t24f'::jsonb #>> '{data,correction_id}')::uuid)
    AND (SELECT available_minor FROM unisplit_security.payment_capacity(md5('t08-h1')::uuid, '30000000-0000-4000-8000-000000000001'::uuid, '30000000-0000-4000-8000-000000000003'::uuid)) = 40,
    'T24 bilateral reversal invalidating reverse-direction pending reservation returns PENDING_CONFLICT and rolls back'
);

-- T25 (T08-R02): Rejected create_expense targeting a brand-new past month (2025-10) leaves ZERO
-- persistent side effects in report_periods, expenses, revisions, postings, audit_logs, or idempotency_keys.
-- Currently u1 owes u3 100 and u1 has a pending 60 settlement to u3 (r_t24e).
SELECT count(*)::int AS exp_b25 FROM public.expenses WHERE household_id = md5('t08-h1')::uuid \gset
SELECT count(*)::int AS rev_b25 FROM public.expense_revisions WHERE household_id = md5('t08-h1')::uuid \gset
SELECT count(*)::int AS post_b25 FROM public.expense_period_postings WHERE household_id = md5('t08-h1')::uuid \gset
SELECT count(*)::int AS aud_b25 FROM public.audit_logs WHERE household_id = md5('t08-h1')::uuid \gset
SELECT count(*)::int AS idem_b25 FROM public.idempotency_keys WHERE user_id = md5('t08-u1')::uuid \gset
SELECT pg_temp.call_as(1, format($$SELECT public.create_expense(%L::uuid, '30000000-0000-4000-8000-000000000001'::uuid, (SELECT id FROM public.categories WHERE code='groceries'), 200, '2025-10-15'::date, 'equal', '["30000000-0000-4000-8000-000000000001","30000000-0000-4000-8000-000000000003"]'::jsonb, 'NewPeriodCounter', 't08-r02-newperiod')$$, md5('t08-h1')::uuid)) AS r_t25 \gset
SELECT ok(
    (:'r_t25'::jsonb ->> 'code') = 'PENDING_CONFLICT'
    AND NOT EXISTS (SELECT 1 FROM public.report_periods WHERE household_id = md5('t08-h1')::uuid AND period_year = 2025 AND period_month = 10)
    AND (SELECT count(*)::int FROM public.expenses WHERE household_id = md5('t08-h1')::uuid) = :exp_b25
    AND (SELECT count(*)::int FROM public.expense_revisions WHERE household_id = md5('t08-h1')::uuid) = :rev_b25
    AND (SELECT count(*)::int FROM public.expense_period_postings WHERE household_id = md5('t08-h1')::uuid) = :post_b25
    AND (SELECT count(*)::int FROM public.audit_logs WHERE household_id = md5('t08-h1')::uuid) = :aud_b25
    AND (SELECT count(*)::int FROM public.idempotency_keys WHERE user_id = md5('t08-u1')::uuid) = :idem_b25,
    'T25 rejected create_expense with new period leaves zero side effects across all tables'
);

SELECT * FROM finish();
ROLLBACK;
