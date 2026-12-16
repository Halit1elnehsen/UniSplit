[CmdletBinding()]
param()

# Disposable, network-isolated PostgreSQL + GoTrue + PostgREST T08 settlement,
# bilateral correction, T05/T06 financial gate, and joint concurrency test suite.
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

function Wait-T08Service {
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

function Invoke-T08Docker {
    param([string[]]$Arguments)
    $result = & docker.exe @Arguments
    if ($LASTEXITCODE -ne 0) { throw 'A local Docker command failed.' }
    return $result
}

function Start-T08Container {
    param([string]$Name, [string[]]$Options)
    $id = (Invoke-T08Docker -Arguments (@('run','-d','--rm','--pull','never','--name',$Name,'--label',"unisplit.t08=$nonce") + $Options)).Trim()
    if ($id -notmatch '^[a-f0-9]{64}$') { throw 'Unexpected container ID.' }
    $containers.Add($id)
    $info = (Invoke-T08Docker -Arguments @('inspect',$id) | ConvertFrom-Json)[0]
    if ($info.Config.Labels.'unisplit.t08' -ne $nonce -or @($info.Mounts).Count -ne 0 -or
        ($info.HostConfig.PortBindings -and @($info.HostConfig.PortBindings.PSObject.Properties).Count -gt 0)) {
        throw 'Container isolation verification failed.'
    }
    if ($Name -like 'unisplit_t08_pg_*' -and $info.HostConfig.NetworkMode -ne 'none') { throw 'Database network is not isolated.' }
    if ($Name -notlike 'unisplit_t08_pg_*' -and $info.HostConfig.NetworkMode -ne "container:$pg") { throw 'Service network is not isolated.' }
    return $id
}

function Invoke-T08Sql {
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

function Invoke-T08Tap {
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

function Invoke-T08Request {
    param([string]$Url, [string]$Token = '', [string]$Method = 'GET', [string]$Body = '')
    $argsList = @('exec','-i',$pg,'curl','-sS','-o','/tmp/t08-http-response','-w','%{http_code}','-X',$Method)
    if ($Token) { $argsList += @('-H',"Authorization: Bearer $Token") }
    if ($Body) { $argsList += @('-H','Content-Type: application/json','--data-binary','@-') }
    $argsList += $Url
    $status = if ($Body) { $Body | & docker.exe @argsList } else { & docker.exe @argsList }
    if ($LASTEXITCODE -ne 0) { throw 'Local HTTP request failed.' }
    $raw = Invoke-T08Docker -Arguments @('exec',$pg,'cat','/tmp/t08-http-response')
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
function Assert-T08 {
    param([bool]$Condition, [string]$Name)
    if (!$Condition) { throw "FAIL $Name" }
    $script:passed++
    Write-Output "PASS $Name"
}

try {
    $init = 'initdb -D /tmp/pg -A trust -U postgres --no-locale >/tmp/init.log && exec postgres -D /tmp/pg -c listen_addresses=127.0.0.1 -c unix_socket_directories=/tmp'
    $pg = Start-T08Container -Name "unisplit_t08_pg_$nonce" -Options @(
        '--network','none','--user','postgres','--entrypoint','sh','-e','PGHOST=/tmp',
        'public.ecr.aws/supabase/postgres:17.12.0.006','-c',$init
    )
    Wait-T08Service -Name PostgreSQL -ProbeArguments 'pg_isready -U postgres -t 2' -RetryExitCodes @(1,2)

    Invoke-T08Sql @'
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

    $null = Start-T08Container -Name "unisplit_t08_auth_$nonce" -Options @(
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
    Wait-T08Service -Name GoTrue -ProbeArguments 'curl -fs --connect-timeout 1 --max-time 3 http://127.0.0.1:9999/health' -RetryExitCodes @(7,22,28,52,56)

    Invoke-T08Sql @'
CREATE OR REPLACE FUNCTION auth.uid() RETURNS uuid LANGUAGE sql STABLE SET search_path='' AS $f$
 SELECT coalesce(nullif(current_setting('request.jwt.claim.sub', true), ''), nullif(current_setting('request.jwt.claims', true), '')::jsonb ->> 'sub')::uuid
$f$;
GRANT EXECUTE ON FUNCTION auth.uid() TO anon, authenticated, authenticator;
'@ | Out-Null

    foreach ($file in (Get-ChildItem -LiteralPath (Join-Path $root 'supabase/migrations') -Filter '*.sql' | Sort-Object Name)) {
        Invoke-T08Sql (Get-Content -Raw -Encoding UTF8 -LiteralPath $file.FullName) | Out-Null
    }

    Invoke-T08Tap (Join-Path $root 'supabase/tests/007_settlements_and_gates_pgtap.sql') 25

    $null = Start-T08Container -Name "unisplit_t08_rest_$nonce" -Options @(
        '--network',"container:$pg",
        '-e','PGRST_DB_URI=postgres://authenticator@127.0.0.1:5432/postgres',
        '-e','PGRST_DB_SCHEMAS=public','-e','PGRST_DB_ANON_ROLE=anon',
        '-e','PGRST_SERVER_HOST=127.0.0.1','-e','PGRST_SERVER_PORT=3000',
        '-e',"PGRST_JWT_SECRET=$secret",
        'public.ecr.aws/supabase/postgrest:v16.7'
    )
    $secret = $null
    Wait-T08Service -Name PostgREST -ProbeArguments 'curl -fs --connect-timeout 1 --max-time 3 http://127.0.0.1:3000/' -RetryExitCodes @(7,22,28,52,56)

    $authBase = 'http://127.0.0.1:9999'
    $restBase = 'http://127.0.0.1:3000'
    $pass = "ValidPass-$nonce"

    $u1 = (Invoke-T08Request "$authBase/signup" '' 'POST' (@{ email = "t08-owner-$nonce@example.invalid"; password = $pass } | ConvertTo-Json -Compress)).Json
    $u2 = (Invoke-T08Request "$authBase/signup" '' 'POST' (@{ email = "t08-member-$nonce@example.invalid"; password = $pass } | ConvertTo-Json -Compress)).Json

    $hRes = (Invoke-T08Request "$restBase/rpc/create_household" $u1.access_token 'POST' '{"p_name":"T08 Home","p_idempotency_key":"t08-h-1"}').Json
    $houseId = $hRes.data.household_id
    $m1 = $hRes.data.member_id

    $tokBytes = New-Object byte[] 32
    $rgen = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $rgen.GetBytes($tokBytes); $rgen.Dispose()
    $rawTok = ([BitConverter]::ToString($tokBytes) -replace '-','').ToLowerInvariant()
    $sha = [System.Security.Cryptography.SHA256]::Create()
    $tokHash = ([BitConverter]::ToString($sha.ComputeHash($tokBytes)) -replace '-','').ToLowerInvariant()
    $sha.Dispose()

    $null = Invoke-T08Request "$restBase/rpc/create_invitation" $u1.access_token 'POST' (@{ p_household_id = $houseId; p_token_hash = $tokHash; p_idempotency_key = 't08-inv-1' } | ConvertTo-Json -Compress)
    $m2 = (Invoke-T08Request "$restBase/rpc/join_household" $u2.access_token 'POST' (@{ p_token = $rawTok; p_idempotency_key = 't08-join-1' } | ConvertTo-Json -Compress)).Json.data.member_id

    $catId = (Invoke-T08Request "$restBase/rpc/list_categories" $u1.access_token 'POST' '{"p_locale":"tr"}').Json.data.categories[0].category_id
    $today = (Invoke-T08Sql "SELECT (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date::text;").Trim()

    # Create 200 kurus equal expense (m1 pays) => m2 owes m1 100
    $expRes = (Invoke-T08Request "$restBase/rpc/create_expense" $u1.access_token 'POST' (@{
        p_household_id = $houseId; p_payer_member_id = $m1; p_category_id = $catId
        p_amount_minor = 200; p_expense_date = $today; p_split_mode = 'equal'
        p_splits = @($m1, $m2); p_description = 'Race expense'; p_idempotency_key = 't08-http-exp-1'
    } | ConvertTo-Json -Compress)).Json
    $expId = $expRes.data.expense_id
    Assert-T08 ($expRes.ok -eq $true) 'HTTP setup expense created (debt=100)'

    # 1. Race: 2 concurrent request_settlement calls for 60 each against 100 debt -> exactly 1 succeeds, 1 PAYMENT_EXCEEDS_DEBT
    $b1 = @{ p_household_id = $houseId; p_receiver_member_id = $m1; p_amount_minor = 60; p_reason = 'r1'; p_idempotency_key = "race-req-1-$nonce" } | ConvertTo-Json -Compress
    $b2 = @{ p_household_id = $houseId; p_receiver_member_id = $m1; p_amount_minor = 60; p_reason = 'r2'; p_idempotency_key = "race-req-2-$nonce" } | ConvertTo-Json -Compress
    $j1 = Start-Job -ScriptBlock { param($p,$u,$t,$b) ($b | & docker.exe exec -i $p curl -sS -X POST -H "Authorization: Bearer $t" -H 'Content-Type: application/json' --data-binary '@-' $u) -join "`n" } -ArgumentList $pg, "$restBase/rpc/request_settlement", $u2.access_token, $b1
    $j2 = Start-Job -ScriptBlock { param($p,$u,$t,$b) ($b | & docker.exe exec -i $p curl -sS -X POST -H "Authorization: Bearer $t" -H 'Content-Type: application/json' --data-binary '@-' $u) -join "`n" } -ArgumentList $pg, "$restBase/rpc/request_settlement", $u2.access_token, $b2
    $r1 = (Receive-Job $j1 -Wait) | ConvertFrom-Json
    $r2 = (Receive-Job $j2 -Wait) | ConvertFrom-Json
    Remove-Job $j1, $j2 -Force
    $okCount = @($r1, $r2 | Where-Object { $_.ok -eq $true }).Count
    $exceedCount = @($r1, $r2 | Where-Object { $_.ok -eq $false -and $_.code -eq 'PAYMENT_EXCEEDS_DEBT' }).Count
    Assert-T08 ($okCount -eq 1 -and $exceedCount -eq 1) 'RACE: concurrent over-reserving settlements allow exactly one'
    $winningSettlementId = if ($r1.ok) { $r1.data.settlement_id } else { $r2.data.settlement_id }

    # 2. Race: cancel_expense vs active pending settlement -> blocked with PENDING_CONFLICT
    $canRes = (Invoke-T08Request "$restBase/rpc/cancel_expense" $u1.access_token 'POST' (@{
        p_household_id = $houseId; p_expense_id = $expId; p_expected_version = 1
        p_reason = 'conflict check'; p_idempotency_key = "t08-can-conf-$nonce"
    } | ConvertTo-Json -Compress)).Json
    Assert-T08 ($canRes.ok -eq $false -and $canRes.code -eq 'PENDING_CONFLICT') 'HTTP cancel_expense blocked by active pending settlement'

    # 2b. T08-R02 HTTP: rejected counter create_expense into brand-new past month (2025-10) leaves 0 report_periods rows
    $newPerCounter = (Invoke-T08Request "$restBase/rpc/create_expense" $u2.access_token 'POST' (@{
        p_household_id = $houseId; p_payer_member_id = $m2; p_category_id = $catId
        p_amount_minor = 200; p_expense_date = '2025-10-15'; p_split_mode = 'equal'
        p_splits = @($m1, $m2); p_description = 'r02 new period'; p_idempotency_key = "t08-r02-http-$nonce"
    } | ConvertTo-Json -Compress)).Json
    $ghostPeriods = [int](Invoke-T08Sql "SELECT count(*) FROM public.report_periods WHERE household_id = '$houseId'::uuid AND period_year = 2025 AND period_month = 10;").Trim()
    Assert-T08 ($newPerCounter.ok -eq $false -and $newPerCounter.code -eq 'PENDING_CONFLICT' -and $ghostPeriods -eq 0) 'HTTP (T08-R02): rejected create_expense leaves zero report_periods side effects'

    # 3. Confirm settlement (60) -> request correction -> concurrent approve race -> exactly 1 reversal created
    $confRes = (Invoke-T08Request "$restBase/rpc/confirm_settlement" $u1.access_token 'POST' (@{
        p_household_id = $houseId; p_settlement_id = $winningSettlementId; p_idempotency_key = "t08-http-conf-$nonce"
    } | ConvertTo-Json -Compress)).Json
    Assert-T08 ($confRes.ok -eq $true -and $confRes.data.status -eq 'confirmed') 'HTTP confirm_settlement succeeds'

    $corrRes = (Invoke-T08Request "$restBase/rpc/request_settlement_correction" $u1.access_token 'POST' (@{
        p_household_id = $houseId; p_settlement_id = $winningSettlementId; p_reason = 'mistake'; p_idempotency_key = "t08-http-corr-$nonce"
    } | ConvertTo-Json -Compress)).Json
    $corrId = $corrRes.data.correction_id
    Assert-T08 ($corrRes.ok -eq $true -and $corrRes.data.reversed -eq $false) 'HTTP bilateral correction initiated with 1 approval'

    $a1 = @{ p_household_id = $houseId; p_correction_id = $corrId; p_idempotency_key = "race-app-1-$nonce" } | ConvertTo-Json -Compress
    $a2 = @{ p_household_id = $houseId; p_correction_id = $corrId; p_idempotency_key = "race-app-2-$nonce" } | ConvertTo-Json -Compress
    $ja1 = Start-Job -ScriptBlock { param($p,$u,$t,$b) ($b | & docker.exe exec -i $p curl -sS -X POST -H "Authorization: Bearer $t" -H 'Content-Type: application/json' --data-binary '@-' $u) -join "`n" } -ArgumentList $pg, "$restBase/rpc/approve_settlement_correction", $u2.access_token, $a1
    $ja2 = Start-Job -ScriptBlock { param($p,$u,$t,$b) ($b | & docker.exe exec -i $p curl -sS -X POST -H "Authorization: Bearer $t" -H 'Content-Type: application/json' --data-binary '@-' $u) -join "`n" } -ArgumentList $pg, "$restBase/rpc/approve_settlement_correction", $u2.access_token, $a2
    $ra1 = (Receive-Job $ja1 -Wait) | ConvertFrom-Json
    $ra2 = (Receive-Job $ja2 -Wait) | ConvertFrom-Json
    Remove-Job $ja1, $ja2 -Force
    $revCount = [int](Invoke-T08Sql "SELECT count(*) FROM public.settlement_reversals WHERE original_settlement_id = '$winningSettlementId'::uuid;").Trim()
    Assert-T08 ($revCount -eq 1 -and (@($ra1, $ra2 | Where-Object { $_.ok -eq $true }).Count -eq 1)) 'RACE: concurrent second approval creates exactly one reversal'

    # 4. T08-R01 RACE: concurrent request_settlement(60) vs counter create_expense(200 equal, payer=m2)
    # After both finish, reservation invariant MUST hold (no invalid pending reservation).
    # First reset u2 debt back to 100 (currently 100 after reversal in step 3).
    $raceReqBody = @{ p_household_id = $houseId; p_receiver_member_id = $m1; p_amount_minor = 60; p_reason = 'r01-req'; p_idempotency_key = "r01-race-req-$nonce" } | ConvertTo-Json -Compress
    $raceExpBody = @{
        p_household_id = $houseId; p_payer_member_id = $m2; p_category_id = $catId
        p_amount_minor = 200; p_expense_date = $today; p_split_mode = 'equal'
        p_splits = @($m1, $m2); p_description = 'r01 counter'; p_idempotency_key = "r01-race-exp-$nonce"
    } | ConvertTo-Json -Compress
    $jr1 = Start-Job -ScriptBlock { param($p,$u,$t,$b) ($b | & docker.exe exec -i $p curl -sS -X POST -H "Authorization: Bearer $t" -H 'Content-Type: application/json' --data-binary '@-' $u) -join "`n" } -ArgumentList $pg, "$restBase/rpc/request_settlement", $u2.access_token, $raceReqBody
    $jr2 = Start-Job -ScriptBlock { param($p,$u,$t,$b) ($b | & docker.exe exec -i $p curl -sS -X POST -H "Authorization: Bearer $t" -H 'Content-Type: application/json' --data-binary '@-' $u) -join "`n" } -ArgumentList $pg, "$restBase/rpc/create_expense", $u2.access_token, $raceExpBody
    $rr1 = (Receive-Job $jr1 -Wait) | ConvertFrom-Json
    $rr2 = (Receive-Job $jr2 -Wait) | ConvertFrom-Json
    Remove-Job $jr1, $jr2 -Force
    $null = Invoke-T08Sql "SELECT unisplit_security.verify_household_reservations('$houseId'::uuid);"
    $validOutcome = ($rr1.ok -eq $true -and $rr2.ok -eq $false -and $rr2.code -eq 'PENDING_CONFLICT') -or ($rr2.ok -eq $true -and $rr1.ok -eq $false -and $rr1.code -eq 'PAYMENT_EXCEEDS_DEBT')
    Assert-T08 $validOutcome 'RACE (T08-R01): create_expense vs request_settlement preserves reservation invariant'

    # Clean up step 4 winner so step 5 has a known state (u2 owes u1 100, 0 pending)
    if ($rr1.ok) {
        $null = Invoke-T08Request "$restBase/rpc/cancel_settlement" $u2.access_token 'POST' (@{ p_household_id = $houseId; p_settlement_id = $rr1.data.settlement_id; p_reason = 'cleanup'; p_idempotency_key = "r01-clean-1-$nonce" } | ConvertTo-Json -Compress)
    } else {
        $null = Invoke-T08Request "$restBase/rpc/cancel_expense" $u2.access_token 'POST' (@{ p_household_id = $houseId; p_expense_id = $rr2.data.expense_id; p_expected_version = 1; p_reason = 'cleanup'; p_idempotency_key = "r01-clean-2-$nonce" } | ConvertTo-Json -Compress)
    }

    # 5. T08-R01 RACE: approve_settlement_correction vs reverse-direction request_settlement(60)
    # u2 pays 100 to u1 (confirmed), then u2 pays 200 equal (u1 owes u2 100), u2 initiates correction on the 100 settlement.
    # Concurrently: u1 requests 60 settlement to u2 AND u1 approves the 100 reversal -> invariant MUST hold!
    $s100 = (Invoke-T08Request "$restBase/rpc/request_settlement" $u2.access_token 'POST' (@{ p_household_id = $houseId; p_receiver_member_id = $m1; p_amount_minor = 100; p_reason = 'full100'; p_idempotency_key = "r01-s100-$nonce" } | ConvertTo-Json -Compress)).Json.data.settlement_id
    $null = Invoke-T08Request "$restBase/rpc/confirm_settlement" $u1.access_token 'POST' (@{ p_household_id = $houseId; p_settlement_id = $s100; p_idempotency_key = "r01-c100-$nonce" } | ConvertTo-Json -Compress)
    $revExp = (Invoke-T08Request "$restBase/rpc/create_expense" $u2.access_token 'POST' (@{
        p_household_id = $houseId; p_payer_member_id = $m2; p_category_id = $catId
        p_amount_minor = 200; p_expense_date = $today; p_split_mode = 'equal'
        p_splits = @($m1, $m2); p_description = 'u1 owes u2 100'; p_idempotency_key = "r01-revexp-$nonce"
    } | ConvertTo-Json -Compress)).Json.data.expense_id
    $corr100 = (Invoke-T08Request "$restBase/rpc/request_settlement_correction" $u2.access_token 'POST' (@{ p_household_id = $houseId; p_settlement_id = $s100; p_reason = 'r01 race'; p_idempotency_key = "r01-corr100-$nonce" } | ConvertTo-Json -Compress)).Json.data.correction_id

    $revReqBody = @{ p_household_id = $houseId; p_receiver_member_id = $m2; p_amount_minor = 60; p_reason = 'rev-req'; p_idempotency_key = "r01-revreq-$nonce" } | ConvertTo-Json -Compress
    $revAppBody = @{ p_household_id = $houseId; p_correction_id = $corr100; p_idempotency_key = "r01-revapp-$nonce" } | ConvertTo-Json -Compress
    $jc1 = Start-Job -ScriptBlock { param($p,$u,$t,$b) ($b | & docker.exe exec -i $p curl -sS -X POST -H "Authorization: Bearer $t" -H 'Content-Type: application/json' --data-binary '@-' $u) -join "`n" } -ArgumentList $pg, "$restBase/rpc/request_settlement", $u1.access_token, $revReqBody
    $jc2 = Start-Job -ScriptBlock { param($p,$u,$t,$b) ($b | & docker.exe exec -i $p curl -sS -X POST -H "Authorization: Bearer $t" -H 'Content-Type: application/json' --data-binary '@-' $u) -join "`n" } -ArgumentList $pg, "$restBase/rpc/approve_settlement_correction", $u1.access_token, $revAppBody
    $rc1 = (Receive-Job $jc1 -Wait) | ConvertFrom-Json
    $rc2 = (Receive-Job $jc2 -Wait) | ConvertFrom-Json
    Remove-Job $jc1, $jc2 -Force
    $null = Invoke-T08Sql "SELECT unisplit_security.verify_household_reservations('$houseId'::uuid);"
    $validRevOutcome = ($rc1.ok -eq $true -and $rc2.ok -eq $false -and $rc2.code -eq 'PENDING_CONFLICT') -or ($rc2.ok -eq $true -and $rc1.ok -eq $false -and $rc1.code -eq 'PAYMENT_EXCEEDS_DEBT')
    Assert-T08 $validRevOutcome 'RACE (T08-R01): approve_settlement_correction vs reverse request_settlement preserves reservation invariant'

    # Clean up step 5 so u2 owes u1 100 again for step 6 leave test
    if ($rc1.ok) {
        $null = Invoke-T08Request "$restBase/rpc/cancel_settlement" $u1.access_token 'POST' (@{ p_household_id = $houseId; p_settlement_id = $rc1.data.settlement_id; p_reason = 'cleanup'; p_idempotency_key = "r01-clean-3-$nonce" } | ConvertTo-Json -Compress)
        $null = Invoke-T08Request "$restBase/rpc/approve_settlement_correction" $u1.access_token 'POST' (@{ p_household_id = $houseId; p_correction_id = $corr100; p_idempotency_key = "r01-clean-4-$nonce" } | ConvertTo-Json -Compress)
    }
    $null = Invoke-T08Request "$restBase/rpc/cancel_expense" $u2.access_token 'POST' (@{ p_household_id = $houseId; p_expense_id = $revExp; p_expected_version = 1; p_reason = 'cleanup'; p_idempotency_key = "r01-clean-5-$nonce" } | ConvertTo-Json -Compress)

    # 6. Joint leave_household gate: u2 cannot leave while debt=100; after cancel_expense -> debt=0 -> u2 leaves cleanly
    $leaveBlocked = (Invoke-T08Request "$restBase/rpc/leave_household" $u2.access_token 'POST' (@{
        p_household_id = $houseId; p_idempotency_key = "t08-leave-blk-$nonce"
    } | ConvertTo-Json -Compress)).Json
    $canOk = (Invoke-T08Request "$restBase/rpc/cancel_expense" $u1.access_token 'POST' (@{
        p_household_id = $houseId; p_expense_id = $expId; p_expected_version = 1
        p_reason = 'no pending now'; p_idempotency_key = "t08-can-ok-$nonce"
    } | ConvertTo-Json -Compress)).Json
    $leaveOk = (Invoke-T08Request "$restBase/rpc/leave_household" $u2.access_token 'POST' (@{
        p_household_id = $houseId; p_idempotency_key = "t08-leave-ok-$nonce"
    } | ConvertTo-Json -Compress)).Json
    Assert-T08 ($leaveBlocked.code -eq 'MEMBERSHIP_CONFLICT' -and $canOk.ok -eq $true -and $leaveOk.ok -eq $true) 'HTTP joint T05/T06/T08 flow: leave blocked with debt, succeeds after cancel_expense'

    Write-Output "T08_SETTLEMENT_INTEGRATION_PASS=$passed"
} finally {
    for ($index = $containers.Count - 1; $index -ge 0; $index--) {
        $id = $containers[$index]
        $info = (& docker.exe inspect $id 2>$null | ConvertFrom-Json)[0]
        if ($LASTEXITCODE -eq 0 -and $info.Config.Labels.'unisplit.t08' -eq $nonce -and
            $info.Name -match '^/unisplit_t08_(pg|auth|rest)_[a-f0-9]{32}$') {
            & docker.exe stop --timeout 3 $id | Out-Null
        } else {
            Write-Warning 'Unverified container was not stopped.'
        }
    }
}
