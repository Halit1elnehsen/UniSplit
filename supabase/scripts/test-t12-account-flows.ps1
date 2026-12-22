[CmdletBinding()]
param()
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$OutputEncoding = [Text.UTF8Encoding]::new($false)

if ($env:DOCKER_HOST -or $env:DOCKER_CONTEXT -or (docker.exe context show).Trim() -ne 'desktop-linux') {
    throw 'Local Docker Desktop Linux context required.'
}

$nonce = [guid]::NewGuid().ToString('N')
$containers = [System.Collections.Generic.List[string]]::new()
$pg = ''
$passed = 0

function Assert-T12([bool]$condition, [string]$name) {
    if (!$condition) { throw "FAIL: $name" }
    $script:passed++
    Write-Output "PASS [$script:passed]: $name"
}

function Start-T12Container([string]$role, [string[]]$options) {
    $name = "unisplit_t12_${role}_$nonce"
    $network = if ($role -eq 'pg') { @('--network', 'none') } else { @('--network', "container:$pg") }
    $id = (& docker.exe run -d --pull never --name $name --label "unisplit.t12=$nonce" @network @options).Trim()
    if ($LASTEXITCODE -ne 0 -or $id -notmatch '^[a-f0-9]{64}$') { throw "Isolated container $role failed to start." }
    $containers.Add($id)
    return $id
}

function Wait-Postgres {
    $clock = [Diagnostics.Stopwatch]::StartNew()
    while ($clock.Elapsed.TotalSeconds -lt 45) {
        $prior = $ErrorActionPreference
        try { $ErrorActionPreference = 'Continue'; $null = & docker.exe exec $pg pg_isready -U postgres -t 2 2>&1; $code = $LASTEXITCODE }
        finally { $ErrorActionPreference = $prior }
        if ($code -eq 0) { return }
        Start-Sleep -Milliseconds 500
    }
    throw 'PostgreSQL readiness timeout.'
}

function Wait-Http([string]$name, [string]$url) {
    $clock = [Diagnostics.Stopwatch]::StartNew()
    while ($clock.Elapsed.TotalSeconds -lt 45) {
        $prior = $ErrorActionPreference
        try { $ErrorActionPreference = 'Continue'; $null = & docker.exe exec $pg sh -c "curl -fsS --connect-timeout 1 --max-time 2 '$url' >/dev/null" 2>&1; $code = $LASTEXITCODE }
        finally { $ErrorActionPreference = $prior }
        if ($code -eq 0) { return }
        Start-Sleep -Milliseconds 500
    }
    throw "$name readiness timeout."
}

function Invoke-IsolatedAuth([string]$url, [string]$method = 'GET', [string]$body = '', [string]$bearer = '') {
    $args = @('exec', '-i', $pg, 'curl', '-sS', '-o', '/tmp/t12-resp', '-w', '%{http_code}', '--connect-timeout', '2', '--max-time', '8', '-X', $method)
    if ($bearer) { $args += @('-H', "Authorization: Bearer $bearer") }
    if ($body) { $args += @('-H', 'Content-Type: application/json', '--data-binary', '@-') }
    $args += $url
    $status = if ($body) { $body | & docker.exe @args } else { & docker.exe @args }
    if ($LASTEXITCODE -ne 0) { throw "Isolated GoTrue request failed: $method $url" }
    $raw = (& docker.exe exec $pg cat /tmp/t12-resp) -join "`n"
    $json = $null
    try { $json = $raw | ConvertFrom-Json } catch {}
    return @{ Status = [int]$status; Json = $json; Raw = $raw }
}

