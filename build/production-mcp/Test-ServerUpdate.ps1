#Requires -Version 7.5
$ErrorActionPreference = 'Stop'
$WarningPreference = 'Stop'
Set-StrictMode -Version Latest
foreach ($file in @('ProductionStanding','ProductionDormantConfiguration','TenantSettingsRollout',
        'ProductionServerUpdate','ProductionServerUpdateAdapters')) {
    . (Join-Path $PSScriptRoot "$file.ps1")
}
$actualPointer = (Get-Command Set-UpdatePointer).ScriptBlock
$actualAppOff = (Get-Command Set-UpdateAppOff).ScriptBlock
$release = Get-Content (Join-Path $PSScriptRoot 'server-update-pr2023.json') -Raw | ConvertFrom-Json -AsHashtable
$candidate = 'shale-mcp-recovery-' + $release.CandidateHash.ToLowerInvariant() + '.jar'
$revision = 'a' * 40

function Check($Condition, [string]$Message) {
    if (-not $Condition) { throw $Message }
}
function Refuse([string]$Stage, [string]$Expected) {
    try { $null = Run-Stage $Stage }
    catch {
        if ($_.Exception.Message -ceq $Expected) { return }
        throw
    }
    throw "Expected $Stage to refuse with $Expected"
}
function Reset-Model([bool]$Enabled = $true) {
    $settings = @{Other='mock-sensitive-value'; SHALE_AI_CIMD_RUNTIME_TENANT_POLICY_SETTINGS_PASSWORD='mock-credential'}
    foreach ($key in @(Get-ProductionStandingFlags) + (Get-TenantSettingsKeys)[0]) {
        $settings[$key] = $Enabled.ToString().ToLowerInvariant()
    }
    $script:m = @{
        Sql=@{Enabled=$Enabled; ProductVersion=('0'*16); PolicyDigest=('F'*64)}
        Config=@{Startup="java -jar /home/site/wwwroot/$($release.OriginalName)"; Platform='platform'; Settings=$settings}
        Remote=@{$release.OriginalName=$release.OriginalHash}; Operator='operator-a'; Records=@{}
        Events=[Collections.Generic.List[string]]::new(); Fault=@{}; WorkerReads=0
    }
}
function Run-Stage($Name) { Invoke-ServerUpdateStage $Name $release 'mock-candidate.jar' $revision }
function Test-UpdateState($Name) { return $m.Records.ContainsKey($Name) }
function Read-UpdateState($Name) {
    if (-not (Test-UpdateState $Name)) { throw 'MISSING_MOCK_RECORD' }
    return $m.Records[$Name]
}
function Save-UpdateState($Name, $Value) {
    if (Test-UpdateState $Name) { throw 'MOCK_STATE_OVERWRITE' }
    $m.Records[$Name] = $Value
}
function Save-UpdateMarker($Name) {
    if (-not (Test-UpdateState $Name)) { Save-UpdateState $Name @{} }
}
function Get-UpdateOperator { return $m.Operator }
function Read-UpdateConfig {
    return @{Startup=$m.Config.Startup; Platform=$m.Config.Platform; Settings=$m.Config.Settings.Clone(); ETag='"mock"'}
}
function Read-UpdateSql($Snapshot) { return $m.Sql.Clone() }
function Assert-UpdateLocalOriginal($Release) {
    if ($m.Fault['BadOriginal']) { throw 'INVALID_LOCAL_ORIGINAL' }
}
function Assert-UpdateLocalArtifacts($Release, $Path) {
    Assert-UpdateLocalOriginal $Release
    if ($m.Fault['BadLocalCandidate']) { throw 'CANDIDATE_HASH_INVALID' }
}
function Get-UpdateRemoteHash($Name) { return $m.Remote[$Name] }
function Assert-PilotOrdinaryHealth {
    if ($m.Fault['Health']) { throw 'ORDINARY_API_HEALTH_FAILED' }
}
function Get-PilotWorker($Offsets, [switch]$CaptureOnly) { return @{Offsets=@{sample=@{Size=1; Prefix='A'}}} }
function Read-UpdateWorker($Name, $Hash) {
    $m.WorkerReads++
    if ($m.Fault['BadWorker']) { throw 'ARTIFACT_HASH_MISMATCH' }
    $worker = if ($Name -ceq $release.OriginalName) { '12:1' } else { '13:2' }
    if ($m.Fault['ReplacedWorker'] -and $m.WorkerReads -gt 2) { $worker = '14:3' }
    return @{Instance='instance'; Process=$worker; Hash=$Hash}
}
function Confirm-UpdateMutation($Action) {
    $m.Events.Add("approve/$Action")
    if ($m.Fault[$Action]) { throw 'PRODUCTION_MUTATION_NOT_AUTHORIZED' }
    if ($m.Fault['DriftOn'] -ceq $Action) { $m.Config.Settings['Other'] = 'changed-after-approval' }
}
function Send-UpdateTransfer($Path, $Transfer, $Hash) {
    $m.Events.Add('upload')
    if ($m.Fault['UploadNoCommit']) { throw 'MOCK_TIMEOUT' }
    $m.Remote[$Transfer] = if ($m.Fault['BadTransfer']) { 'B'*64 } else { $Hash }
    if ($m.Fault['LostUploadAck']) { throw 'MOCK_TIMEOUT' }
}
function Move-UpdateTransfer($Transfer, $Name, $Hash) {
    $m.Events.Add('publish')
    if ($m.Remote.ContainsKey($Name)) { throw 'MOCK_CANDIDATE_EXISTS' }
    $m.Remote[$Name] = if ($m.Fault['BadPublish']) { 'C'*64 } else { $m.Remote[$Transfer] }
    $m.Remote.Remove($Transfer)
    if ($m.Fault['LostPublishAck']) { throw 'MOCK_TIMEOUT' }
}
function Set-UpdatePointer($Capture, $Before, $After, $Fingerprint) {
    Assert-UpdateConfig (Read-UpdateConfig) $Capture $Before $Fingerprint
    $m.Events.Add('pointer')
    if ($m.Fault['PointerNoCommit']) { throw 'MOCK_POINTER_TIMEOUT' }
    $m.Config.Startup = $After
    if ($m.Fault['LostPointerAck']) { throw 'MOCK_POINTER_TIMEOUT' }
}
function Confirm-UpdateReadiness([bool]$Enabled, $Offsets) {
    Check ($Offsets.ContainsKey('sample')) 'Readiness must use pre-deploy offsets.'
    $m.Events.Add("readiness/$Enabled")
    if ($m.Fault['Readiness']) { throw 'READINESS_FAILED' }
}
function Confirm-UpdateSynthetic {
    $m.Events.Add('synthetic')
    if ($m.Fault['Synthetic']) { throw 'SYNTHETIC_ACCEPTANCE_UNCONFIRMED' }
}
function Assert-UpdateDiscovery { $m.Events.Add('discovery') }
function Write-UpdateSqlOff($Snapshot) {
    $m.Events.Add('sql-off')
    Assert-UpdateSql $Snapshot
    if ($m.Fault['SqlNoCommit']) { throw 'MOCK_SQL_FAILED' }
    $m.Sql.Enabled = $false
    $m.Sql.ProductVersion = '1'*16
    if ($m.Fault['LostSqlAck']) { throw 'MOCK_SQL_FAILED' }
    return $m.Sql.Clone()
}
function Set-UpdateAppOff($Capture, $Startup, $Off) {
    $m.Events.Add('app-off')
    Assert-UpdateConfig (Read-UpdateConfig) $Capture $Startup $Capture.SettingsHash
    if ($m.Fault['AppWrite']) { throw 'MOCK_APP_FAILED' }
    $m.Config.Settings = $Off.Clone()
}
function Assert-UpdateOffHttp {
    if ($m.Fault['OffHttp'] -or $m.Config.Settings.SHALE_AI_ENABLED -cne 'false') { throw 'MCP_OFF_ROUTES_UNCONFIRMED' }
}
function Wait-UpdateOffHttp { Assert-UpdateOffHttp }

