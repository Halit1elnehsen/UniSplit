-- T12: Profile display name update and secure account deletion with financial history preservation.
-- All writes remain behind authenticated SECURITY DEFINER RPCs owned by postgres with SET search_path = ''.
-- Direct INSERT/UPDATE/DELETE privileges on public.profiles remain revoked from PUBLIC, anon, and authenticated.

ALTER TABLE public.profiles
    ADD COLUMN IF NOT EXISTS deleted_at timestamptz;

-- Reject deleted accounts across every RPC that validates caller identity via household_actor().
CREATE OR REPLACE FUNCTION unisplit_security.household_actor() RETURNS uuid
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = '' AS $$
    SELECT CASE
        WHEN auth.uid() IS NOT NULL
         AND coalesce(
             nullif(current_setting('request.jwt.claims', true), '')::jsonb ->> 'is_anonymous',
             'false'
         ) = 'false'
         AND NOT EXISTS (
             SELECT 1
               FROM public.profiles p
              WHERE p.id = auth.uid()
                AND p.deleted_at IS NOT NULL
         )
        THEN auth.uid()
        ELSE NULL
    END
$$;

ALTER FUNCTION unisplit_security.household_actor() OWNER TO postgres;
REVOKE ALL ON FUNCTION unisplit_security.household_actor() FROM PUBLIC, anon, authenticated;

-- Prevent deleted accounts from reading profiles while still allowing active household members
-- to read anonymized 'Deleted User' display_name on historical records.
CREATE OR REPLACE FUNCTION unisplit_security.can_read_profile(p_user uuid)
RETURNS boolean LANGUAGE sql STABLE SECURITY DEFINER SET search_path = ''
AS $$
    SELECT auth.uid() IS NOT NULL
       AND NOT EXISTS (
           SELECT 1
             FROM public.profiles self_p
            WHERE self_p.id = auth.uid()
              AND self_p.deleted_at IS NOT NULL
       )
       AND (
           p_user = auth.uid()
           OR EXISTS (
               SELECT 1
                 FROM public.household_members mine
                 JOIN public.household_members other
                   ON other.household_id = mine.household_id
                WHERE mine.user_id = auth.uid()
                  AND mine.left_at IS NULL
                  AND other.user_id = p_user
           )
       )
$$;

ALTER FUNCTION unisplit_security.can_read_profile(uuid) OWNER TO postgres;
REVOKE ALL ON FUNCTION unisplit_security.can_read_profile(uuid) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION unisplit_security.can_read_profile(uuid) TO authenticated;

-- ============================================================================
-- RPC 1: update_my_display_name
-- ============================================================================
CREATE OR REPLACE FUNCTION public.update_my_display_name(
    p_display_name text
)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_normalized text;
    v_email_norm text;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (
        SELECT 1
          FROM public.profiles
         WHERE id = v_user
           AND deleted_at IS NULL
    ) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;

    v_normalized := regexp_replace(trim(coalesce(p_display_name, '')), '\s+', ' ', 'g');
    IF char_length(v_normalized) < 2
       OR char_length(v_normalized) > 80
       OR position('@' IN v_normalized) > 0 THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    SELECT lower(trim(coalesce(email, '')))
      INTO v_email_norm
      FROM auth.users
     WHERE id = v_user;

    IF v_email_norm IS NOT NULL
       AND v_email_norm <> ''
       AND position(v_email_norm IN lower(v_normalized)) > 0 THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    UPDATE public.profiles
       SET display_name = v_normalized
     WHERE id = v_user
       AND deleted_at IS NULL;

    IF NOT FOUND THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;

    RETURN jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'user_id', v_user,
            'display_name', v_normalized
        )
    );
END;
$$;

