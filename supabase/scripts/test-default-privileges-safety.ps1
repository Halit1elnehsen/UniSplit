Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$scriptPath = Join-Path $PSScriptRoot "test-default-privileges.ps1"

function Invoke-SafetyCase {
    param(
        [string]$Name,
        [string]$ContainerName = "supabase_db_unisplit",
        [scriptblock]$DockerHostEnv = { "" },
        [scriptblock]$ContextEndpoint = { [pscustomobject]@{ ExitCode = 0; Output = "npipe:////./pipe/dockerDesktopLinuxEngine" } },
        [scriptblock]$InspectProvider = { param($N) [pscustomobject]@{ ExitCode = 0; Output = '{"running":true,"image":"public.ecr.aws/supabase/postgres:17.12.0.006","labels":{"com.supabase.cli.project":"unisplit"}}' } }
    )

    $state = @{ SqlCalls = 0 }
    $psqlSpy = {
        param($Name, $Db, $Sql)
        $state.SqlCalls++
        return [pscustomobject]@{ ExitCode = 0; Output = "" }
    }.GetNewClosure()

    $failed = $false
    try {
        & $scriptPath `
            -ContainerName $ContainerName `
            -DockerHostEnvProvider $DockerHostEnv `
            -DockerContextEndpointProvider $ContextEndpoint `
            -DockerInspectProvider $InspectProvider `
            -PsqlExecutor $psqlSpy 2>$null | Out-Null
    } catch {
        $failed = $true
    }

    if (-not $failed -or $state.SqlCalls -ne 0) {
        throw "FAIL [$Name]: expected abort & sqlCalls=0, got failed=$failed & sqlCalls=$($state.SqlCalls)"
    }
    Write-Output "PASS [$Name]: aborted before SQL (sqlCalls=$($state.SqlCalls))"
}

# 1. Reject remote DOCKER_HOST
Invoke-SafetyCase -Name "Reject remote DOCKER_HOST (tcp://10.0.0.5:2375)" `
    -DockerHostEnv { "tcp://10.0.0.5:2375" }

# 2. Reject remote Docker context endpoint
Invoke-SafetyCase -Name "Reject remote Docker context (ssh://prod@remote)" `
    -ContextEndpoint { [pscustomobject]@{ ExitCode = 0; Output = "ssh://prod@remote" } }

# 3. Reject unrelated container name
Invoke-SafetyCase -Name "Reject unrelated container name (other_project_db)" `
    -ContainerName "other_project_db"

# 4. Reject container missing com.supabase.cli.project=unisplit label
Invoke-SafetyCase -Name "Reject container missing UniSplit project label" `
    -InspectProvider { param($N) [pscustomobject]@{ ExitCode = 0; Output = '{"running":true,"image":"public.ecr.aws/supabase/postgres:17.12.0.006","labels":{"com.supabase.cli.project":"other"}}' } }

# 5. Reject isolated container missing unisplit.isolated_test=true label
Invoke-SafetyCase -Name "Reject isolated container missing unisplit.isolated_test=true label" `
    -ContainerName "unisplit_isolated_pg_probe" `
    -InspectProvider { param($N) [pscustomobject]@{ ExitCode = 0; Output = '{"running":true,"image":"public.ecr.aws/supabase/postgres:17.12.0.006","labels":{}}' } }

# 6. Reject non-postgres image
Invoke-SafetyCase -Name "Reject non-postgres container image (redis:7)" `
    -InspectProvider { param($N) [pscustomobject]@{ ExitCode = 0; Output = '{"running":true,"image":"redis:7","labels":{"com.supabase.cli.project":"unisplit"}}' } }

Write-Output "ALL 6 DEFAULT-PRIVILEGES TARGET SAFETY TESTS PASSED."
