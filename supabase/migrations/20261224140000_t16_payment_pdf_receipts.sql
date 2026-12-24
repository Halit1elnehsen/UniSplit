-- T16: Optional PDF receipt attachments for settlement payments.
-- Preserves all T02/T03/T08/T12/T13 invariants:
--   * 18 public tables (settlement_receipts lives in private unisplit_security schema).
--   * 8 unisplit_security SECURITY DEFINER helpers (zero new helpers added).
--   * Original 5-arg public.request_settlement signature preserved verbatim.
--   * Private Storage bucket 'settlement-receipts' (5 MB max, application/pdf only).
--   * Storage RLS restricts upload strictly to the settlement payer and read strictly to the
--     settlement payer or receiver (third-party household members and outsiders are denied).
--   * Settlements created with a selected receipt (expects_receipt = true) cannot be confirmed
--     by the receiver until the payer's PDF upload and attach_settlement_receipt complete.
--   * Attaching a PDF receipt NEVER auto-approves or mutates settlement status, and attaching
--     a different PDF path to a settlement that already has a receipt returns
--     RECEIPT_ALREADY_ATTACHED instead of falsely succeeding.

ALTER TABLE public.settlements
    ADD COLUMN IF NOT EXISTS expects_receipt boolean NOT NULL DEFAULT false;

