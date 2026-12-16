# Dot-sourced by test-t05-security.ps1. Only its isolated PostgreSQL container is used.
function Assert-T05Race {
    param([bool]$Condition, [string]$Name)
    if (!$Condition) { throw "FAIL race: $Name" }
    Write-Output "PASS race: $Name"
}

function New-T05Transaction {
    param([string]$User, [string]$Statement, [string]$Application = '', [string]$Isolation = 'READ COMMITTED')
    $hold = if ($Application) { "SET LOCAL application_name='$Application'; SELECT pg_sleep(4);" } else { '' }
    return @"
BEGIN ISOLATION LEVEL $Isolation;
SET LOCAL "request.jwt.claim.sub" = '$User';
SET LOCAL "request.jwt.claims" = '{"sub":"$User","is_anonymous":false}';
SET LOCAL ROLE authenticated;
$Statement;
$hold
COMMIT;
"@
}

function Invoke-T05Race {
    param([string]$First, [string]$Second, [string]$Application, [bool]$ExpectSerializationFailure = $false)
    $job = Start-Job -ScriptBlock {
        param($Container, $Sql)
        $ErrorActionPreference = 'Continue'
        $output = $Sql | & docker.exe exec -i $Container psql -U postgres -d postgres -v ON_ERROR_STOP=1 -qAt 2>&1
        if ($LASTEXITCODE -ne 0) { throw "First connection failed: $($output -join ' ')" }
        $output | Where-Object { $_ -match '^\{' } | Select-Object -First 1
    } -ArgumentList $pg,$First
    try {
        $deadline = [DateTime]::UtcNow.AddSeconds(25)
        $ready = $false
        while ([DateTime]::UtcNow -lt $deadline) {
            $ready = (Invoke-T05Sql "SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE application_name='$Application' AND wait_event='PgSleep');").Trim() -eq 't'
            if ($ready) { break }
            if ($job.State -in @('Failed','Completed','Stopped')) { break }
            Start-Sleep -Milliseconds 150
        }
        if (!$ready) { throw 'First connection did not reach the lock hold.' }
        $secondResult = $null
        $serialization = $false
        try {
            $secondResult = @(Invoke-T05Sql $Second | Where-Object { $_ -match '^\{' }) | Select-Object -First 1
        } catch {
            if ($_.Exception.Message -match 'could not serialize access') { $serialization = $true }
            else { throw }
        }
        if (!(Wait-Job $job -Timeout 30)) { throw 'First connection timed out.' }
        if ($job.State -ne 'Completed') { throw 'First connection failed.' }
        $firstResult = Receive-Job $job -ErrorAction Stop
        if ($serialization -ne $ExpectSerializationFailure) { throw 'Unexpected serialization outcome.' }
        return @{ First=($firstResult | ConvertFrom-Json); Second=if ($secondResult) { $secondResult | ConvertFrom-Json } else { $null }; Serialized=$serialization }
    } finally {
        if ($job.State -eq 'Running') { Stop-Job $job }
        Remove-Job $job -Force
    }
}

Invoke-T05Sql @'
INSERT INTO auth.users(id,email,raw_user_meta_data,is_anonymous)
SELECT md5('race-user-'||n)::uuid,'race-'||n||'@example.invalid','{}',false FROM generate_series(1,32) n;
'@ | Out-Null
$users = @(Invoke-T05Sql "SELECT md5('race-user-'||n)::uuid FROM generate_series(1,32) n ORDER BY n;")
$first = New-T05Transaction $users[0] "SELECT public.create_household('Race home','race-create-a')" 't05-create'
$second = New-T05Transaction $users[0] "SELECT public.create_household('Other home','race-create-b')"
$r = Invoke-T05Race $first $second 't05-create'
Assert-T05Race ($r.First.ok -and $r.Second.code -eq 'MEMBERSHIP_CONFLICT') 'same user cannot create two active homes'
$house = $r.First.data.household_id
$hash = (Invoke-T05Sql "SELECT encode(extensions.digest(decode(repeat('a',64),'hex'),'sha256'),'hex');").Trim()
$invite = Invoke-T05Sql (New-T05Transaction $users[0] "SELECT public.create_invitation('$house','$hash','race-invite')")
Assert-T05Race (($invite | Where-Object { $_ -match '^\{' } | ConvertFrom-Json).ok) 'invitation created'
$r = Invoke-T05Race (New-T05Transaction $users[1] "SELECT public.join_household(repeat('a',64),'race-join-a')" 't05-join') (New-T05Transaction $users[2] "SELECT public.join_household(repeat('a',64),'race-join-b')") 't05-join'
Assert-T05Race ($r.First.ok -and $r.Second.code -eq 'INVALID_INVITATION') 'single-use invitation under contention'
$target = $r.First.data.member_id
$r = Invoke-T05Race (New-T05Transaction $users[0] "SELECT public.transfer_ownership('$house','$target','race-transfer-a')" 't05-transfer') (New-T05Transaction $users[0] "SELECT public.transfer_ownership('$house','$target','race-transfer-b')") 't05-transfer'
Assert-T05Race ($r.First.ok -and $r.Second.code -eq 'FORBIDDEN') 'concurrent transfer rechecks owner'
$r = Invoke-T05Race (New-T05Transaction $users[30] "SELECT public.create_household('RR home','rr-a')" 't05-rr' 'REPEATABLE READ') (New-T05Transaction $users[30] "SELECT public.create_household('RR other','rr-b')" '' 'REPEATABLE READ') 't05-rr' $true
Assert-T05Race ($r.First.ok -and $r.Serialized) 'repeatable read requires transaction retry'

# Last available slot, with separate valid invitations.
Invoke-T05Sql @'
BEGIN;
INSERT INTO public.households(id,name,created_by)
VALUES(md5('race-capacity-house')::uuid,'Capacity home',md5('race-user-10')::uuid);
INSERT INTO public.household_members(id,household_id,user_id,role)
SELECT md5('race-capacity-member-'||n)::uuid,md5('race-capacity-house')::uuid,
       md5('race-user-'||n)::uuid,CASE WHEN n=10 THEN 'owner' ELSE 'member' END
FROM generate_series(10,28) n;
INSERT INTO public.invitations(household_id,token_hash,expires_at,status,created_by_member_id)
SELECT md5('race-capacity-house')::uuid,
       encode(extensions.digest(decode(repeat(t,64),'hex'),'sha256'),'hex'),
       clock_timestamp()+interval '24 hours','pending',md5('race-capacity-member-10')::uuid
FROM (VALUES ('b'),('c')) tokens(t);
COMMIT;
'@ | Out-Null
$r = Invoke-T05Race (New-T05Transaction $users[28] "SELECT public.join_household(repeat('b',64),'capacity-a')" 't05-capacity') (New-T05Transaction $users[29] "SELECT public.join_household(repeat('c',64),'capacity-b')") 't05-capacity'
Assert-T05Race ($r.First.ok -and $r.Second.code -eq 'MEMBERSHIP_CONFLICT') 'last capacity slot cannot be claimed twice'

$r = Invoke-T05Race (New-T05Transaction $users[31] "SELECT public.create_household('Retry home','same-key')" 't05-idempotency') (New-T05Transaction $users[31] "SELECT public.create_household('Retry home','same-key')") 't05-idempotency'
Assert-T05Race ($r.First.ok -and $r.Second.ok -and $r.First.data.household_id -eq $r.Second.data.household_id) 'concurrent idempotent retry has one effect'