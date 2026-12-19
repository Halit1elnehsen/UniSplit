# Dot-sourced by test-t03-auth.ps1 after its RLS checks, using its isolated Auth/PostgREST.
$script:t05HttpPassed = 0
function Assert-T05Http {
    param([bool]$Condition, [string]$Name)
    if (!$Condition) { throw "FAIL T05 HTTP: $Name" }
    $script:t05HttpPassed++
    Write-Output "PASS T05 HTTP: $Name"
}
$actors = @()
for ($i=1; $i -le 3; $i++) {
    $body = @{ email="synthetic-t05-$i-$nonce@example.invalid"; password="LocalTest-$nonce" } | ConvertTo-Json -Compress
    $signup = Invoke-T03Request 'http://127.0.0.1:9999/signup' '' 'POST' $body
    if ($signup.Status -ne 200 -or !$signup.Json.access_token) { throw 'T05 local signup failed.' }
    $actors += @{ Id=$signup.Json.user.id; Token=$signup.Json.access_token }
}
$body = @{ p_name='Synthetic T05'; p_idempotency_key='http-create' } | ConvertTo-Json -Compress
$r = Invoke-T03Request "$base/rpc/create_household" $actors[0].Token 'POST' $body
Assert-T05Http ($r.Status -eq 200 -and $r.Json.ok) 'authenticated create'
$house = $r.Json.data.household_id
$r = Invoke-T03Request "$base/rpc/create_household" '' 'POST' $body
Assert-T05Http ($r.Status -in @(401,403,404)) 'anonymous RPC denied'
$hash = (Invoke-T03Sql "SELECT encode(extensions.digest(decode(repeat('d',64),'hex'),'sha256'),'hex');").Trim()
$body = @{ p_household_id=$house; p_token_hash=$hash; p_idempotency_key='http-invite' } | ConvertTo-Json -Compress
$r = Invoke-T03Request "$base/rpc/create_invitation" $actors[2].Token 'POST' $body
Assert-T05Http ($r.Status -eq 200 -and $r.Json.code -eq 'FORBIDDEN') 'outsider cannot invite'
$r = Invoke-T03Request "$base/rpc/create_invitation" $actors[0].Token 'POST' $body
Assert-T05Http ($r.Status -eq 200 -and $r.Json.ok) 'owner creates invitation'
$body = @{ p_token=('d' * 64); p_idempotency_key='http-join' } | ConvertTo-Json -Compress
$r = Invoke-T03Request "$base/rpc/join_household" $actors[1].Token 'POST' $body
Assert-T05Http ($r.Status -eq 200 -and $r.Json.ok) 'member joins'
$member = $r.Json.data.member_id
$r = Invoke-T03Request "$base/rpc/get_my_household" $actors[2].Token 'POST' '{}'
Assert-T05Http ($r.Status -eq 200 -and $r.Json.code -eq 'NOT_FOUND') 'outsider cannot read household'
$r = Invoke-T03Request "$base/rpc/get_my_household" $actors[1].Token 'POST' '{}'
Assert-T05Http ($r.Status -eq 200 -and @($r.Json.data.members).Count -eq 2) 'member reads active household'
Assert-T05Http (
    $r.Status -eq 200 -and
    $r.Json.data.current_member_id -match '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
) 'member reads caller membership context'
$body = @{ p_household_id=$house; p_target_member_id=$member; p_idempotency_key='http-transfer' } | ConvertTo-Json -Compress
$r = Invoke-T03Request "$base/rpc/transfer_ownership" $actors[0].Token 'POST' $body
Assert-T05Http ($r.Status -eq 200 -and $r.Json.ok) 'owner transfers'
$r = Invoke-T03Request "$base/rpc/create_invitation" $actors[0].Token 'POST' (@{ p_household_id=$house; p_token_hash=('e' * 64); p_idempotency_key='http-old-owner' } | ConvertTo-Json -Compress)
Assert-T05Http ($r.Status -eq 200 -and $r.Json.code -eq 'FORBIDDEN') 'former owner cannot invite'
Write-Output "T05_HTTP_PASS=$script:t05HttpPassed"
