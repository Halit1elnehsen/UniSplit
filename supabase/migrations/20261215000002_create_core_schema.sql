-- T02: UniSplit Core PostgreSQL Schema
-- All financial amounts are stored in integer minor units (kurus, bigint).
-- Max single expense: 100,000 TL (10,000,000 kurus); min single expense: 1 kurus.
-- Max active members per household: 20.
-- RLS is enabled (default-deny) and table/function privileges are explicitly revoked
-- from PUBLIC, anon, and authenticated; RLS policies and RPCs are implemented in T03+.

-- ============================================================================
-- 1. Helper Trigger Functions (append-only, membership limits, split integrity)
-- ============================================================================

CREATE OR REPLACE FUNCTION public.prevent_mutation()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = ''
AS $$
BEGIN
    RAISE EXCEPTION 'Table %.% is append-only; % is not allowed', TG_TABLE_SCHEMA, TG_TABLE_NAME, TG_OP
        USING ERRCODE = '55000';
END;
$$;

CREATE OR REPLACE FUNCTION public.prevent_delete()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = ''
AS $$
BEGIN
    RAISE EXCEPTION 'Deleting rows from %.% is not allowed to preserve financial history', TG_TABLE_SCHEMA, TG_TABLE_NAME
        USING ERRCODE = '55000';
END;
$$;

CREATE OR REPLACE FUNCTION public.enforce_household_member_rules()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = ''
AS $$
DECLARE
    v_active_count integer;
BEGIN
    IF TG_OP = 'UPDATE' THEN
        IF OLD.left_at IS NOT NULL AND NEW.left_at IS NULL THEN
            RAISE EXCEPTION 'Cannot reactivate a historical household membership'
                USING ERRCODE = '23514';
        END IF;
        IF OLD.household_id <> NEW.household_id OR OLD.user_id <> NEW.user_id THEN
            RAISE EXCEPTION 'Cannot change household_id or user_id on household_members'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF NEW.left_at IS NULL THEN
        PERFORM 1 FROM public.households WHERE id = NEW.household_id FOR UPDATE;

        SELECT COUNT(*)
          INTO v_active_count
          FROM public.household_members
         WHERE household_id = NEW.household_id
           AND left_at IS NULL
           AND id <> NEW.id;

        IF v_active_count >= 20 THEN
            RAISE EXCEPTION 'Household cannot exceed 20 active members'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION public.enforce_settlement_immutability()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = ''
AS $$
BEGIN
    IF OLD.status <> 'pending' THEN
        RAISE EXCEPTION 'Resolved settlement (status=%) cannot be modified', OLD.status
            USING ERRCODE = '55000';
    END IF;
    IF OLD.household_id <> NEW.household_id
       OR OLD.payer_member_id <> NEW.payer_member_id
       OR OLD.receiver_member_id <> NEW.receiver_member_id
       OR OLD.amount_minor <> NEW.amount_minor THEN
        RAISE EXCEPTION 'Core financial fields of a settlement cannot be modified'
            USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION public.enforce_report_period_immutability()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = ''
AS $$
BEGIN
    IF OLD.status = 'closed' THEN
        RAISE EXCEPTION 'Closed report period (%-%) cannot be modified or reopened', OLD.period_year, OLD.period_month
            USING ERRCODE = '55000';
    END IF;
    IF OLD.household_id <> NEW.household_id
       OR OLD.period_year <> NEW.period_year
       OR OLD.period_month <> NEW.period_month THEN
        RAISE EXCEPTION 'Report period identity fields cannot be modified'
            USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION public.validate_expense_revision_splits()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = ''
AS $$
DECLARE
    v_revision_id uuid;
    v_status text;
    v_expected_amount bigint;
    v_split_count integer;
    v_split_sum bigint := 0;
    v_row_amount bigint;
