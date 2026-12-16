BEGIN;

CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;

SELECT plan(57);

-- ============================================================================
-- 1. Schema, RLS, Default-Deny & Seeded Categories Checks
-- ============================================================================

SELECT is(
    (SELECT COUNT(*)::int FROM pg_tables WHERE schemaname = 'public' AND tablename IN (
        'profiles','households','household_members','invitations','categories',
        'category_translations','expenses','expense_revisions','expense_splits',
        'settlements','settlement_corrections','correction_approvals',
        'settlement_reversals','report_periods','expense_period_postings',
        'audit_logs','idempotency_keys','notifications'
    )),
    18,
    'All 18 core T02 tables exist in public schema'
);

SELECT is(
    (SELECT COUNT(*)::int FROM pg_class c
       JOIN pg_namespace n ON n.oid = c.relnamespace
      WHERE n.nspname = 'public' AND c.relkind = 'r' AND c.relrowsecurity = true),
    18,
    'All 18 core tables have Row Level Security enabled'
);

SELECT is(
    (SELECT COUNT(*)::int FROM public.categories),
    6,
    '6 fixed baseline categories are seeded'
);

SELECT is(
    (SELECT COUNT(*)::int FROM public.category_translations),
    18,
    'All 6 baseline categories have TR, AR, and EN translations'
);

SELECT ok(
    NOT has_table_privilege('anon', 'public.expenses', 'SELECT')
    AND NOT has_table_privilege('authenticated', 'public.expenses', 'INSERT')
    AND NOT has_table_privilege('anon', 'public.settlements', 'SELECT')
    AND NOT has_table_privilege('authenticated', 'public.audit_logs', 'INSERT')
    AND NOT has_function_privilege('anon', 'public.safe_add_minor(bigint, bigint)', 'EXECUTE')
    AND NOT has_function_privilege('authenticated', 'public.safe_add_minor(bigint, bigint)', 'EXECUTE'),
    'Client roles cannot write expenses or audit logs and cannot execute internal arithmetic'
);

-- ============================================================================
-- 2. Synthetic Test Fixtures (No Real User Data)
-- ============================================================================

DO $$
DECLARE
    v_i int;
    v_uid uuid;
BEGIN
    FOR v_i IN 1..25 LOOP
        v_uid := ('00000000-0000-4000-8000-' || lpad(v_i::text, 12, '0'))::uuid;
        INSERT INTO auth.users (id, instance_id, aud, role, email, encrypted_password, created_at, updated_at)
        VALUES (v_uid, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated',
                'synthetic_user_' || v_i || '@example.invalid', 'not_a_real_hash', now(), now());
        INSERT INTO public.profiles (id, display_name, language)
        VALUES (v_uid, 'Synthetic User ' || v_i, 'tr')
        ON CONFLICT (id) DO UPDATE
            SET display_name = EXCLUDED.display_name,
                language = EXCLUDED.language;
    END LOOP;
END;
$$;

INSERT INTO public.households (id, name, created_by) VALUES
    ('10000000-0000-4000-8000-000000000001', 'House A', '00000000-0000-4000-8000-000000000001'),
    ('10000000-0000-4000-8000-000000000002', 'House B', '00000000-0000-4000-8000-000000000022');

INSERT INTO public.household_members (id, household_id, user_id, role) VALUES
    ('20000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000001', 'owner'),
    ('20000000-0000-4000-8000-000000000002', '10000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000002', 'member'),
    ('20000000-0000-4000-8000-000000000022', '10000000-0000-4000-8000-000000000002', '00000000-0000-4000-8000-000000000022', 'owner');

-- ============================================================================
-- 3. Membership Constraints (Single Active Household, Single Owner, Max 20)
-- ============================================================================

SELECT throws_ok(
    $$INSERT INTO public.household_members (household_id, user_id, role)
      VALUES ('10000000-0000-4000-8000-000000000002', '00000000-0000-4000-8000-000000000002', 'member')$$,
    '23505',
    NULL,
    'User cannot belong to two active households simultaneously'
);

SELECT throws_ok(
    $$INSERT INTO public.household_members (household_id, user_id, role)
      VALUES ('10000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000003', 'owner')$$,
    '23505',
    NULL,
    'Household cannot have two active owners simultaneously'
);

