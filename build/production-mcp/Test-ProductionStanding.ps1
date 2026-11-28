# Offline standing success/containment/receipt tests. No network, SQL or real credentials.
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'ProductionStanding.ps1')
function MustRefuse([scriptblock]$Action,[string]$Code){try{& $Action|Out-Null}catch{if($_.Exception.Message -ceq $Code){return};throw};throw ('REFUSAL_MISSING_'+$Code)}
$gate='ACTIVATE_SHALE_MCP_STANDING_PRODUCTION';$script:calls=[Collections.Generic.List[string]]::new();$script:fail='';$script:cleanupFail=''
function Step([string]$Name){$script:calls.Add($Name);if($script:fail -ceq $Name -or $script:cleanupFail -ceq $Name){throw 'SYNTHETIC_STANDING_FAILURE'}}
function Run([string]$Approval=$gate){Invoke-ProductionStandingFlow $Approval {Step 'preflight'} {Step 'tenants'} {Step 'sql'} {Step 'app'} {Step 'verify'} {Step 'commit'} {Step 'sql-off'} {Step 'tenants-off'} {Step 'app-off'} {Step 'off-verify'} {param($State)}}
foreach($bad in @('','yes','CONNECT_SHALE_MCP_HERMES_PRODUCTION',($gate.ToLowerInvariant()),($gate+' '))){MustRefuse {Run $bad} 'EXACT_STANDING_ACTIVATION_APPROVAL_REQUIRED'}
if($calls.Count -ne 0){throw 'CALLBACK_BEFORE_STANDING_GATE'}
$r=Run;if($r.Status -cne 'STANDING_ACTIVE' -or -not $r.SuccessKeepsServing -or ($calls -join ',') -cne 'preflight,tenants,sql,app,verify,commit'){throw 'SUCCESS_MUST_KEEP_SERVICE_ON'}
foreach($point in @('preflight','tenants','sql','app','verify','commit')){
 $calls.Clear();$script:fail=$point;$r=Run
 if($r.SuccessKeepsServing){throw 'FAILURE_REPORTED_STANDING_SUCCESS'}
 if($point -ceq 'preflight'){if($r.MutationAttempted -or $calls.Count -ne 1){throw 'PREFLIGHT_FAILURE_MUTATED'}}
 else{if($r.Status -cne 'FAILED_CONTAINED_OFF' -or @($calls|Where-Object {$_ -in @('sql-off','app-off','tenants-off','off-verify')}).Count -ne 4){throw 'PARTIAL_FAILURE_NOT_CONTAINED'}}
}
$calls.Clear();$script:fail='verify';$script:cleanupFail='sql-off';$r=Run
if($r.Status -cne 'CLEANUP_NOT_CONFIRMED' -or @($calls|Where-Object {$_ -in @('app-off','tenants-off','off-verify')}).Count -ne 3){throw 'ONE_CLEANUP_FAILURE_SKIPPED_OTHER_ACTIONS'}
$script:fail='';$script:cleanupFail=''
$baseline=@{SPRING_PROFILES_ACTIVE='azure';SHALE_AI_DATA_DATABASE='Shale';SHALE_AI_OAUTH_IDENTITY='PRODUCTION';SHALE_AI_OAUTH_PUBLICORIGIN='https://api.myshale.com';SHALE_AI_OAUTH_BROWSERORIGIN='https://app.myshale.com';SHALE_AI_DATA_CONTRACTVERSION='V2';SHALE_AI_CIMD_CONTRACTVERSION='REMEMBERED_V1';SHALE_AI_ACCEPTANCE_SLOWVERIFICATION='false';NORMAL_SETTING='preserve'}
foreach($key in Get-ProductionStandingFlags){$baseline[$key]='false'};$wanted=New-ProductionStandingSettings $baseline
if($wanted.Count -ne $baseline.Count -or $wanted.NORMAL_SETTING -cne 'preserve' -or $wanted.SHALE_AI_CIMD_CONTRACTVERSION -cne 'REMEMBERED_V1'){throw 'STANDING_FLAGS_CHANGED_OTHER_SETTINGS'}
foreach($key in Get-ProductionStandingFlags){if($wanted[$key] -cne 'true' -or $baseline[$key] -cne 'false'){throw 'FLAG_MERGE_NOT_ISOLATED'}}
$bad=$baseline.Clone();$bad.SHALE_AI_CIMD_CONTRACTVERSION='DCR_V3';MustRefuse {New-ProductionStandingSettings $bad} 'FIXED_REMEMBERED_STANDING_BASELINE_REQUIRED'
$bad=$baseline.Clone();$bad.SHALE_AI_ENABLED='true';MustRefuse {New-ProductionStandingSettings $bad} 'BASELINE_SERVING_ALREADY_ENABLED'
$actor=Get-ProductionStandingActor @{authenticated=$true;isAdmin=$true;userId=73;shaleClientId=9};if($actor.User -ne 73 -or $actor.Tenant -ne 9){throw 'ACTOR_NOT_DERIVED_FROM_LOGIN'}
MustRefuse {Get-ProductionStandingActor @{authenticated=$true;isAdmin=$false;userId=73;shaleClientId=9}} 'AUTHENTICATED_TENANT_ADMIN_REQUIRED'
$plan=@{AppId='FIXED_APP';EnabledFingerprint='ON';BaselineFingerprint='OFF';StartupFingerprint='STARTUP';ServerSHA256='JAR';PhaseId='PHASE'}
$receipt=@{Status='STANDING_ACTIVE';Target='FIXED_APP';EnabledFingerprint='ON';BaselineFingerprint='OFF';StartupFingerprint='STARTUP';ServerSHA256='JAR';PhaseId='PHASE'}
$report=@{Status='STANDING_ACTIVE';Target='FIXED_APP';SuccessKeepsServing=$true;ResidentReadinessVerified=$true;ParticipatingTenantCount=1;ServerSHA256='JAR';PhaseId='PHASE'}
if(Test-StandingCompletion $plan $receipt $null){throw 'RECEIPT_ALONE_DISARMED_WATCHER'}
if(Test-StandingCompletion $plan $null $report){throw 'REPORT_ALONE_DISARMED_WATCHER'}
if(-not(Test-StandingCompletion $plan $receipt $report)){throw 'VALID_SUCCESS_NOT_RECOGNIZED'}
foreach($key in @('Target','EnabledFingerprint','BaselineFingerprint','StartupFingerprint','ServerSHA256','PhaseId')){$bad=$receipt.Clone();$bad[$key]='DRIFT';if(Test-StandingCompletion $plan $bad $report){throw 'DRIFTED_RECEIPT_DISARMED_WATCHER'}}
$bad=$report.Clone();$bad.Status='FAILED_CONTAINED_OFF';if(Test-StandingCompletion $plan $receipt $bad){throw 'FAILED_REPORT_DISARMED_WATCHER'}
$bad=$report.Clone();$bad.ResidentReadinessVerified=$false;if(Test-StandingCompletion $plan $receipt $bad){throw 'UNVERIFIED_REPORT_DISARMED_WATCHER'}
@{Status='PASS';AzureCalls=0;SqlConnections=0;Checks=@('Bounded pilot gate rejected','No callbacks before standing approval','Success keeps serving with zero cleanup','All six failure stages handled','All OFF actions attempted independently','Unknown cleanup reports unconfirmed','Exactly eleven flags change; other settings/contract preserved','Actor comes from authenticated admin','No receipt/report alone disarms watchdog','Receipt/report bind phase/app/startup/JAR/settings/readiness')}|ConvertTo-Json

