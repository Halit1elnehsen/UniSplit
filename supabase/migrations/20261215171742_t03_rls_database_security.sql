-- T03: explicit read surface. All writes and future RPCs remain closed.
CREATE SCHEMA unisplit_security AUTHORIZATION postgres;
REVOKE ALL ON SCHEMA unisplit_security FROM PUBLIC, anon, authenticated;
GRANT USAGE ON SCHEMA unisplit_security TO authenticated;
REVOKE CREATE ON SCHEMA public FROM PUBLIC, anon, authenticated;

-- These helpers read membership without recursively invoking membership RLS.
-- They never accept an actor identity from the caller. Only auth.uid() is trusted.
CREATE FUNCTION unisplit_security.is_active_member(p_household uuid)
RETURNS boolean LANGUAGE sql STABLE SECURITY DEFINER SET search_path = ''
AS $$
 SELECT EXISTS (
  SELECT 1 FROM public.household_members m
  WHERE m.household_id=p_household AND m.user_id=auth.uid() AND m.left_at IS NULL
 )
$$;

CREATE FUNCTION unisplit_security.can_read_profile(p_user uuid)
RETURNS boolean LANGUAGE sql STABLE SECURITY DEFINER SET search_path = ''
AS $$
 SELECT auth.uid() IS NOT NULL AND (
  p_user=auth.uid() OR EXISTS (
   SELECT 1 FROM public.household_members mine
   JOIN public.household_members other ON other.household_id=mine.household_id
   WHERE mine.user_id=auth.uid() AND mine.left_at IS NULL
     AND other.user_id=p_user AND other.left_at IS NULL
  )
 )
$$;

CREATE FUNCTION unisplit_security.is_own_member(p_household uuid, p_member uuid)
RETURNS boolean LANGUAGE sql STABLE SECURITY DEFINER SET search_path = ''
AS $$
 SELECT EXISTS (
  SELECT 1 FROM public.household_members m
  WHERE m.household_id=p_household AND m.id=p_member AND m.user_id=auth.uid()
 )
$$;

CREATE FUNCTION unisplit_security.can_read_member_event(p_household uuid, p_member uuid, p_time timestamptz)
RETURNS boolean LANGUAGE sql STABLE SECURITY DEFINER SET search_path = ''
AS $$
 SELECT EXISTS (
  SELECT 1 FROM public.household_members m
  WHERE m.household_id=p_household AND m.id=p_member AND m.user_id=auth.uid()
    AND p_time >= m.joined_at AND (m.left_at IS NULL OR p_time < m.left_at)
 )
$$;

CREATE FUNCTION unisplit_security.can_read_revision(p_household uuid, p_revision uuid)
RETURNS boolean LANGUAGE sql STABLE SECURITY DEFINER SET search_path = ''
AS $$
 SELECT unisplit_security.is_active_member(p_household) OR EXISTS (
  SELECT 1 FROM public.expense_revisions r
  JOIN public.household_members m ON m.household_id=r.household_id
  WHERE r.household_id=p_household AND r.id=p_revision AND m.user_id=auth.uid()
    AND m.left_at IS NOT NULL AND r.created_at >= m.joined_at AND r.created_at < m.left_at
    AND (r.payer_member_id=m.id OR EXISTS (
     SELECT 1 FROM public.expense_splits s
     WHERE s.household_id=r.household_id AND s.revision_id=r.id AND s.member_id=m.id
    ))
 )
$$;

CREATE FUNCTION unisplit_security.can_read_settlement_event(
 p_household uuid, p_settlement uuid, p_time timestamptz)
RETURNS boolean LANGUAGE sql STABLE SECURITY DEFINER SET search_path = ''
AS $$
 SELECT unisplit_security.is_active_member(p_household) OR EXISTS (
  SELECT 1 FROM public.settlements s
  JOIN public.household_members m ON m.household_id=s.household_id
  WHERE s.household_id=p_household AND s.id=p_settlement AND m.user_id=auth.uid()
    AND m.left_at IS NOT NULL AND m.id IN (s.payer_member_id,s.receiver_member_id)
    AND s.created_at >= m.joined_at AND s.created_at < m.left_at
    AND (s.resolved_at IS NULL OR s.resolved_at < m.left_at)
    AND p_time >= m.joined_at AND p_time < m.left_at
 )
$$;

REVOKE ALL ON ALL FUNCTIONS IN SCHEMA unisplit_security FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION
 unisplit_security.is_active_member(uuid),
 unisplit_security.can_read_profile(uuid),
 unisplit_security.is_own_member(uuid,uuid),
 unisplit_security.can_read_member_event(uuid,uuid,timestamptz),
 unisplit_security.can_read_revision(uuid,uuid),
 unisplit_security.can_read_settlement_event(uuid,uuid,timestamptz)
TO authenticated;

