[CmdletBinding()]
param()

# Disposable, network-isolated PostgreSQL + GoTrue + PostgREST T06 expense management
# security, HTTP RPC, and concurrency test suite.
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

function Wait-T06Service {
    param([string]$Name, [string]$ProbeArguments, [int[]]$RetryExitCodes, [int]$TimeoutSeconds = 45)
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
                if ($code -notin $RetryExitCodes) { throw "$Name readiness probe failed ($lastResult)." }
            }
        } finally {
            $process.Dispose()
        }
        $remainingMs = [int][Math]::Floor(($TimeoutSeconds * 1000) - $clock.Elapsed.TotalMilliseconds)
        if ($remainingMs -gt 0) { Start-Sleep -Milliseconds ([Math]::Min(1000, $remainingMs)) }
    }
    throw "$Name did not become ready within $TimeoutSeconds seconds ($lastResult)."
}

function Invoke-T06Docker {
    param([string[]]$Arguments)
    $result = & docker.exe @Arguments
    if ($LASTEXITCODE -ne 0) { throw 'A local Docker command failed.' }
    return $result
}

function Start-T06Container {
    param([string]$Name, [string[]]$Options)
    $id = (Invoke-T06Docker -Arguments (@('run','-d','--rm','--pull','never','--name',$Name,'--label',"unisplit.t06=$nonce") + $Options)).Trim()
    if ($id -notmatch '^[a-f0-9]{64}$') { throw 'Unexpected container ID.' }
    $containers.Add($id)
    $info = (Invoke-T06Docker -Arguments @('inspect',$id) | ConvertFrom-Json)[0]
    if ($info.Config.Labels.'unisplit.t06' -ne $nonce -or @($info.Mounts).Count -ne 0 -or
        ($info.HostConfig.PortBindings -and @($info.HostConfig.PortBindings.PSObject.Properties).Count -gt 0)) {
        throw 'Container isolation verification failed.'
    }
    if ($Name -like 'unisplit_t06_pg_*' -and $info.HostConfig.NetworkMode -ne 'none') { throw 'Database network is not isolated.' }
    if ($Name -notlike 'unisplit_t06_pg_*' -and $info.HostConfig.NetworkMode -ne "container:$pg") { throw 'Service network is not isolated.' }
    return $id
}

function Invoke-T06Sql {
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

function Invoke-T06Tap {
    param([string]$Path, [int]$Expected)
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $output = Get-Content -Raw -Encoding UTF8 -LiteralPath $Path | & docker.exe exec -i $pg psql -U postgres -v ON_ERROR_STOP=1 -qAt -c 'SET search_path=public,extensions' -f - 2>&1
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prev
    }
    $ok = @($output | Where-Object { $_ -match '^ok [0-9]+' }).Count
    $bad = @($output | Where-Object { $_ -match '^not ok|^ERROR|^psql:.*ERROR' })
    if ($exitCode -ne 0 -or $ok -ne $Expected -or $bad.Count -gt 0) {
        throw "pgTAP failed ($([IO.Path]::GetFileName($Path))): exit=$exitCode pass=$ok fail=$($bad.Count) $($bad -join '; ')"
    }
    Write-Output "PGTAP $([IO.Path]::GetFileName($Path)) pass=$ok exit=$exitCode"
}

