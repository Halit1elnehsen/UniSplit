[CmdletBinding()]
param()

# A disposable, network-isolated Supabase Auth + PostgREST integration test.
# No host ports, bind mounts, cloud credentials or existing database are used.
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
# Run readiness probes without PowerShell's native stderr handling. Windows
# PowerShell 5.1 can otherwise turn an expected connection refusal into a
# terminating NativeCommandError when ErrorActionPreference is Stop.
function Wait-T03Service {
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
        # Arguments are fixed probe commands and the validated container ID.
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

function Invoke-T03Docker {
    param([string[]]$Arguments)
    $result = & docker.exe @Arguments
    if ($LASTEXITCODE -ne 0) { throw 'A local Docker command failed.' }
    return $result
}
function Start-T03Container {
    param([string]$Name, [string[]]$Options)
    $id = (Invoke-T03Docker -Arguments (@('run','-d','--rm','--pull','never','--name',$Name,'--label',"unisplit.t03=$nonce") + $Options)).Trim()
    if ($id -notmatch '^[a-f0-9]{64}$') { throw 'Unexpected container ID.' }
    $containers.Add($id)
    $info = (Invoke-T03Docker -Arguments @('inspect',$id) | ConvertFrom-Json)[0]
    if ($info.Config.Labels.'unisplit.t03' -ne $nonce -or @($info.Mounts).Count -ne 0 -or
        ($info.HostConfig.PortBindings -and @($info.HostConfig.PortBindings.PSObject.Properties).Count -gt 0)) {
        throw 'Container isolation verification failed.'
    }
    if ($Name -like 'unisplit_t03_pg_*' -and $info.HostConfig.NetworkMode -ne 'none') { throw 'Database network is not isolated.' }
    if ($Name -notlike 'unisplit_t03_pg_*' -and $info.HostConfig.NetworkMode -ne "container:$pg") { throw 'Service network is not isolated.' }
    return $id
}
function Invoke-T03Sql {
    param([string]$Sql, [string]$Database = 'postgres')
    $result = $Sql | & docker.exe exec -i $pg psql -U postgres -d $Database -v ON_ERROR_STOP=1 -qAt 2>&1
    if ($LASTEXITCODE -ne 0) { throw "Local SQL failed: $($result -join ' ')" }
    return $result
}
function Invoke-T03Tap {
    param([string]$Path, [int]$Expected)
    $output = Get-Content -Raw -Encoding UTF8 -LiteralPath $Path | & docker.exe exec -i $pg psql -U postgres -v ON_ERROR_STOP=1 -qAt -c 'SET search_path=public,extensions' -f - 2>&1
    $exitCode = $LASTEXITCODE
    $ok = @($output | Where-Object { $_ -match '^ok [0-9]+' }).Count
    $bad = @($output | Where-Object { $_ -match '^not ok|^ERROR|^psql:.*ERROR' })
    if ($exitCode -ne 0 -or $ok -ne $Expected -or $bad.Count -gt 0) {
        throw "pgTAP failed: exit=$exitCode pass=$ok fail=$($bad.Count) $($bad -join '; ')"
    }
    Write-Output "PGTAP $([IO.Path]::GetFileName($Path)) pass=$ok exit=$exitCode"
}
function Invoke-T03Request {
    param([string]$Url, [string]$Token = '', [string]$Method = 'GET', [string]$Body = '')
    $argsList = @('exec','-i',$pg,'curl','-sS','-o','/tmp/t03-http-response','-w','%{http_code}','-X',$Method)
    if ($Token) { $argsList += @('-H',"Authorization: Bearer $Token") }
    if ($Body) { $argsList += @('-H','Content-Type: application/json','--data-binary','@-') }
    $argsList += $Url
    $status = if ($Body) { $Body | & docker.exe @argsList } else { & docker.exe @argsList }
    if ($LASTEXITCODE -ne 0) { throw 'Local HTTP request failed.' }
    $raw = Invoke-T03Docker -Arguments @('exec',$pg,'cat','/tmp/t03-http-response')
    $json = $null
    if ($raw) { try { $json = ($raw -join "`n") | ConvertFrom-Json } catch { throw 'Invalid JSON response.' } }
    return @{ Status = [int]$status; Json = $json }
}
$passed = 0
function Assert-T03 {
    param([bool]$Condition, [string]$Name)
    if (!$Condition) { throw "FAIL $Name" }
    $script:passed++
    Write-Output "PASS $Name"
}
try {
    $init = 'initdb -D /tmp/pg -A trust -U postgres --no-locale >/tmp/init.log && exec postgres -D /tmp/pg -c listen_addresses=127.0.0.1 -c unix_socket_directories=/tmp'
    $pg = Start-T03Container -Name "unisplit_t03_pg_$nonce" -Options @('--network','none','--user','postgres','--entrypoint','sh','-e','PGHOST=/tmp','public.ecr.aws/supabase/postgres:17.12.0.006','-c',$init)
    Wait-T03Service -Name PostgreSQL -ProbeArguments 'pg_isready -U postgres -t 2' -RetryExitCodes @(1,2)
    Invoke-T03Sql @'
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
    $auth = Start-T03Container -Name "unisplit_t03_auth_$nonce" -Options @(
        '--network',"container:$pg",
        '-e','GOTRUE_DB_DRIVER=postgres',
        '-e','GOTRUE_DB_DATABASE_URL=postgres://postgres@127.0.0.1:5432/postgres?sslmode=disable',
        '-e','GOTRUE_API_HOST=127.0.0.1','-e','GOTRUE_API_PORT=9999',
        '-e','API_EXTERNAL_URL=http://127.0.0.1:9999','-e','GOTRUE_SITE_URL=http://127.0.0.1',
        '-e','GOTRUE_MAILER_AUTOCONFIRM=true','-e',"GOTRUE_JWT_SECRET=$secret",
        '-e','GOTRUE_JWT_AUD=authenticated','-e','GOTRUE_JWT_DEFAULT_GROUP_NAME=authenticated',
        '-e','GOTRUE_JWT_ADMIN_ROLES=service_role','public.ecr.aws/supabase/gotrue:v2.199.0')
    Wait-T03Service -Name GoTrue -ProbeArguments 'curl -fs --connect-timeout 1 --max-time 3 http://127.0.0.1:9999/health' -RetryExitCodes @(7,22,28,52,56)
    Invoke-T03Sql @'
CREATE OR REPLACE FUNCTION auth.uid() RETURNS uuid LANGUAGE sql STABLE SET search_path='' AS $f$
 SELECT coalesce(nullif(current_setting('request.jwt.claim.sub', true), ''), nullif(current_setting('request.jwt.claims', true), '')::jsonb ->> 'sub')::uuid
$f$;
GRANT EXECUTE ON FUNCTION auth.uid() TO anon, authenticated, authenticator;
'@ | Out-Null
    foreach ($file in (Get-ChildItem -LiteralPath (Join-Path $root 'supabase/migrations') -Filter '*.sql' | Sort-Object Name)) {
        Invoke-T03Sql (Get-Content -Raw -Encoding UTF8 -LiteralPath $file.FullName) | Out-Null
    }
    Invoke-T03Tap (Join-Path $root 'supabase/tests/001_core_schema_pgtap.sql') 57
    Invoke-T03Tap (Join-Path $root 'supabase/tests/002_rls_security_pgtap.sql') 28
    $rest = Start-T03Container -Name "unisplit_t03_rest_$nonce" -Options @(
        '--network',"container:$pg",
        '-e','PGRST_DB_URI=postgres://authenticator@127.0.0.1:5432/postgres',
        '-e','PGRST_DB_SCHEMAS=public','-e','PGRST_DB_ANON_ROLE=anon',
        '-e','PGRST_SERVER_HOST=127.0.0.1','-e','PGRST_SERVER_PORT=3000',
        '-e',"PGRST_JWT_SECRET=$secret",'public.ecr.aws/supabase/postgrest:v16.7')
    $secret = $null
    Wait-T03Service -Name PostgREST -ProbeArguments 'curl -fs --connect-timeout 1 --max-time 3 http://127.0.0.1:3000/' -RetryExitCodes @(7,22,28,52,56)

    $users = @()
    for ($i=1; $i -le 4; $i++) {
        $body = @{ email="synthetic-t03-$i@example.invalid"; password="LocalTest-$nonce" } | ConvertTo-Json -Compress
        $signup = Invoke-T03Request -Url 'http://127.0.0.1:9999/signup' -Method 'POST' -Body $body
        if ($signup.Status -ne 200 -or !$signup.Json.access_token -or $signup.Json.user.id -notmatch '^[a-f0-9-]{36}$') {
            throw 'Local Auth signup failed.'
        }
        $users += @{ Id=$signup.Json.user.id; Token=$signup.Json.access_token }
    }
    Assert-T03 ($users.Count -eq 4) 'real Auth issued four user sessions'
    $fixture = @"
BEGIN;
INSERT INTO public.profiles (id,display_name) VALUES
 ('$($users[0].Id)','Synthetic A'),('$($users[1].Id)','Synthetic Former'),
 ('$($users[2].Id)','Synthetic B'),('$($users[3].Id)','Synthetic New')
ON CONFLICT (id) DO UPDATE SET display_name = EXCLUDED.display_name;
INSERT INTO public.households (id,name,created_by) VALUES
 (md5('t03-h1')::uuid,'House A','$($users[0].Id)'),
 (md5('t03-h2')::uuid,'House B','$($users[2].Id)');
INSERT INTO public.household_members (id,household_id,user_id,role,joined_at,left_at) VALUES
 (md5('t03-m1')::uuid,md5('t03-h1')::uuid,'$($users[0].Id)','owner','2026-01-01',NULL),
 (md5('t03-m2')::uuid,md5('t03-h1')::uuid,'$($users[1].Id)','member','2026-01-01','2026-02-01'),
 (md5('t03-m3')::uuid,md5('t03-h2')::uuid,'$($users[2].Id)','owner','2026-01-01',NULL),
 (md5('t03-m4')::uuid,md5('t03-h1')::uuid,'$($users[3].Id)','member','2026-03-01',NULL);
INSERT INTO public.expenses (id,household_id,created_by_member_id,current_revision_id) VALUES
 (md5('t03-e1')::uuid,md5('t03-h1')::uuid,md5('t03-m1')::uuid,md5('t03-r2')::uuid),
 (md5('t03-e2')::uuid,md5('t03-h2')::uuid,md5('t03-m3')::uuid,md5('t03-r3')::uuid);
INSERT INTO public.expense_revisions
 (id,household_id,expense_id,version,payer_member_id,amount_minor,category_id,expense_date,changed_by_member_id,status,created_at)
SELECT md5('t03-r' || n)::uuid,md5('t03-h' || CASE WHEN n=3 THEN 2 ELSE 1 END)::uuid,
 md5('t03-e' || CASE WHEN n=3 THEN 2 ELSE 1 END)::uuid,CASE WHEN n=2 THEN 2 ELSE 1 END,
 md5('t03-m' || CASE WHEN n=3 THEN 3 ELSE 1 END)::uuid,100,
 (SELECT id FROM public.categories WHERE code='groceries'),DATE '2026-01-15',
 md5('t03-m' || CASE WHEN n=3 THEN 3 ELSE 1 END)::uuid,'active',
 CASE WHEN n=2 THEN TIMESTAMPTZ '2026-03-02' ELSE TIMESTAMPTZ '2026-01-15' END
FROM generate_series(1,3) n;
INSERT INTO public.expense_splits (household_id,revision_id,member_id,amount_minor) VALUES
 (md5('t03-h1')::uuid,md5('t03-r1')::uuid,md5('t03-m2')::uuid,100),
 (md5('t03-h1')::uuid,md5('t03-r2')::uuid,md5('t03-m4')::uuid,100),
 (md5('t03-h2')::uuid,md5('t03-r3')::uuid,md5('t03-m3')::uuid,100);
INSERT INTO public.settlements (id,household_id,payer_member_id,receiver_member_id,amount_minor,status) VALUES (md5('t03-s1')::uuid,md5('t03-h1')::uuid,md5('t03-m4')::uuid,md5('t03-m1')::uuid,100,'pending');
INSERT INTO public.notifications (household_id,recipient_member_id,event_type,entity_id,event_key,created_at) VALUES
 (md5('t03-h1')::uuid,md5('t03-m1')::uuid,'test',md5('t03-e1')::uuid,'n1','2026-01-15'),
 (md5('t03-h1')::uuid,md5('t03-m2')::uuid,'test',md5('t03-e1')::uuid,'n2','2026-01-15'),
 (md5('t03-h1')::uuid,md5('t03-m2')::uuid,'test',md5('t03-e1')::uuid,'n3','2026-03-02');
COMMIT;
"@
    Invoke-T03Sql $fixture | Out-Null
    $base = 'http://127.0.0.1:3000'
    $houseA = (Invoke-T03Sql "SELECT md5('t03-h1')::uuid;").Trim()
    $houseB = (Invoke-T03Sql "SELECT md5('t03-h2')::uuid;").Trim()
    $r = Invoke-T03Request "$base/expenses?select=id,household_id" $users[0].Token
    Assert-T03 ($r.Status -eq 200 -and @($r.Json).Count -eq 1 -and $r.Json.household_id -eq $houseA) 'active A sees only A expenses'
    $r = Invoke-T03Request "$base/expenses?select=id,household_id" $users[2].Token
    Assert-T03 ($r.Status -eq 200 -and @($r.Json).Count -eq 1 -and $r.Json.household_id -eq $houseB) 'active B sees only B expenses'
    $historicalId = (Invoke-T03Sql "SELECT md5('t03-r1')::uuid;").Trim()
    $r = Invoke-T03Request "$base/expense_revisions?select=id" $users[1].Token
    Assert-T03 ($r.Status -eq 200 -and @($r.Json).Count -eq 1 -and $r.Json.id -eq $historicalId) 'departed member sees only participated historical revision'
    $r = Invoke-T03Request "$base/expenses?select=id" $users[1].Token
    Assert-T03 ($r.Status -eq 200 -and @($r.Json).Count -eq 0) 'departed member cannot see current expense pointers'
    $r = Invoke-T03Request "$base/expense_splits?select=id" $users[1].Token
    Assert-T03 ($r.Status -eq 200 -and @($r.Json).Count -eq 1) 'departed member sees only own historical split'
    $r = Invoke-T03Request "$base/notifications?select=id" $users[1].Token
    Assert-T03 ($r.Status -eq 200 -and @($r.Json).Count -eq 1) 'departed notifications exclude post-departure events'
    $r = Invoke-T03Request "$base/notifications?select=id" $users[0].Token
    Assert-T03 ($r.Status -eq 200 -and @($r.Json).Count -eq 1) 'notifications limited to recipient'
    $r = Invoke-T03Request "$base/profiles?select=id,display_name" $users[0].Token
    Assert-T03 ($r.Status -eq 200 -and @($r.Json).Count -eq 2) 'only active shared profile names visible'
    $r = Invoke-T03Request "$base/profiles?select=language" $users[0].Token
    Assert-T03 ($r.Status -eq 403) 'private profile columns denied'
    $r = Invoke-T03Request "$base/invitations?select=*" $users[0].Token
    Assert-T03 ($r.Status -in @(403,404)) 'invitation tokens denied'
    $r = Invoke-T03Request "$base/expenses?select=id"
    Assert-T03 ($r.Status -in @(401,403)) 'anonymous request denied'
    $r = Invoke-T03Request "$base/expenses?select=id" 'invalid-token'
    Assert-T03 ($r.Status -eq 401) 'invalid JWT denied'
    foreach ($table in @('profiles','households','household_members','invitations','categories','category_translations','expenses','expense_revisions','expense_splits','settlements','settlement_corrections','correction_approvals','settlement_reversals','report_periods','expense_period_postings','audit_logs','idempotency_keys','notifications')) {
        $r = Invoke-T03Request "$base/$table" $users[0].Token 'POST' '{}'
        Assert-T03 ($r.Status -in @(403,404)) "direct INSERT denied on $table"
    }
    $expenseId = (Invoke-T03Sql "SELECT md5('t03-e1')::uuid;").Trim()
    $r = Invoke-T03Request "$base/expenses?id=eq.$expenseId" $users[0].Token 'PATCH' '{"current_revision_id":null}'
    Assert-T03 ($r.Status -in @(403,404)) 'direct financial UPDATE denied'
    $settlementId = (Invoke-T03Sql "SELECT md5('t03-s1')::uuid;").Trim()
    $r = Invoke-T03Request "$base/settlements?id=eq.$settlementId" $users[0].Token 'DELETE'
    Assert-T03 ($r.Status -in @(403,404)) 'direct financial DELETE denied'
    $r = Invoke-T03Request "$base/rpc/get_monthly_report" $users[0].Token 'POST' '{}'
    Assert-T03 ($r.Status -in @(401,403,404)) 'future RPC remains closed'
    Write-Output "T03_AUTH_INTEGRATION_PASS=$passed"
    . (Join-Path $root 'supabase/scripts/test-t05-http.ps1')
    . (Join-Path $root 'supabase/scripts/test-t07-http.ps1')
} finally {
    # Stop only containers created and labelled by this invocation.
    for ($index=$containers.Count-1; $index -ge 0; $index--) {
        $id = $containers[$index]
        $info = (& docker.exe inspect $id 2>$null | ConvertFrom-Json)[0]
        if ($LASTEXITCODE -eq 0 -and $info.Config.Labels.'unisplit.t03' -eq $nonce -and
            $info.Name -match '^/unisplit_t03_(pg|auth|rest)_[a-f0-9]{32}$') {
            & docker.exe stop --timeout 3 $id | Out-Null
        } else { Write-Warning 'Unverified container was not stopped.' }
    }
}
