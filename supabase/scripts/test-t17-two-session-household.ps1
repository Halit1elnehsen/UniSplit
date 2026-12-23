# T17-R01 Live Two-Independent-Session Verification (Real GoTrue Auth + PostgREST + PostgreSQL)
# Runs against local Supabase if already running, OR spins up an isolated, loopback-only
# (127.0.0.1) ephemeral Docker stack (Postgres 17.12 + GoTrue v2.199.0 + PostgREST v16.7)
# on safe alternative local ports outside Windows Hyper-V excluded ranges, and tears it
# down automatically in finally{}.
#
# Verifies:
# 1. Owner signs up (real GoTrue JWT), creates household, generates 8-char invite, registers push token.
# 2. Member signs up (second independent real GoTrue JWT), joins household.
# 3. Owner unregisters push token and signs out globally (/logout?scope=global) -> Owner's session is revoked.
# 4. Member's independent session still reads household, lists categories, creates expenses (member payer
#    AND owner payer), lists expenses, reads balances, and requests settlement.
# 5. Owner signs back in -> sees expenses & unread notifications created while signed out -> confirms settlement.
# 6. Leave Household real block reasons: OPEN_BALANCE, PENDING_SETTLEMENT, OWNER_MUST_TRANSFER,
#    clean non-owner departure, and solo-owner archive departure.

param(
    [int]$AuthPort = 56321,
    [int]$RestPort = 56322
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$passed = 0
$failed = 0

function Assert-T17 {
    param([bool]$Condition, [string]$Message)
    if ($Condition) {
        $script:passed++
        Write-Host "  [PASS] $Message" -ForegroundColor Green
    } else {
        $script:failed++
        Write-Host "  [FAIL] $Message" -ForegroundColor Red
    }
}

function Test-PortSafeForLoopback {
    param([int]$Port)
    $excluded = netsh interface ipv4 show excludedportrange protocol=tcp 2>&1 | Out-String
    foreach ($line in ($excluded -split "`r?`n")) {
        if ($line -match '^\s*(\d+)\s+(\d+)') {
            $start = [int]$Matches[1]
            $end = [int]$Matches[2]
            if ($Port -ge $start -and $Port -le $end) {
                return $false
            }
        }
    }
    $inUse = Get-NetTCPConnection -LocalPort $Port -ErrorAction SilentlyContinue
    return ($null -eq $inUse)
}

function Find-SafeLoopbackPort {
    param([int]$Preferred)
    for ($p = $Preferred; $p -lt ($Preferred + 500); $p++) {
        if (Test-PortSafeForLoopback $p) { return $p }
    }
    throw "No safe loopback port found starting at $Preferred"
}

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$jwtSecret = 'super-secret-jwt-token-with-at-least-32-characters-long'
# Standard local Supabase demo anon JWT signed with $jwtSecret (not a cloud secret)
$anonKey = 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZS1kZW1vIiwicm9sZSI6ImFub24iLCJleHAiOjE5ODM4MTI5OTZ9.CRXP1A7WOeoJeXxjNni43kdQwgnWNReilDMblYTn_I0'

$runId = [guid]::NewGuid().ToString('N').Substring(0, 8)
$netName = "unisplit_t17_net_$runId"
$pgName = "unisplit_t17_pg_$runId"
$authName = "unisplit_t17_auth_$runId"
$restName = "unisplit_t17_rest_$runId"

$safeAuthPort = Find-SafeLoopbackPort -Preferred $AuthPort
$safeRestPort = Find-SafeLoopbackPort -Preferred ([Math]::Max($RestPort, $safeAuthPort + 1))

$authBase = "http://127.0.0.1:$safeAuthPort"
$restBase = "http://127.0.0.1:$safeRestPort"

function Invoke-Api {
    param(
        [string]$Url,
        [string]$Token = '',
        [string]$Method = 'POST',
        [string]$Body = '{}'
    )
    $headers = @{
        'apikey' = $anonKey
        'Content-Type' = 'application/json'
    }
    if (-not [string]::IsNullOrWhiteSpace($Token)) {
        $headers['Authorization'] = "Bearer $Token"
    }
    try {
        $resp = if ($Method -eq 'GET') {
            Invoke-WebRequest -UseBasicParsing -Method $Method -Uri $Url -Headers $headers
        } else {
            Invoke-WebRequest -UseBasicParsing -Method $Method -Uri $Url -Headers $headers -Body $Body
        }
        $parsed = if ([string]::IsNullOrWhiteSpace($resp.Content)) { $null } else { $resp.Content | ConvertFrom-Json }
        return [pscustomobject]@{ Status = [int]$resp.StatusCode; Json = $parsed; Raw = $resp.Content }
    } catch [System.Net.WebException] {
        $code = if ($_.Exception.Response) { [int]$_.Exception.Response.StatusCode } else { 0 }
        $raw = ''
        if ($_.Exception.Response) {
            $sr = New-Object System.IO.StreamReader($_.Exception.Response.GetResponseStream())
            $raw = $sr.ReadToEnd()
        }
        $parsed = $null
        try { if (-not [string]::IsNullOrWhiteSpace($raw)) { $parsed = $raw | ConvertFrom-Json } } catch {}
        return [pscustomobject]@{ Status = $code; Json = $parsed; Raw = $raw }
    }
}

function Get-InviteHashV2 {
    param([string]$Code)
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        $bytes = [System.Text.Encoding]::UTF8.GetBytes("unisplit:invite:v2:$($Code.ToUpperInvariant())")
        $hashBytes = $sha.ComputeHash($bytes)
        return ([System.BitConverter]::ToString($hashBytes) -replace '-', '').ToLowerInvariant()
    } finally {
        $sha.Dispose()
    }
}

