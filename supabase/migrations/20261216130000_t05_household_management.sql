-- T05: household management. All client writes go through authenticated RPCs.
CREATE TABLE unisplit_security.household_actor_guards (
    user_id uuid PRIMARY KEY REFERENCES public.profiles(id) ON DELETE RESTRICT,
    version bigint NOT NULL DEFAULT 0
);
CREATE TABLE unisplit_security.invitation_failures (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE RESTRICT,
    attempted_at timestamptz NOT NULL
);
CREATE INDEX invitation_failures_user_time ON unisplit_security.invitation_failures(user_id, attempted_at);
REVOKE ALL ON unisplit_security.household_actor_guards, unisplit_security.invitation_failures
    FROM PUBLIC, anon, authenticated;

-- Guard writes serialize all operations for a caller, including under repeatable read.
-- Every RPC takes the actor guard before the household lock. No RPC locks another actor.
CREATE FUNCTION unisplit_security.household_actor() RETURNS uuid
LANGUAGE sql STABLE SET search_path = '' AS $$
    SELECT CASE WHEN coalesce(
        nullif(current_setting('request.jwt.claims', true), '')::jsonb ->> 'is_anonymous', 'false'
    ) = 'false' THEN auth.uid() ELSE NULL END
$$;
CREATE FUNCTION unisplit_security.lock_household_actor(p_user uuid) RETURNS void
LANGUAGE sql VOLATILE SET search_path = '' AS $$
    INSERT INTO unisplit_security.household_actor_guards(user_id, version) VALUES (p_user, 1)
    ON CONFLICT (user_id) DO UPDATE SET version = unisplit_security.household_actor_guards.version + 1
$$;
CREATE FUNCTION unisplit_security.household_hash(p_payload jsonb) RETURNS text
LANGUAGE sql IMMUTABLE SET search_path = '' AS $$
    SELECT encode(extensions.digest(convert_to(p_payload::text, 'UTF8'), 'sha256'), 'hex')
$$;
CREATE FUNCTION unisplit_security.household_error(p_code text) RETURNS jsonb
LANGUAGE sql IMMUTABLE SET search_path = '' AS $$
    SELECT jsonb_build_object('ok', false, 'code', p_code)
$$;
CREATE FUNCTION unisplit_security.household_replay(p_user uuid, p_operation text, p_key text, p_hash text)
RETURNS jsonb LANGUAGE plpgsql STABLE SET search_path = '' AS $$
DECLARE v_hash text; v_response jsonb;
BEGIN
    SELECT request_hash, response INTO v_hash, v_response FROM public.idempotency_keys
    WHERE user_id=p_user AND operation=p_operation AND key=p_key;
    IF NOT FOUND THEN RETURN NULL; END IF;
    IF v_hash <> p_hash THEN RETURN unisplit_security.household_error('IDEMPOTENCY_CONFLICT'); END IF;
    RETURN v_response;
END;
$$;
CREATE FUNCTION unisplit_security.household_save(
    p_user uuid, p_operation text, p_key text, p_hash text, p_response jsonb
) RETURNS jsonb LANGUAGE plpgsql VOLATILE SET search_path = '' AS $$
BEGIN
    INSERT INTO public.idempotency_keys(user_id, operation, key, request_hash, response)
    VALUES (p_user, p_operation, p_key, p_hash, p_response);
    RETURN p_response;
END;
$$;
CREATE FUNCTION unisplit_security.lock_household(p_house uuid) RETURNS boolean
LANGUAGE plpgsql VOLATILE SET search_path = '' AS $$
BEGIN
    UPDATE public.households SET lock_version=lock_version+1 WHERE id=p_house AND archived_at IS NULL;
    RETURN FOUND;
END;
$$;
CREATE FUNCTION unisplit_security.active_household_member(p_house uuid, p_user uuid)
RETURNS uuid LANGUAGE sql STABLE SET search_path = '' AS $$
    SELECT id FROM public.household_members
    WHERE household_id=p_house AND user_id=p_user AND left_at IS NULL
$$;
CREATE FUNCTION unisplit_security.valid_household_key(p_key text) RETURNS boolean
LANGUAGE sql IMMUTABLE SET search_path = '' AS $$
    SELECT p_key IS NOT NULL AND length(trim(p_key)) BETWEEN 1 AND 128
$$;

-- The partial unique index ensures at most one owner. Deferred checks ensure
-- every unarchived household has an owner at commit, including during transfers.
CREATE FUNCTION unisplit_security.check_household_owner() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE v_house uuid;
BEGIN
    IF TG_TABLE_NAME = 'households' THEN
        v_house := NEW.id;
    ELSIF TG_OP = 'DELETE' THEN
        v_house := OLD.household_id;
    ELSE
        v_house := NEW.household_id;
    END IF;
    IF EXISTS (SELECT 1 FROM public.households WHERE id=v_house AND archived_at IS NULL)
       AND NOT EXISTS (SELECT 1 FROM public.household_members
                       WHERE household_id=v_house AND role='owner' AND left_at IS NULL) THEN
        RAISE EXCEPTION 'Active household requires an owner' USING ERRCODE='23514';
    END IF;
    RETURN NULL;
