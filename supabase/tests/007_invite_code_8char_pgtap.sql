BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;
SET LOCAL search_path = public, extensions;
SELECT plan(14);

CREATE FUNCTION pg_temp.rpc(p_user uuid, p_sql text, p_anonymous boolean DEFAULT false)
RETURNS jsonb LANGUAGE plpgsql AS $$
DECLARE v_result jsonb;
BEGIN
    PERFORM set_config('request.jwt.claim.sub', coalesce(p_user::text, ''), true);
    PERFORM set_config('request.jwt.claims', jsonb_build_object('sub', p_user, 'is_anonymous', p_anonymous)::text, true);
    PERFORM set_config('role', 'authenticated', true);
    EXECUTE p_sql INTO v_result;
    PERFORM set_config('role', 'none', true);
    RETURN v_result;
END;
$$;

CREATE TEMP TABLE fixture (key text PRIMARY KEY, value jsonb);

INSERT INTO auth.users(id, email, raw_user_meta_data, is_anonymous)
SELECT md5('t09-inv08-user-' || n)::uuid, 't09-inv08-' || n || '@example.invalid', '{}'::jsonb, false
FROM generate_series(1, 7) n;

-- 1. Verify function privilege boundaries remain intact
SELECT ok(
    has_function_privilege('authenticated', 'public.join_household(text,text)', 'EXECUTE')
    AND NOT has_function_privilege('anon', 'public.join_household(text,text)', 'EXECUTE'),
    'join_household execute privilege restricted to authenticated'
);

-- Owner creates a household
INSERT INTO fixture
SELECT 'house', pg_temp.rpc(
    md5('t09-inv08-user-1')::uuid,
    $$SELECT public.create_household('Invite08 House', 'inv08-create-house')$$
);
SELECT is((SELECT value->>'ok' FROM fixture WHERE key = 'house'), 'true', 'owner creates household');

