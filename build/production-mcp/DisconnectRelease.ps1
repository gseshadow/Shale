# Offline release contracts. All live adapters are supplied by the operator entry point.
Set-StrictMode -Version Latest

function Assert-DisconnectReleaseHash([string]$Path, [string]$Expected) {
    $file = Get-Item -LiteralPath $Path
    if ($file.PSIsContainer -or ($file.Attributes -band [IO.FileAttributes]::ReparsePoint) -or
        $Expected -cnotmatch '^[A-F0-9]{64}$' -or (Get-FileHash -LiteralPath $Path).Hash -cne $Expected) {
        throw 'REVIEWED_RELEASE_ARTIFACT_REQUIRED'
    }
}

function Get-DisconnectReleaseWebManifest([string]$Archive, [string]$Hash) {
    Assert-DisconnectReleaseHash $Archive $Hash
    $zip = [IO.Compression.ZipFile]::OpenRead($Archive)
    try {
        $files = [Collections.Hashtable]::new([StringComparer]::OrdinalIgnoreCase)
        $expanded = 0L
        if ($zip.Entries.Count -gt 1024) { throw 'WEB_ARCHIVE_BOUND' }
        foreach ($entry in $zip.Entries) {
            $name = $entry.FullName
            $relative = $name.TrimEnd('/')
            # A retained rollout archive must contain the site root and ordinary files.
            if ($relative -cnotmatch '^[a-zA-Z0-9_-][a-zA-Z0-9._-]*(?:/[a-zA-Z0-9_-][a-zA-Z0-9._-]*)*$' -or
                $relative -imatch '(^|/)(?:con|prn|aux|nul|com[0-9]|lpt[0-9])(?:[./]|$)|\.(?:/|$)|\.(?:map|exe|cmd|ps1|env)$' -or
                $files.ContainsKey($name) -or (($entry.ExternalAttributes -shr 16) -band 0xF000) -eq 0xA000) {
                throw 'WEB_ARCHIVE_PATH_REJECTED'
            }
            if ($name.EndsWith('/')) {
                if ($entry.Length -ne 0) { throw 'WEB_ARCHIVE_PATH_REJECTED' }
                continue
            }
            $expanded += $entry.Length
            if ($entry.Length -gt 20MB -or $expanded -gt 100MB) { throw 'WEB_ARCHIVE_BOUND' }
            $stream = $entry.Open()
            try { $files.Add($name, [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($stream))) }
            finally { $stream.Dispose() }
        }
        if (-not $files.ContainsKey('index.html') -or -not $files.ContainsKey('staticwebapp.config.json') -or
            -not @($files.Keys | Where-Object { $_ -cmatch '^assets/.+\.js$' }).Count) {
            throw 'WEB_ARCHIVE_ROOT_REQUIRED'
        }
        return $files
    } finally { $zip.Dispose() }
}

function Invoke-ApprovedDisconnectReleaseStep([string]$Stage, [string]$Approval,
    [scriptblock]$Precheck, [scriptblock]$Intent, [scriptblock]$Write, [scriptblock]$Readback) {
    if ($Approval -cne "SHALE_PR2025_$Stage") { throw 'EXPLICIT_RELEASE_STAGE_APPROVAL_REQUIRED' }
    & $Precheck
    & $Intent
    try {
        & $Write
        & $Readback
    } catch {
        throw [InvalidOperationException]::new('RELEASE_OUTCOME_REQUIRES_INDEPENDENT_READBACK', $_.Exception)
    }
}