-- Add members 3..20 to House A (total 20 active members)
SELECT lives_ok(
    $$DO $body$
      DECLARE v_i int;
      BEGIN
          FOR v_i IN 3..20 LOOP
              INSERT INTO public.household_members (household_id, user_id, role)
              VALUES ('10000000-0000-4000-8000-000000000001',
                      ('00000000-0000-4000-8000-' || lpad(v_i::text, 12, '0'))::uuid,
                      'member');
          END LOOP;
      END $body$;$$,
    'Household accepts up to 20 active members'
);

SELECT throws_ok(
    $$INSERT INTO public.household_members (household_id, user_id, role)
      VALUES ('10000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000021', 'member')$$,
    '23514',
    NULL,
    '21st active member in the same household is rejected'
);

SELECT lives_ok(
    $$UPDATE public.household_members
         SET left_at = now()
       WHERE id = '20000000-0000-4000-8000-000000000002'$$,
    'Active member can leave household by setting left_at'
);

SELECT throws_ok(
    $$UPDATE public.household_members
         SET left_at = NULL
       WHERE id = '20000000-0000-4000-8000-000000000002'$$,
    '23514',
    NULL,
    'Historical left membership cannot be reactivated'
);

SELECT throws_ok(
    $$DELETE FROM public.household_members WHERE id = '20000000-0000-4000-8000-000000000002'$$,
    '55000',
    NULL,
    'Historical household_members rows cannot be deleted'
);

-- ============================================================================
-- 4. Expense Boundaries, Splits, Overflow & Cross-Household FK Isolation
-- ============================================================================

-- Re-add user 2 with a fresh membership row so House A has 20 active members again
INSERT INTO public.household_members (id, household_id, user_id, role)
VALUES ('20000000-0000-4000-8000-000000000102', '10000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000002', 'member');

-- Positive: Min expense (1 kurus) and Max expense (10,000,000 kurus = 100,000 TL)
SELECT lives_ok(
    $$DO $body$
      DECLARE v_cat uuid;
      BEGIN
          SELECT id INTO v_cat FROM public.categories WHERE code = 'groceries';
          INSERT INTO public.expenses (id, household_id, created_by_member_id, current_revision_id)
          VALUES ('30000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001',
                  '20000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000001');
          INSERT INTO public.expense_revisions (id, household_id, expense_id, version, payer_member_id, amount_minor, category_id, expense_date, changed_by_member_id, status)
          VALUES ('40000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001',
                  '30000000-0000-4000-8000-000000000001', 1, '20000000-0000-4000-8000-000000000001',
                  1, v_cat, DATE '2026-12-15', '20000000-0000-4000-8000-000000000001', 'active');
          INSERT INTO public.expense_splits (household_id, revision_id, member_id, amount_minor)
          VALUES ('10000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000001',
                  '20000000-0000-4000-8000-000000000102', 1);
          SET CONSTRAINTS ALL IMMEDIATE;
          SET CONSTRAINTS ALL DEFERRED;
      END $body$;$$,
    'Minimum expense (1 kurus) with matching split succeeds'
);

SELECT lives_ok(
    $$DO $body$
      DECLARE v_cat uuid;
      BEGIN
          SELECT id INTO v_cat FROM public.categories WHERE code = 'rent';
          INSERT INTO public.expenses (id, household_id, created_by_member_id, current_revision_id)
          VALUES ('30000000-0000-4000-8000-000000000002', '10000000-0000-4000-8000-000000000001',
                  '20000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000002');
          INSERT INTO public.expense_revisions (id, household_id, expense_id, version, payer_member_id, amount_minor, category_id, expense_date, changed_by_member_id, status)
          VALUES ('40000000-0000-4000-8000-000000000002', '10000000-0000-4000-8000-000000000001',
                  '30000000-0000-4000-8000-000000000002', 1, '20000000-0000-4000-8000-000000000001',
                  10000000, v_cat, DATE '2026-12-15', '20000000-0000-4000-8000-000000000001', 'active');
          INSERT INTO public.expense_splits (household_id, revision_id, member_id, amount_minor) VALUES
              ('10000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000002', '20000000-0000-4000-8000-000000000001', 5000000),
              ('10000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000002', '20000000-0000-4000-8000-000000000102', 5000000);
          SET CONSTRAINTS ALL IMMEDIATE;
          SET CONSTRAINTS ALL DEFERRED;
      END $body$;$$,
    'Maximum expense (10,000,000 kurus = 100,000 TL) with matching splits succeeds'
);

