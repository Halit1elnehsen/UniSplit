# Uses the isolated GoTrue/PostgREST environment and T05 synthetic actors.
$script:t07HttpPassed = 0
function Assert-T07Http {
    param([bool]$Condition, [string]$Name)
    if (!$Condition) { throw "FAIL T07 HTTP: $Name" }
    $script:t07HttpPassed++
    Write-Output "PASS T07 HTTP: $Name"
}
$snapshot = Invoke-T03Request "$base/rpc/get_my_household" $actors[0].Token 'POST' '{}'
$debtor = ($snapshot.Json.data.members | Where-Object { $_.member_id -ne $member }).member_id
$categories = Invoke-T03Request "$base/rpc/list_categories" $actors[0].Token 'POST' '{"p_locale":"tr"}'
$date = (Invoke-T03Sql "SELECT (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date;").Trim()
$body = @{
    p_household_id=$house; p_payer_member_id=$member; p_category_id=$categories.Json.data.categories[0].category_id
    p_amount_minor=101; p_expense_date=$date; p_split_mode='equal'; p_splits=@($debtor)
    p_description='Synthetic T07'; p_idempotency_key='t07-http-expense'
} | ConvertTo-Json -Compress
$r = Invoke-T03Request "$base/rpc/create_expense" $actors[0].Token 'POST' $body
Assert-T07Http ($r.Status -eq 200 -and $r.Json.ok) 'expense created'
$body = @{ p_household_id=$house } | ConvertTo-Json -Compress
$r = Invoke-T03Request "$base/rpc/get_household_balances" $actors[0].Token 'POST' $body
Assert-T07Http ($r.Status -eq 200 -and $r.Json.ok -and @($r.Json.data.pairs).Count -eq 1 -and
    $r.Json.data.pairs[0].debtor_member_id -eq $debtor -and $r.Json.data.pairs[0].amount_minor -eq 101) 'live balance'
$r = Invoke-T03Request "$base/rpc/get_household_balances" $actors[2].Token 'POST' $body
Assert-T07Http ($r.Status -eq 200 -and $r.Json.code -eq 'FORBIDDEN') 'foreign household denied'
$r = Invoke-T03Request "$base/rpc/get_household_balances" '' 'POST' $body
Assert-T07Http ($r.Status -in @(401,403,404)) 'anonymous denied'
$year = [int]$date.Substring(0,4)
$month = [int]$date.Substring(5,2)
$body = @{ p_household_id=$house; p_year=$year; p_month=$month } | ConvertTo-Json -Compress
$r = Invoke-T03Request "$base/rpc/get_household_period_balances" $actors[1].Token 'POST' $body
Assert-T07Http ($r.Status -eq 200 -and $r.Json.ok -and @($r.Json.data.pairs).Count -eq 1) 'period balance'
$r = Invoke-T03Request "$base/rpc/get_household_period_balances" $actors[2].Token 'POST' $body
Assert-T07Http ($r.Status -eq 200 -and $r.Json.code -eq 'FORBIDDEN') 'foreign period denied'
Write-Output "T07_HTTP_PASS=$script:t07HttpPassed"
