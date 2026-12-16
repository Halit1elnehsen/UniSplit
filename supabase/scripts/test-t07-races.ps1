# Dot-sourced by test-t07-security.ps1. Only its isolated PostgreSQL container is used.
function Assert-T07Race {
    param([bool]$Condition, [string]$Name)
    if (!$Condition) { throw "FAIL race: $Name" }
    Write-Output "PASS race: $Name"
}

function New-T07Transaction {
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

function Invoke-T07Race {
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
            $ready = (Invoke-T07Sql "SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE application_name='$Application' AND wait_event='PgSleep');").Trim() -eq 't'
            if ($ready) { break }
            if ($job.State -in @('Failed','Completed','Stopped')) { break }
            Start-Sleep -Milliseconds 150
        }
        if (!$ready) { throw 'First connection did not reach the lock hold.' }
        $secondResult = $null
        $serialization = $false
        try {
            $secondResult = @(Invoke-T07Sql $Second | Where-Object { $_ -match '^\{' }) | Select-Object -First 1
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

Invoke-T07Sql @'
INSERT INTO auth.users(id,email,raw_user_meta_data,is_anonymous)
SELECT md5('t07-race-user-'||n)::uuid,'t07-race-'||n||'@example.invalid','{}',false FROM generate_series(1,2) n;
BEGIN;
INSERT INTO public.households(id,name,created_by)
VALUES(md5('t07-race-house')::uuid,'Race',md5('t07-race-user-1')::uuid);
INSERT INTO public.household_members(id,household_id,user_id,role)
SELECT md5('t07-race-member-'||n)::uuid,md5('t07-race-house')::uuid,md5('t07-race-user-'||n)::uuid,
 CASE WHEN n=1 THEN 'owner' ELSE 'member' END FROM generate_series(1,2) n;
COMMIT;
'@ | Out-Null
$user = (Invoke-T07Sql "SELECT md5('t07-race-user-1')::uuid;").Trim()
$house = (Invoke-T07Sql "SELECT md5('t07-race-house')::uuid;").Trim()
$payer = (Invoke-T07Sql "SELECT md5('t07-race-member-1')::uuid;").Trim()
$member = (Invoke-T07Sql "SELECT md5('t07-race-member-2')::uuid;").Trim()
$category = (Invoke-T07Sql "SELECT id FROM public.categories WHERE code='other';").Trim()
$today = (Invoke-T07Sql "SELECT (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date;").Trim()
$create = "SELECT public.create_expense('$house','$payer','$category',100,'$today','equal','[`"$member`"]'::jsonb,'Race',"
$read = "SELECT public.get_household_balances('$house')"
$r = Invoke-T07Race (New-T07Transaction $user "${create}'race-1')" 't07-read') (New-T07Transaction $user $read) 't07-read'
Assert-T07Race ($r.First.ok -and $r.Second.ok -and @($r.Second.data.pairs).Count -eq 0) 'read sees committed snapshot only'
$after = Invoke-T07Sql (New-T07Transaction $user $read)
$afterJson = ($after | Where-Object { $_ -match '^\{' } | Select-Object -First 1) | ConvertFrom-Json
Assert-T07Race (@($afterJson.data.pairs).Count -eq 1 -and $afterJson.data.pairs[0].amount_minor -eq 100) 'committed expense appears in balance'
$check = "BEGIN; SELECT unisplit_security.lock_household('$house'); SELECT jsonb_build_object('can_leave',can_leave) FROM unisplit_security.member_departure_check('$house','$member'); COMMIT;"
$r = Invoke-T07Race (New-T07Transaction $user "${create}'race-2')" 't07-leave') $check 't07-leave'
Assert-T07Race ($r.First.ok -and !$r.Second.can_leave) 'departure check under household lock sees new debt'
$rr = "BEGIN ISOLATION LEVEL REPEATABLE READ; SELECT unisplit_security.lock_household('$house'); SELECT jsonb_build_object('ok',true); COMMIT;"
$r = Invoke-T07Race (New-T07Transaction $user "${create}'race-3')" 't07-rr') $rr 't07-rr' $true
Assert-T07Race ($r.First.ok -and $r.Serialized) 'repeatable read requires full transaction retry'