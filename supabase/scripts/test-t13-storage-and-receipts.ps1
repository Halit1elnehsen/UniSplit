[CmdletBinding()]
param()
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$OutputEncoding = [Text.UTF8Encoding]::new($false)

# Guard: run ONLY against local Supabase stack on loopback
$priorEap = $ErrorActionPreference
try {
    $ErrorActionPreference = 'Continue'
    $statusLines = & npx supabase status -o env 2>&1
    $statusCode = $LASTEXITCODE
} finally {
    $ErrorActionPreference = $priorEap
}
if ($statusCode -ne 0) {
    throw "Local Supabase stack is not running. Start it with supabase/scripts/start-local.ps1 first."
}

$envMap = @{}
foreach ($line in $statusLines) {
    if ($line -match '^([A-Z0-9_]+)="?(.*?)"?$') {
        $envMap[$Matches[1]] = $Matches[2]
    }
}

$apiUrl = if ($envMap.ContainsKey('API_URL') -and $envMap['API_URL']) {
    $envMap['API_URL'].TrimEnd('/')
} elseif ($envMap.ContainsKey('REST_URL') -and $envMap['REST_URL']) {
    ($envMap['REST_URL'] -replace '/rest/v1/?$', '').TrimEnd('/')
} else {
    ''
}
$anonKey = if ($envMap.ContainsKey('ANON_KEY')) { $envMap['ANON_KEY'] } else { '' }
$serviceKey = if ($envMap.ContainsKey('SERVICE_ROLE_KEY') -and $envMap['SERVICE_ROLE_KEY']) {
    $envMap['SERVICE_ROLE_KEY']
} elseif ($envMap.ContainsKey('SECRET_KEY') -and $envMap['SECRET_KEY']) {
    $envMap['SECRET_KEY']
} else {
    ''
}
if (-not $apiUrl -or -not $anonKey -or -not $serviceKey) {
    throw "Missing API_URL/REST_URL, ANON_KEY, or SERVICE_ROLE_KEY/SECRET_KEY from local supabase status."
}
if ($apiUrl -notmatch '^http://(127\.0\.0\.1|localhost):[0-9]+$') {
    throw "Refusing to run against non-local API_URL: $apiUrl"
}

$passed = 0
function Assert-Check([bool]$condition, [string]$label) {
    if (-not $condition) { throw "FAIL: $label" }
    $script:passed++
    Write-Output "PASS [$script:passed]: $label"
}

function Invoke-HttpJson(
    [string]$Url,
    [string]$Method,
    [hashtable]$Headers,
    [string]$Body = ''
) {
    $req = [System.Net.HttpWebRequest]::Create($Url)
    $req.Method = $Method
    $req.Timeout = 10000
    foreach ($k in $Headers.Keys) {
        if ($k -eq 'Content-Type') { $req.ContentType = $Headers[$k] }
        else { $req.Headers.Add($k, $Headers[$k]) }
    }
    if ($Body -ne '') {
        $bytes = [System.Text.Encoding]::UTF8.GetBytes($Body)
        $req.ContentLength = $bytes.Length
        $stream = $req.GetRequestStream()
        $stream.Write($bytes, 0, $bytes.Length)
        $stream.Close()
    }
    try {
        $resp = $req.GetResponse()
        $status = [int]$resp.StatusCode
        $reader = [System.IO.StreamReader]::new($resp.GetResponseStream(), [System.Text.Encoding]::UTF8)
        $raw = $reader.ReadToEnd()
        $reader.Close()
        $resp.Close()
    } catch [System.Net.WebException] {
        if ($null -eq $_.Exception.Response) { throw }
        $resp = $_.Exception.Response
        $status = [int]$resp.StatusCode
        $reader = [System.IO.StreamReader]::new($resp.GetResponseStream(), [System.Text.Encoding]::UTF8)
        $raw = $reader.ReadToEnd()
        $reader.Close()
        $resp.Close()
    }
    $json = $null
    try { if ($raw) { $json = $raw | ConvertFrom-Json } } catch {}
    return @{ Status = $status; Raw = $raw; Json = $json }
}

