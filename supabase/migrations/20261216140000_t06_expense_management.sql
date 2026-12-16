-- T06: Expense management RPCs (create_expense, list_categories, list_household_expenses, get_expense_revisions).
-- Financial gate (MASTER_PLAN.md): update_expense and cancel_expense remain strictly closed until T07/T08 verification.
-- All monetary amounts are bigint kurus (1..10,000,000). No Float/Double arithmetic.
-- Lock order matches T05: lock_household_actor(v_user) -> lock_household(p_household_id) -> report_periods FOR UPDATE.

CREATE OR REPLACE FUNCTION public.list_categories(p_locale text DEFAULT 'tr')
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_locale text := lower(trim(coalesce(p_locale, '')));
    v_items jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF v_locale NOT IN ('tr', 'ar', 'en') THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    SELECT coalesce(
        jsonb_agg(
            jsonb_build_object(
                'category_id', c.id,
                'code', c.code,
                'label', t.label
            )
            ORDER BY c.code
        ),
        '[]'::jsonb
    )
    INTO v_items
    FROM public.categories c
    JOIN public.category_translations t
      ON t.category_id = c.id
     AND t.locale = v_locale;

    RETURN jsonb_build_object('ok', true, 'data', jsonb_build_object('categories', v_items));
END;
$$;