CREATE TABLE IF NOT EXISTS unisplit_security.settlement_receipts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id uuid NOT NULL REFERENCES public.households(id) ON DELETE RESTRICT,
    settlement_id uuid NOT NULL,
    uploaded_by_member_id uuid NOT NULL,
    storage_path text NOT NULL CHECK (
        char_length(storage_path) BETWEEN 10 AND 255
        AND storage_path ~ '^[0-9a-f-]{36}/[0-9a-f-]{36}/[0-9a-f-]{36}\.pdf$'
    ),
    file_name text NOT NULL DEFAULT 'dekont.pdf' CHECK (
        char_length(trim(file_name)) BETWEEN 1 AND 180
        AND position('/' IN file_name) = 0
        AND position('\' IN file_name) = 0
    ),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_settlement_receipts_settlement UNIQUE (household_id, settlement_id),
    CONSTRAINT fk_settlement_receipts_settlement FOREIGN KEY (household_id, settlement_id)
        REFERENCES public.settlements(household_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_settlement_receipts_uploader FOREIGN KEY (household_id, uploaded_by_member_id)
        REFERENCES public.household_members(household_id, id) ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS idx_settlement_receipts_settlement
    ON unisplit_security.settlement_receipts (household_id, settlement_id);

ALTER TABLE unisplit_security.settlement_receipts ENABLE ROW LEVEL SECURITY;
ALTER TABLE unisplit_security.settlement_receipts FORCE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE unisplit_security.settlement_receipts FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS trg_settlement_receipts_prevent_mutation
    ON unisplit_security.settlement_receipts;
CREATE TRIGGER trg_settlement_receipts_prevent_mutation
    BEFORE UPDATE OR DELETE ON unisplit_security.settlement_receipts
    FOR EACH ROW EXECUTE FUNCTION public.prevent_mutation();

-- Private Supabase Storage bucket for payment PDF receipts (max 5 MB, application/pdf only).
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
    'settlement-receipts',
    'settlement-receipts',
    false,
    5242880,
    ARRAY['application/pdf']
)
ON CONFLICT (id) DO UPDATE
    SET public = false,
        file_size_limit = 5242880,
        allowed_mime_types = ARRAY['application/pdf'];

-- Only the active settlement payer may upload a PDF under <household_id>/<settlement_id>/<uuid>.pdf.
DROP POLICY IF EXISTS settlement_receipts_insert_payer ON storage.objects;
CREATE POLICY settlement_receipts_insert_payer
    ON storage.objects
    FOR INSERT
    TO authenticated
    WITH CHECK (
        bucket_id = 'settlement-receipts'
        AND name ~ '^[0-9a-f-]{36}/[0-9a-f-]{36}/[0-9a-f-]{36}\.pdf$'
        AND EXISTS (
            SELECT 1
              FROM public.settlements s
             WHERE s.household_id = split_part(name, '/', 1)::uuid
               AND s.id = split_part(name, '/', 2)::uuid
               AND s.status = 'pending'
               AND unisplit_security.is_active_member(s.household_id)
               AND unisplit_security.is_own_member(s.household_id, s.payer_member_id)
        )
    );

-- Helper used by Storage SELECT policy: allows reading ONLY the exact PDF
-- that is actually attached in unisplit_security.settlement_receipts, and ONLY
-- by the authorized settlement payer or receiver.
CREATE OR REPLACE FUNCTION public.can_read_settlement_receipt(
    p_object_name text
)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
    SELECT p_object_name IS NOT NULL
       AND lower(p_object_name) ~ '^[0-9a-f-]{36}/[0-9a-f-]{36}/[0-9a-f-]{36}\.pdf$'
       AND EXISTS (
           SELECT 1
             FROM unisplit_security.settlement_receipts sr
             JOIN public.settlements s
               ON s.household_id = sr.household_id
              AND s.id = sr.settlement_id
            WHERE sr.household_id = split_part(lower(p_object_name), '/', 1)::uuid
              AND sr.settlement_id = split_part(lower(p_object_name), '/', 2)::uuid
              AND sr.storage_path = lower(p_object_name)
              AND unisplit_security.is_active_member(s.household_id)
              AND (
                  unisplit_security.is_own_member(s.household_id, s.payer_member_id)
                  OR unisplit_security.is_own_member(s.household_id, s.receiver_member_id)
              )
       );
$$;

-- Only the authorized settlement parties (payer or receiver) may download the
-- PDF receipt that is actually attached to the settlement.
DROP POLICY IF EXISTS settlement_receipts_select_party ON storage.objects;
CREATE POLICY settlement_receipts_select_party
    ON storage.objects
    FOR SELECT
    TO authenticated
    USING (
        bucket_id = 'settlement-receipts'
        AND public.can_read_settlement_receipt(name)
    );

-- ============================================================================
-- RPC: request_settlement_with_receipt
-- Marks expects_receipt = true so receiver cannot confirm until PDF attach completes.
-- ============================================================================
CREATE OR REPLACE FUNCTION public.request_settlement_with_receipt(
    p_household_id uuid,
    p_receiver_member_id uuid,
    p_amount_minor bigint,
    p_reason text,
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
    v_reason text := trim(coalesce(p_reason, ''));
    v_hash text;
    v_replay jsonb;
    v_available bigint;
    v_settlement_id uuid;
    v_response jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (
        SELECT 1 FROM public.profiles WHERE id = v_user AND deleted_at IS NULL
    ) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_household_id IS NULL
       OR p_receiver_member_id IS NULL
       OR p_amount_minor IS NULL
       OR p_amount_minor NOT BETWEEN 1 AND 10000000
       OR length(v_reason) > 500
       OR NOT unisplit_security.valid_household_key(p_idempotency_key) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    PERFORM unisplit_security.lock_household_actor(v_user);
    v_actor_member := unisplit_security.active_household_member(p_household_id, v_user);
    IF v_actor_member IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF NOT unisplit_security.lock_household(p_household_id) THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    v_actor_member := unisplit_security.active_household_member(p_household_id, v_user);
    IF v_actor_member IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    v_hash := unisplit_security.household_hash(
        jsonb_build_object(
            'household_id', p_household_id,
            'receiver_member_id', p_receiver_member_id,
            'amount_minor', p_amount_minor,
            'reason', v_reason,
            'expects_receipt', true
        )
    );
    v_replay := unisplit_security.household_replay(
        v_user,
        'request_settlement_with_receipt',
        p_idempotency_key,
        v_hash
    );
    IF v_replay IS NOT NULL THEN
        RETURN v_replay;
    END IF;

    IF p_receiver_member_id = v_actor_member
       OR NOT EXISTS (
           SELECT 1
             FROM public.household_members
            WHERE household_id = p_household_id
              AND id = p_receiver_member_id
              AND left_at IS NULL
       ) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    SELECT available_minor
      INTO v_available
      FROM unisplit_security.payment_capacity(p_household_id, v_actor_member, p_receiver_member_id);

    IF p_amount_minor > v_available THEN
        RETURN unisplit_security.household_error('PAYMENT_EXCEEDS_DEBT');
    END IF;

    INSERT INTO public.settlements (
        household_id,
        payer_member_id,
        receiver_member_id,
        amount_minor,
        status,
        reason,
        expects_receipt
    )
    VALUES (
        p_household_id,
        v_actor_member,
        p_receiver_member_id,
        p_amount_minor,
        'pending',
        v_reason,
        true
    )
    RETURNING id INTO v_settlement_id;

    INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id, details)
    VALUES (
        p_household_id,
        v_actor_member,
        'settlement_requested',
        v_settlement_id,
        jsonb_build_object(
            'receiver_member_id', p_receiver_member_id,
            'amount_minor', p_amount_minor,
            'expects_receipt', true
        )
    );

    INSERT INTO public.notifications (household_id, recipient_member_id, event_type, entity_id, event_key)
    VALUES (
        p_household_id,
        p_receiver_member_id,
        'settlement_requested',
        v_settlement_id,
        'settlement_requested:' || v_settlement_id::text
    )
    ON CONFLICT (recipient_member_id, event_key) DO NOTHING;

    v_response := jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'settlement_id', v_settlement_id,
            'status', 'pending',
            'payer_member_id', v_actor_member,
            'receiver_member_id', p_receiver_member_id,
            'amount_minor', p_amount_minor,
            'receipt_pending', true
        )
    );
    RETURN unisplit_security.household_save(
        v_user,
        'request_settlement_with_receipt',
        p_idempotency_key,
        v_hash,
        v_response
    );
