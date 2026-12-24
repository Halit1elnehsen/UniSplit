[CmdletBinding()]
param()
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$OutputEncoding = [Text.UTF8Encoding]::new($false)

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$net = 'unisplit-t16-storage-net'
$pgName = 'unisplit-t16-pg'
$authName = 'unisplit-t16-gotrue'
$restName = 'unisplit-t16-postgrest'
$storName = 'unisplit-t16-storage'

$authPort = 18811
$restPort = 18812
$storPort = 18813

$jwtSecret = 'super-secret-jwt-token-with-at-least-32-characters-long'
$anonKey = 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZS1kZW1vIiwicm9sZSI6ImFub24iLCJleHAiOjE5ODM4MTI5OTZ9.CRXP1A7WOeoJeXxjNni43kdQwgnWNReilDMblYTn_I0'
$serviceKey = 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZS1kZW1vIiwicm9sZSI6InNlcnZpY2Vfcm9sZSIsImV4cCI6MTk4MzgxMjk5Nn0.EGIM96RAZx35lJzdJsyH-qQwv8Hdp7fsn3W0YpN81IU'

$passed = 0
function Assert-Check([bool]$condition, [string]$label) {
    if (-not $condition) { throw "FAIL: $label" }
    $script:passed++
    Write-Output "PASS [$script:passed]: $label"
}

function Invoke-HttpJson([string]$Url, [string]$Method, [hashtable]$Headers, [string]$Body = '') {
    $req = [System.Net.HttpWebRequest]::Create($Url)
    $req.Method = $Method
    $req.Timeout = 15000
    foreach ($k in $Headers.Keys) {
        if ($k -eq 'Content-Type') { $req.ContentType = $Headers[$k] }
        else { $req.Headers.Add($k, $Headers[$k]) }
    }
    if ($Body -ne '') {
        $bytes = [System.Text.Encoding]::UTF8.GetBytes($Body)
        $req.ContentLength = $bytes.Length
        $s = $req.GetRequestStream()
        $s.Write($bytes, 0, $bytes.Length)
        $s.Close()
    }
    try {
        $resp = $req.GetResponse()
        $status = [int]$resp.StatusCode
        $r = [System.IO.StreamReader]::new($resp.GetResponseStream(), [System.Text.Encoding]::UTF8)
        $raw = $r.ReadToEnd(); $r.Close(); $resp.Close()
    } catch [System.Net.WebException] {
        if ($null -eq $_.Exception.Response) { throw }
        $resp = $_.Exception.Response
        $status = [int]$resp.StatusCode
        $r = [System.IO.StreamReader]::new($resp.GetResponseStream(), [System.Text.Encoding]::UTF8)
        $raw = $r.ReadToEnd(); $r.Close(); $resp.Close()
    }
    $json = $null
    try { if ($raw) { $json = $raw | ConvertFrom-Json } } catch {}
    return @{ Status = $status; Raw = $raw; Json = $json }
}

function Invoke-HttpBytes([string]$Url, [string]$Method, [hashtable]$Headers, [byte[]]$BodyBytes = $null) {
    $req = [System.Net.HttpWebRequest]::Create($Url)
    $req.Method = $Method
    $req.Timeout = 15000
    foreach ($k in $Headers.Keys) {
        if ($k -eq 'Content-Type') { $req.ContentType = $Headers[$k] }
        else { $req.Headers.Add($k, $Headers[$k]) }
    }
    if ($null -ne $BodyBytes) {
        $req.ContentLength = $BodyBytes.Length
        $s = $req.GetRequestStream()
        $s.Write($BodyBytes, 0, $BodyBytes.Length)
        $s.Close()
    }
    try {
        $resp = $req.GetResponse()
        $status = [int]$resp.StatusCode
        $ms = [System.IO.MemoryStream]::new()
        $resp.GetResponseStream().CopyTo($ms)
        $bytes = $ms.ToArray(); $ms.Dispose(); $resp.Close()
        return @{ Status = $status; Bytes = $bytes }
    } catch [System.Net.WebException] {
        if ($null -eq $_.Exception.Response) { throw }
        $resp = $_.Exception.Response
        $status = [int]$resp.StatusCode
        $ms = [System.IO.MemoryStream]::new()
        $resp.GetResponseStream().CopyTo($ms)
        $bytes = $ms.ToArray(); $ms.Dispose(); $resp.Close()
        return @{ Status = $status; Bytes = $bytes }
    }
}

