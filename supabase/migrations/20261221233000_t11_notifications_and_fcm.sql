-- T11-NOTIFICATIONS: Device push token registry, notification read/list RPCs,
-- member_joined notification emission, and Realtime publication for notifications.
-- Free-tier architecture: Supabase PostgreSQL + Database Webhook -> Edge Function -> FCM HTTP v1.

-- 1. Device push tokens table (private; accessed only via SECURITY DEFINER RPCs and service_role).
CREATE TABLE IF NOT EXISTS public.device_push_tokens (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    token text NOT NULL,
    platform text NOT NULL DEFAULT 'android',
    locale text NOT NULL DEFAULT 'tr',
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT device_push_tokens_token_len CHECK (length(trim(token)) BETWEEN 20 AND 4096),
    CONSTRAINT device_push_tokens_platform_check CHECK (platform IN ('android', 'ios', 'web')),
    CONSTRAINT device_push_tokens_locale_check CHECK (locale IN ('tr', 'en', 'ar')),
    CONSTRAINT device_push_tokens_token_unique UNIQUE (token)
);

CREATE INDEX IF NOT EXISTS idx_device_push_tokens_user_id
    ON public.device_push_tokens (user_id);

ALTER TABLE public.device_push_tokens ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.device_push_tokens FORCE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE public.device_push_tokens FROM PUBLIC, anon, authenticated;

-- 2. Register or atomically reassign a device push token to the authenticated user.
-- Reassignment on conflict guarantees that signing in as a new account on the same
-- device immediately stops push delivery for any previous account on that token.
CREATE OR REPLACE FUNCTION public.register_push_token(
    p_token text,
    p_platform text DEFAULT 'android',
    p_locale text DEFAULT 'tr'
)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_token text := trim(coalesce(p_token, ''));
    v_platform text := lower(trim(coalesce(p_platform, 'android')));
    v_locale text := lower(trim(coalesce(p_locale, 'tr')));
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;

    IF length(v_token) < 20 OR length(v_token) > 4096
       OR v_platform NOT IN ('android', 'ios', 'web')
       OR v_locale NOT IN ('tr', 'en', 'ar') THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    INSERT INTO public.device_push_tokens (
        user_id,
        token,
        platform,
        locale,
        created_at,
        updated_at
    )
    VALUES (
        v_user,
        v_token,
        v_platform,
        v_locale,
        clock_timestamp(),
        clock_timestamp()
    )
    ON CONFLICT (token) DO UPDATE
        SET user_id = EXCLUDED.user_id,
            platform = EXCLUDED.platform,
            locale = EXCLUDED.locale,
            updated_at = clock_timestamp();

    RETURN jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'registered', true,
            'platform', v_platform,
            'locale', v_locale
        )
    );
END;
$$;

ALTER FUNCTION public.register_push_token(text, text, text) OWNER TO postgres;
REVOKE ALL ON FUNCTION public.register_push_token(text, text, text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.register_push_token(text, text, text) TO authenticated;

-- 3. Unregister a device push token belonging to the authenticated user (called on sign-out).
CREATE OR REPLACE FUNCTION public.unregister_push_token(p_token text)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_token text := trim(coalesce(p_token, ''));
    v_removed boolean := false;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;

    IF length(v_token) < 20 OR length(v_token) > 4096 THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    DELETE FROM public.device_push_tokens
    WHERE user_id = v_user
      AND token = v_token;

    v_removed := FOUND;

    RETURN jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object('removed', v_removed)
    );
END;
$$;

