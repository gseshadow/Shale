# Definitions only. The native verifier receives configured credentials through private stdin.
function Get-TenantSettingsJavaTool([string]$Name) {
    # Application-only lookup can still produce several matches. Use the first executable in PATH order.
    $filename = if ($IsWindows) { "$Name.exe" } else { $Name }
    $command = Get-Command $filename -CommandType Application | Select-Object -First 1
    return $command.Source
}

function New-TenantSettingsJavaProcess([string]$Executable, [string]$Directory, [string[]]$Arguments, [switch]$PrivateInput) {
    $start = [Diagnostics.ProcessStartInfo]::new($Executable)
    $start.WorkingDirectory = $Directory
    $start.UseShellExecute = $false
    $start.CreateNoWindow = $true
    $start.RedirectStandardOutput = $true
    $start.RedirectStandardError = $true
    if ($PrivateInput) {
        $start.RedirectStandardInput = $true
        $start.StandardInputEncoding = [Text.UTF8Encoding]::new($false)
    }
    foreach ($key in @($start.Environment.Keys)) {
        if ($key -notin @('PATH','SystemRoot','WINDIR','TEMP','TMP','USERPROFILE','LOCALAPPDATA','APPDATA','JAVA_HOME')) {
            $null = $start.Environment.Remove($key)
        }
    }
    foreach ($argument in $Arguments) { $start.ArgumentList.Add($argument) }
    return $start
}

function Invoke-TenantSettingsJavaTool([Diagnostics.ProcessStartInfo]$StartInfo, [string]$FailureCode) {
    $process = [Diagnostics.Process]::new()
    $process.StartInfo = $StartInfo
    $started = $false
    try {
        $started = $process.Start()
        if (-not $started) { throw $FailureCode }
        $out = $process.StandardOutput.ReadToEndAsync()
        $err = $process.StandardError.ReadToEndAsync()
        if (-not $process.WaitForExit(180000) -or $process.ExitCode -ne 0) { throw $FailureCode }
        $null = $out.GetAwaiter().GetResult()
        $null = $err.GetAwaiter().GetResult()
    } finally {
        try {
            if ($started -and -not $process.HasExited) { $process.Kill($true); $null = $process.WaitForExit(10000) }
        } finally { $process.Dispose() }
    }
}