-- The T02 migration enabled RLS and revoked all direct client permissions.
-- Repeat revocation so the intended surface remains explicit.
REVOKE ALL ON TABLE public.profiles, public.households, public.household_members,
 public.invitations, public.categories, public.category_translations, public.expenses,
 public.expense_revisions, public.expense_splits, public.settlements,
 public.settlement_corrections, public.correction_approvals, public.settlement_reversals,
 public.report_periods, public.expense_period_postings, public.audit_logs,
 public.idempotency_keys, public.notifications FROM PUBLIC, anon, authenticated;

GRANT SELECT (id, display_name) ON public.profiles TO authenticated;
GRANT SELECT (id, name, created_by, created_at, archived_at) ON public.households TO authenticated;
GRANT SELECT ON public.household_members, public.categories, public.category_translations TO authenticated;
GRANT SELECT (id, household_id, created_by_member_id, current_revision_id, created_at)
 ON public.expenses TO authenticated;
GRANT SELECT ON public.expense_revisions, public.expense_splits, public.settlements,
 public.settlement_corrections, public.correction_approvals, public.settlement_reversals,
 public.expense_period_postings, public.notifications TO authenticated;
GRANT SELECT (id, household_id, period_year, period_month, status, closed_at, created_at)
 ON public.report_periods TO authenticated;

CREATE POLICY profiles_read ON public.profiles FOR SELECT TO authenticated
 USING (unisplit_security.can_read_profile(id));
CREATE POLICY households_read ON public.households FOR SELECT TO authenticated
 USING (unisplit_security.is_active_member(id));
CREATE POLICY members_read ON public.household_members FOR SELECT TO authenticated
 USING (user_id=(SELECT auth.uid()) OR
  (left_at IS NULL AND unisplit_security.is_active_member(household_id)));
CREATE POLICY categories_read ON public.categories FOR SELECT TO authenticated
 USING ((SELECT auth.uid()) IS NOT NULL);
CREATE POLICY translations_read ON public.category_translations FOR SELECT TO authenticated
 USING ((SELECT auth.uid()) IS NOT NULL);
CREATE POLICY expenses_read ON public.expenses FOR SELECT TO authenticated
 USING (unisplit_security.is_active_member(household_id));
CREATE POLICY revisions_read ON public.expense_revisions FOR SELECT TO authenticated
 USING (unisplit_security.can_read_revision(household_id,id));
CREATE POLICY splits_read ON public.expense_splits FOR SELECT TO authenticated
 USING (unisplit_security.is_active_member(household_id) OR
  (unisplit_security.is_own_member(household_id,member_id)
   AND unisplit_security.can_read_revision(household_id,revision_id)));
CREATE POLICY settlements_read ON public.settlements FOR SELECT TO authenticated
 USING (unisplit_security.can_read_settlement_event(household_id,id,created_at));
CREATE POLICY corrections_read ON public.settlement_corrections FOR SELECT TO authenticated
 USING (unisplit_security.can_read_settlement_event(household_id,original_settlement_id,created_at));
CREATE POLICY approvals_read ON public.correction_approvals FOR SELECT TO authenticated
 USING (EXISTS (
  SELECT 1 FROM public.settlement_corrections c
  WHERE c.household_id=correction_approvals.household_id AND c.id=correction_approvals.correction_id
    AND unisplit_security.can_read_settlement_event(c.household_id,c.original_settlement_id,correction_approvals.approved_at)
 ));
CREATE POLICY reversals_read ON public.settlement_reversals FOR SELECT TO authenticated
 USING (unisplit_security.can_read_settlement_event(household_id,original_settlement_id,created_at));
CREATE POLICY periods_read ON public.report_periods FOR SELECT TO authenticated
 USING (unisplit_security.is_active_member(household_id));
CREATE POLICY postings_read ON public.expense_period_postings FOR SELECT TO authenticated
 USING (unisplit_security.is_active_member(household_id));
CREATE POLICY notifications_read ON public.notifications FOR SELECT TO authenticated
 USING (unisplit_security.can_read_member_event(household_id,recipient_member_id,created_at));

-- invitations, audit_logs and idempotency_keys have no client grants or policies.
-- No client INSERT, UPDATE, DELETE or TRUNCATE is granted on any application table.


-- Supabase anonymous sign-ins can also carry the authenticated role.
-- Require a non-anonymous JWT for every application read, even if that
-- sign-in method is enabled later. Missing legacy is_anonymous is treated as false.
DO $$
DECLARE v_table text;
BEGIN
 FOREACH v_table IN ARRAY ARRAY[
  'profiles','households','household_members','invitations','categories',
  'category_translations','expenses','expense_revisions','expense_splits',
  'settlements','settlement_corrections','correction_approvals','settlement_reversals',
  'report_periods','expense_period_postings','audit_logs','idempotency_keys','notifications'
 ] LOOP
  EXECUTE format(
   'CREATE POLICY permanent_session ON public.%I AS RESTRICTIVE FOR SELECT TO authenticated
    USING ((SELECT auth.uid()) IS NOT NULL AND
     coalesce((SELECT nullif(current_setting(''request.jwt.claims'', true), '''')::jsonb ->> ''is_anonymous''), ''false'') = ''false'')',
   v_table
  );
 END LOOP;
END $$;
