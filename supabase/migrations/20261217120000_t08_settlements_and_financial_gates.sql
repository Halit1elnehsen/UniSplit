-- T08: Settlement management (full/partial payment, confirm, reject, cancel, pending reservations,
-- bilateral full reversal) and verified T05/T06 financial gates (leave_household, update_expense, cancel_expense).
-- All monetary amounts are bigint kurus. Lock order matches T05/T06: lock_household_actor -> lock_household.
-- No real money transfer; all writes go through authenticated SECURITY DEFINER RPCs.

CREATE OR REPLACE FUNCTION unisplit_security.verify_household_reservations(p_house uuid)
RETURNS void
LANGUAGE plpgsql
STABLE
SET search_path = ''
AS $$
DECLARE
    v_pair record;
BEGIN
    FOR v_pair IN
        SELECT DISTINCT payer_member_id, receiver_member_id
          FROM public.settlements
         WHERE household_id = p_house
           AND status = 'pending'
    LOOP
        PERFORM unisplit_security.payment_capacity(p_house, v_pair.payer_member_id, v_pair.receiver_member_id);
    END LOOP;
END;
$$;

ALTER FUNCTION unisplit_security.verify_household_reservations(uuid) OWNER TO postgres;
REVOKE ALL ON FUNCTION unisplit_security.verify_household_reservations(uuid) FROM PUBLIC, anon, authenticated;

CREATE OR REPLACE FUNCTION public.request_settlement(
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
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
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
            'reason', v_reason
        )
    );
    v_replay := unisplit_security.household_replay(v_user, 'request_settlement', p_idempotency_key, v_hash);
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
        reason
    )
    VALUES (
        p_household_id,
        v_actor_member,
        p_receiver_member_id,
        p_amount_minor,
        'pending',
        v_reason
    )
    RETURNING id INTO v_settlement_id;

    INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id, details)
    VALUES (
        p_household_id,
        v_actor_member,
        'settlement_requested',
        v_settlement_id,
        jsonb_build_object('receiver_member_id', p_receiver_member_id, 'amount_minor', p_amount_minor)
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
            'amount_minor', p_amount_minor
        )
    );
    RETURN unisplit_security.household_save(v_user, 'request_settlement', p_idempotency_key, v_hash, v_response);
END;
$$;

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

    SELECT payer_member_id, receiver_member_id, amount_minor, status
      INTO v_payer, v_receiver, v_amount, v_status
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

CREATE OR REPLACE FUNCTION public.reject_settlement(
    p_household_id uuid,
    p_settlement_id uuid,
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
    v_payer uuid;
    v_receiver uuid;
    v_status text;
    v_response jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_household_id IS NULL
       OR p_settlement_id IS NULL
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
        jsonb_build_object('household_id', p_household_id, 'settlement_id', p_settlement_id, 'reason', v_reason)
    );
    v_replay := unisplit_security.household_replay(v_user, 'reject_settlement', p_idempotency_key, v_hash);
    IF v_replay IS NOT NULL THEN
        RETURN v_replay;
    END IF;

    SELECT payer_member_id, receiver_member_id, status
      INTO v_payer, v_receiver, v_status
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

    UPDATE public.settlements
       SET status = 'rejected',
           reason = CASE WHEN v_reason <> '' THEN v_reason ELSE reason END,
           resolved_at = clock_timestamp(),
           resolved_by_member_id = v_actor_member
     WHERE id = p_settlement_id;

    INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id, details)
    VALUES (
        p_household_id,
        v_actor_member,
        'settlement_rejected',
        p_settlement_id,
        jsonb_build_object('reason', v_reason)
    );

    INSERT INTO public.notifications (household_id, recipient_member_id, event_type, entity_id, event_key)
    VALUES (
        p_household_id,
        v_payer,
        'settlement_rejected',
        p_settlement_id,
        'settlement_rejected:' || p_settlement_id::text
    )
    ON CONFLICT (recipient_member_id, event_key) DO NOTHING;

    v_response := jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object('settlement_id', p_settlement_id, 'status', 'rejected')
    );
    RETURN unisplit_security.household_save(v_user, 'reject_settlement', p_idempotency_key, v_hash, v_response);
