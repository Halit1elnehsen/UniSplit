[CmdletBinding()]
param(
    [switch]$CheckOnly,
    [string]$RuleName = "UniSplit Local Supabase - Block External Inbound",
    [string[]]$RequiredPorts = @("55320", "55321", "55322", "55323", "55324", "55327", "55329"),
    [string[]]$RequiredProfiles = @("Domain", "Private", "Public"),
    [string]$ProjectRoot = "",
    [scriptblock]$FirewallProfileProvider = { Get-NetFirewallProfile -PolicyStore ActiveStore },
    [scriptblock]$FirewallRuleProvider = { param($Name) Get-NetFirewallRule -PolicyStore ActiveStore -DisplayName $Name -ErrorAction SilentlyContinue },
    [scriptblock]$PortFilterProvider = { param($Rule) $Rule | Get-NetFirewallPortFilter -ErrorAction SilentlyContinue },
    [scriptblock]$AddressFilterProvider = { param($Rule) $Rule | Get-NetFirewallAddressFilter -ErrorAction SilentlyContinue },
    [scriptblock]$ApplicationFilterProvider = { param($Rule) $Rule | Get-NetFirewallApplicationFilter -ErrorAction SilentlyContinue },
    [scriptblock]$ServiceFilterProvider = { param($Rule) $Rule | Get-NetFirewallServiceFilter -ErrorAction SilentlyContinue },
    [scriptblock]$StartCommand = { param($StartArgs) & supabase start @StartArgs },
    [string[]]$SupabaseArgs = @()
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$resolvedRoot = if ([string]::IsNullOrWhiteSpace($ProjectRoot)) {
    (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
} else {
    (Resolve-Path $ProjectRoot).Path
}
$configPath = Join-Path $resolvedRoot "supabase\config.jsonc"

function Test-UniSplitConfigAndArgs {
    $failures = [System.Collections.Generic.List[string]]::new()

    # 1. Reject any unverified override or non-allowlisted CLI arguments.
    $allowedValueFlags = @("--log-level", "--output", "-o", "--output-format")
    $allowedBoolFlags = @("--debug")
    $i = 0
    while ($i -lt $SupabaseArgs.Count) {
        $arg = [string]$SupabaseArgs[$i]
        $flagName = ($arg -split '=', 2)[0]
        if ($flagName -in $allowedBoolFlags -and $arg -eq $flagName) {
            $i++
            continue
        }
        if ($flagName -in $allowedValueFlags) {
            if ($arg -match '=') {
                $i++
            } elseif (($i + 1) -lt $SupabaseArgs.Count) {
                $i += 2
            } else {
                $failures.Add("Flag '$arg' is missing its value.")
                $i++
            }
            continue
        }
        $failures.Add("Disallowed or unverified Supabase argument '$arg' is rejected (workdir/network/profile/exclude overrides are forbidden).")
        $i++
    }

    # 2. Verify supabase/config.jsonc exists, belongs to UniSplit, and all configured ports are covered.
    if (-not (Test-Path -LiteralPath $configPath)) {
        $failures.Add("Expected UniSplit Supabase config not found at '$configPath'.")
        return $failures
    }

    try {
        $rawLines = Get-Content -LiteralPath $configPath
        $stripped = ($rawLines | ForEach-Object { $_ -replace '^\s*//.*$', '' }) -join "`n"
        $stripped = [regex]::Replace($stripped, ',\s*([}\]])', '$1')
        $cfg = $stripped | ConvertFrom-Json
    } catch {
        $failures.Add("Failed to parse '$configPath': $($_.Exception.Message)")
        return $failures
    }

    if ([string]$cfg.project_id -ne "unisplit") {
        $failures.Add("Config project_id must be 'unisplit' (actual: '$($cfg.project_id)').")
    }

    $configuredPorts = [System.Collections.Generic.List[string]]::new()
    function Add-ConfigPortIfPresent {
        param($Obj, [string]$PropName)
        if ($null -ne $Obj -and $null -ne $Obj.PSObject.Properties[$PropName]) {
            $val = $Obj.PSObject.Properties[$PropName].Value
            if ($null -ne $val -and -not [string]::IsNullOrWhiteSpace([string]$val) -and [int]$val -gt 0) {
                $configuredPorts.Add([string]$val)
            }
        }
    }

    if ($null -ne $cfg.PSObject.Properties["api"]) { Add-ConfigPortIfPresent $cfg.api "port" }
    if ($null -ne $cfg.PSObject.Properties["db"]) {
        Add-ConfigPortIfPresent $cfg.db "port"
        Add-ConfigPortIfPresent $cfg.db "shadow_port"
        if ($null -ne $cfg.db.PSObject.Properties["pooler"]) { Add-ConfigPortIfPresent $cfg.db.pooler "port" }
    }
    if ($null -ne $cfg.PSObject.Properties["studio"]) { Add-ConfigPortIfPresent $cfg.studio "port" }
    if ($null -ne $cfg.PSObject.Properties["local_smtp"]) {
        Add-ConfigPortIfPresent $cfg.local_smtp "port"
        Add-ConfigPortIfPresent $cfg.local_smtp "smtp_port"
        Add-ConfigPortIfPresent $cfg.local_smtp "pop3_port"
    }
    if ($null -ne $cfg.PSObject.Properties["inbucket"]) {
        Add-ConfigPortIfPresent $cfg.inbucket "port"
        Add-ConfigPortIfPresent $cfg.inbucket "smtp_port"
        Add-ConfigPortIfPresent $cfg.inbucket "pop3_port"
    }
    if ($null -ne $cfg.PSObject.Properties["analytics"]) { Add-ConfigPortIfPresent $cfg.analytics "port" }

    $uncovered = @($configuredPorts | Where-Object { $_ -notin $RequiredPorts })
    if ($uncovered.Count -gt 0) {
        $failures.Add("Configured publishable ports in supabase/config.jsonc are not covered by firewall RequiredPorts: $($uncovered -join ', ').")
    }

    return $failures
}

function Test-UniSplitFirewallGate {
    $failures = [System.Collections.Generic.List[string]]::new()

    # 1. Verify effective ActiveStore firewall profiles (Domain, Private, Public) are enabled.
    $profiles = @(& $FirewallProfileProvider)
    $localRulesBlockedProfiles = [System.Collections.Generic.List[string]]::new()
    foreach ($reqProfile in $RequiredProfiles) {
        $match = $profiles | Where-Object { [string]$_.Name -eq $reqProfile } | Select-Object -First 1
        if ($null -eq $match) {
            $failures.Add("ActiveStore firewall profile '$reqProfile' was not found.")
        } else {
            if ([string]$match.Enabled -ne "True") {
                $failures.Add("ActiveStore firewall profile '$reqProfile' is disabled (Enabled=$($match.Enabled)).")
            }
            $allowLocalProp = $match.PSObject.Properties["AllowLocalFirewallRules"]
            if ($null -ne $allowLocalProp -and [string]$allowLocalProp.Value -eq "False") {
                $localRulesBlockedProfiles.Add($reqProfile)
            }
        }
    }

    # 2. Verify the UniSplit inbound block rule exists in ActiveStore and matches all security requirements.
    $rules = @(& $FirewallRuleProvider $RuleName)
    if ($rules.Count -eq 0 -or $null -eq $rules[0]) {
        $failures.Add("Required ActiveStore firewall rule '$RuleName' was not found.")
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

        $sourceTypeProp = $rule.PSObject.Properties["PolicyStoreSourceType"]
        $sourceType = if ($null -ne $sourceTypeProp) { [string]$sourceTypeProp.Value } else { "Local" }
        if ($sourceType -eq "Local" -and $localRulesBlockedProfiles.Count -gt 0) {
            $currentErrors.Add("GPO disables AllowLocalFirewallRules on profile(s): $($localRulesBlockedProfiles -join ', '); local rule is not enforced.")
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

        $appFilter = & $ApplicationFilterProvider $rule | Select-Object -First 1
        if ($null -eq $appFilter) {
            $currentErrors.Add("Rule has no application filter.")
        } else {
            if ([string]$appFilter.Program -ne "Any") {
                $currentErrors.Add("Rule Program filter must be 'Any' (Program=$($appFilter.Program)).")
            }
            $pkgProp = $appFilter.PSObject.Properties["Package"]
            if ($null -ne $pkgProp -and -not [string]::IsNullOrEmpty([string]$pkgProp.Value)) {
                $currentErrors.Add("Rule must not be restricted to a single App Package (Package=$($pkgProp.Value)).")
            }
        }

        $svcFilter = & $ServiceFilterProvider $rule | Select-Object -First 1
        if ($null -eq $svcFilter) {
            $currentErrors.Add("Rule has no service filter.")
        } else {
            if ([string]$svcFilter.Service -ne "Any") {
                $currentErrors.Add("Rule Service filter must be 'Any' (Service=$($svcFilter.Service)).")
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

$allFailures = [System.Collections.Generic.List[string]]::new()
foreach ($f in @(Test-UniSplitConfigAndArgs)) { $allFailures.Add($f) }
foreach ($f in @(Test-UniSplitFirewallGate)) { $allFailures.Add($f) }

if ($allFailures.Count -gt 0) {
    Write-Error ("SECURITY GATE FAILED (Supabase will NOT be started):`n - " + ($allFailures -join "`n - "))
    exit 1
}

Write-Output "SECURITY GATE PASSED: Verified UniSplit config ($resolvedRoot) and ActiveStore Windows Defender Firewall rule."
if ($CheckOnly) {
    exit 0
}

$pinnedArgs = @("--workdir", $resolvedRoot) + $SupabaseArgs
& $StartCommand $pinnedArgs
exit $LASTEXITCODE
