-- T11-REALTIME-REFRESH: Enable Supabase Realtime publication for the five
-- RLS-protected household tables that drive live membership, expense, debt,
-- and settlement updates. Sensitive tables (invitations, audit_logs,
-- idempotency_keys, profiles) are intentionally excluded.

DO $$
DECLARE
    v_table text;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
        CREATE PUBLICATION supabase_realtime;
    END IF;

    FOREACH v_table IN ARRAY ARRAY[
        'household_members',
        'expenses',
        'expense_revisions',
        'settlements',
        'settlement_reversals'
    ] LOOP
        IF NOT EXISTS (
            SELECT 1
            FROM pg_publication_tables
            WHERE pubname = 'supabase_realtime'
              AND schemaname = 'public'
              AND tablename = v_table
        ) THEN
            EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', v_table);
        END IF;
    END LOOP;
END $$;
