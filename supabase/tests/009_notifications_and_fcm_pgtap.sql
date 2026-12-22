-- T11-NOTIFICATIONS pgTAP verification suite
-- Verifies:
-- 1. unisplit_security.device_push_tokens & notification_push_deliveries RLS, zero direct authenticated grants, Realtime inclusion/exclusion.
-- 2. register_push_token reassignment on account switch, unregister_push_token on sign-out.
-- 3. get_push_targets_for_notification, claim_push_delivery, complete_push_delivery (service_role only, persistent deduplication, retry after failed, permanent dedup after sent).
-- 4. member_joined notification emitted on join_household (8-char invite code) only to existing active members.
-- 5. expense_created, settlement_requested, settlement_confirmed, settlement_rejected returned by list_my_notifications with accurate total unread_count even under pagination.
-- 6. mark_notification_read returns newly_marked accurately and mark_all_notifications_read enforces recipient isolation.
-- 7. Cross-household read/mark isolation.

BEGIN;

CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;

SELECT plan(40);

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

-- Seed 3 users: Alice (owner H1), Bob (joins H1), Carol (owner H2 - cross-household attacker)
INSERT INTO auth.users (id, email, raw_user_meta_data)
VALUES
    ('11111111-1111-4111-8111-111111111111', 'alice@example.edu', '{"display_name":"Alice"}'::jsonb),
    ('22222222-2222-4222-8222-222222222222', 'bob@example.edu', '{"display_name":"Bob"}'::jsonb),
    ('33333333-3333-4333-8333-333333333333', 'carol@example.edu', '{"display_name":"Carol"}'::jsonb);

-- 1. Table RLS, privileges, and Realtime publication checks (7 tests)
SELECT ok(
    (SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = 'unisplit_security.device_push_tokens'::regclass),
    'device_push_tokens has RLS enabled and forced'
);

SELECT ok(
    NOT has_table_privilege('authenticated', 'unisplit_security.device_push_tokens', 'SELECT')
    AND NOT has_table_privilege('authenticated', 'unisplit_security.device_push_tokens', 'INSERT')
    AND NOT has_table_privilege('authenticated', 'unisplit_security.device_push_tokens', 'UPDATE')
    AND NOT has_table_privilege('authenticated', 'unisplit_security.device_push_tokens', 'DELETE'),
    'authenticated role has zero direct table privileges on device_push_tokens'
);

SELECT ok(
    (SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = 'unisplit_security.notification_push_deliveries'::regclass),
    'notification_push_deliveries has RLS enabled and forced'
);

SELECT ok(
    NOT has_table_privilege('authenticated', 'unisplit_security.notification_push_deliveries', 'SELECT')
    AND NOT has_function_privilege('authenticated', 'public.claim_push_delivery(uuid, uuid, integer, integer)', 'EXECUTE')
    AND NOT has_function_privilege('authenticated', 'public.complete_push_delivery(uuid, uuid, text, text, integer)', 'EXECUTE')
    AND NOT has_function_privilege('authenticated', 'public.get_push_targets_for_notification(uuid, text)', 'EXECUTE')
    AND NOT has_function_privilege('authenticated', 'public.list_retryable_push_deliveries(integer, integer, integer)', 'EXECUTE'),
    'authenticated role has zero privileges on delivery ledger and service_role worker RPCs'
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
        WHERE pubname = 'supabase_realtime' AND tablename = 'device_push_tokens'
    ),
    'device_push_tokens is excluded from supabase_realtime publication'
);

SELECT ok(
    NOT EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND tablename = 'notification_push_deliveries'
    ),
    'notification_push_deliveries is excluded from supabase_realtime publication'
);

