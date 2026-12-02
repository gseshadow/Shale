# Definitions for the production Settings successor. Import performs no I/O.
Set-StrictMode -Version Latest

function Get-TenantSettingsKeys {
    return @('SHALE_AI_TENANT_POLICY_SETTINGS_ENABLED',
        'SHALE_AI_CIMD_RUNTIME_TENANT_POLICY_SETTINGS_JDBC_URL',
        'SHALE_AI_CIMD_RUNTIME_TENANT_POLICY_SETTINGS_USERNAME',
        'SHALE_AI_CIMD_RUNTIME_TENANT_POLICY_SETTINGS_PASSWORD')
}

function Copy-TenantSettingsAppSettings($Settings) {
    $copy = [Collections.Hashtable]::new([StringComparer]::Ordinal)
    foreach ($key in $Settings.Keys) { $copy.Add($key, $Settings[$key]) }
    return $copy
}

function New-TenantSettingsAppProjection($Settings, [bool]$Serving, [string]$NewSecret) {
    $copy = Copy-TenantSettingsAppSettings $Settings
    foreach ($key in (Get-ProductionStandingFlags)) {
        if (-not $copy.ContainsKey($key) -or $copy[$key] -cnotin @('true','false')) {
            throw 'REVIEWED_SERVING_FLAGS_REQUIRED'
        }
        $copy[$key] = $Serving.ToString().ToLowerInvariant()
    }
    $keys = Get-TenantSettingsKeys
    if ($NewSecret) {
        if ($Serving -or $NewSecret -cnotmatch '^A!a1[A-Za-z0-9+/]{64}$') { throw 'SETTINGS_CONFIGURATION_SCOPE_REFUSED' }
        foreach ($key in $keys) {
            if ($Settings.ContainsKey($key)) { throw 'SETTINGS_CONFIGURATION_ALREADY_PRESENT' }
        }
        foreach ($key in $Settings.Keys) {
            if ($key.EndsWith('PASSWORD', [StringComparison]::OrdinalIgnoreCase) -and $Settings[$key] -ceq $NewSecret) {
                throw 'SETTINGS_PASSWORD_REUSE_REFUSED'
            }
        }
        $copy[$keys[1]] = 'jdbc:sqlserver://shale.database.windows.net;databaseName=Shale'
        $copy[$keys[2]] = 'shale_prod_ai_tenant_policy_settings_v1'
        $copy[$keys[3]] = $NewSecret
    }
    if ($copy.ContainsKey($keys[3])) {
        $copy[$keys[0]] = $Serving.ToString().ToLowerInvariant()
    }
    return $copy
}

function Get-TenantSettingsStartup([string]$Startup, [string]$Artifact) {
    $source = [regex]'/home/site/wwwroot/shale-mcp-dormant-[a-f0-9]{32}\.jar(?=\s|$)'
    if ($source.Matches($Startup).Count -ne 1 -or
        $Startup -imatch 'shale[._-]ai|spring[._-]config|spring[._-]application[._-]json|profiles.active\s*=\s*(dev|local|test)' -or
        $Artifact -cnotmatch '^shale-mcp-settings-[a-f0-9]{64}\.jar$') {
        throw 'REVIEWED_STARTUP_POINTER_REQUIRED'
    }
    return $source.Replace($Startup, '/home/site/wwwroot/' + $Artifact)
}
