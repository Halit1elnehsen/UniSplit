[CmdletBinding()]
param()
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$OutputEncoding = [Text.UTF8Encoding]::new($false)
if ($env:DOCKER_HOST -or $env:DOCKER_CONTEXT -or (docker.exe context show).Trim() -ne 'desktop-linux') { throw 'Local Docker Desktop Linux context required.' }
$nonce = [guid]::NewGuid().ToString('N')
$containers = [System.Collections.Generic.List[string]]::new()
$pg = ''
$passed = 0
function Start-OTPContainer([string]$role, [string[]]$options) {
    $name = "unisplit_t09otp_${role}_$nonce"
    $network = if ($role -eq 'pg') { @('--network','none') } else { @('--network',"container:$pg") }
    $id = (& docker.exe run -d --pull never --name $name --label "unisplit.t09otp=$nonce" @network @options).Trim()
    if ($LASTEXITCODE -ne 0 -or $id -notmatch '^[a-f0-9]{64}$') { throw 'Isolated local container failed to start.' }
    $containers.Add($id)
    $info = (& docker.exe inspect $id | ConvertFrom-Json)[0]
    $expected = if ($role -eq 'pg') { 'none' } else { "container:$pg" }
    if ($info.Config.Labels.'unisplit.t09otp' -ne $nonce -or $info.HostConfig.NetworkMode -ne $expected -or @($info.Mounts).Count -ne 0 -or ($info.HostConfig.PortBindings -and @($info.HostConfig.PortBindings.PSObject.Properties).Count -gt 0)) { throw 'Container isolation check failed.' }
    return $id
}
function Wait-Postgres {
    $clock=[Diagnostics.Stopwatch]::StartNew(); $last=0
    while ($clock.Elapsed.TotalSeconds -lt 45) {
        $priorPreference=$ErrorActionPreference
        try { $ErrorActionPreference='Continue'; $null=& docker.exe exec $pg pg_isready -U postgres -t 2 2>&1; $last=$LASTEXITCODE }
        finally { $ErrorActionPreference=$priorPreference }
        if ($last -eq 0) { return }; if ($last -notin @(1,2)) { throw 'PostgreSQL readiness failed permanently.' }; Start-Sleep -Milliseconds 500
    }
    throw "PostgreSQL readiness timeout ($last)."
}
function Wait-OTP([string]$name,[string]$url) {
    $timer = [Diagnostics.Stopwatch]::StartNew(); $last = ''
    while ($timer.Elapsed.TotalSeconds -lt 45) {
        $priorPreference = $ErrorActionPreference
        try { $ErrorActionPreference = 'Continue'; $out = & docker.exe exec $pg sh -c "curl -fsS --connect-timeout 1 --max-time 2 '$url' >/dev/null" 2>&1; $code = $LASTEXITCODE }
        finally { $ErrorActionPreference = $priorPreference }
        if ($code -eq 0) { return }; if ($code -notin @(7,22,28,52,56)) { throw 'OTP service readiness failed permanently.' }; $last = $code; Start-Sleep -Milliseconds 500
    }
    throw "$name readiness timeout ($last)."
}
function Request-OTP([string]$url,[string]$method='GET',[string]$body='') {
    $args = @('exec','-i',$pg,'curl','-sS','-o','/tmp/otp-response','-w','%{http_code}','--connect-timeout','2','--max-time','8','-X',$method)
    if ($body) { $args += @('-H','Content-Type: application/json','--data-binary','@-') }; $args += $url
    $status = if ($body) { $body | & docker.exe @args } else { & docker.exe @args }; if ($LASTEXITCODE -ne 0) { throw 'Local Auth request failed.' }
    $raw = (& docker.exe exec $pg cat /tmp/otp-response) -join "`n"; $json=$null; try { $json=$raw | ConvertFrom-Json } catch {}
    return @{ Status=[int]$status; Json=$json }
}
function Assert-OTP([bool]$condition,[string]$name) { if (!$condition) { throw "FAIL $name" }; $script:passed++; Write-Output "PASS $name" }
function Read-OTP([string]$email) {
    $messages = (& docker.exe exec $pg curl -fsS --connect-timeout 2 --max-time 5 http://127.0.0.1:8025/api/v1/messages | ConvertFrom-Json).messages
    $msg = @($messages | Where-Object { ([string]($_.To | ConvertTo-Json -Compress)) -like "*$email*" } | Sort-Object Created -Descending | Select-Object -First 1)
    if ($msg.Count -ne 1) { throw 'GoTrue did not deliver an email to the local mail sink.' }
    $detail = & docker.exe exec $pg curl -fsS --connect-timeout 2 --max-time 5 "http://127.0.0.1:8025/api/v1/message/$($msg[0].ID)" | ConvertFrom-Json
    $text = [string]$detail.Text; if (!$text) { $text=[string]$detail.HTML }
    $matches=[regex]::Matches($text,'(?<![0-9])[0-9]{6}(?![0-9])')
    if (!$matches.Count) { throw 'Local confirmation template did not render a six-digit OTP.' }
    return $matches[$matches.Count-1].Value
}

try {
    $init = 'initdb -D /tmp/pg -A trust -U postgres --no-locale >/tmp/init.log && exec postgres -D /tmp/pg -c listen_addresses=127.0.0.1 -c unix_socket_directories=/tmp'
    $pg = Start-OTPContainer 'pg' @('--user','postgres','--entrypoint','sh','-e','PGHOST=/tmp','public.ecr.aws/supabase/postgres:17.12.0.006','-c',$init)
    Wait-Postgres
    $null = & docker.exe exec $pg psql -U postgres -d postgres -v ON_ERROR_STOP=1 -qAt -c 'CREATE SCHEMA auth; CREATE SCHEMA extensions; CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA extensions; ALTER ROLE postgres IN DATABASE postgres SET search_path=auth,public,extensions;'
    if ($LASTEXITCODE -ne 0) { throw 'Could not prepare local Auth schema.' }
    $mailpit=Start-OTPContainer 'mailpit' @('public.ecr.aws/supabase/mailpit:v1.31.3','--listen','0.0.0.0:8025','--smtp','0.0.0.0:1025'); Wait-OTP 'Mailpit' 'http://127.0.0.1:8025/api/v1/info'
    $templateContainer=Start-OTPContainer 'template' @('python:3.12-slim','python3','-m','http.server','8080','--bind','0.0.0.0','--directory','/tmp')
    $template='<!doctype html><html><body><h1>UniSplit</h1><p>Your code: {{ .Token }}</p></body></html>'
    $template | & docker.exe exec -i $templateContainer sh -c 'cat > /tmp/confirmation.html'
    if ($LASTEXITCODE -ne 0) { throw 'Could not create isolated local confirmation template.' }
    Wait-OTP 'TemplateServer' 'http://127.0.0.1:8080/confirmation.html'
    $bytes=New-Object byte[] 48; $rng=[Security.Cryptography.RandomNumberGenerator]::Create(); $rng.GetBytes($bytes); $rng.Dispose(); $jwt=[Convert]::ToBase64String($bytes)
    $gotrue=Start-OTPContainer 'gotrue' @('-e','GOTRUE_DB_DRIVER=postgres','-e','GOTRUE_DB_DATABASE_URL=postgres://postgres@127.0.0.1:5432/postgres?sslmode=disable','-e','GOTRUE_API_HOST=127.0.0.1','-e','GOTRUE_API_PORT=9998','-e','API_EXTERNAL_URL=http://127.0.0.1:9998','-e','GOTRUE_SITE_URL=http://127.0.0.1','-e','GOTRUE_MAILER_AUTOCONFIRM=false','-e','GOTRUE_MAILER_OTP_LENGTH=6','-e','GOTRUE_MAILER_OTP_EXP=300','-e','GOTRUE_SMTP_HOST=127.0.0.1','-e','GOTRUE_SMTP_PORT=1025','-e','GOTRUE_SMTP_ADMIN_EMAIL=admin@example.invalid','-e','GOTRUE_SMTP_SENDER_NAME=UniSplit Local','-e','GOTRUE_SMTP_MAX_FREQUENCY=1s','-e','GOTRUE_MAILER_TEMPLATES_CONFIRMATION=http://127.0.0.1:8080/confirmation.html','-e','GOTRUE_PASSWORD_MIN_LENGTH=8','-e','GOTRUE_EXTERNAL_ANONYMOUS_USERS_ENABLED=false','-e','GOTRUE_EXTERNAL_GOOGLE_ENABLED=false','-e',"GOTRUE_JWT_SECRET=$jwt",'-e','GOTRUE_JWT_AUD=authenticated','-e','GOTRUE_JWT_DEFAULT_GROUP_NAME=authenticated','-e','GOTRUE_JWT_ADMIN_ROLES=service_role','public.ecr.aws/supabase/gotrue:v2.199.0')
    $jwt=$null
    $gotrueState = (& docker.exe inspect $gotrue --format '{{.State.Status}} {{.State.ExitCode}}').Trim(); if ($gotrueState.StartsWith('exited')) { throw 'Local GoTrue exited during startup (see isolated container state).'}; Wait-OTP 'GoTrue' 'http://127.0.0.1:9998/health'
    $email="otp-$nonce@example.invalid"; $password="ValidLocal-$nonce"
    $signup=Request-OTP 'http://127.0.0.1:9998/signup' 'POST' (@{email=$email;password=$password}|ConvertTo-Json -Compress)
    $returnedEmail=[string]$signup.Json.email; if ($signup.Json.PSObject.Properties['user']) { $returnedEmail=[string]$signup.Json.user.email }; $signupHasSession=$signup.Json.PSObject.Properties['access_token'] -ne $null; Assert-OTP ($signup.Status -eq 200 -and $returnedEmail -eq $email -and !$signupHasSession) 'unconfirmed signup creates no session'
    $otp=Read-OTP $email; Assert-OTP ($otp -match '^[0-9]{6}$') 'signup confirmation is six digits'
    $tail=[int]$otp.Substring(5,1); $wrong=$otp.Substring(0,5)+(($tail+1)%10).ToString()
    $bad=Request-OTP 'http://127.0.0.1:9998/verify' 'POST' (@{type='email';email=$email;token=$wrong}|ConvertTo-Json -Compress)
    $badHasSession=$bad.Json.PSObject.Properties['access_token'] -ne $null; Write-Output "Wrong-code status=$($bad.Status), session=$badHasSession"; Assert-OTP ($bad.Status -in @(400,403,422) -and !$badHasSession) 'incorrect OTP does not authenticate'
    $resend=Request-OTP 'http://127.0.0.1:9998/resend' 'POST' (@{type='signup';email=$email}|ConvertTo-Json -Compress)
    Assert-OTP ($resend.Status -eq 200) 'GoTrue signup OTP resend succeeds'
    $newOtp=Read-OTP $email; Assert-OTP ($newOtp -match '^[0-9]{6}$') 'resent confirmation remains six digits'
    $verified=Request-OTP 'http://127.0.0.1:9998/verify' 'POST' (@{type='email';email=$email;token=$newOtp}|ConvertTo-Json -Compress)
    $verifiedUser=$verified.Json.user; Assert-OTP ($verified.Status -eq 200 -and [bool]$verified.Json.access_token -and [bool]$verifiedUser.email_confirmed_at) 'valid OTP confirms email and issues session'
    $replay=Request-OTP 'http://127.0.0.1:9998/verify' 'POST' (@{type='email';email=$email;token=$newOtp}|ConvertTo-Json -Compress)
    $replayHasSession=$replay.Json.PSObject.Properties['access_token'] -ne $null; Assert-OTP ($replay.Status -in @(400,403,422) -and !$replayHasSession) 'confirmed OTP cannot be replayed'
    Write-Output "T09_AUTH_OTP_PASS=$passed"
} catch {
    Write-Output "T09 OTP integration failed: $($_.Exception.Message)"
    foreach ($id in $containers) { $state = & docker.exe inspect $id --format '{{.Name}} {{.State.Status}} {{.State.ExitCode}}' 2>$null; if ($LASTEXITCODE -eq 0) { Write-Output "Local container state: $state" } }
    throw
} finally {
    for ($i=$containers.Count-1; $i -ge 0; $i--) {
        $id=$containers[$i]; $inspect=@(); $inspectCode=1
        try { $inspect = & docker.exe inspect $id 2>$null; $inspectCode = $LASTEXITCODE } catch { $inspectCode=1 }
        if ($inspectCode -eq 0) {
            $info=$inspect | ConvertFrom-Json
            if ($info.Config.Labels.'unisplit.t09otp' -eq $nonce -and $info.Name -match '^/unisplit_t09otp_(pg|gotrue|mailpit|template)_[a-f0-9]{32}$') { & docker.exe rm -f $id | Out-Null }
            else { Write-Warning 'Unverified local test container was not removed.' }
        }
    }
}
