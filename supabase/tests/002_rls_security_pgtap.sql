BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;
SET LOCAL search_path = public, extensions;
SELECT plan(28);

-- Synthetic fixture. The departed member participated only in revision 1.
INSERT INTO auth.users (id) SELECT md5('t03-u' || n)::uuid FROM generate_series(1,4) n;
INSERT INTO public.profiles (id, display_name, language)
SELECT md5('t03-u' || n)::uuid, 'Synthetic ' || n, 'tr' FROM generate_series(1,4) n
ON CONFLICT (id) DO UPDATE SET display_name = EXCLUDED.display_name, language = EXCLUDED.language;
INSERT INTO public.households (id, name, created_by) VALUES
 (md5('t03-h1')::uuid, 'House A', md5('t03-u1')::uuid),
 (md5('t03-h2')::uuid, 'House B', md5('t03-u3')::uuid);
INSERT INTO public.household_members (id, household_id, user_id, role, joined_at, left_at) VALUES
 (md5('t03-m1')::uuid, md5('t03-h1')::uuid, md5('t03-u1')::uuid, 'owner', '2026-01-01', NULL),
 (md5('t03-m2')::uuid, md5('t03-h1')::uuid, md5('t03-u2')::uuid, 'member', '2026-01-01', '2026-02-01'),
 (md5('t03-m3')::uuid, md5('t03-h2')::uuid, md5('t03-u3')::uuid, 'owner', '2026-01-01', NULL),
 (md5('t03-m4')::uuid, md5('t03-h1')::uuid, md5('t03-u4')::uuid, 'member', '2026-03-01', NULL);
INSERT INTO public.expenses (id, household_id, created_by_member_id, current_revision_id) VALUES
 (md5('t03-e1')::uuid, md5('t03-h1')::uuid, md5('t03-m1')::uuid, md5('t03-r2')::uuid),
 (md5('t03-e2')::uuid, md5('t03-h2')::uuid, md5('t03-m3')::uuid, md5('t03-r3')::uuid);
INSERT INTO public.expense_revisions
 (id, household_id, expense_id, version, payer_member_id, amount_minor, category_id, expense_date, changed_by_member_id, status, created_at)
SELECT md5('t03-r' || n)::uuid, md5('t03-h' || CASE WHEN n=3 THEN 2 ELSE 1 END)::uuid,
 md5('t03-e' || CASE WHEN n=3 THEN 2 ELSE 1 END)::uuid, CASE WHEN n=2 THEN 2 ELSE 1 END,
 md5('t03-m' || CASE WHEN n=3 THEN 3 ELSE 1 END)::uuid, 100,
 (SELECT id FROM public.categories WHERE code='groceries'), DATE '2026-01-15',
 md5('t03-m' || CASE WHEN n=3 THEN 3 ELSE 1 END)::uuid, 'active',
 CASE WHEN n=2 THEN TIMESTAMPTZ '2026-03-02' ELSE TIMESTAMPTZ '2026-01-15' END
FROM generate_series(1,3) n;
INSERT INTO public.expense_splits (household_id, revision_id, member_id, amount_minor) VALUES
 (md5('t03-h1')::uuid, md5('t03-r1')::uuid, md5('t03-m2')::uuid, 100),
 (md5('t03-h1')::uuid, md5('t03-r2')::uuid, md5('t03-m4')::uuid, 100),
 (md5('t03-h2')::uuid, md5('t03-r3')::uuid, md5('t03-m3')::uuid, 100);
INSERT INTO public.notifications (household_id, recipient_member_id, event_type, entity_id, event_key, created_at) VALUES
 (md5('t03-h1')::uuid, md5('t03-m1')::uuid, 'test', md5('t03-e1')::uuid, 'n1', '2026-01-15'),
 (md5('t03-h1')::uuid, md5('t03-m2')::uuid, 'test', md5('t03-e1')::uuid, 'n2', '2026-01-15'),
 (md5('t03-h1')::uuid, md5('t03-m2')::uuid, 'test', md5('t03-e1')::uuid, 'n3', '2026-03-02');
SET CONSTRAINTS ALL IMMEDIATE;
SET CONSTRAINTS ALL DEFERRED;

-- Run each query as the requested database role with a synthetic JWT subject.
-- Exceptions return SQLSTATE and roll back all role/claim changes in the subtransaction.
CREATE FUNCTION pg_temp.probe(p_user integer, p_role text, p_sql text, p_anonymous boolean DEFAULT false)
RETURNS text LANGUAGE plpgsql AS $$
DECLARE v text; previous_role text := current_user;
BEGIN
 PERFORM set_config('request.jwt.claim.sub', coalesce(md5('t03-u' || p_user)::uuid::text, ''), true);
 PERFORM set_config('request.jwt.claims', jsonb_build_object('sub', md5('t03-u' || p_user)::uuid, 'role', p_role, 'is_anonymous', p_anonymous)::text, true);
 PERFORM set_config('role', p_role, true);
 EXECUTE p_sql INTO v;
 PERFORM set_config('role', previous_role, true);
 RETURN coalesce(v, 'NULL');
