-- T11-NOTIFICATIONS pgTAP verification suite
-- Verifies:
-- 1. device_push_tokens table RLS, zero direct authenticated grants, token reassignment on account switch, unregister on sign-out.
-- 2. member_joined notification emitted on join_household (8-char invite code) only to existing active members.
-- 3. expense_created, settlement_requested, settlement_confirmed, settlement_rejected notifications returned by list_my_notifications with accurate unread_count and safe metadata.
-- 4. mark_notification_read and mark_all_notifications_read enforce recipient isolation and update unread_count.
-- 5. Cross-household read/mark isolation (other household member gets FORBIDDEN / NOT_FOUND).
-- 6. public.notifications is in supabase_realtime publication while public.device_push_tokens is NOT.

BEGIN;

SELECT plan(22);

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

-- Seed 3 users: Alice (owner H1), Bob (joins H1), Carol (owner H2 - cross-household attacker)
INSERT INTO auth.users (id, email, raw_user_meta_data)
VALUES
    ('11111111-1111-4111-8111-111111111111', 'alice@example.edu', '{"display_name":"Alice"}'::jsonb),
    ('22222222-2222-4222-8222-222222222222', 'bob@example.edu', '{"display_name":"Bob"}'::jsonb),
    ('33333333-3333-4333-8333-333333333333', 'carol@example.edu', '{"display_name":"Carol"}'::jsonb);

-- 1. Table RLS and Realtime publication checks
SELECT ok(
    (SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = 'public.device_push_tokens'::regclass),
    'device_push_tokens has RLS enabled and forced'
);

SELECT ok(
    NOT has_table_privilege('authenticated', 'public.device_push_tokens', 'SELECT')
    AND NOT has_table_privilege('authenticated', 'public.device_push_tokens', 'INSERT')
    AND NOT has_table_privilege('authenticated', 'public.device_push_tokens', 'UPDATE')
    AND NOT has_table_privilege('authenticated', 'public.device_push_tokens', 'DELETE'),
    'authenticated role has zero direct table privileges on device_push_tokens'
);

SELECT ok(
    EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = 'notifications'
    ),
    'public.notifications is included in supabase_realtime publication'
);

SELECT ok(
    NOT EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = 'device_push_tokens'
    ),
    'public.device_push_tokens is excluded from supabase_realtime publication'
);

-- 2. Push token register, atomic reassignment on account switch, and unregister
SET LOCAL ROLE authenticated;

SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
SELECT is(
    (public.register_push_token('fcm_test_token_shared_device_0123456789', 'android', 'tr') ->> 'ok')::boolean,
    true,
    'Alice can register a valid Android push token'
);

SELECT is(
    public.register_push_token('short', 'android', 'tr') ->> 'code',
    'INVALID_INPUT',
    'Too-short push token is rejected with INVALID_INPUT'
);

SELECT is(
    public.register_push_token('fcm_test_token_shared_device_0123456789', 'android', 'xx') ->> 'code',
    'INVALID_INPUT',
    'Unsupported locale on push token is rejected with INVALID_INPUT'
);

-- Bob logs in on the SAME device and registers the SAME token -> atomically reassigned to Bob
SELECT pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
SELECT is(
    (public.register_push_token('fcm_test_token_shared_device_0123456789', 'android', 'ar') ->> 'ok')::boolean,
    true,
    'Bob can register the same device token (atomic reassignment)'
);

RESET ROLE;
SELECT is(
    (SELECT count(*) FROM public.device_push_tokens WHERE token = 'fcm_test_token_shared_device_0123456789'),
    1::bigint,
    'Shared device token exists only once after reassignment'
);
SELECT is(
    (SELECT user_id::text || ':' || locale FROM public.device_push_tokens WHERE token = 'fcm_test_token_shared_device_0123456789'),
    '22222222-2222-4222-8222-222222222222:ar',
    'Shared device token belongs exclusively to Bob with updated locale'
);

