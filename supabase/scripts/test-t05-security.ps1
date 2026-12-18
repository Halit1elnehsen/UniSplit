[CmdletBinding()]
param()

# Disposable, network-isolated PostgreSQL + GoTrue + PostgREST authentication and
# automatic profile provisioning security test suite for T05.
# No host ports, bind mounts, cloud credentials, or existing databases are used.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$OutputEncoding = [Text.UTF8Encoding]::new($false)

if ($env:DOCKER_HOST -or $env:DOCKER_CONTEXT -or
    (docker.exe context show).Trim() -ne 'desktop-linux' -or
    (docker.exe context inspect desktop-linux --format '{{json .Endpoints.docker.Host}}').Trim() -ne '"npipe:////./pipe/dockerDesktopLinuxEngine"') {
    throw 'This test requires the local Docker Desktop Linux context.'
}

$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$nonce = [guid]::NewGuid().ToString('N')
$containers = [System.Collections.Generic.List[string]]::new()
$pg = ''

function Wait-T05Service {
    param(
        [string]$Name,
        [string]$ProbeArguments,
        [int[]]$RetryExitCodes,
        [int]$TimeoutSeconds = 45
    )
    $dockerPath = (Get-Command docker.exe -CommandType Application -ErrorAction Stop).Source
    $clock = [Diagnostics.Stopwatch]::StartNew()
    $lastResult = 'no attempt'
    while ($clock.Elapsed.TotalSeconds -lt $TimeoutSeconds) {
        $remainingMs = [int][Math]::Ceiling(($TimeoutSeconds * 1000) - $clock.Elapsed.TotalMilliseconds)
        if ($remainingMs -le 0) { break }
        $start = [Diagnostics.ProcessStartInfo]::new()
        $start.FileName = $dockerPath
        $start.Arguments = "exec $pg $ProbeArguments"
        $start.UseShellExecute = $false
        $start.CreateNoWindow = $true
        $start.RedirectStandardOutput = $true
        $start.RedirectStandardError = $true
        $process = [Diagnostics.Process]::new()
        $process.StartInfo = $start
        try {
            if (!$process.Start()) { throw "Could not start the $Name readiness probe." }
            $stdout = $process.StandardOutput.ReadToEndAsync()
            $stderr = $process.StandardError.ReadToEndAsync()
            if (!$process.WaitForExit([Math]::Min(4000, $remainingMs))) {
                $process.Kill()
                $null = $process.WaitForExit(1000)
                $lastResult = 'probe timeout'
            } else {
                $null = $stdout.Result
                $null = $stderr.Result
                $code = $process.ExitCode
                if ($code -eq 0) { return }
                $lastResult = "exit $code"
                if ($code -notin $RetryExitCodes) {
                    throw "$Name readiness probe failed permanently ($lastResult)."
                }
            }
        } finally {
            $process.Dispose()
        }
        $remainingMs = [int][Math]::Floor(($TimeoutSeconds * 1000) - $clock.Elapsed.TotalMilliseconds)
        if ($remainingMs -gt 0) { Start-Sleep -Milliseconds ([Math]::Min(1000, $remainingMs)) }
    }
    throw "$Name did not become ready within $TimeoutSeconds seconds ($lastResult)."
}

function Invoke-T05Docker {
    param([string[]]$Arguments)
    $result = & docker.exe @Arguments
    if ($LASTEXITCODE -ne 0) { throw 'A local Docker command failed.' }
    return $result
}

function Start-T05Container {
    param([string]$Name, [string[]]$Options)
    $id = (Invoke-T05Docker -Arguments (@('run','-d','--rm','--pull','never','--name',$Name,'--label',"unisplit.t05=$nonce") + $Options)).Trim()
    if ($id -notmatch '^[a-f0-9]{64}$') { throw 'Unexpected container ID.' }
    $containers.Add($id)
    $info = (Invoke-T05Docker -Arguments @('inspect',$id) | ConvertFrom-Json)[0]
    if ($info.Config.Labels.'unisplit.t05' -ne $nonce -or @($info.Mounts).Count -ne 0 -or
        ($info.HostConfig.PortBindings -and @($info.HostConfig.PortBindings.PSObject.Properties).Count -gt 0)) {
        throw 'Container isolation verification failed.'
    }
    if ($Name -like 'unisplit_t05_pg_*' -and $info.HostConfig.NetworkMode -ne 'none') { throw 'Database network is not isolated.' }
    if ($Name -notlike 'unisplit_t05_pg_*' -and $info.HostConfig.NetworkMode -ne "container:$pg") { throw 'Service network is not isolated.' }
    return $id
}

function Invoke-T05Sql {
    param([string]$Sql)
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $result = $Sql | & docker.exe exec -i $pg psql -U postgres -d postgres -v ON_ERROR_STOP=1 -qAt 2>&1
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prev
    }
    if ($code -ne 0) { throw "Local SQL failed: $($result -join ' ')" }
    return $result
}