END;
$$;

CREATE OR REPLACE FUNCTION public.cancel_settlement(
    p_household_id uuid,
    p_settlement_id uuid,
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
    v_payer uuid;
    v_receiver uuid;
    v_status text;
    v_response jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_household_id IS NULL
       OR p_settlement_id IS NULL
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
        jsonb_build_object('household_id', p_household_id, 'settlement_id', p_settlement_id, 'reason', v_reason)
    );
    v_replay := unisplit_security.household_replay(v_user, 'cancel_settlement', p_idempotency_key, v_hash);
    IF v_replay IS NOT NULL THEN
        RETURN v_replay;
    END IF;

    SELECT payer_member_id, receiver_member_id, status
      INTO v_payer, v_receiver, v_status
      FROM public.settlements
     WHERE id = p_settlement_id
       AND household_id = p_household_id
       FOR UPDATE;

    IF NOT FOUND THEN
        RETURN unisplit_security.household_error('NOT_FOUND');
    END IF;
    IF v_payer <> v_actor_member THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF v_status <> 'pending' THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    UPDATE public.settlements
       SET status = 'cancelled',
           reason = CASE WHEN v_reason <> '' THEN v_reason ELSE reason END,
           resolved_at = clock_timestamp(),
           resolved_by_member_id = v_actor_member
     WHERE id = p_settlement_id;

    INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id, details)
    VALUES (
        p_household_id,
        v_actor_member,
        'settlement_cancelled',
        p_settlement_id,
        jsonb_build_object('reason', v_reason)
    );

    INSERT INTO public.notifications (household_id, recipient_member_id, event_type, entity_id, event_key)
    VALUES (
        p_household_id,
        v_receiver,
        'settlement_cancelled',
        p_settlement_id,
        'settlement_cancelled:' || p_settlement_id::text
    )
    ON CONFLICT (recipient_member_id, event_key) DO NOTHING;

    v_response := jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object('settlement_id', p_settlement_id, 'status', 'cancelled')
    );
    RETURN unisplit_security.household_save(v_user, 'cancel_settlement', p_idempotency_key, v_hash, v_response);
END;
$$;

CREATE OR REPLACE FUNCTION public.request_settlement_correction(
    p_household_id uuid,
    p_settlement_id uuid,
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
    v_payer uuid;
    v_receiver uuid;
    v_status text;
    v_other uuid;
    v_correction_id uuid;
    v_response jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_household_id IS NULL
       OR p_settlement_id IS NULL
       OR length(v_reason) NOT BETWEEN 1 AND 500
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
        jsonb_build_object('household_id', p_household_id, 'settlement_id', p_settlement_id, 'reason', v_reason)
    );
    v_replay := unisplit_security.household_replay(v_user, 'request_settlement_correction', p_idempotency_key, v_hash);
    IF v_replay IS NOT NULL THEN
        RETURN v_replay;
    END IF;

    SELECT payer_member_id, receiver_member_id, status
      INTO v_payer, v_receiver, v_status
      FROM public.settlements
     WHERE id = p_settlement_id
       AND household_id = p_household_id
       FOR UPDATE;

    IF NOT FOUND THEN
        RETURN unisplit_security.household_error('NOT_FOUND');
    END IF;
    IF v_actor_member NOT IN (v_payer, v_receiver) THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF v_status <> 'confirmed' THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    -- Both parties must currently be active household members.
    IF (SELECT count(*) FROM public.household_members
         WHERE household_id = p_household_id
           AND id IN (v_payer, v_receiver)
           AND left_at IS NULL) <> 2 THEN
        RETURN unisplit_security.household_error('MEMBERSHIP_CONFLICT');
    END IF;

    IF EXISTS (SELECT 1 FROM public.settlement_reversals WHERE original_settlement_id = p_settlement_id) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;
    IF EXISTS (SELECT 1 FROM public.settlement_corrections WHERE original_settlement_id = p_settlement_id) THEN
        RETURN unisplit_security.household_error('PENDING_CONFLICT');
    END IF;

    INSERT INTO public.settlement_corrections (household_id, original_settlement_id, reason, created_by_member_id)
    VALUES (p_household_id, p_settlement_id, v_reason, v_actor_member)
    RETURNING id INTO v_correction_id;

    -- Record initiator's first approval; no financial effect until the second distinct party approves.
    INSERT INTO public.correction_approvals (correction_id, household_id, member_id)
    VALUES (v_correction_id, p_household_id, v_actor_member);

    v_other := CASE WHEN v_actor_member = v_payer THEN v_receiver ELSE v_payer END;

    INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id, details)
    VALUES (
        p_household_id,
        v_actor_member,
        'settlement_correction_requested',
        v_correction_id,
        jsonb_build_object('original_settlement_id', p_settlement_id)
    );

    INSERT INTO public.notifications (household_id, recipient_member_id, event_type, entity_id, event_key)
    VALUES (
        p_household_id,
        v_other,
        'settlement_correction_requested',
        v_correction_id,
        'settlement_correction_requested:' || v_correction_id::text
    )
    ON CONFLICT (recipient_member_id, event_key) DO NOTHING;

    v_response := jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'correction_id', v_correction_id,
            'original_settlement_id', p_settlement_id,
            'approvals_count', 1,
            'reversed', false
        )
    );
    RETURN unisplit_security.household_save(v_user, 'request_settlement_correction', p_idempotency_key, v_hash, v_response);