END;
$$;

-- ============================================================================
-- Update confirm_settlement: block confirmation while expected PDF is not attached yet
-- ============================================================================
CREATE OR REPLACE FUNCTION public.confirm_settlement(
    p_household_id uuid,
    p_settlement_id uuid,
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
    v_hash text;
    v_replay jsonb;
    v_payer uuid;
    v_receiver uuid;
    v_amount bigint;
    v_status text;
    v_expects_receipt boolean;
    v_debt bigint;
    v_response jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_household_id IS NULL
       OR p_settlement_id IS NULL
       OR NOT unisplit_security.valid_household_key(p_idempotency_key) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    PERFORM unisplit_security.lock_household_actor(v_user);
    v_actor_member := unisplit_security.active_household_member(p_household_id, v_user);
    IF v_actor_member IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF NOT unisplit_security.lock_household(p_household_id) THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    v_actor_member := unisplit_security.active_household_member(p_household_id, v_user);
    IF v_actor_member IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    v_hash := unisplit_security.household_hash(
        jsonb_build_object('household_id', p_household_id, 'settlement_id', p_settlement_id)
    );
    v_replay := unisplit_security.household_replay(v_user, 'confirm_settlement', p_idempotency_key, v_hash);
    IF v_replay IS NOT NULL THEN
        RETURN v_replay;
    END IF;

    SELECT payer_member_id, receiver_member_id, amount_minor, status, expects_receipt
      INTO v_payer, v_receiver, v_amount, v_status, v_expects_receipt
      FROM public.settlements
     WHERE id = p_settlement_id
       AND household_id = p_household_id
       FOR UPDATE;

    IF NOT FOUND THEN
        RETURN unisplit_security.household_error('NOT_FOUND');
    END IF;
    IF v_receiver <> v_actor_member THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF v_status <> 'pending' THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;
    IF v_expects_receipt AND NOT EXISTS (
        SELECT 1
          FROM unisplit_security.settlement_receipts sr
         WHERE sr.household_id = p_household_id
           AND sr.settlement_id = p_settlement_id
    ) THEN
        RETURN unisplit_security.household_error('RECEIPT_UPLOAD_PENDING');
    END IF;

    SELECT signed_minor
      INTO v_debt
      FROM unisplit_security.directed_balance(p_household_id, v_payer, v_receiver);

    IF v_debt < v_amount THEN
        RETURN unisplit_security.household_error('PAYMENT_EXCEEDS_DEBT');
    END IF;

    UPDATE public.settlements
       SET status = 'confirmed',
           resolved_at = clock_timestamp(),
           resolved_by_member_id = v_actor_member
     WHERE id = p_settlement_id;

    INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id, details)
    VALUES (
        p_household_id,
        v_actor_member,
        'settlement_confirmed',
        p_settlement_id,
        jsonb_build_object('amount_minor', v_amount)
    );

    INSERT INTO public.notifications (household_id, recipient_member_id, event_type, entity_id, event_key)
    VALUES (
        p_household_id,
        v_payer,
        'settlement_confirmed',
        p_settlement_id,
        'settlement_confirmed:' || p_settlement_id::text
    )
    ON CONFLICT (recipient_member_id, event_key) DO NOTHING;

    v_response := jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'settlement_id', p_settlement_id,
            'status', 'confirmed',
            'amount_minor', v_amount
        )
    );
    RETURN unisplit_security.household_save(v_user, 'confirm_settlement', p_idempotency_key, v_hash, v_response);
END;
$$;

