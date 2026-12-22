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

-- Ensure expense event timestamps advance monotonically even inside a single transaction
-- (matching settlements.resolved_at which already uses clock_timestamp()).
ALTER TABLE public.expenses ALTER COLUMN created_at SET DEFAULT clock_timestamp();
ALTER TABLE public.expense_revisions ALTER COLUMN created_at SET DEFAULT clock_timestamp();

-- ============================================================================
-- Helper (SECURITY INVOKER): Deterministic event-driven FIFO settlement status
-- ============================================================================
-- Replays pairwise financial events in strict ledger creation order
-- (expenses.created_at, settlements.resolved_at) per unordered member pair:
-- 1. Confirmed settlements (net of reversals) close open pairwise obligations FIFO.
--    Once an obligation is closed by a settlement, it is popped from the open queue
--    and NEVER reused as a mutual-offset credit for later expenses.
-- 2. Mutual counter-expenses only net against currently OPEN opposite obligations.
-- 3. Backdated new expenses (earlier expense_date, later created_at) append AFTER
--    earlier ledger entries and NEVER re-open previously settled expenses.
-- 4. settled_at records the exact timestamp of the closing event
--    (GREATEST(closing_event_at, obligation_effective_at)), never predating the expense.
CREATE OR REPLACE FUNCTION unisplit_security.expense_settlement_status(p_household_id uuid)
RETURNS TABLE(
    expense_id uuid,
    is_settled boolean,
    settled_at timestamptz
)
LANGUAGE plpgsql
STABLE
SET search_path = ''
AS $$
DECLARE
    v_ev record;
    v_cur_lo uuid := NULL;
    v_cur_hi uuid := NULL;

    -- Open FIFO obligation queues for pair_lo -> pair_hi and pair_hi -> pair_lo
    v_lo_exp uuid[] := ARRAY[]::uuid[];
    v_lo_rem bigint[] := ARRAY[]::bigint[];
    v_lo_eff timestamptz[] := ARRAY[]::timestamptz[];
    v_lo_head int := 1;

    v_hi_exp uuid[] := ARRAY[]::uuid[];
    v_hi_rem bigint[] := ARRAY[]::bigint[];
    v_hi_eff timestamptz[] := ARRAY[]::timestamptz[];
    v_hi_head int := 1;

    -- Unapplied settlement overpayment credits (e.g. if an expense was later edited downward)
    v_lo_cred_rem bigint[] := ARRAY[]::bigint[];
    v_lo_cred_at timestamptz[] := ARRAY[]::timestamptz[];
    v_lo_cred_head int := 1;

    v_hi_cred_rem bigint[] := ARRAY[]::bigint[];
    v_hi_cred_at timestamptz[] := ARRAY[]::timestamptz[];
    v_hi_cred_head int := 1;

    -- Obligation outcomes collected across all pairs
    v_res_exp uuid[] := ARRAY[]::uuid[];
    v_res_cov boolean[] := ARRAY[]::boolean[];
    v_res_at timestamptz[] := ARRAY[]::timestamptz[];

    v_rem bigint;
    v_apply bigint;
    v_closed_at timestamptz;
    v_opp_eff timestamptz;
    v_i int;
