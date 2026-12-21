# Offline release profile tests. No App Service or Azure SQL credentials or connections.
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'QuotaRelease.ps1')
. (Join-Path $PSScriptRoot 'DisconnectRelease.ps1')
. (Join-Path $PSScriptRoot 'DisconnectCatalog.ps1')
$root=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$pins=Get-QuotaReleasePins
$operations=Get-QuotaReleaseOperations
$state=Join-Path ([IO.Path]::GetTempPath()) 'pr2028-00000000000000000000000000000000'
$ReviewedCommit='f'*40
$journalSource=$ReviewedCommit
$transfer='shale-transfer-00000000000000000000000000000000.upload'
$plan=@{CandidateName='shale-mcp-pr2028-candidate.jar';CandidateSHA256=$pins.Candidate;PolicyDigest=('B'*64);BaselineFingerprint=''}
$receipt=@{}
$script:probe=@{}
$quotaMigrate='fake migration';$quotaRestore='fake rollback';$quotaInspect='fake inspect';$credential=$null
function Check-Denial([scriptblock]$Command,[string]$Code) {
    try { & $Command | Out-Null } catch {
        if ($_.Exception.Message -ceq $Code) { return }
        throw "Expected $Code but received $($_.Exception.Message)"
    }
    throw "Expected denial $Code"
}
function Reset-Probe {
    $receipt.Clear()
    $script:probe=@{App='ON';Artifact='Original';Variant='BASELINE';Enabled=$true;Version=('0'*16);Transfer='ABSENT';Final='ABSENT'
        Writes=0;Mode='Normal';Response='';WrongLineEndings=$false;CatalogMixed=$false;PointerDrift=$false
        BootTest=$false;Booted=$false;BootFailure=$false;StaleWorker=$false;DriftAfterWait=$false;RouteMismatch=$false;WorkerProofs=0;HttpChecks=0}
    $plan.BaselineFingerprint=Get-QuotaFingerprint (Read-QuotaCatalog).Fingerprints
    $plan.OriginalVersion=$probe.Version
}
function Has-ReleaseState($Name) { $receipt.ContainsKey($Name) }
function Read-ReleaseState($Name) { $receipt[$Name] }
function Save-ReleaseState($Name,$Data) {
    if($receipt.ContainsKey($Name)){throw 'DUPLICATE_WRITE'}
    $receipt.Add($Name,$Data)
}
function Set-ReceiptPair($Action,[string]$ID=[guid]::NewGuid().ToString('N')) {
    $i=@{Action=$Action;Kind='intent';Run=(Split-Path $state -Leaf);Source=$journalSource;ID=$ID;Control=(Read-Controls)}
    $c=$i.Clone();$c.Kind='complete'
    Save-ReleaseState "$Action-intent" $i
    Save-ReleaseState "$Action-complete" $c
}
function Get-ReleaseApi {
    if ($probe.PointerDrift) { throw 'STARTUP_POINTER_DRIFT' }
    @{App=$probe.App;Artifact=$probe.Artifact;Jar='shale-probe.jar';SHA256=$pins.Candidate}
}
function Assert-ReleaseApi($App,$Artifact) {
    if ($probe.BootTest) {
        if (-not $probe.Booted) { throw 'PREMATURE_HTTP_CHECK' }
        $probe.HttpChecks++
        if ($probe.RouteMismatch) { throw 'SYNTHETIC_POST_BOOT_ROUTE_MISMATCH' }
    }
    $api=Get-ReleaseApi
    if($api.App -cne $App -or ($Artifact -and $api.Artifact -cne $Artifact)){throw 'APP_STATE_DRIFT'}
}
function Get-QuotaInstance { 'synthetic-instance' }
function Get-ReleaseJarHash($Name,[switch]$AllowMissing) { if($Name -eq $transfer){$probe.Transfer}else{$probe.Final} }
function Read-Controls {
    @{Enabled=$probe.Enabled;ProductVersion=$probe.Version;PolicyDigest=$plan.PolicyDigest}
}
function Read-Catalog { 'V2' }
function Open-ReleaseSql {}
function Read-Host($Prompt) { $probe.Response }
function Wait-PilotBoot([bool]$Enabled,[switch]$FailOnFatal,[switch]$AllowWarmup) {
    if ($Enabled -ne ($probe.App -ceq 'ON') -or -not $FailOnFatal -or -not $AllowWarmup -or
        $script:activationOffsets['test-offset'] -ne 1 -or $script:offOffsets['test-offset'] -ne 1) {
        throw 'WRONG_BOOT_MODE'
    }
    if ($probe.BootFailure) { throw 'RESIDENT_STARTUP_OR_OFF_TIMEOUT' }
    $probe.Booted=$true
    if ($probe.DriftAfterWait) { $probe.Version='1'*16 }
}
function Read-QuotaWorker($Jar,$Expected) {
    if ($probe.BootTest -and -not $probe.Booted) { throw 'PREMATURE_WORKER_PROOF' }
    $probe.WorkerProofs++
    @{Instance='synthetic-instance';Process=$(if($probe.StaleWorker){'10:10'}else{'11:11'});SHA256=$Expected}
}
function Send-ReleaseJarTransfer($Name) {
    $probe.Writes++;$probe.Transfer=$pins.Candidate
    if($probe.Mode -ceq 'Lost'){throw 'SYNTHETIC_ACK_LOST'}
}
function Move-ReleaseJarTransfer($From,$To,$Release) {
    if($Release -cne 'pr2028'){throw 'WRONG_PROFILE'}
    $probe.Writes++;$probe.Transfer='ABSENT';$probe.Final=$pins.Candidate
    if($probe.Mode -ceq 'Lost'){throw 'SYNTHETIC_ACK_LOST'}
}
function Invoke-DisconnectSql($Batch,$Credential,$Reader) {
    if ($Batch -cne $quotaInspect) {
        $probe.Writes++;$probe.Variant=if($Batch -ceq $quotaMigrate){'UPDATED'}else{'BASELINE'}
        if($probe.Mode -ceq 'Lost'){throw 'SYNTHETIC_ACK_LOST'}
        return
    }
    $t=[Data.DataTable]::new()
    foreach($column in 'Name','ModuleState','DefinitionLineEndings','DefinitionSHA256'){[void]$t.Columns.Add($column)}
    foreach($name in 'AiCimdDataAdmitV1','AiDataAdmitV1','AiExternalDataAdmitV2','AiPersistentRememberedDataAdmitV1','AiRememberedDataAdmitV1','AiReserveQuotaV1') {
        $format=if($name -ceq 'AiReserveQuotaV1' -and -not $probe.WrongLineEndings){'CRLF'}else{'LF'}
        $variant=if($name -ceq 'AiExternalDataAdmitV2' -and $probe.CatalogMixed){'UPDATED'}else{$probe.Variant}
        [void]$t.Rows.Add($name,$variant,$format,('D'*64))
    }
    $markers=[Data.DataTable]::new()
    [void]$markers.Columns.Add('DisconnectCatalogPrerequisite')
    [void]$markers.Rows.Add('V2_MARKERS')
    $db=[Data.DataTableReader]::new([Data.DataTable[]]@($t,$markers))
    try { & $Reader $db } finally { $db.Dispose() }
}

