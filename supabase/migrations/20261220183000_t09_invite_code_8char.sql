-- T09-INVITE-08: Support 8-character uppercase alphanumeric invitation codes
-- while preserving backward compatibility for unexpired legacy 64-hex tokens.
-- Legacy tokens are never truncated or converted into 8-char codes.

CREATE OR REPLACE FUNCTION public.join_household(p_token text, p_idempotency_key text) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_trimmed text;
    v_canonical text;
    v_token_hash text;
    v_hash text;
    v_replay jsonb;
    v_house uuid;
    v_inv uuid;
    v_member uuid;
    v_status text;
    v_expires timestamptz;
    v_now timestamptz;
    v_response jsonb;
    v_count integer;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF NOT unisplit_security.valid_household_key(p_idempotency_key) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;
    PERFORM unisplit_security.lock_household_actor(v_user);

    v_trimmed := trim(coalesce(p_token, ''));
    IF v_trimmed ~ '^[A-Za-z0-9]{8}$' THEN
        v_canonical := upper(v_trimmed);
        v_token_hash := encode(
            extensions.digest(
                convert_to('unisplit:invite:v2:' || v_canonical, 'UTF8'),
                'sha256'
            ),
            'hex'
        );
    ELSIF v_trimmed ~ '^[0-9A-Fa-f]{64}$' THEN
        v_canonical := lower(v_trimmed);
        v_token_hash := encode(extensions.digest(decode(v_canonical, 'hex'), 'sha256'), 'hex');
    END IF;

    -- Never persist the raw token, including in request hashes.
    v_hash := unisplit_security.household_hash(
        jsonb_build_object('token', coalesce(v_canonical, p_token))
    );
    v_replay := unisplit_security.household_replay(v_user, 'join_household', p_idempotency_key, v_hash);
    IF v_replay IS NOT NULL THEN
        IF v_replay ->> 'code' = 'IDEMPOTENCY_CONFLICT' OR v_replay ->> 'code' = 'INVALID_INVITATION' THEN
            RETURN v_replay;
        END IF;
        v_house := (v_replay #>> '{data,household_id}')::uuid;
        IF unisplit_security.active_household_member(v_house, v_user) IS NULL THEN
            RETURN unisplit_security.household_error('FORBIDDEN');
        END IF;
        RETURN v_replay;
    END IF;

    v_now := clock_timestamp();
    DELETE FROM unisplit_security.invitation_failures
    WHERE user_id = v_user AND attempted_at <= v_now - interval '15 minutes';
    SELECT count(*) INTO v_count FROM unisplit_security.invitation_failures WHERE user_id = v_user;
    IF v_count >= 5 THEN
        RETURN unisplit_security.household_error('RATE_LIMITED');
    END IF;

    IF EXISTS (SELECT 1 FROM public.household_members WHERE user_id = v_user AND left_at IS NULL) THEN
        RETURN unisplit_security.household_error('MEMBERSHIP_CONFLICT');
    END IF;

    IF v_token_hash IS NOT NULL THEN
        SELECT household_id INTO v_house FROM public.invitations WHERE token_hash = v_token_hash;
    END IF;
    IF v_house IS NOT NULL AND unisplit_security.lock_household(v_house) THEN
        SELECT id, status, expires_at INTO v_inv, v_status, v_expires
        FROM public.invitations
        WHERE token_hash = v_token_hash AND household_id = v_house
        FOR UPDATE;
    END IF;

    IF v_inv IS NULL OR v_status <> 'pending' OR v_expires <= clock_timestamp() THEN
        INSERT INTO unisplit_security.invitation_failures(user_id, attempted_at)
        VALUES (v_user, clock_timestamp());
        v_response := unisplit_security.household_error('INVALID_INVITATION');
        RETURN unisplit_security.household_save(v_user, 'join_household', p_idempotency_key, v_hash, v_response);
    END IF;

    IF (SELECT count(*) FROM public.household_members WHERE household_id = v_house AND left_at IS NULL) >= 20 THEN
        RETURN unisplit_security.household_error('MEMBERSHIP_CONFLICT');
    END IF;

    INSERT INTO public.household_members(household_id, user_id, role)
    VALUES (v_house, v_user, 'member')
    RETURNING id INTO v_member;
    UPDATE public.invitations SET status = 'accepted' WHERE id = v_inv;
    INSERT INTO public.audit_logs(household_id, actor_member_id, action, entity_id)
    VALUES (v_house, v_member, 'household_joined', v_member);

    v_response := jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object('household_id', v_house, 'member_id', v_member, 'role', 'member')
    );
    RETURN unisplit_security.household_save(v_user, 'join_household', p_idempotency_key, v_hash, v_response);
END;
$$;

ALTER FUNCTION public.join_household(text, text) OWNER TO postgres;
REVOKE ALL ON FUNCTION public.join_household(text, text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.join_household(text, text) TO authenticated;