-- ============================================================================
-- RPC: attach_settlement_receipt
-- Payer-only, verifies Storage object, idempotent ONLY for the exact same storage_path,
-- rejects different storage_path with RECEIPT_ALREADY_ATTACHED, never auto-approves.
-- ============================================================================
CREATE OR REPLACE FUNCTION public.attach_settlement_receipt(
    p_household_id uuid,
    p_settlement_id uuid,
    p_storage_path text,
    p_file_name text DEFAULT 'dekont.pdf'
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
    v_path text := lower(trim(coalesce(p_storage_path, '')));
    v_file_name text := left(
        regexp_replace(trim(coalesce(p_file_name, '')), '[/\\]+', '_', 'g'),
        180
    );
    v_payer uuid;
    v_status text;
    v_existing_path text;
    v_existing_file_name text;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (
        SELECT 1 FROM public.profiles WHERE id = v_user AND deleted_at IS NULL
    ) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;

    IF p_household_id IS NULL
       OR p_settlement_id IS NULL
       OR v_path !~ '^[0-9a-f-]{36}/[0-9a-f-]{36}/[0-9a-f-]{36}\.pdf$'
       OR split_part(v_path, '/', 1) <> lower(p_household_id::text)
       OR split_part(v_path, '/', 2) <> lower(p_settlement_id::text) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    IF v_file_name = '' THEN
        v_file_name := 'dekont.pdf';
    END IF;
    IF lower(right(v_file_name, 4)) <> '.pdf' THEN
        v_file_name := left(v_file_name, 176) || '.pdf';
    END IF;

    PERFORM unisplit_security.lock_household_actor(v_user);
    v_actor_member := unisplit_security.active_household_member(p_household_id, v_user);
    IF v_actor_member IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    IF NOT unisplit_security.lock_household(p_household_id) THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    SELECT s.payer_member_id, s.status
      INTO v_payer, v_status
      FROM public.settlements s
     WHERE s.household_id = p_household_id
       AND s.id = p_settlement_id;

    IF NOT FOUND THEN
        RETURN unisplit_security.household_error('NOT_FOUND');
    END IF;

    IF v_actor_member <> v_payer THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    SELECT sr.storage_path, sr.file_name
      INTO v_existing_path, v_existing_file_name
      FROM unisplit_security.settlement_receipts sr
     WHERE sr.household_id = p_household_id
       AND sr.settlement_id = p_settlement_id;

    IF FOUND THEN
        IF v_existing_path = v_path THEN
            RETURN jsonb_build_object(
                'ok', true,
                'data', jsonb_build_object(
                    'settlement_id', p_settlement_id,
                    'receipt_path', v_existing_path,
                    'receipt_file_name', v_existing_file_name
                )
            );
        END IF;
        RETURN unisplit_security.household_error('RECEIPT_ALREADY_ATTACHED');
    END IF;

    IF v_status <> 'pending' THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM storage.objects o
         WHERE o.bucket_id = 'settlement-receipts'
           AND o.name = v_path
           AND o.owner = v_user
    ) THEN
        RETURN unisplit_security.household_error('RECEIPT_NOT_FOUND');
    END IF;

    INSERT INTO unisplit_security.settlement_receipts (
        household_id,
        settlement_id,
        uploaded_by_member_id,
        storage_path,
        file_name
    )
    VALUES (
        p_household_id,
        p_settlement_id,
        v_actor_member,
        v_path,
        v_file_name
    );

    RETURN jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'settlement_id', p_settlement_id,
            'receipt_path', v_path,
            'receipt_file_name', v_file_name
        )
    );
END;
$$;