$arm = 'https://mock.invalid/fixed'
function Invoke-PrivateConfigurationApi($Method, $Uri, $Body, $ETag) {
    Check ($Method -ceq 'PATCH' -and $Uri -ceq "$arm/config/web?api-version=2024-11-01" -and
        $Body.properties.Count -eq 1 -and $ETag -ceq '"mock"') 'Patch must carry the configuration precondition and only appCommandLine.'
    $m.Config.Startup = $Body.properties.appCommandLine
    $m.Events.Add('actual-patch')
    throw 'MOCK_LOST_AZURE_ACK'
}
function Write-PilotSettings($Settings) {
    $m.Config.Settings = $Settings
    $m.Events.Add('actual-settings-write')
    throw 'MOCK_LOST_AZURE_ACK'
}
function Prepare-Staged {
    $null = Run-Stage Capture
    $null = Run-Stage Stage
}
function Prepare-Deployed {
    Prepare-Staged
    $null = Run-Stage Deploy
}

Reset-Model
Check ((Run-Stage Capture) -ceq 'CAPTURE_VERIFIED') 'Capture should accept the original release.'
Check ($m.Events.Count -eq 0 -and $m.Records.capture.Sql.ProductVersion -ceq ('0'*16) -and
    $m.Records.capture.Sql.PolicyDigest -ceq ('F'*64)) 'Read-only capture must retain rowversion and policy digest.'