function Invoke-HttpBytes(
    [string]$Url,
    [string]$Method,
    [hashtable]$Headers,
    [byte[]]$BodyBytes = $null
) {
    $req = [System.Net.HttpWebRequest]::Create($Url)
    $req.Method = $Method
    $req.Timeout = 10000
    foreach ($k in $Headers.Keys) {
        if ($k -eq 'Content-Type') { $req.ContentType = $Headers[$k] }
        else { $req.Headers.Add($k, $Headers[$k]) }
    }
    if ($null -ne $BodyBytes) {
        $req.ContentLength = $BodyBytes.Length
        $stream = $req.GetRequestStream()
        $stream.Write($BodyBytes, 0, $BodyBytes.Length)
        $stream.Close()
    }
    try {
        $resp = $req.GetResponse()
        $status = [int]$resp.StatusCode
        $ms = [System.IO.MemoryStream]::new()
        $resp.GetResponseStream().CopyTo($ms)
        $bytes = $ms.ToArray()
        $ms.Dispose()
        $resp.Close()
        return @{ Status = $status; Bytes = $bytes }
    } catch [System.Net.WebException] {
        if ($null -eq $_.Exception.Response) { throw }
        $resp = $_.Exception.Response
        $status = [int]$resp.StatusCode
        $ms = [System.IO.MemoryStream]::new()
        $resp.GetResponseStream().CopyTo($ms)
        $bytes = $ms.ToArray()
        $ms.Dispose()
        $resp.Close()
        return @{ Status = $status; Bytes = $bytes }
    }
}

function New-TestUser([string]$Prefix, [string]$DisplayName) {
    $email = "${Prefix}_$([guid]::NewGuid().ToString('N').Substring(0, 8))@example.edu"
    $password = "UniSplit!2026#Test"
    $createBody = @{
        email = $email
        password = $password
        email_confirm = $true
        user_metadata = @{ display_name = $DisplayName }
    } | ConvertTo-Json -Compress
    $created = Invoke-HttpJson "$apiUrl/auth/v1/admin/users" 'POST' @{
        'apikey' = $serviceKey
        'Authorization' = "Bearer $serviceKey"
        'Content-Type' = 'application/json'
    } $createBody
    if ($created.Status -ne 200) {
        throw "Failed to create test user ${Prefix}: HTTP $($created.Status) $($created.Raw)"
    }
    $loginBody = @{ email = $email; password = $password } | ConvertTo-Json -Compress
    $login = Invoke-HttpJson "$apiUrl/auth/v1/token?grant_type=password" 'POST' @{
        'apikey' = $anonKey
        'Content-Type' = 'application/json'
    } $loginBody
    if ($login.Status -ne 200 -or -not $login.Json.access_token) {
        throw "Failed to login test user ${Prefix}: HTTP $($login.Status)"
    }
    return @{
        Id = [string]$created.Json.id
        Email = $email
        Token = [string]$login.Json.access_token
    }
}

function Invoke-Rpc([string]$Token, [string]$Fn, [hashtable]$Params) {
    $body = $Params | ConvertTo-Json -Depth 6 -Compress
    return Invoke-HttpJson "$apiUrl/rest/v1/rpc/$Fn" 'POST' @{
        'apikey' = $anonKey
        'Authorization' = "Bearer $Token"
        'Content-Type' = 'application/json'
    } $body
}

function Get-Sha256Hex([string]$Text) {
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        $hash = $sha.ComputeHash([System.Text.Encoding]::UTF8.GetBytes($Text))
        return ([BitConverter]::ToString($hash) -replace '-', '').ToLowerInvariant()
    } finally {
        $sha.Dispose()
    }
}

$nonce = [guid]::NewGuid().ToString('N').Substring(0, 8)
$alice = New-TestUser "t13_alice_$nonce" "Alice"
$bob = New-TestUser "t13_bob_$nonce" "Bob"
$carol = New-TestUser "t13_carol_$nonce" "Carol"

# Setup H1 (Alice + Bob) and H2 (Carol)
$h1Res = Invoke-Rpc $alice.Token 'create_household' @{
    p_name = "T13 Live Storage H1 $nonce"
    p_idempotency_key = "t13-h1-$nonce"
}
Assert-Check ($h1Res.Status -eq 200 -and $h1Res.Json.ok -eq $true) "Alice creates H1"
$h1Id = [string]$h1Res.Json.data.household_id
$aliceMemberId = [string]$h1Res.Json.data.member_id

