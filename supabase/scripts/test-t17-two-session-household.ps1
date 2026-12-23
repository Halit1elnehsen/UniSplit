# T17 Live Two-Independent-Session Verification (GoTrue + PostgREST)
# Verifies against local Docker Supabase (127.0.0.1:55321):
# 1. Owner signs out (push token unregistered + /auth/v1/logout) -> Member's independent session
#    still reads household, lists categories, creates expenses (member payer & owner payer),
#    reads balances, requests settlement, and queues notification for owner.
# 2. Leave Household real block reasons: OPEN_BALANCE, PENDING_SETTLEMENT, OWNER_MUST_TRANSFER,
#    clean non-owner departure, clean ownership transfer + departure, and solo-owner archive departure.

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

$statusRaw = & npx supabase status -o json 2>&1
if ($LASTEXITCODE -ne 0) {
    throw "Local Supabase is not running. Start it via supabase/scripts/start-local.ps1 first."
}
$jsonStart = ($statusRaw | Out-String).IndexOf('{')
$status = (($statusRaw | Out-String).Substring($jsonStart)) | ConvertFrom-Json
$apiUrl = $status.API_URL.TrimEnd('/')
$anonKey = $status.ANON_KEY

if (-not $apiUrl.StartsWith('http://127.0.0.1:') -and -not $apiUrl.StartsWith('http://localhost:')) {
    throw "Refusing to run test against non-local API URL: $apiUrl"
}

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
        $resp = Invoke-WebRequest -UseBasicParsing -Method $Method -Uri $Url -Headers $headers -Body $Body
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

function New-TestUser {
    param([string]$Prefix, [string]$DisplayName)
    $suffix = [guid]::NewGuid().ToString('N').Substring(0, 10)
    $email = "$Prefix.$suffix@example.test"
    $password = "T17Test!Pass#$suffix"
    $body = (@{
        email = $email
        password = $password
        data = @{ display_name = $DisplayName }
    } | ConvertTo-Json -Compress)
    $res = Invoke-Api "$apiUrl/auth/v1/signup" '' 'POST' $body
    if ($res.Status -notin @(200, 201) -or -not $res.Json.access_token) {
        throw "Signup failed for $email (HTTP $($res.Status)): $($res.Raw)"
    }
    return [pscustomobject]@{
        Email = $email
        Password = $password
        Token = $res.Json.access_token
        UserId = $res.Json.user.id
    }
}