SELECT throws_ok(
    $$INSERT INTO public.expense_revisions (household_id, expense_id, version, payer_member_id, amount_minor, category_id, expense_date, changed_by_member_id, status)
      SELECT '10000000-0000-4000-8000-000000000001', '30000000-0000-4000-8000-000000000001', 2,
             '20000000-0000-4000-8000-000000000001', 0, id, DATE '2026-12-15',
             '20000000-0000-4000-8000-000000000001', 'active'
        FROM public.categories WHERE code = 'other'$$,
    '23514',
    NULL,
    'Zero expense amount (0 kurus) is rejected'
);

SELECT throws_ok(
    $$INSERT INTO public.expense_revisions (household_id, expense_id, version, payer_member_id, amount_minor, category_id, expense_date, changed_by_member_id, status)
      SELECT '10000000-0000-4000-8000-000000000001', '30000000-0000-4000-8000-000000000001', 2,
             '20000000-0000-4000-8000-000000000001', -100, id, DATE '2026-12-15',
             '20000000-0000-4000-8000-000000000001', 'active'
        FROM public.categories WHERE code = 'other'$$,
    '23514',
    NULL,
    'Negative expense amount is rejected'
);

SELECT throws_ok(
    $$INSERT INTO public.expense_revisions (household_id, expense_id, version, payer_member_id, amount_minor, category_id, expense_date, changed_by_member_id, status)
      SELECT '10000000-0000-4000-8000-000000000001', '30000000-0000-4000-8000-000000000001', 2,
             '20000000-0000-4000-8000-000000000001', 10000001, id, DATE '2026-12-15',
             '20000000-0000-4000-8000-000000000001', 'active'
        FROM public.categories WHERE code = 'other'$$,
    '23514',
    NULL,
    'Expense exceeding 100,000 TL (10,000,001 kurus) is rejected'
);

SELECT throws_ok(
    $$INSERT INTO public.expense_splits (household_id, revision_id, member_id, amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000001',
              '20000000-0000-4000-8000-000000000001', -1)$$,
    '23514',
    NULL,
    'Negative split amount is rejected'
);

SELECT throws_ok(
    $$DO $body$
      DECLARE v_cat uuid;
      BEGIN
          SELECT id INTO v_cat FROM public.categories WHERE code = 'other';
          INSERT INTO public.expense_revisions (id, household_id, expense_id, version, payer_member_id, amount_minor, category_id, expense_date, changed_by_member_id, status)
          VALUES ('40000000-0000-4000-8000-000000000099', '10000000-0000-4000-8000-000000000001',
                  '30000000-0000-4000-8000-000000000001', 99, '20000000-0000-4000-8000-000000000001',
                  1000, v_cat, DATE '2026-12-15', '20000000-0000-4000-8000-000000000001', 'active');
          INSERT INTO public.expense_splits (household_id, revision_id, member_id, amount_minor)
          VALUES ('10000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000099',
                  '20000000-0000-4000-8000-000000000102', 999);
          SET CONSTRAINTS ALL IMMEDIATE;
      END $body$;$$,
    '23514',
    NULL,
    'Split sum mismatch against expense revision amount is rejected'
);

SELECT throws_ok(
    $$SELECT public.safe_add_minor(9223372036854775807, 1)$$,
    '22003',
    NULL,
    'Positive bigint numeric overflow is rejected with SQLSTATE 22003'
);

SELECT throws_ok(
    $$SELECT public.safe_add_minor(-9223372036854775808, -1)$$,
    '22003',
    NULL,
    'Negative bigint numeric overflow is rejected with SQLSTATE 22003'
);