foreach($entry in @(@('Inspect','inspect'),@('Migrate','migration'),@('Restore','rollback'))) {
    $path=Join-Path $root "docs/sql/ai-integration/daily-quota-proposal-$($entry[1]).sql"
    [void](Read-DisconnectCatalogBatch $path $pins[$entry[0]])
    Check-Denial { Read-DisconnectCatalogBatch $path ('0'*64) } 'REVIEWED_SQL_HASH_MISMATCH'
}
$temp=[IO.Path]::GetTempFileName()
try {
    foreach($pin in @($pins.Candidate,$pins.Original)) {
        Check-Denial { Assert-DisconnectReleaseHash $temp $pin } 'REVIEWED_RELEASE_ARTIFACT_REQUIRED'
    }
} finally { Remove-Item -LiteralPath $temp }

Reset-Probe
$probe.WrongLineEndings=$true
Check-Denial { Read-QuotaCatalog } 'QUOTA_CATALOG_DRIFT_OR_MIXED'
$probe.WrongLineEndings=$false;$probe.CatalogMixed=$true
Check-Denial { Read-QuotaCatalog } 'QUOTA_CATALOG_DRIFT_OR_MIXED'

Reset-Probe
Check-Denial { Assert-QuotaStage 'Promote' $operations } 'QUOTA_REQUIRED_RECEIPT_MISSING'
Set-ReceiptPair Upload ('c'*32)
Set-ReceiptPair Promote ('c'*32)
Check-Denial { Assert-QuotaStage 'AppOff' $operations } 'QUOTA_DUPLICATE_INTENT_REFUSED'
$receipt.Remove('Upload-intent')
Check-Denial { Assert-QuotaStage 'AppOff' $operations } 'QUOTA_RECEIPT_PAIR_REFUSED'