function Invoke-T05Tap {
    param([string]$Path, [int]$Expected)
    $output = Get-Content -Raw -Encoding UTF8 -LiteralPath $Path | & docker.exe exec -i $pg psql -U postgres -v ON_ERROR_STOP=1 -qAt -c 'SET search_path=public,extensions' -f - 2>&1
    $exitCode = $LASTEXITCODE
    $ok = @($output | Where-Object { $_ -match '^ok [0-9]+' }).Count
    $bad = @($output | Where-Object { $_ -match '^not ok|^ERROR|^psql:.*ERROR' })
    if ($exitCode -ne 0 -or $ok -ne $Expected -or $bad.Count -gt 0) {
        throw "pgTAP failed ($([IO.Path]::GetFileName($Path))): exit=$exitCode pass=$ok fail=$($bad.Count)"
    }
    Write-Output "PGTAP $([IO.Path]::GetFileName($Path)) pass=$ok exit=$exitCode"
}

function Invoke-T05Request {
    param([string]$Url, [string]$Token = '', [string]$Method = 'GET', [string]$Body = '')
    $argsList = @('exec','-i',$pg,'curl','-sS','-o','/tmp/t05-http-response','-w','%{http_code}','-X',$Method)
    if ($Token) { $argsList += @('-H',"Authorization: Bearer $Token") }
    if ($Body) { $argsList += @('-H','Content-Type: application/json','--data-binary','@-') }
    $argsList += $Url
    $status = if ($Body) { $Body | & docker.exe @argsList } else { & docker.exe @argsList }
    if ($LASTEXITCODE -ne 0) { throw 'Local HTTP request failed.' }
    $raw = Invoke-T05Docker -Arguments @('exec',$pg,'cat','/tmp/t05-http-response')
    $json = $null
    if ($raw) {
        $text = ($raw -join "`n").Trim()
        if ($text) {
            try { $json = $text | ConvertFrom-Json } catch { $json = $text }
        }
    }
    return @{ Status = [int]$status; Json = $json }
}

$passed = 0
function Assert-T05 {
    param([bool]$Condition, [string]$Name)
    if (!$Condition) { throw "FAIL $Name" }
    $script:passed++
    Write-Output "PASS $Name"
}

try {
    $init = 'initdb -D /tmp/pg -A trust -U postgres --no-locale >/tmp/init.log && exec postgres -D /tmp/pg -c listen_addresses=127.0.0.1 -c unix_socket_directories=/tmp'
    $pg = Start-T05Container -Name "unisplit_t05_pg_$nonce" -Options @(
        '--network','none','--user','postgres','--entrypoint','sh','-e','PGHOST=/tmp',
        'public.ecr.aws/supabase/postgres:17.12.0.006','-c',$init
    )
    Wait-T05Service -Name PostgreSQL -ProbeArguments 'pg_isready -U postgres -t 2' -RetryExitCodes @(1,2)
    Invoke-T05Sql @"
CREATE ROLE anon NOLOGIN;
CREATE ROLE authenticated NOLOGIN;
CREATE ROLE service_role NOLOGIN BYPASSRLS;
CREATE SCHEMA auth;
CREATE SCHEMA extensions;
CREATE EXTENSION pgcrypto WITH SCHEMA extensions;
CREATE EXTENSION "uuid-ossp" WITH SCHEMA extensions;
CREATE TABLE auth.users (id uuid PRIMARY KEY, email text, raw_user_meta_data jsonb, is_anonymous boolean DEFAULT false);
CREATE FUNCTION auth.uid() RETURNS uuid LANGUAGE sql STABLE SET search_path='' AS `$f`$
 SELECT coalesce(nullif(current_setting('request.jwt.claim.sub', true), ''), nullif(current_setting('request.jwt.claims', true), '')::jsonb ->> 'sub')::uuid
`$f`$;
GRANT USAGE ON SCHEMA auth, extensions TO anon, authenticated;
GRANT EXECUTE ON FUNCTION auth.uid() TO anon, authenticated;
ALTER ROLE postgres IN DATABASE postgres SET search_path=auth,public,extensions;
"@ | Out-Null
    foreach($file in (Get-ChildItem -LiteralPath (Join-Path $root 'supabase/migrations') -Filter '*.sql' | Sort-Object Name)) {
        Invoke-T05Sql (Get-Content -Raw -Encoding UTF8 -LiteralPath $file.FullName) | Out-Null
    }
    Invoke-T05Tap (Join-Path $root 'supabase/tests/004_household_management_pgtap.sql') 50
    . (Join-Path $root 'supabase/scripts/test-t05-races.ps1')
} finally {
    for ($index = $containers.Count - 1; $index -ge 0; $index--) {
        $id = $containers[$index]
        $info = (& docker.exe inspect $id 2>$null | ConvertFrom-Json)[0]
        if ($LASTEXITCODE -eq 0 -and $info.Config.Labels.'unisplit.t05' -eq $nonce -and $info.Name -match '^/unisplit_t05_pg_[a-f0-9]{32}$') {
            & docker.exe stop --timeout 3 $id | Out-Null
        } else { Write-Warning 'Unverified container was not stopped.' }
    }
}