-- Cross-household composite FK tests
SELECT throws_ok(
    $$INSERT INTO public.expense_revisions (household_id, expense_id, version, payer_member_id, amount_minor, category_id, expense_date, changed_by_member_id, status)
      SELECT '10000000-0000-4000-8000-000000000001', '30000000-0000-4000-8000-000000000001', 3,
             '20000000-0000-4000-8000-000000000022', 100, id, DATE '2026-12-15',
             '20000000-0000-4000-8000-000000000001', 'active'
        FROM public.categories WHERE code = 'other'$$,
    '23503',
    NULL,
    'Cross-household payer_member_id is rejected by composite FK'
);

SELECT throws_ok(
    $$INSERT INTO public.expense_splits (household_id, revision_id, member_id, amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000001',
              '20000000-0000-4000-8000-000000000022', 0)$$,
    '23503',
    NULL,
    'Cross-household split member_id is rejected by composite FK'
);

SELECT throws_ok(
    $$UPDATE public.expenses
         SET current_revision_id = '40000000-0000-4000-8000-000000000002'
       WHERE id = '30000000-0000-4000-8000-000000000001';
      SET CONSTRAINTS ALL IMMEDIATE;$$,
    '23503',
    NULL,
    'expenses.current_revision_id cannot point to another expense revision'
);

-- ============================================================================
-- 5. Append-Only & Immutability Tests (Revisions, Splits, Settlements, Periods, Audit)
-- ============================================================================

SELECT throws_ok(
    $$UPDATE public.expense_revisions SET amount_minor = 5 WHERE id = '40000000-0000-4000-8000-000000000001'$$,
    '55000',
    NULL,
    'expense_revisions cannot be updated (append-only)'
);

SELECT throws_ok(
    $$DELETE FROM public.expense_revisions WHERE id = '40000000-0000-4000-8000-000000000001'$$,
    '55000',
    NULL,
    'expense_revisions cannot be deleted (append-only)'
);

SELECT throws_ok(
    $$UPDATE public.expense_splits SET amount_minor = 2 WHERE revision_id = '40000000-0000-4000-8000-000000000001'$$,
    '55000',
    NULL,
    'expense_splits cannot be updated (append-only)'
);

-- Settlements: self-payment rejected, cross-household rejected, pending -> confirmed allowed, confirmed -> update rejected
SELECT throws_ok(
    $$INSERT INTO public.settlements (household_id, payer_member_id, receiver_member_id, amount_minor, status)
      VALUES ('10000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000001',
              '20000000-0000-4000-8000-000000000001', 100, 'pending')$$,
    '23514',
    NULL,
    'Self-settlement (payer = receiver) is rejected'
);

SELECT throws_ok(
    $$INSERT INTO public.settlements (household_id, payer_member_id, receiver_member_id, amount_minor, status)
      VALUES ('10000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000001',
              '20000000-0000-4000-8000-000000000022', 100, 'pending')$$,
    '23503',
    NULL,
    'Cross-household settlement receiver is rejected by composite FK'
);

SELECT lives_ok(
    $$INSERT INTO public.settlements (id, household_id, payer_member_id, receiver_member_id, amount_minor, status)
      VALUES ('50000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001',
              '20000000-0000-4000-8000-000000000102', '20000000-0000-4000-8000-000000000001', 500, 'pending');
      UPDATE public.settlements
         SET status = 'confirmed', resolved_at = now(), resolved_by_member_id = '20000000-0000-4000-8000-000000000001'
       WHERE id = '50000000-0000-4000-8000-000000000001';$$,
    'Pending settlement transitions cleanly to confirmed'
);

SELECT throws_ok(
    $$UPDATE public.settlements SET status = 'rejected' WHERE id = '50000000-0000-4000-8000-000000000001'$$,
    '55000',
    NULL,
    'Confirmed settlement cannot be modified in place'
);

-- Settlement corrections & dual approvals & reversal
SELECT lives_ok(
    $$INSERT INTO public.settlement_corrections (id, household_id, original_settlement_id, reason, created_by_member_id)
      VALUES ('60000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001',
              '50000000-0000-4000-8000-000000000001', 'Wrong amount entered', '20000000-0000-4000-8000-000000000102');
      INSERT INTO public.correction_approvals (correction_id, household_id, member_id) VALUES
          ('60000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000102'),
          ('60000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000001');
      INSERT INTO public.settlement_reversals (household_id, correction_id, original_settlement_id, amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '60000000-0000-4000-8000-000000000001',
              '50000000-0000-4000-8000-000000000001', 500);$$,
    'Dual-approved settlement correction and linked reversal succeed'
);