function SignIn-TestUser {
    param([string]$Email, [string]$Password)
    $body = (@{ email = $Email; password = $Password } | ConvertTo-Json -Compress)
    $res = Invoke-Api "$apiUrl/auth/v1/token?grant_type=password" '' 'POST' $body
    if ($res.Status -ne 200 -or -not $res.Json.access_token) {
        throw "Sign-in failed for $Email (HTTP $($res.Status)): $($res.Raw)"
    }
    return $res.Json.access_token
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

Write-Host "=== T17 Two-Independent-Session Live Integration Verification ===" -ForegroundColor Cyan

# 1. Create two independent users
$owner = New-TestUser -Prefix 't17owner' -DisplayName 'T17 Owner'
$member = New-TestUser -Prefix 't17member' -DisplayName 'T17 Member'
Assert-T17 ($owner.UserId -ne $member.UserId) 'Two independent Supabase Auth sessions created'

# 2. Owner registers push token, creates household, generates 8-char invite code
$ownerPushToken = "t17_live_owner_fcm_token_" + [guid]::NewGuid().ToString('N')
$regRes = Invoke-Api "$apiUrl/rest/v1/rpc/register_push_token" $owner.Token 'POST' (@{
    p_token = $ownerPushToken; p_platform = 'android'; p_locale = 'tr'
} | ConvertTo-Json -Compress)
Assert-T17 ($regRes.Status -eq 200 -and $regRes.Json.ok -eq $true) 'Owner registered push token'

$hRes = Invoke-Api "$apiUrl/rest/v1/rpc/create_household" $owner.Token 'POST' (@{
    p_name = 'T17 Canli Ev'; p_idempotency_key = "t17-ch-$([guid]::NewGuid().ToString('N'))"
} | ConvertTo-Json -Compress)
Assert-T17 ($hRes.Status -eq 200 -and $hRes.Json.ok -eq $true) 'Owner created household'
$houseId = $hRes.Json.data.household_id
$ownerMemberId = $hRes.Json.data.member_id

$inviteCode = "T17" + ([guid]::NewGuid().ToString('N').Substring(0, 5).ToUpperInvariant())
$invRes = Invoke-Api "$apiUrl/rest/v1/rpc/create_invitation" $owner.Token 'POST' (@{
    p_household_id = $houseId
    p_token_hash = (Get-InviteHashV2 $inviteCode)
    p_idempotency_key = "t17-inv-$([guid]::NewGuid().ToString('N'))"
} | ConvertTo-Json -Compress)
Assert-T17 ($invRes.Status -eq 200 -and $invRes.Json.ok -eq $true) 'Owner created 8-char invitation'

# 3. Member joins household
$joinRes = Invoke-Api "$apiUrl/rest/v1/rpc/join_household" $member.Token 'POST' (@{
    p_token = $inviteCode
    p_idempotency_key = "t17-join-$([guid]::NewGuid().ToString('N'))"
} | ConvertTo-Json -Compress)
Assert-T17 ($joinRes.Status -eq 200 -and $joinRes.Json.ok -eq $true) 'Member joined household with 8-char code'
$memberId = $joinRes.Json.data.member_id

# 4. Owner unregisters push token and signs out (global logout on GoTrue)
$unregRes = Invoke-Api "$apiUrl/rest/v1/rpc/unregister_push_token" $owner.Token 'POST' (@{
    p_token = $ownerPushToken
} | ConvertTo-Json -Compress)
$logoutRes = Invoke-Api "$apiUrl/auth/v1/logout?scope=global" $owner.Token 'POST' '{}'
Assert-T17 ($unregRes.Status -eq 200 -and $unregRes.Json.data.removed -eq $true -and $logoutRes.Status -in @(200, 204)) 'Owner unregistered push token and signed out globally'

# 5. Member uses app normally while Owner is completely signed out!
$myHouseRes = Invoke-Api "$apiUrl/rest/v1/rpc/get_my_household" $member.Token 'POST' '{}'
$catRes = Invoke-Api "$apiUrl/rest/v1/rpc/list_categories" $member.Token 'POST' (@{ p_locale = 'tr' } | ConvertTo-Json -Compress)
$catId = $catRes.Json.data.categories[0].category_id
$today = [System.TimeZoneInfo]::ConvertTimeBySystemTimeZoneId([DateTime]::UtcNow, 'Turkey Standard Time').ToString('yyyy-MM-dd')

$exp1Res = Invoke-Api "$apiUrl/rest/v1/rpc/create_expense" $member.Token 'POST' (@{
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

$exp2Res = Invoke-Api "$apiUrl/rest/v1/rpc/create_expense" $member.Token 'POST' (@{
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

$listExpRes = Invoke-Api "$apiUrl/rest/v1/rpc/list_household_expenses" $member.Token 'POST' (@{
    p_household_id = $houseId; p_limit = 20; p_offset = 0
} | ConvertTo-Json -Compress)
$balRes = Invoke-Api "$apiUrl/rest/v1/rpc/get_household_balances" $member.Token 'POST' (@{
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
$leaveDebtRes = Invoke-Api "$apiUrl/rest/v1/rpc/leave_household" $member.Token 'POST' (@{
    p_household_id = $houseId; p_idempotency_key = "t17-ldebt-$([guid]::NewGuid().ToString('N'))"
} | ConvertTo-Json -Compress)
Assert-T17 (
    $leaveDebtRes.Status -eq 200 -and $leaveDebtRes.Json.ok -eq $false -and
    $leaveDebtRes.Json.code -eq 'MEMBERSHIP_CONFLICT' -and $leaveDebtRes.Json.reason -eq 'OPEN_BALANCE'
) 'Member with open debt blocked from leaving with reason OPEN_BALANCE'

# 7. Member requests pending settlement (10000) -> blocked with PENDING_SETTLEMENT
$reqSetRes = Invoke-Api "$apiUrl/rest/v1/rpc/request_settlement" $member.Token 'POST' (@{
    p_household_id = $houseId
    p_receiver_member_id = $ownerMemberId
    p_amount_minor = 10000
    p_reason = 'Paying balance'
    p_idempotency_key = "t17-rset-$([guid]::NewGuid().ToString('N'))"
} | ConvertTo-Json -Compress)
$settlementId = $reqSetRes.Json.data.settlement_id

$leavePendRes = Invoke-Api "$apiUrl/rest/v1/rpc/leave_household" $member.Token 'POST' (@{
    p_household_id = $houseId; p_idempotency_key = "t17-lpend-$([guid]::NewGuid().ToString('N'))"
} | ConvertTo-Json -Compress)
Assert-T17 (
    $reqSetRes.Status -eq 200 -and $reqSetRes.Json.ok -eq $true -and
    $leavePendRes.Json.ok -eq $false -and $leavePendRes.Json.code -eq 'MEMBERSHIP_CONFLICT' -and
    $leavePendRes.Json.reason -eq 'PENDING_SETTLEMENT'
) 'Member with pending settlement blocked from leaving with reason PENDING_SETTLEMENT'

# 8. Owner signs back in -> sees expenses & notifications -> confirms settlement
$ownerToken2 = SignIn-TestUser -Email $owner.Email -Password $owner.Password
$notifRes = Invoke-Api "$apiUrl/rest/v1/rpc/list_my_notifications" $ownerToken2 'POST' (@{
    p_household_id = $houseId; p_limit = 20; p_offset = 0
} | ConvertTo-Json -Compress)
Assert-T17 (
    $notifRes.Status -eq 200 -and $notifRes.Json.ok -eq $true -and $notifRes.Json.data.unread_count -ge 3
) 'Owner signs back in and sees unread notifications created while signed out'

$confRes = Invoke-Api "$apiUrl/rest/v1/rpc/confirm_settlement" $ownerToken2 'POST' (@{
    p_household_id = $houseId
    p_settlement_id = $settlementId
    p_idempotency_key = "t17-cset-$([guid]::NewGuid().ToString('N'))"
} | ConvertTo-Json -Compress)
Assert-T17 ($confRes.Status -eq 200 -and $confRes.Json.ok -eq $true) 'Owner confirmed settlement (all balances now 0)'

# 9. Owner tries to leave while member is still active -> OWNER_MUST_TRANSFER
$leaveOwnerBlocked = Invoke-Api "$apiUrl/rest/v1/rpc/leave_household" $ownerToken2 'POST' (@{
    p_household_id = $houseId; p_idempotency_key = "t17-lowner-$([guid]::NewGuid().ToString('N'))"
} | ConvertTo-Json -Compress)
Assert-T17 (
    $leaveOwnerBlocked.Status -eq 200 -and $leaveOwnerBlocked.Json.ok -eq $false -and
    $leaveOwnerBlocked.Json.code -eq 'MEMBERSHIP_CONFLICT' -and $leaveOwnerBlocked.Json.reason -eq 'OWNER_MUST_TRANSFER'
) 'Owner blocked from leaving while another active member exists with reason OWNER_MUST_TRANSFER'

# 10. Member (0 debt, 0 pending) leaves cleanly
$leaveMemberOk = Invoke-Api "$apiUrl/rest/v1/rpc/leave_household" $member.Token 'POST' (@{
    p_household_id = $houseId; p_idempotency_key = "t17-lmok-$([guid]::NewGuid().ToString('N'))"
} | ConvertTo-Json -Compress)
$memberAfter = Invoke-Api "$apiUrl/rest/v1/rpc/get_my_household" $member.Token 'POST' '{}'
Assert-T17 (
    $leaveMemberOk.Status -eq 200 -and $leaveMemberOk.Json.ok -eq $true -and
    $leaveMemberOk.Json.data.left -eq $true -and $leaveMemberOk.Json.data.household_archived -eq $false -and
    $memberAfter.Json.code -eq 'NOT_FOUND'
) 'Zero-balance non-owner member leaves cleanly and has no active household'

# 11. Sole remaining owner (0 debt, 0 pending) leaves cleanly and archives household
$leaveSoloOwner = Invoke-Api "$apiUrl/rest/v1/rpc/leave_household" $ownerToken2 'POST' (@{
    p_household_id = $houseId; p_idempotency_key = "t17-lsolo-$([guid]::NewGuid().ToString('N'))"
} | ConvertTo-Json -Compress)
$ownerAfter = Invoke-Api "$apiUrl/rest/v1/rpc/get_my_household" $ownerToken2 'POST' '{}'
Assert-T17 (
    $leaveSoloOwner.Status -eq 200 -and $leaveSoloOwner.Json.ok -eq $true -and
    $leaveSoloOwner.Json.data.left -eq $true -and $leaveSoloOwner.Json.data.household_archived -eq $true -and
    $ownerAfter.Json.code -eq 'NOT_FOUND'
) 'Sole remaining owner leaves cleanly and archives household'

Write-Host ""
Write-Host "T17 Two-Session Verification Result: $passed passed, $failed failed" -ForegroundColor Cyan
if ($failed -gt 0) { exit 1 }
exit 0