$inviteCode = "T3LIVE" + $nonce.Substring(0, 2).ToUpperInvariant()
$inviteHash = Get-Sha256Hex "unisplit:invite:v2:$inviteCode"
$invRes = Invoke-Rpc $alice.Token 'create_invitation' @{
    p_household_id = $h1Id
    p_token_hash = $inviteHash
    p_idempotency_key = "t13-inv-$nonce"
}
Assert-Check ($invRes.Status -eq 200 -and $invRes.Json.ok -eq $true) "Alice creates H1 invitation"

$joinRes = Invoke-Rpc $bob.Token 'join_household' @{
    p_token = $inviteCode
    p_idempotency_key = "t13-join-$nonce"
}
Assert-Check ($joinRes.Status -eq 200 -and $joinRes.Json.ok -eq $true) "Bob joins H1"
$bobMemberId = [string]$joinRes.Json.data.member_id

$h2Res = Invoke-Rpc $carol.Token 'create_household' @{
    p_name = "T13 Live Storage H2 $nonce"
    p_idempotency_key = "t13-h2-$nonce"
}
Assert-Check ($h2Res.Status -eq 200 -and $h2Res.Json.ok -eq $true) "Carol creates isolated H2"

# Fetch a valid category id
$catRes = Invoke-Rpc $alice.Token 'list_categories' @{ p_locale = 'tr' }
Assert-Check ($catRes.Status -eq 200 -and $catRes.Json.ok -eq $true -and $catRes.Json.data.categories.Count -gt 0) "List categories succeeds"
$firstCat = $catRes.Json.data.categories[0]
$catId = if ($firstCat.PSObject.Properties['category_id']) { [string]$firstCat.category_id } else { [string]$firstCat.id }

# Alice creates E1
$todayIso = (Get-Date).ToString('yyyy-MM-dd')
$expRes = Invoke-Rpc $alice.Token 'create_expense' @{
    p_household_id = $h1Id
    p_payer_member_id = $aliceMemberId
    p_category_id = $catId
    p_amount_minor = 10000
    p_expense_date = $todayIso
    p_split_mode = 'equal'
    p_splits = @($aliceMemberId, $bobMemberId)
    p_description = "T13 Live Receipt Test $nonce"
    p_idempotency_key = "t13-exp-$nonce"
}
Assert-Check ($expRes.Status -eq 200 -and $expRes.Json.ok -eq $true) "Alice creates expense E1"
$expenseId = [string]$expRes.Json.data.expense_id
$revisionId = [string]$expRes.Json.data.revision_id

# Minimal valid JPEG payload (SOI + APP0 + EOI)
[byte[]]$jpegBytes = @(
    0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01,
    0x01, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0xFF, 0xD9
)
$aliceFileUuid = [guid]::NewGuid().ToString()
$alicePath = "$h1Id/$aliceFileUuid.jpg"

# 1. Negative: attaching a nonexistent Storage path MUST fail with RECEIPT_NOT_FOUND
$missingAttach = Invoke-Rpc $alice.Token 'attach_expense_receipt' @{
    p_household_id = $h1Id
    p_expense_id = $expenseId
    p_revision_id = $revisionId
    p_storage_path = $alicePath
}
Assert-Check ($missingAttach.Status -eq 200 -and $missingAttach.Json.ok -eq $false -and $missingAttach.Json.code -eq 'RECEIPT_NOT_FOUND') "Attaching nonexistent Storage object is rejected with RECEIPT_NOT_FOUND"

# 2. Positive: Alice uploads real JPEG to Storage receipts/{h1}/{uuid}.jpg
$uploadRes = Invoke-HttpBytes "$apiUrl/storage/v1/object/receipts/$alicePath" 'POST' @{
    'apikey' = $anonKey
    'Authorization' = "Bearer $($alice.Token)"
    'Content-Type' = 'image/jpeg'
} $jpegBytes
Assert-Check ($uploadRes.Status -eq 200) "Alice uploads real JPEG to local Storage (HTTP $($uploadRes.Status))"

# 3. Positive: Alice attaches uploaded Storage path via RPC
$attachRes = Invoke-Rpc $alice.Token 'attach_expense_receipt' @{
    p_household_id = $h1Id
    p_expense_id = $expenseId
    p_revision_id = $revisionId
    p_storage_path = $alicePath
}
Assert-Check ($attachRes.Status -eq 200 -and $attachRes.Json.ok -eq $true) "Alice attaches verified Storage object via attach_expense_receipt"