function Wait-HttpReady([string]$Url) {
    for ($i = 0; $i -lt 60; $i++) {
        try {
            $res = Invoke-HttpJson $Url 'GET' @{}
            if ($res.Status -ge 200 -and $res.Status -lt 500) { return }
        } catch {}
        Start-Sleep -Milliseconds 500
    }
    throw "Timed out waiting for $Url"
}

function Get-Sha256Hex([string]$Text) {
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        $hash = $sha.ComputeHash([System.Text.Encoding]::UTF8.GetBytes($Text))
        return ([BitConverter]::ToString($hash) -replace '-', '').ToLowerInvariant()
    } finally { $sha.Dispose() }
}

function New-AuthUser([string]$Prefix, [string]$DisplayName) {
    $email = "${Prefix}_$([guid]::NewGuid().ToString('N').Substring(0,8))@example.edu"
    $password = 'UniSplit!2026#Test'
    $body = @{
        email = $email
        password = $password
        email_confirm = $true
        user_metadata = @{ display_name = $DisplayName }
    } | ConvertTo-Json -Compress
    $created = Invoke-HttpJson "http://127.0.0.1:$authPort/admin/users" 'POST' @{
        'apikey' = $serviceKey
        'Authorization' = "Bearer $serviceKey"
        'Content-Type' = 'application/json'
    } $body
    if ($created.Status -ne 200) { throw "Create user failed: $($created.Status) $($created.Raw)" }

    $loginBody = @{ email = $email; password = $password } | ConvertTo-Json -Compress
    $login = Invoke-HttpJson "http://127.0.0.1:$authPort/token?grant_type=password" 'POST' @{
        'apikey' = $anonKey
        'Content-Type' = 'application/json'
    } $loginBody
    if ($login.Status -ne 200 -or -not $login.Json.access_token) {
        throw "Login failed: $($login.Status) $($login.Raw)"
    }
    return @{ Id = [string]$created.Json.id; Token = [string]$login.Json.access_token }
}

function Invoke-Rpc([string]$Token, [string]$Fn, [hashtable]$Params) {
    $body = $Params | ConvertTo-Json -Depth 6 -Compress
    return Invoke-HttpJson "http://127.0.0.1:$restPort/rpc/$Fn" 'POST' @{
        'apikey' = $anonKey
        'Authorization' = "Bearer $Token"
        'Content-Type' = 'application/json'
    } $body
}

function Remove-QuietDockerResources {
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & docker rm -f $storName $restName $authName $pgName 2>&1 | Out-Null
        & docker network rm $net 2>&1 | Out-Null
    } finally {
        $ErrorActionPreference = $prev
    }
}