-- ============================================================================
-- Update list_household_settlements to expose receipt_path ONLY to settlement parties
-- and expose receipt_pending when expects_receipt = true and receipt is not yet attached.
-- ============================================================================
CREATE OR REPLACE FUNCTION public.list_household_settlements(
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
    v_actor_member uuid;
    v_items jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_household_id IS NULL
       OR p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 100
       OR p_offset IS NULL OR p_offset < 0 THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;
    v_actor_member := unisplit_security.active_household_member(p_household_id, v_user);
    IF v_actor_member IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    SELECT coalesce(jsonb_agg(item), '[]'::jsonb)
      INTO v_items
      FROM (
          SELECT jsonb_build_object(
              'settlement_id', s.id,
              'payer_member_id', s.payer_member_id,
              'receiver_member_id', s.receiver_member_id,
              'amount_minor', s.amount_minor,
              'status', s.status,
              'reason', s.reason,
              'created_at', s.created_at,
              'resolved_at', s.resolved_at,
              'reversed', EXISTS (
                  SELECT 1 FROM public.settlement_reversals r WHERE r.original_settlement_id = s.id
              ),
              'receipt_pending', (s.expects_receipt AND sr.storage_path IS NULL),
              'receipt_path', CASE
                  WHEN v_actor_member IN (s.payer_member_id, s.receiver_member_id)
                  THEN sr.storage_path
                  ELSE NULL
              END,
              'receipt_file_name', CASE
                  WHEN v_actor_member IN (s.payer_member_id, s.receiver_member_id)
                  THEN sr.file_name
                  ELSE NULL
              END
          ) AS item
            FROM public.settlements s
            LEFT JOIN unisplit_security.settlement_receipts sr
              ON sr.household_id = s.household_id
             AND sr.settlement_id = s.id
           WHERE s.household_id = p_household_id
           ORDER BY s.created_at DESC, s.id DESC
           LIMIT p_limit
          OFFSET p_offset
      ) sub;

    RETURN jsonb_build_object('ok', true, 'data', jsonb_build_object('settlements', v_items));
END;
$$;

-- ============================================================================
-- RPC: clear_settlement_receipt_requirement
-- Allows the payer of a pending settlement to opt out of attaching a PDF after
-- an upload failure so the receiver is never permanently blocked from approving.
-- ============================================================================
CREATE OR REPLACE FUNCTION public.clear_settlement_receipt_requirement(
    p_household_id uuid,
    p_settlement_id uuid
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
    v_payer uuid;
    v_status text;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (
        SELECT 1 FROM public.profiles WHERE id = v_user AND deleted_at IS NULL
    ) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;

    IF p_household_id IS NULL OR p_settlement_id IS NULL THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    PERFORM unisplit_security.lock_household_actor(v_user);
    v_actor_member := unisplit_security.active_household_member(p_household_id, v_user);
    IF v_actor_member IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    IF NOT unisplit_security.lock_household(p_household_id) THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    SELECT s.payer_member_id, s.status
      INTO v_payer, v_status
      FROM public.settlements s
     WHERE s.household_id = p_household_id
       AND s.id = p_settlement_id
       FOR UPDATE;

    IF NOT FOUND THEN
        RETURN unisplit_security.household_error('NOT_FOUND');
    END IF;

    IF v_actor_member <> v_payer THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    IF v_status <> 'pending' THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM unisplit_security.settlement_receipts sr
         WHERE sr.household_id = p_household_id
           AND sr.settlement_id = p_settlement_id
    ) THEN
        UPDATE public.settlements
           SET expects_receipt = false
         WHERE household_id = p_household_id
           AND id = p_settlement_id;
    END IF;

    RETURN jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'settlement_id', p_settlement_id,
            'receipt_pending', false
        )
    );
END;
$$;

ALTER FUNCTION public.can_read_settlement_receipt(text) OWNER TO postgres;
ALTER FUNCTION public.request_settlement_with_receipt(uuid, uuid, bigint, text, text) OWNER TO postgres;
ALTER FUNCTION public.confirm_settlement(uuid, uuid, text) OWNER TO postgres;
ALTER FUNCTION public.attach_settlement_receipt(uuid, uuid, text, text) OWNER TO postgres;
ALTER FUNCTION public.clear_settlement_receipt_requirement(uuid, uuid) OWNER TO postgres;
ALTER FUNCTION public.list_household_settlements(uuid, integer, integer) OWNER TO postgres;

REVOKE ALL ON FUNCTION
    public.can_read_settlement_receipt(text),
    public.request_settlement_with_receipt(uuid, uuid, bigint, text, text),
    public.confirm_settlement(uuid, uuid, text),
    public.attach_settlement_receipt(uuid, uuid, text, text),
    public.clear_settlement_receipt_requirement(uuid, uuid),
    public.list_household_settlements(uuid, integer, integer)
FROM PUBLIC, anon, authenticated;

GRANT EXECUTE ON FUNCTION
    public.can_read_settlement_receipt(text),
    public.request_settlement_with_receipt(uuid, uuid, bigint, text, text),
    public.confirm_settlement(uuid, uuid, text),
    public.attach_settlement_receipt(uuid, uuid, text, text),
    public.clear_settlement_receipt_requirement(uuid, uuid),
    public.list_household_settlements(uuid, integer, integer)
TO authenticated;