function Format-DisconnectReleaseFailure([string]$Stage, [string]$Check,
    [Management.Automation.ErrorRecord]$Failure) {
    $known = @(
        'PRIVATE_STATE_PATH_REQUIRED','PRIVATE_STATE_ACL_REQUIRED','PRIVATE_DIRECTORY_SCOPE_REQUIRED',
        'REVIEWED_RELEASE_SOURCE_REQUIRED','GIT_APPLICATION_NOT_FOUND','GIT_ROOT_MISMATCH','GIT_TRACKED_CHANGES',
        'WINDOWS_AZURE_CLI_REQUIRED','EXISTING_AZURE_SIGNIN_REQUIRED','HERMES_AZURE_FAILED',
        'HERMES_AZURE_TIMEOUT','HERMES_AZURE_PROCESS_FAILED','RELEASE_TARGET_REFUSED','AZURE_RELEASE_HTTP_FAILED',
        'REVIEWED_RELEASE_ARTIFACT_REQUIRED','WEB_ARCHIVE_BOUND','WEB_ARCHIVE_PATH_REJECTED','WEB_ARCHIVE_ROOT_REQUIRED',
        'DISTINCT_RELEASE_ARTIFACTS_REQUIRED','REVIEWED_WEB_RESOURCE_REQUIRED','REVIEWED_WEB_DOMAIN_REQUIRED',
        'ORIGINAL_WEB_HASH_MISMATCH','HOSTED_WEB_HASH_MISMATCH','WEB_RESOURCE_TOKEN_REQUIRED','WEB_PUBLISH_FAILED',
        'INHERITED_WEB_DEPLOYMENT_TOKEN_REFUSED','REVIEWED_RUNNING_PRODUCTION_HOST_REQUIRED','REVIEWED_RESUME_STARTUP_REQUIRED',
        'STARTUP_POINTER_DRIFT','JAR_NAME_REFUSED','JAR_READBACK_REQUIRED','SCM_PROJECTION_FAILED','ORIGINAL_API_HASH_MISMATCH',
        'RUNNING_POINTER_ARTIFACT_DRIFT','CANDIDATE_REMOTE_HASH_MISMATCH','ORIGINAL_REMOTE_JAR_MISMATCH',
        'CANDIDATE_ALREADY_STAGED','IMMUTABLE_UPLOAD_FAILED','ORIGINAL_DOWNLOAD_FAILED',
        'INVALID_TRANSFER_NAME','INVALID_TRANSFER_TARGET','TRANSFER_MUST_BE_NEW','CANDIDATE_TRANSFER_ACK_UNKNOWN',
        'CANDIDATE_TRANSFER_HASH_MISMATCH','CANDIDATE_PUBLISH_UNCONFIRMED','STAGE_API_RECEIPT_REQUIRED',
        'PRODUCTION_API_CONFIGURATION_DRIFT','PRODUCTION_API_OVERRIDE_REQUIRES_REVIEW','REVIEWED_RESUME_OFF_BASELINE_REQUIRED',
        'REVIEWED_SERVING_FLAGS_REQUIRED','APP_SETTINGS_DRIFT','APP_STATE_DRIFT','API_OFF_ROUTES_NOT_CONFIRMED',
        'MUTATION_REQUIRES_APP_OFF','MCP_READY_REQUIRED','ORDINARY_API_HEALTH_FAILED','RESIDENT_STARTUP_OR_OFF_TIMEOUT',
        'INITIAL_SQL_BASELINE_REQUIRED','CONTROL_READBACK_REQUIRED','SQL_CONTROLS_OR_VARIANT_DRIFT','TENANT_POLICY_DRIFT',
        'CATALOG_RESULT_REJECTED','CATALOG_FINDINGS_REJECTED','OWNER_CREDENTIAL_REQUIRED',
        'CAPTURE_ALREADY_PRESENT','FRESH_WINDOWS_SETTINGS_BACKUP_REQUIRED','SETTINGS_BACKUP_ROUNDTRIP_FAILED',
        'SETTINGS_BACKUP_BINDING_REFUSED','ATTESTATION_ALREADY_RECORDED','CURRENT_OFF_ATTESTATION_REQUIRED',
        'NATIVE_VERIFIER_DID_NOT_ATTEST','RECOVERY_REQUIRES_INDEPENDENT_CURRENT_PRODUCT_VERSION',
        'INDEPENDENT_SERVING_WORKER_HASH_REQUIRED','EXPLICIT_RELEASE_STAGE_APPROVAL_REQUIRED',
        'PREVIOUS_ATTEMPT_RECONCILE_NO_RETRY','RELEASE_OUTCOME_REQUIRES_INDEPENDENT_READBACK',
        'QUOTA_ACTIVATION_RECEIPT_REQUIRED','QUOTA_ARTIFACT_SOURCE_DRIFT','QUOTA_ATTESTATION_PASS_REQUIRED','QUOTA_ATTESTATION_INTENT_DRIFT','QUOTA_JOURNAL_COMPATIBILITY_REFUSED','QUOTA_BASELINE_CONTROLS_ON_REQUIRED',
        'QUOTA_CANDIDATE_REQUIRED_FOR_SQL_ROLLBACK','QUOTA_CATALOG_DRIFT_OR_MIXED','QUOTA_CATALOG_RESULT_REFUSED',
        'QUOTA_CATALOG_STATE_REFUSED','QUOTA_CONFIGURATION_DRIFT','QUOTA_CONTROL_OR_POLICY_DRIFT',
        'QUOTA_CONTROL_REVISION_DRIFT','QUOTA_CONTROL_REVISION_NOT_ADVANCED','QUOTA_CURRENT_ATTESTATION_REQUIRED',
        'QUOTA_DUPLICATE_INTENT_REFUSED','QUOTA_FRESH_CAPTURE_DIRECTORY_REQUIRED','QUOTA_INCOMPLETE_INTENT_REQUIRED',
        'QUOTA_LOCK_PATH_REFUSED','QUOTA_MUTATION_ATTEMPT_REQUIRED','QUOTA_ONE_INSTANCE_REQUIRED',
        'QUOTA_ORIGINAL_CATALOG_BYTES_REQUIRED','QUOTA_ORIGINAL_POINTER_REQUIRED','QUOTA_OUTCOME_REQUIRES_RECONCILE_NO_RETRY',
        'QUOTA_PENDING_ATTEMPT_RECONCILE','QUOTA_PLAN_BINDING_REFUSED','QUOTA_PREVIOUS_ATTEMPT_RECONCILE',
        'QUOTA_PREWRITE_DRIFT','QUOTA_PRIOR_WORKER_STILL_SERVING','QUOTA_PRIVATE_ACL_REQUIRED',
        'QUOTA_PRIVATE_STATE_REQUIRED','QUOTA_PROMOTION_INPUT_REFUSED','QUOTA_PROMOTION_READBACK_REFUSED',
        'QUOTA_RECEIPT_BINDING_REFUSED','QUOTA_RECEIPT_PAIR_REFUSED','QUOTA_RECONCILE_APPROVAL_REQUIRED',
        'QUOTA_REQUIRED_RECEIPT_MISSING','QUOTA_REVIEWED_CHECKOUT_REQUIRED','QUOTA_RUNTIME_OVERRIDE_REFUSED',
        'QUOTA_SQL_ROLLBACK_RECONCILIATION_REQUIRED','QUOTA_STAGE_APPROVAL_REQUIRED','QUOTA_STAGE_PARAMETERS_REFUSED',
        'QUOTA_TRANSFER_NOT_NEW','QUOTA_UPLOAD_READBACK_REFUSED','QUOTA_WINDOWS_OPERATOR_REQUIRED',
        'QUOTA_WORKER_INSTANCE_DRIFT','QUOTA_WORKER_JAR_NAME_REQUIRED','QUOTA_WORKER_PROOF_REQUIRED',
        'REVIEWED_SQL_HASH_MISMATCH','REVIEWED_SQL_HASH_REQUIRED'
    )
    $code = $null
    $underlying = $null
    $category = [string]$Failure.CategoryInfo.Category
    $httpStatus = $null
    $scmExit = $null
    $sqlNumber = $null
    $fileLockCode = $null
    for ($cause = $Failure.Exception; $cause; $cause = $cause.InnerException) {
        if ($cause.Message -cin $known) {
            if (-not $code) { $code = $cause.Message }
            elseif (-not $underlying -and $cause.Message -cne $code) { $underlying = $cause.Message }
        }
        if ($cause -is [Net.Http.HttpRequestException] -and $null -ne $cause.StatusCode) {
            $httpStatus = [int]$cause.StatusCode
        }
        if ($cause -is [Data.SqlClient.SqlException]) { $sqlNumber = $cause.Number }
        if ($cause.GetType().FullName -ceq 'System.Management.Automation.ScriptCallDepthException') {
            if (-not $code) { $code = 'POWERSHELL_CALL_DEPTH_EXCEEDED' }
            elseif (-not $underlying) { $underlying = 'POWERSHELL_CALL_DEPTH_EXCEEDED' }
        }
        if ($cause.Data.Contains('ShaleScmExitCode') -and $cause.Data['ShaleScmExitCode'] -is [int]) {
            $scmExit = $cause.Data['ShaleScmExitCode']
        }
        if ($Check -cin @('EvidenceLock','InstallationLock','InventoryLock')) {
            if ($cause -is [UnauthorizedAccessException]) { $fileLockCode = 'RELEASE_LOCK_ACCESS_DENIED' }
            elseif ($cause -is [IO.IOException] -and ($cause.HResult -band 0xffff) -in @(32,33)) {
                $fileLockCode = 'RELEASE_LOCK_IN_USE'
            }
        }
    }
    if (-not $code) {
        $code = if ($fileLockCode) { $fileLockCode } else { 'RELEASE_PREREQUISITE_FAILED' }
    }
    # Stage and check originate in the runner. No error messages, commands, URIs or response text are relayed.
    $result = "RELEASE_STAGE_FAILED stage=$Stage check=$Check code=$code category=$category"
    if ($underlying) { $result += " underlying=$underlying" }
    if ($null -ne $httpStatus) { $result += " httpStatus=$httpStatus" }
    if ($null -ne $scmExit) { $result += " scmExit=$scmExit" }
    if ($null -ne $sqlNumber) { $result += " sqlNumber=$sqlNumber" }
    return $result
}