EXCEPTION WHEN OTHERS THEN RETURN SQLSTATE;
END $$;
CREATE FUNCTION pg_temp.closed_rpc(p_names text[]) RETURNS boolean LANGUAGE sql AS $$
 SELECT NOT EXISTS (SELECT 1 FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
 WHERE n.nspname='public' AND p.proname=ANY(p_names) AND
 (has_function_privilege('anon', p.oid, 'EXECUTE') OR has_function_privilege('authenticated', p.oid, 'EXECUTE')))
$$;

SELECT ok((SELECT count(*)=18 FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
 WHERE n.nspname='public' AND c.relkind='r' AND c.relrowsecurity)
 AND NOT EXISTS (SELECT 1 FROM pg_policies WHERE schemaname='public' AND cmd <> 'SELECT')
 AND NOT EXISTS (
  SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
  CROSS JOIN (VALUES ('anon'),('authenticated')) r(role_name)
  WHERE n.nspname='public' AND c.relkind='r' AND
   (has_table_privilege(r.role_name,c.oid,'INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER')
    OR has_any_column_privilege(r.role_name,c.oid,'INSERT,UPDATE,REFERENCES')))
 AND NOT EXISTS (
  SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
  WHERE n.nspname='public' AND c.relkind='r' AND
   (has_table_privilege('anon',c.oid,'SELECT') OR has_any_column_privilege('anon',c.oid,'SELECT'))),
 'S01 all tables have RLS and only read policies');
SELECT is(pg_temp.probe(1,'anon','SELECT count(*)::text FROM public.expenses'),'42501','S02 anon cannot read private tables');
SELECT ok(pg_temp.probe(NULL,'authenticated','SELECT count(*)::text FROM public.expenses')='0' AND pg_temp.probe(1,'authenticated','SELECT count(*)::text FROM public.expenses',true)='0' AND pg_temp.probe(1,'authenticated','SELECT count(*)::text FROM public.categories',true)='0','S03 missing UID and anonymous Auth sessions see no rows');
SELECT is(pg_temp.probe(1,'authenticated','SELECT count(*)::text FROM public.expenses'),'1','S04 active member sees own house only');
SELECT is(pg_temp.probe(2,'authenticated','SELECT count(*)::text FROM public.expense_revisions'),'1','S05 departed member sees only own past revision');
SELECT ok(pg_temp.probe(1,'authenticated','SELECT count(*)::text FROM public.profiles')='2'
 AND pg_temp.probe(1,'authenticated','SELECT language FROM public.profiles LIMIT 1')='42501','S06 shared profile names only; private fields denied');
SELECT is(pg_temp.probe(1,'authenticated','SELECT count(*)::text FROM public.invitations'),'42501','S07 invitation hashes inaccessible');
SELECT is(pg_temp.probe(1,'authenticated', $$INSERT INTO public.expenses (household_id,created_by_member_id) VALUES (md5('t03-h2')::uuid,md5('t03-m3')::uuid) RETURNING 'OK'$$),'42501','S08 cross-household write denied');
SELECT ok(NOT has_table_privilege('authenticated','public.expense_revisions','INSERT')
 AND NOT has_table_privilege('authenticated','public.settlements','UPDATE')
 AND NOT has_table_privilege('authenticated','public.audit_logs','INSERT')
 AND NOT has_table_privilege('authenticated','public.idempotency_keys','SELECT'),'S09 direct financial and audit writes denied');
SELECT is(pg_temp.probe(1,'authenticated','SELECT count(*)::text FROM public.notifications'),'1','S10 notifications limited to recipient');
SELECT ok(has_function_privilege('authenticated','public.get_household_balances(uuid)','EXECUTE')
 AND NOT has_function_privilege('anon','public.get_household_balances(uuid)','EXECUTE')
 AND pg_temp.closed_rpc(ARRAY['get_monthly_report'])
 AND to_regclass('public.v_pairwise_balances') IS NULL AND to_regclass('public.v_member_balances') IS NULL,
 'S11 balance RPC is restricted and monthly report remains closed');
SELECT ok(
 has_function_privilege('authenticated','public.create_expense(uuid,uuid,uuid,bigint,date,text,jsonb,text,text)','EXECUTE')
 AND NOT has_function_privilege('anon','public.create_expense(uuid,uuid,uuid,bigint,date,text,jsonb,text,text)','EXECUTE')
 AND has_function_privilege('authenticated','public.update_expense(uuid,uuid,integer,uuid,uuid,bigint,date,text,jsonb,text,text,text)','EXECUTE')
 AND NOT has_function_privilege('anon','public.update_expense(uuid,uuid,integer,uuid,uuid,bigint,date,text,jsonb,text,text,text)','EXECUTE')
 AND has_function_privilege('authenticated','public.cancel_expense(uuid,uuid,integer,text,text)','EXECUTE')
 AND NOT has_function_privilege('anon','public.cancel_expense(uuid,uuid,integer,text,text)','EXECUTE'),
 'S12 expense RPCs require authenticated role and deny anon');
