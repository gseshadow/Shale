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
        Writes=0;Mode='Normal';Response='';WrongLineEndings=$false;CatalogMixed=$false;PointerDrift=$false}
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
    $i=@{Action=$Action;Kind='intent';Run=(Split-Path $state -Leaf);Source=$ReviewedCommit;ID=$ID;Control=(Read-Controls)}
    $c=$i.Clone();$c.Kind='complete'
    Save-ReleaseState "$Action-intent" $i
    Save-ReleaseState "$Action-complete" $c
}
function Get-ReleaseApi {
    if ($probe.PointerDrift) { throw 'STARTUP_POINTER_DRIFT' }
    @{App=$probe.App;Artifact=$probe.Artifact;Jar='shale-probe.jar';SHA256=$pins.Candidate}
}
function Assert-ReleaseApi($App,$Artifact) {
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
function Read-QuotaWorker($Jar,$Expected) { @{Instance='synthetic-instance';Process='11:11';SHA256=$Expected} }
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