SELECT throws_ok(
    $$INSERT INTO public.correction_approvals (correction_id, household_id, member_id)
      VALUES ('60000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001',
              '20000000-0000-4000-8000-000000000001')$$,
    '23505',
    NULL,
    'Same member cannot approve the same settlement correction twice'
);

-- Report periods & postings
SELECT lives_ok(
    $$INSERT INTO public.report_periods (id, household_id, period_year, period_month, status)
      VALUES ('70000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001', 2026, 12, 'open');
      INSERT INTO public.expense_period_postings (household_id, period_id, expense_id, revision_id, posting_type, delta_amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '70000000-0000-4000-8000-000000000001',
              '30000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000001', 'initial', 1);
      UPDATE public.report_periods SET status = 'closed', closed_at = now()
       WHERE id = '70000000-0000-4000-8000-000000000001';$$,
    'Open report period accepts posting and closes cleanly'
);

SELECT throws_ok(
    $$UPDATE public.report_periods SET status = 'open', closed_at = NULL
       WHERE id = '70000000-0000-4000-8000-000000000001'$$,
    '55000',
    NULL,
    'Closed report period cannot be reopened or modified'
);

-- Audit logs, idempotency_keys & notifications
SELECT lives_ok(
    $$INSERT INTO public.audit_logs (id, household_id, actor_member_id, action, entity_id, details)
      VALUES ('80000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001',
              '20000000-0000-4000-8000-000000000001', 'create_expense', '30000000-0000-4000-8000-000000000001', '{"v":1}');
      INSERT INTO public.idempotency_keys (user_id, operation, key, request_hash, response)
      VALUES ('00000000-0000-4000-8000-000000000001', 'create_expense', 'req-1', repeat('a', 64), '{"ok":true}');
      INSERT INTO public.notifications (household_id, recipient_member_id, event_type, entity_id, event_key)
      VALUES ('10000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000102',
              'expense_created', '30000000-0000-4000-8000-000000000001', 'expense:30000000-0000-4000-8000-000000000001:v1');$$,
    'Audit logs, idempotency keys, and notifications insert cleanly'
);

SELECT throws_ok(
    $$UPDATE public.audit_logs SET action = 'tampered' WHERE id = '80000000-0000-4000-8000-000000000001'$$,
    '55000',
    NULL,
    'audit_logs cannot be modified (append-only)'
);

SELECT throws_ok(
    $$DELETE FROM public.audit_logs WHERE id = '80000000-0000-4000-8000-000000000001'$$,
    '55000',
    NULL,
    'audit_logs cannot be deleted (append-only)'
);

-- ============================================================================
-- 6. T02-R01 Regression Tests (Reversals, Closed Periods, Current Revision)
-- ============================================================================

-- Second confirmed settlement + pending settlement for reversal tests
INSERT INTO public.settlements (id, household_id, payer_member_id, receiver_member_id, amount_minor, status) VALUES
    ('50000000-0000-4000-8000-000000000002', '10000000-0000-4000-8000-000000000001',
     '20000000-0000-4000-8000-000000000102', '20000000-0000-4000-8000-000000000001', 300, 'pending'),
    ('50000000-0000-4000-8000-000000000003', '10000000-0000-4000-8000-000000000001',
     '20000000-0000-4000-8000-000000000102', '20000000-0000-4000-8000-000000000001', 400, 'pending');
UPDATE public.settlements
   SET status = 'confirmed', resolved_at = now(), resolved_by_member_id = '20000000-0000-4000-8000-000000000001'
 WHERE id = '50000000-0000-4000-8000-000000000003';

SELECT throws_ok(
    $$INSERT INTO public.settlement_corrections (household_id, original_settlement_id, reason, created_by_member_id)
      VALUES ('10000000-0000-4000-8000-000000000001', '50000000-0000-4000-8000-000000000002',
              'Pending cannot be corrected', '20000000-0000-4000-8000-000000000102')$$,
    '23514',
    NULL,
    'Settlement correction on pending settlement is rejected'
);

