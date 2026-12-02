#Requires -Version 7.5
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'ProductionStanding.ps1')
. (Join-Path $PSScriptRoot 'TenantSettingsRollout.ps1')

function Assert-Equal($Expected, $Actual, [string]$Reason) {
    if ($Expected -cne $Actual) { throw $Reason }
}
function Assert-Refused([scriptblock]$Action, [string]$Reason) {
    try { $null = & $Action }
    catch {
        if ($_.Exception.Message -ceq $Reason) { return }
        throw
    }
    throw "Expected refusal: $Reason"
}

$baseline = @{SHALE_APP_USER='ordinary'; SHALE_APP_PASS='ordinary-pass';
    SHALE_RT_USER='runtime'; SHALE_AI_CIMD_RUNTIME_APPROVAL_PASSWORD='existing-secret';
    SHALE_AI_CIMD_CONTRACTVERSION='UNTIL_REVOKED_V1'}
foreach ($key in (Get-ProductionStandingFlags)) { $baseline[$key] = 'true' }
$secret = 'A!a1' + ('x' * 64)
$keys = Get-TenantSettingsKeys
$off = New-TenantSettingsAppProjection $baseline $false ''
$installed = New-TenantSettingsAppProjection $off $false $secret
$on = New-TenantSettingsAppProjection $installed $true ''
$rollback = New-TenantSettingsAppProjection $on $false ''

foreach ($key in $baseline.Keys) {
    if ($key -cin (Get-ProductionStandingFlags)) {
        Assert-Equal 'false' $off[$key] 'Every serving flag must go OFF before installation.'
        Assert-Equal 'true' $on[$key] 'Every reviewed serving flag must return ON.'
    } else {
        foreach ($projection in @($off,$installed,$on,$rollback)) {
            Assert-Equal $baseline[$key] $projection[$key] "Unrelated setting changed: $key"
        }
    }
}
Assert-Equal ($baseline.Count + 4) $installed.Count 'Scope is exactly four additive settings.'
Assert-Equal 'shale_prod_ai_tenant_policy_settings_v1' $installed[$keys[2]] 'Dedicated identity required.'
Assert-Equal $secret $installed[$keys[3]] 'Intended credential must be installed.'
Assert-Equal 'false' $installed[$keys[0]] 'Dormant configuration must retain Settings OFF.'
Assert-Equal 'true' $on[$keys[0]] 'Serving must activate Settings.'
Assert-Equal 'false' $rollback[$keys[0]] 'Recovery must disable Settings.'
Assert-Equal $null $baseline[$keys[0]] 'The reviewed baseline must never be mutated.'
Assert-Refused { New-TenantSettingsAppProjection $installed $false $secret } 'SETTINGS_CONFIGURATION_ALREADY_PRESENT'
Assert-Refused { New-TenantSettingsAppProjection $off $true $secret } 'SETTINGS_CONFIGURATION_SCOPE_REFUSED'
Assert-Refused { New-TenantSettingsAppProjection $off $false 'invalid' } 'SETTINGS_CONFIGURATION_SCOPE_REFUSED'
$off['SHALE_AI_CIMD_RUNTIME_APPROVAL_PASSWORD'] = $secret
Assert-Refused { New-TenantSettingsAppProjection $off $false $secret } 'SETTINGS_PASSWORD_REUSE_REFUSED'
$off.Remove('SHALE_AI_ENABLED')
Assert-Refused { New-TenantSettingsAppProjection $off $false '' } 'REVIEWED_SERVING_FLAGS_REQUIRED'

$prior = 'java -Duser.timezone=UTC -jar /home/site/wwwroot/shale-mcp-dormant-' + ('a' * 32) + '.jar'
$file = 'shale-mcp-settings-' + ('b' * 64) + '.jar'
Assert-Equal "java -Duser.timezone=UTC -jar /home/site/wwwroot/$file" (Get-TenantSettingsStartup $prior $file) 'Change the JAR pointer only.'
Assert-Refused { Get-TenantSettingsStartup $prior 'shale-server.jar' } 'REVIEWED_STARTUP_POINTER_REQUIRED'
Assert-Refused { Get-TenantSettingsStartup "$prior -Dshale.ai.enabled=true" $file } 'REVIEWED_STARTUP_POINTER_REQUIRED'
Assert-Refused { Get-TenantSettingsStartup "$prior $prior" $file } 'REVIEWED_STARTUP_POINTER_REQUIRED'

$paths = @('Start-TenantSettingsRollout.ps1','tenant-settings/Invoke-NativeAttestation.ps1',
    'TenantSettingsRollout.ps1','ProductionStanding.ps1')
foreach ($path in $paths) {
    $parseErrors = $null
    $null = [System.Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot $path), [ref]$null, [ref]$parseErrors)
    Assert-Equal 0 $parseErrors.Count "PowerShell parse error in $path"
}
'PASS Tenant Settings staged projection, scope, pointer, and script syntax'
