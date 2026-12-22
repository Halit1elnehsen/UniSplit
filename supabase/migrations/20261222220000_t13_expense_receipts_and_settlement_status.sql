-- T13: Expense receipts (private storage bucket + append-only unisplit_security.expense_receipts)
-- and deterministic FIFO per-expense settlement status (is_settled, settled_at).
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
-- Helper (SECURITY INVOKER): Deterministic FIFO per-expense settlement status
-- ============================================================================
-- Allocates confirmed settlements (net of reversals) and mutual counter-expense
-- offsets chronologically to the oldest pairwise expense obligations first
-- (ORDER BY expense_date ASC, created_at ASC, expense_id ASC).
-- Guarantees:
-- - Partial payments settle oldest expenses first.
-- - Adding a new expense never re-opens an already-settled older expense.
-- - Mutual offsetting between two members settles covered expenses accurately.
-- - Reversing a confirmed settlement removes its credit and re-opens uncovered expenses.
CREATE OR REPLACE FUNCTION unisplit_security.expense_settlement_status(p_household_id uuid)
RETURNS TABLE(
    expense_id uuid,
    is_settled boolean,
    settled_at timestamptz
)
LANGUAGE sql
STABLE
SET search_path = ''
AS $$
    WITH active_expenses AS (
        SELECT
            e.id AS expense_id,
            e.created_at AS expense_created_at,
            r.id AS revision_id,
            r.payer_member_id AS creditor_id,
            r.expense_date,
            r.created_at AS revision_created_at,
            r.status
          FROM public.expenses e
          JOIN public.expense_revisions r
            ON r.household_id = e.household_id
           AND r.expense_id = e.id
           AND r.id = e.current_revision_id
         WHERE e.household_id = p_household_id
    ),
    obligations AS (
        SELECT
            ae.expense_id,
            s.member_id AS debtor_id,
            ae.creditor_id,
            s.amount_minor::numeric AS amount_num,
            sum(s.amount_minor::numeric) OVER (
                PARTITION BY s.member_id, ae.creditor_id
                ORDER BY ae.expense_date ASC, ae.expense_created_at ASC, ae.expense_id ASC
                ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW
            ) AS cum_obligation_end
          FROM active_expenses ae
          JOIN public.expense_splits s
            ON s.household_id = p_household_id
           AND s.revision_id = ae.revision_id
         WHERE ae.status = 'active'
           AND s.member_id <> ae.creditor_id
           AND s.amount_minor > 0
    ),
    -- Source A: Confirmed settlements minus confirmed reversals (pending excluded).
    settlement_credits AS (
        SELECT
            st.payer_member_id AS debtor_id,
            st.receiver_member_id AS creditor_id,
            (
                st.amount_minor::numeric - coalesce(
                    (
                        SELECT sum(rv.amount_minor::numeric)
                          FROM public.settlement_reversals rv
                         WHERE rv.household_id = st.household_id
                           AND rv.original_settlement_id = st.id
                    ),
                    0::numeric
                )
            ) AS credit_num,
            coalesce(st.resolved_at, st.created_at) AS credit_at,
            st.id AS sort_id
          FROM public.settlements st
         WHERE st.household_id = p_household_id
           AND st.status = 'confirmed'
    ),
    -- Source B: Mutual counter-expenses where debtor paid a share for creditor.
    counter_expense_credits AS (
        SELECT
            ae.creditor_id AS debtor_id,
            s.member_id AS creditor_id,
            s.amount_minor::numeric AS credit_num,
            ae.revision_created_at AS credit_at,
            ae.expense_id AS sort_id
          FROM active_expenses ae
          JOIN public.expense_splits s
            ON s.household_id = p_household_id
           AND s.revision_id = ae.revision_id
         WHERE ae.status = 'active'
           AND s.member_id <> ae.creditor_id
           AND s.amount_minor > 0
    ),
    all_credits AS (
        SELECT
            c.debtor_id,
            c.creditor_id,
            c.credit_at,
            sum(c.credit_num) OVER (
                PARTITION BY c.debtor_id, c.creditor_id
                ORDER BY c.credit_at ASC, c.sort_id ASC
                ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW
            ) AS cum_credit_end
          FROM (
              SELECT debtor_id, creditor_id, credit_num, credit_at, sort_id
                FROM settlement_credits
               WHERE credit_num > 0
              UNION ALL
              SELECT debtor_id, creditor_id, credit_num, credit_at, sort_id
                FROM counter_expense_credits
               WHERE credit_num > 0
          ) c
    ),
    obligation_coverage AS (
        SELECT
            o.expense_id,
            (
                SELECT min(ac.credit_at)
                  FROM all_credits ac
                 WHERE ac.debtor_id = o.debtor_id
                   AND ac.creditor_id = o.creditor_id
                   AND ac.cum_credit_end >= o.cum_obligation_end
            ) AS covered_at
          FROM obligations o
    ),
    expense_rollup AS (
        SELECT
            oc.expense_id,
            bool_and(oc.covered_at IS NOT NULL) AS all_covered,
            max(oc.covered_at) AS max_covered_at
          FROM obligation_coverage oc
         GROUP BY oc.expense_id
    )
    SELECT
        ae.expense_id,
        CASE
            WHEN ae.status <> 'active' THEN false
            WHEN er.expense_id IS NULL THEN true
            ELSE er.all_covered
        END AS is_settled,
        CASE
            WHEN ae.status <> 'active' THEN NULL::timestamptz
            WHEN er.expense_id IS NULL THEN ae.revision_created_at
            WHEN er.all_covered THEN er.max_covered_at
            ELSE NULL::timestamptz
        END AS settled_at
      FROM active_expenses ae
      LEFT JOIN expense_rollup er
        ON er.expense_id = ae.expense_id
