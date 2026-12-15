Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$container = "supabase_db_unisplit"
$testDb = "unisplit_acl_neg_test"
$migrationPath = Join-Path $PSScriptRoot "..\migrations\20261215000001_harden_public_default_privileges.sql"
$migrationSql = Get-Content -Path $migrationPath -Raw

function Invoke-Psql {
    param(
        [string]$Database,
        [string]$Sql
    )
    $prev = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $out = $Sql | docker exec -i $container psql -U postgres -d $Database -v ON_ERROR_STOP=1 -t -A 2>&1
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prev
    }
    return [pscustomobject]@{ ExitCode = $code; Output = ($out -join "`n") }
}

function Assert-Denied {
    param(
        [string]$Label,
        [string]$Role,
        [string]$Sql
    )
    $fullSql = "SET ROLE $Role; $Sql"
    $res = Invoke-Psql -Database $testDb -Sql $fullSql
    if ($res.ExitCode -eq 0 -or $res.Output -notmatch "permission denied") {
        throw "FAIL [$Label]: expected 'permission denied', got exit=$($res.ExitCode), output=$($res.Output)"
    }
    Write-Output "PASS [$Label]: denied as expected."
}

try {
    # 1. Create clean isolated test database
    $null = Invoke-Psql -Database "postgres" -Sql "DROP DATABASE IF EXISTS $testDb;"
    $r = Invoke-Psql -Database "postgres" -Sql "CREATE DATABASE $testDb;"
    if ($r.ExitCode -ne 0) { throw "Failed to create isolated test DB: $($r.Output)" }

    # 2. Apply exact hardening migration in isolated DB
    $r = Invoke-Psql -Database $testDb -Sql $migrationSql
    if ($r.ExitCode -ne 0) { throw "Failed to apply hardening SQL: $($r.Output)" }

    # 3. Create synthetic table, sequence, and function as `postgres` (after hardening)
    $setupSql = @"
CREATE TABLE public._acl_probe_table (id bigint PRIMARY KEY, note text);
INSERT INTO public._acl_probe_table VALUES (1, 'seed');
CREATE SEQUENCE public._acl_probe_seq;
CREATE FUNCTION public._acl_probe_fn() RETURNS integer LANGUAGE sql AS 'SELECT 42';
"@
    $r = Invoke-Psql -Database $testDb -Sql $setupSql
    if ($r.ExitCode -ne 0) { throw "Failed to create probe objects: $($r.Output)" }

    # 4. Negative privilege assertions for both `anon` and `authenticated`
    foreach ($role in @("anon", "authenticated")) {
        Assert-Denied -Label "$role SELECT table" -Role $role -Sql "SELECT * FROM public._acl_probe_table;"
        Assert-Denied -Label "$role INSERT table" -Role $role -Sql "INSERT INTO public._acl_probe_table VALUES (2, 'x');"
        Assert-Denied -Label "$role UPDATE table" -Role $role -Sql "UPDATE public._acl_probe_table SET note = 'y';"
        Assert-Denied -Label "$role DELETE table" -Role $role -Sql "DELETE FROM public._acl_probe_table;"
        Assert-Denied -Label "$role TRUNCATE table" -Role $role -Sql "TRUNCATE TABLE public._acl_probe_table;"
        Assert-Denied -Label "$role USAGE sequence" -Role $role -Sql "SELECT nextval('public._acl_probe_seq');"
        Assert-Denied -Label "$role SELECT sequence" -Role $role -Sql "SELECT last_value FROM public._acl_probe_seq;"
        Assert-Denied -Label "$role EXECUTE function" -Role $role -Sql "SELECT public._acl_probe_fn();"
    }

    Write-Output "ALL 16 ISOLATED-DB NEGATIVE PRIVILEGE TESTS PASSED."
} finally {
    $null = Invoke-Psql -Database "postgres" -Sql "DROP DATABASE IF EXISTS $testDb;"
}
