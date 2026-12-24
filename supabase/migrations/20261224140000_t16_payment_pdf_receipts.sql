-- T16: Optional PDF receipt attachments for settlement payments.
-- Preserves all T02/T03/T08/T12/T13 invariants:
--   * 18 public tables (settlement_receipts lives in private unisplit_security schema).
--   * 8 unisplit_security SECURITY DEFINER helpers (zero new helpers added).
--   * Private Storage bucket 'settlement-receipts' (5 MB max, application/pdf only).
--   * Storage RLS restricts upload strictly to the settlement payer and read strictly to the
--     settlement payer or receiver (third-party household members and outsiders are denied).
--   * Attaching a PDF receipt NEVER auto-approves or mutates settlement status.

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

-- Only the authorized settlement parties (payer or receiver) may download the PDF receipt.
DROP POLICY IF EXISTS settlement_receipts_select_party ON storage.objects;
CREATE POLICY settlement_receipts_select_party
    ON storage.objects
    FOR SELECT
    TO authenticated
    USING (
        bucket_id = 'settlement-receipts'
        AND name ~ '^[0-9a-f-]{36}/[0-9a-f-]{36}/[0-9a-f-]{36}\.pdf$'
        AND EXISTS (
            SELECT 1
              FROM public.settlements s
             WHERE s.household_id = split_part(name, '/', 1)::uuid
               AND s.id = split_part(name, '/', 2)::uuid
               AND (
                   unisplit_security.is_own_member(s.household_id, s.payer_member_id)
                   OR unisplit_security.is_own_member(s.household_id, s.receiver_member_id)
               )
        )
    );

-- ============================================================================
-- RPC: attach_settlement_receipt (payer-only, verifies Storage object, never auto-approves)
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
    )
    ON CONFLICT (household_id, settlement_id) DO NOTHING;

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

ALTER FUNCTION public.attach_settlement_receipt(uuid, uuid, text, text) OWNER TO postgres;
ALTER FUNCTION public.list_household_settlements(uuid, integer, integer) OWNER TO postgres;

REVOKE ALL ON FUNCTION
    public.attach_settlement_receipt(uuid, uuid, text, text),
    public.list_household_settlements(uuid, integer, integer)
FROM PUBLIC, anon, authenticated;

GRANT EXECUTE ON FUNCTION
    public.attach_settlement_receipt(uuid, uuid, text, text),
    public.list_household_settlements(uuid, integer, integer)
TO authenticated;
