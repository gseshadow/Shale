# State machine. Import performs no I/O. Production adapters and mocks implement the same operations.

function Assert-UpdateHash($Actual, [string]$Expected) {
    if ($Actual -cne $Expected) { throw 'ARTIFACT_HASH_MISMATCH' }
}

function Assert-UpdateSql($Expected) {
    $actual = Read-UpdateSql $Expected
    if ($actual.Enabled -ne $Expected.Enabled -or $actual.ProductVersion -cne $Expected.ProductVersion -or
        $actual.PolicyDigest -cne $Expected.PolicyDigest) { throw 'SQL_CONTROL_OR_TENANT_POLICY_DRIFT' }
}

function Get-UpdateOffSettings($Settings) {
    $known = @(Get-ProductionStandingFlags) + (Get-TenantSettingsKeys)[0]
    $normalized = $known -replace '_', ''
    foreach ($key in $Settings.Keys) {
        if (($key -replace '[^A-Za-z0-9]', '') -iin $normalized -and $key -cnotin $known) {
            throw 'AMBIGUOUS_MCP_SETTING'
        }
        if ($Settings[$key] -and $key -imatch '^(JAVA_OPTS|JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS|SPRING_APPLICATION_JSON|SPRING_CONFIG_.*|SPRING_MAIN_.*)$') {
            throw 'EXTERNAL_CONFIGURATION_OVERRIDE'
        }
    }
    $off = New-TenantSettingsAppProjection $Settings $false ''
    $flag = $known[-1]
    if ($Settings.Contains($flag)) {
        if ($Settings[$flag] -cnotin @('true','false')) { throw 'REVIEWED_SERVING_FLAGS_REQUIRED' }
        $off[$flag] = 'false'
    } else {
        $off.Remove($flag)
    }
    return $off
}

function Assert-UpdateConfig($Current, $Capture, [string]$Startup, [string]$SettingsHash) {
    if ($Current.Startup -cne $Startup -or $Current.Platform -cne $Capture.Platform -or
        (Get-SettingsFingerprint $Current.Settings) -cne $SettingsHash) { throw 'PRODUCTION_CONFIGURATION_DRIFT' }
}

function Assert-UpdateBaseline($Capture) {
    Assert-UpdateSql $Capture.Sql
    Assert-UpdateHash (Get-UpdateRemoteHash $Capture.OriginalName) $Capture.OriginalHash
    Assert-UpdateConfig (Read-UpdateConfig) $Capture $Capture.Startup $Capture.SettingsHash
}

function Assert-UpdateKnownStartup($Current, $Capture) {
    if ($Current.Startup -ceq $Capture.Startup) { return }
    if ($Current.Startup -cne $Capture.CandidateStartup -or -not (Test-UpdateState 'deploy-intent')) {
        throw 'UNKNOWN_STARTUP_POINTER'
    }
}

