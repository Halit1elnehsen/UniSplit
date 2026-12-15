[CmdletBinding()]
param(
    [switch]$CheckOnly,
    [string]$RuleName = "UniSplit Local Supabase - Block External Inbound",
    [string[]]$RequiredPorts = @("55320", "55321", "55322", "55323", "55324", "55327", "55329"),
    [string[]]$RequiredProfiles = @("Domain", "Private", "Public"),
    [scriptblock]$FirewallProfileProvider = { Get-NetFirewallProfile },
    [scriptblock]$FirewallRuleProvider = { param($Name) Get-NetFirewallRule -DisplayName $Name -ErrorAction SilentlyContinue },
    [scriptblock]$PortFilterProvider = { param($Rule) $Rule | Get-NetFirewallPortFilter -ErrorAction SilentlyContinue },
    [scriptblock]$AddressFilterProvider = { param($Rule) $Rule | Get-NetFirewallAddressFilter -ErrorAction SilentlyContinue },
    [scriptblock]$StartCommand = { param($StartArgs) & supabase start @StartArgs },
    [string[]]$SupabaseArgs = @()
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

function Test-UniSplitFirewallGate {
    $failures = [System.Collections.Generic.List[string]]::new()

    # 1. Verify all Windows Defender Firewall profiles (Domain, Private, Public) are enabled.
    $profiles = @(& $FirewallProfileProvider)
    foreach ($reqProfile in $RequiredProfiles) {
        $match = $profiles | Where-Object { [string]$_.Name -eq $reqProfile } | Select-Object -First 1
        if ($null -eq $match) {
            $failures.Add("Firewall profile '$reqProfile' was not found.")
        } elseif ([string]$match.Enabled -ne "True") {
            $failures.Add("Firewall profile '$reqProfile' is disabled (Enabled=$($match.Enabled)).")
        }
    }

    # 2. Verify the UniSplit inbound block rule exists and matches all security requirements.
    $rules = @(& $FirewallRuleProvider $RuleName)
    if ($rules.Count -eq 0 -or $null -eq $rules[0]) {
        $failures.Add("Required firewall rule '$RuleName' was not found.")
        return $failures
    }

    $validRuleFound = $false
    $ruleErrors = [System.Collections.Generic.List[string]]::new()

    foreach ($rule in $rules) {
        $currentErrors = [System.Collections.Generic.List[string]]::new()

        if ([string]$rule.Enabled -ne "True") {
            $currentErrors.Add("Rule is not enabled (Enabled=$($rule.Enabled)).")
        }
        if ([string]$rule.Direction -ne "Inbound") {
            $currentErrors.Add("Rule direction is not Inbound (Direction=$($rule.Direction)).")
        }
        if ([string]$rule.Action -ne "Block") {
            $currentErrors.Add("Rule action is not Block (Action=$($rule.Action)).")
        }

        $profileText = [string]$rule.Profile
        if ($profileText -ne "Any") {
            $presentProfiles = $profileText -split '\s*,\s*' | Where-Object { $_ -ne "" }
            foreach ($reqProfile in $RequiredProfiles) {
                if ($reqProfile -notin $presentProfiles) {
                    $currentErrors.Add("Rule profile '$profileText' is missing '$reqProfile'.")
                }
            }
        }

        $portFilter = & $PortFilterProvider $rule | Select-Object -First 1
        if ($null -eq $portFilter) {
            $currentErrors.Add("Rule has no port filter.")
        } else {
            if ([string]$portFilter.Protocol -ne "TCP") {
                $currentErrors.Add("Rule protocol must be TCP (Protocol=$($portFilter.Protocol)).")
            }
            $ports = @($portFilter.LocalPort | ForEach-Object { [string]$_ })
            $missingPorts = @($RequiredPorts | Where-Object { $_ -notin $ports })
            if ($missingPorts.Count -gt 0) {
                $currentErrors.Add("Rule is missing required local ports: $($missingPorts -join ', ').")
            }
        }

        $addressFilter = & $AddressFilterProvider $rule | Select-Object -First 1
        if ($null -eq $addressFilter) {
            $currentErrors.Add("Rule has no address filter.")
        } else {
            if ([string]$addressFilter.LocalAddress -ne "Any") {
                $currentErrors.Add("Rule LocalAddress must be 'Any' to cover IPv4/IPv6 (LocalAddress=$($addressFilter.LocalAddress)).")
            }
            if ([string]$addressFilter.RemoteAddress -ne "Any") {
                $currentErrors.Add("Rule RemoteAddress must be 'Any' to block all external IPv4/IPv6 sources (RemoteAddress=$($addressFilter.RemoteAddress)).")
            }
        }

        if ($currentErrors.Count -eq 0) {
            $validRuleFound = $true
            break
        } else {
            foreach ($err in $currentErrors) {
                $ruleErrors.Add($err)
            }
        }
    }

    if (-not $validRuleFound) {
        foreach ($err in $ruleErrors) {
            $failures.Add($err)
        }
    }

    return $failures
}

$gateFailures = @(Test-UniSplitFirewallGate)
if ($gateFailures.Count -gt 0) {
    Write-Error ("SECURITY GATE FAILED (Supabase will NOT be started):`n - " + ($gateFailures -join "`n - "))
    exit 1
}

Write-Output "SECURITY GATE PASSED: Active Windows Defender Firewall profiles and inbound TCP Block rule verified."
if ($CheckOnly) {
    exit 0
}

& $StartCommand $SupabaseArgs
exit $LASTEXITCODE
