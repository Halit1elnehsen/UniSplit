BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;
SET LOCAL search_path=public,extensions;
SELECT plan(50);

-- Test-only helpers execute the actual RPC as authenticated with synthetic JWT claims.
CREATE FUNCTION pg_temp.rpc(p_user uuid, p_sql text, p_anonymous boolean DEFAULT false)
RETURNS jsonb LANGUAGE plpgsql AS $$
DECLARE v_result jsonb;
BEGIN
    PERFORM set_config('request.jwt.claim.sub',coalesce(p_user::text,''),true);
    PERFORM set_config('request.jwt.claims',jsonb_build_object('sub',p_user,'is_anonymous',p_anonymous)::text,true);
    PERFORM set_config('role','authenticated',true);
    EXECUTE p_sql INTO v_result;
    PERFORM set_config('role','none',true);
    RETURN v_result;
END;
$$;
CREATE FUNCTION pg_temp.write_probe(p_user uuid, p_sql text) RETURNS text LANGUAGE plpgsql AS $$
BEGIN
    PERFORM set_config('request.jwt.claim.sub',p_user::text,true);
    PERFORM set_config('request.jwt.claims',jsonb_build_object('sub',p_user,'is_anonymous',false)::text,true);
    PERFORM set_config('role','authenticated',true);
    EXECUTE p_sql;
    PERFORM set_config('role','none',true);
    RETURN 'unexpected success';
EXCEPTION WHEN OTHERS THEN
    RETURN SQLSTATE;
END;
$$;
CREATE TEMP TABLE fixture (key text PRIMARY KEY, value jsonb);
INSERT INTO auth.users(id,email,raw_user_meta_data,is_anonymous)
SELECT md5('t05-user-'||n)::uuid,'t05-'||n||'@example.invalid','{}'::jsonb,false FROM generate_series(1,5) n;
INSERT INTO auth.users(id,email,raw_user_meta_data,is_anonymous)
VALUES(md5('t05-anon')::uuid,NULL,'{}',true);
SELECT ok(has_function_privilege('authenticated','public.create_household(text,text)','EXECUTE')
    AND NOT has_function_privilege('anon','public.create_household(text,text)','EXECUTE'),
    'authenticated only RPC execution');
SELECT ok(NOT has_table_privilege('authenticated','public.households','INSERT')
    AND NOT has_table_privilege('authenticated','public.household_members','UPDATE')
    AND NOT has_table_privilege('authenticated','public.invitations','INSERT'),
    'direct writes remain closed');
SELECT is(pg_temp.rpc(md5('t05-anon')::uuid,
    $$SELECT public.create_household('Anon','a')$$,true)->>'code','AUTH_REQUIRED','anonymous Auth rejected');
SELECT is(pg_temp.rpc(NULL,$$SELECT public.create_household('Anon','a')$$)->>'code','AUTH_REQUIRED','missing identity rejected');
SELECT is(pg_temp.rpc(md5('t05-user-1')::uuid,$$SELECT public.create_household('  ','a')$$)->>'code','INVALID_INPUT','blank name rejected');
INSERT INTO fixture SELECT 'house',pg_temp.rpc(md5('t05-user-1')::uuid,$$SELECT public.create_household('Home','create-1')$$);
SELECT is((SELECT value->>'ok' FROM fixture WHERE key='house'),'true','house created');
SELECT is((SELECT count(*)::int FROM public.household_members WHERE user_id=md5('t05-user-1')::uuid AND role='owner'),1,'creator is owner');
SELECT is(pg_temp.rpc(md5('t05-user-1')::uuid,$$SELECT public.create_household('Home','create-1')$$),
    (SELECT value FROM fixture WHERE key='house'),'create replay identical');
SELECT is(pg_temp.rpc(md5('t05-user-1')::uuid,$$SELECT public.create_household('Other','create-1')$$)->>'code',
    'IDEMPOTENCY_CONFLICT','different payload rejected');
SELECT is(pg_temp.rpc(md5('t05-user-1')::uuid,$$SELECT public.create_household('Other','create-2')$$)->>'code',
    'MEMBERSHIP_CONFLICT','second active home rejected');
SELECT is(pg_temp.write_probe(md5('t05-user-1')::uuid,'INSERT INTO public.households(name,created_by) VALUES (''x'',gen_random_uuid())'),
    '42501','direct household insert denied');
SELECT is(pg_temp.write_probe(md5('t05-user-1')::uuid,'UPDATE public.household_members SET role=''owner'''),
    '42501','direct role update denied');