function Invoke-T06Request {
    param([string]$Url, [string]$Token = '', [string]$Method = 'GET', [string]$Body = '')
    $argsList = @('exec','-i',$pg,'curl','-sS','-o','/tmp/t06-http-response','-w','%{http_code}','-X',$Method)
    if ($Token) { $argsList += @('-H',"Authorization: Bearer $Token") }
    if ($Body) { $argsList += @('-H','Content-Type: application/json','--data-binary','@-') }
    $argsList += $Url
    $status = if ($Body) { $Body | & docker.exe @argsList } else { & docker.exe @argsList }
    if ($LASTEXITCODE -ne 0) { throw 'Local HTTP request failed.' }
    $raw = Invoke-T06Docker -Arguments @('exec',$pg,'cat','/tmp/t06-http-response')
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
function Assert-T06 {
    param([bool]$Condition, [string]$Name)
    if (!$Condition) { throw "FAIL $Name" }
    $script:passed++
    Write-Output "PASS $Name"
}

try {
    $init = 'initdb -D /tmp/pg -A trust -U postgres --no-locale >/tmp/init.log && exec postgres -D /tmp/pg -c listen_addresses=127.0.0.1 -c unix_socket_directories=/tmp'
    $pg = Start-T06Container -Name "unisplit_t06_pg_$nonce" -Options @(
        '--network','none','--user','postgres','--entrypoint','sh','-e','PGHOST=/tmp',
        'public.ecr.aws/supabase/postgres:17.12.0.006','-c',$init
    )
    Wait-T06Service -Name PostgreSQL -ProbeArguments 'pg_isready -U postgres -t 2' -RetryExitCodes @(1,2)

    Invoke-T06Sql @'
CREATE ROLE anon NOLOGIN;
CREATE ROLE authenticated NOLOGIN;
CREATE ROLE service_role NOLOGIN BYPASSRLS;
CREATE ROLE authenticator LOGIN NOINHERIT;
GRANT anon, authenticated TO authenticator;
CREATE SCHEMA auth;
CREATE SCHEMA extensions;
CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA extensions;
CREATE EXTENSION IF NOT EXISTS "uuid-ossp" WITH SCHEMA extensions;
ALTER ROLE postgres IN DATABASE postgres SET search_path=auth,public,extensions;
GRANT USAGE ON SCHEMA auth, extensions TO anon, authenticated, authenticator;
'@ | Out-Null

    $bytes = New-Object byte[] 48
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $rng.GetBytes($bytes); $rng.Dispose()
    $secret = [Convert]::ToBase64String($bytes)

    $null = Start-T06Container -Name "unisplit_t06_auth_$nonce" -Options @(
        '--network',"container:$pg",
        '-e','GOTRUE_DB_DRIVER=postgres',
        '-e','GOTRUE_DB_DATABASE_URL=postgres://postgres@127.0.0.1:5432/postgres?sslmode=disable',
        '-e','GOTRUE_API_HOST=127.0.0.1','-e','GOTRUE_API_PORT=9999',
        '-e','API_EXTERNAL_URL=http://127.0.0.1:9999','-e','GOTRUE_SITE_URL=http://127.0.0.1',
        '-e','GOTRUE_MAILER_AUTOCONFIRM=true','-e','GOTRUE_PASSWORD_MIN_LENGTH=8',
        '-e','GOTRUE_EXTERNAL_ANONYMOUS_USERS_ENABLED=false',
        '-e',"GOTRUE_JWT_SECRET=$secret",
        '-e','GOTRUE_JWT_AUD=authenticated','-e','GOTRUE_JWT_DEFAULT_GROUP_NAME=authenticated',
        '-e','GOTRUE_JWT_ADMIN_ROLES=service_role',
        'public.ecr.aws/supabase/gotrue:v2.199.0'
    )
    Wait-T06Service -Name GoTrue -ProbeArguments 'curl -fs --connect-timeout 1 --max-time 3 http://127.0.0.1:9999/health' -RetryExitCodes @(7,22,28,52,56)

    Invoke-T06Sql @'
CREATE OR REPLACE FUNCTION auth.uid() RETURNS uuid LANGUAGE sql STABLE SET search_path='' AS $f$
 SELECT coalesce(nullif(current_setting('request.jwt.claim.sub', true), ''), nullif(current_setting('request.jwt.claims', true), '')::jsonb ->> 'sub')::uuid
$f$;
GRANT EXECUTE ON FUNCTION auth.uid() TO anon, authenticated, authenticator;
'@ | Out-Null

    foreach ($file in (Get-ChildItem -LiteralPath (Join-Path $root 'supabase/migrations') -Filter '*.sql' | Sort-Object Name)) {
        Invoke-T06Sql (Get-Content -Raw -Encoding UTF8 -LiteralPath $file.FullName) | Out-Null
    }

    Invoke-T06Tap (Join-Path $root 'supabase/tests/005_expense_management_pgtap.sql') 20

    $null = Start-T06Container -Name "unisplit_t06_rest_$nonce" -Options @(
        '--network',"container:$pg",
        '-e','PGRST_DB_URI=postgres://authenticator@127.0.0.1:5432/postgres',
        '-e','PGRST_DB_SCHEMAS=public','-e','PGRST_DB_ANON_ROLE=anon',
        '-e','PGRST_SERVER_HOST=127.0.0.1','-e','PGRST_SERVER_PORT=3000',
        '-e',"PGRST_JWT_SECRET=$secret",
        'public.ecr.aws/supabase/postgrest:v16.7'
    )
    $secret = $null
    Wait-T06Service -Name PostgREST -ProbeArguments 'curl -fs --connect-timeout 1 --max-time 3 http://127.0.0.1:3000/' -RetryExitCodes @(7,22,28,52,56)

    $authBase = 'http://127.0.0.1:9999'
    $restBase = 'http://127.0.0.1:3000'
    $pass = "ValidPass-$nonce"

    $u1 = (Invoke-T06Request "$authBase/signup" '' 'POST' (@{ email = "t06-owner-$nonce@example.invalid"; password = $pass } | ConvertTo-Json -Compress)).Json
    $u2 = (Invoke-T06Request "$authBase/signup" '' 'POST' (@{ email = "t06-member-$nonce@example.invalid"; password = $pass } | ConvertTo-Json -Compress)).Json
    $u3 = (Invoke-T06Request "$authBase/signup" '' 'POST' (@{ email = "t06-outsider-$nonce@example.invalid"; password = $pass } | ConvertTo-Json -Compress)).Json

    # Create household via T05 RPC & join u2
    $hRes = (Invoke-T06Request "$restBase/rpc/create_household" $u1.access_token 'POST' '{"p_name":"T06 Home","p_idempotency_key":"t06-h-create"}').Json
    $houseId = $hRes.data.household_id
    $ownerMemberId = $hRes.data.member_id

    $tokBytes = New-Object byte[] 32
    $rgen = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $rgen.GetBytes($tokBytes); $rgen.Dispose()
    $rawTok = ([BitConverter]::ToString($tokBytes) -replace '-','').ToLowerInvariant()
    $sha = [System.Security.Cryptography.SHA256]::Create()
    $tokHash = ([BitConverter]::ToString($sha.ComputeHash($tokBytes)) -replace '-','').ToLowerInvariant()
    $sha.Dispose()

    $null = Invoke-T06Request "$restBase/rpc/create_invitation" $u1.access_token 'POST' (@{ p_household_id = $houseId; p_token_hash = $tokHash; p_idempotency_key = 't06-inv-1' } | ConvertTo-Json -Compress)
    $jRes = (Invoke-T06Request "$restBase/rpc/join_household" $u2.access_token 'POST' (@{ p_token = $rawTok; p_idempotency_key = 't06-join-1' } | ConvertTo-Json -Compress)).Json
    $member2Id = $jRes.data.member_id

    # 1. list_categories via HTTP RPC
    $cats = Invoke-T06Request "$restBase/rpc/list_categories" $u1.access_token 'POST' '{"p_locale":"tr"}'
    Assert-T06 ($cats.Status -eq 200 -and $cats.Json.ok -eq $true -and @($cats.Json.data.categories).Count -eq 6) 'HTTP list_categories returns 6 TR categories'
    $catId = $cats.Json.data.categories[0].category_id

    # 2. Anonymous call to create_expense denied
    $anonCreate = Invoke-T06Request "$restBase/rpc/create_expense" '' 'POST' '{}'
    Assert-T06 ($anonCreate.Status -in @(401, 403, 404)) 'HTTP anonymous create_expense denied'

    # 3. update_expense and cancel_expense remain closed via HTTP
    $updClosed = Invoke-T06Request "$restBase/rpc/update_expense" $u1.access_token 'POST' '{}'
    $canClosed = Invoke-T06Request "$restBase/rpc/cancel_expense" $u1.access_token 'POST' '{}'
    Assert-T06 ($updClosed.Status -in @(403, 404) -and $canClosed.Status -in @(403, 404)) 'HTTP update_expense and cancel_expense remain closed'

    # 4. create_expense equal split via HTTP RPC
    $today = (Invoke-T06Sql "SELECT (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date::text;").Trim()
    $eqBody = @{
        p_household_id = $houseId
        p_payer_member_id = $ownerMemberId
        p_category_id = $catId
        p_amount_minor = 101
        p_expense_date = $today
        p_split_mode = 'equal'
        p_splits = @($ownerMemberId, $member2Id)
        p_description = 'Groceries'
        p_idempotency_key = 't06-http-eq-1'
    } | ConvertTo-Json -Compress
    $eqRes = Invoke-T06Request "$restBase/rpc/create_expense" $u1.access_token 'POST' $eqBody
    Assert-T06 ($eqRes.Status -eq 200 -and $eqRes.Json.ok -eq $true -and $eqRes.Json.data.version -eq 1 -and (@($eqRes.Json.data.splits | ForEach-Object { $_.amount_minor }) | Measure-Object -Sum).Sum -eq 101) 'HTTP create_expense equal split succeeds with exact kurus sum'
    $expenseId = $eqRes.Json.data.expense_id

    # 5. Notification created for u2 (other active member)
    $notifs = Invoke-T06Request "$restBase/notifications?select=event_type,entity_id" $u2.access_token 'GET'
    Assert-T06 ($notifs.Status -eq 200 -and @($notifs.Json).Count -eq 1 -and $notifs.Json[0].entity_id -eq $expenseId) 'HTTP notification delivered to other active member'

    # 6. Outsider cannot create or list expenses
    $outList = Invoke-T06Request "$restBase/rpc/list_household_expenses" $u3.access_token 'POST' (@{ p_household_id = $houseId; p_limit = 50; p_offset = 0 } | ConvertTo-Json -Compress)
    Assert-T06 ($outList.Status -eq 200 -and $outList.Json.ok -eq $false -and $outList.Json.code -eq 'FORBIDDEN') 'HTTP outsider list_household_expenses forbidden'

    # 7. Active member lists expenses and reads revision history
    $listRes = Invoke-T06Request "$restBase/rpc/list_household_expenses" $u2.access_token 'POST' (@{ p_household_id = $houseId; p_limit = 50; p_offset = 0 } | ConvertTo-Json -Compress)
    $revRes = Invoke-T06Request "$restBase/rpc/get_expense_revisions" $u2.access_token 'POST' (@{ p_household_id = $houseId; p_expense_id = $expenseId } | ConvertTo-Json -Compress)
    Assert-T06 ($listRes.Status -eq 200 -and $listRes.Json.ok -eq $true -and @($listRes.Json.data.expenses).Count -eq 1 -and $revRes.Status -eq 200 -and $revRes.Json.ok -eq $true -and @($revRes.Json.data.revisions).Count -eq 1) 'HTTP active member lists expenses and reads revision history'

    # 8. Concurrent idempotent retry race (2 parallel identical create_expense calls -> exactly 1 expense created)
    $raceKey = "t06-race-$nonce"
    $raceBody = @{
        p_household_id = $houseId
        p_payer_member_id = $ownerMemberId
        p_category_id = $catId
        p_amount_minor = 200
        p_expense_date = $today
        p_split_mode = 'custom'
        p_splits = @(
            @{ member_id = $ownerMemberId; amount_minor = 120 },
            @{ member_id = $member2Id; amount_minor = 80 }
        )
        p_description = 'Race test'
        p_idempotency_key = $raceKey
    } | ConvertTo-Json -Compress -Depth 5

    $j1 = Start-Job -ScriptBlock {
        param($pgId, $url, $tok, $body)
        $out = $body | & docker.exe exec -i $pgId curl -sS -X POST -H "Authorization: Bearer $tok" -H 'Content-Type: application/json' --data-binary '@-' $url
        return ($out -join "`n")
    } -ArgumentList $pg, "$restBase/rpc/create_expense", $u1.access_token, $raceBody
    $j2 = Start-Job -ScriptBlock {
        param($pgId, $url, $tok, $body)
        $out = $body | & docker.exe exec -i $pgId curl -sS -X POST -H "Authorization: Bearer $tok" -H 'Content-Type: application/json' --data-binary '@-' $url
        return ($out -join "`n")
    } -ArgumentList $pg, "$restBase/rpc/create_expense", $u1.access_token, $raceBody

    $r1 = (Receive-Job -Job $j1 -Wait) | ConvertFrom-Json
    $r2 = (Receive-Job -Job $j2 -Wait) | ConvertFrom-Json
    Remove-Job -Job $j1, $j2 -Force
    $totalExpenses = [int](Invoke-T06Sql "SELECT count(*) FROM public.expenses WHERE household_id = '$houseId'::uuid;").Trim()
    Assert-T06 ($r1.ok -eq $true -and $r2.ok -eq $true -and $r1.data.expense_id -eq $r2.data.expense_id -and $totalExpenses -eq 2) 'HTTP concurrent idempotent create_expense creates exactly one expense'

    Write-Output "T06_EXPENSE_INTEGRATION_PASS=$passed"
} finally {
    for ($index = $containers.Count - 1; $index -ge 0; $index--) {
        $id = $containers[$index]
        $info = (& docker.exe inspect $id 2>$null | ConvertFrom-Json)[0]
        if ($LASTEXITCODE -eq 0 -and $info.Config.Labels.'unisplit.t06' -eq $nonce -and
            $info.Name -match '^/unisplit_t06_(pg|auth|rest)_[a-f0-9]{32}$') {
            & docker.exe stop --timeout 3 $id | Out-Null
        } else {
            Write-Warning 'Unverified container was not stopped.'
        }
    }
}