-- Alice trying to unregister Bob's reassigned token removes nothing
SET LOCAL ROLE authenticated;
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
SELECT is(
    (public.unregister_push_token('fcm_test_token_shared_device_0123456789') #>> '{data,removed}')::boolean,
    false,
    'Alice cannot unregister a token currently owned by Bob'
);

-- Bob unregisters on sign-out -> removed = true
SELECT pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
SELECT is(
    (public.unregister_push_token('fcm_test_token_shared_device_0123456789') #>> '{data,removed}')::boolean,
    true,
    'Bob can unregister his own device token on sign-out'
);

-- 3. Household creation, 8-char invite join -> member_joined notification
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
CREATE TEMP TABLE pg_temp.ctx (
    h1 uuid,
    h2 uuid,
    alice_m uuid,
    bob_m uuid,
    cat_id uuid,
    notif_id uuid
);

DO $$
DECLARE
    v_h1 jsonb;
    v_h2 jsonb;
    v_inv jsonb;
    v_join jsonb;
    v_exp jsonb;
    v_set1 jsonb;
    v_set2 jsonb;
    v_cat uuid;
    v_h1_id uuid;
    v_alice_m uuid;
    v_bob_m uuid;
    v_h2_id uuid;
BEGIN
    SELECT id INTO v_cat FROM public.categories LIMIT 1;

    -- Alice creates H1
    v_h1 := public.create_household('Ev 1', 't11-create-h1');
    v_h1_id := (v_h1 #>> '{data,household_id}')::uuid;
    v_alice_m := (v_h1 #>> '{data,member_id}')::uuid;

    -- Alice creates 8-char invitation
    v_inv := public.create_invitation(
        v_h1_id,
        encode(extensions.digest(convert_to('unisplit:invite:v2:AB12CD34', 'UTF8'), 'sha256'), 'hex'),
        't11-inv-1'
    );

    -- Bob joins H1 -> triggers member_joined for Alice (not Bob)
    PERFORM pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
    v_join := public.join_household('AB12CD34', 't11-join-1');
    v_bob_m := (v_join #>> '{data,member_id}')::uuid;

    -- Alice adds expense split between Alice & Bob -> triggers expense_created for Bob
    PERFORM pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
    v_exp := public.create_expense(
        v_h1_id,
        v_alice_m,
        v_cat,
        10000,
        'Market',
        current_date,
        'equal',
        jsonb_build_array(
            jsonb_build_object('member_id', v_alice_m, 'amount_minor', 5000),
            jsonb_build_object('member_id', v_bob_m, 'amount_minor', 5000)
        ),
        't11-exp-1'
    );

    -- Bob requests settlement 1 (2000) -> Alice receives settlement_requested; Alice confirms -> Bob receives settlement_confirmed
    PERFORM pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
    v_set1 := public.request_settlement(v_h1_id, v_alice_m, 2000, 'Kısmi', 't11-set-req-1');
    PERFORM pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
    PERFORM public.confirm_settlement(v_h1_id, (v_set1 #>> '{data,settlement_id}')::uuid, 't11-set-conf-1');

    -- Bob requests settlement 2 (1000) -> Alice rejects -> Bob receives settlement_rejected
    PERFORM pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
    v_set2 := public.request_settlement(v_h1_id, v_alice_m, 1000, 'Hatalı', 't11-set-req-2');
    PERFORM pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
    PERFORM public.reject_settlement(v_h1_id, (v_set2 #>> '{data,settlement_id}')::uuid, 'Yanlış tutar', 't11-set-rej-2');

    -- Carol creates H2
    PERFORM pg_temp.set_actor('33333333-3333-4333-8333-333333333333');
    v_h2 := public.create_household('Ev 2', 't11-create-h2');
    v_h2_id := (v_h2 #>> '{data,household_id}')::uuid;

    INSERT INTO pg_temp.ctx(h1, h2, alice_m, bob_m, cat_id)
    VALUES (v_h1_id, v_h2_id, v_alice_m, v_bob_m, v_cat);
END $$;

-- Alice should have 3 notifications: member_joined + 2 settlement_requested
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
SELECT is(
    (public.list_my_notifications((SELECT h1 FROM pg_temp.ctx)) #>> '{data,unread_count}')::integer,
    3,
    'Alice has 3 unread notifications (member_joined + 2 settlement_requested)'
);

SELECT ok(
    EXISTS (
        SELECT 1
        FROM jsonb_array_elements(
            public.list_my_notifications((SELECT h1 FROM pg_temp.ctx)) #> '{data,notifications}'
        ) elem
        WHERE elem ->> 'event_type' = 'member_joined'
          AND elem ->> 'actor_name' = 'Bob'
    ),
    'Alice receives member_joined notification with Bob display name'
);

-- Bob should have 3 notifications: expense_created, settlement_confirmed, settlement_rejected (NOT member_joined)
SELECT pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
SELECT is(
    (public.list_my_notifications((SELECT h1 FROM pg_temp.ctx)) #>> '{data,unread_count}')::integer,
    3,
    'Bob has 3 unread notifications (expense_created, settlement_confirmed, settlement_rejected)'
);

SELECT ok(
    NOT EXISTS (
        SELECT 1
        FROM jsonb_array_elements(
            public.list_my_notifications((SELECT h1 FROM pg_temp.ctx)) #> '{data,notifications}'
        ) elem
        WHERE elem ->> 'event_type' = 'member_joined'
    ),
    'Joining member Bob does not receive his own member_joined notification'
);

SELECT ok(
    EXISTS (
        SELECT 1
        FROM jsonb_array_elements(
            public.list_my_notifications((SELECT h1 FROM pg_temp.ctx)) #> '{data,notifications}'
        ) elem
        WHERE elem ->> 'event_type' = 'expense_created'
          AND elem ->> 'summary' = 'Market'
          AND (elem ->> 'amount_minor')::bigint = 10000
    ),
    'Bob receives expense_created notification with safe summary and amount_minor'
);

-- Save one of Bob's notification IDs
UPDATE pg_temp.ctx
SET notif_id = (
    (public.list_my_notifications((SELECT h1 FROM pg_temp.ctx)) #> '{data,notifications,0,id}') #>> '{}'
)::uuid;

-- Cross-household isolation: Carol cannot list H1 notifications or mark Bob's notification read
SELECT pg_temp.set_actor('33333333-3333-4333-8333-333333333333');
SELECT is(
    public.list_my_notifications((SELECT h1 FROM pg_temp.ctx)) ->> 'code',
    'FORBIDDEN',
    'Carol (H2) gets FORBIDDEN when listing H1 notifications'
);

SELECT is(
    public.mark_notification_read((SELECT notif_id FROM pg_temp.ctx)) ->> 'code',
    'NOT_FOUND',
    'Carol (H2) gets NOT_FOUND when trying to mark Bob notification read'
);

SELECT is(
    public.mark_all_notifications_read((SELECT h1 FROM pg_temp.ctx)) ->> 'code',
    'FORBIDDEN',
    'Carol (H2) gets FORBIDDEN when trying to mark all H1 notifications read'
);

-- Bob marks 1 notification read -> unread_count drops 3 -> 2
SELECT pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
SELECT is(
    (public.mark_notification_read((SELECT notif_id FROM pg_temp.ctx)) ->> 'ok')::boolean,
    true,
    'Bob can mark his own notification read'
);

SELECT is(
    (public.list_my_notifications((SELECT h1 FROM pg_temp.ctx)) #>> '{data,unread_count}')::integer,
    2,
    'Bob unread_count decreases from 3 to 2 after marking one notification read'
);

-- Bob marks all remaining notifications read -> marked_count = 2, unread_count = 0
SELECT is(
    (public.mark_all_notifications_read((SELECT h1 FROM pg_temp.ctx)) #>> '{data,marked_count}')::integer,
    2,
    'mark_all_notifications_read marks the remaining 2 unread notifications'
);

SELECT is(
    (public.list_my_notifications((SELECT h1 FROM pg_temp.ctx)) #>> '{data,unread_count}')::integer,
    0,
    'Bob unread_count is 0 after mark_all_notifications_read'
);

SELECT * FROM finish();
ROLLBACK;