END;
$$;

CREATE OR REPLACE FUNCTION public.approve_settlement_correction(
    p_household_id uuid,
    p_correction_id uuid,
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
    v_settlement_id uuid;
    v_payer uuid;
    v_receiver uuid;
    v_orig_amount bigint;
    v_status text;
    v_other uuid;
    v_reversal_id uuid;
    v_response jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_household_id IS NULL
       OR p_correction_id IS NULL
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
        jsonb_build_object('household_id', p_household_id, 'correction_id', p_correction_id)
    );
    v_replay := unisplit_security.household_replay(v_user, 'approve_settlement_correction', p_idempotency_key, v_hash);
    IF v_replay IS NOT NULL THEN
        RETURN v_replay;
    END IF;

    SELECT sc.original_settlement_id, s.payer_member_id, s.receiver_member_id, s.amount_minor, s.status
      INTO v_settlement_id, v_payer, v_receiver, v_orig_amount, v_status
      FROM public.settlement_corrections sc
      JOIN public.settlements s
        ON s.id = sc.original_settlement_id
       AND s.household_id = sc.household_id
     WHERE sc.id = p_correction_id
       AND sc.household_id = p_household_id
       FOR UPDATE OF sc, s;

    IF NOT FOUND THEN
        RETURN unisplit_security.household_error('NOT_FOUND');
    END IF;
    IF v_actor_member NOT IN (v_payer, v_receiver) THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF v_status <> 'confirmed' THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    IF (SELECT count(*) FROM public.household_members
         WHERE household_id = p_household_id
           AND id IN (v_payer, v_receiver)
           AND left_at IS NULL) <> 2 THEN
        RETURN unisplit_security.household_error('MEMBERSHIP_CONFLICT');
    END IF;

    IF EXISTS (SELECT 1 FROM public.settlement_reversals WHERE original_settlement_id = v_settlement_id) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    -- Same party cannot provide both approvals.
    IF EXISTS (
        SELECT 1
          FROM public.correction_approvals
         WHERE correction_id = p_correction_id
           AND member_id = v_actor_member
    ) THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    BEGIN
        INSERT INTO public.correction_approvals (correction_id, household_id, member_id)
        VALUES (p_correction_id, p_household_id, v_actor_member);

        -- Full reversal atomically created upon second distinct party approval.
        INSERT INTO public.settlement_reversals (
            household_id,
            correction_id,
            original_settlement_id,
            amount_minor
        )
        VALUES (
            p_household_id,
            p_correction_id,
            v_settlement_id,
            v_orig_amount
        )
        RETURNING id INTO v_reversal_id;

        -- Roll back completely if this reversal invalidates any pending settlement reservation.
        PERFORM unisplit_security.verify_household_reservations(p_household_id);

        v_other := CASE WHEN v_actor_member = v_payer THEN v_receiver ELSE v_payer END;

        INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id, details)
        VALUES (
            p_household_id,
            v_actor_member,
            'settlement_reversed',
            v_reversal_id,
            jsonb_build_object(
                'correction_id', p_correction_id,
                'original_settlement_id', v_settlement_id,
                'amount_minor', v_orig_amount
            )
        );

        INSERT INTO public.notifications (household_id, recipient_member_id, event_type, entity_id, event_key)
        VALUES (
            p_household_id,
            v_other,
            'settlement_reversed',
            v_reversal_id,
            'settlement_reversed:' || v_reversal_id::text
        )
        ON CONFLICT (recipient_member_id, event_key) DO NOTHING;
    EXCEPTION WHEN check_violation THEN
        RETURN unisplit_security.household_error('PENDING_CONFLICT');
    END;

    v_response := jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'correction_id', p_correction_id,
            'reversal_id', v_reversal_id,
            'original_settlement_id', v_settlement_id,
            'amount_minor', v_orig_amount,
            'reversed', true
        )
    );
    RETURN unisplit_security.household_save(v_user, 'approve_settlement_correction', p_idempotency_key, v_hash, v_response);