CREATE OR REPLACE FUNCTION public.create_expense(
    p_household_id uuid,
    p_payer_member_id uuid,
    p_category_id uuid,
    p_amount_minor bigint,
    p_expense_date date,
    p_split_mode text,
    p_splits jsonb,
    p_description text,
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
    v_mode text := lower(trim(coalesce(p_split_mode, '')));
    v_desc text := trim(coalesce(p_description, ''));
    v_today_istanbul date := (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date;
    v_year smallint;
    v_month smallint;
    v_period_id uuid;
    v_period_status text;
    v_member_ids uuid[] := ARRAY[]::uuid[];
    v_split_amounts bigint[] := ARRAY[]::bigint[];
    v_elem jsonb;
    v_mid uuid;
    v_amt_text text;
    v_amt bigint;
    v_idx integer;
    v_count integer;
    v_base bigint;
    v_rem bigint;
    v_sum bigint := 0;
    v_norm_splits jsonb := '[]'::jsonb;
    v_hash text;
    v_replay jsonb;
    v_expense_id uuid;
    v_revision_id uuid;
    v_response jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;

    IF p_household_id IS NULL
       OR p_payer_member_id IS NULL
       OR p_category_id IS NULL
       OR p_amount_minor IS NULL
       OR p_amount_minor NOT BETWEEN 1 AND 10000000
       OR p_expense_date IS NULL
       OR p_expense_date > v_today_istanbul
       OR extract(year FROM p_expense_date)::integer NOT BETWEEN 2020 AND 2100
       OR v_mode NOT IN ('equal', 'custom')
       OR p_splits IS NULL
       OR jsonb_typeof(p_splits) <> 'array'
       OR jsonb_array_length(p_splits) < 1
       OR jsonb_array_length(p_splits) > 20
       OR length(v_desc) > 500
       OR NOT unisplit_security.valid_household_key(p_idempotency_key) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.categories WHERE id = p_category_id) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    -- Parse and normalize splits strictly (integer kurus only, no duplicates, deterministic UUID order).
    IF v_mode = 'equal' THEN
        FOR v_elem IN SELECT value FROM jsonb_array_elements(p_splits) LOOP
            IF jsonb_typeof(v_elem) <> 'string' THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END IF;
            BEGIN
                v_mid := (v_elem #>> '{}')::uuid;
            EXCEPTION WHEN invalid_text_representation THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END;
            IF v_mid = ANY(v_member_ids) THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END IF;
            v_member_ids := array_append(v_member_ids, v_mid);
        END LOOP;

        SELECT array_agg(m ORDER BY m ASC) INTO v_member_ids FROM unnest(v_member_ids) AS m;
        v_count := array_length(v_member_ids, 1);
        v_base := p_amount_minor / v_count;
        v_rem := p_amount_minor % v_count;

        FOR v_idx IN 1..v_count LOOP
            v_amt := v_base + CASE WHEN v_idx <= v_rem THEN 1 ELSE 0 END;
            v_split_amounts := array_append(v_split_amounts, v_amt);
        END LOOP;
    ELSE
        FOR v_elem IN SELECT value FROM jsonb_array_elements(p_splits) LOOP
            IF jsonb_typeof(v_elem) <> 'object'
               OR NOT (v_elem ? 'member_id')
               OR NOT (v_elem ? 'amount_minor')
               OR jsonb_typeof(v_elem -> 'member_id') <> 'string'
               OR jsonb_typeof(v_elem -> 'amount_minor') <> 'number' THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END IF;
            BEGIN
                v_mid := (v_elem ->> 'member_id')::uuid;
            EXCEPTION WHEN invalid_text_representation THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END;
            v_amt_text := v_elem ->> 'amount_minor';
            IF v_amt_text !~ '^[0-9]+$' THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END IF;
            BEGIN
                v_amt := v_amt_text::bigint;
            EXCEPTION WHEN numeric_value_out_of_range THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END;
            IF v_amt NOT BETWEEN 0 AND 10000000 OR v_mid = ANY(v_member_ids) THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END IF;
            v_member_ids := array_append(v_member_ids, v_mid);
            v_split_amounts := array_append(v_split_amounts, v_amt);
        END LOOP;

        -- Sort deterministically by member_id ASC and verify exact bigint sum.
        SELECT array_agg(s.mid ORDER BY s.mid ASC), array_agg(s.amt ORDER BY s.mid ASC)
          INTO v_member_ids, v_split_amounts
          FROM unnest(v_member_ids, v_split_amounts) AS s(mid, amt);

        v_count := array_length(v_member_ids, 1);
        FOR v_idx IN 1..v_count LOOP
            BEGIN
                v_sum := v_sum + v_split_amounts[v_idx];
            EXCEPTION WHEN numeric_value_out_of_range THEN
                RETURN unisplit_security.household_error('INVALID_INPUT');
            END;
        END LOOP;
        IF v_sum <> p_amount_minor THEN
            RETURN unisplit_security.household_error('INVALID_INPUT');
        END IF;
    END IF;

    SELECT jsonb_agg(
        jsonb_build_object('member_id', s.mid, 'amount_minor', s.amt)
        ORDER BY s.mid ASC
    )
      INTO v_norm_splits
      FROM unnest(v_member_ids, v_split_amounts) AS s(mid, amt);

    -- Lock order: actor guard first, verify active membership before household lock.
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
            'payer_member_id', p_payer_member_id,
            'category_id', p_category_id,
            'amount_minor', p_amount_minor,
            'expense_date', p_expense_date,
            'split_mode', v_mode,
            'splits', v_norm_splits,
            'description', v_desc
        )
    );
    v_replay := unisplit_security.household_replay(v_user, 'create_expense', p_idempotency_key, v_hash);
    IF v_replay IS NOT NULL THEN
        RETURN v_replay;
    END IF;

    -- Verify payer and all split participants are active members of this exact household.
    IF NOT EXISTS (
        SELECT 1
          FROM public.household_members
         WHERE household_id = p_household_id
           AND id = p_payer_member_id
           AND left_at IS NULL
    ) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    IF (
        SELECT count(*)
          FROM public.household_members
         WHERE household_id = p_household_id
           AND id = ANY(v_member_ids)
           AND left_at IS NULL
    ) <> v_count THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    -- Ensure target report period is open (backdated initial expenses into closed periods are rejected).
    v_year := extract(year FROM p_expense_date)::smallint;
    v_month := extract(month FROM p_expense_date)::smallint;

    INSERT INTO public.report_periods (household_id, period_year, period_month, status)
    VALUES (p_household_id, v_year, v_month, 'open')
    ON CONFLICT (household_id, period_year, period_month) DO NOTHING;

    SELECT id, status
      INTO v_period_id, v_period_status
      FROM public.report_periods
     WHERE household_id = p_household_id
       AND period_year = v_year
       AND period_month = v_month
       FOR UPDATE;

    IF v_period_status <> 'open' THEN
        RETURN unisplit_security.household_error('PERIOD_CLOSED');
    END IF;

    -- Atomic creation: expense -> revision v1 -> current_revision_id -> splits -> period posting -> audit -> notifications.
    INSERT INTO public.expenses (household_id, created_by_member_id)
    VALUES (p_household_id, v_actor_member)
    RETURNING id INTO v_expense_id;

    INSERT INTO public.expense_revisions (
        household_id,
        expense_id,
        version,
        payer_member_id,
        amount_minor,
        category_id,
        expense_date,
        description,
        reason,
        changed_by_member_id,
        status
    )
    VALUES (
        p_household_id,
        v_expense_id,
        1,
        p_payer_member_id,
        p_amount_minor,
        p_category_id,
        p_expense_date,
        v_desc,
        '',
        v_actor_member,
        'active'
    )
    RETURNING id INTO v_revision_id;

    UPDATE public.expenses
       SET current_revision_id = v_revision_id
     WHERE id = v_expense_id;

    INSERT INTO public.expense_splits (household_id, revision_id, member_id, amount_minor)
    SELECT p_household_id, v_revision_id, s.mid, s.amt
      FROM unnest(v_member_ids, v_split_amounts) AS s(mid, amt);

    INSERT INTO public.expense_period_postings (
        household_id,
        period_id,
        expense_id,
        revision_id,
        previous_revision_id,
        posting_type,
        delta_amount_minor
    )
    VALUES (
        p_household_id,
        v_period_id,
        v_expense_id,
        v_revision_id,
        NULL,
        'initial',
        p_amount_minor
    );

    INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id, details)
    VALUES (
        p_household_id,
        v_actor_member,
        'expense_created',
        v_expense_id,
        jsonb_build_object(
            'revision_id', v_revision_id,
            'version', 1,
            'amount_minor', p_amount_minor,
            'split_mode', v_mode
        )
    );

    -- BR-015: Atomic in-app notifications for other active household members.
    INSERT INTO public.notifications (
        household_id,
        recipient_member_id,
        event_type,
        entity_id,
        event_key
    )
    SELECT
        p_household_id,
        m.id,
        'expense_created',
        v_expense_id,
        'expense_created:' || v_expense_id::text
      FROM public.household_members m
     WHERE m.household_id = p_household_id
       AND m.left_at IS NULL
       AND m.id <> v_actor_member
    ON CONFLICT (recipient_member_id, event_key) DO NOTHING;

    v_response := jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'expense_id', v_expense_id,
            'revision_id', v_revision_id,
            'version', 1,
            'period_id', v_period_id,
            'amount_minor', p_amount_minor,
            'splits', v_norm_splits
        )
    );

    RETURN unisplit_security.household_save(v_user, 'create_expense', p_idempotency_key, v_hash, v_response);
