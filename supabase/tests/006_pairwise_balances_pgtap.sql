BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;
SET LOCAL search_path = public, extensions;
SELECT plan(29);

INSERT INTO auth.users(id,email,raw_user_meta_data,is_anonymous)
SELECT md5('t07-user-'||n)::uuid, 't07-'||n||'@example.invalid', '{}', false
FROM generate_series(1,5) n;
INSERT INTO public.households(id,name,created_by) VALUES
 (md5('t07-house')::uuid,'T07',md5('t07-user-1')::uuid),
 (md5('t07-other')::uuid,'Other',md5('t07-user-4')::uuid);
INSERT INTO public.household_members(id,household_id,user_id,role,joined_at,left_at)
SELECT md5('t07-member-'||n)::uuid, md5('t07-house')::uuid, md5('t07-user-'||n)::uuid,
       CASE WHEN n=1 THEN 'owner' ELSE 'member' END, '2025-01-01',
       CASE WHEN n=5 THEN '2025-06-01'::timestamptz END
FROM generate_series(1,3) n;
INSERT INTO public.household_members(id,household_id,user_id,role,joined_at,left_at) VALUES
 (md5('t07-member-4')::uuid,md5('t07-other')::uuid,md5('t07-user-4')::uuid,'owner','2025-01-01',NULL),
 (md5('t07-member-5')::uuid,md5('t07-house')::uuid,md5('t07-user-5')::uuid,'member','2025-01-01','2025-06-01');

-- Trusted synthetic expense revisions and their immutable posting periods.
CREATE FUNCTION pg_temp.add_expense(p_n integer,p_payer integer,p_splits jsonb,p_amount bigint,p_month integer)
RETURNS void LANGUAGE plpgsql AS $$
DECLARE h uuid:=md5('t07-house')::uuid; e uuid:=md5('t07-exp-'||p_n)::uuid;
 r uuid:=md5('t07-rev-'||p_n)::uuid; period uuid; item jsonb;
BEGIN
 INSERT INTO public.report_periods(household_id,period_year,period_month,status)
 VALUES(h,2025,p_month,'open') ON CONFLICT DO NOTHING;
 SELECT id INTO period FROM public.report_periods WHERE household_id=h AND period_year=2025 AND period_month=p_month;
 INSERT INTO public.expenses(id,household_id,created_by_member_id) VALUES(e,h,md5('t07-member-1')::uuid);
 INSERT INTO public.expense_revisions(id,household_id,expense_id,version,payer_member_id,amount_minor,
 category_id,expense_date,changed_by_member_id,status)
 VALUES(r,h,e,1,md5('t07-member-'||p_payer)::uuid,p_amount,
 (SELECT id FROM public.categories WHERE code='other'),make_date(2025,p_month,1),md5('t07-member-1')::uuid,'active');
 UPDATE public.expenses SET current_revision_id=r WHERE id=e;
 FOR item IN SELECT value FROM jsonb_array_elements(p_splits) LOOP
  INSERT INTO public.expense_splits(household_id,revision_id,member_id,amount_minor)
  VALUES(h,r,md5('t07-member-'||(item->>0))::uuid,(item->>1)::bigint);
 END LOOP;
 INSERT INTO public.expense_period_postings(household_id,period_id,expense_id,revision_id,posting_type,delta_amount_minor)
 VALUES(h,period,e,r,'initial',p_amount);
END; $$;
SELECT pg_temp.add_expense(1,1,'[[2,10000]]',10000,1);
SELECT pg_temp.add_expense(2,2,'[[1,6000]]',6000,2);
SELECT pg_temp.add_expense(3,2,'[[3,4000]]',4000,2);
SELECT pg_temp.add_expense(4,1,'[[1,1],[3,0]]',1,2);

SELECT is((SELECT count(*)::integer FROM unisplit_security.pairwise_balances(md5('t07-house')::uuid)),
 2,'two nonzero pairs; self and zero shares excluded');