SELECT is(pg_temp.rpc(md5('t05-user-2')::uuid,format('SELECT public.create_invitation(%L,%L,%L)',
    (SELECT value#>>'{data,household_id}' FROM fixture WHERE key='house'),repeat('a',64),'invite-b'))->>'code',
    'FORBIDDEN','outsider cannot invite');
INSERT INTO fixture SELECT 'invite',pg_temp.rpc(md5('t05-user-1')::uuid,format('SELECT public.create_invitation(%L,%L,%L)',
    (SELECT value#>>'{data,household_id}' FROM fixture WHERE key='house'),
    encode(extensions.digest(decode(repeat('a',64),'hex'),'sha256'),'hex'),'invite-1'));
SELECT is((SELECT value->>'ok' FROM fixture WHERE key='invite'),'true','owner creates invitation');
SELECT ok((SELECT abs(extract(epoch FROM ((value#>>'{data,expires_at}')::timestamptz - now()))-86400)<10
    FROM fixture WHERE key='invite'),'invitation expires after 24 hours');
INSERT INTO fixture SELECT 'join',pg_temp.rpc(md5('t05-user-2')::uuid,
    format('SELECT public.join_household(%L,%L)',repeat('a',64),'join-1'));
SELECT is((SELECT value->>'ok' FROM fixture WHERE key='join'),'true','valid invitation joins');
SELECT is(pg_temp.rpc(md5('t05-user-2')::uuid,format('SELECT public.join_household(%L,%L)',repeat('a',64),'join-1')),
    (SELECT value FROM fixture WHERE key='join'),'join replay identical');
SELECT is(pg_temp.rpc(md5('t05-user-3')::uuid,format('SELECT public.join_household(%L,%L)',repeat('a',64),'used'))->>'code',
    'INVALID_INVITATION','consumed invitation cannot be reused');
SELECT is((SELECT status FROM public.invitations LIMIT 1),'accepted','invitation consumed atomically');
SELECT is(pg_temp.rpc(md5('t05-user-2')::uuid,format('SELECT public.create_invitation(%L,%L,%L)',
    (SELECT value#>>'{data,household_id}' FROM fixture WHERE key='house'),repeat('b',64),'not-owner'))->>'code',
    'FORBIDDEN','member cannot invite');
SELECT is(pg_temp.rpc(md5('t05-user-3')::uuid,format('SELECT public.transfer_ownership(%L,%L,%L)',
    (SELECT value#>>'{data,household_id}' FROM fixture WHERE key='house'),
    (SELECT value#>>'{data,member_id}' FROM fixture WHERE key='join'),'bad-transfer'))->>'code',
    'FORBIDDEN','outsider cannot transfer');
SELECT is(pg_temp.rpc(md5('t05-user-2')::uuid,format('SELECT public.transfer_ownership(%L,%L,%L)',
    (SELECT value#>>'{data,household_id}' FROM fixture WHERE key='house'),
    (SELECT value#>>'{data,member_id}' FROM fixture WHERE key='house'),'bad-transfer'))->>'code',
    'FORBIDDEN','member cannot transfer');
INSERT INTO fixture SELECT 'transfer',pg_temp.rpc(md5('t05-user-1')::uuid,format('SELECT public.transfer_ownership(%L,%L,%L)',
    (SELECT value#>>'{data,household_id}' FROM fixture WHERE key='house'),
    (SELECT value#>>'{data,member_id}' FROM fixture WHERE key='join'),'transfer-1'));
SELECT is((SELECT value->>'ok' FROM fixture WHERE key='transfer'),'true','owner transfers atomically');
SELECT is((SELECT role FROM public.household_members WHERE user_id=md5('t05-user-2')::uuid),'owner','target now owner');
SELECT is((SELECT role FROM public.household_members WHERE user_id=md5('t05-user-1')::uuid),'member','old owner now member');
SELECT is(pg_temp.rpc(md5('t05-user-1')::uuid,format('SELECT public.transfer_ownership(%L,%L,%L)',
    (SELECT value#>>'{data,household_id}' FROM fixture WHERE key='house'),
    (SELECT value#>>'{data,member_id}' FROM fixture WHERE key='join'),'transfer-1')),
    (SELECT value FROM fixture WHERE key='transfer'),'authorized transfer replay');
SELECT is(pg_temp.rpc(md5('t05-user-1')::uuid,format('SELECT public.create_invitation(%L,%L,%L)',
    (SELECT value#>>'{data,household_id}' FROM fixture WHERE key='house'),repeat('c',64),'after-transfer'))->>'code',
    'FORBIDDEN','former owner cannot invite');
SELECT is(pg_temp.rpc(md5('t05-user-3')::uuid,$$SELECT public.join_household('bad','bad-1')$$)->>'code',
    'INVALID_INVITATION','malformed token counts as failure');
SELECT is(pg_temp.rpc(md5('t05-user-3')::uuid,$$SELECT public.join_household('bad','bad-1')$$)->>'code',
    'INVALID_INVITATION','failed replay returns same result');
SELECT is((SELECT count(*)::int FROM unisplit_security.invitation_failures WHERE user_id=md5('t05-user-3')::uuid),
    2,'failed replay does not increment counter');
SELECT is(pg_temp.rpc(md5('t05-user-3')::uuid,$$SELECT public.join_household('bad','bad-2')$$)->>'code',
    'INVALID_INVITATION','third failure recorded');
SELECT is(pg_temp.rpc(md5('t05-user-3')::uuid,$$SELECT public.join_household('bad','bad-3')$$)->>'code',
    'INVALID_INVITATION','fourth failure recorded');
SELECT is(pg_temp.rpc(md5('t05-user-3')::uuid,$$SELECT public.join_household('bad','bad-4')$$)->>'code',
    'INVALID_INVITATION','fifth failure recorded');
SELECT is(pg_temp.rpc(md5('t05-user-3')::uuid,$$SELECT public.join_household('bad','bad-5')$$)->>'code',
    'RATE_LIMITED','sixth failure blocked');
UPDATE unisplit_security.invitation_failures SET attempted_at=now()-interval '16 minutes'
WHERE user_id=md5('t05-user-3')::uuid;
SELECT is(pg_temp.rpc(md5('t05-user-3')::uuid,$$SELECT public.join_household('bad','after-window')$$)->>'code',
    'INVALID_INVITATION','window expires');
SELECT is((SELECT count(*)::int FROM public.audit_logs WHERE action IN ('household_created','invitation_created','household_joined','ownership_transferred')),
    4,'successful operations audited exactly once');
SELECT ok(NOT has_table_privilege('authenticated','unisplit_security.invitation_failures','SELECT')
    AND NOT has_table_privilege('authenticated','unisplit_security.household_actor_guards','UPDATE'),
    'private guards inaccessible');
SELECT ok(
    has_function_privilege('authenticated','public.leave_household(uuid,text)','EXECUTE')
    AND NOT has_function_privilege('anon','public.leave_household(uuid,text)','EXECUTE')
    AND NOT EXISTS(SELECT 1 FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
        WHERE n.nspname='public' AND p.proname IN ('remove_household_member','archive_household')),
    'leave_household is authenticated-only and remaining gated endpoints stay closed');
SELECT is(pg_temp.rpc(md5('t05-user-5')::uuid,$$SELECT public.get_my_household()$$)->>'code',
    'NOT_FOUND','outsider cannot read another household');
SELECT is(pg_temp.rpc(md5('t05-user-1')::uuid,$$SELECT public.get_my_household()$$)#>>'{data,household_id}',
    (SELECT value#>>'{data,household_id}' FROM fixture WHERE key='house'),'member reads own household');
SELECT is(jsonb_array_length(pg_temp.rpc(md5('t05-user-2')::uuid,$$SELECT public.get_my_household()$$)#>'{data,members}'),
    2,'active member sees active membership list');
SELECT is(pg_temp.rpc(md5('t05-user-2')::uuid,$$SELECT public.get_my_household()$$)#>>'{data,members,0,role}',
    'owner','current owner appears first');
SELECT is(pg_temp.rpc(md5('t05-user-2')::uuid,$$SELECT public.get_my_household()$$)#>>'{data,current_member_id}',
    (SELECT id::text FROM public.household_members WHERE user_id=md5('t05-user-2')::uuid AND left_at IS NULL),
    'household context exposes only the authenticated caller member id');
SELECT is(pg_temp.rpc(md5('t05-user-4')::uuid,$$SELECT public.join_household('bad-a','conflict-key')$$)->>'code',
    'INVALID_INVITATION','invalid token failure recorded');
SELECT is(pg_temp.rpc(md5('t05-user-4')::uuid,$$SELECT public.join_household('bad-b','conflict-key')$$)->>'code',
    'IDEMPOTENCY_CONFLICT','different invalid token with same key conflicts');
SET CONSTRAINTS household_requires_owner, membership_requires_owner IMMEDIATE;
SELECT throws_ok($$INSERT INTO public.households(name,created_by) VALUES ('Ownerless',md5('t05-user-5')::uuid)$$,
    '23514','Active household requires an owner','ownerless active household rejected');
SELECT throws_ok($$UPDATE public.household_members SET role='member'
    WHERE user_id=md5('t05-user-2')::uuid AND role='owner' AND left_at IS NULL$$,
    '23514','Active household requires an owner','last owner cannot be removed');
INSERT INTO fixture SELECT 'lock-version',to_jsonb(lock_version) FROM public.households
WHERE id=(SELECT (value#>>'{data,household_id}')::uuid FROM fixture WHERE key='house');
SELECT is(pg_temp.rpc(md5('t05-user-1')::uuid,format('SELECT public.create_invitation(%L,%L,%L)',
    (SELECT value#>>'{data,household_id}' FROM fixture WHERE key='house'),repeat('e',64),'forbidden-invite'))->>'code',
    'FORBIDDEN','member cannot lock household through invitation');
SELECT is(pg_temp.rpc(md5('t05-user-1')::uuid,format('SELECT public.transfer_ownership(%L,%L,%L)',
    (SELECT value#>>'{data,household_id}' FROM fixture WHERE key='house'),
    (SELECT value#>>'{data,member_id}' FROM fixture WHERE key='join'),'forbidden-transfer'))->>'code',
    'FORBIDDEN','member cannot transfer ownership');
SELECT is((SELECT lock_version FROM public.households WHERE id=(SELECT (value#>>'{data,household_id}')::uuid FROM fixture WHERE key='house')),
    (SELECT (value#>>'{}')::bigint FROM fixture WHERE key='lock-version'),'forbidden requests do not mutate household lock');
SELECT * FROM finish();
ROLLBACK;