BEGIN
    FOR v_ev IN
        WITH active_expenses AS (
            SELECT
                e.id AS expense_id,
                e.created_at AS expense_created_at,
                r.id AS revision_id,
                r.payer_member_id AS creditor_id,
                r.created_at AS revision_created_at
              FROM public.expenses e
              JOIN public.expense_revisions r
                ON r.household_id = e.household_id
               AND r.expense_id = e.id
               AND r.id = e.current_revision_id
             WHERE e.household_id = p_household_id
               AND r.status = 'active'
        ),
        expense_events AS (
            SELECT
                LEAST(s.member_id, ae.creditor_id) AS pair_lo,
                GREATEST(s.member_id, ae.creditor_id) AS pair_hi,
                (s.member_id < ae.creditor_id) AS is_lo_to_hi,
                ae.expense_created_at AS event_at,
                GREATEST(ae.expense_created_at, ae.revision_created_at) AS effective_at,
                1 AS event_kind,
                ae.expense_id AS event_id,
                ae.expense_id AS expense_id,
                s.amount_minor AS amount_minor
              FROM active_expenses ae
              JOIN public.expense_splits s
                ON s.household_id = p_household_id
               AND s.revision_id = ae.revision_id
             WHERE s.member_id <> ae.creditor_id
               AND s.amount_minor > 0
        ),
        settlement_events AS (
            SELECT
                LEAST(st.payer_member_id, st.receiver_member_id) AS pair_lo,
                GREATEST(st.payer_member_id, st.receiver_member_id) AS pair_hi,
                (st.payer_member_id < st.receiver_member_id) AS is_lo_to_hi,
                coalesce(st.resolved_at, st.created_at) AS event_at,
                coalesce(st.resolved_at, st.created_at) AS effective_at,
                2 AS event_kind,
                st.id AS event_id,
                NULL::uuid AS expense_id,
                (
                    st.amount_minor - coalesce(
                        (
                            SELECT sum(rv.amount_minor)::bigint
                              FROM public.settlement_reversals rv
                             WHERE rv.household_id = st.household_id
                               AND rv.original_settlement_id = st.id
                        ),
                        0::bigint
                    )
                ) AS amount_minor
              FROM public.settlements st
             WHERE st.household_id = p_household_id
               AND st.status = 'confirmed'
        )
        SELECT *
          FROM (
              SELECT * FROM expense_events
              UNION ALL
              SELECT * FROM settlement_events WHERE amount_minor > 0
          ) ev
         ORDER BY ev.pair_lo ASC, ev.pair_hi ASC, ev.event_at ASC, ev.event_kind ASC, ev.event_id ASC
    LOOP
        -- Flush open queues when moving to a new unordered member pair
        IF v_cur_lo IS DISTINCT FROM v_ev.pair_lo OR v_cur_hi IS DISTINCT FROM v_ev.pair_hi THEN
            IF v_cur_lo IS NOT NULL THEN
                FOR v_i IN v_lo_head .. coalesce(array_length(v_lo_exp, 1), 0) LOOP
                    v_res_exp := array_append(v_res_exp, v_lo_exp[v_i]);
                    v_res_cov := array_append(v_res_cov, false);
                    v_res_at := array_append(v_res_at, NULL::timestamptz);
                END LOOP;
                FOR v_i IN v_hi_head .. coalesce(array_length(v_hi_exp, 1), 0) LOOP
                    v_res_exp := array_append(v_res_exp, v_hi_exp[v_i]);
                    v_res_cov := array_append(v_res_cov, false);
                    v_res_at := array_append(v_res_at, NULL::timestamptz);
                END LOOP;
            END IF;

            v_cur_lo := v_ev.pair_lo;
            v_cur_hi := v_ev.pair_hi;
            v_lo_exp := ARRAY[]::uuid[];
            v_lo_rem := ARRAY[]::bigint[];
            v_lo_eff := ARRAY[]::timestamptz[];
            v_lo_head := 1;
            v_hi_exp := ARRAY[]::uuid[];
            v_hi_rem := ARRAY[]::bigint[];
            v_hi_eff := ARRAY[]::timestamptz[];
            v_hi_head := 1;
            v_lo_cred_rem := ARRAY[]::bigint[];
            v_lo_cred_at := ARRAY[]::timestamptz[];
            v_lo_cred_head := 1;
            v_hi_cred_rem := ARRAY[]::bigint[];
            v_hi_cred_at := ARRAY[]::timestamptz[];
            v_hi_cred_head := 1;
        END IF;

        v_rem := v_ev.amount_minor;
        v_closed_at := NULL;

        IF v_ev.event_kind = 1 THEN
            -- EXPENSE OBLIGATION
            IF v_ev.is_lo_to_hi THEN
                -- 1. Consume any unapplied settlement credit in same direction (lo -> hi)
                WHILE v_rem > 0 AND v_lo_cred_head <= coalesce(array_length(v_lo_cred_rem, 1), 0) LOOP
                    v_apply := LEAST(v_rem, v_lo_cred_rem[v_lo_cred_head]);
                    v_rem := v_rem - v_apply;
                    v_lo_cred_rem[v_lo_cred_head] := v_lo_cred_rem[v_lo_cred_head] - v_apply;
                    v_closed_at := GREATEST(
                        coalesce(v_closed_at, v_ev.effective_at),
                        v_ev.event_at,
                        v_ev.effective_at,
                        v_lo_cred_at[v_lo_cred_head]
                    );
                    IF v_lo_cred_rem[v_lo_cred_head] = 0 THEN
                        v_lo_cred_head := v_lo_cred_head + 1;
                    END IF;
                END LOOP;

                -- 2. Net ONLY against currently OPEN opposite obligations (hi -> lo)
                WHILE v_rem > 0 AND v_hi_head <= coalesce(array_length(v_hi_exp, 1), 0) LOOP
                    v_apply := LEAST(v_rem, v_hi_rem[v_hi_head]);
                    v_opp_eff := v_hi_eff[v_hi_head];
                    v_rem := v_rem - v_apply;
                    v_hi_rem[v_hi_head] := v_hi_rem[v_hi_head] - v_apply;
                    v_closed_at := GREATEST(
                        coalesce(v_closed_at, v_ev.effective_at),
                        v_ev.event_at,
                        v_ev.effective_at,
                        v_opp_eff
                    );
                    IF v_hi_rem[v_hi_head] = 0 THEN
                        v_res_exp := array_append(v_res_exp, v_hi_exp[v_hi_head]);
                        v_res_cov := array_append(v_res_cov, true);
                        v_res_at := array_append(
                            v_res_at,
                            GREATEST(v_ev.event_at, v_ev.effective_at, v_opp_eff)
                        );
                        v_hi_head := v_hi_head + 1;
                    END IF;
                END LOOP;

                IF v_rem = 0 THEN
                    v_res_exp := array_append(v_res_exp, v_ev.expense_id);
                    v_res_cov := array_append(v_res_cov, true);
                    v_res_at := array_append(v_res_at, v_closed_at);
                ELSE
                    v_lo_exp := array_append(v_lo_exp, v_ev.expense_id);
                    v_lo_rem := array_append(v_lo_rem, v_rem);
                    v_lo_eff := array_append(v_lo_eff, v_ev.effective_at);
                END IF;
            ELSE
                -- hi -> lo direction
                WHILE v_rem > 0 AND v_hi_cred_head <= coalesce(array_length(v_hi_cred_rem, 1), 0) LOOP
                    v_apply := LEAST(v_rem, v_hi_cred_rem[v_hi_cred_head]);
                    v_rem := v_rem - v_apply;
                    v_hi_cred_rem[v_hi_cred_head] := v_hi_cred_rem[v_hi_cred_head] - v_apply;
                    v_closed_at := GREATEST(
                        coalesce(v_closed_at, v_ev.effective_at),
                        v_ev.event_at,
                        v_ev.effective_at,
                        v_hi_cred_at[v_hi_cred_head]
                    );
                    IF v_hi_cred_rem[v_hi_cred_head] = 0 THEN
                        v_hi_cred_head := v_hi_cred_head + 1;
                    END IF;
                END LOOP;

                WHILE v_rem > 0 AND v_lo_head <= coalesce(array_length(v_lo_exp, 1), 0) LOOP
                    v_apply := LEAST(v_rem, v_lo_rem[v_lo_head]);
                    v_opp_eff := v_lo_eff[v_lo_head];
                    v_rem := v_rem - v_apply;
                    v_lo_rem[v_lo_head] := v_lo_rem[v_lo_head] - v_apply;
                    v_closed_at := GREATEST(
                        coalesce(v_closed_at, v_ev.effective_at),
                        v_ev.event_at,
                        v_ev.effective_at,
                        v_opp_eff
                    );
                    IF v_lo_rem[v_lo_head] = 0 THEN
                        v_res_exp := array_append(v_res_exp, v_lo_exp[v_lo_head]);
                        v_res_cov := array_append(v_res_cov, true);
                        v_res_at := array_append(
                            v_res_at,
                            GREATEST(v_ev.event_at, v_ev.effective_at, v_opp_eff)
                        );
                        v_lo_head := v_lo_head + 1;
                    END IF;
                END LOOP;

                IF v_rem = 0 THEN
                    v_res_exp := array_append(v_res_exp, v_ev.expense_id);
                    v_res_cov := array_append(v_res_cov, true);
                    v_res_at := array_append(v_res_at, v_closed_at);
                ELSE
                    v_hi_exp := array_append(v_hi_exp, v_ev.expense_id);
                    v_hi_rem := array_append(v_hi_rem, v_rem);
                    v_hi_eff := array_append(v_hi_eff, v_ev.effective_at);
                END IF;
            END IF;
        ELSE
            -- CONFIRMED NET SETTLEMENT
            IF v_ev.is_lo_to_hi THEN
                WHILE v_rem > 0 AND v_lo_head <= coalesce(array_length(v_lo_exp, 1), 0) LOOP
                    v_apply := LEAST(v_rem, v_lo_rem[v_lo_head]);
                    v_rem := v_rem - v_apply;
                    v_lo_rem[v_lo_head] := v_lo_rem[v_lo_head] - v_apply;
                    IF v_lo_rem[v_lo_head] = 0 THEN
                        v_res_exp := array_append(v_res_exp, v_lo_exp[v_lo_head]);
                        v_res_cov := array_append(v_res_cov, true);
                        v_res_at := array_append(v_res_at, GREATEST(v_ev.event_at, v_lo_eff[v_lo_head]));
                        v_lo_head := v_lo_head + 1;
                    END IF;
                END LOOP;
                IF v_rem > 0 THEN
                    v_lo_cred_rem := array_append(v_lo_cred_rem, v_rem);
                    v_lo_cred_at := array_append(v_lo_cred_at, v_ev.event_at);
                END IF;
            ELSE
                WHILE v_rem > 0 AND v_hi_head <= coalesce(array_length(v_hi_exp, 1), 0) LOOP
                    v_apply := LEAST(v_rem, v_hi_rem[v_hi_head]);
                    v_rem := v_rem - v_apply;
                    v_hi_rem[v_hi_head] := v_hi_rem[v_hi_head] - v_apply;
                    IF v_hi_rem[v_hi_head] = 0 THEN
                        v_res_exp := array_append(v_res_exp, v_hi_exp[v_hi_head]);
                        v_res_cov := array_append(v_res_cov, true);
                        v_res_at := array_append(v_res_at, GREATEST(v_ev.event_at, v_hi_eff[v_hi_head]));
                        v_hi_head := v_hi_head + 1;
                    END IF;
                END LOOP;
                IF v_rem > 0 THEN
                    v_hi_cred_rem := array_append(v_hi_cred_rem, v_rem);
                    v_hi_cred_at := array_append(v_hi_cred_at, v_ev.event_at);
                END IF;
            END IF;
        END IF;
    END LOOP;

    -- Flush final member pair's remaining open obligations
    IF v_cur_lo IS NOT NULL THEN
        FOR v_i IN v_lo_head .. coalesce(array_length(v_lo_exp, 1), 0) LOOP
            v_res_exp := array_append(v_res_exp, v_lo_exp[v_i]);
            v_res_cov := array_append(v_res_cov, false);
            v_res_at := array_append(v_res_at, NULL::timestamptz);
        END LOOP;
        FOR v_i IN v_hi_head .. coalesce(array_length(v_hi_exp, 1), 0) LOOP
            v_res_exp := array_append(v_res_exp, v_hi_exp[v_i]);
            v_res_cov := array_append(v_res_cov, false);
            v_res_at := array_append(v_res_at, NULL::timestamptz);
        END LOOP;
    END IF;

    RETURN QUERY
    WITH all_expenses AS (
        SELECT
            e.id AS exp_id,
            GREATEST(e.created_at, r.created_at) AS exp_eff_at,
            r.status
          FROM public.expenses e
          JOIN public.expense_revisions r
            ON r.household_id = e.household_id
           AND r.expense_id = e.id
           AND r.id = e.current_revision_id
         WHERE e.household_id = p_household_id
    ),
    obligation_rows AS (
        SELECT u.exp_id, u.is_cov, u.cov_at
          FROM unnest(v_res_exp, v_res_cov, v_res_at) AS u(exp_id, is_cov, cov_at)
    ),
    rollup AS (
        SELECT
            o.exp_id,
            bool_and(o.is_cov) AS all_cov,
            max(o.cov_at) AS max_cov_at
          FROM obligation_rows o
         GROUP BY o.exp_id
    )
    SELECT
        ae.exp_id AS expense_id,
        CASE
            WHEN ae.status <> 'active' THEN false
            WHEN ru.exp_id IS NULL THEN true
            ELSE ru.all_cov
        END AS is_settled,
        CASE
            WHEN ae.status <> 'active' THEN NULL::timestamptz
            WHEN ru.exp_id IS NULL THEN ae.exp_eff_at
            WHEN ru.all_cov THEN ru.max_cov_at
            ELSE NULL::timestamptz
        END AS settled_at
      FROM all_expenses ae
      LEFT JOIN rollup ru
        ON ru.exp_id = ae.exp_id;
END;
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