Refuse Capture 'CAPTURE_ALREADY_EXISTS'
Refuse Deploy 'STAGE_READBACK_REQUIRED'
Refuse Verify 'DEPLOY_INTENT_REQUIRED'
Refuse RestoreServer 'CURRENT_CHANGE_OFF_RECOVERY_REQUIRED'

Reset-Model
Prepare-Deployed
Check (($m.Events -join ',') -ceq 'approve/UPLOAD,upload,approve/PUBLISH,publish,approve/DEPLOY_POINTER,pointer') 'Each staging and pointer write requires its own prior authorization.'
Check ((Run-Stage Verify) -ceq 'CANDIDATE_AND_SYNTHETIC_ACCEPTANCE_VERIFIED') 'Candidate must pass readiness and synthetic gates.'
Check ($m.Config.Settings.Other -ceq 'mock-sensitive-value' -and $m.Sql.Enabled) 'Deployment must preserve settings and SQL.'
Check ((Run-Stage RecoverOff) -ceq 'SQL_AND_APPLICATION_OFF_VERIFIED') 'Both recovery branches should verify OFF.'
Check (($m.Config.Settings['SHALE_AI_CIMD_RUNTIME_TENANT_POLICY_SETTINGS_PASSWORD'] -ceq 'mock-credential') -and
    ($m.Config.Settings['SHALE_AI_TENANT_POLICY_SETTINGS_ENABLED'] -ceq 'false')) 'Recovery must preserve the credential and force Settings OFF.'
Check ((Run-Stage RestoreServer) -ceq 'ORIGINAL_SERVER_VERIFIED_MCP_OFF') 'Restore must prove the original worker and OFF.'
Check ($m.Config.Startup -ceq $m.Records.capture.Startup -and -not $m.Sql.Enabled) 'Restore must retain OFF and restore the exact pointer.'
Refuse Deploy 'RECOVERY_HAS_STARTED'
$eventCount = $m.Events.Count
$null = Run-Stage RecoverOff
$null = Run-Stage RestoreServer
Check ($m.Events.Count -eq $eventCount) 'Confirmed recovery and restoration must not repeat writes.'