SELECT is((SELECT signed_minor FROM unisplit_security.directed_balance(md5('t07-house')::uuid,
 md5('t07-member-2')::uuid,md5('t07-member-1')::uuid)),4000::bigint,'reciprocal debts net');
SELECT is((SELECT signed_minor FROM unisplit_security.directed_balance(md5('t07-house')::uuid,
 md5('t07-member-1')::uuid,md5('t07-member-2')::uuid)),-4000::bigint,'antisymmetric direction');
SELECT is((SELECT sum(net_receivable_minor)::bigint FROM unisplit_security.member_balances(md5('t07-house')::uuid)),
 0::bigint,'net balances sum to zero');
SELECT is((SELECT net_receivable_minor FROM unisplit_security.member_balances(md5('t07-house')::uuid)
 WHERE member_id=md5('t07-member-2')::uuid),0::bigint,'middle member has zero net');
SELECT is((SELECT can_leave FROM unisplit_security.member_departure_check(md5('t07-house')::uuid,md5('t07-member-2')::uuid)),
 false,'zero net cannot leave with nonzero pairs');
SELECT is((SELECT opening_minor FROM unisplit_security.period_pairwise_balances(md5('t07-house')::uuid,'2025-02-01')
 WHERE low_member_id=least(md5('t07-member-1')::uuid,md5('t07-member-2')::uuid)
 AND high_member_id=greatest(md5('t07-member-1')::uuid,md5('t07-member-2')::uuid)),
 CASE WHEN md5('t07-member-2')::uuid < md5('t07-member-1')::uuid THEN 10000 ELSE -10000 END::bigint,
 'January balance carries into February');

INSERT INTO public.settlements(household_id,payer_member_id,receiver_member_id,amount_minor,status,created_at,resolved_at,resolved_by_member_id)
VALUES(md5('t07-house')::uuid,md5('t07-member-2')::uuid,md5('t07-member-1')::uuid,1500,'confirmed',
 '2025-02-10','2025-02-11',md5('t07-member-1')::uuid),
 (md5('t07-house')::uuid,md5('t07-member-2')::uuid,md5('t07-member-1')::uuid,1000,'pending',
 '2025-02-12',NULL,NULL);
SELECT is((SELECT signed_minor FROM unisplit_security.directed_balance(md5('t07-house')::uuid,
 md5('t07-member-2')::uuid,md5('t07-member-1')::uuid)),2500::bigint,'confirmed reduces, pending does not');
SELECT is((SELECT available_minor FROM unisplit_security.payment_capacity(md5('t07-house')::uuid,
 md5('t07-member-2')::uuid,md5('t07-member-1')::uuid)),1500::bigint,'pending reserves capacity');
SELECT is((SELECT can_leave FROM unisplit_security.member_departure_check(md5('t07-house')::uuid,md5('t07-member-2')::uuid)),
 false,'pending and debt prevent departure');

CREATE FUNCTION pg_temp.call_as(p_n integer,p_sql text,p_anon boolean DEFAULT false) RETURNS jsonb
LANGUAGE plpgsql AS $$
DECLARE result jsonb; previous text:=current_user;
BEGIN
 PERFORM set_config('request.jwt.claim.sub',md5('t07-user-'||p_n)::uuid::text,true);
 PERFORM set_config('request.jwt.claims',jsonb_build_object('sub',md5('t07-user-'||p_n)::uuid,'is_anonymous',p_anon)::text,true);
 PERFORM set_config('role','authenticated',true);
 EXECUTE p_sql INTO result;
 PERFORM set_config('role',previous,true);
 RETURN result;
END; $$;
SELECT is(pg_temp.call_as(1,format('SELECT public.get_household_balances(%L::uuid)',md5('t07-house')::uuid),true)->>'code',
 'AUTH_REQUIRED','anonymous authenticated session rejected');
SELECT is(pg_temp.call_as(4,format('SELECT public.get_household_balances(%L::uuid)',md5('t07-house')::uuid))->>'code',
 'FORBIDDEN','foreign household denied');