BEGIN
    IF TG_TABLE_NAME = 'expense_revisions' THEN
        v_revision_id := NEW.id;
    ELSE
        v_revision_id := NEW.revision_id;
    END IF;

    SELECT status, amount_minor
      INTO v_status, v_expected_amount
      FROM public.expense_revisions
     WHERE id = v_revision_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Expense revision % not found during split validation', v_revision_id
            USING ERRCODE = '23503';
    END IF;

    v_split_count := 0;
    FOR v_row_amount IN
        SELECT amount_minor
          FROM public.expense_splits
         WHERE revision_id = v_revision_id
    LOOP
        v_split_count := v_split_count + 1;
        -- Checked bigint addition: raises 22003 (numeric_value_out_of_range) on overflow.
        v_split_sum := v_split_sum + v_row_amount;
    END LOOP;

    IF v_status = 'active' THEN
        IF v_split_count < 1 THEN
            RAISE EXCEPTION 'Active expense revision % must have at least one split', v_revision_id
                USING ERRCODE = '23514';
        END IF;
        IF v_split_sum <> v_expected_amount THEN
            RAISE EXCEPTION 'Split sum (%) does not equal expense revision amount (%)', v_split_sum, v_expected_amount
                USING ERRCODE = '23514';
        END IF;
    ELSIF v_status = 'cancelled' THEN
        IF v_split_count <> 0 THEN
            RAISE EXCEPTION 'Cancelled expense revision % must not have splits', v_revision_id
                USING ERRCODE = '23514';
        END IF;
    END IF;

    RETURN NULL;
END;
$$;

CREATE OR REPLACE FUNCTION public.safe_add_minor(a bigint, b bigint)
RETURNS bigint
LANGUAGE plpgsql
IMMUTABLE
STRICT
SET search_path = ''
AS $$
BEGIN
    -- PostgreSQL bigint addition natively raises SQLSTATE 22003 on overflow.
    RETURN a + b;
END;
$$;

-- ============================================================================
-- 2. Core Tables
-- ============================================================================