function Invoke-ServerUpdateStage([string]$Stage, $Release, [string]$CandidatePath, [string]$Revision) {
    if ($Stage -ceq 'Capture') {
        if (Test-UpdateState 'capture') { throw 'CAPTURE_ALREADY_EXISTS' }
        Assert-UpdateLocalArtifacts $Release $CandidatePath
        $config = Read-UpdateConfig
        $originalName = Get-TenantSettingsResumeJar $config.Startup
        if ($originalName -cne $Release.OriginalName) { throw 'ORIGINAL_POINTER_MISMATCH' }
        $off = Get-UpdateOffSettings $config.Settings
        $serving = $config.Settings['SHALE_AI_ENABLED'] -ceq 'true'
        if ($serving -ne ($config.Settings['SHALE_AI_MCP_ENABLED'] -ceq 'true')) { throw 'INCOHERENT_MCP_BASELINE' }
        $sql = Read-UpdateSql
        if ($serving -ne $sql.Enabled) { throw 'INCOHERENT_MCP_BASELINE' }
        Assert-UpdateHash (Get-UpdateRemoteHash $originalName) $Release.OriginalHash
        $worker = Read-UpdateWorker $originalName $Release.OriginalHash
        Assert-PilotOrdinaryHealth
        $candidateName = 'shale-mcp-recovery-' + $Release.CandidateHash.ToLowerInvariant() + '.jar'
        $capture = @{
            Revision=$Revision; ReleaseId=$Release.Id; Operator=(Get-UpdateOperator)
            OriginalName=$originalName; OriginalHash=$Release.OriginalHash
            CandidateName=$candidateName; CandidateHash=$Release.CandidateHash
            Startup=$config.Startup
            CandidateStartup=$config.Startup.Replace("/home/site/wwwroot/$originalName", "/home/site/wwwroot/$candidateName")
            Settings=$config.Settings; SettingsHash=(Get-SettingsFingerprint $config.Settings)
            OffSettingsHash=(Get-SettingsFingerprint $off); Platform=$config.Platform
            Sql=$sql; Worker=$worker; CapturedUtc=[datetime]::UtcNow.ToString('o')
        }
        Assert-UpdateBaseline $capture
        Save-UpdateState 'capture' $capture
        return 'CAPTURE_VERIFIED'
    }

    $capture = Read-UpdateState 'capture'
    if ($capture.Revision -cne $Revision -or $capture.ReleaseId -cne $Release.Id -or
        $capture.Operator -cne (Get-UpdateOperator) -or $capture.CandidateHash -cne $Release.CandidateHash -or
        $capture.OriginalHash -cne $Release.OriginalHash) { throw 'CAPTURE_BINDING_MISMATCH' }
    if ($Stage -cin @('Stage','Deploy','Verify') -and (Test-UpdateState 'recovery-started')) {
        throw 'RECOVERY_HAS_STARTED'
    }

    switch -CaseSensitive ($Stage) {
        'Stage' {
            Assert-UpdateLocalArtifacts $Release $CandidatePath
            Assert-UpdateBaseline $capture
            $existing = Get-UpdateRemoteHash $capture.CandidateName
            if ($existing -and -not (Test-UpdateState 'stage-intent')) { throw 'PREEXISTING_CANDIDATE_PATH' }
            if (-not $existing) {
                if (Test-UpdateState 'staged') { throw 'STAGED_ARTIFACT_MISSING' }
                if (-not (Test-UpdateState 'stage-intent')) {
                    Save-UpdateState 'stage-intent' @{Transfer=('shale-transfer-' + [guid]::NewGuid().ToString('N') + '.upload')}
                }
                $transfer = (Read-UpdateState 'stage-intent').Transfer
                $transferHash = Get-UpdateRemoteHash $transfer
                if (-not $transferHash) {
                    if (Test-UpdateState 'upload-intent') { throw 'TRANSFER_WRITE_UNRESOLVED' }
                    Confirm-UpdateMutation 'UPLOAD'
                    Assert-UpdateBaseline $capture
                    Save-UpdateMarker 'upload-intent'
                    try { Send-UpdateTransfer $CandidatePath $transfer $capture.CandidateHash }
                    catch {
                        # Acknowledgement is optional. An independently observed full hash is mandatory.
                        Assert-UpdateHash (Get-UpdateRemoteHash $transfer) $capture.CandidateHash
                    }
                    $transferHash = Get-UpdateRemoteHash $transfer
                }
                Assert-UpdateHash $transferHash $capture.CandidateHash
                Confirm-UpdateMutation 'PUBLISH'
                Assert-UpdateBaseline $capture
                try { Move-UpdateTransfer $transfer $capture.CandidateName $capture.CandidateHash }
                catch { Assert-UpdateHash (Get-UpdateRemoteHash $capture.CandidateName) $capture.CandidateHash }
            }
            Assert-UpdateHash (Get-UpdateRemoteHash $capture.CandidateName) $capture.CandidateHash
            Save-UpdateMarker 'staged'
            return 'CANDIDATE_READBACK_VERIFIED'
        }
        'Deploy' {
            if (-not (Test-UpdateState 'staged')) { throw 'STAGE_READBACK_REQUIRED' }
            Assert-UpdateHash (Get-UpdateRemoteHash $capture.CandidateName) $capture.CandidateHash
            if (-not (Test-UpdateState 'deploy-intent')) {
                Confirm-UpdateMutation 'DEPLOY_POINTER'
                $offsets = (Get-PilotWorker @{} -CaptureOnly)['Offsets']
                Assert-UpdateBaseline $capture
                Assert-UpdateHash (Get-UpdateRemoteHash $capture.CandidateName) $capture.CandidateHash
                Save-UpdateState 'deploy-intent' @{Offsets=$offsets}
                Set-UpdatePointer $capture $capture.Startup $capture.CandidateStartup $capture.SettingsHash
            }
            Assert-UpdateCandidate $capture
            Save-UpdateMarker 'deployed-pointer'
            return 'CANDIDATE_POINTER_CONFIRMED_VERIFY_REQUIRED'
        }
        'Verify' {
            if (-not (Test-UpdateState 'deploy-intent')) { throw 'DEPLOY_INTENT_REQUIRED' }
            Assert-UpdateCandidate $capture
            Save-UpdateMarker 'deployed-pointer'
            Confirm-UpdateReadiness $capture.Sql.Enabled (Read-UpdateState 'deploy-intent').Offsets
            $worker = Read-UpdateWorker $capture.CandidateName $capture.CandidateHash
            if ($worker.Process -ceq $capture.Worker.Process -and $worker.Instance -ceq $capture.Worker.Instance) {
                throw 'FRESH_WORKER_REQUIRED'
            }
            if ($capture.Sql.Enabled) {
                Confirm-UpdateSynthetic
                $after = Read-UpdateWorker $capture.CandidateName $capture.CandidateHash
                if ($after.Instance -cne $worker.Instance -or $after.Process -cne $worker.Process) {
                    throw 'WORKER_CHANGED_DURING_SYNTHETIC_ACCEPTANCE'
                }
            }
            Assert-UpdateCandidate $capture
            Assert-PilotOrdinaryHealth
            if ($capture.Sql.Enabled) { Assert-UpdateDiscovery }
            else { Assert-UpdateOffHttp }
            Save-UpdateMarker 'verified'
            if ($capture.Sql.Enabled) { return 'CANDIDATE_AND_SYNTHETIC_ACCEPTANCE_VERIFIED' }
            return 'CANDIDATE_VERIFIED_MCP_OFF_SYNTHETIC_ACCEPTANCE_DEFERRED'
        }
        'RecoverOff' {
            Save-UpdateMarker 'recovery-started'
            $sqlFailed = $false
            $appFailed = $false
            try {
                $before = Read-UpdateSql
                if ($before.Enabled) {
                    Confirm-UpdateMutation 'SQL_OFF'
                    Assert-UpdateSql $before
                    try { $null = Write-UpdateSqlOff $before }
                    catch {
                        # Reconcile after a lost acknowledgement without issuing a second transition.
                        $observed = Read-UpdateSql
                        if ($observed.Enabled -or $observed.ProductVersion -ceq $before.ProductVersion -or
                            $observed.PolicyDigest -cne $before.PolicyDigest) { throw 'SQL_OFF_WRITE_UNCONFIRMED' }
                    }
                }
                if ((Read-UpdateSql).Enabled) { throw 'SQL_OFF_UNCONFIRMED' }
            } catch {
                $sqlFailed = $true
                Write-Warning -WarningAction Continue 'SQL OFF unconfirmed. Preserve the evidence and reconcile current controls.'
            }
            try {
                $current = Read-UpdateConfig
                Assert-UpdateKnownStartup $current $capture
                $fingerprint = Get-SettingsFingerprint $current.Settings
                if ($fingerprint -cne $capture.OffSettingsHash) {
                    Assert-UpdateConfig $current $capture $current.Startup $capture.SettingsHash
                    Confirm-UpdateMutation 'APPLICATION_OFF'
                    $off = Get-UpdateOffSettings $capture.Settings
                    Set-UpdateAppOff $capture $current.Startup $off
                }
                Assert-UpdateConfig (Read-UpdateConfig) $capture $current.Startup $capture.OffSettingsHash
                Wait-UpdateOffHttp
            } catch {
                $appFailed = $true
                Write-Warning -WarningAction Continue 'Application OFF unconfirmed. Preserve the evidence and reconcile live settings and routes.'
            }
            if ($sqlFailed -or $appFailed) { throw 'INDEPENDENT_OFF_RECOVERY_INCOMPLETE' }
            if ((Read-UpdateSql).Enabled) { throw 'SQL_OFF_UNCONFIRMED' }
            Save-UpdateMarker 'off-confirmed'
            return 'SQL_AND_APPLICATION_OFF_VERIFIED'
        }
        'RestoreServer' {
            if (-not (Test-UpdateState 'off-confirmed')) { throw 'CURRENT_CHANGE_OFF_RECOVERY_REQUIRED' }
            $current = Read-UpdateConfig
            Assert-UpdateKnownStartup $current $capture
            Assert-UpdateRestoreOff $capture $current.Startup
            Assert-UpdateHash (Get-UpdateRemoteHash $capture.OriginalName) $capture.OriginalHash
            Assert-UpdateLocalOriginal $Release
            if ($current.Startup -ceq $capture.Startup -and (Test-UpdateState 'deploy-intent') -and
                -not (Test-UpdateState 'deployed-pointer')) { throw 'DEPLOY_POINTER_WRITE_UNRESOLVED' }
            if ($current.Startup -cne $capture.Startup) {
                if (Test-UpdateState 'restore-intent') { throw 'RESTORE_POINTER_WRITE_UNRESOLVED' }
                Confirm-UpdateMutation 'RESTORE_POINTER'
                Assert-UpdateRestoreOff $capture $current.Startup
                Assert-UpdateHash (Get-UpdateRemoteHash $capture.OriginalName) $capture.OriginalHash
                Save-UpdateMarker 'deployed-pointer'
                Save-UpdateMarker 'restore-intent'
                Set-UpdatePointer $capture $current.Startup $capture.Startup $capture.OffSettingsHash
            }
            $null = Read-UpdateWorker $capture.OriginalName $capture.OriginalHash
            Assert-UpdateHash (Get-UpdateRemoteHash $capture.OriginalName) $capture.OriginalHash
            Assert-UpdateRestoreOff $capture $capture.Startup
            Save-UpdateMarker 'restored'
            return 'ORIGINAL_SERVER_VERIFIED_MCP_OFF'
        }
        default { throw 'UNKNOWN_UPDATE_STAGE' }
    }
}

function Assert-UpdateCandidate($Capture) {
    Assert-UpdateConfig (Read-UpdateConfig) $Capture $Capture.CandidateStartup $Capture.SettingsHash
    Assert-UpdateHash (Get-UpdateRemoteHash $Capture.CandidateName) $Capture.CandidateHash
    Assert-UpdateSql $Capture.Sql
}

function Assert-UpdateRestoreOff($Capture, [string]$Startup) {
    if ((Read-UpdateSql).Enabled) { throw 'SQL_OFF_UNCONFIRMED' }
    Assert-UpdateConfig (Read-UpdateConfig) $Capture $Startup $Capture.OffSettingsHash
    Assert-UpdateOffHttp
}