# 4. Positive: Alice and Bob (same household) download exact JPEG bytes
$aliceDl = Invoke-HttpBytes "$apiUrl/storage/v1/object/receipts/$alicePath" 'GET' @{
    'apikey' = $anonKey
    'Authorization' = "Bearer $($alice.Token)"
}
$aliceBytesMatch = ($aliceDl.Status -eq 200) -and ([Convert]::ToBase64String($aliceDl.Bytes) -eq [Convert]::ToBase64String($jpegBytes))
Assert-Check $aliceBytesMatch "Alice downloads receipt with exact byte match"

$bobDl = Invoke-HttpBytes "$apiUrl/storage/v1/object/receipts/$alicePath" 'GET' @{
    'apikey' = $anonKey
    'Authorization' = "Bearer $($bob.Token)"
}
$bobBytesMatch = ($bobDl.Status -eq 200) -and ([Convert]::ToBase64String($bobDl.Bytes) -eq [Convert]::ToBase64String($jpegBytes))
Assert-Check $bobBytesMatch "Bob (same household) downloads receipt with exact byte match"

# 5. Negative: Cross-household Carol CANNOT download H1 receipt
$carolDl = Invoke-HttpBytes "$apiUrl/storage/v1/object/receipts/$alicePath" 'GET' @{
    'apikey' = $anonKey
    'Authorization' = "Bearer $($carol.Token)"
}
Assert-Check ($carolDl.Status -in @(400, 403, 404)) "Cross-household Carol download rejected (HTTP $($carolDl.Status))"

# 6. Negative: Cross-household Carol CANNOT upload into H1 folder
$carolBadPath = "$h1Id/$([guid]::NewGuid().ToString()).jpg"
$carolUpload = Invoke-HttpBytes "$apiUrl/storage/v1/object/receipts/$carolBadPath" 'POST' @{
    'apikey' = $anonKey
    'Authorization' = "Bearer $($carol.Token)"
    'Content-Type' = 'image/jpeg'
} $jpegBytes
Assert-Check ($carolUpload.Status -in @(400, 403)) "Cross-household Carol upload into H1 rejected (HTTP $($carolUpload.Status))"

# 7. Negative: Unauthenticated / anon CANNOT download receipt
$anonDl = Invoke-HttpBytes "$apiUrl/storage/v1/object/receipts/$alicePath" 'GET' @{
    'apikey' = $anonKey
}
Assert-Check ($anonDl.Status -in @(400, 401, 403, 404)) "Unauthenticated/anon download rejected (HTTP $($anonDl.Status))"

# 8. Negative: Alice CANNOT attach a Storage object owned by Bob
$bobPath = "$h1Id/$([guid]::NewGuid().ToString()).jpg"
$bobUpload = Invoke-HttpBytes "$apiUrl/storage/v1/object/receipts/$bobPath" 'POST' @{
    'apikey' = $anonKey
    'Authorization' = "Bearer $($bob.Token)"
    'Content-Type' = 'image/jpeg'
} $jpegBytes
Assert-Check ($bobUpload.Status -eq 200) "Bob uploads his own JPEG to H1 Storage"

$foreignAttach = Invoke-Rpc $alice.Token 'attach_expense_receipt' @{
    p_household_id = $h1Id
    p_expense_id = $expenseId
    p_revision_id = $revisionId
    p_storage_path = $bobPath
}
Assert-Check ($foreignAttach.Status -eq 200 -and $foreignAttach.Json.ok -eq $false -and $foreignAttach.Json.code -eq 'RECEIPT_NOT_FOUND') "Alice cannot attach Bob-owned Storage object (RECEIPT_NOT_FOUND)"

# 9. Negative: Alice CANNOT delete receipt from Storage (immutability preserved)
$delRes = Invoke-HttpBytes "$apiUrl/storage/v1/object/receipts/$alicePath" 'DELETE' @{
    'apikey' = $anonKey
    'Authorization' = "Bearer $($alice.Token)"
}
Assert-Check ($delRes.Status -in @(400, 403, 404)) "Storage DELETE by uploader rejected (HTTP $($delRes.Status))"

$postDelDl = Invoke-HttpBytes "$apiUrl/storage/v1/object/receipts/$alicePath" 'GET' @{
    'apikey' = $anonKey
    'Authorization' = "Bearer $($alice.Token)"
}
Assert-Check ($postDelDl.Status -eq 200) "Receipt remains downloadable after rejected DELETE"

Write-Output "ALL $passed T13 LIVE STORAGE AND RECEIPT TESTS PASSED."
