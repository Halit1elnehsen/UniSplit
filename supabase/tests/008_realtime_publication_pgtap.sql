BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;
SET LOCAL search_path = public, extensions;
SELECT plan(8);

-- 1. Publication exists
SELECT ok(
    EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime'),
    'supabase_realtime publication exists'
);

-- 2-6. All five household realtime tables are published
SELECT ok(
    EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = 'household_members'
    ),
    'household_members is published to supabase_realtime'
);

SELECT ok(
    EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = 'expenses'
    ),
    'expenses is published to supabase_realtime'
);

SELECT ok(
    EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = 'expense_revisions'
    ),
    'expense_revisions is published to supabase_realtime'
);

SELECT ok(
    EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = 'settlements'
    ),
    'settlements is published to supabase_realtime'
);

SELECT ok(
    EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = 'settlement_reversals'
    ),
    'settlement_reversals is published to supabase_realtime'
);

-- 7. Sensitive tables are excluded from supabase_realtime
SELECT ok(
    NOT EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime'
          AND schemaname = 'public'
          AND tablename IN ('invitations', 'audit_logs', 'idempotency_keys', 'profiles')
    ),
    'sensitive tables are excluded from supabase_realtime'
);

-- 8. All five published tables enforce RLS
SELECT ok(
    (
        SELECT count(*)::int = 5
        FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public'
          AND c.relname IN (
              'household_members',
              'expenses',
              'expense_revisions',
              'settlements',
              'settlement_reversals'
          )
          AND c.relrowsecurity = true
    ),
    'all five published realtime tables have RLS enabled'
);

SELECT * FROM finish();
ROLLBACK;