-- 2. Push token register, atomic reassignment on account switch, and unregister (8 tests)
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
    (SELECT count(*) FROM unisplit_security.device_push_tokens WHERE token = 'fcm_test_token_shared_device_0123456789'),
    1::bigint,
    'Shared device token exists only once after reassignment'
);
SELECT is(
    (SELECT user_id::text || ':' || locale FROM unisplit_security.device_push_tokens WHERE token = 'fcm_test_token_shared_device_0123456789'),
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

-- Re-register a token for Bob so we can test service_role delivery RPCs later
SELECT public.register_push_token('fcm_bob_delivery_token_0123456789abcdef', 'android', 'tr') INTO TEMP TABLE pg_temp.ignore_reg;

-- 3. Household creation, 8-char invite join -> member_joined, expense_created, settlement_* notifications
SELECT pg_temp.set_actor('11111111-1111-4111-8111-111111111111');
CREATE TEMP TABLE pg_temp.ctx (
    h1 uuid,
    h2 uuid,
    alice_m uuid,
    bob_m uuid,
    cat_id uuid,
    notif_id uuid,
    bob_token_id uuid
);
GRANT SELECT ON pg_temp.ctx TO service_role;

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
        10000::bigint,
        (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date,
        'equal',
        jsonb_build_array(v_alice_m, v_bob_m),
        'Market',
        't11-exp-1'
    );
    IF (v_exp ->> 'ok') <> 'true' THEN
        RAISE EXCEPTION 'create_expense failed in test setup: %', v_exp;
    END IF;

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

-- Notification feed, pagination, and metadata checks (6 tests)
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

SELECT pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
SELECT is(
    (public.list_my_notifications((SELECT h1 FROM pg_temp.ctx)) #>> '{data,unread_count}')::integer,
    3,
    'Bob has 3 unread notifications (expense_created, settlement_confirmed, settlement_rejected)'
);

SELECT ok(
    jsonb_array_length(public.list_my_notifications((SELECT h1 FROM pg_temp.ctx), 1, 0) #> '{data,notifications}') = 1
    AND (public.list_my_notifications((SELECT h1 FROM pg_temp.ctx), 1, 0) #>> '{data,unread_count}')::integer = 3,
    'Paginated list_my_notifications(limit=1) returns 1 item while preserving full unread_count=3'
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

-- Cross-household isolation checks (3 tests)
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

-- Read/unread and newly_marked idempotency checks (5 tests)
SELECT pg_temp.set_actor('22222222-2222-4222-8222-222222222222');
SELECT is(
    (public.mark_notification_read((SELECT notif_id FROM pg_temp.ctx)) #>> '{data,newly_marked}')::boolean,
    true,
    'Bob first mark_notification_read returns newly_marked=true'
);

SELECT is(
    (public.mark_notification_read((SELECT notif_id FROM pg_temp.ctx)) #>> '{data,newly_marked}')::boolean,
    false,
    'Bob second mark_notification_read on same id returns newly_marked=false'
);

SELECT is(
    (public.list_my_notifications((SELECT h1 FROM pg_temp.ctx)) #>> '{data,unread_count}')::integer,
    2,
    'Bob unread_count decreases from 3 to 2 after marking one notification read'
);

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

-- Service-role delivery targets & persistent push deduplication checks (5 tests)
RESET ROLE;
UPDATE pg_temp.ctx
SET bob_token_id = (
    SELECT id FROM unisplit_security.device_push_tokens
    WHERE token = 'fcm_bob_delivery_token_0123456789abcdef'
);

SET LOCAL ROLE service_role;
SELECT ok(
    (public.get_push_targets_for_notification((SELECT notif_id FROM pg_temp.ctx), 'android') ->> 'active')::boolean
    AND jsonb_array_length(
        public.get_push_targets_for_notification((SELECT notif_id FROM pg_temp.ctx), 'android') -> 'tokens'
    ) = 1,
    'get_push_targets_for_notification returns active Bob user and his Android token'
);

SELECT is(
    (public.claim_push_delivery((SELECT notif_id FROM pg_temp.ctx), (SELECT bob_token_id FROM pg_temp.ctx)) ->> 'claimed')::boolean,
    true,
    'First claim_push_delivery succeeds for (notification_id, token_id)'
);

SELECT is(
    (public.claim_push_delivery((SELECT notif_id FROM pg_temp.ctx), (SELECT bob_token_id FROM pg_temp.ctx)) ->> 'claimed')::boolean,
    false,
    'Duplicate claim_push_delivery is blocked while processing'
);

-- Mark failed with Retry-After=120s -> NOT eligible before next_retry_at!
SELECT is(
    (public.complete_push_delivery((SELECT notif_id FROM pg_temp.ctx), (SELECT bob_token_id FROM pg_temp.ctx), 'failed', 'http_429', 120) ->> 'ok')::boolean,
    true,
    'complete_push_delivery persists failed status with retry_after_seconds=120'
);

SELECT ok(
    jsonb_array_length(public.list_retryable_push_deliveries(60, 5, 25) -> 'items') = 0
    AND (public.claim_push_delivery((SELECT notif_id FROM pg_temp.ctx), (SELECT bob_token_id FROM pg_temp.ctx)) ->> 'claimed')::boolean = false,
    'Failed delivery with future next_retry_at is excluded from retry list and blocked from early claim'
);

-- Advance past next_retry_at -> now eligible and re-claimable with attempt_count=2
RESET ROLE;
UPDATE unisplit_security.notification_push_deliveries
SET next_retry_at = clock_timestamp() - interval '1 second'
WHERE notification_id = (SELECT notif_id FROM pg_temp.ctx)
  AND token_id = (SELECT bob_token_id FROM pg_temp.ctx);

SET LOCAL ROLE service_role;
SELECT is(
    jsonb_array_length(public.list_retryable_push_deliveries(60, 5, 25) -> 'items'),
    1,
    'list_retryable_push_deliveries includes failed delivery once next_retry_at has elapsed'
);

SELECT is(
    (public.claim_push_delivery((SELECT notif_id FROM pg_temp.ctx), (SELECT bob_token_id FROM pg_temp.ctx)) ->> 'attempt_count')::integer,
    2,
    'Failed delivery can be re-claimed for retry with incremented attempt_count=2'
);

-- Simulate expired processing lease -> list_retryable_push_deliveries and claim_push_delivery recover it
RESET ROLE;
UPDATE unisplit_security.notification_push_deliveries
SET updated_at = clock_timestamp() - interval '120 seconds'
WHERE notification_id = (SELECT notif_id FROM pg_temp.ctx)
  AND token_id = (SELECT bob_token_id FROM pg_temp.ctx);

SET LOCAL ROLE service_role;
SELECT ok(
    jsonb_array_length(public.list_retryable_push_deliveries(60, 5, 25) -> 'items') = 1
    AND (public.claim_push_delivery((SELECT notif_id FROM pg_temp.ctx), (SELECT bob_token_id FROM pg_temp.ctx), 60, 5) ->> 'attempt_count')::integer = 3,
    'Expired processing lease is listed by list_retryable_push_deliveries and safely re-claimed (attempt_count=3)'
);

-- complete_push_delivery returns ok=false for non-existent pair
SELECT is(
    (public.complete_push_delivery('99999999-9999-4999-8999-999999999999'::uuid, (SELECT bob_token_id FROM pg_temp.ctx), 'sent', NULL, NULL) ->> 'ok')::boolean,
    false,
    'complete_push_delivery returns ok=false when delivery row does not exist'
);

-- Mark sent via complete_push_delivery -> subsequent webhook retry is permanently blocked
SELECT public.complete_push_delivery((SELECT notif_id FROM pg_temp.ctx), (SELECT bob_token_id FROM pg_temp.ctx), 'sent', NULL, NULL) INTO TEMP TABLE pg_temp.ignore_sent;

SELECT is(
    (public.claim_push_delivery((SELECT notif_id FROM pg_temp.ctx), (SELECT bob_token_id FROM pg_temp.ctx)) ->> 'claimed')::boolean,
    false,
    'Already-sent delivery is permanently deduplicated and cannot be re-claimed'
);

-- Verify sent delivery clears next_retry_at to NULL
RESET ROLE;
SELECT is(
    (SELECT next_retry_at IS NULL FROM unisplit_security.notification_push_deliveries
      WHERE notification_id = (SELECT notif_id FROM pg_temp.ctx)
        AND token_id = (SELECT bob_token_id FROM pg_temp.ctx)),
    true,
    'Sent delivery clears next_retry_at to NULL'
);

SELECT * FROM finish();
ROLLBACK;