END;
$$;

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
              )
          ) AS item
            FROM public.settlements s
           WHERE s.household_id = p_household_id
           ORDER BY s.created_at DESC, s.id DESC
           LIMIT p_limit
          OFFSET p_offset
      ) sub;

    RETURN jsonb_build_object('ok', true, 'data', jsonb_build_object('settlements', v_items));
END;
$$;

-- ============================================================================
-- Verified T05 / T06 Financial Gates (opened after T07/T08 verification)
-- ============================================================================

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
    v_hash text;
    v_replay jsonb;
    v_can_leave boolean;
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
    v_actor_member := unisplit_security.active_household_member(p_household_id, v_user);
    IF v_actor_member IS NULL THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;

    SELECT can_leave INTO v_can_leave
      FROM unisplit_security.member_departure_check(p_household_id, v_actor_member);

    IF NOT coalesce(v_can_leave, false) THEN
        RETURN unisplit_security.household_error('MEMBERSHIP_CONFLICT');
    END IF;

    UPDATE public.household_members
       SET left_at = clock_timestamp()
     WHERE id = v_actor_member;

    INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id)
    VALUES (p_household_id, v_actor_member, 'member_left', v_actor_member);

    v_response := jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object('household_id', p_household_id, 'member_id', v_actor_member, 'left', true)
    );
    RETURN unisplit_security.household_save(v_user, 'leave_household', p_idempotency_key, v_hash, v_response);
END;
$$;