function Read-IsolatedOtp([string]$email) {
    $messages = (& docker.exe exec $pg curl -fsS --connect-timeout 2 --max-time 5 http://127.0.0.1:8025/api/v1/messages | ConvertFrom-Json).messages
    $msg = @($messages | Where-Object { ([string]($_.To | ConvertTo-Json -Compress)) -like "*$email*" } | Sort-Object Created -Descending | Select-Object -First 1)
    if ($msg.Count -ne 1) { throw "No Mailpit message delivered to $email." }
    $detail = & docker.exe exec $pg curl -fsS --connect-timeout 2 --max-time 5 "http://127.0.0.1:8025/api/v1/message/$($msg[0].ID)" | ConvertFrom-Json
    $text = [string]$detail.Text
    if (!$text) { $text = [string]$detail.HTML }
    $matches = [regex]::Matches($text, '(?<![0-9])[0-9]{6}(?![0-9])')
    if (!$matches.Count) { throw "No 6-digit OTP found in email for $email." }
    return $matches[$matches.Count - 1].Value
}

function Clear-IsolatedMailpit {
    $null = & docker.exe exec $pg curl -fsS -X DELETE http://127.0.0.1:8025/api/v1/messages
}

function Invoke-LocalApi([string]$url, [string]$method, [hashtable]$headers, [string]$body = '') {
    $params = @{
        Uri             = $url
        Method          = $method
        Headers         = $headers
        UseBasicParsing = $true
        TimeoutSec      = 10
    }
    if ($body) {
        $params.ContentType = 'application/json'
        $params.Body = $body
    }
    try {
        $resp = Invoke-WebRequest @params
        $json = $null
        try { $json = $resp.Content | ConvertFrom-Json } catch {}
        return @{ Status = [int]$resp.StatusCode; Json = $json; Raw = [string]$resp.Content }
    } catch {
        $webResp = $_.Exception.Response
        if ($null -eq $webResp) { throw }
        $status = [int]$webResp.StatusCode
        $reader = New-Object System.IO.StreamReader($webResp.GetResponseStream())
        $raw = $reader.ReadToEnd()
        $json = $null
        try { $json = $raw | ConvertFrom-Json } catch {}
        return @{ Status = $status; Json = $json; Raw = $raw }
    }
}

try {
    # =========================================================================
    # PART A: Isolated GoTrue + Mailpit (real 6-digit OTP password reset &
    #         secure double-confirm email change with old + new email OTPs)
    # =========================================================================
    $init = 'initdb -D /tmp/pg -A trust -U postgres --no-locale >/tmp/init.log && exec postgres -D /tmp/pg -c listen_addresses=127.0.0.1 -c unix_socket_directories=/tmp'
    $pg = Start-T12Container 'pg' @('--user', 'postgres', '--entrypoint', 'sh', '-e', 'PGHOST=/tmp', 'public.ecr.aws/supabase/postgres:17.12.0.006', '-c', $init)
    Wait-Postgres
    $null = & docker.exe exec $pg psql -U postgres -d postgres -v ON_ERROR_STOP=1 -qAt -c 'CREATE SCHEMA auth; CREATE SCHEMA extensions; CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA extensions; ALTER ROLE postgres IN DATABASE postgres SET search_path=auth,public,extensions;'
    if ($LASTEXITCODE -ne 0) { throw 'Failed to prepare isolated auth schema.' }

    $mailpit = Start-T12Container 'mailpit' @('public.ecr.aws/supabase/mailpit:v1.31.3', '--listen', '0.0.0.0:8025', '--smtp', '0.0.0.0:1025')
    Wait-Http 'Mailpit' 'http://127.0.0.1:8025/api/v1/info'

    $tpl = Start-T12Container 'template' @('python:3.12-slim', 'python3', '-m', 'http.server', '8080', '--bind', '0.0.0.0', '--directory', '/tmp')
    $otpHtml = '<!doctype html><html><body><h1>UniSplit</h1><p>Code: {{ .Token }}</p></body></html>'
    $otpHtml | & docker.exe exec -i $tpl sh -c 'cat > /tmp/otp.html'
    Wait-Http 'TemplateServer' 'http://127.0.0.1:8080/otp.html'

    $bytes = New-Object byte[] 48
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    $rng.GetBytes($bytes)
    $rng.Dispose()
    $jwt = [Convert]::ToBase64String($bytes)

    $gotrue = Start-T12Container 'gotrue' @(
        '-e', 'GOTRUE_DB_DRIVER=postgres',
        '-e', 'GOTRUE_DB_DATABASE_URL=postgres://postgres@127.0.0.1:5432/postgres?sslmode=disable',
        '-e', 'GOTRUE_API_HOST=127.0.0.1',
        '-e', 'GOTRUE_API_PORT=9998',
        '-e', 'API_EXTERNAL_URL=http://127.0.0.1:9998',
        '-e', 'GOTRUE_SITE_URL=http://127.0.0.1',
        '-e', 'GOTRUE_MAILER_AUTOCONFIRM=false',
        '-e', 'GOTRUE_MAILER_SECURE_EMAIL_CHANGE_ENABLED=true',
        '-e', 'GOTRUE_MAILER_OTP_LENGTH=6',
        '-e', 'GOTRUE_MAILER_OTP_EXP=300',
        '-e', 'GOTRUE_SMTP_HOST=127.0.0.1',
        '-e', 'GOTRUE_SMTP_PORT=1025',
        '-e', 'GOTRUE_SMTP_ADMIN_EMAIL=admin@example.invalid',
        '-e', 'GOTRUE_SMTP_SENDER_NAME=UniSplit Local',
        '-e', 'GOTRUE_SMTP_MAX_FREQUENCY=1s',
        '-e', 'GOTRUE_MAILER_TEMPLATES_CONFIRMATION=http://127.0.0.1:8080/otp.html',
        '-e', 'GOTRUE_MAILER_TEMPLATES_RECOVERY=http://127.0.0.1:8080/otp.html',
        '-e', 'GOTRUE_MAILER_TEMPLATES_EMAIL_CHANGE=http://127.0.0.1:8080/otp.html',
        '-e', 'GOTRUE_PASSWORD_MIN_LENGTH=8',
        '-e', 'GOTRUE_EXTERNAL_ANONYMOUS_USERS_ENABLED=false',
        '-e', 'GOTRUE_EXTERNAL_GOOGLE_ENABLED=false',
        '-e', "GOTRUE_JWT_SECRET=$jwt",
        '-e', 'GOTRUE_JWT_AUD=authenticated',
        '-e', 'GOTRUE_JWT_DEFAULT_GROUP_NAME=authenticated',
        '-e', 'GOTRUE_JWT_ADMIN_ROLES=service_role',
        'public.ecr.aws/supabase/gotrue:v2.199.0'
    )
    $jwt = $null
    Wait-Http 'GoTrue' 'http://127.0.0.1:9998/health'

    $oldEmail = "old-$nonce@example.invalid"
    $newEmail = "new-$nonce@example.invalid"
    $oldPass = "OldPass-$nonce"
    $newPass = "NewPass-$nonce"

    # 1. Signup + verify email
    $signup = Invoke-IsolatedAuth 'http://127.0.0.1:9998/signup' 'POST' (@{ email = $oldEmail; password = $oldPass } | ConvertTo-Json -Compress)
    Assert-T12 ($signup.Status -eq 200) 'Signup accepted by local GoTrue'
    $signupOtp = Read-IsolatedOtp $oldEmail
    $verified = Invoke-IsolatedAuth 'http://127.0.0.1:9998/verify' 'POST' (@{ type = 'email'; email = $oldEmail; token = $signupOtp } | ConvertTo-Json -Compress)
    Assert-T12 ($verified.Status -eq 200 -and [bool]$verified.Json.access_token) 'Signup 6-digit OTP confirmed'
    Clear-IsolatedMailpit

    # 2. Password reset with real 6-digit recovery OTP
    $recover = Invoke-IsolatedAuth 'http://127.0.0.1:9998/recover' 'POST' (@{ email = $oldEmail } | ConvertTo-Json -Compress)
    Assert-T12 ($recover.Status -eq 200) 'Password reset recovery email sent'
    $recoveryOtp = Read-IsolatedOtp $oldEmail
    Assert-T12 ($recoveryOtp -match '^[0-9]{6}$') 'Recovery email contains real 6-digit OTP'

    $wrongRecoveryOtp = $recoveryOtp.Substring(0, 5) + (([int]$recoveryOtp.Substring(5, 1) + 1) % 10).ToString()
    $badRecoverVerify = Invoke-IsolatedAuth 'http://127.0.0.1:9998/verify' 'POST' (@{ type = 'recovery'; email = $oldEmail; token = $wrongRecoveryOtp } | ConvertTo-Json -Compress)
    Assert-T12 ($badRecoverVerify.Status -in @(400, 403, 422)) 'Wrong recovery OTP rejected'

    $goodRecoverVerify = Invoke-IsolatedAuth 'http://127.0.0.1:9998/verify' 'POST' (@{ type = 'recovery'; email = $oldEmail; token = $recoveryOtp } | ConvertTo-Json -Compress)
    Assert-T12 ($goodRecoverVerify.Status -eq 200 -and [bool]$goodRecoverVerify.Json.access_token) 'Valid recovery OTP issues recovery session'
    $recoveryJwt = [string]$goodRecoverVerify.Json.access_token

    $updatePass = Invoke-IsolatedAuth 'http://127.0.0.1:9998/user' 'PUT' (@{ password = $newPass } | ConvertTo-Json -Compress) $recoveryJwt
    Assert-T12 ($updatePass.Status -eq 200) 'Password updated using recovery session'
    $null = Invoke-IsolatedAuth 'http://127.0.0.1:9998/logout' 'POST' '' $recoveryJwt

    $oldPassLogin = Invoke-IsolatedAuth 'http://127.0.0.1:9998/token?grant_type=password' 'POST' (@{ email = $oldEmail; password = $oldPass } | ConvertTo-Json -Compress)
    Assert-T12 ($oldPassLogin.Status -eq 400) 'Old password rejected after reset'

    $newPassLogin = Invoke-IsolatedAuth 'http://127.0.0.1:9998/token?grant_type=password' 'POST' (@{ email = $oldEmail; password = $newPass } | ConvertTo-Json -Compress)
    Assert-T12 ($newPassLogin.Status -eq 200 -and [bool]$newPassLogin.Json.access_token) 'New password login succeeds after reset'
    $activeJwt = [string]$newPassLogin.Json.access_token
    Clear-IsolatedMailpit

    # 3. Double-confirm secure email change (old + new email OTPs)
    $changeReq = Invoke-IsolatedAuth 'http://127.0.0.1:9998/user' 'PUT' (@{ email = $newEmail } | ConvertTo-Json -Compress) $activeJwt
    Assert-T12 ($changeReq.Status -eq 200) 'Secure email change request accepted'

    $newEmailOtp = Read-IsolatedOtp $newEmail
    $oldEmailOtp = Read-IsolatedOtp $oldEmail
    Assert-T12 ($newEmailOtp -match '^[0-9]{6}$' -and $oldEmailOtp -match '^[0-9]{6}$') 'Both new and current emails received 6-digit OTPs (secure double-confirm)'

    # Verify NEW email OTP first -> email MUST STILL be oldEmail until current email is also confirmed!
    $verifyNew = Invoke-IsolatedAuth 'http://127.0.0.1:9998/verify' 'POST' (@{ type = 'email_change'; email = $newEmail; token = $newEmailOtp } | ConvertTo-Json -Compress)
    Assert-T12 ($verifyNew.Status -eq 200) 'New email 6-digit OTP accepted'
    $midUser = Invoke-IsolatedAuth 'http://127.0.0.1:9998/user' 'GET' '' $activeJwt
    Assert-T12 ($midUser.Status -eq 200 -and [string]$midUser.Json.email -eq $oldEmail) 'Email does NOT change after verifying only new email (current email still required)'

    # Verify CURRENT (old) email OTP -> completes secure email change!
    $verifyOld = Invoke-IsolatedAuth 'http://127.0.0.1:9998/verify' 'POST' (@{ type = 'email_change'; email = $oldEmail; token = $oldEmailOtp } | ConvertTo-Json -Compress)
    Assert-T12 ($verifyOld.Status -eq 200) 'Current email 6-digit OTP accepted'
    $finalUser = Invoke-IsolatedAuth 'http://127.0.0.1:9998/user' 'GET' '' ([string]$verifyOld.Json.access_token)
    Assert-T12 ($finalUser.Status -eq 200 -and [string]$finalUser.Json.email -eq $newEmail) 'Email updated to new address ONLY after both old and new OTPs verified'

    # =========================================================================
    # PART B: Local Supabase Stack (http://127.0.0.1:55321) — Account Deletion
    #         & Full Session / Refresh Token / JWT Revocation Verification
    # =========================================================================
    $statusJson = (& supabase status --output json | ConvertFrom-Json)
    $apiUrl = [string]$statusJson.API_URL
    $anonKey = [string]$statusJson.ANON_KEY
    $delEmail = "delete-$nonce@example.invalid"
    $delPass = "DelPass-$nonce"

    $delSignup = Invoke-LocalApi "$apiUrl/auth/v1/signup" 'POST' @{ apikey = $anonKey } (@{
        email    = $delEmail
        password = $delPass
        data     = @{ display_name = 'Delete Target' }
    } | ConvertTo-Json -Compress)
    Assert-T12 ($delSignup.Status -eq 200 -and [bool]$delSignup.Json.access_token -and [bool]$delSignup.Json.refresh_token) 'Local stack signup issued real JWT and refresh token'
    $delJwt = [string]$delSignup.Json.access_token
    $delRefresh = [string]$delSignup.Json.refresh_token
    $authHeaders = @{ apikey = $anonKey; Authorization = "Bearer $delJwt" }

    $nameUpdate = Invoke-LocalApi "$apiUrl/rest/v1/rpc/update_my_display_name" 'POST' $authHeaders (@{ p_display_name = 'Updated Target' } | ConvertTo-Json -Compress)
    Assert-T12 ($nameUpdate.Status -eq 200 -and $nameUpdate.Json.ok -eq $true -and [string]$nameUpdate.Json.data.display_name -eq 'Updated Target') 'update_my_display_name succeeds over PostgREST'

    $deleteResp = Invoke-LocalApi "$apiUrl/rest/v1/rpc/delete_my_account" 'POST' $authHeaders (@{ p_idempotency_key = "t12-e2e-$nonce" } | ConvertTo-Json -Compress)
    Assert-T12 ($deleteResp.Status -eq 200 -and $deleteResp.Json.ok -eq $true -and $deleteResp.Json.data.deleted -eq $true) 'delete_my_account succeeds over PostgREST'

    $userAfterDelete = Invoke-LocalApi "$apiUrl/auth/v1/user" 'GET' $authHeaders
    Assert-T12 ($userAfterDelete.Status -in @(401, 403)) "Old JWT rejected by GoTrue /auth/v1/user after deletion (status=$($userAfterDelete.Status))"

    $refreshAfterDelete = Invoke-LocalApi "$apiUrl/auth/v1/token?grant_type=refresh_token" 'POST' @{ apikey = $anonKey } (@{ refresh_token = $delRefresh } | ConvertTo-Json -Compress)
    Assert-T12 ($refreshAfterDelete.Status -in @(400, 401, 403)) "Old refresh token rejected after deletion (status=$($refreshAfterDelete.Status))"

    $loginAfterDelete = Invoke-LocalApi "$apiUrl/auth/v1/token?grant_type=password" 'POST' @{ apikey = $anonKey } (@{ email = $delEmail; password = $delPass } | ConvertTo-Json -Compress)
    Assert-T12 ($loginAfterDelete.Status -in @(400, 401, 403)) "Password login rejected for deleted account (status=$($loginAfterDelete.Status))"

    $rpcAfterDelete = Invoke-LocalApi "$apiUrl/rest/v1/rpc/get_my_household" 'POST' $authHeaders '{}'
    Assert-T12 ($rpcAfterDelete.Status -eq 200 -and [string]$rpcAfterDelete.Json.code -eq 'AUTH_REQUIRED') 'Old JWT returns AUTH_REQUIRED on RPC after deletion'

    $profilesAfterDelete = Invoke-LocalApi "$apiUrl/rest/v1/profiles?select=id,display_name" 'GET' $authHeaders
    Assert-T12 ($profilesAfterDelete.Status -eq 200 -and $profilesAfterDelete.Raw.Trim() -eq '[]') 'Old JWT reads 0 rows from public.profiles after deletion'

    Write-Output "T12_LOCAL_INTEGRATION_PASS=$passed"
} finally {
    for ($i = $containers.Count - 1; $i -ge 0; $i--) {
        $id = $containers[$i]
        try {
            $info = (& docker.exe inspect $id 2>$null | ConvertFrom-Json)
            if ($info -and $info.Config.Labels.'unisplit.t12' -eq $nonce) {
                & docker.exe rm -f $id | Out-Null
            }
        } catch {}
    }
}
