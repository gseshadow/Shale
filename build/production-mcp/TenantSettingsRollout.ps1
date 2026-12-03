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
            if ($key -ceq $keys[0] -and $Settings[$key] -ceq 'false') { continue }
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

function Get-TenantSettingsResumeJar([string]$Startup) {
    $java = '(?:exec )?(?:/[a-zA-Z0-9/._-]+/)?java'
    $option = '(?:-Duser\.timezone=[a-zA-Z0-9_./:+-]+|-Xm[sx][0-9]+[kKmMgG]?|-XX:(?:Initial|Max)RAMPercentage=[0-9.]+)'
    $pointer = [regex]::Match($Startup, "\A$java (?:$option )*-jar /home/site/wwwroot/(shale-[a-zA-Z0-9][a-zA-Z0-9._-]{0,140}\.jar)(?: --spring\.profiles\.active=azure)?\z")
    if (-not $pointer.Success) { throw 'REVIEWED_RESUME_STARTUP_REQUIRED' }
    return $pointer.Groups[1].Value
}

function Assert-TenantSettingsResumeOff($Settings) {
    foreach ($key in (Get-ProductionStandingFlags)) {
        if ($Settings[$key] -cne 'false') { throw 'REVIEWED_RESUME_OFF_BASELINE_REQUIRED' }
    }
    $allowed = @(Get-ProductionStandingFlags) + (Get-TenantSettingsKeys)[0]
    $normalizedAllowed = $allowed -replace '_',''
    foreach ($key in $Settings.Keys) {
        $normalized = $key -replace '[^a-zA-Z0-9]', ''
        if ($normalized -imatch '^SHALEAI.*(?:ENABLED|SLOWVERIFICATION)$' -and
            (($normalized -iin $normalizedAllowed -and $key -cnotin $allowed) -or $Settings[$key] -cne 'false')) {
            throw 'REVIEWED_RESUME_OFF_BASELINE_REQUIRED'
        }
    }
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

function Get-TenantSettingsGit {
    $name = if ($IsWindows) { 'git.exe' } else { 'git' }
    $command = Get-Command -Name $name -CommandType Application -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if (-not $command) { throw 'GIT_APPLICATION_NOT_FOUND' }
    return $command.Path
}

function Invoke-TenantSettingsGit([string]$Git, [string]$Root, [string[]]$Arguments) {
    $start = [Diagnostics.ProcessStartInfo]::new($Git)
    $start.WorkingDirectory = $Root
    $start.UseShellExecute = $false
    $start.CreateNoWindow = $true
    $start.RedirectStandardOutput = $true
    $start.RedirectStandardError = $true
    $start.StandardOutputEncoding = [Text.Encoding]::UTF8
    # Git must inspect this checkout and its index, regardless of the calling shell's context.
    foreach ($name in @('GIT_DIR','GIT_WORK_TREE','GIT_COMMON_DIR','GIT_INDEX_FILE','GIT_NAMESPACE')) {
        $null = $start.Environment.Remove($name)
    }
    foreach ($argument in $Arguments) { $start.ArgumentList.Add($argument) }

    $process = [Diagnostics.Process]::new()
    $process.StartInfo = $start
    $started = $false
    try {
        try { $started = $process.Start() }
        catch { throw 'GIT_PROCESS_START_FAILED' }
        if (-not $started) { throw 'GIT_PROCESS_START_FAILED' }
        $stdout = $process.StandardOutput.ReadToEndAsync()
        $stderr = $process.StandardError.ReadToEndAsync()
        # Selecting the first stdout line in a PowerShell pipeline can leave LASTEXITCODE stale.
        if (-not $process.WaitForExit(30000)) { throw 'GIT_PROCESS_TIMEOUT' }
        $null = $stderr.GetAwaiter().GetResult()
        return @{ExitCode=$process.ExitCode; Output=$stdout.GetAwaiter().GetResult()}
    } finally {
        try {
            if ($started -and -not $process.HasExited) { $process.Kill($true); $null = $process.WaitForExit(10000) }
        } finally { $process.Dispose() }
    }
}

function Get-TenantSettingsCheckout([string]$Git, [string]$Root, [switch]$RequireClean) {
    $top = Invoke-TenantSettingsGit $Git $Root @('rev-parse','--show-toplevel')
    if ($top.ExitCode -ne 0) { throw 'GIT_ROOT_COMMAND_FAILED' }
    $comparison = if ($IsWindows) { [StringComparison]::OrdinalIgnoreCase } else { [StringComparison]::Ordinal }
    $topPath = $top.Output -creplace '\r?\n\z', ''
    if (-not [IO.Path]::IsPathFullyQualified($topPath) -or
        -not [string]::Equals([IO.Path]::GetFullPath($topPath), $Root, $comparison)) { throw 'GIT_ROOT_MISMATCH' }

    $head = Invoke-TenantSettingsGit $Git $Root @('rev-parse','--verify','HEAD')
    if ($head.ExitCode -ne 0) { throw 'GIT_HEAD_COMMAND_FAILED' }
    $checkout = $head.Output -creplace '\r?\n\z', ''
    if (-not $checkout) { throw 'GIT_HEAD_EMPTY' }
    if ($checkout -cnotmatch '\A[a-f0-9]{40}\z') { throw 'GIT_HEAD_INVALID' }
    if ($RequireClean) {
        $status = Invoke-TenantSettingsGit $Git $Root @('status','--porcelain','--untracked-files=no','--ignore-submodules=untracked')
        if ($status.ExitCode -ne 0) { throw 'GIT_STATUS_COMMAND_FAILED' }
        if ($status.Output.Length -ne 0) { throw 'GIT_TRACKED_CHANGES' }
    }
    return $checkout
}

function Assert-TenantSettingsRolloutSource([string]$Git, [string]$Root, $Plan, [string]$Checkout, [string]$ReviewedContinuationCommit) {
    $captured = $Plan['Source']
    if ($captured -ceq $Checkout) { return }
    if ($Plan['Mode'] -cne 'Resume' -or $captured -cnotmatch '^[a-f0-9]{40}$' -or
        $ReviewedContinuationCommit -ine $Checkout) { throw 'ROLLOUT_SOURCE_DRIFT' }
    $ancestry = Invoke-TenantSettingsGit $Git $Root @('merge-base','--is-ancestor',$captured,$Checkout)
    if ($ancestry.ExitCode -ne 0) { throw 'ROLLOUT_SOURCE_DRIFT' }

    # Review and pin the exact new commit. Restrict its net changes to the reviewed
    # rollout surfaces. In particular the deployed release, Java and SQL stay pinned.
    $continuationFiles = @(
        'build/production-mcp/Start-TenantSettingsRollout.ps1'
        'build/production-mcp/TenantSettingsRollout.ps1'
        'build/production-mcp/tenant-settings/Invoke-NativeAttestation.ps1'
        'build/production-mcp/Test-TenantSettingsRollout.ps1'
        'docs/production-mcp-tenant-settings-rollout.md'
    )
    $diff = Invoke-TenantSettingsGit $Git $Root @('diff','--no-renames','--name-only','-z',$captured,$Checkout,'--')
    $changed = $diff.Output.Split([char]0, [StringSplitOptions]::RemoveEmptyEntries)
    if ($diff.ExitCode -ne 0 -or @($changed | Where-Object { $_ -cnotin $continuationFiles }).Count) {
        throw 'ROLLOUT_SOURCE_DRIFT'
    }
}

function Format-TenantSettingsFailure([string]$Root, [string]$Stage, [string]$Operation, [Management.Automation.ErrorRecord]$Failure) {
    $category = 'Unexpected'
    $sqlNumber = ''
    for ($cause = $Failure.Exception; $cause; $cause = $cause.InnerException) {
        $category = switch ($cause) {
            { $_ -is [Data.SqlClient.SqlException] } { $sqlNumber = " sqlNumber=$($_.Number)"; 'Sql'; break }
            { $_ -is [Net.Http.HttpRequestException] } { 'Http'; break }
            { $_ -is [ComponentModel.Win32Exception] } { 'NativeProcess'; break }
            { $_ -is [Security.Cryptography.CryptographicException] } { 'Cryptography'; break }
            { $_ -is [UnauthorizedAccessException] -or $_ -is [Security.SecurityException] } { 'Access'; break }
            { $_ -is [IO.IOException] } { 'IO'; break }
            { $_ -is [TimeoutException] -or $_ -is [OperationCanceledException] } { 'Timeout'; break }
            { $_ -is [Management.Automation.CommandNotFoundException] } { 'CommandResolution'; break }
            { $_ -is [Management.Automation.ParameterBindingException] } { 'ParameterBinding'; break }
            { $_ -is [ArgumentException] -or $_ -is [FormatException] } { 'InvalidData'; break }
            { $_.GetType() -eq [Management.Automation.RuntimeException] } { 'GateOrPowerShellRuntime'; break }
            default { $category }
        }
    }

    $location = 'Unavailable'
    $source = if ($Failure.InvocationInfo) { $Failure.InvocationInfo.ScriptName }
    foreach ($file in @(
        'build/production-mcp/Start-TenantSettingsRollout.ps1'
        'build/production-mcp/TenantSettingsRollout.ps1'
        'build/production-mcp/tenant-settings/Invoke-NativeAttestation.ps1'
        'build/production-mcp/ProductionStandingAdapters.ps1'
        'build/production-mcp/ProductionStanding.ps1'
        'build/production-mcp/ProductionDormantConfiguration.ps1'
        'build/production-mcp/ProductionInstallationInput.ps1'
        'build/production-mcp/RememberedSchema.ps1'
        'build/azure-mcp-acceptance/HermesProcess.ps1'
    )) {
        if ($source -eq (Join-Path $Root $file)) {
            $location = '{0}:{1}' -f (Split-Path $file -Leaf), $Failure.InvocationInfo.ScriptLineNumber
            break
        }
    }

    # Controlled gate codes only. Never relay arbitrary exception messages, even token-shaped ones.
    $gate = ''
    if ($Failure.Exception.Message -cin @(
        'GIT_APPLICATION_NOT_FOUND','GIT_PROCESS_START_FAILED','GIT_PROCESS_TIMEOUT',
        'GIT_ROOT_COMMAND_FAILED','GIT_ROOT_MISMATCH','GIT_HEAD_COMMAND_FAILED','GIT_HEAD_EMPTY',
        'GIT_HEAD_INVALID','GIT_STATUS_COMMAND_FAILED','GIT_TRACKED_CHANGES'
    )) {
        $gate = " gate=REVIEWED_CLEAN_CHECKOUT_REQUIRED reason=$($Failure.Exception.Message)"
    } elseif ($Failure.Exception.Message -cin @(
        'ROLLOUT_SOURCE_DRIFT','STAGE_ALREADY_RECORDED','STAGE_APPROVAL_REQUIRED',
        'WINDOWS_PRIVATE_STATE_DIRECTORY_REQUIRED','PRIVATE_ROLLOUT_STATE_PATH_REQUIRED',
        'REVIEWED_CLEAN_CHECKOUT_REQUIRED','PRIVATE_DIRECTORY_ACL_NOT_CONFIRMED',
        'PRIVATE_ROLLOUT_PATH_REQUIRED','RESUME_CANDIDATE_ALREADY_DEPLOYED','RESUME_REVIEWED_RELEASE_REQUIRED',
        'CONTROL_READBACK_REQUIRED','CONTROL_WRITE_REQUIRES_OBSERVED_STATE','CONTROL_CONCURRENT_DRIFT',
        'UNKNOWN_SETTINGS_DRIFT_NO_OVERWRITE','OFF_RECOVERY_NOT_CONFIRMED',
        'SCHEMA_ABSENT_REQUIRED','SCHEMA_INSTALLED_REQUIRED','SCHEMA_CATALOG_READBACK_REQUIRED',
        'NATIVE_VERIFIER_JAR_HASH_MISMATCH','NATIVE_VERIFIER_TIMEOUT','NATIVE_VERIFIER_DID_NOT_ATTEST',
        'NATIVE_VERIFIER_EXTRACTION_FAILED','NATIVE_VERIFIER_COMPILE_FAILED','NATIVE_VERIFIER_PROCESS_FAILED',
        'CONFIGURED_SERVICE_CREDENTIAL_REQUIRED','FIXED_CONFIGURED_SQL_IDENTITY_REQUIRED',
        'CONFIGURED_IDENTITY_REQUIRED','FIXED_PRODUCTION_DATABASE_REQUIRED',
        'SETTINGS_BACKUP_BINDING_REFUSED','SETTINGS_BACKUP_ROUNDTRIP_FAILED',
        'RESIDENT_STARTUP_OR_OFF_TIMEOUT','REVIEWED_SERVER_STARTUP_FAILED','HERMES_AZURE_TIMEOUT','HERMES_AZURE_FAILED'
    )) { $gate = " gate=$($Failure.Exception.Message)" }
    return "SHALE_MCP_SETTINGS_FAILURE stage=$Stage operation=$Operation category=$category source=$location$gate$sqlNumber"
}