$$;

ALTER FUNCTION unisplit_security.expense_settlement_status(uuid) OWNER TO postgres;
REVOKE ALL ON FUNCTION unisplit_security.expense_settlement_status(uuid) FROM PUBLIC, anon, authenticated;

-- ============================================================================
-- RPC: attach_expense_receipt (verifies Storage object existence & ownership)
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

    -- Verify the file actually exists in private Storage bucket 'receipts' and is owned by caller
    -- (or was already legitimately attached to an earlier revision of this exact expense).
    IF NOT EXISTS (
        SELECT 1
          FROM storage.objects o
         WHERE o.bucket_id = 'receipts'
           AND o.name = v_path
           AND (
               o.owner = v_user
               OR EXISTS (
                   SELECT 1
                     FROM unisplit_security.expense_receipts existing_r
                    WHERE existing_r.household_id = p_household_id
                      AND existing_r.expense_id = p_expense_id
                      AND existing_r.storage_path = v_path
               )
           )
    ) THEN
        RETURN unisplit_security.household_error('RECEIPT_NOT_FOUND');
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
-- Update list_household_expenses using FIFO expense_settlement_status()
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

    SELECT coalesce(jsonb_agg(item), '[]'::jsonb)
      INTO v_items
      FROM (
          SELECT jsonb_build_object(
              'expense_id', e.id,
              'created_by_member_id', e.created_by_member_id,
              'created_at', e.created_at,
              'revision_count', (
                  SELECT count(*)::integer
                    FROM public.expense_revisions rc
                   WHERE rc.household_id = e.household_id
                     AND rc.expense_id = e.id
              ),
              'is_settled', coalesce(es.is_settled, false),
              'settled_at', es.settled_at,
              'current_revision', jsonb_build_object(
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
          ) AS item
            FROM public.expenses e
            JOIN public.expense_revisions r
              ON r.household_id = e.household_id
             AND r.expense_id = e.id
             AND r.id = e.current_revision_id
            LEFT JOIN unisplit_security.expense_settlement_status(p_household_id) es
              ON es.expense_id = e.id
            LEFT JOIN unisplit_security.expense_receipts er
              ON er.household_id = r.household_id
             AND er.revision_id = r.id
           WHERE e.household_id = p_household_id
           ORDER BY r.expense_date DESC, e.created_at DESC, e.id DESC
           LIMIT p_limit
          OFFSET p_offset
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
