#Requires -Version 7.5
param([switch]$Activate)
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
$root='C:\Eclipse\Workspace\shale-parent';Set-Location -LiteralPath $root
$pins=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'pinned-files.json')|ConvertFrom-Json
foreach($pin in $pins){if((Get-FileHash -LiteralPath $pin.Path).Hash -cne $pin.SHA256){throw 'STANDING_ACTIVATION_INPUT_CHANGED'}}
. (Join-Path $PSScriptRoot 'ProductionStanding.ps1')
. (Join-Path $PSScriptRoot 'ProductionStandingAdapters.ps1')
. (Join-Path $PSScriptRoot 'PrivateAzureTransport.ps1')
. (Join-Path $PSScriptRoot 'HermesProcess.ps1')
. (Join-Path $root 'build/production-mcp/ProductionDormantConfiguration.ps1')
. (Join-Path $root 'build/production-mcp/RememberedSchema.ps1')
$standingPlan=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'standing-plan.json')|ConvertFrom-Json
$native=Get-Content -Raw -LiteralPath $standingPlan.NativeReport|ConvertFrom-Json
if($native.Status -cne 'REMEMBERED_CONFIGURED_NATIVE_READ_ONLY_PASS' -or $native.ConfiguredIdentityCount -ne 18 -or -not $native.ApplicationConfigurationUnchanged -or $native.CurrentDeployedServerSHA256 -cne $standingPlan.ServerSHA256){throw 'CONFIGURED_NATIVE_PASS_REQUIRED'}
if(-not $Activate){Write-Output 'REVIEW ONLY: standing packet validated. No credentials, Azure/SQL, activation, watcher or Hermes changes.';exit}
foreach($name in @('report.json','journal.json','standing-completion.json')){if(Test-Path -LiteralPath (Join-Path $PSScriptRoot $name)){throw 'PRESERVED_STANDING_ACTIVATION_NO_RETRY'}}
$appId='/subscriptions/cd334e90-1e97-4b68-b4e3-80bf7b438546/resourceGroups/Shale/providers/Microsoft.Web/sites/shale-api'
$arm='https://management.azure.com'+$appId;$scm='https://shale-api-hsd6hrcya0g4amhv.scm.southcentralus-01.azurewebsites.net';$origin='https://api.myshale.com'
$jarHash=$standingPlan.ServerSHA256;$startup=$null;$client=$null;$publicClient=$null;$ownerSql=$null;$sqlPassword=$null;$token=$null;$baseline=$null;$wanted=$null;$result=$null;$approved=$false;$appAttempted=$false;$sqlAttempted=$false;$productBefore=$null;$productAfter=$null;$activationOffsets=@{};$offOffsets=@{};$offRestartExpected=$false;$watchdog=$null;$phase='approval';$failure=$null;$snapshotNumber=0;$status='NOT_ACTIVATED';$residentVerified=$false;$temporaryWebSessionsRevoked=$true
$sqlFailures=[Collections.Generic.List[object]]::new();$lastBootDiagnostic=$null;$admins=[Collections.Generic.List[object]]::new();$locks=[Collections.Generic.List[IDisposable]]::new()
$backup=$null;$backupPath=Join-Path $PSScriptRoot 'app-settings-before.dpapi.json';$backupBinding='ShaleStandingSettingsV1|'+$appId+'|'+$standingPlan.PhaseId
function Write-DurableJson([string]$Path,$Value){
 $bytes=[Text.Encoding]::UTF8.GetBytes(($Value|ConvertTo-Json -Depth 8));$stream=[IO.FileStream]::new($Path,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None,4096,[IO.FileOptions]::WriteThrough)
 try{$stream.Write($bytes,0,$bytes.Length);$stream.Flush($true)}finally{$stream.Dispose()}
}
function Save-StandingRecovery([string]$State){
 $script:snapshotNumber++;$actors=@($script:admins|ForEach-Object {@{Tenant=$_.Tenant;User=$_.User;Attempted=$_.Attempted;Before=$(if($null -eq $_.Before){$null}else{[Convert]::ToBase64String([byte[]]$_.Before)});After=$(if($null -eq $_.After){$null}else{[Convert]::ToBase64String([byte[]]$_.After)})}})
 $snapshot=@{State=$State;Actors=($actors|ConvertTo-Json -Compress -Depth 5);ProductBefore=$(if($null -eq $script:productBefore){''}else{[Convert]::ToBase64String([byte[]]$script:productBefore)});ProductAfter=$(if($null -eq $script:productAfter){''}else{[Convert]::ToBase64String([byte[]]$script:productAfter)})}
 $null=Save-DormantSettingsBackup $snapshot (Join-Path $PSScriptRoot ('control-recovery-'+$script:snapshotNumber+'.dpapi.json')) ('ShaleStandingControlV1|'+$script:appId+'|'+$script:standingPlan.PhaseId)
 @{State=$State;ParticipatingTenants=$script:admins.Count;Approved=$script:approved;AppAttempted=$script:appAttempted;SqlAttempted=$script:sqlAttempted;LatestRecovery=$script:snapshotNumber;Utc=[datetime]::UtcNow.ToString('o')}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $PSScriptRoot 'journal.json')
}
function Assert-PilotBaselineSettings {
 $proposal=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'dormant-proposal.json')|ConvertFrom-Json -AsHashtable
 foreach($key in $proposal.Keys){if($script:baseline[$key] -cne $proposal[$key]){throw 'REVIEWED_REMEMBERED_OFF_SETTINGS_DRIFT'}}
 $known=@($proposal.Keys);$seen=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
 foreach($item in @(Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'selected-map.json')|ConvertFrom-Json)){
  foreach($suffix in @('JDBCURL','USERNAME','PASSWORD')){$known+=$item.Prefix+'_'+$suffix}
  if($script:baseline[$item.Prefix+'_JDBCURL'] -cne 'jdbc:sqlserver://shale.database.windows.net;databaseName=Shale' -or $script:baseline[$item.Prefix+'_USERNAME'] -cne $item.User -or [string]::IsNullOrWhiteSpace($script:baseline[$item.Prefix+'_PASSWORD']) -or -not $seen.Add($script:baseline[$item.Prefix+'_PASSWORD'])){throw 'CONFIGURED_REMEMBERED_IDENTITIES_DRIFT'}
 }
 foreach($key in $script:baseline.Keys){
  if($key -imatch '^shale[._-]ai' -and $key -cnotin $known){throw 'UNREVIEWED_AI_SETTING'}
  if($key -imatch '^(JAVA_OPTS|JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS|SPRING_APPLICATION_JSON|SPRING_CONFIG_.*|SPRING_MAIN_.*)$' -and -not [string]::IsNullOrWhiteSpace($script:baseline[$key])){throw 'RUNTIME_OVERRIDE_REQUIRES_REVIEW'}
 }
}
function Start-StandingWatchdog {
 $plan=@{AppId=$script:appId;PhaseId=$script:standingPlan.PhaseId;ServerSHA256=$script:jarHash;DeadlineUtc=[datetime]::UtcNow.AddMinutes(30).ToString('o');BaselineFingerprint=$script:baselineHash;EnabledFingerprint=$script:wantedHash;StartupFingerprint=$script:standingPlan.StartupFingerprint;BackupPath=$script:backupPath;BackupHash=$script:backup.CipherSHA256;BackupBinding=$script:backupBinding}
 Write-DurableJson (Join-Path $PSScriptRoot 'watchdog-plan.json') $plan
 $script:watchdog=Start-Process -FilePath (Get-Command pwsh).Source -ArgumentList @('-NoProfile','-File',(Join-Path $PSScriptRoot 'ProductionStandingWatchdog.ps1')) -WorkingDirectory $PSScriptRoot -WindowStyle Hidden -PassThru
}
try{
 Write-Host 'PRODUCTION STANDING MCP ACTIVATION: shale-api / Shale. This is persistent service, NOT the former 30-minute pilot.'
 Write-Host 'Enables public client registration, OAuth/discovery and the existing two read tools: search_cases and get_case_overview. Current tenant/user permissions, audits and quotas remain enforced.'
 Write-Host 'Only tenants whose normal admins authenticate and opt in here are enabled; IDs come from verified login. Each client user must still separately authorize and consent. Other tenants stay OFF.'
 Write-Host 'Successful setup leaves serving ON until deliberately disabled. A connection expires after 30 days without a successful authorized tool handoff; refresh/discovery do not count. Website logout does not disconnect; Shale Disconnect/security revocation still do.'
 Write-Host 'Owner access changes only five SQL controls with their existing audit and invokes existing audited tenant-policy procedures. Eleven application serving flags change; settings briefly restart normal Shale. No schema, permissions, password rotation, code or website deployment, Case business edits or tool replay.'
 Write-Host 'Normal admin authentication reads each participating admin own identity/role. No Case data is requested. This phase does not change Hermes, model defaults, local profiles or client credentials; client connection follows separately.'
 Write-Host 'Failure independently attempts SQL/app/tenant OFF. Setup-only 30-minute app-OFF watcher is disarmed by a validated successful completion report; there is NO post-success shutdown timer. It never stops normal Shale.'
 Write-Host 'Keep this window/computer/network running until completion. Process/PC/network failure can leave SQL controls enabled and require OFF recovery; watcher has no owner password. Unknown drift stops overwrite. Owner/admin passwords remain memory-only; encrypted recovery snapshots are retained.'
 Write-Host ('Exact server SHA256: '+$jarHash)
 Write-Host ('Reviewed standing plan SHA256: '+(Get-FileHash -LiteralPath (Join-Path $PSScriptRoot 'standing-plan.json')).Hash)
 $clock=[Diagnostics.Stopwatch]::StartNew();$phrase=Read-Host 'Type ACTIVATE_SHALE_MCP_STANDING_PRODUCTION to approve ONLY this standing service activation, participating tenant opt-in and setup containment'
 Assert-ProductionStandingApproval $phrase;if($clock.Elapsed.TotalMinutes -gt 15){throw 'APPROVAL_WINDOW_EXPIRED'};$approved=$true;$opened=[datetime]::UtcNow
 foreach($pin in $pins){if((Get-FileHash -LiteralPath $pin.Path).Hash -cne $pin.SHA256){throw 'STANDING_ACTIVATION_INPUT_CHANGED'}}
 foreach($name in @('production-mcp-installation.lock','production-mcp-inventory.lock')){$locks.Add([IO.File]::Open((Join-Path $root ('work/'+$name)),'OpenOrCreate','ReadWrite','None'))}
 Protect-ProductionStandingDirectory
 $phase='private-azure-preflight';$token=Invoke-HermesAzureRaw -Arguments @('account','get-access-token','--resource','https://management.azure.com/','--subscription','cd334e90-1e97-4b68-b4e3-80bf7b438546','--query','accessToken','--output','tsv')
 if([string]::IsNullOrWhiteSpace($token)){throw 'EXISTING_AZURE_SIGNIN_REQUIRED'}
 $h=[Net.Http.HttpClientHandler]::new();$h.AllowAutoRedirect=$false;$h.UseCookies=$false;$client=[Net.Http.HttpClient]::new($h);$client.Timeout=[TimeSpan]::FromSeconds(180);$client.DefaultRequestHeaders.Authorization=[Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer',$token.Trim());$token=$null
 $ph=[Net.Http.HttpClientHandler]::new();$ph.AllowAutoRedirect=$false;$ph.UseCookies=$false;$publicClient=[Net.Http.HttpClient]::new($ph);$publicClient.Timeout=[TimeSpan]::FromSeconds(30)
 Assert-PilotResource;Assert-PilotOffHttp;$baseline=Get-PilotSettings;Assert-PilotBaselineSettings;$wanted=New-ProductionStandingSettings $baseline;$baselineHash=Get-SettingsFingerprint $baseline;$wantedHash=Get-SettingsFingerprint $wanted
 $backup=Save-DormantSettingsBackup $baseline $backupPath $backupBinding
 $phase='owner-and-admin-input';$sqlPassword=Read-Host 'Existing PRODUCTION Shale owner brian; five reviewed controls/policies ONLY; memory only' -AsSecureString;$ownerSql=New-RememberedOwnerCredential $sqlPassword
 $rows=Invoke-PilotSql 'preflight';if($rows.Count -ne 1){throw 'PRODUCT_OFF_PREFLIGHT_REQUIRED'};$productBefore=$rows[0]['RowVer']
 Read-PilotAdmins
 if(([datetime]::UtcNow-$opened).TotalMinutes -gt 20){throw 'SETUP_INPUT_WINDOW_EXPIRED_NO_ACTIVATION'}
 $result=Invoke-ProductionStandingFlow $phrase {
  $script:phase='final-standing-preflight';Assert-PilotResource;Assert-PilotOffHttp
  if((Get-SettingsFingerprint (Get-PilotSettings)) -cne $script:baselineHash){throw 'APP_SETTINGS_DRIFT'}
  $rows=Invoke-PilotSql 'preflight';if($rows.Count -ne 1 -or [Convert]::ToBase64String([byte[]]$rows[0]['RowVer']) -cne [Convert]::ToBase64String([byte[]]$script:productBefore)){throw 'PRODUCT_POLICY_DRIFT'}
  Save-StandingRecovery 'PREPARED_OFF';Start-StandingWatchdog
 } {Enable-PilotTenants} {Set-PilotSqlControls $true} {Set-PilotAppControls} {
  $script:phase='resident-readiness-and-discovery';Wait-PilotBoot $true;Assert-PilotResource
  $null=Invoke-PilotSql 'verify-controls-on' @{Expected=$script:productAfter}
  if((Get-SettingsFingerprint (Get-PilotSettings)) -cne $script:wantedHash){throw 'ENABLED_SETTINGS_DRIFT'}
  foreach($admin in $script:admins){Assert-PilotAdmin $admin;$rows=Invoke-PilotSql 'tenant-inspect' @{Tenant=$admin.Tenant;Actor=$admin.User};if($rows.Count -ne 1 -or -not $rows[0]['Enabled'] -or [Convert]::ToBase64String([byte[]]$rows[0]['RowVer']) -cne [Convert]::ToBase64String([byte[]]$admin.After)){throw 'ENABLED_TENANT_POLICY_DRIFT'}}
  $script:residentVerified=$true
 } {
  Write-DurableJson (Join-Path $PSScriptRoot 'standing-completion.json') @{Status='STANDING_ACTIVE';Target=$script:appId;PhaseId=$script:standingPlan.PhaseId;ServerSHA256=$script:jarHash;BaselineFingerprint=$script:baselineHash;EnabledFingerprint=$script:wantedHash;StartupFingerprint=$script:standingPlan.StartupFingerprint;ResidentReadinessVerified=$true;ParticipatingTenantCount=$script:admins.Count;CompletedUtc=[datetime]::UtcNow.ToString('o')}
 } {Set-PilotSqlControls $false} {Disable-PilotTenants} {Restore-PilotAppControls;if($script:offRestartExpected){Wait-PilotBoot $false}else{Assert-PilotOffHttp}} {
  $null=Invoke-PilotSql 'verify-off';Assert-PilotOffHttp;if((Get-SettingsFingerprint (Get-PilotSettings)) -cne $script:baselineHash){throw 'OFF_SETTINGS_DRIFT'}
 } {param($state)Save-StandingRecovery $state}
 $status=$result.Status;$failure=$result.FailureCode
 if($status -ceq 'FAILED_CONTAINED_OFF'){Write-DurableJson (Join-Path $PSScriptRoot 'normal-off-confirmed.marker') @{Status='OFF_CONFIRMED'}}
}catch{$failure=if($_.Exception.Message -cmatch '^[A-Z][A-Z0-9_]{5,100}$'){$_.Exception.Message}else{'STANDING_ACTIVATION_SAFE_FAILURE'}}
finally{
 foreach($admin in $admins){try{if($publicClient -and $admin.Token){$logout=Invoke-PilotHttp '/api/auth/logout' 'POST' $null $admin.Token;if($logout.Status -ne 200){$temporaryWebSessionsRevoked=$false}}}catch{$temporaryWebSessionsRevoked=$false};$admin.Token=$null}
 $ownerSql=$null;if($sqlPassword){$sqlPassword.Dispose()};$sqlPassword=$null;$token=$null;$baseline=$null;$wanted=$null
 if($client){$client.Dispose()};if($publicClient){$publicClient.Dispose()};foreach($held in $locks){$held.Dispose()};$Error.Clear()
 $report=@{Status=$status;FailureCode=$failure;LastPhase=$phase;Approved=$approved;Target=$appId;PhaseId=$standingPlan.PhaseId;ServerSHA256=$jarHash;ParticipatingTenantCount=$admins.Count;ResidentReadinessVerified=$residentVerified;SuccessKeepsServing=($status -ceq 'STANDING_ACTIVE');Flow=$result;TemporaryAdminWebSessionsRevoked=$temporaryWebSessionsRevoked;SqlDiagnostics=$sqlFailures.ToArray();NoBusinessEdits=$true;NoDeploymentOrPasswordChanges=$true;NoHermesOrModelChanges=$true;OwnerPasswordPersisted=$false;SetupWatchdogProcessId=$(if($watchdog){$watchdog.Id}else{$null});PostSuccessShutdownTimer=$false;CompletedUtc=[datetime]::UtcNow.ToString('o')}
 Write-DurableJson (Join-Path $PSScriptRoot 'report.json') $report
 Write-Host ('Standing activation: '+$status+'; safe code: '+$failure+'; report: '+(Join-Path $PSScriptRoot 'report.json'))
 Write-Host 'On STANDING_ACTIVE the service stays ON; next connect normal Hermes. Preserve recovery files. Do not retry if failure cleanup is unconfirmed.'
}

