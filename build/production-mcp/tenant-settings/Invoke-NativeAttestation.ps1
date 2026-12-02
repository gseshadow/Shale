# Definitions only. The native verifier receives configured credentials through private stdin.
function Invoke-TenantSettingsNativeAttestation([string]$Root, [string]$State, [string]$Jar, [string]$SHA256, $Settings, [switch]$WithSettings) {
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

    $directory = Join-Path $State ('native-' + [guid]::NewGuid().ToString('N'))
    $null = New-Item -ItemType Directory -Path $directory
    $jarCopy = Join-Path $directory 'server.jar'
    $process = $null
    $started = $false
    try {
        Copy-Item -LiteralPath $Jar -Destination $jarCopy
        if ((Get-FileHash -LiteralPath $jarCopy).Hash -cne $SHA256) { throw 'NATIVE_VERIFIER_JAR_HASH_MISMATCH' }
        Push-Location -LiteralPath $directory
        try {
            $null = & jar xf server.jar BOOT-INF/classes BOOT-INF/lib 2>&1
            if ($LASTEXITCODE) { throw 'NATIVE_VERIFIER_EXTRACTION_FAILED' }
            $classes = (New-Item -ItemType Directory -Path 'verifier').FullName
            $classpath = @($classes,(Join-Path $directory 'BOOT-INF/classes'),(Join-Path $directory 'BOOT-INF/lib/*')) -join [IO.Path]::PathSeparator
            $sources = @('UntilRevokedInstallationCheck.java','UntilRevokedInstallationSources.java') |
                ForEach-Object { Join-Path $Root "build/production-mcp/$_" }
            $null = & javac -classpath $classpath -d $classes @sources 2>&1
            if ($LASTEXITCODE) { throw 'NATIVE_VERIFIER_COMPILE_FAILED' }
        } finally { Pop-Location }

        $start = [Diagnostics.ProcessStartInfo]::new((Get-Command java -CommandType Application).Source)
        $start.UseShellExecute = $false
        $start.RedirectStandardInput = $true
        $start.RedirectStandardOutput = $true
        $start.RedirectStandardError = $true
        foreach ($key in @($start.Environment.Keys)) {
            if ($key -notin @('PATH','SystemRoot','WINDIR','TEMP','TMP','USERPROFILE','LOCALAPPDATA','APPDATA','JAVA_HOME')) {
                $null = $start.Environment.Remove($key)
            }
        }
        foreach ($argument in @('-Duser.timezone=UTC','-cp',$classpath,'com.shale.server.oauth.UntilRevokedInstallationCheck')) {
            $start.ArgumentList.Add($argument)
        }
        if ($WithSettings) { $start.ArgumentList.Add('--with-settings') }
        $process = [Diagnostics.Process]::new()
        $process.StartInfo = $start
        $started = $process.Start()
        if (-not $started) { throw 'NATIVE_VERIFIER_PROCESS_FAILED' }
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
        if (-not $process.WaitForExit(1320000)) { throw 'NATIVE_VERIFIER_TIMEOUT' }
        $results = @($out.GetAwaiter().GetResult() -split '\r?\n' | Where-Object { $_ -cmatch '^RESULT\|' })
        $null = $err.GetAwaiter().GetResult()
        if ($process.ExitCode -ne 0 -or $results.Count -ne 1 -or $results[0] -cnotmatch '^RESULT\|PASS\|[0-9]+\|0$') {
            throw 'NATIVE_VERIFIER_DID_NOT_ATTEST'
        }
        Write-Output ("Native installation attested {0} configured SQL inputs." -f $identities.Count)
    } finally {
        $credentials.Clear()
        if ($process) {
            if ($started -and -not $process.HasExited) { $process.Kill($true); $null = $process.WaitForExit(10000) }
            $process.Dispose()
        }
        Remove-Item -LiteralPath $directory -Recurse -Force
    }
}