try {
    Remove-QuietDockerResources
    docker network create $net | Out-Null

    docker run -d --name $pgName --network $net `
        -e POSTGRES_PASSWORD=postgres `
        -e POSTGRES_DB=postgres `
        public.ecr.aws/supabase/postgres:17.12.0.010 | Out-Null

    $ready = 0
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        for ($i = 0; $i -lt 50; $i++) {
            & docker exec $pgName psql -U supabase_admin -d postgres -c 'SELECT 1' 2>&1 | Out-Null
            if ($LASTEXITCODE -eq 0) { $ready++; if ($ready -ge 3) { break } } else { $ready = 0 }
            Start-Sleep -Milliseconds 600
        }
    } finally {
        $ErrorActionPreference = $prevEap
    }

    $prepSql = @'
ALTER ROLE postgres WITH PASSWORD 'postgres' SUPERUSER;
ALTER ROLE supabase_auth_admin WITH PASSWORD 'postgres';
ALTER ROLE supabase_storage_admin WITH PASSWORD 'postgres';
ALTER ROLE authenticator WITH PASSWORD 'postgres';
CREATE SCHEMA IF NOT EXISTS extensions;
CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA extensions;
GRANT USAGE ON SCHEMA public, extensions, auth, storage TO anon, authenticated, service_role, postgres, authenticator;
GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA extensions TO anon, authenticated, service_role, postgres;
'@
    $prepSql | docker exec -i $pgName psql -U supabase_admin -d postgres -v ON_ERROR_STOP=1 -q
    if ($LASTEXITCODE -ne 0) { throw 'PG prep failed' }

    # Start GoTrue & Storage API first so they run their own auth/storage schema migrations
    docker run -d --name $authName --network $net -p "127.0.0.1:${authPort}:9999" `
        -e GOTRUE_API_HOST=0.0.0.0 `
        -e GOTRUE_API_PORT=9999 `
        -e API_EXTERNAL_URL="http://127.0.0.1:$authPort" `
        -e GOTRUE_SITE_URL="http://127.0.0.1:$authPort" `
        -e GOTRUE_DB_DRIVER=postgres `
        -e GOTRUE_DB_DATABASE_URL="postgres://supabase_auth_admin:postgres@${pgName}:5432/postgres?search_path=auth" `
        -e GOTRUE_JWT_SECRET="$jwtSecret" `
        -e GOTRUE_JWT_AUD=authenticated `
        -e GOTRUE_JWT_DEFAULT_GROUP_NAME=authenticated `
        -e GOTRUE_JWT_ADMIN_ROLES=service_role `
        -e GOTRUE_MAILER_AUTOCONFIRM=true `
        -e GOTRUE_EXTERNAL_EMAIL_ENABLED=true `
        public.ecr.aws/supabase/gotrue:v2.199.0 | Out-Null

    docker run -d --name $storName --network $net -p "127.0.0.1:${storPort}:5000" `
        -e ANON_KEY="$anonKey" `
        -e SERVICE_KEY="$serviceKey" `
        -e POSTGREST_URL="http://${restName}:3000" `
        -e PGRST_JWT_SECRET="$jwtSecret" `
        -e DATABASE_URL="postgres://supabase_storage_admin:postgres@${pgName}:5432/postgres" `
        -e FILE_SIZE_LIMIT=52428800 `
        -e STORAGE_BACKEND=file `
        -e FILE_STORAGE_BACKEND_PATH=/var/lib/storage `
        -e TENANT_ID=stub `
        -e REGION=local `
        -e GLOBAL_S3_BUCKET=stub `
        -e ENABLE_IMAGE_TRANSFORMATION=false `
        public.ecr.aws/supabase/storage-api:v1.106.5 | Out-Null

    docker run -d --name $restName --network $net -p "127.0.0.1:${restPort}:3000" `
        -e PGRST_DB_URI="postgres://authenticator:postgres@${pgName}:5432/postgres" `
        -e PGRST_DB_SCHEMAS="public,storage" `
        -e PGRST_DB_ANON_ROLE=anon `
        -e PGRST_JWT_SECRET="$jwtSecret" `
        public.ecr.aws/supabase/postgrest:v16.7 | Out-Null

    Wait-HttpReady "http://127.0.0.1:$authPort/health"
    Wait-HttpReady "http://127.0.0.1:$storPort/status"
    Wait-HttpReady "http://127.0.0.1:$restPort/"

    # Apply all UniSplit migrations after GoTrue & Storage initialized auth/storage schemas
    $migs = Get-ChildItem (Join-Path $repoRoot 'supabase\migrations\*.sql') | Sort-Object Name
    foreach ($m in $migs) {
        Get-Content $m.FullName -Raw -Encoding UTF8 | docker exec -i $pgName psql -U postgres -d postgres -v ON_ERROR_STOP=1 -q
        if ($LASTEXITCODE -ne 0) { throw "Migration failed: $($m.Name)" }
    }
    # Reload PostgREST schema cache
    docker kill --signal=SIGUSR1 $restName | Out-Null
    Start-Sleep -Seconds 1
    Assert-Check ($migs.Count -ge 16) "Applied $($migs.Count) migrations to live Auth+PostgREST+Storage stack"

    # Create 4 real JWT users: Alice (receiver), Bob (payer), Carol (3rd member), Dave (outsider)
    $alice = New-AuthUser 't16_alice' 'Alice'
    $bob = New-AuthUser 't16_bob' 'Bob'
    $carol = New-AuthUser 't16_carol' 'Carol'
    $dave = New-AuthUser 't16_dave' 'Dave'

    $h1 = Invoke-Rpc $alice.Token 'create_household' @{ p_name = 'T16 Ev'; p_idempotency_key = 't16-s-h1' }
    Assert-Check ($h1.Status -eq 200 -and $h1.Json.ok -eq $true) "Alice creates household H1"
    $h1Id = [string]$h1.Json.data.household_id
    $aliceM = [string]$h1.Json.data.member_id

    $codeBob = 'T16BOB01'
    $invB = Invoke-Rpc $alice.Token 'create_invitation' @{
        p_household_id = $h1Id; p_token_hash = (Get-Sha256Hex "unisplit:invite:v2:$codeBob"); p_idempotency_key = 't16-s-ib'
    }
    Assert-Check ($invB.Status -eq 200 -and $invB.Json.ok -eq $true) "Alice invites Bob"
    $joinB = Invoke-Rpc $bob.Token 'join_household' @{ p_token = $codeBob; p_idempotency_key = 't16-s-jb' }
    Assert-Check ($joinB.Status -eq 200 -and $joinB.Json.ok -eq $true) "Bob joins H1"
    $bobM = [string]$joinB.Json.data.member_id

    $codeCarol = 'T16CAR02'
    $invC = Invoke-Rpc $alice.Token 'create_invitation' @{
        p_household_id = $h1Id; p_token_hash = (Get-Sha256Hex "unisplit:invite:v2:$codeCarol"); p_idempotency_key = 't16-s-ic'
    }
    $joinC = Invoke-Rpc $carol.Token 'join_household' @{ p_token = $codeCarol; p_idempotency_key = 't16-s-jc' }
    Assert-Check ($joinC.Status -eq 200 -and $joinC.Json.ok -eq $true) "Carol joins H1 as 3rd member"

    $h2 = Invoke-Rpc $dave.Token 'create_household' @{ p_name = 'T16 Outsider Ev'; p_idempotency_key = 't16-s-h2' }
    Assert-Check ($h2.Status -eq 200 -and $h2.Json.ok -eq $true) "Dave creates isolated household H2"

    $cats = Invoke-Rpc $alice.Token 'list_categories' @{ p_locale = 'tr' }
    $firstCat = $cats.Json.data.categories[0]
    $catId = if ($firstCat.PSObject.Properties['category_id']) {
        [string]$firstCat.category_id
    } else {
        [string]$firstCat.id
    }
    $todayIso = (Get-Date).ToString('yyyy-MM-dd')
    $exp = Invoke-Rpc $alice.Token 'create_expense' @{
        p_household_id = $h1Id; p_payer_member_id = $aliceM; p_category_id = $catId
        p_amount_minor = 20000; p_expense_date = $todayIso; p_split_mode = 'equal'
        p_splits = @($aliceM, $bobM); p_description = 'Market'; p_idempotency_key = 't16-s-exp1'
    }
    Assert-Check ($exp.Status -eq 200 -and $exp.Json.ok -eq $true) "Alice creates 200 TL expense split with Bob"

    # Bob requests settlement WITH receipt (expects_receipt = true)
    $req = Invoke-Rpc $bob.Token 'request_settlement_with_receipt' @{
        p_household_id = $h1Id; p_receiver_member_id = $aliceM; p_amount_minor = 10000
        p_reason = 'Havale'; p_idempotency_key = 't16-s-req1'
    }
    Assert-Check ($req.Status -eq 200 -and $req.Json.ok -eq $true -and $req.Json.data.receipt_pending -eq $true) "Bob creates settlement expecting PDF receipt"
    $setId = [string]$req.Json.data.settlement_id

    # Cross-RPC idempotency check: reusing same key via request_settlement (without PDF) returns IDEMPOTENCY_CONFLICT
    $crossDup = Invoke-Rpc $bob.Token 'request_settlement' @{
        p_household_id = $h1Id; p_receiver_member_id = $aliceM; p_amount_minor = 10000
        p_reason = 'Havale'; p_idempotency_key = 't16-s-req1'
    }
    Assert-Check ($crossDup.Json.ok -eq $false -and $crossDup.Json.code -eq 'IDEMPOTENCY_CONFLICT') "Cross-RPC reuse of same idempotency key between PDF and non-PDF settlement RPCs blocked with IDEMPOTENCY_CONFLICT"

    # Alice CANNOT confirm before PDF upload+attach completes
    $earlyConf = Invoke-Rpc $alice.Token 'confirm_settlement' @{
        p_household_id = $h1Id; p_settlement_id = $setId; p_idempotency_key = 't16-s-early-conf'
    }
    Assert-Check ($earlyConf.Json.ok -eq $false -and $earlyConf.Json.code -eq 'RECEIPT_UPLOAD_PENDING') "Receiver blocked from confirming before PDF upload/attach completes"

    [byte[]]$pdfBytes = [System.Text.Encoding]::ASCII.GetBytes("%PDF-1.4`n1 0 obj<<>>endobj`ntrailer<<>>`n%%EOF")
    $path1 = "$($h1Id.ToLowerInvariant())/$($setId.ToLowerInvariant())/11111111-1111-4111-8111-111111111111.pdf"
    $path2 = "$($h1Id.ToLowerInvariant())/$($setId.ToLowerInvariant())/22222222-2222-4222-8222-222222222222.pdf"
    $badPath = "$($h1Id.ToLowerInvariant())/$($setId.ToLowerInvariant())/33333333-3333-4333-8333-333333333333.pdf"

    # Non-PDF MIME rejected by real Storage bucket
    $badMime = Invoke-HttpBytes "http://127.0.0.1:$storPort/object/settlement-receipts/$badPath" 'POST' @{
        'apikey' = $anonKey; 'Authorization' = "Bearer $($bob.Token)"; 'Content-Type' = 'image/png'; 'x-upsert' = 'false'
    } ([byte[]]@(0x89, 0x50, 0x4E, 0x47))
    Assert-Check ($badMime.Status -ge 400) "Storage rejects non-PDF MIME type (HTTP $($badMime.Status))"

    # > 5 MB PDF rejected by real Storage bucket
    [byte[]]$oversize = New-Object byte[] (5 * 1024 * 1024 + 64)
    [Array]::Copy($pdfBytes, 0, $oversize, 0, $pdfBytes.Length)
    $bigUp = Invoke-HttpBytes "http://127.0.0.1:$storPort/object/settlement-receipts/$badPath" 'POST' @{
        'apikey' = $anonKey; 'Authorization' = "Bearer $($bob.Token)"; 'Content-Type' = 'application/pdf'; 'x-upsert' = 'false'
    } $oversize
    Assert-Check ($bigUp.Status -ge 400) "Storage rejects >5MB PDF upload (HTTP $($bigUp.Status))"

    # Carol (3rd member) and Dave (outsider) CANNOT upload to Bob's settlement path
    $carolUp = Invoke-HttpBytes "http://127.0.0.1:$storPort/object/settlement-receipts/$badPath" 'POST' @{
        'apikey' = $anonKey; 'Authorization' = "Bearer $($carol.Token)"; 'Content-Type' = 'application/pdf'; 'x-upsert' = 'false'
    } $pdfBytes
    $daveUp = Invoke-HttpBytes "http://127.0.0.1:$storPort/object/settlement-receipts/$badPath" 'POST' @{
        'apikey' = $anonKey; 'Authorization' = "Bearer $($dave.Token)"; 'Content-Type' = 'application/pdf'; 'x-upsert' = 'false'
    } $pdfBytes
    Assert-Check ($carolUp.Status -ge 400 -and $daveUp.Status -ge 400) "3rd member (HTTP $($carolUp.Status)) and outsider (HTTP $($daveUp.Status)) denied upload"

    # Bob uploads valid PDF 1 and PDF 2
    $up1 = Invoke-HttpBytes "http://127.0.0.1:$storPort/object/settlement-receipts/$path1" 'POST' @{
        'apikey' = $anonKey; 'Authorization' = "Bearer $($bob.Token)"; 'Content-Type' = 'application/pdf'; 'x-upsert' = 'false'
    } $pdfBytes
    $up2 = Invoke-HttpBytes "http://127.0.0.1:$storPort/object/settlement-receipts/$path2" 'POST' @{
        'apikey' = $anonKey; 'Authorization' = "Bearer $($bob.Token)"; 'Content-Type' = 'application/pdf'; 'x-upsert' = 'false'
    } $pdfBytes
    Assert-Check ($up1.Status -eq 200 -and $up2.Status -eq 200) "Payer uploads valid PDF to private settlement-receipts bucket"

    # Bob attaches PDF 1 -> succeeds, different PDF 2 -> RECEIPT_ALREADY_ATTACHED
    $att1 = Invoke-Rpc $bob.Token 'attach_settlement_receipt' @{
        p_household_id = $h1Id; p_settlement_id = $setId; p_storage_path = $path1; p_file_name = 'dekont1.pdf'
    }
    $attDiff = Invoke-Rpc $bob.Token 'attach_settlement_receipt' @{
        p_household_id = $h1Id; p_settlement_id = $setId; p_storage_path = $path2; p_file_name = 'dekont2.pdf'
    }
    Assert-Check ($att1.Json.ok -eq $true -and $attDiff.Json.ok -eq $false -and $attDiff.Json.code -eq 'RECEIPT_ALREADY_ATTACHED') "Payer attaches PDF 1 and different PDF 2 is rejected with RECEIPT_ALREADY_ATTACHED"

    # Real Storage download: Payer (Bob) & Receiver (Alice) ALLOWED for ATTACHED PDF 1
    $bobDl = Invoke-HttpBytes "http://127.0.0.1:$storPort/object/settlement-receipts/$path1" 'GET' @{
        'apikey' = $anonKey; 'Authorization' = "Bearer $($bob.Token)"
    }
    $aliceDl = Invoke-HttpBytes "http://127.0.0.1:$storPort/object/settlement-receipts/$path1" 'GET' @{
        'apikey' = $anonKey; 'Authorization' = "Bearer $($alice.Token)"
    }
    Assert-Check ($bobDl.Status -eq 200 -and $aliceDl.Status -eq 200 -and $aliceDl.Bytes.Length -eq $pdfBytes.Length) "Payer and Receiver download exact attached PDF 1 bytes from private Storage"

    # Real Storage download: Receiver (Alice) DENIED for UNATTACHED PDF 2 in the same settlement folder
    $aliceUnattachedDl = Invoke-HttpBytes "http://127.0.0.1:$storPort/object/settlement-receipts/$path2" 'GET' @{
        'apikey' = $anonKey; 'Authorization' = "Bearer $($alice.Token)"
    }
    Assert-Check ($aliceUnattachedDl.Status -ge 400) "Receiver denied download of unattached PDF 2 (HTTP $($aliceUnattachedDl.Status))"

    # Real Storage download: 3rd member (Carol), Outsider (Dave), and Anon DENIED
    $carolDl = Invoke-HttpBytes "http://127.0.0.1:$storPort/object/settlement-receipts/$path1" 'GET' @{
        'apikey' = $anonKey; 'Authorization' = "Bearer $($carol.Token)"
    }
    $daveDl = Invoke-HttpBytes "http://127.0.0.1:$storPort/object/settlement-receipts/$path1" 'GET' @{
        'apikey' = $anonKey; 'Authorization' = "Bearer $($dave.Token)"
    }
    $anonDl = Invoke-HttpBytes "http://127.0.0.1:$storPort/object/settlement-receipts/$path1" 'GET' @{
        'apikey' = $anonKey
    }
    $carolList = Invoke-Rpc $carol.Token 'list_household_settlements' @{ p_household_id = $h1Id; p_limit = 10; p_offset = 0 }
    $carolSeesPath = $carolList.Json.data.settlements[0].receipt_path
    Assert-Check ($carolDl.Status -ge 400 -and $daveDl.Status -ge 400 -and $anonDl.Status -ge 400 -and $null -eq $carolSeesPath) "3rd member (HTTP $($carolDl.Status)), outsider (HTTP $($daveDl.Status)), and anon (HTTP $($anonDl.Status)) denied Storage download + null receipt_path"

    # Receiver confirms cleanly AFTER PDF attach, and same-PDF re-attach still succeeds
    $conf = Invoke-Rpc $alice.Token 'confirm_settlement' @{
        p_household_id = $h1Id; p_settlement_id = $setId; p_idempotency_key = 't16-s-conf-ok'
    }
    $reattachSame = Invoke-Rpc $bob.Token 'attach_settlement_receipt' @{
        p_household_id = $h1Id; p_settlement_id = $setId; p_storage_path = $path1; p_file_name = 'dekont1.pdf'
    }
    Assert-Check ($conf.Status -eq 200 -and $conf.Json.ok -eq $true -and $conf.Json.data.status -eq 'confirmed' -and $reattachSame.Json.ok -eq $true) "Receiver confirms after PDF attach and same-PDF re-attach still returns ok=true"

    # Former member who leaves household loses Storage download access while active receiver retains it
    $bobLeave = Invoke-Rpc $bob.Token 'leave_household' @{
        p_household_id = $h1Id; p_idempotency_key = 't16-s-bob-leave'
    }
    $bobFormerDl = Invoke-HttpBytes "http://127.0.0.1:$storPort/object/settlement-receipts/$path1" 'GET' @{
        'apikey' = $anonKey; 'Authorization' = "Bearer $($bob.Token)"
    }
    $aliceStillDl = Invoke-HttpBytes "http://127.0.0.1:$storPort/object/settlement-receipts/$path1" 'GET' @{
        'apikey' = $anonKey; 'Authorization' = "Bearer $($alice.Token)"
    }
    Assert-Check ($bobLeave.Status -eq 200 -and $bobLeave.Json.ok -eq $true -and $bobFormerDl.Status -ge 400 -and $aliceStillDl.Status -eq 200) "Former member denied Storage download after leaving (HTTP $($bobFormerDl.Status)) while active receiver retains access (HTTP $($aliceStillDl.Status))"

    Write-Output "T16_LIVE_STORAGE_PASSED=$passed"
} finally {
    Remove-QuietDockerResources
}