CREATE OR REPLACE FUNCTION public.update_expense(
    p_household_id uuid,
    p_expense_id uuid,
    p_expected_version integer,
    p_payer_member_id uuid,
    p_category_id uuid,
    p_amount_minor bigint,
    p_expense_date date,
    p_split_mode text,
    p_splits jsonb,
    p_description text,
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
    v_mode text := lower(trim(coalesce(p_split_mode, '')));
    v_desc text := trim(coalesce(p_description, ''));
    v_reason text := trim(coalesce(p_reason, ''));
    v_today_istanbul date := (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date;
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
    v_norm_splits jsonb;
    v_hash text;
    v_replay jsonb;
    v_created_by uuid;
    v_curr_rev_id uuid;
    v_curr_version integer;
    v_curr_status text;
    v_curr_amount bigint;
    v_new_rev_id uuid;
    v_year smallint;
    v_month smallint;
    v_period_id uuid;
    v_period_status text;
    v_response jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_household_id IS NULL
       OR p_expense_id IS NULL
       OR p_expected_version IS NULL OR p_expected_version < 1
       OR p_payer_member_id IS NULL
       OR p_category_id IS NULL
       OR p_amount_minor IS NULL OR p_amount_minor NOT BETWEEN 1 AND 10000000
       OR p_expense_date IS NULL
       OR p_expense_date > v_today_istanbul
       OR extract(year FROM p_expense_date)::integer NOT BETWEEN 2020 AND 2100
       OR v_mode NOT IN ('equal', 'custom')
       OR p_splits IS NULL OR jsonb_typeof(p_splits) <> 'array'
       OR jsonb_array_length(p_splits) NOT BETWEEN 1 AND 20
       OR length(v_desc) > 500
       OR length(v_reason) NOT BETWEEN 1 AND 500
       OR NOT unisplit_security.valid_household_key(p_idempotency_key) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.categories WHERE id = p_category_id) THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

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
            v_split_amounts := array_append(v_split_amounts, v_base + CASE WHEN v_idx <= v_rem THEN 1 ELSE 0 END);
        END LOOP;
    ELSE
        FOR v_elem IN SELECT value FROM jsonb_array_elements(p_splits) LOOP
            IF jsonb_typeof(v_elem) <> 'object'
               OR NOT (v_elem ? 'member_id') OR NOT (v_elem ? 'amount_minor')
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

    SELECT jsonb_agg(jsonb_build_object('member_id', s.mid, 'amount_minor', s.amt) ORDER BY s.mid ASC)
      INTO v_norm_splits
      FROM unnest(v_member_ids, v_split_amounts) AS s(mid, amt);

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
            'household_id', p_household_id, 'expense_id', p_expense_id,
            'expected_version', p_expected_version, 'payer_member_id', p_payer_member_id,
            'category_id', p_category_id, 'amount_minor', p_amount_minor,
            'expense_date', p_expense_date, 'split_mode', v_mode,
            'splits', v_norm_splits, 'description', v_desc, 'reason', v_reason
        )
    );
    v_replay := unisplit_security.household_replay(v_user, 'update_expense', p_idempotency_key, v_hash);
    IF v_replay IS NOT NULL THEN
        RETURN v_replay;
    END IF;

    SELECT e.created_by_member_id, e.current_revision_id, r.version, r.status, r.amount_minor
      INTO v_created_by, v_curr_rev_id, v_curr_version, v_curr_status, v_curr_amount
      FROM public.expenses e
      JOIN public.expense_revisions r ON r.id = e.current_revision_id
     WHERE e.id = p_expense_id
       AND e.household_id = p_household_id
       FOR UPDATE OF e;

    IF NOT FOUND THEN
        RETURN unisplit_security.household_error('NOT_FOUND');
    END IF;
    IF v_created_by <> v_actor_member THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF v_curr_status <> 'active' THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;
    IF v_curr_version <> p_expected_version THEN
        RETURN unisplit_security.household_error('VERSION_CONFLICT');
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.household_members WHERE household_id = p_household_id AND id = p_payer_member_id AND left_at IS NULL)
       OR (SELECT count(*) FROM public.household_members WHERE household_id = p_household_id AND id = ANY(v_member_ids) AND left_at IS NULL) <> v_count THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;

    -- Adjustment posts into the current Europe/Istanbul open month (closed periods stay immutable).
    v_year := extract(year FROM v_today_istanbul)::smallint;
    v_month := extract(month FROM v_today_istanbul)::smallint;

    BEGIN
        INSERT INTO public.report_periods (household_id, period_year, period_month, status)
        VALUES (p_household_id, v_year, v_month, 'open')
        ON CONFLICT (household_id, period_year, period_month) DO NOTHING;

        SELECT id, status INTO v_period_id, v_period_status
          FROM public.report_periods
         WHERE household_id = p_household_id AND period_year = v_year AND period_month = v_month
           FOR UPDATE;

        IF v_period_status <> 'open' THEN
            RETURN unisplit_security.household_error('PERIOD_CLOSED');
        END IF;

        INSERT INTO public.expense_revisions (
            household_id, expense_id, version, payer_member_id, amount_minor, category_id,
            expense_date, description, reason, changed_by_member_id, status
        )
        VALUES (
            p_household_id, p_expense_id, v_curr_version + 1, p_payer_member_id, p_amount_minor, p_category_id,
            p_expense_date, v_desc, v_reason, v_actor_member, 'active'
        )
        RETURNING id INTO v_new_rev_id;

        UPDATE public.expenses SET current_revision_id = v_new_rev_id WHERE id = p_expense_id;

        INSERT INTO public.expense_splits (household_id, revision_id, member_id, amount_minor)
        SELECT p_household_id, v_new_rev_id, s.mid, s.amt
          FROM unnest(v_member_ids, v_split_amounts) AS s(mid, amt);

        INSERT INTO public.expense_period_postings (
            household_id, period_id, expense_id, revision_id, previous_revision_id,
            posting_type, delta_amount_minor
        )
        VALUES (
            p_household_id, v_period_id, p_expense_id, v_new_rev_id, v_curr_rev_id,
            'adjustment', p_amount_minor - v_curr_amount
        );

        -- Reject and roll back if this edit invalidates any pending settlement reservation.
        PERFORM unisplit_security.verify_household_reservations(p_household_id);
    EXCEPTION WHEN check_violation THEN
        RETURN unisplit_security.household_error('PENDING_CONFLICT');
    END;

    INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id, details)
    VALUES (
        p_household_id, v_actor_member, 'expense_updated', p_expense_id,
        jsonb_build_object('revision_id', v_new_rev_id, 'version', v_curr_version + 1, 'amount_minor', p_amount_minor)
    );

    v_response := jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'expense_id', p_expense_id,
            'revision_id', v_new_rev_id,
            'version', v_curr_version + 1,
            'period_id', v_period_id,
            'amount_minor', p_amount_minor,
            'splits', v_norm_splits
        )
    );
    RETURN unisplit_security.household_save(v_user, 'update_expense', p_idempotency_key, v_hash, v_response);
