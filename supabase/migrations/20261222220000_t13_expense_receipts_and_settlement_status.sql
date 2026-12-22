-- T13: Expense receipts (private storage bucket + append-only unisplit_security.expense_receipts)
-- and server-derived settlement status (is_settled, settled_at) for Paid Expenses & 7-day auto-hide.
-- Preserves T02/T03 invariants: 18 public tables, 8 unisplit_security SECURITY DEFINER helpers,
-- append-only financial history, zero direct client writes.

CREATE TABLE IF NOT EXISTS unisplit_security.expense_receipts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id uuid NOT NULL REFERENCES public.households(id) ON DELETE RESTRICT,
    expense_id uuid NOT NULL,
    revision_id uuid NOT NULL,
    uploaded_by_member_id uuid NOT NULL,
    storage_path text NOT NULL CHECK (
        char_length(storage_path) BETWEEN 5 AND 255
        AND storage_path ~ '^[0-9a-f-]{36}/[0-9a-f-]{36}\.(jpg|jpeg|png|webp)$'
    ),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_expense_receipts_revision UNIQUE (household_id, revision_id),
    CONSTRAINT fk_expense_receipts_revision FOREIGN KEY (household_id, revision_id)
        REFERENCES public.expense_revisions(household_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_expense_receipts_expense FOREIGN KEY (household_id, expense_id)
        REFERENCES public.expenses(household_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_expense_receipts_uploader FOREIGN KEY (household_id, uploaded_by_member_id)
        REFERENCES public.household_members(household_id, id) ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS idx_expense_receipts_expense
    ON unisplit_security.expense_receipts (household_id, expense_id);

ALTER TABLE unisplit_security.expense_receipts ENABLE ROW LEVEL SECURITY;
ALTER TABLE unisplit_security.expense_receipts FORCE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE unisplit_security.expense_receipts FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS trg_expense_receipts_prevent_mutation ON unisplit_security.expense_receipts;
CREATE TRIGGER trg_expense_receipts_prevent_mutation
    BEFORE UPDATE OR DELETE ON unisplit_security.expense_receipts
    FOR EACH ROW EXECUTE FUNCTION public.prevent_mutation();

-- Private Supabase Storage bucket for expense receipts (max 5 MB, JPEG/PNG/WebP only).
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
    'receipts',
    'receipts',
    false,
    5242880,
    ARRAY['image/jpeg', 'image/png', 'image/webp']
)
ON CONFLICT (id) DO UPDATE
    SET public = false,
        file_size_limit = 5242880,
        allowed_mime_types = ARRAY['image/jpeg', 'image/png', 'image/webp'];

DROP POLICY IF EXISTS receipts_select_active_member ON storage.objects;
CREATE POLICY receipts_select_active_member
    ON storage.objects
    FOR SELECT
    TO authenticated
    USING (
        bucket_id = 'receipts'
        AND name ~ '^[0-9a-f-]{36}/[0-9a-f-]{36}\.(jpg|jpeg|png|webp)$'
        AND unisplit_security.is_active_member(split_part(name, '/', 1)::uuid)
    );

DROP POLICY IF EXISTS receipts_insert_active_member ON storage.objects;
CREATE POLICY receipts_insert_active_member
    ON storage.objects
    FOR INSERT
    TO authenticated
    WITH CHECK (
        bucket_id = 'receipts'
        AND name ~ '^[0-9a-f-]{36}/[0-9a-f-]{36}\.(jpg|jpeg|png|webp)$'
        AND unisplit_security.is_active_member(split_part(name, '/', 1)::uuid)
    );

-- ============================================================================
-- RPC: attach_expense_receipt
-- ============================================================================
CREATE OR REPLACE FUNCTION public.attach_expense_receipt(
    p_household_id uuid,
    p_expense_id uuid,
    p_revision_id uuid,
    p_storage_path text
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
    v_created_by uuid;
    v_changed_by uuid;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (
        SELECT 1 FROM public.profiles WHERE id = v_user AND deleted_at IS NULL
    ) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;

    IF p_household_id IS NULL
       OR p_expense_id IS NULL
       OR p_revision_id IS NULL
       OR v_path !~ '^[0-9a-f-]{36}/[0-9a-f-]{36}\.(jpg|jpeg|png|webp)$'
       OR split_part(v_path, '/', 1) <> lower(p_household_id::text) THEN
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

    SELECT e.created_by_member_id, r.changed_by_member_id
      INTO v_created_by, v_changed_by
      FROM public.expenses e
      JOIN public.expense_revisions r
        ON r.household_id = e.household_id
       AND r.expense_id = e.id
     WHERE e.household_id = p_household_id
       AND e.id = p_expense_id
       AND r.id = p_revision_id;

    IF NOT FOUND THEN
        RETURN unisplit_security.household_error('NOT_FOUND');
    END IF;

    IF v_actor_member <> v_created_by AND v_actor_member <> v_changed_by THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    INSERT INTO unisplit_security.expense_receipts (
        household_id,
        expense_id,
        revision_id,
        uploaded_by_member_id,
        storage_path
    )
    VALUES (
        p_household_id,
        p_expense_id,
        p_revision_id,
        v_actor_member,
        v_path
    )
    ON CONFLICT (household_id, revision_id) DO NOTHING;

    RETURN jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'expense_id', p_expense_id,
            'revision_id', p_revision_id,
            'receipt_path', v_path
        )
    );