END;
$$;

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
           WHERE e.household_id = p_household_id
           ORDER BY r.expense_date DESC, e.created_at DESC, e.id DESC
           LIMIT p_limit
          OFFSET p_offset
      ) sub;

    RETURN jsonb_build_object('ok', true, 'data', jsonb_build_object('expenses', v_items));
END;
$$;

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

    -- Enforce T03 visibility boundary: active members see all revisions of their household;
    -- departed members see only revisions they participated in before left_at.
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
                       AND (v_is_active OR unisplit_security.is_own_member(s.household_id, s.member_id))
                )
            )
            ORDER BY r.version ASC
        ),
        '[]'::jsonb
    )
      INTO v_items
      FROM public.expense_revisions r
     WHERE r.household_id = p_household_id
       AND r.expense_id = p_expense_id
       AND unisplit_security.can_read_revision(r.household_id, r.id);

    IF jsonb_array_length(v_items) = 0 THEN
        IF v_is_active THEN
            RETURN unisplit_security.household_error('NOT_FOUND');
        END IF;
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    RETURN jsonb_build_object('ok', true, 'data', jsonb_build_object('revisions', v_items));
END;
$$;

ALTER FUNCTION public.list_categories(text) OWNER TO postgres;
ALTER FUNCTION public.create_expense(uuid, uuid, uuid, bigint, date, text, jsonb, text, text) OWNER TO postgres;
ALTER FUNCTION public.list_household_expenses(uuid, integer, integer) OWNER TO postgres;
ALTER FUNCTION public.get_expense_revisions(uuid, uuid) OWNER TO postgres;

REVOKE ALL ON FUNCTION
    public.list_categories(text),
    public.create_expense(uuid, uuid, uuid, bigint, date, text, jsonb, text, text),
    public.list_household_expenses(uuid, integer, integer),
    public.get_expense_revisions(uuid, uuid)
FROM PUBLIC, anon, authenticated;

GRANT EXECUTE ON FUNCTION
    public.list_categories(text),
    public.create_expense(uuid, uuid, uuid, bigint, date, text, jsonb, text, text),
    public.list_household_expenses(uuid, integer, integer),
    public.get_expense_revisions(uuid, uuid)
TO authenticated;