foreach ($failure in @('AppSettings','Platform','SqlVersion','TenantPolicy','OriginalHash','CandidateHash','Operator')) {
    Reset-Model
    Prepare-Staged
    $expected = switch ($failure) {
        'AppSettings' { $m.Config.Settings.Other = 'changed'; 'PRODUCTION_CONFIGURATION_DRIFT' }
        'Platform' { $m.Config.Platform = 'changed'; 'PRODUCTION_CONFIGURATION_DRIFT' }
        'SqlVersion' { $m.Sql.ProductVersion = '2'*16; 'SQL_CONTROL_OR_TENANT_POLICY_DRIFT' }
        'TenantPolicy' { $m.Sql.PolicyDigest = '0'*64; 'SQL_CONTROL_OR_TENANT_POLICY_DRIFT' }
        'OriginalHash' { $m.Remote[$release.OriginalName] = 'bad'; 'ARTIFACT_HASH_MISMATCH' }
        'CandidateHash' { $m.Remote[$candidate] = 'bad'; 'ARTIFACT_HASH_MISMATCH' }
        'Operator' { $m.Operator = 'operator-b'; 'CAPTURE_BINDING_MISMATCH' }
    }
    Refuse Deploy $expected
    Check ('pointer' -cnotin $m.Events) "Deploy wrote despite $failure drift."
}

foreach ($action in @('UPLOAD','PUBLISH','DEPLOY_POINTER')) {
    Reset-Model
    $null = Run-Stage Capture
    $m.Fault[$action] = $true
    if ($action -ceq 'DEPLOY_POINTER') { $null = Run-Stage Stage; Refuse Deploy 'PRODUCTION_MUTATION_NOT_AUTHORIZED' }
    else { Refuse Stage 'PRODUCTION_MUTATION_NOT_AUTHORIZED' }
    $write = @{UPLOAD='upload';PUBLISH='publish';DEPLOY_POINTER='pointer'}[$action]
    Check ($write -cnotin $m.Events) "Missing approval permitted $write."
}

Reset-Model
Prepare-Staged
$m.Fault['DriftOn'] = 'DEPLOY_POINTER'
Refuse Deploy 'PRODUCTION_CONFIGURATION_DRIFT'
Check ('pointer' -cnotin $m.Events) 'The runner must recheck drift after authorization.'

foreach ($fault in @('BadTransfer','BadPublish','UploadNoCommit')) {
    Reset-Model
    $null = Run-Stage Capture
    $m.Fault[$fault] = $true
    Refuse Stage 'ARTIFACT_HASH_MISMATCH'
    Check (-not (Test-UpdateState 'staged')) 'An incomplete or mismatched upload must not become deployable.'
    if ($fault -ceq 'UploadNoCommit') { Refuse Stage 'TRANSFER_WRITE_UNRESOLVED' }
}

Reset-Model
$null = Run-Stage Capture
$m.Fault['LostUploadAck'] = $true
$m.Fault['LostPublishAck'] = $true
$null = Run-Stage Stage
$null = Run-Stage Stage
Check (@($m.Events | Where-Object { $_ -cin @('upload','publish') }).Count -eq 2) 'Readback must resolve ambiguous staging without duplicate writes.'

foreach ($fault in @('LostPointerAck','PointerNoCommit')) {
    Reset-Model
    Prepare-Staged
    $m.Fault[$fault] = $true
    Refuse Deploy 'MOCK_POINTER_TIMEOUT'
    if ($fault -ceq 'LostPointerAck') {
        $null = Run-Stage Verify
        Check (Test-UpdateState 'verified') 'Verify should reconcile a live candidate after interruption.'
    } else {
        Refuse Deploy 'PRODUCTION_CONFIGURATION_DRIFT'
        $null = Run-Stage RecoverOff
        Refuse RestoreServer 'DEPLOY_POINTER_WRITE_UNRESOLVED'
    }
    Check (@($m.Events | Where-Object { $_ -ceq 'pointer' }).Count -eq 1) 'Ambiguous pointer writes must not be retried blindly.'
}