Reset-Probe
$probe.PointerDrift=$true
Check-Denial { Invoke-QuotaOperation Upload } 'STARTUP_POINTER_DRIFT'
$probe.PointerDrift=$false
Set-ReceiptPair AppOff
Check-Denial { Invoke-QuotaOperation SqlOff } 'APP_STATE_DRIFT'
if($probe.Writes){throw 'FAILED_GATE_MUTATED'}

foreach($action in 'Upload','Promote','MigrateSql','RestoreSql') {
    Reset-Probe
    switch($action) {
        'Promote' { Set-ReceiptPair Upload; $probe.Transfer=$pins.Candidate }
        'MigrateSql' { Set-ReceiptPair SqlOff; Set-ReceiptPair AttestBaseline; $probe.App='OFF';$probe.Artifact='Candidate';$probe.Enabled=$false }
        'RestoreSql' { $probe.App='OFF';$probe.Artifact='Candidate';$probe.Enabled=$false;$probe.Variant='UPDATED' }
    }
    $probe.Mode='Lost'; $probe.Response="SHALE_PR2028_$action"
    Check-Denial { Invoke-QuotaOperation $action } 'QUOTA_OUTCOME_REQUIRES_RECONCILE_NO_RETRY'
    if($probe.Writes -ne 1 -or -not (Read-QuotaReceipt $action intent) -or (Read-QuotaReceipt $action complete)){throw 'AMBIGUOUS_INTENT_BAD'}
    Check-Denial { Invoke-QuotaOperation $action } 'QUOTA_PREVIOUS_ATTEMPT_RECONCILE'
    if($action -ceq 'RestoreSql') {
        Check-Denial { Invoke-QuotaOperation AttestRestored } 'QUOTA_SQL_ROLLBACK_RECONCILIATION_REQUIRED'
        Check-Denial { Invoke-QuotaOperation RestoreApi } 'QUOTA_REQUIRED_RECEIPT_MISSING'
    }
    $probe.Response="SHALE_PR2028_RECONCILE_$action"
    if ((Invoke-QuotaReconcile $action).Result -cne 'VERIFIED' -or $probe.Writes -ne 1) { throw 'RECONCILIATION_MUTATED' }
    Check-Denial { Invoke-QuotaOperation $action } 'QUOTA_PREVIOUS_ATTEMPT_RECONCILE'
}

# Exercise both directions and the pointer stages while endpoint responses still reflect the old worker.
foreach ($action in 'AppOff','RecoverAppOff','AppOn','RestoreAppOn','Switch','RestoreApi') {
    Reset-Probe
    $probe.App=if($action -cin @('AppOn','RestoreAppOn')){'ON'}else{'OFF'}
    $probe.Artifact=if($action -cin @('AppOn','Switch')){'Candidate'}else{'Original'}
    $probe.Variant=if($action -ceq 'AppOn'){'UPDATED'}else{'BASELINE'}
    $probe.Enabled=$action -cnotin @('Switch','RestoreApi')
    $probe.BootTest=$true
    $intent=@{Offsets='{"test-offset":1}';Worker=@{Instance='synthetic-instance';Process='10:10'};Control=(Read-Controls)}

    $probe.BootFailure=$true
    Check-Denial { Get-QuotaPostcondition $action $intent } 'RESIDENT_STARTUP_OR_OFF_TIMEOUT'
    if ($probe.WorkerProofs -or $probe.HttpChecks) { throw "BOOT_FAILURE_CHECKED_SERVING $action" }

    $probe.BootFailure=$false;$probe.StaleWorker=$true
    Check-Denial { Get-QuotaPostcondition $action $intent } 'QUOTA_PRIOR_WORKER_STILL_SERVING'
    if ($probe.HttpChecks) { throw "STALE_WORKER_CHECKED_SERVING $action" }
    $probe.StaleWorker=$false

    $probe.DriftAfterWait=$true
    Check-Denial { Get-QuotaPostcondition $action $intent } 'QUOTA_CONTROL_REVISION_DRIFT'
    $probe.DriftAfterWait=$false;$probe.Version=$intent.Control.ProductVersion

    $probe.RouteMismatch=$true
    Check-Denial { Get-QuotaPostcondition $action $intent } 'SYNTHETIC_POST_BOOT_ROUTE_MISMATCH'
    $probe.RouteMismatch=$false

    $probe.Booted=$false;$probe.HttpChecks=0
    $result=Get-QuotaPostcondition $action $intent
    if ($result.Worker.Process -cne '11:11' -or $probe.HttpChecks -ne 1 -or $probe.Writes) {
        throw "POST_BOOT_WORKER_AND_ROUTE_PROOF_REQUIRED $action"
    }
}