END;
$$;

-- ============================================================================
-- Update list_household_expenses to include receipt_path, is_settled, settled_at
-- ============================================================================
CREATE OR REPLACE FUNCTION public.list_household_expenses(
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
    IF unisplit_security.active_household_member(p_household_id, v_user) IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    WITH current_debts AS (
        SELECT
            CASE WHEN b.signed_minor > 0 THEN b.low_member_id ELSE b.high_member_id END AS debtor_id,
            CASE WHEN b.signed_minor > 0 THEN b.high_member_id ELSE b.low_member_id END AS creditor_id
          FROM unisplit_security.pairwise_balances(p_household_id) b
    ),
    expense_rows AS (
        SELECT
            e.id AS expense_id,
            e.created_by_member_id,
            e.created_at,
            r.id AS revision_id,
            r.version,
            r.payer_member_id,
            r.amount_minor,
            r.category_id,
            r.expense_date,
            r.description,
            r.reason,
            r.changed_by_member_id,
            r.status,
            r.created_at AS revision_created_at,
            er.storage_path AS receipt_path,
            (
                SELECT count(*)::integer
                  FROM public.expense_revisions rc
                 WHERE rc.household_id = e.household_id
                   AND rc.expense_id = e.id
            ) AS revision_count,
            CASE
                WHEN r.status <> 'active' THEN false
                WHEN EXISTS (
                    SELECT 1
                      FROM public.expense_splits s
                      JOIN current_debts d
                        ON d.debtor_id = s.member_id
                       AND d.creditor_id = r.payer_member_id
                     WHERE s.household_id = r.household_id
                       AND s.revision_id = r.id
                       AND s.member_id <> r.payer_member_id
                       AND s.amount_minor > 0
                ) THEN false
                WHEN EXISTS (
                    SELECT 1
                      FROM public.expense_splits s
                      JOIN public.settlements st
                        ON st.household_id = r.household_id
                       AND st.payer_member_id = s.member_id
                       AND st.receiver_member_id = r.payer_member_id
                       AND st.status = 'pending'
                     WHERE s.household_id = r.household_id
                       AND s.revision_id = r.id
                       AND s.member_id <> r.payer_member_id
                       AND s.amount_minor > 0
                ) THEN false
                ELSE true
            END AS is_settled
          FROM public.expenses e
          JOIN public.expense_revisions r
            ON r.household_id = e.household_id
           AND r.expense_id = e.id
           AND r.id = e.current_revision_id
          LEFT JOIN unisplit_security.expense_receipts er
            ON er.household_id = r.household_id
           AND er.revision_id = r.id
         WHERE e.household_id = p_household_id
         ORDER BY r.expense_date DESC, e.created_at DESC, e.id DESC
         LIMIT p_limit
        OFFSET p_offset
    )
    SELECT coalesce(jsonb_agg(item), '[]'::jsonb)
      INTO v_items
      FROM (
          SELECT jsonb_build_object(
              'expense_id', x.expense_id,
              'created_by_member_id', x.created_by_member_id,
              'created_at', x.created_at,
              'revision_count', x.revision_count,
              'is_settled', x.is_settled,
              'settled_at', CASE
                  WHEN NOT x.is_settled THEN NULL
                  ELSE coalesce(
                      (
                          SELECT max(st.resolved_at)
                            FROM public.settlements st
                           WHERE st.household_id = p_household_id
                             AND st.status = 'confirmed'
                             AND st.receiver_member_id = x.payer_member_id
                             AND st.resolved_at >= x.revision_created_at
                             AND EXISTS (
                                 SELECT 1
                                   FROM public.expense_splits s
                                  WHERE s.household_id = p_household_id
                                    AND s.revision_id = x.revision_id
                                    AND s.member_id = st.payer_member_id
                                    AND s.member_id <> x.payer_member_id
                             )
                      ),
                      x.revision_created_at
                  )
              END,
              'current_revision', jsonb_build_object(
                  'revision_id', x.revision_id,
                  'version', x.version,
                  'payer_member_id', x.payer_member_id,
                  'amount_minor', x.amount_minor,
                  'category_id', x.category_id,
                  'expense_date', x.expense_date,
                  'description', x.description,
                  'reason', x.reason,
                  'changed_by_member_id', x.changed_by_member_id,
                  'status', x.status,
                  'created_at', x.revision_created_at,
                  'receipt_path', x.receipt_path,
                  'splits', (
                      SELECT coalesce(
                          jsonb_agg(
                              jsonb_build_object(
                                  'member_id', s.member_id,
                                  'amount_minor', s.amount_minor
                              )
                              ORDER BY s.member_id ASC
                          ),
                          '[]'::jsonb
                      )
                        FROM public.expense_splits s
                       WHERE s.household_id = p_household_id
                         AND s.revision_id = x.revision_id
                  )
              )
          ) AS item
            FROM expense_rows x
      ) sub;

    RETURN jsonb_build_object('ok', true, 'data', jsonb_build_object('expenses', v_items));
END;
$$;

-- ============================================================================
-- Update get_expense_revisions to include receipt_path on every revision
-- ============================================================================
CREATE OR REPLACE FUNCTION public.get_expense_revisions(
    p_household_id uuid,
    p_expense_id uuid
)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_is_active boolean;
    v_items jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_household_id IS NULL OR p_expense_id IS NULL THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    v_is_active := (unisplit_security.active_household_member(p_household_id, v_user) IS NOT NULL);

    SELECT coalesce(
        jsonb_agg(
            jsonb_build_object(
                'revision_id', r.id,
                'version', r.version,
                'payer_member_id', r.payer_member_id,
                'amount_minor', r.amount_minor,
                'category_id', r.category_id,
                'expense_date', r.expense_date,
                'description', r.description,
                'reason', r.reason,
                'changed_by_member_id', r.changed_by_member_id,
                'status', r.status,
                'created_at', r.created_at,
                'receipt_path', er.storage_path,
                'splits', (
                    SELECT coalesce(
                        jsonb_agg(
                            jsonb_build_object(
                                'member_id', s.member_id,
                                'amount_minor', s.amount_minor
                            )
                            ORDER BY s.member_id ASC
                        ),
                        '[]'::jsonb
                    )
                      FROM public.expense_splits s
                     WHERE s.household_id = r.household_id
                       AND s.revision_id = r.id
                )
            )
            ORDER BY r.version ASC
        ),
        '[]'::jsonb
    )
      INTO v_items
      FROM public.expense_revisions r
      LEFT JOIN unisplit_security.expense_receipts er
        ON er.household_id = r.household_id
       AND er.revision_id = r.id
     WHERE r.household_id = p_household_id
       AND r.expense_id = p_expense_id
       AND (
           v_is_active
           OR EXISTS (
               SELECT 1
                 FROM public.household_members m
                WHERE m.household_id = r.household_id
                  AND m.user_id = v_user
                  AND m.left_at IS NOT NULL
                  AND r.created_at >= m.joined_at
                  AND r.created_at < m.left_at
                  AND (
                      r.payer_member_id = m.id
                      OR EXISTS (
                          SELECT 1
                            FROM public.expense_splits s
                           WHERE s.household_id = r.household_id
                             AND s.revision_id = r.id
                             AND s.member_id = m.id
                      )
                  )
           )
       );

    IF jsonb_array_length(v_items) = 0 THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    RETURN jsonb_build_object('ok', true, 'data', jsonb_build_object('revisions', v_items));
END;
$$;

ALTER FUNCTION public.attach_expense_receipt(uuid, uuid, uuid, text) OWNER TO postgres;
ALTER FUNCTION public.list_household_expenses(uuid, integer, integer) OWNER TO postgres;
ALTER FUNCTION public.get_expense_revisions(uuid, uuid) OWNER TO postgres;

REVOKE ALL ON FUNCTION
    public.attach_expense_receipt(uuid, uuid, uuid, text),
    public.list_household_expenses(uuid, integer, integer),
    public.get_expense_revisions(uuid, uuid)
FROM PUBLIC, anon, authenticated;

GRANT EXECUTE ON FUNCTION
    public.attach_expense_receipt(uuid, uuid, uuid, text),
    public.list_household_expenses(uuid, integer, integer),
    public.get_expense_revisions(uuid, uuid)
TO authenticated;