foreach ($fault in @('SqlNoCommit','AppWrite','SQL_OFF','APPLICATION_OFF','OffHttp')) {
    Reset-Model
    Prepare-Deployed
    $m.Fault[$fault] = $true
    Refuse RecoverOff 'INDEPENDENT_OFF_RECOVERY_INCOMPLETE'
    Check ('approve/SQL_OFF' -cin $m.Events -and 'approve/APPLICATION_OFF' -cin $m.Events) 'Failure in one OFF branch must not skip the other.'
    Refuse RestoreServer 'CURRENT_CHANGE_OFF_RECOVERY_REQUIRED'
    $m.Fault.Remove($fault)
    $null = Run-Stage RecoverOff
    $null = Run-Stage RestoreServer
}

Reset-Model
Prepare-Deployed
$m.Fault['LostSqlAck'] = $true
$m.Sql.PolicyDigest = 'A'*64
$null = Run-Stage RecoverOff
Check ($m.Sql.PolicyDigest -ceq ('A'*64)) 'Recovery must fence the fresh policy digest without restoring historical policy.'
$m.Fault['RESTORE_POINTER'] = $true
Refuse RestoreServer 'PRODUCTION_MUTATION_NOT_AUTHORIZED'
$m.Fault.Remove('RESTORE_POINTER')
$m.Fault['LostPointerAck'] = $true
Refuse RestoreServer 'MOCK_POINTER_TIMEOUT'
$null = Run-Stage RestoreServer
Check (@($m.Events | Where-Object { $_ -ceq 'pointer' }).Count -eq 2) 'Interrupted restore must verify without repeating its committed pointer update.'

Reset-Model
Prepare-Deployed
$null = Run-Stage RecoverOff
$m.Fault['PointerNoCommit'] = $true
Refuse RestoreServer 'MOCK_POINTER_TIMEOUT'
Refuse RestoreServer 'RESTORE_POINTER_WRITE_UNRESOLVED'

Reset-Model
Prepare-Deployed
$null = Run-Stage RecoverOff
$m.Sql.Enabled = $true
Refuse RestoreServer 'SQL_OFF_UNCONFIRMED'
$m.Sql.Enabled = $false
$m.Remote[$release.OriginalName] = 'bad'
Refuse RestoreServer 'ARTIFACT_HASH_MISMATCH'

foreach ($fault in @('BadWorker','Readiness','Synthetic','ReplacedWorker','Health')) {
    Reset-Model
    Prepare-Deployed
    $m.Fault[$fault] = $true
    $expected = @{BadWorker='ARTIFACT_HASH_MISMATCH'; Readiness='READINESS_FAILED';
        Synthetic='SYNTHETIC_ACCEPTANCE_UNCONFIRMED'; ReplacedWorker='WORKER_CHANGED_DURING_SYNTHETIC_ACCEPTANCE';
        Health='ORDINARY_API_HEALTH_FAILED'}[$fault]
    Refuse Verify $expected
    Check (-not (Test-UpdateState 'verified')) 'Failed verification must never record success.'
}

Reset-Model $false
Prepare-Deployed
Check ((Run-Stage Verify) -ceq 'CANDIDATE_VERIFIED_MCP_OFF_SYNTHETIC_ACCEPTANCE_DEFERRED') 'An OFF baseline must stay OFF.'
Check ('synthetic' -cnotin $m.Events) 'OFF verification must not authorize a synthetic connection.'
Reset-Model
$m.Config.Settings['shale.ai.enabled'] = 'true'
Refuse Capture 'AMBIGUOUS_MCP_SETTING'
Reset-Model
$m.Fault['BadWorker'] = $true
Refuse Capture 'ARTIFACT_HASH_MISMATCH'

Reset-Model
$null = Run-Stage Capture
$plan = $m.Records.capture
& $actualPointer $plan $plan.Startup $plan.CandidateStartup $plan.SettingsHash
$off = Get-UpdateOffSettings $plan.Settings
& $actualAppOff $plan $plan.CandidateStartup $off
Check (($m.Events -join ',') -ceq 'actual-patch,actual-settings-write') 'Lost Azure acknowledgements must reconcile with one write each.'
Write-Output 'Server update deployment and recovery mocks passed.'