SELECT ok(has_function_privilege('authenticated','public.create_invitation(uuid,text,text)','EXECUTE') AND NOT has_function_privilege('anon','public.create_invitation(uuid,text,text)','EXECUTE'),'S13 invitation creation requires authenticated role');
SELECT ok(has_function_privilege('authenticated','public.join_household(text,text)','EXECUTE') AND NOT has_function_privilege('anon','public.join_household(text,text)','EXECUTE'),'S14 invitation redemption requires authenticated role');
SELECT is(pg_temp.probe(1,'authenticated','SELECT count(*)::text FROM public.household_members WHERE user_id=md5(''t03-u3'')::uuid'),'0','S15 foreign actor identity cannot reveal membership');
SELECT ok(NOT has_function_privilege('anon','public.update_expense(uuid,uuid,integer,uuid,uuid,bigint,date,text,jsonb,text,text,text)','EXECUTE')
 AND NOT has_function_privilege('anon','public.cancel_expense(uuid,uuid,integer,text,text)','EXECUTE'),'S16 versioned expense RPCs deny anon');
SELECT ok(NOT has_function_privilege('anon','public.request_settlement(uuid,uuid,bigint,text,text)','EXECUTE')
 AND has_function_privilege('authenticated','public.request_settlement(uuid,uuid,bigint,text,text)','EXECUTE'),'S17 settlement request RPC requires authenticated role');
SELECT ok(NOT has_function_privilege('anon','public.cancel_settlement(uuid,uuid,text,text)','EXECUTE')
 AND has_function_privilege('authenticated','public.cancel_settlement(uuid,uuid,text,text)','EXECUTE'),'S18 settlement cancellation RPC requires authenticated role');
SELECT ok(NOT has_function_privilege('anon','public.confirm_settlement(uuid,uuid,text)','EXECUTE')
 AND NOT has_function_privilege('anon','public.reject_settlement(uuid,uuid,text,text)','EXECUTE')
 AND has_function_privilege('authenticated','public.confirm_settlement(uuid,uuid,text)','EXECUTE')
 AND has_function_privilege('authenticated','public.reject_settlement(uuid,uuid,text,text)','EXECUTE'),'S19 settlement state RPCs require authenticated role');
SELECT ok(NOT has_function_privilege('anon','public.request_settlement_correction(uuid,uuid,text,text)','EXECUTE')
 AND NOT has_function_privilege('anon','public.approve_settlement_correction(uuid,uuid,text)','EXECUTE')
 AND has_function_privilege('authenticated','public.request_settlement_correction(uuid,uuid,text,text)','EXECUTE')
 AND has_function_privilege('authenticated','public.approve_settlement_correction(uuid,uuid,text)','EXECUTE'),'S20 correction approval RPCs require authenticated role');
SELECT ok(NOT has_table_privilege('authenticated','public.correction_approvals','INSERT')
 AND NOT has_table_privilege('authenticated','public.settlement_reversals','INSERT'),'S21 duplicate correction writes denied');
SELECT ok(NOT has_table_privilege('authenticated','public.idempotency_keys','SELECT')
 AND NOT has_table_privilege('authenticated','public.idempotency_keys','INSERT'),'S22 idempotency responses and writes private');
SELECT is(pg_temp.probe(2,'authenticated','SELECT count(*)::text FROM public.idempotency_keys'),'42501','S23 departed user cannot replay stored response');
SELECT ok(NOT has_table_privilege('authenticated','public.expense_revisions','UPDATE')
 AND NOT has_table_privilege('authenticated','public.expense_splits','DELETE')
 AND NOT has_table_privilege('authenticated','public.audit_logs','UPDATE'),'S24 append-only records cannot be changed');
SELECT ok(NOT has_table_privilege('authenticated','public.report_periods','UPDATE')
 AND NOT has_table_privilege('authenticated','public.expense_period_postings','INSERT'),'S25 period writes remain server-only');
SELECT ok(NOT EXISTS (SELECT 1 FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
 WHERE n.nspname='unisplit_security' AND p.prosecdef AND
 (NOT coalesce(p.proconfig @> ARRAY['search_path=""'],false)
 OR has_function_privilege('anon',p.oid,'EXECUTE')
 OR has_function_privilege('public',p.oid,'EXECUTE') OR p.proowner <> 'postgres'::regrole)) AND (SELECT count(*)=8 FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='unisplit_security' AND p.prosecdef),'S26 definer helpers have fixed search path and no public execution');
SELECT is(pg_temp.probe(4,'authenticated','SELECT count(*)::text FROM public.expense_splits'),'2','S27 active member can read own house splits');
SELECT is(pg_temp.probe(3,'authenticated','SELECT count(*)::text FROM public.expense_revisions'),'1','S28 foreign house revisions remain invisible');
SELECT * FROM finish();
ROLLBACK;