CREATE TABLE public.profiles (
    id uuid PRIMARY KEY REFERENCES auth.users(id) ON DELETE RESTRICT,
    display_name text NOT NULL CHECK (length(trim(display_name)) BETWEEN 1 AND 80),
    language text NOT NULL DEFAULT 'tr' CHECK (language IN ('tr', 'ar', 'en')),
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE public.households (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name text NOT NULL CHECK (length(trim(name)) BETWEEN 1 AND 100),
    created_by uuid NOT NULL REFERENCES public.profiles(id) ON DELETE RESTRICT,
    created_at timestamptz NOT NULL DEFAULT now(),
    archived_at timestamptz,
    CHECK (archived_at IS NULL OR archived_at >= created_at)
);

CREATE TABLE public.household_members (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id uuid NOT NULL REFERENCES public.households(id) ON DELETE RESTRICT,
    user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE RESTRICT,
    role text NOT NULL CHECK (role IN ('owner', 'member')),
    joined_at timestamptz NOT NULL DEFAULT now(),
    left_at timestamptz,
    CHECK (left_at IS NULL OR left_at >= joined_at),
    CONSTRAINT uq_household_members_household_id_id UNIQUE (household_id, id)
);

CREATE UNIQUE INDEX uq_household_members_active_user
    ON public.household_members (user_id)
    WHERE left_at IS NULL;

CREATE UNIQUE INDEX uq_household_members_active_owner
    ON public.household_members (household_id)
    WHERE left_at IS NULL AND role = 'owner';

CREATE INDEX idx_household_members_household_id
    ON public.household_members (household_id);

CREATE INDEX idx_household_members_user_id
    ON public.household_members (user_id);

CREATE TABLE public.invitations (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id uuid NOT NULL REFERENCES public.households(id) ON DELETE RESTRICT,
    token_hash text NOT NULL UNIQUE CHECK (length(token_hash) = 64),
    expires_at timestamptz NOT NULL,
    status text NOT NULL CHECK (status IN ('pending', 'accepted', 'revoked', 'expired')),
    created_by_member_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (expires_at > created_at),
    CONSTRAINT fk_invitations_creator_same_household
        FOREIGN KEY (household_id, created_by_member_id)
        REFERENCES public.household_members(household_id, id)
        ON DELETE RESTRICT
);

CREATE INDEX idx_invitations_household_status
    ON public.invitations (household_id, status);

CREATE TABLE public.categories (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code text NOT NULL UNIQUE CHECK (code ~ '^[a-z][a-z0-9_]{1,49}$'),
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE public.category_translations (
    category_id uuid NOT NULL REFERENCES public.categories(id) ON DELETE RESTRICT,
    locale text NOT NULL CHECK (locale IN ('tr', 'ar', 'en')),
    label text NOT NULL CHECK (length(trim(label)) BETWEEN 1 AND 80),
    PRIMARY KEY (category_id, locale)
);

CREATE TABLE public.expenses (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id uuid NOT NULL REFERENCES public.households(id) ON DELETE RESTRICT,
    created_by_member_id uuid NOT NULL,
    current_revision_id uuid,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_expenses_household_id_id UNIQUE (household_id, id),
    CONSTRAINT fk_expenses_creator_same_household
        FOREIGN KEY (household_id, created_by_member_id)
        REFERENCES public.household_members(household_id, id)
        ON DELETE RESTRICT
);

CREATE INDEX idx_expenses_household_created
    ON public.expenses (household_id, created_at DESC);

CREATE TABLE public.expense_revisions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id uuid NOT NULL REFERENCES public.households(id) ON DELETE RESTRICT,
    expense_id uuid NOT NULL,
    version integer NOT NULL CHECK (version >= 1),
    payer_member_id uuid NOT NULL,
    amount_minor bigint NOT NULL CHECK (amount_minor BETWEEN 1 AND 10000000),
    category_id uuid NOT NULL REFERENCES public.categories(id) ON DELETE RESTRICT,
    expense_date date NOT NULL,
    description text NOT NULL DEFAULT '' CHECK (length(description) <= 500),
    reason text NOT NULL DEFAULT '' CHECK (length(reason) <= 500),
    changed_by_member_id uuid NOT NULL,
    status text NOT NULL CHECK (status IN ('active', 'cancelled')),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_expense_revisions_expense_version UNIQUE (expense_id, version),
    CONSTRAINT uq_expense_revisions_household_id_id UNIQUE (household_id, id),
    CONSTRAINT uq_expense_revisions_household_expense_id UNIQUE (household_id, expense_id, id),
    CONSTRAINT fk_expense_revisions_expense_same_household
        FOREIGN KEY (household_id, expense_id)
        REFERENCES public.expenses(household_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_expense_revisions_payer_same_household
        FOREIGN KEY (household_id, payer_member_id)
        REFERENCES public.household_members(household_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_expense_revisions_changer_same_household
        FOREIGN KEY (household_id, changed_by_member_id)
        REFERENCES public.household_members(household_id, id)
        ON DELETE RESTRICT
);

ALTER TABLE public.expenses
    ADD CONSTRAINT fk_expenses_current_revision_same_expense
    FOREIGN KEY (household_id, id, current_revision_id)
    REFERENCES public.expense_revisions(household_id, expense_id, id)
    ON DELETE RESTRICT
    DEFERRABLE INITIALLY DEFERRED;

CREATE INDEX idx_expense_revisions_household_date
    ON public.expense_revisions (household_id, expense_date);

CREATE INDEX idx_expense_revisions_household_payer
    ON public.expense_revisions (household_id, payer_member_id);

CREATE TABLE public.expense_splits (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id uuid NOT NULL REFERENCES public.households(id) ON DELETE RESTRICT,
    revision_id uuid NOT NULL,
    member_id uuid NOT NULL,
    amount_minor bigint NOT NULL CHECK (amount_minor BETWEEN 0 AND 10000000),
    CONSTRAINT uq_expense_splits_revision_member UNIQUE (revision_id, member_id),
    CONSTRAINT fk_expense_splits_revision_same_household
        FOREIGN KEY (household_id, revision_id)
        REFERENCES public.expense_revisions(household_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_expense_splits_member_same_household
        FOREIGN KEY (household_id, member_id)
        REFERENCES public.household_members(household_id, id)
        ON DELETE RESTRICT
);

CREATE INDEX idx_expense_splits_household_member
    ON public.expense_splits (household_id, member_id);

CREATE TABLE public.settlements (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id uuid NOT NULL REFERENCES public.households(id) ON DELETE RESTRICT,
    payer_member_id uuid NOT NULL,
    receiver_member_id uuid NOT NULL,
    amount_minor bigint NOT NULL CHECK (amount_minor > 0),
    status text NOT NULL CHECK (status IN ('pending', 'confirmed', 'rejected', 'cancelled')),
    reason text NOT NULL DEFAULT '' CHECK (length(reason) <= 500),
    created_at timestamptz NOT NULL DEFAULT now(),
    resolved_at timestamptz,
    resolved_by_member_id uuid,
    CONSTRAINT uq_settlements_household_id_id UNIQUE (household_id, id),
    CHECK (payer_member_id <> receiver_member_id),
    CHECK (
        (status = 'pending' AND resolved_at IS NULL AND resolved_by_member_id IS NULL)
        OR (status <> 'pending' AND resolved_at IS NOT NULL AND resolved_by_member_id IS NOT NULL AND resolved_at >= created_at)
    ),
    CONSTRAINT fk_settlements_payer_same_household
        FOREIGN KEY (household_id, payer_member_id)
        REFERENCES public.household_members(household_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_settlements_receiver_same_household
        FOREIGN KEY (household_id, receiver_member_id)
        REFERENCES public.household_members(household_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_settlements_resolver_same_household
        FOREIGN KEY (household_id, resolved_by_member_id)
        REFERENCES public.household_members(household_id, id)
        ON DELETE RESTRICT
);

CREATE INDEX idx_settlements_household_pair_status
    ON public.settlements (household_id, payer_member_id, receiver_member_id, status);

CREATE TABLE public.settlement_corrections (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id uuid NOT NULL REFERENCES public.households(id) ON DELETE RESTRICT,
    original_settlement_id uuid NOT NULL,
    reason text NOT NULL CHECK (length(trim(reason)) BETWEEN 1 AND 500),
    created_by_member_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_settlement_corrections_household_id_id UNIQUE (household_id, id),
    CONSTRAINT fk_settlement_corrections_settlement_same_household
        FOREIGN KEY (household_id, original_settlement_id)
        REFERENCES public.settlements(household_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_settlement_corrections_creator_same_household
        FOREIGN KEY (household_id, created_by_member_id)
        REFERENCES public.household_members(household_id, id)
        ON DELETE RESTRICT
);

CREATE INDEX idx_settlement_corrections_household_settlement
    ON public.settlement_corrections (household_id, original_settlement_id);

CREATE TABLE public.correction_approvals (
    correction_id uuid NOT NULL,
    household_id uuid NOT NULL REFERENCES public.households(id) ON DELETE RESTRICT,
    member_id uuid NOT NULL,
    approved_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (correction_id, member_id),
    CONSTRAINT fk_correction_approvals_correction_same_household
        FOREIGN KEY (household_id, correction_id)
        REFERENCES public.settlement_corrections(household_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_correction_approvals_member_same_household
        FOREIGN KEY (household_id, member_id)
        REFERENCES public.household_members(household_id, id)
        ON DELETE RESTRICT
);

CREATE TABLE public.settlement_reversals (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id uuid NOT NULL REFERENCES public.households(id) ON DELETE RESTRICT,
    correction_id uuid NOT NULL UNIQUE,
    original_settlement_id uuid NOT NULL,
    amount_minor bigint NOT NULL CHECK (amount_minor > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_settlement_reversals_correction_same_household
        FOREIGN KEY (household_id, correction_id)
        REFERENCES public.settlement_corrections(household_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_settlement_reversals_settlement_same_household
        FOREIGN KEY (household_id, original_settlement_id)
        REFERENCES public.settlements(household_id, id)
        ON DELETE RESTRICT
);

CREATE INDEX idx_settlement_reversals_household_settlement
    ON public.settlement_reversals (household_id, original_settlement_id);

CREATE TABLE public.report_periods (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id uuid NOT NULL REFERENCES public.households(id) ON DELETE RESTRICT,
    period_year smallint NOT NULL CHECK (period_year BETWEEN 2020 AND 2100),
    period_month smallint NOT NULL CHECK (period_month BETWEEN 1 AND 12),
    status text NOT NULL CHECK (status IN ('open', 'closed')),
    closed_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_report_periods_household_ym UNIQUE (household_id, period_year, period_month),
    CONSTRAINT uq_report_periods_household_id_id UNIQUE (household_id, id),
    CHECK (
        (status = 'open' AND closed_at IS NULL)
        OR (status = 'closed' AND closed_at IS NOT NULL AND closed_at >= created_at)
    )
);

CREATE TABLE public.expense_period_postings (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id uuid NOT NULL REFERENCES public.households(id) ON DELETE RESTRICT,
    period_id uuid NOT NULL,
    revision_id uuid NOT NULL UNIQUE,
    previous_revision_id uuid,
    posting_type text NOT NULL CHECK (posting_type IN ('initial', 'adjustment')),
    delta_amount_minor bigint NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (
        (posting_type = 'initial' AND previous_revision_id IS NULL)
        OR (posting_type = 'adjustment' AND previous_revision_id IS NOT NULL AND previous_revision_id <> revision_id)
    ),
    CONSTRAINT fk_postings_period_same_household
        FOREIGN KEY (household_id, period_id)
        REFERENCES public.report_periods(household_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_postings_revision_same_household
        FOREIGN KEY (household_id, revision_id)
        REFERENCES public.expense_revisions(household_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_postings_prev_revision_same_household
        FOREIGN KEY (household_id, previous_revision_id)
        REFERENCES public.expense_revisions(household_id, id)
        ON DELETE RESTRICT
);

CREATE INDEX idx_expense_period_postings_household_period
    ON public.expense_period_postings (household_id, period_id);

CREATE TABLE public.audit_logs (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id uuid NOT NULL REFERENCES public.households(id) ON DELETE RESTRICT,
    actor_member_id uuid,
    action text NOT NULL CHECK (length(trim(action)) BETWEEN 1 AND 100),
    entity_id uuid NOT NULL,
    details jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_audit_logs_actor_same_household
        FOREIGN KEY (household_id, actor_member_id)
        REFERENCES public.household_members(household_id, id)
        ON DELETE RESTRICT
);

CREATE INDEX idx_audit_logs_household_created
    ON public.audit_logs (household_id, created_at DESC);

CREATE TABLE public.idempotency_keys (
    user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE RESTRICT,
    operation text NOT NULL CHECK (length(trim(operation)) BETWEEN 1 AND 100),
    key text NOT NULL CHECK (length(trim(key)) BETWEEN 1 AND 128),
    request_hash text NOT NULL CHECK (length(request_hash) = 64),
    response jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, operation, key)
);

CREATE TABLE public.notifications (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id uuid NOT NULL REFERENCES public.households(id) ON DELETE RESTRICT,
    recipient_member_id uuid NOT NULL,
    event_type text NOT NULL CHECK (length(trim(event_type)) BETWEEN 1 AND 80),
    entity_id uuid NOT NULL,
    event_key text NOT NULL CHECK (length(trim(event_key)) BETWEEN 1 AND 200),
    created_at timestamptz NOT NULL DEFAULT now(),
    read_at timestamptz,
    CHECK (read_at IS NULL OR read_at >= created_at),
    CONSTRAINT uq_notifications_recipient_event_key UNIQUE (recipient_member_id, event_key),
    CONSTRAINT fk_notifications_recipient_same_household
        FOREIGN KEY (household_id, recipient_member_id)
        REFERENCES public.household_members(household_id, id)
        ON DELETE RESTRICT
);

CREATE INDEX idx_notifications_recipient_unread_created
    ON public.notifications (recipient_member_id, read_at, created_at DESC);

-- ============================================================================
-- 3. Integrity & Immutability Triggers
-- ============================================================================

CREATE TRIGGER trg_household_members_rules
    BEFORE INSERT OR UPDATE ON public.household_members
    FOR EACH ROW EXECUTE FUNCTION public.enforce_household_member_rules();

CREATE TRIGGER trg_household_members_no_delete
    BEFORE DELETE ON public.household_members
    FOR EACH ROW EXECUTE FUNCTION public.prevent_delete();

CREATE TRIGGER trg_expenses_no_delete
    BEFORE DELETE ON public.expenses
    FOR EACH ROW EXECUTE FUNCTION public.prevent_delete();

CREATE TRIGGER trg_expense_revisions_append_only
    BEFORE UPDATE OR DELETE ON public.expense_revisions
    FOR EACH ROW EXECUTE FUNCTION public.prevent_mutation();

CREATE TRIGGER trg_expense_splits_append_only
    BEFORE UPDATE OR DELETE ON public.expense_splits
    FOR EACH ROW EXECUTE FUNCTION public.prevent_mutation();

CREATE CONSTRAINT TRIGGER trg_expense_revisions_validate_splits
    AFTER INSERT ON public.expense_revisions
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION public.validate_expense_revision_splits();

CREATE CONSTRAINT TRIGGER trg_expense_splits_validate_sum
    AFTER INSERT ON public.expense_splits
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION public.validate_expense_revision_splits();

CREATE TRIGGER trg_settlements_immutability
    BEFORE UPDATE ON public.settlements
    FOR EACH ROW EXECUTE FUNCTION public.enforce_settlement_immutability();

CREATE TRIGGER trg_settlements_no_delete
    BEFORE DELETE ON public.settlements
    FOR EACH ROW EXECUTE FUNCTION public.prevent_delete();

CREATE TRIGGER trg_settlement_corrections_append_only
    BEFORE UPDATE OR DELETE ON public.settlement_corrections
    FOR EACH ROW EXECUTE FUNCTION public.prevent_mutation();

CREATE TRIGGER trg_correction_approvals_append_only
    BEFORE UPDATE OR DELETE ON public.correction_approvals
    FOR EACH ROW EXECUTE FUNCTION public.prevent_mutation();

CREATE TRIGGER trg_settlement_reversals_append_only
    BEFORE UPDATE OR DELETE ON public.settlement_reversals
    FOR EACH ROW EXECUTE FUNCTION public.prevent_mutation();

CREATE TRIGGER trg_report_periods_immutability
    BEFORE UPDATE ON public.report_periods
    FOR EACH ROW EXECUTE FUNCTION public.enforce_report_period_immutability();

CREATE TRIGGER trg_report_periods_no_delete
    BEFORE DELETE ON public.report_periods
    FOR EACH ROW EXECUTE FUNCTION public.prevent_delete();

CREATE TRIGGER trg_expense_period_postings_append_only
    BEFORE UPDATE OR DELETE ON public.expense_period_postings
    FOR EACH ROW EXECUTE FUNCTION public.prevent_mutation();

CREATE TRIGGER trg_audit_logs_append_only
    BEFORE UPDATE OR DELETE ON public.audit_logs
    FOR EACH ROW EXECUTE FUNCTION public.prevent_mutation();

CREATE TRIGGER trg_idempotency_keys_append_only
    BEFORE UPDATE OR DELETE ON public.idempotency_keys
    FOR EACH ROW EXECUTE FUNCTION public.prevent_mutation();

-- ============================================================================
-- 4. Fixed Baseline Categories (TR / AR / EN)
-- ============================================================================

INSERT INTO public.categories (code) VALUES
    ('groceries'),
    ('utilities'),
    ('rent'),
    ('internet'),
    ('cleaning'),
    ('other');

INSERT INTO public.category_translations (category_id, locale, label)
SELECT c.id, v.locale, v.label
FROM public.categories c
JOIN (VALUES
    ('groceries', 'tr', 'Market'),
    ('groceries', 'ar', 'بقالة'),
    ('groceries', 'en', 'Groceries'),
    ('utilities', 'tr', 'Faturalar'),
    ('utilities', 'ar', 'فواتير'),
    ('utilities', 'en', 'Utilities'),
    ('rent', 'tr', 'Kira'),
    ('rent', 'ar', 'إيجار'),
    ('rent', 'en', 'Rent'),
    ('internet', 'tr', 'İnternet'),
    ('internet', 'ar', 'إنترنت'),
    ('internet', 'en', 'Internet'),
    ('cleaning', 'tr', 'Temizlik'),
    ('cleaning', 'ar', 'تنظيف'),
    ('cleaning', 'en', 'Cleaning'),
    ('other', 'tr', 'Diğer'),
    ('other', 'ar', 'أخرى'),
    ('other', 'en', 'Other')
) AS v(code, locale, label) ON v.code = c.code;

-- ============================================================================
-- 5. Default-Deny Security Posture (RLS Enabled + Explicit REVOKE ALL; Policies in T03)
-- ============================================================================

DO $$
DECLARE
    v_tbl text;
BEGIN
    FOREACH v_tbl IN ARRAY ARRAY[
        'profiles',
        'households',
        'household_members',
        'invitations',
        'categories',
        'category_translations',
        'expenses',
        'expense_revisions',
        'expense_splits',
        'settlements',
        'settlement_corrections',
        'correction_approvals',
        'settlement_reversals',
        'report_periods',
        'expense_period_postings',
        'audit_logs',
        'idempotency_keys',
        'notifications'
    ] LOOP
        EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', v_tbl);
        EXECUTE format('REVOKE ALL ON TABLE public.%I FROM PUBLIC, anon, authenticated', v_tbl);
    END LOOP;
END;
$$;

REVOKE ALL ON FUNCTION public.prevent_mutation() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.prevent_delete() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.enforce_household_member_rules() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.enforce_settlement_immutability() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.enforce_report_period_immutability() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.validate_expense_revision_splits() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.safe_add_minor(bigint, bigint) FROM PUBLIC, anon, authenticated;