-- 2. Owner creates an 8-char invitation using domain-separated SHA-256 hash
INSERT INTO fixture
SELECT 'inv_short', pg_temp.rpc(
    md5('t09-inv08-user-1')::uuid,
    format(
        $$SELECT public.create_invitation(%L::uuid, %L, 'inv08-create-short-1')$$,
        (SELECT value#>>'{data,household_id}' FROM fixture WHERE key = 'house'),
        encode(extensions.digest(convert_to('unisplit:invite:v2:K7M9P2X4', 'UTF8'), 'sha256'), 'hex')
    )
);
SELECT is((SELECT value->>'ok' FROM fixture WHERE key = 'inv_short'), 'true', 'owner creates 8-char invitation');

-- 3. Non-owner cannot create an 8-char invitation
SELECT is(
    pg_temp.rpc(
        md5('t09-inv08-user-2')::uuid,
        format(
            $$SELECT public.create_invitation(%L::uuid, %L, 'inv08-non-owner')$$,
            (SELECT value#>>'{data,household_id}' FROM fixture WHERE key = 'house'),
            encode(extensions.digest(convert_to('unisplit:invite:v2:A1B2C3D4', 'UTF8'), 'sha256'), 'hex')
        )
    )->>'code',
    'FORBIDDEN',
    'non-owner cannot create 8-char invitation'
);

-- 4. User 2 joins with lowercase + whitespace 8-char code
INSERT INTO fixture
SELECT 'join_short', pg_temp.rpc(
    md5('t09-inv08-user-2')::uuid,
    $$SELECT public.join_household('  k7m9p2x4  ', 'inv08-join-short-1')$$
);
SELECT is((SELECT value->>'ok' FROM fixture WHERE key = 'join_short'), 'true', '8-char code joins household with case/space normalization');

-- 5. Idempotency replay for 8-char join returns same response
SELECT is(
    pg_temp.rpc(
        md5('t09-inv08-user-2')::uuid,
        $$SELECT public.join_household('K7M9P2X4', 'inv08-join-short-1')$$
    ),
    (SELECT value FROM fixture WHERE key = 'join_short'),
    'idempotent replay succeeds for 8-char join'
);

-- 6. Single-use: another user cannot reuse accepted 8-char code
SELECT is(
    pg_temp.rpc(
        md5('t09-inv08-user-3')::uuid,
        $$SELECT public.join_household('K7M9P2X4', 'inv08-reuse-short')$$
    )->>'code',
    'INVALID_INVITATION',
    'accepted 8-char code cannot be reused'
);

-- 7. Legacy 64-char hex token: truncated first 8 chars must NOT match!
INSERT INTO fixture
SELECT 'inv_legacy', pg_temp.rpc(
    md5('t09-inv08-user-1')::uuid,
    format(
        $$SELECT public.create_invitation(%L::uuid, %L, 'inv08-create-legacy-1')$$,
        (SELECT value#>>'{data,household_id}' FROM fixture WHERE key = 'house'),
        encode(extensions.digest(decode(repeat('ab', 32), 'hex'), 'sha256'), 'hex')
    )
);
SELECT is((SELECT value->>'ok' FROM fixture WHERE key = 'inv_legacy'), 'true', 'legacy 64-hex invitation fixture created');

SELECT is(
    pg_temp.rpc(
        md5('t09-inv08-user-3')::uuid,
        $$SELECT public.join_household('ABABABAB', 'inv08-truncated-legacy')$$
    )->>'code',
    'INVALID_INVITATION',
    'truncated 8-char prefix of legacy 64-hex token does not match'
);

-- 8. Unexpired legacy 64-char hex token still works until expiry
SELECT is(
    pg_temp.rpc(
        md5('t09-inv08-user-3')::uuid,
        format($$SELECT public.join_household(%L, 'inv08-join-legacy-1')$$, repeat('ab', 32))
    )->>'ok',
    'true',
    'unexpired legacy 64-hex token remains valid'
);

-- 9. Expired 8-char code is rejected
INSERT INTO fixture
SELECT 'inv_expired', pg_temp.rpc(
    md5('t09-inv08-user-1')::uuid,
    format(
        $$SELECT public.create_invitation(%L::uuid, %L, 'inv08-create-expired-1')$$,
        (SELECT value#>>'{data,household_id}' FROM fixture WHERE key = 'house'),
        encode(extensions.digest(convert_to('unisplit:invite:v2:Z9Y8X7W6', 'UTF8'), 'sha256'), 'hex')
    )
);
UPDATE public.invitations
SET created_at = clock_timestamp() - interval '25 hours',
    expires_at = clock_timestamp() - interval '1 hour'
WHERE id = (SELECT (value#>>'{data,invitation_id}')::uuid FROM fixture WHERE key = 'inv_expired');

SELECT is(
    pg_temp.rpc(
        md5('t09-inv08-user-4')::uuid,
        $$SELECT public.join_household('Z9Y8X7W6', 'inv08-join-expired-1')$$
    )->>'code',
    'INVALID_INVITATION',
    'expired 8-char code is rejected'
);

-- 10. Raw 8-char code is never stored in invitations or idempotency_keys
SELECT ok(
    NOT EXISTS (SELECT 1 FROM public.invitations WHERE token_hash ILIKE '%K7M9P2X4%')
    AND NOT EXISTS (SELECT 1 FROM public.idempotency_keys WHERE request_hash ILIKE '%K7M9P2X4%'),
    'raw 8-char code is never persisted in database'
);

-- 11. Rate limiting: 5 invalid 8-char attempts in 15 minutes trigger RATE_LIMITED on 6th attempt
SELECT ok(
    (SELECT bool_and(
        pg_temp.rpc(
            md5('t09-inv08-user-5')::uuid,
            format($$SELECT public.join_household('BAD0000%s', 'inv08-rl-%s')$$, n, n)
        )->>'code' = 'INVALID_INVITATION'
    ) FROM generate_series(1, 5) n),
    'first 5 invalid 8-char attempts return INVALID_INVITATION'
);

SELECT is(
    pg_temp.rpc(
        md5('t09-inv08-user-5')::uuid,
        $$SELECT public.join_household('BAD00006', 'inv08-rl-6')$$
    )->>'code',
    'RATE_LIMITED',
    '6th attempt within 15 minutes is rate limited'
);

SELECT * FROM finish();
ROLLBACK;