-- Correction on confirmed settlement #3 (no approvals yet)
INSERT INTO public.settlement_corrections (id, household_id, original_settlement_id, reason, created_by_member_id)
VALUES ('60000000-0000-4000-8000-000000000003', '10000000-0000-4000-8000-000000000001',
        '50000000-0000-4000-8000-000000000003', 'Check approvals', '20000000-0000-4000-8000-000000000102');

SELECT throws_ok(
    $$INSERT INTO public.correction_approvals (correction_id, household_id, member_id)
      SELECT '60000000-0000-4000-8000-000000000003', '10000000-0000-4000-8000-000000000001', id
        FROM public.household_members
       WHERE household_id = '10000000-0000-4000-8000-000000000001'
         AND id NOT IN ('20000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000102')
         AND left_at IS NULL
       LIMIT 1$$,
    '23514',
    NULL,
    'Unrelated third household member cannot approve settlement correction'
);

SELECT throws_ok(
    $$INSERT INTO public.settlement_reversals (household_id, correction_id, original_settlement_id, amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '60000000-0000-4000-8000-000000000003',
              '50000000-0000-4000-8000-000000000003', 400)$$,
    '23514',
    NULL,
    'Settlement reversal with zero approvals is rejected'
);

INSERT INTO public.correction_approvals (correction_id, household_id, member_id)
VALUES ('60000000-0000-4000-8000-000000000003', '10000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000102');

SELECT throws_ok(
    $$INSERT INTO public.settlement_reversals (household_id, correction_id, original_settlement_id, amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '60000000-0000-4000-8000-000000000003',
              '50000000-0000-4000-8000-000000000003', 400)$$,
    '23514',
    NULL,
    'Settlement reversal with only one party approval is rejected'
);

INSERT INTO public.correction_approvals (correction_id, household_id, member_id)
VALUES ('60000000-0000-4000-8000-000000000003', '10000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000001');

SELECT throws_ok(
    $$INSERT INTO public.settlement_reversals (household_id, correction_id, original_settlement_id, amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '60000000-0000-4000-8000-000000000003',
              '50000000-0000-4000-8000-000000000001', 100)$$,
    '23503',
    NULL,
    'Settlement reversal pointing to mismatched original_settlement_id is rejected by composite FK'
);

-- Second correction on already fully reversed settlement #1 (500 kurus) -> second reversal rejected
INSERT INTO public.settlement_corrections (id, household_id, original_settlement_id, reason, created_by_member_id)
VALUES ('60000000-0000-4000-8000-000000000004', '10000000-0000-4000-8000-000000000001',
        '50000000-0000-4000-8000-000000000001', 'Duplicate reversal attempt', '20000000-0000-4000-8000-000000000102');
INSERT INTO public.correction_approvals (correction_id, household_id, member_id) VALUES
    ('60000000-0000-4000-8000-000000000004', '10000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000102'),
    ('60000000-0000-4000-8000-000000000004', '10000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000001');

SELECT throws_ok(
    $$INSERT INTO public.settlement_reversals (household_id, correction_id, original_settlement_id, amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '60000000-0000-4000-8000-000000000004',
              '50000000-0000-4000-8000-000000000001', 1)$$,
    '23514',
    NULL,
    'Duplicate reversal exceeding original settlement amount is rejected'
);

-- Closed report period rejects new postings
SELECT throws_ok(
    $$INSERT INTO public.expense_period_postings (household_id, period_id, expense_id, revision_id, posting_type, delta_amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '70000000-0000-4000-8000-000000000001',
              '30000000-0000-4000-8000-000000000002', '40000000-0000-4000-8000-000000000002', 'initial', 10000000)$$,
    '55000',
    NULL,
    'Inserting a posting into a closed report period is rejected'
);

-- Open period 2027-01 for posting integrity & current_revision forward-only tests
INSERT INTO public.report_periods (id, household_id, period_year, period_month, status)
VALUES ('70000000-0000-4000-8000-000000000002', '10000000-0000-4000-8000-000000000001', 2027, 1, 'open');

