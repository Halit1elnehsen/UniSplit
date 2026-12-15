[CmdletBinding()]
param(
    [string]$ContainerName = "supabase_db_unisplit"
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$migrationPath = Join-Path $PSScriptRoot "..\migrations\20261215000001_harden_public_default_privileges.sql"
$migrationSql = Get-Content -Path $migrationPath -Raw

# Verify target is a local running Docker container using a Postgres image (never remote/production).
$inspectOut = docker inspect $ContainerName --format '{{.State.Running}}|{{.Config.Image}}' 2>&1
if ($LASTEXITCODE -ne 0) {
    throw "SAFETY ABORT: Local Docker container '$ContainerName' not found or Docker unavailable."
}
$parts = ($inspectOut -join "").Trim() -split '\|'
if ($parts.Count -lt 2 -or $parts[0] -ne "true" -or $parts[1] -notmatch "postgres") {
    throw "SAFETY ABORT: Container '$ContainerName' is not a running local PostgreSQL container ($inspectOut)."
}

# Generate a unique database name per run to guarantee zero collisions with existing or concurrent DBs.
$uniqueSuffix = (Get-Date -Format "yyyyMMddHHmmss") + "_" + $PID + "_" + ([guid]::NewGuid().ToString("N").Substring(0, 8))
$testDb = "unisplit_acl_neg_$uniqueSuffix"

function Invoke-Psql {
    param(
        [string]$Database,
        [string]$Sql
    )
    $prev = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $out = $Sql | docker exec -i $ContainerName psql -U postgres -d $Database -v ON_ERROR_STOP=1 -t -A 2>&1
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

$createdDb = $false
try {
    # 1. Fail safely if a database with this name already exists (never drop pre-existing DBs).
    $exists = Invoke-Psql -Database "postgres" -Sql "SELECT 1 FROM pg_database WHERE datname = '$testDb';"
    if ($exists.ExitCode -ne 0) {
        throw "Failed to check existing databases: $($exists.Output)"
    }
    if ($exists.Output.Trim() -eq "1") {
        throw "SAFETY ABORT: Database '$testDb' already exists; refusing to drop or overwrite."
    }

    # 2. Create isolated temporary database owned by this run only.
    $r = Invoke-Psql -Database "postgres" -Sql "CREATE DATABASE $testDb;"
    if ($r.ExitCode -ne 0) {
        throw "Failed to create isolated test DB '$testDb': $($r.Output)"
    }
    $createdDb = $true

    # 3. Apply exact hardening migration in isolated DB.
    $r = Invoke-Psql -Database $testDb -Sql $migrationSql
    if ($r.ExitCode -ne 0) {
        throw "Failed to apply hardening SQL: $($r.Output)"
    }

    # 4. Create synthetic table, sequence, and function as `postgres` (after hardening).
    $setupSql = @"
CREATE TABLE public._acl_probe_table (id bigint PRIMARY KEY, note text);
INSERT INTO public._acl_probe_table VALUES (1, 'seed');
CREATE SEQUENCE public._acl_probe_seq;
CREATE FUNCTION public._acl_probe_fn() RETURNS integer LANGUAGE sql AS 'SELECT 42';
"@
    $r = Invoke-Psql -Database $testDb -Sql $setupSql
    if ($r.ExitCode -ne 0) {
        throw "Failed to create probe objects: $($r.Output)"
    }

    # 5. Negative privilege assertions for both `anon` and `authenticated`.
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

    Write-Output "ALL 16 ISOLATED-DB NEGATIVE PRIVILEGE TESTS PASSED ($testDb)."
} finally {
    # Clean up ONLY the unique database created by this specific run.
    if ($createdDb) {
        $null = Invoke-Psql -Database "postgres" -Sql "DROP DATABASE $testDb;"
    }
}