END;
$$;

CREATE OR REPLACE FUNCTION public.cancel_expense(
    p_household_id uuid,
    p_expense_id uuid,
    p_expected_version integer,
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
    v_today_istanbul date := (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date;
    v_hash text;
    v_replay jsonb;
    v_created_by uuid;
    v_curr_rev_id uuid;
    v_curr_version integer;
    v_curr_status text;
    v_curr_payer uuid;
    v_curr_amount bigint;
    v_curr_cat uuid;
    v_curr_date date;
    v_curr_desc text;
    v_new_rev_id uuid;
    v_year smallint;
    v_month smallint;
    v_period_id uuid;
    v_period_status text;
    v_response jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;
    IF p_household_id IS NULL
       OR p_expense_id IS NULL
       OR p_expected_version IS NULL OR p_expected_version < 1
       OR length(v_reason) NOT BETWEEN 1 AND 500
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
            'household_id', p_household_id, 'expense_id', p_expense_id,
            'expected_version', p_expected_version, 'reason', v_reason
        )
    );
    v_replay := unisplit_security.household_replay(v_user, 'cancel_expense', p_idempotency_key, v_hash);
    IF v_replay IS NOT NULL THEN
        RETURN v_replay;
    END IF;

    SELECT e.created_by_member_id, e.current_revision_id, r.version, r.status,
           r.payer_member_id, r.amount_minor, r.category_id, r.expense_date, r.description
      INTO v_created_by, v_curr_rev_id, v_curr_version, v_curr_status,
           v_curr_payer, v_curr_amount, v_curr_cat, v_curr_date, v_curr_desc
      FROM public.expenses e
      JOIN public.expense_revisions r ON r.id = e.current_revision_id
     WHERE e.id = p_expense_id
       AND e.household_id = p_household_id
       FOR UPDATE OF e;

    IF NOT FOUND THEN
        RETURN unisplit_security.household_error('NOT_FOUND');
    END IF;
    IF v_created_by <> v_actor_member THEN
        RETURN unisplit_security.household_error('FORBIDDEN');
    END IF;
    IF v_curr_status <> 'active' THEN
        RETURN unisplit_security.household_error('INVALID_INPUT');
    END IF;
    IF v_curr_version <> p_expected_version THEN
        RETURN unisplit_security.household_error('VERSION_CONFLICT');
    END IF;

    v_year := extract(year FROM v_today_istanbul)::smallint;
    v_month := extract(month FROM v_today_istanbul)::smallint;

    BEGIN
        INSERT INTO public.report_periods (household_id, period_year, period_month, status)
        VALUES (p_household_id, v_year, v_month, 'open')
        ON CONFLICT (household_id, period_year, period_month) DO NOTHING;

        SELECT id, status INTO v_period_id, v_period_status
          FROM public.report_periods
         WHERE household_id = p_household_id AND period_year = v_year AND period_month = v_month
           FOR UPDATE;

        IF v_period_status <> 'open' THEN
            RETURN unisplit_security.household_error('PERIOD_CLOSED');
        END IF;

        INSERT INTO public.expense_revisions (
            household_id, expense_id, version, payer_member_id, amount_minor, category_id,
            expense_date, description, reason, changed_by_member_id, status
        )
        VALUES (
            p_household_id, p_expense_id, v_curr_version + 1, v_curr_payer, v_curr_amount, v_curr_cat,
            v_curr_date, v_curr_desc, v_reason, v_actor_member, 'cancelled'
        )
        RETURNING id INTO v_new_rev_id;

        UPDATE public.expenses SET current_revision_id = v_new_rev_id WHERE id = p_expense_id;

        INSERT INTO public.expense_period_postings (
            household_id, period_id, expense_id, revision_id, previous_revision_id,
            posting_type, delta_amount_minor
        )
        VALUES (
            p_household_id, v_period_id, p_expense_id, v_new_rev_id, v_curr_rev_id,
            'adjustment', -v_curr_amount
        );

        -- Reject and roll back if cancelling invalidates any pending settlement reservation.
        PERFORM unisplit_security.verify_household_reservations(p_household_id);
    EXCEPTION WHEN check_violation THEN
        RETURN unisplit_security.household_error('PENDING_CONFLICT');
    END;

    INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id, details)
    VALUES (
        p_household_id, v_actor_member, 'expense_cancelled', p_expense_id,
        jsonb_build_object('revision_id', v_new_rev_id, 'version', v_curr_version + 1)
    );

    v_response := jsonb_build_object(
        'ok', true,
        'data', jsonb_build_object(
            'expense_id', p_expense_id,
            'revision_id', v_new_rev_id,
            'version', v_curr_version + 1,
            'status', 'cancelled'
        )
    );
    RETURN unisplit_security.household_save(v_user, 'cancel_expense', p_idempotency_key, v_hash, v_response);