SELECT throws_ok(
    $$INSERT INTO public.expense_period_postings (household_id, period_id, expense_id, revision_id, posting_type, delta_amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '70000000-0000-4000-8000-000000000002',
              '30000000-0000-4000-8000-000000000002', '40000000-0000-4000-8000-000000000002', 'initial', 777)$$,
    '23514',
    NULL,
    'Initial posting with mismatched delta_amount_minor is rejected'
);

-- Advance expense #1 to v2 (amount 250 kurus) and verify forward-only + valid adjustment posting
SELECT lives_ok(
    $$DO $body$
      DECLARE v_cat uuid;
      BEGIN
          SELECT id INTO v_cat FROM public.categories WHERE code = 'groceries';
          INSERT INTO public.expense_revisions (id, household_id, expense_id, version, payer_member_id, amount_minor, category_id, expense_date, reason, changed_by_member_id, status)
          VALUES ('40000000-0000-4000-8000-000000000011', '10000000-0000-4000-8000-000000000001',
                  '30000000-0000-4000-8000-000000000001', 2, '20000000-0000-4000-8000-000000000001',
                  250, v_cat, DATE '2026-12-15', 'Corrected amount', '20000000-0000-4000-8000-000000000001', 'active');
          INSERT INTO public.expense_splits (household_id, revision_id, member_id, amount_minor)
          VALUES ('10000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000011',
                  '20000000-0000-4000-8000-000000000102', 250);
          UPDATE public.expenses
             SET current_revision_id = '40000000-0000-4000-8000-000000000011'
           WHERE id = '30000000-0000-4000-8000-000000000001';
          SET CONSTRAINTS ALL IMMEDIATE;
          SET CONSTRAINTS ALL DEFERRED;
      END $body$;$$,
    'Advancing expenses.current_revision_id from v1 to v2 succeeds'
);

SELECT throws_ok(
    $$INSERT INTO public.expense_period_postings (household_id, period_id, expense_id, revision_id, previous_revision_id, posting_type, delta_amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '70000000-0000-4000-8000-000000000002',
              '30000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000011',
              '40000000-0000-4000-8000-000000000002', 'adjustment', 249)$$,
    '23503',
    NULL,
    'Adjustment posting with previous_revision_id from another expense is rejected by composite FK'
);

SELECT lives_ok(
    $$INSERT INTO public.expense_period_postings (household_id, period_id, expense_id, revision_id, previous_revision_id, posting_type, delta_amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '70000000-0000-4000-8000-000000000002',
              '30000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000011',
              '40000000-0000-4000-8000-000000000001', 'adjustment', 249)$$,
    'Valid adjustment posting into open period with exact delta succeeds'
);

SELECT throws_ok(
    $$UPDATE public.expenses
         SET current_revision_id = '40000000-0000-4000-8000-000000000001'
       WHERE id = '30000000-0000-4000-8000-000000000001'$$,
    '23514',
    NULL,
    'Rolling back expenses.current_revision_id from v2 to v1 is rejected'
);

SELECT throws_ok(
    $$UPDATE public.expenses
         SET current_revision_id = NULL
       WHERE id = '30000000-0000-4000-8000-000000000001'$$,
    '23514',
    NULL,
    'Clearing expenses.current_revision_id to NULL is rejected'
);

-- ============================================================================
-- 7. T02-R02 Regression Tests (Linear Posting Chain: Increase / Decrease / Unchanged)
-- ============================================================================