SELECT is(pg_temp.call_as(5,format('SELECT public.get_household_balances(%L::uuid)',md5('t07-house')::uuid))->>'code',
 'FORBIDDEN','departed member denied live balances');
SELECT is(pg_temp.call_as(1,format('SELECT public.get_household_balances(%L::uuid)',md5('t07-house')::uuid))->>'ok',
 'true','active member can read balances');
SELECT ok(NOT has_function_privilege('authenticated','unisplit_security.pairwise_balances(uuid)','EXECUTE')
 AND NOT has_function_privilege('anon','public.get_household_balances(uuid)','EXECUTE')
 AND NOT has_table_privilege('authenticated','public.settlements','INSERT,UPDATE,DELETE'),
 'helper and financial writes remain closed');
SELECT is(pg_temp.call_as(1,format('SELECT public.get_household_period_balances(%L::uuid,2025,2)',md5('t07-house')::uuid))->>'ok',
 'true','authorized period carry read');

INSERT INTO public.settlement_corrections(id,household_id,original_settlement_id,reason,created_by_member_id)
SELECT md5('t07-correction')::uuid,household_id,id,'Synthetic correction',payer_member_id
FROM public.settlements WHERE household_id=md5('t07-house')::uuid AND status='confirmed';
INSERT INTO public.correction_approvals(correction_id,household_id,member_id)
SELECT md5('t07-correction')::uuid,md5('t07-house')::uuid,md5('t07-member-'||n)::uuid FROM generate_series(1,2) n;
INSERT INTO public.settlement_reversals(household_id,correction_id,original_settlement_id,amount_minor,created_at)
SELECT household_id,md5('t07-correction')::uuid,id,500,'2025-02-20'
FROM public.settlements WHERE household_id=md5('t07-house')::uuid AND status='confirmed';
SELECT is((SELECT signed_minor FROM unisplit_security.directed_balance(md5('t07-house')::uuid,
 md5('t07-member-2')::uuid,md5('t07-member-1')::uuid)),3000::bigint,'reversal restores debt once');
SELECT is((SELECT CASE WHEN low_member_id=md5('t07-member-2')::uuid THEN closing_minor ELSE -closing_minor END
 FROM unisplit_security.period_pairwise_balances(md5('t07-house')::uuid,'2025-02-01')
 WHERE low_member_id=least(md5('t07-member-1')::uuid,md5('t07-member-2')::uuid)
 AND high_member_id=greatest(md5('t07-member-1')::uuid,md5('t07-member-2')::uuid)),
 3000::bigint,'February closing includes reversal and carry');

UPDATE public.report_periods SET status='closed',closed_at=now()
WHERE household_id=md5('t07-house')::uuid AND period_year=2025 AND period_month=1;
INSERT INTO public.report_periods(household_id,period_year,period_month,status)
VALUES(md5('t07-house')::uuid,2025,3,'open');
INSERT INTO public.expense_revisions(id,household_id,expense_id,version,payer_member_id,amount_minor,
 category_id,expense_date,changed_by_member_id,status)
VALUES(md5('t07-rev-adjust')::uuid,md5('t07-house')::uuid,md5('t07-exp-1')::uuid,2,
 md5('t07-member-1')::uuid,10000,(SELECT id FROM public.categories WHERE code='other'),'2025-01-01',
 md5('t07-member-1')::uuid,'active');
INSERT INTO public.expense_splits(household_id,revision_id,member_id,amount_minor)
VALUES(md5('t07-house')::uuid,md5('t07-rev-adjust')::uuid,md5('t07-member-3')::uuid,10000);
UPDATE public.expenses SET current_revision_id=md5('t07-rev-adjust')::uuid WHERE id=md5('t07-exp-1')::uuid;
INSERT INTO public.expense_period_postings(household_id,period_id,expense_id,revision_id,previous_revision_id,posting_type,delta_amount_minor)
SELECT household_id,id,md5('t07-exp-1')::uuid,md5('t07-rev-adjust')::uuid,md5('t07-rev-1')::uuid,'adjustment',0
FROM public.report_periods WHERE household_id=md5('t07-house')::uuid AND period_year=2025 AND period_month=3;
SELECT is((SELECT CASE WHEN low_member_id=md5('t07-member-2')::uuid THEN closing_minor ELSE -closing_minor END
 FROM unisplit_security.period_pairwise_balances(md5('t07-house')::uuid,'2025-01-01')
 WHERE low_member_id=least(md5('t07-member-1')::uuid,md5('t07-member-2')::uuid)
 AND high_member_id=greatest(md5('t07-member-1')::uuid,md5('t07-member-2')::uuid)),
 10000::bigint,'closed January stays unchanged after later adjustment');
