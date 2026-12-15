Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$mig1 = Get-Content -Path (Join-Path $repoRoot "supabase\migrations\20261215000001_harden_public_default_privileges.sql") -Raw
$mig2 = Get-Content -Path (Join-Path $repoRoot "supabase\migrations\20261215000002_create_core_schema.sql") -Raw

$c = "unisplit_isolated_pg_t02_conc_" + ([guid]::NewGuid().ToString("N").Substring(0, 8))
$img = (docker inspect supabase_db_unisplit --format '{{.Config.Image}}').Trim()

function Run-Psql {
    param([string]$Container, [string]$Sql)
    $prev = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $out = $Sql | docker exec -i $Container psql -U postgres -d postgres -v ON_ERROR_STOP=1 -t -A 2>&1
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prev
    }
    return [pscustomobject]@{ ExitCode = $code; Output = ($out -join "`n") }
}

try {
    docker run -d --name $c --network none --label unisplit.isolated_test=true -e POSTGRES_PASSWORD=postgres $img | Out-Null
    Start-Sleep -Seconds 5
    for ($i = 0; $i -lt 30; $i++) {
        $r = Run-Psql -Container $c -Sql "SELECT 1;"
        if ($r.ExitCode -eq 0) { break }
        Start-Sleep -Milliseconds 500
    }

    # Bootstrap minimal synthetic auth.users + roles as supabase_admin in isolated container
    $bootstrap = @'
CREATE SCHEMA IF NOT EXISTS auth;
CREATE TABLE IF NOT EXISTS auth.users (id uuid PRIMARY KEY);
GRANT USAGE ON SCHEMA auth TO postgres;
GRANT SELECT, INSERT, REFERENCES ON auth.users TO postgres;
DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'anon') THEN CREATE ROLE anon NOLOGIN; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'authenticated') THEN CREATE ROLE authenticated NOLOGIN; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'service_role') THEN CREATE ROLE service_role NOLOGIN; END IF;
END $$;
'@
    $prev = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    $bOut = $bootstrap | docker exec -i $c psql -U supabase_admin -d postgres -v ON_ERROR_STOP=1 -t -A 2>&1
    $bCode = $LASTEXITCODE
    $ErrorActionPreference = $prev
    if ($bCode -ne 0) { throw "Bootstrap failed: $($bOut -join "`n")" }
    $r = Run-Psql -Container $c -Sql $mig1
    if ($r.ExitCode -ne 0) { throw "Mig1 failed: $($r.Output)" }
    $r = Run-Psql -Container $c -Sql $mig2
    if ($r.ExitCode -ne 0) { throw "Mig2 failed: $($r.Output)" }

    # Seed 19 active members, 1 expense + rev, 1 open period, 1 confirmed settlement with 2 dual-approved corrections
    $seed = @'
DO $$
DECLARE
    v_i int;
    v_uid uuid;
    v_cat uuid;
BEGIN
    FOR v_i IN 1..22 LOOP
        v_uid := ('00000000-0000-4000-8000-' || lpad(v_i::text, 12, '0'))::uuid;
        INSERT INTO auth.users (id) VALUES (v_uid);
        INSERT INTO public.profiles (id, display_name, language) VALUES (v_uid, 'U' || v_i, 'tr');
    END LOOP;

    INSERT INTO public.households (id, name, created_by)
    VALUES ('10000000-0000-4000-8000-000000000001', 'Race House', '00000000-0000-4000-8000-000000000001');

    INSERT INTO public.household_members (id, household_id, user_id, role)
    VALUES ('20000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000001', 'owner');

    FOR v_i IN 2..19 LOOP
        INSERT INTO public.household_members (id, household_id, user_id, role)
        VALUES (('20000000-0000-4000-8000-' || lpad(v_i::text, 12, '0'))::uuid,
                '10000000-0000-4000-8000-000000000001',
                ('00000000-0000-4000-8000-' || lpad(v_i::text, 12, '0'))::uuid,
                'member');
    END LOOP;

    SELECT id INTO v_cat FROM public.categories WHERE code = 'groceries';
    INSERT INTO public.expenses (id, household_id, created_by_member_id, current_revision_id)
    VALUES ('30000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001',
            '20000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000001');
    INSERT INTO public.expense_revisions (id, household_id, expense_id, version, payer_member_id, amount_minor, category_id, expense_date, changed_by_member_id, status)
    VALUES ('40000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001',
            '30000000-0000-4000-8000-000000000001', 1, '20000000-0000-4000-8000-000000000001',
            1000, v_cat, DATE '2026-12-15', '20000000-0000-4000-8000-000000000001', 'active');
    INSERT INTO public.expense_splits (household_id, revision_id, member_id, amount_minor)
    VALUES ('10000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000001',
            '20000000-0000-4000-8000-000000000002', 1000);

    INSERT INTO public.report_periods (id, household_id, period_year, period_month, status)
    VALUES ('70000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001', 2026, 12, 'open');

    INSERT INTO public.settlements (id, household_id, payer_member_id, receiver_member_id, amount_minor, status)
    VALUES ('50000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001',
            '20000000-0000-4000-8000-000000000002', '20000000-0000-4000-8000-000000000001', 500, 'pending');
    UPDATE public.settlements
       SET status = 'confirmed', resolved_at = now(), resolved_by_member_id = '20000000-0000-4000-8000-000000000001'
     WHERE id = '50000000-0000-4000-8000-000000000001';

    INSERT INTO public.settlement_corrections (id, household_id, original_settlement_id, reason, created_by_member_id) VALUES
        ('60000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001', '50000000-0000-4000-8000-000000000001', 'Race 1', '20000000-0000-4000-8000-000000000002'),
        ('60000000-0000-4000-8000-000000000002', '10000000-0000-4000-8000-000000000001', '50000000-0000-4000-8000-000000000001', 'Race 2', '20000000-0000-4000-8000-000000000002');
    INSERT INTO public.correction_approvals (correction_id, household_id, member_id) VALUES
        ('60000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000001'),
        ('60000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000002'),
        ('60000000-0000-4000-8000-000000000002', '10000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000001'),
        ('60000000-0000-4000-8000-000000000002', '10000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000002');
END $$;
'@
    $r = Run-Psql -Container $c -Sql $seed
    if ($r.ExitCode -ne 0) { throw "Seed failed: $($r.Output)" }

    # 1. REPEATABLE READ 20-member concurrency race
    $sqlA = @"
BEGIN ISOLATION LEVEL REPEATABLE READ;
SELECT 1;
INSERT INTO public.household_members (household_id, user_id, role)
VALUES ('10000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000020', 'member');
SELECT pg_sleep(1.5);
COMMIT;
"@
    $sqlB = @"
BEGIN ISOLATION LEVEL REPEATABLE READ;
SELECT 1;
SELECT pg_sleep(0.4);
INSERT INTO public.household_members (household_id, user_id, role)
VALUES ('10000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000021', 'member');
COMMIT;
"@
    $j1 = Start-Job -ScriptBlock { param($cn,$s) $s | docker exec -i $cn psql -U postgres -d postgres -v ON_ERROR_STOP=1 2>&1; exit $LASTEXITCODE } -ArgumentList $c, $sqlA
    $j2 = Start-Job -ScriptBlock { param($cn,$s) $s | docker exec -i $cn psql -U postgres -d postgres -v ON_ERROR_STOP=1 2>&1; exit $LASTEXITCODE } -ArgumentList $c, $sqlB
    Wait-Job $j1, $j2 | Out-Null
    $cnt = (Run-Psql -Container $c -Sql "SELECT COUNT(*) FROM public.household_members WHERE household_id='10000000-0000-4000-8000-000000000001' AND left_at IS NULL;").Output.Trim()
    Remove-Job $j1, $j2
    if ($cnt -ne "20") { throw "FAIL [REPEATABLE READ 20-member race]: expected 20 active members, got $cnt" }
    Write-Output "PASS [REPEATABLE READ 20-member race]: active_members=$cnt (max 20 enforced)"

    # 2. REPEATABLE READ period close vs posting race
    $sqlClose = @"
BEGIN ISOLATION LEVEL REPEATABLE READ;
SELECT 1;
UPDATE public.report_periods SET status = 'closed', closed_at = now()
 WHERE id = '70000000-0000-4000-8000-000000000001';
SELECT pg_sleep(1.5);
COMMIT;
"@
    $sqlPost = @"
BEGIN ISOLATION LEVEL REPEATABLE READ;
SELECT 1;
SELECT pg_sleep(0.4);
INSERT INTO public.expense_period_postings (household_id, period_id, expense_id, revision_id, posting_type, delta_amount_minor)
VALUES ('10000000-0000-4000-8000-000000000001', '70000000-0000-4000-8000-000000000001',
        '30000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000001', 'initial', 1000);
COMMIT;
"@
    $j1 = Start-Job -ScriptBlock { param($cn,$s) $s | docker exec -i $cn psql -U postgres -d postgres -v ON_ERROR_STOP=1 2>&1; exit $LASTEXITCODE } -ArgumentList $c, $sqlClose
    $j2 = Start-Job -ScriptBlock { param($cn,$s) $s | docker exec -i $cn psql -U postgres -d postgres -v ON_ERROR_STOP=1 2>&1; exit $LASTEXITCODE } -ArgumentList $c, $sqlPost
    Wait-Job $j1, $j2 | Out-Null
    $pStatus = (Run-Psql -Container $c -Sql "SELECT status FROM public.report_periods WHERE id='70000000-0000-4000-8000-000000000001';").Output.Trim()
    $pPosts = (Run-Psql -Container $c -Sql "SELECT COUNT(*) FROM public.expense_period_postings WHERE period_id='70000000-0000-4000-8000-000000000001';").Output.Trim()
    Remove-Job $j1, $j2
    if ($pStatus -eq "closed" -and $pPosts -ne "0") { throw "FAIL [Period close vs posting race]: posting succeeded into closed period (status=$pStatus, posts=$pPosts)" }
    Write-Output "PASS [REPEATABLE READ period close vs posting race]: status=$pStatus posts=$pPosts (no posting into closed period)"

    # 3. REPEATABLE READ concurrent duplicate reversal race
    $sqlRev1 = @"
BEGIN ISOLATION LEVEL REPEATABLE READ;
SELECT 1;
INSERT INTO public.settlement_reversals (household_id, correction_id, original_settlement_id, amount_minor)
VALUES ('10000000-0000-4000-8000-000000000001', '60000000-0000-4000-8000-000000000001',
        '50000000-0000-4000-8000-000000000001', 500);
SELECT pg_sleep(1.5);
COMMIT;
"@
    $sqlRev2 = @"
BEGIN ISOLATION LEVEL REPEATABLE READ;
SELECT 1;
SELECT pg_sleep(0.4);
INSERT INTO public.settlement_reversals (household_id, correction_id, original_settlement_id, amount_minor)
VALUES ('10000000-0000-4000-8000-000000000001', '60000000-0000-4000-8000-000000000002',
        '50000000-0000-4000-8000-000000000001', 500);
COMMIT;
"@
    $j1 = Start-Job -ScriptBlock { param($cn,$s) $s | docker exec -i $cn psql -U postgres -d postgres -v ON_ERROR_STOP=1 2>&1; exit $LASTEXITCODE } -ArgumentList $c, $sqlRev1
    $j2 = Start-Job -ScriptBlock { param($cn,$s) $s | docker exec -i $cn psql -U postgres -d postgres -v ON_ERROR_STOP=1 2>&1; exit $LASTEXITCODE } -ArgumentList $c, $sqlRev2
    Wait-Job $j1, $j2 | Out-Null
    $revSum = (Run-Psql -Container $c -Sql "SELECT COALESCE(SUM(amount_minor), 0) FROM public.settlement_reversals WHERE original_settlement_id='50000000-0000-4000-8000-000000000001';").Output.Trim()
    Remove-Job $j1, $j2
    if ($revSum -ne "500") { throw "FAIL [REPEATABLE READ duplicate reversal race]: expected total reversed 500, got $revSum" }
    Write-Output "PASS [REPEATABLE READ duplicate reversal race]: total_reversed=$revSum (capped at original settlement)"

    # 4. REPEATABLE READ concurrent branching adjustment posting race (prev=v1)
    $seedBranch = @'
DO $$
DECLARE v_cat uuid;
BEGIN
    SELECT id INTO v_cat FROM public.categories WHERE code = 'groceries';
    INSERT INTO public.report_periods (id, household_id, period_year, period_month, status)
    VALUES ('70000000-0000-4000-8000-000000000002', '10000000-0000-4000-8000-000000000001', 2027, 1, 'open');

    INSERT INTO public.expense_period_postings (household_id, period_id, expense_id, revision_id, posting_type, delta_amount_minor)
    VALUES ('10000000-0000-4000-8000-000000000001', '70000000-0000-4000-8000-000000000002',
            '30000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000001', 'initial', 1000);

    INSERT INTO public.expense_revisions (id, household_id, expense_id, version, payer_member_id, amount_minor, category_id, expense_date, reason, changed_by_member_id, status) VALUES
        ('40000000-0000-4000-8000-000000000002', '10000000-0000-4000-8000-000000000001', '30000000-0000-4000-8000-000000000001', 2, '20000000-0000-4000-8000-000000000001', 1200, v_cat, DATE '2026-12-15', 'v2', '20000000-0000-4000-8000-000000000001', 'active'),
        ('40000000-0000-4000-8000-000000000003', '10000000-0000-4000-8000-000000000001', '30000000-0000-4000-8000-000000000001', 3, '20000000-0000-4000-8000-000000000001', 1500, v_cat, DATE '2026-12-15', 'v3', '20000000-0000-4000-8000-000000000001', 'active');

    INSERT INTO public.expense_splits (household_id, revision_id, member_id, amount_minor) VALUES
        ('10000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000002', '20000000-0000-4000-8000-000000000002', 1200),
        ('10000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000003', '20000000-0000-4000-8000-000000000002', 1500);
END $$;
'@
    $r = Run-Psql -Container $c -Sql $seedBranch
    if ($r.ExitCode -ne 0) { throw "SeedBranch failed: $($r.Output)" }

    $sqlAdj1 = @"
BEGIN ISOLATION LEVEL REPEATABLE READ;
SELECT 1;
INSERT INTO public.expense_period_postings (household_id, period_id, expense_id, revision_id, previous_revision_id, posting_type, delta_amount_minor)
VALUES ('10000000-0000-4000-8000-000000000001', '70000000-0000-4000-8000-000000000002',
        '30000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000002',
        '40000000-0000-4000-8000-000000000001', 'adjustment', 200);
SELECT pg_sleep(1.5);
COMMIT;
"@
    $sqlAdj2 = @"
BEGIN ISOLATION LEVEL REPEATABLE READ;
SELECT 1;
SELECT pg_sleep(0.4);
INSERT INTO public.expense_period_postings (household_id, period_id, expense_id, revision_id, previous_revision_id, posting_type, delta_amount_minor)
VALUES ('10000000-0000-4000-8000-000000000001', '70000000-0000-4000-8000-000000000002',
        '30000000-0000-4000-8000-000000000001', '40000000-0000-4000-8000-000000000003',
        '40000000-0000-4000-8000-000000000001', 'adjustment', 500);
COMMIT;
"@
    $j1 = Start-Job -ScriptBlock { param($cn,$s) $s | docker exec -i $cn psql -U postgres -d postgres -v ON_ERROR_STOP=1 2>&1; exit $LASTEXITCODE } -ArgumentList $c, $sqlAdj1
    $j2 = Start-Job -ScriptBlock { param($cn,$s) $s | docker exec -i $cn psql -U postgres -d postgres -v ON_ERROR_STOP=1 2>&1; exit $LASTEXITCODE } -ArgumentList $c, $sqlAdj2
    Wait-Job $j1, $j2 | Out-Null
    $adjCount = (Run-Psql -Container $c -Sql "SELECT COUNT(*) FROM public.expense_period_postings WHERE expense_id='30000000-0000-4000-8000-000000000001' AND posting_type='adjustment';").Output.Trim()
    $postSum = (Run-Psql -Container $c -Sql "SELECT SUM(delta_amount_minor) FROM public.expense_period_postings WHERE expense_id='30000000-0000-4000-8000-000000000001';").Output.Trim()
    Remove-Job $j1, $j2
    if ($adjCount -ne "1" -or ($postSum -ne "1200" -and $postSum -ne "1500")) {
        throw "FAIL [REPEATABLE READ branching adjustment race]: expected 1 adjustment & sum 1200 or 1500, got adjCount=$adjCount sum=$postSum"
    }
    Write-Output "PASS [REPEATABLE READ branching adjustment race]: adjustments=$adjCount cumulative_sum=$postSum (no double-count)"

    Write-Output "ALL 4 T02 ISOLATED CONCURRENCY REGRESSION TESTS PASSED."
} finally {
    docker rm -f $c 2>$null | Out-Null
}
