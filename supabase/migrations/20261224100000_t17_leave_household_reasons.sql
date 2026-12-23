-- T17: Household management fixes — structured leave_household block reasons & solo-owner archive.
-- Preserves all T02/T03/T05/T07/T08/T12 invariants:
--   * 18 public tables, 8 unisplit_security SECURITY DEFINER helpers.
--   * code = 'MEMBERSHIP_CONFLICT' preserved on all blocked departures (backward-compatible with T08).
--   * Adds structured 'reason' field: 'PENDING_SETTLEMENT' | 'OPEN_BALANCE' | 'OWNER_MUST_TRANSFER'.
--   * Sole active owner with zero household balances & zero pending settlements may leave and
--     archive the household cleanly (consistent with T12 delete_my_account & membership_requires_owner).

CREATE OR REPLACE FUNCTION public.leave_household(
    p_household_id uuid,
    p_idempotency_key text
)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_actor_member uuid;
    v_role text;
    v_other_active integer := 0;
    v_hash text;
    v_replay jsonb;
    v_archived boolean := false;
    v_response jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_household_id IS NULL OR NOT unisplit_security.valid_household_key(p_idempotency_key) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    PERFORM unisplit_security.lock_household_actor(v_user);
    v_hash := unisplit_security.household_hash(jsonb_build_object('household_id', p_household_id));
    v_replay := unisplit_security.household_replay(v_user, 'leave_household', p_idempotency_key, v_hash);
    IF v_replay IS NOT NULL THEN
        IF v_replay ->> 'code' = 'IDEMPOTENCY_CONFLICT' THEN
            RETURN v_replay;
        END IF;
        IF EXISTS (
            SELECT 1 FROM public.household_members
             WHERE household_id = p_household_id AND user_id = v_user
        ) THEN
            RETURN v_replay;
        END IF;
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    v_actor_member := unisplit_security.active_household_member(p_household_id, v_user);
    IF v_actor_member IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF NOT unisplit_security.lock_household(p_household_id) THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    SELECT m.id, m.role
      INTO v_actor_member, v_role
      FROM public.household_members m
     WHERE m.household_id = p_household_id
       AND m.user_id = v_user
       AND m.left_at IS NULL;

    IF NOT FOUND THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    -- 1. Block if caller has any pending settlement (as payer or receiver).
    IF EXISTS (
        SELECT 1
          FROM public.settlements s
         WHERE s.household_id = p_household_id
           AND s.status = 'pending'
           AND v_actor_member IN (s.payer_member_id, s.receiver_member_id)
    ) THEN
        RETURN jsonb_build_object(
            'ok', false,
            'code', 'MEMBERSHIP_CONFLICT',
            'reason', 'PENDING_SETTLEMENT'
        );
    END IF;

    -- 2. Block if caller has any non-zero pairwise debt or receivable.
    IF EXISTS (
        SELECT 1
          FROM unisplit_security.pairwise_balances(p_household_id) b
         WHERE v_actor_member IN (b.low_member_id, b.high_member_id)
    ) THEN
        RETURN jsonb_build_object(
            'ok', false,
            'code', 'MEMBERSHIP_CONFLICT',
            'reason', 'OPEN_BALANCE'
        );
    END IF;

    -- 3. Owner rule: must transfer ownership if other active members exist.
    --    Sole active owner with zero household-wide balances & pending settlements archives cleanly.
    IF v_role = 'owner' THEN
        SELECT COUNT(*)::integer
          INTO v_other_active
          FROM public.household_members m
         WHERE m.household_id = p_household_id
           AND m.left_at IS NULL
           AND m.id <> v_actor_member;

        IF v_other_active > 0 THEN
            RETURN jsonb_build_object(
                'ok', false,
                'code', 'MEMBERSHIP_CONFLICT',
                'reason', 'OWNER_MUST_TRANSFER'
            );
        END IF;

        IF EXISTS (
            SELECT 1
              FROM public.settlements s
             WHERE s.household_id = p_household_id
               AND s.status = 'pending'
        ) THEN
            RETURN jsonb_build_object(
                'ok', false,
                'code', 'MEMBERSHIP_CONFLICT',
                'reason', 'PENDING_SETTLEMENT'
            );
        END IF;

        IF EXISTS (
            SELECT 1
              FROM unisplit_security.pairwise_balances(p_household_id)
        ) THEN
            RETURN jsonb_build_object(
                'ok', false,
                'code', 'MEMBERSHIP_CONFLICT',
                'reason', 'OPEN_BALANCE'
            );
        END IF;

        UPDATE public.household_members
           SET left_at = clock_timestamp()
         WHERE id = v_actor_member;

        UPDATE public.households
           SET archived_at = coalesce(archived_at, clock_timestamp())
         WHERE id = p_household_id;

        INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id)
        VALUES
            (p_household_id, v_actor_member, 'member_left', v_actor_member),
            (p_household_id, v_actor_member, 'household_archived', p_household_id);

        v_archived := true;
    ELSE
        UPDATE public.household_members
           SET left_at = clock_timestamp()
         WHERE id = v_actor_member;

        INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id)
        VALUES (p_household_id, v_actor_member, 'member_left', v_actor_member);
    END IF;

    v_response := jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'household_id', p_household_id,
            'member_id', v_actor_member,
            'left', true,
            'household_archived', v_archived
        )
    );
    RETURN unisplit_security.household_save(v_user, 'leave_household', p_idempotency_key, v_hash, v_response);
END;
$$;

ALTER FUNCTION public.leave_household(uuid, text) OWNER TO postgres;
REVOKE ALL ON FUNCTION public.leave_household(uuid, text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.leave_household(uuid, text) TO authenticated;