ALTER FUNCTION public.unregister_push_token(text) OWNER TO postgres;
REVOKE ALL ON FUNCTION public.unregister_push_token(text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.unregister_push_token(text) TO authenticated;

-- 4. List authenticated active member's notifications in a household with safe metadata.
CREATE OR REPLACE FUNCTION public.list_my_notifications(
    p_household_id uuid,
    p_limit integer DEFAULT 50,
    p_offset integer DEFAULT 0
)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_member uuid;
    v_unread integer := 0;
    v_items jsonb := '[]'::jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;

    IF p_household_id IS NULL
       OR p_limit IS NULL OR p_limit < 1 OR p_limit > 100
       OR p_offset IS NULL OR p_offset < 0 THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    v_member := unisplit_security.active_household_member(p_household_id, v_user);
    IF v_member IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    SELECT count(*)::integer
      INTO v_unread
      FROM public.notifications n
     WHERE n.household_id = p_household_id
       AND n.recipient_member_id = v_member
       AND n.read_at IS NULL;

    SELECT coalesce(jsonb_agg(item ORDER BY created_at DESC, id DESC), '[]'::jsonb)
      INTO v_items
      FROM (
          SELECT
              n.id,
              n.created_at,
              jsonb_build_object(
                  'id', n.id,
                  'household_id', n.household_id,
                  'event_type', n.event_type,
                  'entity_id', n.entity_id,
                  'event_key', n.event_key,
                  'created_at', n.created_at,
                  'read_at', n.read_at,
                  'actor_name', CASE
                      WHEN n.event_type = 'expense_created' THEN exp_payer_prof.display_name
                      WHEN n.event_type = 'member_joined' THEN joined_prof.display_name
                      WHEN n.event_type = 'settlement_requested' THEN set_payer_prof.display_name
                      WHEN n.event_type IN ('settlement_confirmed', 'settlement_rejected') THEN set_recv_prof.display_name
                      WHEN n.event_type = 'settlement_cancelled' THEN set_payer_prof.display_name
                      ELSE NULL
                  END,
                  'summary', CASE
                      WHEN n.event_type = 'expense_created' THEN exp_rev.description
                      ELSE NULL
                  END,
                  'amount_minor', CASE
                      WHEN n.event_type = 'expense_created' THEN exp_rev.amount_minor
                      WHEN n.event_type IN (
                          'settlement_requested',
                          'settlement_confirmed',
                          'settlement_rejected',
                          'settlement_cancelled'
                      ) THEN st.amount_minor
                      ELSE NULL
                  END
              ) AS item
          FROM public.notifications n
          LEFT JOIN public.expenses e
              ON n.event_type = 'expense_created'
             AND e.id = n.entity_id
             AND e.household_id = n.household_id
          LEFT JOIN public.expense_revisions exp_rev
              ON exp_rev.id = e.current_revision_id
             AND exp_rev.household_id = n.household_id
          LEFT JOIN public.household_members exp_payer_hm
              ON exp_payer_hm.id = exp_rev.payer_member_id
             AND exp_payer_hm.household_id = n.household_id
          LEFT JOIN public.profiles exp_payer_prof
              ON exp_payer_prof.id = exp_payer_hm.user_id
          LEFT JOIN public.household_members joined_hm
              ON n.event_type = 'member_joined'
             AND joined_hm.id = n.entity_id
             AND joined_hm.household_id = n.household_id
          LEFT JOIN public.profiles joined_prof
              ON joined_prof.id = joined_hm.user_id
          LEFT JOIN public.settlements st
              ON n.event_type IN (
                  'settlement_requested',
                  'settlement_confirmed',
                  'settlement_rejected',
                  'settlement_cancelled'
              )
             AND st.id = n.entity_id
             AND st.household_id = n.household_id
          LEFT JOIN public.household_members set_payer_hm
              ON set_payer_hm.id = st.payer_member_id
             AND set_payer_hm.household_id = n.household_id
          LEFT JOIN public.profiles set_payer_prof
              ON set_payer_prof.id = set_payer_hm.user_id
          LEFT JOIN public.household_members set_recv_hm
              ON set_recv_hm.id = st.receiver_member_id
             AND set_recv_hm.household_id = n.household_id
          LEFT JOIN public.profiles set_recv_prof
              ON set_recv_prof.id = set_recv_hm.user_id
          WHERE n.household_id = p_household_id
            AND n.recipient_member_id = v_member
          ORDER BY n.created_at DESC, n.id DESC
          LIMIT p_limit
          OFFSET p_offset
      ) sub;

    RETURN jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'unread_count', v_unread,
            'notifications', v_items
        )
    );
END;
$$;

ALTER FUNCTION public.list_my_notifications(uuid, integer, integer) OWNER TO postgres;
REVOKE ALL ON FUNCTION public.list_my_notifications(uuid, integer, integer) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.list_my_notifications(uuid, integer, integer) TO authenticated;

-- 5. Mark a single notification as read (only for the recipient active member).
CREATE OR REPLACE FUNCTION public.mark_notification_read(p_notification_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_id uuid;
    v_read_at timestamptz;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;

    IF p_notification_id IS NULL THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    UPDATE public.notifications n
       SET read_at = coalesce(n.read_at, clock_timestamp())
      FROM public.household_members hm
     WHERE n.id = p_notification_id
       AND hm.id = n.recipient_member_id
       AND hm.household_id = n.household_id
       AND hm.user_id = v_user
       AND hm.left_at IS NULL
    RETURNING n.id, n.read_at INTO v_id, v_read_at;

    IF NOT FOUND THEN
        RETURN unisplit_security.household_error('NOT_FOUND');
    END IF;

    RETURN jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'notification_id', v_id,
            'read_at', v_read_at
        )
    );
END;
$$;

ALTER FUNCTION public.mark_notification_read(uuid) OWNER TO postgres;
REVOKE ALL ON FUNCTION public.mark_notification_read(uuid) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.mark_notification_read(uuid) TO authenticated;

-- 6. Mark all unread notifications for the caller's active membership in a household as read.
CREATE OR REPLACE FUNCTION public.mark_all_notifications_read(p_household_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_member uuid;
    v_count integer := 0;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;

    IF p_household_id IS NULL THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    v_member := unisplit_security.active_household_member(p_household_id, v_user);
    IF v_member IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    UPDATE public.notifications
       SET read_at = clock_timestamp()
     WHERE household_id = p_household_id
       AND recipient_member_id = v_member
       AND read_at IS NULL;

    GET DIAGNOSTICS v_count = ROW_COUNT;

    RETURN jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object('marked_count', v_count)
    );
END;
$$;

ALTER FUNCTION public.mark_all_notifications_read(uuid) OWNER TO postgres;
REVOKE ALL ON FUNCTION public.mark_all_notifications_read(uuid) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.mark_all_notifications_read(uuid) TO authenticated;

-- 7. Emit member_joined notifications to existing active household members on join_household.
-- Preserves 100% of T09-INVITE-08 8-char and legacy 64-hex invitation handling.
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

    INSERT INTO public.notifications (
        household_id,
        recipient_member_id,
        event_type,
        entity_id,
        event_key
    )
    SELECT
        v_house,
        hm.id,
        'member_joined',
        v_member,
        'member_joined:' || v_member::text
    FROM public.household_members hm
    WHERE hm.household_id = v_house
      AND hm.left_at IS NULL
      AND hm.id <> v_member
    ON CONFLICT (recipient_member_id, event_key) DO NOTHING;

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

-- 8. Add public.notifications to supabase_realtime publication (RLS already enforces recipient isolation).
-- public.device_push_tokens is intentionally excluded.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
        CREATE PUBLICATION supabase_realtime;
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime'
          AND schemaname = 'public'
          AND tablename = 'notifications'
    ) THEN
        ALTER PUBLICATION supabase_realtime ADD TABLE public.notifications;
    END IF;
END $$;