END;
$$;

-- T08-R01: Harden create_expense under the shared household lock so a counter-expense
-- that reduces an existing debt below an active pending settlement reservation rolls back
-- completely and returns PENDING_CONFLICT.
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

    v_year := extract(year FROM p_expense_date)::smallint;
    v_month := extract(month FROM p_expense_date)::smallint;

    BEGIN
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

        INSERT INTO public.expenses (household_id, created_by_member_id)
        VALUES (p_household_id, v_actor_member)
        RETURNING id INTO v_expense_id;

        INSERT INTO public.expense_revisions (
            household_id, expense_id, version, payer_member_id, amount_minor, category_id,
            expense_date, description, reason, changed_by_member_id, status
        )
        VALUES (
            p_household_id, v_expense_id, 1, p_payer_member_id, p_amount_minor, p_category_id,
            p_expense_date, v_desc, '', v_actor_member, 'active'
        )
        RETURNING id INTO v_revision_id;

        UPDATE public.expenses
           SET current_revision_id = v_revision_id
         WHERE id = v_expense_id;

        INSERT INTO public.expense_splits (household_id, revision_id, member_id, amount_minor)
        SELECT p_household_id, v_revision_id, s.mid, s.amt
          FROM unnest(v_member_ids, v_split_amounts) AS s(mid, amt);

        INSERT INTO public.expense_period_postings (
            household_id, period_id, expense_id, revision_id, previous_revision_id,
            posting_type, delta_amount_minor
        )
        VALUES (
            p_household_id, v_period_id, v_expense_id, v_revision_id, NULL,
            'initial', p_amount_minor
        );

        -- Roll back completely if this counter-expense invalidates any pending settlement reservation.
        PERFORM unisplit_security.verify_household_reservations(p_household_id);

        INSERT INTO public.audit_logs (household_id, actor_member_id, action, entity_id, details)
        VALUES (
            p_household_id, v_actor_member, 'expense_created', v_expense_id,
            jsonb_build_object(
                'revision_id', v_revision_id, 'version', 1,
                'amount_minor', p_amount_minor, 'split_mode', v_mode
            )
        );

        INSERT INTO public.notifications (household_id, recipient_member_id, event_type, entity_id, event_key)
        SELECT
            p_household_id, m.id, 'expense_created', v_expense_id,
            'expense_created:' || v_expense_id::text
          FROM public.household_members m
         WHERE m.household_id = p_household_id
           AND m.left_at IS NULL
           AND m.id <> v_actor_member
        ON CONFLICT (recipient_member_id, event_key) DO NOTHING;
    EXCEPTION WHEN check_violation THEN
        RETURN unisplit_security.household_error('PENDING_CONFLICT');
    END;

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