END;
$$;
CREATE CONSTRAINT TRIGGER household_requires_owner
    AFTER INSERT OR UPDATE ON public.households DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION unisplit_security.check_household_owner();
CREATE CONSTRAINT TRIGGER membership_requires_owner
    AFTER INSERT OR UPDATE OR DELETE ON public.household_members DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION unisplit_security.check_household_owner();

CREATE FUNCTION public.create_household(p_name text, p_idempotency_key text) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_hash text; v_replay jsonb; v_house uuid; v_member uuid; v_response jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id=v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_name IS NULL OR length(trim(p_name)) NOT BETWEEN 1 AND 100
       OR NOT unisplit_security.valid_household_key(p_idempotency_key) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;
    PERFORM unisplit_security.lock_household_actor(v_user);
    v_hash := unisplit_security.household_hash(jsonb_build_object('name',trim(p_name)));
    v_replay := unisplit_security.household_replay(v_user,'create_household',p_idempotency_key,v_hash);
    IF v_replay IS NOT NULL THEN
        IF v_replay ->> 'code' = 'IDEMPOTENCY_CONFLICT' THEN RETURN v_replay; END IF;
        v_house := (v_replay #>> '{data,household_id}')::uuid;
        IF unisplit_security.active_household_member(v_house,v_user) IS NULL THEN
            RETURN unisplit_security.household_error('FORBIDDEN');
        END IF;
        RETURN v_replay;
    END IF;
    IF EXISTS (SELECT 1 FROM public.household_members WHERE user_id=v_user AND left_at IS NULL) THEN
        RETURN unisplit_security.household_error('MEMBERSHIP_CONFLICT');
    END IF;
    INSERT INTO public.households(name,created_by) VALUES (trim(p_name),v_user) RETURNING id INTO v_house;
    INSERT INTO public.household_members(household_id,user_id,role)
    VALUES (v_house,v_user,'owner') RETURNING id INTO v_member;
    INSERT INTO public.audit_logs(household_id,actor_member_id,action,entity_id)
    VALUES (v_house,v_member,'household_created',v_house);
    v_response := jsonb_build_object('ok',true,'data',jsonb_build_object(
        'household_id',v_house,'member_id',v_member,'role','owner'));
    RETURN unisplit_security.household_save(v_user,'create_household',p_idempotency_key,v_hash,v_response);
END;
$$;

CREATE FUNCTION public.create_invitation(p_household_id uuid, p_token_hash text, p_idempotency_key text)
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_member uuid; v_hash text; v_replay jsonb; v_inv uuid; v_expires timestamptz; v_response jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id=v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_household_id IS NULL OR p_token_hash IS NULL OR p_token_hash !~ '^[0-9a-f]{64}$'
       OR NOT unisplit_security.valid_household_key(p_idempotency_key) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;
    PERFORM unisplit_security.lock_household_actor(v_user);
    IF NOT EXISTS (SELECT 1 FROM public.household_members
                   WHERE household_id=p_household_id AND user_id=v_user AND left_at IS NULL AND role='owner') THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF NOT unisplit_security.lock_household(p_household_id) THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    SELECT id INTO v_member FROM public.household_members
    WHERE household_id=p_household_id AND user_id=v_user AND left_at IS NULL AND role='owner';
    IF NOT FOUND THEN RETURN unisplit_security.household_error('FORBIDDEN'); END IF;
    v_hash := unisplit_security.household_hash(jsonb_build_object('household_id',p_household_id,'token_hash',p_token_hash));
    v_replay := unisplit_security.household_replay(v_user,'create_invitation',p_idempotency_key,v_hash);
    IF v_replay IS NOT NULL THEN RETURN v_replay; END IF;
    IF EXISTS (SELECT 1 FROM public.invitations WHERE token_hash=p_token_hash) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;
    v_expires := clock_timestamp() + interval '24 hours';
    INSERT INTO public.invitations(household_id,token_hash,expires_at,status,created_by_member_id)
    VALUES(p_household_id,p_token_hash,v_expires,'pending',v_member) RETURNING id INTO v_inv;
    INSERT INTO public.audit_logs(household_id,actor_member_id,action,entity_id)
    VALUES(p_household_id,v_member,'invitation_created',v_inv);
    v_response := jsonb_build_object('ok',true,'data',jsonb_build_object('invitation_id',v_inv,'expires_at',v_expires));
    RETURN unisplit_security.household_save(v_user,'create_invitation',p_idempotency_key,v_hash,v_response);
EXCEPTION WHEN unique_violation THEN
    -- A token hash concurrently created in a different household cannot be reused.
    RETURN unisplit_security.household_error('INVALID_INPUT');
END;
$$;

CREATE FUNCTION public.join_household(p_token text, p_idempotency_key text) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_token_hash text; v_hash text; v_replay jsonb; v_house uuid; v_inv uuid;
    v_member uuid; v_status text; v_expires timestamptz; v_now timestamptz;
    v_response jsonb; v_count integer;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id=v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF NOT unisplit_security.valid_household_key(p_idempotency_key) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;
    PERFORM unisplit_security.lock_household_actor(v_user);
    IF p_token IS NOT NULL AND p_token ~ '^[0-9a-f]{64}$' THEN
        v_token_hash := encode(extensions.digest(decode(p_token,'hex'),'sha256'),'hex');
    END IF;
    -- Never persist the raw token, including in request hashes.
    v_hash := unisplit_security.household_hash(jsonb_build_object('token',p_token));
    v_replay := unisplit_security.household_replay(v_user,'join_household',p_idempotency_key,v_hash);
    IF v_replay IS NOT NULL THEN
        IF v_replay ->> 'code' = 'IDEMPOTENCY_CONFLICT' OR v_replay ->> 'code' = 'INVALID_INVITATION' THEN
            RETURN v_replay;
        END IF;
        v_house := (v_replay #>> '{data,household_id}')::uuid;
        IF unisplit_security.active_household_member(v_house,v_user) IS NULL THEN
            RETURN unisplit_security.household_error('FORBIDDEN');
        END IF;
        RETURN v_replay;
    END IF;
    v_now := clock_timestamp();
    DELETE FROM unisplit_security.invitation_failures
    WHERE user_id=v_user AND attempted_at <= v_now - interval '15 minutes';
    SELECT count(*) INTO v_count FROM unisplit_security.invitation_failures WHERE user_id=v_user;
    IF v_count >= 5 THEN RETURN unisplit_security.household_error('RATE_LIMITED'); END IF;
    IF EXISTS (SELECT 1 FROM public.household_members WHERE user_id=v_user AND left_at IS NULL) THEN
        RETURN unisplit_security.household_error('MEMBERSHIP_CONFLICT');
    END IF;
    SELECT household_id INTO v_house FROM public.invitations WHERE token_hash=v_token_hash;
    IF v_house IS NOT NULL AND unisplit_security.lock_household(v_house) THEN
        SELECT id,status,expires_at INTO v_inv,v_status,v_expires FROM public.invitations
        WHERE token_hash=v_token_hash AND household_id=v_house FOR UPDATE;
    END IF;
    IF v_inv IS NULL OR v_status <> 'pending' OR v_expires <= clock_timestamp() THEN
        INSERT INTO unisplit_security.invitation_failures(user_id,attempted_at) VALUES(v_user,clock_timestamp());
        v_response := unisplit_security.household_error('INVALID_INVITATION');
        RETURN unisplit_security.household_save(v_user,'join_household',p_idempotency_key,v_hash,v_response);
    END IF;
    IF (SELECT count(*) FROM public.household_members WHERE household_id=v_house AND left_at IS NULL) >= 20 THEN
        RETURN unisplit_security.household_error('MEMBERSHIP_CONFLICT');
    END IF;
    INSERT INTO public.household_members(household_id,user_id,role)
    VALUES(v_house,v_user,'member') RETURNING id INTO v_member;
    UPDATE public.invitations SET status='accepted' WHERE id=v_inv;
    INSERT INTO public.audit_logs(household_id,actor_member_id,action,entity_id)
    VALUES(v_house,v_member,'household_joined',v_member);
    v_response := jsonb_build_object('ok',true,'data',jsonb_build_object('household_id',v_house,'member_id',v_member,'role','member'));
    RETURN unisplit_security.household_save(v_user,'join_household',p_idempotency_key,v_hash,v_response);
END;
$$;

CREATE FUNCTION public.transfer_ownership(p_household_id uuid, p_target_member_id uuid, p_idempotency_key text)
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_member uuid; v_owner uuid; v_hash text; v_replay jsonb; v_response jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id=v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_household_id IS NULL OR p_target_member_id IS NULL
       OR NOT unisplit_security.valid_household_key(p_idempotency_key) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;
    PERFORM unisplit_security.lock_household_actor(v_user);
    v_member := unisplit_security.active_household_member(p_household_id,v_user);
    -- A former owner may replay a prior transfer, but other members cannot acquire the lock.
    IF NOT EXISTS (SELECT 1 FROM public.household_members
                   WHERE id=v_member AND role='owner' AND left_at IS NULL)
       AND NOT EXISTS (SELECT 1 FROM public.idempotency_keys
                       WHERE user_id=v_user AND operation='transfer_ownership' AND key=p_idempotency_key) THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF v_member IS NULL OR NOT unisplit_security.lock_household(p_household_id) THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    v_member := unisplit_security.active_household_member(p_household_id,v_user);
    IF v_member IS NULL THEN RETURN unisplit_security.household_error('FORBIDDEN'); END IF;
    SELECT id INTO v_owner FROM public.household_members WHERE household_id=p_household_id AND role='owner' AND left_at IS NULL;
    v_hash := unisplit_security.household_hash(jsonb_build_object('household_id',p_household_id,'target_member_id',p_target_member_id));
    v_replay := unisplit_security.household_replay(v_user,'transfer_ownership',p_idempotency_key,v_hash);
    IF v_replay IS NOT NULL THEN
        IF v_replay ->> 'code' = 'IDEMPOTENCY_CONFLICT' AND v_owner=v_member THEN RETURN v_replay; END IF;
        IF v_replay ->> 'ok' = 'true' AND v_owner=p_target_member_id
           AND (v_replay #>> '{data,new_owner_member_id}')::uuid=v_owner THEN RETURN v_replay; END IF;
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF v_owner IS DISTINCT FROM v_member OR p_target_member_id=v_member THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF NOT EXISTS (SELECT 1 FROM public.household_members WHERE id=p_target_member_id
                   AND household_id=p_household_id AND left_at IS NULL AND role='member') THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    UPDATE public.household_members SET role='member' WHERE id=v_member;
    UPDATE public.household_members SET role='owner' WHERE id=p_target_member_id;
    INSERT INTO public.audit_logs(household_id,actor_member_id,action,entity_id)
    VALUES(p_household_id,v_member,'ownership_transferred',p_target_member_id);
    v_response := jsonb_build_object('ok',true,'data',jsonb_build_object(
        'household_id',p_household_id,'new_owner_member_id',p_target_member_id));
    RETURN unisplit_security.household_save(v_user,'transfer_ownership',p_idempotency_key,v_hash,v_response);
END;
$$;

-- Read the caller's current household and active members for membership management.
CREATE FUNCTION public.get_my_household() RETURNS jsonb
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = '' AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_house uuid;
    v_name text;
    v_members jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id=v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    SELECT h.id,h.name INTO v_house,v_name
    FROM public.household_members m JOIN public.households h ON h.id=m.household_id
    WHERE m.user_id=v_user AND m.left_at IS NULL AND h.archived_at IS NULL;
    IF NOT FOUND THEN RETURN unisplit_security.household_error('NOT_FOUND'); END IF;
    SELECT coalesce(jsonb_agg(jsonb_build_object(
        'member_id',m.id,'display_name',p.display_name,'role',m.role
    ) ORDER BY (m.role='owner') DESC,m.joined_at,m.id),'[]'::jsonb)
    INTO v_members FROM public.household_members m JOIN public.profiles p ON p.id=m.user_id
    WHERE m.household_id=v_house AND m.left_at IS NULL;
    RETURN jsonb_build_object('ok',true,'data',jsonb_build_object(
        'household_id',v_house,'name',v_name,'members',v_members));
END;
$$;

ALTER FUNCTION unisplit_security.check_household_owner() OWNER TO postgres;
ALTER FUNCTION public.create_household(text,text) OWNER TO postgres;
ALTER FUNCTION public.create_invitation(uuid,text,text) OWNER TO postgres;
ALTER FUNCTION public.join_household(text,text) OWNER TO postgres;
ALTER FUNCTION public.transfer_ownership(uuid,uuid,text) OWNER TO postgres;
ALTER FUNCTION public.get_my_household() OWNER TO postgres;
-- Definer functions are owned by the migration owner and callable only by authenticated.
REVOKE ALL ON ALL FUNCTIONS IN SCHEMA unisplit_security FROM PUBLIC, anon, authenticated;
-- Restore the existing T03 policy helpers' authenticated grants.
GRANT EXECUTE ON FUNCTION unisplit_security.is_active_member(uuid),
    unisplit_security.can_read_profile(uuid), unisplit_security.is_own_member(uuid,uuid),
    unisplit_security.can_read_member_event(uuid,uuid,timestamptz),
    unisplit_security.can_read_revision(uuid,uuid),
    unisplit_security.can_read_settlement_event(uuid,uuid,timestamptz) TO authenticated;
REVOKE ALL ON FUNCTION public.get_my_household(), public.create_household(text,text), public.create_invitation(uuid,text,text),
    public.join_household(text,text), public.transfer_ownership(uuid,uuid,text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.get_my_household(), public.create_household(text,text), public.create_invitation(uuid,text,text),
    public.join_household(text,text), public.transfer_ownership(uuid,uuid,text) TO authenticated;
