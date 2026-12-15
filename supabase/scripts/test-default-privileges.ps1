[CmdletBinding()]
param(
    [string]$ContainerName = "supabase_db_unisplit",
    [scriptblock]$DockerHostEnvProvider = { $env:DOCKER_HOST },
    [scriptblock]$DockerContextEndpointProvider = {
        $prev = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        try {
            $out = docker context inspect --format '{{.Endpoints.docker.Host}}' 2>&1
            return [pscustomobject]@{ ExitCode = $LASTEXITCODE; Output = (($out -join "").Trim()) }
        } finally {
            $ErrorActionPreference = $prev
        }
    },
    [scriptblock]$DockerInspectProvider = {
        param($Name)
        $prev = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        try {
            $out = docker inspect $Name --format '{"running":{{.State.Running}},"image":{{json .Config.Image}},"labels":{{json .Config.Labels}}}' 2>&1
            return [pscustomobject]@{ ExitCode = $LASTEXITCODE; Output = (($out -join "").Trim()) }
        } finally {
            $ErrorActionPreference = $prev
        }
    },
    [scriptblock]$PsqlExecutor = {
        param($Name, $Database, $Sql)
        $prev = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        try {
            $out = $Sql | docker exec -i $Name psql -U postgres -d $Database -v ON_ERROR_STOP=1 -t -A 2>&1
            return [pscustomobject]@{ ExitCode = $LASTEXITCODE; Output = ($out -join "`n") }
        } finally {
            $ErrorActionPreference = $prev
        }
    }
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$migrationPath = Join-Path $PSScriptRoot "..\migrations\20261215000001_harden_public_default_privileges.sql"
$migrationSql = Get-Content -Path $migrationPath -Raw

function Test-IsLocalDockerEndpoint {
    param([string]$Endpoint)
    if ([string]::IsNullOrWhiteSpace($Endpoint)) { return $false }
    return (
        $Endpoint -match '^npipe:////\./pipe/' -or
        $Endpoint -match '^unix:///' -or
        $Endpoint -match '^tcp://(127\.0\.0\.1|localhost|\[::1\]):\d+$'
    )
}

# 1. Reject remote or unverified DOCKER_HOST environment variable before any Docker call.
$dockerHostEnv = [string](& $DockerHostEnvProvider)
if (-not [string]::IsNullOrWhiteSpace($dockerHostEnv)) {
    if (-not (Test-IsLocalDockerEndpoint -Endpoint $dockerHostEnv)) {
        throw "SAFETY ABORT: Remote or unverified DOCKER_HOST '$dockerHostEnv' is rejected."
    }
}

# 2. Verify active Docker context endpoint is strictly local.
$ctx = & $DockerContextEndpointProvider
if ($null -eq $ctx -or $ctx.ExitCode -ne 0 -or -not (Test-IsLocalDockerEndpoint -Endpoint ([string]$ctx.Output))) {
    throw "SAFETY ABORT: Active Docker context endpoint is not a verified local endpoint ('$($ctx.Output)')."
}

# 3. Verify container name & labels belong exclusively to UniSplit local test environment.
$isDefaultUniSplit = ($ContainerName -eq "supabase_db_unisplit")
$isIsolatedUniSplit = ($ContainerName -like "unisplit_isolated_pg_*")
if (-not $isDefaultUniSplit -and -not $isIsolatedUniSplit) {
    throw "SAFETY ABORT: Container '$ContainerName' is not an allowed UniSplit local test container ('supabase_db_unisplit' or 'unisplit_isolated_pg_*')."
}

$insp = & $DockerInspectProvider $ContainerName
if ($null -eq $insp -or $insp.ExitCode -ne 0) {
    throw "SAFETY ABORT: Local Docker container '$ContainerName' not found or Docker unavailable."
}
$meta = $insp.Output | ConvertFrom-Json
if ($meta.running -ne $true -or [string]$meta.image -notmatch "postgres") {
    throw "SAFETY ABORT: Container '$ContainerName' is not a running PostgreSQL container (running=$($meta.running), image=$($meta.image))."
}

$labels = $meta.labels
$supaProject = if ($null -ne $labels -and $null -ne $labels.PSObject.Properties["com.supabase.cli.project"]) { [string]$labels."com.supabase.cli.project" } else { "" }
$isoLabel = if ($null -ne $labels -and $null -ne $labels.PSObject.Properties["unisplit.isolated_test"]) { [string]$labels."unisplit.isolated_test" } else { "" }

if ($isDefaultUniSplit -and $supaProject -ne "unisplit") {
    throw "SAFETY ABORT: Container '$ContainerName' is missing label com.supabase.cli.project='unisplit' (actual: '$supaProject')."
}
if ($isIsolatedUniSplit -and $isoLabel -ne "true") {
    throw "SAFETY ABORT: Isolated test container '$ContainerName' is missing label unisplit.isolated_test='true'."
}

# Generate a unique database name per run to guarantee zero collisions with existing or concurrent DBs.
$uniqueSuffix = (Get-Date -Format "yyyyMMddHHmmss") + "_" + $PID + "_" + ([guid]::NewGuid().ToString("N").Substring(0, 8))
$testDb = "unisplit_acl_neg_$uniqueSuffix"

function Invoke-Psql {
    param(
        [string]$Database,
        [string]$Sql
    )
    return (& $PsqlExecutor $ContainerName $Database $Sql)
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
    # 4. Fail safely if a database with this name already exists (never drop pre-existing DBs).
    $exists = Invoke-Psql -Database "postgres" -Sql "SELECT 1 FROM pg_database WHERE datname = '$testDb';"
    if ($exists.ExitCode -ne 0) {
        throw "Failed to check existing databases: $($exists.Output)"
    }
    if ($exists.Output.Trim() -eq "1") {
        throw "SAFETY ABORT: Database '$testDb' already exists; refusing to drop or overwrite."
    }

    # 5. Create isolated temporary database owned by this run only.
    $r = Invoke-Psql -Database "postgres" -Sql "CREATE DATABASE $testDb;"
    if ($r.ExitCode -ne 0) {
        throw "Failed to create isolated test DB '$testDb': $($r.Output)"
    }
    $createdDb = $true

    # 6. Apply exact hardening migration in isolated DB.
    $r = Invoke-Psql -Database $testDb -Sql $migrationSql
    if ($r.ExitCode -ne 0) {
        throw "Failed to apply hardening SQL: $($r.Output)"
    }

    # 7. Create synthetic table, sequence, and function as `postgres` (after hardening).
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

    # 8. Negative privilege assertions for both `anon` and `authenticated`.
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