function Invoke-TenantSettingsNativeAttestation([string]$Root, [string]$State, [string]$Jar, [string]$SHA256, $Settings, [switch]$WithSettings, [string]$Stage) {
    $script:rolloutOperation = 'NativeConfiguredIdentityResolution'
    . (Join-Path $Root 'build/production-mcp/ProductionInstallationInput.ps1')
    $identities = @('shale_prod_ai_case_runtime','shale_prod_ai_catalog_verifier','SHALE_APP','SHALE_RT','shale_prod_ai_oauth_bootstrap',
        'shale_prod_ai_persistent_case_v1','shale_prod_mcp_reviewer','shale_prod_mcp_publisher',
        'shale_prod_ai_persistent_approval_v1','shale_prod_ai_persistent_onboarding_v1','shale_prod_ai_persistent_browser_v1',
        'shale_prod_ai_persistent_issuer_v1','shale_prod_mcp_metadata','shale_prod_ai_persistent_resolver_v1',
        'shale_prod_mcp_neutral','shale_prod_mcp_dcr_endpoint','shale_prod_mcp_dcr_metadata','shale_prod_ai_persistent_connections_v1')
    if ($WithSettings) { $identities += 'shale_prod_ai_tenant_policy_settings_v1' }
    $credentials = [Collections.Generic.List[string]]::new()
    foreach ($identity in $identities) {
        $prefix = $identity
        if ($prefix -cin @('SHALE_APP','SHALE_RT')) {
            $userKey = Get-FirstNonblankSettingKey $Settings @("${prefix}_DB_USER","${prefix}_USER")
            $passKey = Get-FirstNonblankSettingKey $Settings @("${prefix}_DB_PASSWORD","${prefix}_PASS")
            $urlKey = Get-FirstNonblankSettingKey $Settings @("${prefix}_DB_URL","${prefix}_JDBC_URL")
        } else {
            $matchingKeys = @($Settings.Keys | Where-Object { $_ -cmatch '^SHALE_AI_.*_USERNAME$' -and $Settings[$_] -ceq $identity })
            if ($matchingKeys.Count -ne 1) { throw 'FIXED_CONFIGURED_SQL_IDENTITY_REQUIRED' }
            $userKey = $matchingKeys[0]
            $prefix = $userKey.Substring(0, $userKey.Length - '_USERNAME'.Length)
            $passKey = "${prefix}_PASSWORD"
            $urlKey = Get-FirstNonblankSettingKey $Settings @("${prefix}_JDBCURL","${prefix}_JDBC_URL")
        }
        Assert-FixedProductionJdbcTarget ([string]$Settings[$urlKey])
        if (-not $Settings[$userKey] -or -not $Settings[$passKey]) { throw 'CONFIGURED_IDENTITY_REQUIRED' }
        $credentials.Add($Settings[$userKey])
        $credentials.Add($Settings[$passKey])
    }

    $script:rolloutOperation = 'NativeJavaToolResolution'
    $jarTool = Get-TenantSettingsJavaTool 'jar'
    $javacTool = Get-TenantSettingsJavaTool 'javac'
    $javaTool = Get-TenantSettingsJavaTool 'java'
    $script:rolloutOperation = 'NativeWorkspaceCreate'
    $directory = Join-Path $State ('native-' + [guid]::NewGuid().ToString('N'))
    $null = New-Item -ItemType Directory -Path $directory
    $jarCopy = Join-Path $directory 'server.jar'
    $process = $null
    $started = $false
    $failed = $false
    try {
        $script:rolloutOperation = 'NativeJarCopyAndHash'
        Copy-Item -LiteralPath $Jar -Destination $jarCopy
        if ((Get-FileHash -LiteralPath $jarCopy).Hash -cne $SHA256) { throw 'NATIVE_VERIFIER_JAR_HASH_MISMATCH' }
        $script:rolloutOperation = 'NativeJarExtract'
        $extract = New-TenantSettingsJavaProcess $jarTool $directory @('xf','server.jar','BOOT-INF/classes','BOOT-INF/lib')
        Invoke-TenantSettingsJavaTool $extract 'NATIVE_VERIFIER_EXTRACTION_FAILED'
        $script:rolloutOperation = 'NativeVerifierCompile'
        $classes = (New-Item -ItemType Directory -Path (Join-Path $directory 'verifier')).FullName
        $classpath = @($classes,(Join-Path $directory 'BOOT-INF/classes'),(Join-Path $directory 'BOOT-INF/lib/*')) -join [IO.Path]::PathSeparator
        $sources = @('UntilRevokedInstallationCheck.java','UntilRevokedInstallationSources.java') |
            ForEach-Object { Join-Path $Root "build/production-mcp/$_" }
        $compile = New-TenantSettingsJavaProcess $javacTool $directory (@('-classpath',$classpath,'-d',$classes) + $sources)
        Invoke-TenantSettingsJavaTool $compile 'NATIVE_VERIFIER_COMPILE_FAILED'

        $script:rolloutOperation = 'NativeJavaInitialize'
        $arguments = @('-Duser.timezone=UTC','-cp',$classpath,'com.shale.server.oauth.UntilRevokedInstallationCheck')
        if ($WithSettings) { $arguments += '--with-settings' }
        $start = New-TenantSettingsJavaProcess $javaTool $directory $arguments -PrivateInput
        $process = [Diagnostics.Process]::new()
        $process.StartInfo = $start
        $script:rolloutOperation = 'NativeJavaStart'
        $started = $process.Start()
        if (-not $started) { throw 'NATIVE_VERIFIER_PROCESS_FAILED' }
        $script:rolloutOperation = 'NativeJavaPrivateInput'
        $out = $process.StandardOutput.ReadToEndAsync()
        $err = $process.StandardError.ReadToEndAsync()
        $process.StandardInput.WriteLine('VERIFY_SHALE_MCP_UNTIL_REVOKED_INSTALLATION_READ_ONLY')
        foreach ($field in $credentials) {
            $bytes = [Text.Encoding]::UTF8.GetBytes($field)
            try { $process.StandardInput.WriteLine([Convert]::ToBase64String($bytes)) }
            finally { [Security.Cryptography.CryptographicOperations]::ZeroMemory($bytes) }
        }
        $process.StandardInput.Close()
        $credentials.Clear()
        $script:rolloutOperation = 'NativeVerifierWait'
        if (-not $process.WaitForExit(1320000)) { throw 'NATIVE_VERIFIER_TIMEOUT' }
        $script:rolloutOperation = 'NativeVerifierResult'
        $lines = $out.GetAwaiter().GetResult() -split '\r?\n'
        $results = @($lines | Where-Object { $_ -cmatch '^RESULT\|' })
        $null = $err.GetAwaiter().GetResult()
        if ($process.ExitCode -ne 0 -or $results.Count -ne 1 -or $results[0] -cnotmatch '^RESULT\|PASS\|[0-9]+\|0$') {
            $phases = @($lines | Where-Object { $_ -cin @('FAILURE_PHASE|INPUT','FAILURE_PHASE|IDENTITIES','FAILURE_PHASE|CATALOG') })
            if ($phases.Count -eq 1 -and $results.Count -eq 1 -and $results[0] -cmatch '^RESULT\|FAIL\|[0-9]+\|-?[0-9]+$') {
                $script:rolloutOperation = switch -CaseSensitive ($phases[0]) {
                    'FAILURE_PHASE|INPUT' { 'NativeVerifierInputValidation' }
                    'FAILURE_PHASE|IDENTITIES' { 'NativeVerifierIsolation' }
                    'FAILURE_PHASE|CATALOG' { 'NativeVerifierCatalog' }
                }
            }
            throw 'NATIVE_VERIFIER_DID_NOT_ATTEST'
        }
        Write-Output ("Native installation attested {0} configured SQL inputs." -f $identities.Count)
    } catch {
        $failed = $true
        throw
    } finally {
        $credentials.Clear()
        try {
            try {
                if ($process -and $started -and -not $process.HasExited) {
                    $process.Kill($true)
                    $null = $process.WaitForExit(10000)
                }
            } finally {
                if ($process) { $process.Dispose() }
                Remove-Item -LiteralPath $directory -Recurse -Force
            }
        } catch {
            if (-not $failed) { $script:rolloutOperation = 'NativeWorkspaceCleanup'; throw }
            Write-Warning -WarningAction Continue (Format-TenantSettingsFailure $Root $Stage 'NativeWorkspaceCleanup' $_)
        }
    }
}