ALTER FUNCTION public.create_expense(uuid, uuid, uuid, bigint, date, text, jsonb, text, text) OWNER TO postgres;
ALTER FUNCTION public.request_settlement(uuid, uuid, bigint, text, text) OWNER TO postgres;
ALTER FUNCTION public.confirm_settlement(uuid, uuid, text) OWNER TO postgres;
ALTER FUNCTION public.reject_settlement(uuid, uuid, text, text) OWNER TO postgres;
ALTER FUNCTION public.cancel_settlement(uuid, uuid, text, text) OWNER TO postgres;
ALTER FUNCTION public.request_settlement_correction(uuid, uuid, text, text) OWNER TO postgres;
ALTER FUNCTION public.approve_settlement_correction(uuid, uuid, text) OWNER TO postgres;
ALTER FUNCTION public.list_household_settlements(uuid, integer, integer) OWNER TO postgres;
ALTER FUNCTION public.leave_household(uuid, text) OWNER TO postgres;
ALTER FUNCTION public.update_expense(uuid, uuid, integer, uuid, uuid, bigint, date, text, jsonb, text, text, text) OWNER TO postgres;
ALTER FUNCTION public.cancel_expense(uuid, uuid, integer, text, text) OWNER TO postgres;

REVOKE ALL ON FUNCTION
    public.request_settlement(uuid, uuid, bigint, text, text),
    public.confirm_settlement(uuid, uuid, text),
    public.reject_settlement(uuid, uuid, text, text),
    public.cancel_settlement(uuid, uuid, text, text),
    public.request_settlement_correction(uuid, uuid, text, text),
    public.approve_settlement_correction(uuid, uuid, text),
    public.list_household_settlements(uuid, integer, integer),
    public.leave_household(uuid, text),
    public.update_expense(uuid, uuid, integer, uuid, uuid, bigint, date, text, jsonb, text, text, text),
    public.cancel_expense(uuid, uuid, integer, text, text)
FROM PUBLIC, anon, authenticated;

GRANT EXECUTE ON FUNCTION
    public.request_settlement(uuid, uuid, bigint, text, text),
    public.confirm_settlement(uuid, uuid, text),
    public.reject_settlement(uuid, uuid, text, text),
    public.cancel_settlement(uuid, uuid, text, text),
    public.request_settlement_correction(uuid, uuid, text, text),
    public.approve_settlement_correction(uuid, uuid, text),
    public.list_household_settlements(uuid, integer, integer),
    public.leave_household(uuid, text),
    public.update_expense(uuid, uuid, integer, uuid, uuid, bigint, date, text, jsonb, text, text, text),
    public.cancel_expense(uuid, uuid, integer, text, text)
TO authenticated;