# Mock only the verified file boundary and Java launch for the attestation scenarios.
function Assert-DisconnectReleaseHash($Path,$Hash) {
    if ($probe.BadJar -or [IO.Path]::GetFileName($Path) -cne $probe.ExpectedFile -or
        $Hash -cne $probe.ExpectedHash) { throw 'REVIEWED_RELEASE_ARTIFACT_REQUIRED' }
}
function Get-PilotSettings { @{Synthetic='test'} }
function Invoke-TenantSettingsNativeAttestation($Root,$State,$Jar,$SHA256,$Settings,[switch]$WithSettings,[string]$Stage) {
    if (-not $WithSettings -or $Stage -cne $probe.Action -or $SHA256 -cne $probe.ExpectedHash -or
        [IO.Path]::GetFileName($Jar) -cne $probe.ExpectedFile) { throw 'SYNTHETIC_VERIFIER_BINDING' }
    $probe.VerifierCalls++
    $script:releaseCheck='NativeVerifierResult'
    switch ($probe.VerifierMode) {
        Fail { throw 'NATIVE_VERIFIER_DID_NOT_ATTEST' }
        Malformed { 'Native installation attested 18 configured SQL inputs.';return }
        Drift { $probe.Version='1'*16 }
    }
    'Native installation attested 19 configured SQL inputs.'
}
$previous='f9a8687d008f24db6cd74c18cfd702c2d6cff9f7'
Check-Denial { Get-QuotaJournalSource Capture $ReviewedCommit $previous } 'QUOTA_JOURNAL_COMPATIBILITY_REFUSED'
Check-Denial { Get-QuotaJournalSource Reconcile $ReviewedCommit ('0'*40) } 'QUOTA_JOURNAL_COMPATIBILITY_REFUSED'
$journalSource=Get-QuotaJournalSource Reconcile $ReviewedCommit $previous
if ($journalSource -cne $previous) { throw 'OLD_JOURNAL_NOT_PRESERVED' }
foreach($action in 'AttestBaseline','AttestUpdated','AttestRestored') {
    Reset-Probe
    $probe.Action=$action
    $probe.BadJar=$false
    $probe.VerifierCalls=0
    $probe.ExpectedFile=if($action -ceq 'AttestRestored'){'original-api.jar'}else{'candidate-api.jar'}
    $probe.ExpectedHash=if($action -ceq 'AttestRestored'){$pins.Original}else{$pins.Candidate}
    $probe.App='OFF';$probe.Enabled=$false
    $probe.Artifact=if($action -ceq 'AttestRestored'){'Original'}else{'Candidate'}
    if($action -ceq 'AttestUpdated'){$probe.Variant='UPDATED'}
    # Construct the durable state left by an interruption before the initial verifier finished.
    $intent=@{Action=$action;Kind='intent';Run=(Split-Path $state -Leaf);Source=$journalSource;ID=[guid]::NewGuid().ToString('N')
        Artifact=$probe.Artifact;Control=(Read-Controls);Fingerprints=(Read-QuotaCatalog).Fingerprints}
    Save-ReleaseState "$action-intent" $intent
    $priorCrash="$action-reattest-$([guid]::NewGuid().ToString('N'))-started"
    Save-ReleaseState $priorCrash @{ID=$intent.ID}
    $probe.Response="SHALE_PR2028_RECONCILE_$action"
    Check-Denial { Invoke-QuotaReconcile $action } 'QUOTA_RECONCILE_APPROVAL_REQUIRED'
    if($probe.VerifierCalls){throw 'REUSED_MUTATION_APPROVAL'}
    $probe.Response="SHALE_PR2028_REATTEST_$action"
    $probe.BadJar=$true
    Check-Denial { Invoke-QuotaReconcile $action } 'REVIEWED_RELEASE_ARTIFACT_REQUIRED'
    $probe.BadJar=$false
    $probe.Version='1'*16
    Check-Denial { Invoke-QuotaReconcile $action } 'QUOTA_ATTESTATION_INTENT_DRIFT'
    $probe.Version='0'*16
    $plan.PolicyDigest='C'*64
    Check-Denial { Invoke-QuotaReconcile $action } 'QUOTA_ATTESTATION_INTENT_DRIFT'
    $plan.PolicyDigest='B'*64
    $probe.CatalogMixed=$true
    if($action -cne 'AttestUpdated'){Check-Denial { Invoke-QuotaReconcile $action } 'QUOTA_CATALOG_DRIFT_OR_MIXED'}
    $probe.CatalogMixed=$false
    $variant=$probe.Variant
    $probe.Variant=if($variant -ceq 'UPDATED'){'BASELINE'}else{'UPDATED'}
    Check-Denial { Invoke-QuotaReconcile $action } 'QUOTA_CATALOG_STATE_REFUSED'
    $probe.Variant=$variant
    if($probe.VerifierCalls){throw 'DRIFT_REACHED_VERIFIER'}

    $probe.VerifierMode='Fail'
    Check-Denial { Invoke-QuotaReconcile $action } 'NATIVE_VERIFIER_DID_NOT_ATTEST'
    $probe.VerifierMode='Malformed'
    Check-Denial { Invoke-QuotaReconcile $action } 'QUOTA_ATTESTATION_PASS_REQUIRED'
    $probe.VerifierMode='Drift'
    Check-Denial { Invoke-QuotaReconcile $action } 'QUOTA_ATTESTATION_INTENT_DRIFT'
    $probe.Version='0'*16
    if ((Read-QuotaReceipt $action complete) -or @($receipt.Keys | Where-Object {$_ -like "$action-reattest-*-failed"}).Count -ne 3) {
        throw 'FAILED_REATTESTATION_EVIDENCE_REQUIRED'
    }
    $probe.VerifierMode='Pass'
    $success=@(Invoke-QuotaReconcile $action)
    $complete=Assert-QuotaReceiptPair $action
    if ($success.Count -ne 2 -or $success[0].Result -cne 'VERIFIED' -or $complete.ID -cne $intent.ID -or $complete.Source -cne $previous -or $complete.Tooling -cne $ReviewedCommit -or
        (Read-QuotaReceipt $action intent).ID -cne $intent.ID -or -not $receipt.ContainsKey($priorCrash)) {
        throw 'ATTESTATION_RECOVERY_BINDING_FAILED'
    }
    Check-Denial { Invoke-QuotaReconcile $action } 'QUOTA_INCOMPLETE_INTENT_REQUIRED'
    Check-Denial { Invoke-QuotaOperation $action } 'QUOTA_PREVIOUS_ATTEMPT_RECONCILE'
    if($probe.Writes -or $probe.VerifierCalls -ne 4){throw 'ATTESTATION_RECOVERY_REPLAYED'}
}
$journalSource=$ReviewedCommit
Write-Output 'PASS interrupted, failed, drifted, recovered and duplicate attestation reconciliation for all three stages.'

# Ensure the actual public dispatch refuses an out-of-profile stage before setup.
$runner = Join-Path $PSScriptRoot 'Start-DisconnectRelease.ps1'
Check-Denial { & $runner -Stage Upload -ReviewedCommit $ReviewedCommit -StateDirectory $state } 'QUOTA_RELEASE_PROFILE_REQUIRED'
try {
    & $runner -QuotaRelease -Stage PublishWeb -ReviewedCommit $ReviewedCommit -StateDirectory $state
    throw 'UNSAFE_QUOTA_WEB_STAGE_ACCEPTED'
} catch {
    if ($_.Exception.Message -notmatch 'code=QUOTA_STAGE_PARAMETERS_REFUSED') { throw }
}
Write-Output 'PASS quota artifact pins, exact formats, mixed catalog, receipts, pointer, OFF readback, lost acknowledgements, interrupted rollback and replay.'
