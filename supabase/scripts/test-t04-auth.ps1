[CmdletBinding()]
param()

# Disposable, network-isolated PostgreSQL + GoTrue + PostgREST authentication and
# automatic profile provisioning security test suite for T04.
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

function Wait-T04Service {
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

function Invoke-T04Docker {
    param([string[]]$Arguments)
    $result = & docker.exe @Arguments
    if ($LASTEXITCODE -ne 0) { throw 'A local Docker command failed.' }
    return $result
}

function Start-T04Container {
    param([string]$Name, [string[]]$Options)
    $id = (Invoke-T04Docker -Arguments (@('run','-d','--rm','--pull','never','--name',$Name,'--label',"unisplit.t04=$nonce") + $Options)).Trim()
    if ($id -notmatch '^[a-f0-9]{64}$') { throw 'Unexpected container ID.' }
    $containers.Add($id)
    $info = (Invoke-T04Docker -Arguments @('inspect',$id) | ConvertFrom-Json)[0]
    if ($info.Config.Labels.'unisplit.t04' -ne $nonce -or @($info.Mounts).Count -ne 0 -or
        ($info.HostConfig.PortBindings -and @($info.HostConfig.PortBindings.PSObject.Properties).Count -gt 0)) {
        throw 'Container isolation verification failed.'
    }
    if ($Name -like 'unisplit_t04_pg_*' -and $info.HostConfig.NetworkMode -ne 'none') { throw 'Database network is not isolated.' }
    if ($Name -notlike 'unisplit_t04_pg_*' -and $info.HostConfig.NetworkMode -ne "container:$pg") { throw 'Service network is not isolated.' }
    return $id
}

function Invoke-T04Sql {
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

function Invoke-T04Tap {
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

function Invoke-T04Request {
    param([string]$Url, [string]$Token = '', [string]$Method = 'GET', [string]$Body = '')
    $argsList = @('exec','-i',$pg,'curl','-sS','-o','/tmp/t04-http-response','-w','%{http_code}','-X',$Method)
    if ($Token) { $argsList += @('-H',"Authorization: Bearer $Token") }
    if ($Body) { $argsList += @('-H','Content-Type: application/json','--data-binary','@-') }
    $argsList += $Url
    $status = if ($Body) { $Body | & docker.exe @argsList } else { & docker.exe @argsList }
    if ($LASTEXITCODE -ne 0) { throw 'Local HTTP request failed.' }
    $raw = Invoke-T04Docker -Arguments @('exec',$pg,'cat','/tmp/t04-http-response')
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
function Assert-T04 {
    param([bool]$Condition, [string]$Name)
    if (!$Condition) { throw "FAIL $Name" }
    $script:passed++
    Write-Output "PASS $Name"
}

try {
    $init = 'initdb -D /tmp/pg -A trust -U postgres --no-locale >/tmp/init.log && exec postgres -D /tmp/pg -c listen_addresses=127.0.0.1 -c unix_socket_directories=/tmp'
    $pg = Start-T04Container -Name "unisplit_t04_pg_$nonce" -Options @(
        '--network','none','--user','postgres','--entrypoint','sh','-e','PGHOST=/tmp',
        'public.ecr.aws/supabase/postgres:17.12.0.006','-c',$init
    )
    Wait-T04Service -Name PostgreSQL -ProbeArguments 'pg_isready -U postgres -t 2' -RetryExitCodes @(1,2)

    Invoke-T04Sql @'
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

    $null = Start-T04Container -Name "unisplit_t04_auth_$nonce" -Options @(
        '--network',"container:$pg",
        '-e','GOTRUE_DB_DRIVER=postgres',
        '-e','GOTRUE_DB_DATABASE_URL=postgres://postgres@127.0.0.1:5432/postgres?sslmode=disable',
        '-e','GOTRUE_API_HOST=127.0.0.1',
        '-e','GOTRUE_API_PORT=9999',
        '-e','API_EXTERNAL_URL=http://127.0.0.1:9999',
        '-e','GOTRUE_SITE_URL=http://127.0.0.1',
        '-e','GOTRUE_MAILER_AUTOCONFIRM=true',
        '-e','GOTRUE_PASSWORD_MIN_LENGTH=8',
        '-e','GOTRUE_EXTERNAL_ANONYMOUS_USERS_ENABLED=false',
        '-e','GOTRUE_EXTERNAL_GOOGLE_ENABLED=false',
        '-e',"GOTRUE_JWT_SECRET=$secret",
        '-e','GOTRUE_JWT_AUD=authenticated',
        '-e','GOTRUE_JWT_DEFAULT_GROUP_NAME=authenticated',
        '-e','GOTRUE_JWT_ADMIN_ROLES=service_role',
        'public.ecr.aws/supabase/gotrue:v2.199.0'
    )
    Wait-T04Service -Name GoTrue -ProbeArguments 'curl -fs --connect-timeout 1 --max-time 3 http://127.0.0.1:9999/health' -RetryExitCodes @(7,22,28,52,56)

    Invoke-T04Sql @'
CREATE OR REPLACE FUNCTION auth.uid() RETURNS uuid LANGUAGE sql STABLE SET search_path='' AS $f$
 SELECT coalesce(nullif(current_setting('request.jwt.claim.sub', true), ''), nullif(current_setting('request.jwt.claims', true), '')::jsonb ->> 'sub')::uuid
$f$;
GRANT EXECUTE ON FUNCTION auth.uid() TO anon, authenticated, authenticator;
'@ | Out-Null

    foreach ($file in (Get-ChildItem -LiteralPath (Join-Path $root 'supabase/migrations') -Filter '*.sql' | Sort-Object Name)) {
        Invoke-T04Sql (Get-Content -Raw -Encoding UTF8 -LiteralPath $file.FullName) | Out-Null
    }

    # Verify T04 profile provisioning pgTAP suite cleanly.
    Invoke-T04Tap (Join-Path $root 'supabase/tests/003_auth_profile_provisioning_pgtap.sql') 11

    $null = Start-T04Container -Name "unisplit_t04_rest_$nonce" -Options @(
        '--network',"container:$pg",
        '-e','PGRST_DB_URI=postgres://authenticator@127.0.0.1:5432/postgres',
        '-e','PGRST_DB_SCHEMAS=public',
        '-e','PGRST_DB_ANON_ROLE=anon',
        '-e','PGRST_SERVER_HOST=127.0.0.1',
        '-e','PGRST_SERVER_PORT=3000',
        '-e',"PGRST_JWT_SECRET=$secret",
        'public.ecr.aws/supabase/postgrest:v16.7'
    )
    $secret = $null
    Wait-T04Service -Name PostgREST -ProbeArguments 'curl -fs --connect-timeout 1 --max-time 3 http://127.0.0.1:3000/' -RetryExitCodes @(7,22,28,52,56)

    $authBase = 'http://127.0.0.1:9999'
    $restBase = 'http://127.0.0.1:3000'
    $email = "student-t04-$nonce@example.invalid"
    $password = "ValidPass-$nonce"

    # 1. Normal email signup (BR-001: non-.edu email accepted)
    $signupBody = @{ email = $email; password = $password } | ConvertTo-Json -Compress
    $signup = Invoke-T04Request -Url "$authBase/signup" -Method 'POST' -Body $signupBody
    Assert-T04 ($signup.Status -eq 200 -and [bool]$signup.Json.access_token -and [bool]$signup.Json.refresh_token -and $signup.Json.user.id -match '^[a-f0-9-]{36}$') 'BR-001 normal email signup issues session'
    $userId = $signup.Json.user.id

    # 2. Automatic profile provisioning verified in DB after real GoTrue signup (no manual profile INSERT)
    $profileCount = [int](Invoke-T04Sql "SELECT count(*) FROM public.profiles WHERE id = '$userId'::uuid;").Trim()
    Assert-T04 ($profileCount -eq 1) 'real GoTrue signup automatically creates public.profiles row'

    # 3. Auto-provisioned profile is readable by the owner via PostgREST and never leaks email
    $ownProfile = Invoke-T04Request -Url "$restBase/profiles?select=id,display_name" -Token $signup.Json.access_token -Method 'GET'
    Assert-T04 ($ownProfile.Status -eq 200 -and @($ownProfile.Json).Count -eq 1 -and $ownProfile.Json[0].id -eq $userId -and $ownProfile.Json[0].display_name -notlike '*@*' -and $ownProfile.Json[0].display_name -notlike "*$email*") 'authenticated user reads own auto-provisioned profile without email leak'

    # 4. Private profile column (language) remains denied via PostgREST
    $privProfile = Invoke-T04Request -Url "$restBase/profiles?select=language" -Token $signup.Json.access_token -Method 'GET'
    Assert-T04 ($privProfile.Status -eq 403) 'private profile column remains denied'

    # 5. Direct client INSERT/UPDATE/DELETE on public.profiles remain denied
    $directInsert = Invoke-T04Request -Url "$restBase/profiles" -Token $signup.Json.access_token -Method 'POST' -Body '{"display_name":"Hacked"}'
    $directUpdate = Invoke-T04Request -Url "$restBase/profiles?id=eq.$userId" -Token $signup.Json.access_token -Method 'PATCH' -Body '{"display_name":"Hacked"}'
    $directDelete = Invoke-T04Request -Url "$restBase/profiles?id=eq.$userId" -Token $signup.Json.access_token -Method 'DELETE'
    Assert-T04 ($directInsert.Status -in @(403, 404) -and $directUpdate.Status -in @(403, 404) -and $directDelete.Status -in @(403, 404)) 'direct client INSERT/UPDATE/DELETE on profiles denied'

    # 6. Auto-provisioned profile satisfies public.households(created_by) FK precondition
    $houseId = (Invoke-T04Sql "WITH h AS (INSERT INTO public.households (name, created_by) VALUES ('T04 Auto FK House', '$userId'::uuid) RETURNING id), m AS (INSERT INTO public.household_members(household_id,user_id,role) SELECT id,'$userId'::uuid,'owner' FROM h RETURNING household_id) SELECT household_id FROM m;").Trim()
    Assert-T04 ($houseId -match '^[a-f0-9-]{36}$') 'auto-provisioned profile satisfies households.created_by FK'

    # 7. Real GoTrue signup with email in metadata does not leak email to another active household member
    $memberBEmail = "member-b-t04-$nonce@example.invalid"
    $memberBBody = @{
        email = $memberBEmail
        password = $password
        data = @{
            display_name = $memberBEmail
            full_name = "Member <$memberBEmail>"
            name = $memberBEmail
        }
    } | ConvertTo-Json -Compress
    $memberBSignup = Invoke-T04Request -Url "$authBase/signup" -Method 'POST' -Body $memberBBody
    Assert-T04 ($memberBSignup.Status -eq 200 -and $memberBSignup.Json.user.id -match '^[a-f0-9-]{36}$') 'second user signup with email metadata succeeds'
    $memberBId = $memberBSignup.Json.user.id

    Invoke-T04Sql @"
INSERT INTO public.household_members (household_id, user_id, role) VALUES
 ('$houseId'::uuid, '$memberBId'::uuid, 'member');
"@ | Out-Null

    $sharedProfiles = Invoke-T04Request -Url "$restBase/profiles?select=id,display_name" -Token $signup.Json.access_token -Method 'GET'
    $memberBProfile = @($sharedProfiles.Json | Where-Object { $_.id -eq $memberBId })
    Assert-T04 (
        $sharedProfiles.Status -eq 200 -and
        @($sharedProfiles.Json).Count -eq 2 -and
        $memberBProfile.Count -eq 1 -and
        $memberBProfile[0].display_name -like 'Member *' -and
        $memberBProfile[0].display_name -notlike '*@*' -and
        $memberBProfile[0].display_name -notlike "*$memberBEmail*"
    ) 'cross-member PostgREST read cannot see email passed in auth metadata'

    # 8. Backfill path is idempotent and also rejects email-containing metadata
    $backfillEmail = "backfill-t04-$nonce@example.invalid"
    $backfillSignup = Invoke-T04Request -Url "$authBase/signup" -Method 'POST' -Body (@{
        email = $backfillEmail
        password = $password
        data = @{ display_name = $backfillEmail }
    } | ConvertTo-Json -Compress)
    $backfillUserId = $backfillSignup.Json.user.id
    Invoke-T04Sql "DELETE FROM public.profiles WHERE id = '$backfillUserId'::uuid;" | Out-Null
    $reapply = Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $root 'supabase/migrations/20261216125000_t04_auth_profile_provisioning.sql')
    Invoke-T04Sql $reapply | Out-Null
    $backfillDisplayName = (Invoke-T04Sql "SELECT display_name FROM public.profiles WHERE id = '$backfillUserId'::uuid;").Trim()
    $profileCountAfter = [int](Invoke-T04Sql "SELECT count(*) FROM public.profiles WHERE id = '$userId'::uuid;").Trim()
    Assert-T04 (
        $profileCountAfter -eq 1 -and
        $backfillDisplayName -like 'Member *' -and
        $backfillDisplayName -notlike '*@*' -and
        $backfillDisplayName -notlike "*$backfillEmail*"
    ) 'profile provisioning backfill is idempotent and blocks email metadata leakage'

    # 8. Duplicate email signup rejected
    $dupSignup = Invoke-T04Request -Url "$authBase/signup" -Method 'POST' -Body $signupBody
    Assert-T04 ($dupSignup.Status -in @(400, 422)) 'duplicate email signup rejected'

    # 9. Weak password (<8 chars) rejected
    $weakBody = @{ email = "weak-$nonce@example.invalid"; password = 'short7' } | ConvertTo-Json -Compress
    $weak = Invoke-T04Request -Url "$authBase/signup" -Method 'POST' -Body $weakBody
    Assert-T04 ($weak.Status -in @(400, 422)) 'weak password rejected'

    # 10. Wrong password sign-in rejected
    $wrongPassBody = @{ email = $email; password = 'WrongPassword123!' } | ConvertTo-Json -Compress
    $wrongPass = Invoke-T04Request -Url "$authBase/token?grant_type=password" -Method 'POST' -Body $wrongPassBody
    Assert-T04 ($wrongPass.Status -eq 400) 'invalid credentials rejected'

    # 11. Valid email/password sign-in succeeds
    $loginBody = @{ email = $email; password = $password } | ConvertTo-Json -Compress
    $login = Invoke-T04Request -Url "$authBase/token?grant_type=password" -Method 'POST' -Body $loginBody
    Assert-T04 ($login.Status -eq 200 -and [bool]$login.Json.access_token -and [bool]$login.Json.refresh_token) 'valid email sign-in returns tokens'
    $accessToken = $login.Json.access_token
    $refreshToken = $login.Json.refresh_token

    # 12. /user with valid JWT returns matching identity
    $me = Invoke-T04Request -Url "$authBase/user" -Token $accessToken -Method 'GET'
    Assert-T04 ($me.Status -eq 200 -and $me.Json.id -eq $userId -and $me.Json.email -eq $email) 'authenticated /user matches identity'

    # 13. /user without token rejected
    $noToken = Invoke-T04Request -Url "$authBase/user" -Method 'GET'
    Assert-T04 ($noToken.Status -eq 401) 'unauthenticated /user rejected'

    # 14. /user with invalid JWT rejected
    $badToken = Invoke-T04Request -Url "$authBase/user" -Token 'forged.jwt.token' -Method 'GET'
    Assert-T04 ($badToken.Status -in @(401, 403)) 'forged JWT rejected'

    # 15. Refresh token issues rotated session
    $refreshBody = @{ refresh_token = $refreshToken } | ConvertTo-Json -Compress
    $refreshed = Invoke-T04Request -Url "$authBase/token?grant_type=refresh_token" -Method 'POST' -Body $refreshBody
    Assert-T04 ($refreshed.Status -eq 200 -and [bool]$refreshed.Json.access_token -and [bool]$refreshed.Json.refresh_token -and $refreshed.Json.refresh_token -ne $refreshToken) 'refresh token rotates session'
    $rotatedAccess = $refreshed.Json.access_token
    $rotatedRefresh = $refreshed.Json.refresh_token

    # 16. Anonymous signup rejected when disabled
    $anon = Invoke-T04Request -Url "$authBase/signup" -Method 'POST' -Body '{}'
    Assert-T04 ($anon.Status -in @(400, 422)) 'anonymous signup rejected'

    # 17. Unconfigured Google ID token sign-in fails closed
    $googleBody = @{ provider = 'google'; id_token = 'synthetic.id.token' } | ConvertTo-Json -Compress
    $google = Invoke-T04Request -Url "$authBase/token?grant_type=id_token" -Method 'POST' -Body $googleBody
    Assert-T04 ($google.Status -in @(400, 422)) 'unconfigured Google ID token fails closed'

    # 18. Logout revokes active session
    $logout = Invoke-T04Request -Url "$authBase/logout" -Token $rotatedAccess -Method 'POST'
    Assert-T04 ($logout.Status -eq 204) 'global logout succeeds'

    # 19. Revoked access token rejected on /user
    $afterLogout = Invoke-T04Request -Url "$authBase/user" -Token $rotatedAccess -Method 'GET'
    Assert-T04 ($afterLogout.Status -in @(401, 403)) 'revoked access token rejected after logout'

    # 20. Revoked refresh token rejected
    $revokedRefreshBody = @{ refresh_token = $rotatedRefresh } | ConvertTo-Json -Compress
    $afterLogoutRefresh = Invoke-T04Request -Url "$authBase/token?grant_type=refresh_token" -Method 'POST' -Body $revokedRefreshBody
    Assert-T04 ($afterLogoutRefresh.Status -in @(400, 401)) 'revoked refresh token rejected after logout'

    Write-Output "T04_AUTH_SECURITY_PASS=$passed"
} finally {
    for ($index = $containers.Count - 1; $index -ge 0; $index--) {
        $id = $containers[$index]
        $info = (& docker.exe inspect $id 2>$null | ConvertFrom-Json)[0]
        if ($LASTEXITCODE -eq 0 -and $info.Config.Labels.'unisplit.t04' -eq $nonce -and
            $info.Name -match '^/unisplit_t04_(pg|auth|rest)_[a-f0-9]{32}$') {
            & docker.exe stop --timeout 3 $id | Out-Null
        } else {
            Write-Warning 'Unverified container was not stopped.'
        }
    }
}