-- ============================================================================
-- RPC 2: delete_my_account
-- ============================================================================
-- Enforces:
-- 1. No active debt or receivable in the caller's active household.
-- 2. No pending settlement (as payer or receiver) in the caller's active household.
-- 3. Active owner with other active members must transfer ownership first.
-- 4. Sole active owner with zero balances & zero pending settlements archives the household cleanly.
-- 5. Preserves immutable financial history (expenses, revisions, splits, settlements, audit logs)
--    while anonymizing public.profiles and auth.users and revoking tokens/sessions/identities.
CREATE OR REPLACE FUNCTION public.delete_my_account(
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
    v_hash text;
    v_replay jsonb;
    v_member_id uuid;
    v_household_id uuid;
    v_role text;
    v_other_active integer;
    v_response jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (
        SELECT 1
          FROM public.profiles
         WHERE id = v_user
           AND deleted_at IS NULL
    ) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;

    IF NOT unisplit_security.valid_household_key(p_idempotency_key) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    -- Lock order matches T05-T08: actor guard FIRST, then household lock.
    PERFORM unisplit_security.lock_household_actor(v_user);

    v_hash := unisplit_security.household_hash(jsonb_build_object('user_id', v_user));
    v_replay := unisplit_security.household_replay(v_user, 'delete_my_account', p_idempotency_key, v_hash);
    IF v_replay IS NOT NULL THEN
        RETURN v_replay;
    END IF;

    SELECT id, household_id, role
      INTO v_member_id, v_household_id, v_role
      FROM public.household_members
     WHERE user_id = v_user
       AND left_at IS NULL;

    IF FOUND THEN
        IF NOT unisplit_security.lock_household(v_household_id) THEN
            RETURN unisplit_security.household_error('FORBIDDEN');
        END IF;

        -- Re-read active membership after acquiring household lock.
        SELECT id, role
          INTO v_member_id, v_role
          FROM public.household_members
         WHERE household_id = v_household_id
           AND user_id = v_user
           AND left_at IS NULL;

        IF FOUND THEN
            -- 1. Block if caller has any pending settlement (checked before balance so pending payments report clearly).
            IF EXISTS (
                SELECT 1
                  FROM public.settlements s
                 WHERE s.household_id = v_household_id
                   AND s.status = 'pending'
                   AND v_member_id IN (s.payer_member_id, s.receiver_member_id)
            ) THEN
                RETURN unisplit_security.household_error('ACCOUNT_DELETE_PENDING_SETTLEMENT');
            END IF;

            -- 2. Block if caller has any non-zero debt or credit.
            IF EXISTS (
                SELECT 1
                  FROM unisplit_security.pairwise_balances(v_household_id) b
                 WHERE v_member_id IN (b.low_member_id, b.high_member_id)
            ) THEN
                RETURN unisplit_security.household_error('ACCOUNT_DELETE_HAS_BALANCE');
            END IF;

            -- 3. Owner check: must transfer ownership if other active members exist.
            IF v_role = 'owner' THEN
                SELECT COUNT(*)
                  INTO v_other_active
                  FROM public.household_members
                 WHERE household_id = v_household_id
                   AND left_at IS NULL
                   AND id <> v_member_id;

                IF v_other_active > 0 THEN
                    RETURN unisplit_security.household_error('ACCOUNT_DELETE_OWNER_MUST_TRANSFER');
                END IF;

                -- Sole active owner: verify household-wide zero balance & zero pending settlements before archive.
                IF EXISTS (
                    SELECT 1
                      FROM unisplit_security.pairwise_balances(v_household_id)
                ) THEN
                    RETURN unisplit_security.household_error('ACCOUNT_DELETE_HAS_BALANCE');
                END IF;

                IF EXISTS (
                    SELECT 1
                      FROM public.settlements s
                     WHERE s.household_id = v_household_id
                       AND s.status = 'pending'
                ) THEN
                    RETURN unisplit_security.household_error('ACCOUNT_DELETE_PENDING_SETTLEMENT');
                END IF;

                UPDATE public.household_members
                   SET left_at = clock_timestamp()
                 WHERE id = v_member_id;

                UPDATE public.households
                   SET archived_at = coalesce(archived_at, clock_timestamp())
                 WHERE id = v_household_id;

                INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id)
                VALUES
                    (v_household_id, v_member_id, 'member_left', v_member_id),
                    (v_household_id, v_member_id, 'household_archived', v_household_id);
            ELSE
                UPDATE public.household_members
                   SET left_at = clock_timestamp()
                 WHERE id = v_member_id;

                INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id)
                VALUES (v_household_id, v_member_id, 'member_left', v_member_id);
            END IF;
        END IF;
    END IF;

    -- Anonymize profile while preserving UUID FK for immutable financial history.
    UPDATE public.profiles
       SET display_name = 'Deleted User',
           deleted_at = clock_timestamp()
     WHERE id = v_user;

    -- Delete personal device push tokens and invitation failure logs.
    DELETE FROM unisplit_security.device_push_tokens
     WHERE user_id = v_user;

    DELETE FROM unisplit_security.invitation_failures
     WHERE user_id = v_user;

    -- Revoke auth sessions/tokens/identities and scrub PII from auth.users while keeping FK UUID intact.
    DELETE FROM auth.refresh_tokens
     WHERE user_id = v_user::text;

    DELETE FROM auth.sessions
     WHERE user_id = v_user;

    DELETE FROM auth.identities
     WHERE user_id = v_user;

    UPDATE auth.users
       SET email = 'deleted+' || replace(v_user::text, '-', '') || '@deleted.unisplit.invalid',
           email_confirmed_at = NULL,
           encrypted_password = '',
           raw_user_meta_data = '{}'::jsonb,
           raw_app_meta_data = '{}'::jsonb,
           phone = NULL,
           email_change = '',
           email_change_token_new = '',
           email_change_token_current = '',
           recovery_token = '',
           confirmation_token = '',
           banned_until = 'infinity'::timestamptz,
           deleted_at = clock_timestamp(),
           updated_at = clock_timestamp()
     WHERE id = v_user;

    v_response := jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'user_id', v_user,
            'deleted', true
        )
    );

    RETURN unisplit_security.household_save(v_user, 'delete_my_account', p_idempotency_key, v_hash, v_response);
END;
$$;

ALTER FUNCTION public.update_my_display_name(text) OWNER TO postgres;
ALTER FUNCTION public.delete_my_account(text) OWNER TO postgres;

REVOKE ALL ON FUNCTION
    public.update_my_display_name(text),
    public.delete_my_account(text)
FROM PUBLIC, anon, authenticated;

GRANT EXECUTE ON FUNCTION
    public.update_my_display_name(text),
    public.delete_my_account(text)
TO authenticated;
