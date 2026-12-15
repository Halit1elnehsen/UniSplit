Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$scriptPath = Join-Path $PSScriptRoot "start-local.ps1"
$allPorts = @("55320", "55321", "55322", "55323", "55324", "55327", "55329")

function New-MockProfiles {
    param(
        [bool]$Domain = $true,
        [bool]$Private = $true,
        [bool]$Public = $true,
        [string]$AllowLocal = "True"
    )
    return @(
        [pscustomobject]@{ Name = "Domain"; Enabled = $Domain; AllowLocalFirewallRules = $AllowLocal },
        [pscustomobject]@{ Name = "Private"; Enabled = $Private; AllowLocalFirewallRules = $AllowLocal },
        [pscustomobject]@{ Name = "Public"; Enabled = $Public; AllowLocalFirewallRules = $AllowLocal }
    )
}

function Invoke-Case {
    param(
        [string]$Name,
        [bool]$ExpectPass,
        [scriptblock]$Profiles,
        [scriptblock]$Rules,
        [scriptblock]$PortFilter,
        [scriptblock]$AddrFilter,
        [scriptblock]$AppFilter,
        [scriptblock]$SvcFilter
    )

    $state = @{ Calls = 0 }
    $startSpy = {
        param($ArgsIgnored)
        $state.Calls++
        $global:LASTEXITCODE = 0
    }.GetNewClosure()

    $exitCode = 0
    try {
        & $scriptPath `
            -FirewallProfileProvider $Profiles `
            -FirewallRuleProvider $Rules `
            -PortFilterProvider $PortFilter `
            -AddressFilterProvider $AddrFilter `
            -ApplicationFilterProvider $AppFilter `
            -ServiceFilterProvider $SvcFilter `
            -StartCommand $startSpy 2>$null | Out-Null
        $exitCode = $LASTEXITCODE
    } catch {
        $exitCode = 1
    }

    if ($ExpectPass) {
        if ($exitCode -ne 0 -or $state.Calls -ne 1) {
            throw "FAIL [$Name]: expected exit=0 & startCalls=1, got exit=$exitCode & startCalls=$($state.Calls)"
        }
    } else {
        if ($exitCode -eq 0 -or $state.Calls -ne 0) {
            throw "FAIL [$Name]: expected exit!=0 & startCalls=0, got exit=$exitCode & startCalls=$($state.Calls)"
        }
    }

    Write-Output "PASS [$Name]: exit=$exitCode startCalls=$($state.Calls)"
}

$validProfiles = { New-MockProfiles }
$validRule = { param($N) @([pscustomobject]@{ DisplayName = $N; Enabled = "True"; Direction = "Inbound"; Action = "Block"; Profile = "Domain, Private, Public"; PolicyStoreSourceType = "Local" }) }
$validPort = { param($R) [pscustomobject]@{ Protocol = "TCP"; LocalPort = $allPorts } }
$validAddr = { param($R) [pscustomobject]@{ LocalAddress = "Any"; RemoteAddress = "Any" } }
$validApp = { param($R) [pscustomobject]@{ Program = "Any"; Package = "" } }
$validSvc = { param($R) [pscustomobject]@{ Service = "Any" } }

# 1. Positive case
Invoke-Case -Name "Valid ActiveStore TCP Inbound Block rule (all profiles, ports, Any addr/app/svc)" -ExpectPass $true `
    -Profiles $validProfiles -Rules $validRule -PortFilter $validPort -AddrFilter $validAddr -AppFilter $validApp -SvcFilter $validSvc

# 2. Negative: UDP rule
Invoke-Case -Name "Reject UDP protocol rule" -ExpectPass $false `
    -Profiles $validProfiles -Rules $validRule `
    -PortFilter { param($R) [pscustomobject]@{ Protocol = "UDP"; LocalPort = $allPorts } } `
    -AddrFilter $validAddr -AppFilter $validApp -SvcFilter $validSvc

# 3. Negative: Missing port (55322 omitted)
Invoke-Case -Name "Reject missing port (55322)" -ExpectPass $false `
    -Profiles $validProfiles -Rules $validRule `
    -PortFilter { param($R) [pscustomobject]@{ Protocol = "TCP"; LocalPort = @("55320","55321","55323","55324","55327","55329") } } `
    -AddrFilter $validAddr -AppFilter $validApp -SvcFilter $validSvc

# 4. Negative: Missing profile (Private only)
Invoke-Case -Name "Reject missing profiles (Private only)" -ExpectPass $false `
    -Profiles $validProfiles `
    -Rules { param($N) @([pscustomobject]@{ DisplayName = $N; Enabled = "True"; Direction = "Inbound"; Action = "Block"; Profile = "Private"; PolicyStoreSourceType = "Local" }) } `
    -PortFilter $validPort -AddrFilter $validAddr -AppFilter $validApp -SvcFilter $validSvc

# 5. Negative: Disabled firewall profile (Public disabled)
Invoke-Case -Name "Reject disabled Public firewall profile" -ExpectPass $false `
    -Profiles { New-MockProfiles -Public $false } -Rules $validRule -PortFilter $validPort -AddrFilter $validAddr -AppFilter $validApp -SvcFilter $validSvc

# 6. Negative: Wrong address scope (RemoteAddress != Any)
Invoke-Case -Name "Reject narrowed RemoteAddress scope" -ExpectPass $false `
    -Profiles $validProfiles -Rules $validRule -PortFilter $validPort `
    -AddrFilter { param($R) [pscustomobject]@{ LocalAddress = "Any"; RemoteAddress = "10.0.0.0/8" } } `
    -AppFilter $validApp -SvcFilter $validSvc

# 7. Negative: Wrong LocalAddress scope (LocalAddress != Any)
Invoke-Case -Name "Reject narrowed LocalAddress scope" -ExpectPass $false `
    -Profiles $validProfiles -Rules $validRule -PortFilter $validPort `
    -AddrFilter { param($R) [pscustomobject]@{ LocalAddress = "127.0.0.1"; RemoteAddress = "Any" } } `
    -AppFilter $validApp -SvcFilter $validSvc

# 8. Negative: Rule not found
Invoke-Case -Name "Reject missing firewall rule" -ExpectPass $false `
    -Profiles $validProfiles -Rules { param($N) @() } -PortFilter $validPort -AddrFilter $validAddr -AppFilter $validApp -SvcFilter $validSvc

# 9. Negative: GPO blocks local firewall rules (AllowLocalFirewallRules = False)
Invoke-Case -Name "Reject GPO AllowLocalFirewallRules=False for local rule" -ExpectPass $false `
    -Profiles { New-MockProfiles -AllowLocal "False" } -Rules $validRule -PortFilter $validPort -AddrFilter $validAddr -AppFilter $validApp -SvcFilter $validSvc

# 10. Negative: Rule scoped to unrelated application
Invoke-Case -Name "Reject rule scoped to unrelated Program" -ExpectPass $false `
    -Profiles $validProfiles -Rules $validRule -PortFilter $validPort -AddrFilter $validAddr `
    -AppFilter { param($R) [pscustomobject]@{ Program = "C:\Windows\System32\notepad.exe"; Package = "" } } `
    -SvcFilter $validSvc

# 11. Negative: Rule scoped to unrelated service
Invoke-Case -Name "Reject rule scoped to unrelated Service" -ExpectPass $false `
    -Profiles $validProfiles -Rules $validRule -PortFilter $validPort -AddrFilter $validAddr -AppFilter $validApp `
    -SvcFilter { param($R) [pscustomobject]@{ Service = "Spooler" } }

# 12. Negative: Disabled rule (Enabled = False)
Invoke-Case -Name "Reject disabled rule (Enabled=False)" -ExpectPass $false `
    -Profiles $validProfiles `
    -Rules { param($N) @([pscustomobject]@{ DisplayName = $N; Enabled = "False"; Direction = "Inbound"; Action = "Block"; Profile = "Domain, Private, Public"; PolicyStoreSourceType = "Local" }) } `
    -PortFilter $validPort -AddrFilter $validAddr -AppFilter $validApp -SvcFilter $validSvc

Write-Output "ALL 12 START-LOCAL SECURITY GATE TESTS PASSED."