SELECT is((SELECT signed_minor FROM unisplit_security.directed_balance(md5('t07-house')::uuid,
 md5('t07-member-2')::uuid,md5('t07-member-1')::uuid)),-7000::bigint,'current revision replaces original effect');
SELECT is((SELECT CASE WHEN low_member_id=md5('t07-member-3')::uuid THEN movement_minor ELSE -movement_minor END
 FROM unisplit_security.period_pairwise_balances(md5('t07-house')::uuid,'2025-03-01')
 WHERE low_member_id=least(md5('t07-member-1')::uuid,md5('t07-member-3')::uuid)
 AND high_member_id=greatest(md5('t07-member-1')::uuid,md5('t07-member-3')::uuid)),
 10000::bigint,'zero total delta still posts changed pair in March');
SELECT is(pg_temp.call_as(4,format('SELECT public.get_household_period_balances(%L::uuid,2025,2)',md5('t07-house')::uuid))->>'code',
 'FORBIDDEN','period read rejects other household');
SELECT is(pg_temp.call_as(1,format('SELECT public.get_household_period_balances(%L::uuid,2025,13)',md5('t07-house')::uuid))->>'code',
 'INVALID_INPUT','invalid period rejected');
INSERT INTO public.settlements(household_id,payer_member_id,receiver_member_id,amount_minor,status,created_at,resolved_at,resolved_by_member_id)
VALUES(md5('t07-house')::uuid,md5('t07-member-2')::uuid,md5('t07-member-1')::uuid,
 9223372036854775807,'confirmed','2025-02-10','2025-02-11',md5('t07-member-1')::uuid);
SELECT throws_ok($$SELECT * FROM unisplit_security.pairwise_balances(md5('t07-house')::uuid)$$,
 '22003',NULL,'aggregate overflow is rejected');
SELECT ok(NOT has_function_privilege('authenticated','unisplit_security.payment_capacity(uuid,uuid,uuid)','EXECUTE')
 AND NOT has_function_privilege('authenticated','unisplit_security.member_departure_check(uuid,uuid)','EXECUTE'),
 'financial gates remain private');
SELECT is((SELECT can_leave FROM unisplit_security.member_departure_check(md5('t07-other')::uuid,md5('t07-member-4')::uuid)),
 false,'owner must transfer ownership before leaving');
SELECT is((SELECT can_leave FROM unisplit_security.member_departure_check(md5('t07-house')::uuid,md5('t07-member-5')::uuid)),
 false,'departed member cannot leave again');
INSERT INTO public.household_members(id,household_id,user_id,role)
VALUES(md5('t07-clean-member')::uuid,md5('t07-other')::uuid,md5('t07-user-5')::uuid,'member');
SELECT is((SELECT can_leave FROM unisplit_security.member_departure_check(md5('t07-other')::uuid,md5('t07-clean-member')::uuid)),
 true,'debt-free non-owner is eligible');
INSERT INTO public.settlements(household_id,payer_member_id,receiver_member_id,amount_minor,status)
VALUES(md5('t07-other')::uuid,md5('t07-clean-member')::uuid,md5('t07-member-4')::uuid,1,'pending');
SELECT is((SELECT can_leave FROM unisplit_security.member_departure_check(md5('t07-other')::uuid,md5('t07-clean-member')::uuid)),
 false,'pending payment alone prevents departure');
SELECT * FROM finish();
ROLLBACK;