-- Add v3=300 (increase), v4=120 (decrease), v5=120 (unchanged amount) for expense #1
DO $$
DECLARE v_cat uuid;
BEGIN
    SELECT id INTO v_cat FROM public.categories WHERE code = 'groceries';

    INSERT INTO public.expense_revisions (id, household_id, expense_id, version, payer_member_id, amount_minor, category_id, expense_date, reason, changed_by_member_id, status) VALUES
        ('40000000-0000-4000-8000-000000000012', '10000000-0000-4000-8000-000000000001', '30000000-0000-4000-8000-000000000001', 3, '20000000-0000-4000-8000-000000000001', 300, v_cat, DATE '2026-12-15', 'Increase to 300', '20000000-0000-4000-8000-000000000001', 'active'),
        ('40000000-0000-4000-8000-000000000013', '10000000-0000-4000-8000-000000000001', '30000000-0000-4000-8000-000000000001', 4, '20000000-0000-4000-8000-000000000001', 120, v_cat, DATE '2026-12-15', 'Decrease to 120', '20000000-0000-4000-8000-000000000001', 'active'),
        ('40000000-0000-4000-8000-000000000014', '10000000-0000-4000-8000-000000000001', '30000000-0000-4000-8000-000000000001', 5, '20000000-0000-4000-8000-000000000001', 120, v_cat, DATE '2026-12-15', 'Unchanged amount 120', '20000000-0000-4000-8000-000000000001', 'active');

    INSERT INTO public.expense_splits (household_id, revision_id, member_id, amount_minor) VALUES
        ('10000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000012', '20000000-0000-4000-8000-000000000102', 300),
        ('10000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000013', '20000000-0000-4000-8000-000000000102', 120),
        ('10000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000014', '20000000-0000-4000-8000-000000000102', 120);

    SET CONSTRAINTS ALL IMMEDIATE;
    SET CONSTRAINTS ALL DEFERRED;
END $$;

-- Branching v3 off v1 (when v2 is already posted) MUST be rejected to prevent double counting
SELECT throws_ok(
    $$INSERT INTO public.expense_period_postings (household_id, period_id, expense_id, revision_id, previous_revision_id, posting_type, delta_amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '70000000-0000-4000-8000-000000000002',
              '30000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000012',
              '40000000-0000-4000-8000-000000000001', 'adjustment', 299)$$,
    '23514',
    NULL,
    'Branching adjustment from older revision v1 when v2 is already posted is rejected'
);

-- Duplicate initial posting for same expense is rejected
SELECT throws_ok(
    $$INSERT INTO public.expense_period_postings (household_id, period_id, expense_id, revision_id, posting_type, delta_amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '70000000-0000-4000-8000-000000000002',
              '30000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000012', 'initial', 300)$$,
    '23514',
    NULL,
    'Second initial posting for an expense with existing postings is rejected'
);

-- Increasing amount: v2(250) -> v3(300), delta = +50
SELECT lives_ok(
    $$INSERT INTO public.expense_period_postings (household_id, period_id, expense_id, revision_id, previous_revision_id, posting_type, delta_amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '70000000-0000-4000-8000-000000000002',
              '30000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000012',
              '40000000-0000-4000-8000-000000000011', 'adjustment', 50)$$,
    'Increasing adjustment posting (v2=250 -> v3=300, delta=+50) linked to latest posted revision succeeds'
);

-- Decreasing amount: v3(300) -> v4(120), delta = -180
SELECT lives_ok(
    $$INSERT INTO public.expense_period_postings (household_id, period_id, expense_id, revision_id, previous_revision_id, posting_type, delta_amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '70000000-0000-4000-8000-000000000002',
              '30000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000013',
              '40000000-0000-4000-8000-000000000012', 'adjustment', -180)$$,
    'Decreasing adjustment posting (v3=300 -> v4=120, delta=-180) linked to latest posted revision succeeds'
);

-- Unchanged amount: v4(120) -> v5(120), delta = 0
SELECT lives_ok(
    $$INSERT INTO public.expense_period_postings (household_id, period_id, expense_id, revision_id, previous_revision_id, posting_type, delta_amount_minor)
      VALUES ('10000000-0000-4000-8000-000000000001', '70000000-0000-4000-8000-000000000002',
              '30000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000014',
              '40000000-0000-4000-8000-000000000013', 'adjustment', 0)$$,
    'Unchanged-amount adjustment posting (v4=120 -> v5=120, delta=0) succeeds'
);

-- Telescope sum invariant: SUM(delta_amount_minor) across all postings for expense #1 MUST equal latest posted revision (120)
SELECT is(
    (SELECT SUM(delta_amount_minor)::bigint FROM public.expense_period_postings WHERE expense_id = '30000000-0000-4000-8000-000000000001'),
    120::bigint,
    'Cumulative posting sum for expense #1 equals exact latest posted revision amount (120)'
);

SELECT * FROM finish();
ROLLBACK;