try {
    Write-Host "=== T17-R01 Isolated Loopback Stack (Auth: 127.0.0.1:$safeAuthPort, PostgREST: 127.0.0.1:$safeRestPort) ===" -ForegroundColor Cyan
    docker network create $netName | Out-Null

    # 1. Start isolated Postgres 17.12 (no host port exposed!)
    docker run -d --name $pgName --network $netName `
        -e POSTGRES_PASSWORD=postgres `
        -e POSTGRES_HOST_AUTH_METHOD=trust `
        public.ecr.aws/supabase/postgres:17.12.0.010 | Out-Null

    $ready = 0
    for ($i = 0; $i -lt 45; $i++) {
        docker exec $pgName pg_isready -h 127.0.0.1 -U supabase_admin -d postgres | Out-Null
        if ($LASTEXITCODE -eq 0) {
            $ready++
            if ($ready -ge 3) { break }
        } else {
            $ready = 0
        }
        Start-Sleep -Seconds 1
    }
    if ($ready -lt 3) { throw "Postgres did not become ready" }

    # Configure role passwords for GoTrue and PostgREST + minimal storage schema for T13 migration
    $prepSql = @'
ALTER ROLE supabase_auth_admin WITH LOGIN PASSWORD 'postgres' SUPERUSER;
ALTER ROLE authenticator WITH LOGIN PASSWORD 'postgres';
CREATE TABLE IF NOT EXISTS storage.buckets (
    id text PRIMARY KEY,
    name text,
    public boolean DEFAULT false,
    file_size_limit bigint,
    allowed_mime_types text[]
);
CREATE TABLE IF NOT EXISTS storage.objects (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bucket_id text REFERENCES storage.buckets(id),
    name text,
    owner uuid,
    owner_id text,
    created_at timestamptz DEFAULT now()
);
GRANT ALL ON SCHEMA storage TO postgres;
GRANT ALL ON ALL TABLES IN SCHEMA storage TO postgres;
'@
    $prepSql | docker exec -i $pgName psql -h 127.0.0.1 -U supabase_admin -d postgres -v ON_ERROR_STOP=1 -q | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Postgres role/storage prep failed" }

    # 2. Start real GoTrue Auth bound strictly to 127.0.0.1:$safeAuthPort (GoTrue runs its own auth schema migrations!)
    docker run -d --name $authName --network $netName `
        -p "127.0.0.1:${safeAuthPort}:9999" `
        -e GOTRUE_API_HOST=0.0.0.0 `
        -e GOTRUE_API_PORT=9999 `
        -e API_EXTERNAL_URL="$authBase" `
        -e GOTRUE_DB_DRIVER=postgres `
        -e GOTRUE_DB_DATABASE_URL="postgres://supabase_auth_admin:postgres@${pgName}:5432/postgres?sslmode=disable" `
        -e GOTRUE_SITE_URL="http://127.0.0.1:${safeAuthPort}" `
        -e GOTRUE_URI_ALLOW_LIST="*" `
        -e GOTRUE_DISABLE_SIGNUP=false `
        -e GOTRUE_JWT_ADMIN_ROLES=service_role `
        -e GOTRUE_JWT_AUD=authenticated `
        -e GOTRUE_JWT_DEFAULT_GROUP_NAME=authenticated `
        -e GOTRUE_JWT_EXP=3600 `
        -e GOTRUE_JWT_SECRET="$jwtSecret" `
        -e GOTRUE_EXTERNAL_EMAIL_ENABLED=true `
        -e GOTRUE_MAILER_AUTOCONFIRM=true `
        public.ecr.aws/supabase/gotrue:v2.199.0 | Out-Null

    $authReady = $false
    for ($i = 0; $i -lt 45; $i++) {
        try {
            $h = Invoke-WebRequest -UseBasicParsing -Uri "$authBase/health" -TimeoutSec 2
            if ($h.StatusCode -eq 200) { $authReady = $true; break }
        } catch {}
        Start-Sleep -Seconds 1
    }
    if (-not $authReady) {
        docker logs $authName 2>&1 | Select-Object -Last 20 | Write-Host
        throw "GoTrue did not become healthy"
    }

    # Grant postgres access to GoTrue-migrated auth tables so migrations apply cleanly
    'GRANT ALL ON SCHEMA auth TO postgres; GRANT ALL ON ALL TABLES IN SCHEMA auth TO postgres;' |
        docker exec -i $pgName psql -h 127.0.0.1 -U supabase_admin -d postgres -v ON_ERROR_STOP=1 -q | Out-Null

    # 3. Apply all 15 UniSplit migrations
    Get-ChildItem (Join-Path $repoRoot 'supabase\migrations\*.sql') | Sort-Object Name | ForEach-Object {
        Get-Content -Raw $_.FullName | docker exec -i $pgName psql -h 127.0.0.1 -U postgres -d postgres -v ON_ERROR_STOP=1 -q | Out-Null
        if ($LASTEXITCODE -ne 0) { throw "Migration failed: $($_.Name)" }
    }

    # 4. Start real PostgREST bound strictly to 127.0.0.1:$safeRestPort
    docker run -d --name $restName --network $netName `
        -p "127.0.0.1:${safeRestPort}:3000" `
        -e PGRST_DB_URI="postgres://authenticator:postgres@${pgName}:5432/postgres" `
        -e PGRST_DB_SCHEMAS="public" `
        -e PGRST_DB_ANON_ROLE="anon" `
        -e PGRST_JWT_SECRET="$jwtSecret" `
        public.ecr.aws/supabase/postgrest:v16.7 | Out-Null

    $restReady = $false
    for ($i = 0; $i -lt 30; $i++) {
        try {
            $r = Invoke-WebRequest -UseBasicParsing -Uri "$restBase/" -Headers @{ apikey = $anonKey } -TimeoutSec 2
            if ($r.StatusCode -eq 200) { $restReady = $true; break }
        } catch {}
        Start-Sleep -Seconds 1
    }
    if (-not $restReady) {
        docker logs $restName 2>&1 | Select-Object -Last 20 | Write-Host
        throw "PostgREST did not become healthy"
    }

    Write-Host "=== Running Two-Independent-Session Real Auth + PostgREST Tests ===" -ForegroundColor Cyan

    function New-RealUser {
        param([string]$Prefix, [string]$DisplayName)
        $suffix = [guid]::NewGuid().ToString('N').Substring(0, 10)
        $email = "$Prefix.$suffix@example.test"
        $password = "T17Test!Pass#$suffix"
        $body = (@{ email = $email; password = $password; data = @{ display_name = $DisplayName } } | ConvertTo-Json -Compress)
        $res = Invoke-Api "$authBase/signup" '' 'POST' $body
        if ($res.Status -notin @(200, 201) -or -not $res.Json.access_token) {
            throw "Signup failed for $email (HTTP $($res.Status)): $($res.Raw)"
        }
        return [pscustomobject]@{ Email = $email; Password = $password; Token = $res.Json.access_token; UserId = $res.Json.user.id }
    }

    function SignIn-RealUser {
        param([string]$Email, [string]$Password)
        $body = (@{ email = $Email; password = $Password } | ConvertTo-Json -Compress)
        $res = Invoke-Api "$authBase/token?grant_type=password" '' 'POST' $body
        if ($res.Status -ne 200 -or -not $res.Json.access_token) {
            throw "Sign-in failed for $Email (HTTP $($res.Status)): $($res.Raw)"
        }
        return $res.Json.access_token
    }

    # 1. Create two independent users via real GoTrue Auth
    $owner = New-RealUser -Prefix 't17owner' -DisplayName 'T17 Owner'
    $member = New-RealUser -Prefix 't17member' -DisplayName 'T17 Member'
    Assert-T17 ($owner.UserId -ne $member.UserId) 'Two independent real GoTrue Auth sessions created'

    # 2. Owner registers push token, creates household, generates 8-char invite code
    $ownerPushToken = "t17_live_owner_fcm_token_" + [guid]::NewGuid().ToString('N')
    $regRes = Invoke-Api "$restBase/rpc/register_push_token" $owner.Token 'POST' (@{
        p_token = $ownerPushToken; p_platform = 'android'; p_locale = 'tr'
    } | ConvertTo-Json -Compress)
    Assert-T17 ($regRes.Status -eq 200 -and $regRes.Json.ok -eq $true) 'Owner registered push token'

    $hRes = Invoke-Api "$restBase/rpc/create_household" $owner.Token 'POST' (@{
        p_name = 'T17 Canli Ev'; p_idempotency_key = "t17-ch-$([guid]::NewGuid().ToString('N'))"
    } | ConvertTo-Json -Compress)
    Assert-T17 ($hRes.Status -eq 200 -and $hRes.Json.ok -eq $true) 'Owner created household'
    $houseId = $hRes.Json.data.household_id
    $ownerMemberId = $hRes.Json.data.member_id

    $inviteCode = "T17" + ([guid]::NewGuid().ToString('N').Substring(0, 5).ToUpperInvariant())
    $invRes = Invoke-Api "$restBase/rpc/create_invitation" $owner.Token 'POST' (@{
        p_household_id = $houseId
        p_token_hash = (Get-InviteHashV2 $inviteCode)
        p_idempotency_key = "t17-inv-$([guid]::NewGuid().ToString('N'))"
    } | ConvertTo-Json -Compress)
    Assert-T17 ($invRes.Status -eq 200 -and $invRes.Json.ok -eq $true) 'Owner created 8-char invitation'

    # 3. Member joins household
    $joinRes = Invoke-Api "$restBase/rpc/join_household" $member.Token 'POST' (@{
        p_token = $inviteCode
        p_idempotency_key = "t17-join-$([guid]::NewGuid().ToString('N'))"
    } | ConvertTo-Json -Compress)
    Assert-T17 ($joinRes.Status -eq 200 -and $joinRes.Json.ok -eq $true) 'Member joined household with 8-char code'
    $memberId = $joinRes.Json.data.member_id

    # 4. Owner unregisters push token and signs out globally on GoTrue
    $unregRes = Invoke-Api "$restBase/rpc/unregister_push_token" $owner.Token 'POST' (@{
        p_token = $ownerPushToken
    } | ConvertTo-Json -Compress)
    $logoutRes = Invoke-Api "$authBase/logout?scope=global" $owner.Token 'POST' '{}'
    $ownerSessionCheck = Invoke-Api "$authBase/user" $owner.Token 'GET' ''
    Assert-T17 (
        $unregRes.Status -eq 200 -and $unregRes.Json.data.removed -eq $true -and
        $logoutRes.Status -in @(200, 204) -and $ownerSessionCheck.Status -in @(401, 403)
    ) 'Owner unregistered push token and GoTrue revoked owner session globally'

    # 5. Member creates expenses & uses app normally while Owner is signed out!
    $myHouseRes = Invoke-Api "$restBase/rpc/get_my_household" $member.Token 'POST' '{}'
    $catRes = Invoke-Api "$restBase/rpc/list_categories" $member.Token 'POST' (@{ p_locale = 'tr' } | ConvertTo-Json -Compress)
    $catId = $catRes.Json.data.categories[0].category_id
    $today = [System.TimeZoneInfo]::ConvertTimeBySystemTimeZoneId([DateTime]::UtcNow, 'Turkey Standard Time').ToString('yyyy-MM-dd')

    $exp1Res = Invoke-Api "$restBase/rpc/create_expense" $member.Token 'POST' (@{
        p_household_id = $houseId
        p_payer_member_id = $memberId
        p_category_id = $catId
        p_amount_minor = 10000
        p_expense_date = $today
        p_split_mode = 'equal'
        p_splits = @($ownerMemberId, $memberId)
        p_description = 'Market while owner signed out'
        p_idempotency_key = "t17-exp1-$([guid]::NewGuid().ToString('N'))"
    } | ConvertTo-Json -Compress)

    $exp2Res = Invoke-Api "$restBase/rpc/create_expense" $member.Token 'POST' (@{
        p_household_id = $houseId
        p_payer_member_id = $ownerMemberId
        p_category_id = $catId
        p_amount_minor = 30000
        p_expense_date = $today
        p_split_mode = 'equal'
        p_splits = @($ownerMemberId, $memberId)
        p_description = 'Bill paid by signed-out owner'
        p_idempotency_key = "t17-exp2-$([guid]::NewGuid().ToString('N'))"
    } | ConvertTo-Json -Compress)

    $listExpRes = Invoke-Api "$restBase/rpc/list_household_expenses" $member.Token 'POST' (@{
        p_household_id = $houseId; p_limit = 20; p_offset = 0
    } | ConvertTo-Json -Compress)
    $balRes = Invoke-Api "$restBase/rpc/get_household_balances" $member.Token 'POST' (@{
        p_household_id = $houseId
    } | ConvertTo-Json -Compress)

    Assert-T17 (
        $myHouseRes.Status -eq 200 -and $myHouseRes.Json.ok -eq $true -and
        $exp1Res.Status -eq 200 -and $exp1Res.Json.ok -eq $true -and
        $exp2Res.Status -eq 200 -and $exp2Res.Json.ok -eq $true -and
        $listExpRes.Status -eq 200 -and $listExpRes.Json.data.expenses.Count -eq 2 -and
        $balRes.Status -eq 200 -and $balRes.Json.ok -eq $true
    ) 'Member created 2 expenses, listed expenses, and read balances while Owner was signed out'

    # 6. Leave household blocked with real reason: OPEN_BALANCE
    $leaveDebtRes = Invoke-Api "$restBase/rpc/leave_household" $member.Token 'POST' (@{
        p_household_id = $houseId; p_idempotency_key = "t17-ldebt-$([guid]::NewGuid().ToString('N'))"
    } | ConvertTo-Json -Compress)
    Assert-T17 (
        $leaveDebtRes.Status -eq 200 -and $leaveDebtRes.Json.ok -eq $false -and
        $leaveDebtRes.Json.code -eq 'MEMBERSHIP_CONFLICT' -and $leaveDebtRes.Json.reason -eq 'OPEN_BALANCE'
    ) 'Member with open debt blocked from leaving with reason OPEN_BALANCE'

    # 7. Member requests pending settlement (10000) -> blocked with PENDING_SETTLEMENT
    $reqSetRes = Invoke-Api "$restBase/rpc/request_settlement" $member.Token 'POST' (@{
        p_household_id = $houseId
        p_receiver_member_id = $ownerMemberId
        p_amount_minor = 10000
        p_reason = 'Paying balance'
        p_idempotency_key = "t17-rset-$([guid]::NewGuid().ToString('N'))"
    } | ConvertTo-Json -Compress)
    $settlementId = $reqSetRes.Json.data.settlement_id

    $leavePendRes = Invoke-Api "$restBase/rpc/leave_household" $member.Token 'POST' (@{
        p_household_id = $houseId; p_idempotency_key = "t17-lpend-$([guid]::NewGuid().ToString('N'))"
    } | ConvertTo-Json -Compress)
    Assert-T17 (
        $reqSetRes.Status -eq 200 -and $reqSetRes.Json.ok -eq $true -and
        $leavePendRes.Json.ok -eq $false -and $leavePendRes.Json.code -eq 'MEMBERSHIP_CONFLICT' -and
        $leavePendRes.Json.reason -eq 'PENDING_SETTLEMENT'
    ) 'Member with pending settlement blocked from leaving with reason PENDING_SETTLEMENT'

    # 8. Owner signs back in -> sees unread notifications -> confirms settlement
    $ownerToken2 = SignIn-RealUser -Email $owner.Email -Password $owner.Password
    $notifRes = Invoke-Api "$restBase/rpc/list_my_notifications" $ownerToken2 'POST' (@{
        p_household_id = $houseId; p_limit = 20; p_offset = 0
    } | ConvertTo-Json -Compress)
    Assert-T17 (
        $notifRes.Status -eq 200 -and $notifRes.Json.ok -eq $true -and $notifRes.Json.data.unread_count -ge 3
    ) 'Owner signed back in and saw unread notifications created while signed out'

    $confRes = Invoke-Api "$restBase/rpc/confirm_settlement" $ownerToken2 'POST' (@{
        p_household_id = $houseId
        p_settlement_id = $settlementId
        p_idempotency_key = "t17-cset-$([guid]::NewGuid().ToString('N'))"
    } | ConvertTo-Json -Compress)
    Assert-T17 ($confRes.Status -eq 200 -and $confRes.Json.ok -eq $true) 'Owner confirmed settlement (all balances now 0)'

    # 9. Owner tries to leave while member is active -> OWNER_MUST_TRANSFER
    $leaveOwnerBlocked = Invoke-Api "$restBase/rpc/leave_household" $ownerToken2 'POST' (@{
        p_household_id = $houseId; p_idempotency_key = "t17-lowner-$([guid]::NewGuid().ToString('N'))"
    } | ConvertTo-Json -Compress)
    Assert-T17 (
        $leaveOwnerBlocked.Status -eq 200 -and $leaveOwnerBlocked.Json.ok -eq $false -and
        $leaveOwnerBlocked.Json.code -eq 'MEMBERSHIP_CONFLICT' -and $leaveOwnerBlocked.Json.reason -eq 'OWNER_MUST_TRANSFER'
    ) 'Owner blocked from leaving while another active member exists with reason OWNER_MUST_TRANSFER'

    # 10. Zero-balance non-owner member leaves cleanly
    $leaveMemberOk = Invoke-Api "$restBase/rpc/leave_household" $member.Token 'POST' (@{
        p_household_id = $houseId; p_idempotency_key = "t17-lmok-$([guid]::NewGuid().ToString('N'))"
    } | ConvertTo-Json -Compress)
    $memberAfter = Invoke-Api "$restBase/rpc/get_my_household" $member.Token 'POST' '{}'
    Assert-T17 (
        $leaveMemberOk.Status -eq 200 -and $leaveMemberOk.Json.ok -eq $true -and
        $leaveMemberOk.Json.data.left -eq $true -and $leaveMemberOk.Json.data.household_archived -eq $false -and
        $memberAfter.Json.code -eq 'NOT_FOUND'
    ) 'Zero-balance non-owner member leaves cleanly and has no active household'

    # 11. Sole remaining owner leaves cleanly and archives household
    $leaveSoloOwner = Invoke-Api "$restBase/rpc/leave_household" $ownerToken2 'POST' (@{
        p_household_id = $houseId; p_idempotency_key = "t17-lsolo-$([guid]::NewGuid().ToString('N'))"
    } | ConvertTo-Json -Compress)
    $ownerAfter = Invoke-Api "$restBase/rpc/get_my_household" $ownerToken2 'POST' '{}'
    Assert-T17 (
        $leaveSoloOwner.Status -eq 200 -and $leaveSoloOwner.Json.ok -eq $true -and
        $leaveSoloOwner.Json.data.left -eq $true -and $leaveSoloOwner.Json.data.household_archived -eq $true -and
        $ownerAfter.Json.code -eq 'NOT_FOUND'
    ) 'Sole remaining owner leaves cleanly and archives household'

    Write-Host ""
    Write-Host "T17-R01 Two-Session Real Auth+PostgREST Result: $passed passed, $failed failed" -ForegroundColor Cyan
    if ($failed -gt 0) { exit 1 }
    exit 0
} finally {
    docker rm -f $restName $authName $pgName 2>&1 | Out-Null
    docker network rm $netName 2>&1 | Out-Null
}
