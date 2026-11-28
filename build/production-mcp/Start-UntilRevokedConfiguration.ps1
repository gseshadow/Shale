#Requires -Version 7.5
param([switch]$Configure)
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
$root='C:\Eclipse\Workspace\shale-parent';Set-Location -LiteralPath $root
$pinned=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'pinned-files.json')|ConvertFrom-Json
foreach($p in $pinned){if((Get-FileHash -LiteralPath $p.Path).Hash -cne $p.SHA256){throw 'CONFIGURATION_INPUT_CHANGED'}}
. (Join-Path $root 'build/production-mcp/UntilRevokedIdentities.ps1')
. (Join-Path $root 'build/production-mcp/ProductionDormantConfiguration.ps1')
. (Join-Path $PSScriptRoot 'UntilRevokedConfiguration.ps1')
. (Join-Path $PSScriptRoot 'UntilRevokedStartupProjection.ps1')
. (Join-Path $PSScriptRoot 'PrivateAzureTransport.ps1')
. (Join-Path $PSScriptRoot 'HermesProcess.ps1')
$plan=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'configuration-plan.json')|ConvertFrom-Json
$identityPlan=Get-UntilRevokedIdentityPlan $plan.IdentityPacket $plan.IdentityManifestSHA256
$identityReport=Get-Content -Raw -LiteralPath (Join-Path $plan.IdentityPacket 'operator-report.json')|ConvertFrom-Json
if($identityReport.Status -cne 'UNTIL_REVOKED_IDENTITIES_PROVISIONED_CONTROLS_OFF' -or $identityReport.NativeIdentitiesVerified -ne 7 -or -not $identityReport.Approved -or -not $identityReport.ControlsOffVerified -or -not $identityReport.ProtectedStore.RoundtripVerified -or $identityReport.ManifestSHA256 -cne $plan.IdentityManifestSHA256 -or -not $identityReport.ExistingSecurityMetadataUnchanged -or (Get-FileHash -LiteralPath $plan.ProtectedCredentials).Hash -cne $identityReport.ProtectedStore.CipherSHA256){throw 'VERIFIED_SEVEN_CREDENTIALS_REQUIRED'}
$website=Get-Content -Raw -LiteralPath $plan.WebsiteReport|ConvertFrom-Json
if($website.Status -cne 'BROWSER_PUBLISHED_VERIFIED_MCP_OFF' -or -not $website.Approved -or $website.PublishZipSHA256 -cne $plan.WebsiteZipSHA256){throw 'PUBLISHED_WEBSITE_REQUIRED'}
$reconciled=Get-Content -Raw -LiteralPath $plan.ServerReconciliation|ConvertFrom-Json
if($reconciled.Status -cne 'DEPLOYMENT_RECONCILED_HEALTHY_CONTROLS_OFF' -or $reconciled.Selected -cne 'CANDIDATE' -or $reconciled.CandidateSHA256 -cne $plan.ServerSHA256 -or $reconciled.StartupFingerprint -cne $plan.StartupSHA256 -or $reconciled.SettingsFingerprint -cne $plan.BaselineSettingsSHA256){throw 'EXACT_DEPLOYED_OFF_SERVER_REQUIRED'}
$smoke=Get-Content -Raw -LiteralPath $plan.OrdinarySmokeReport|ConvertFrom-Json
if($smoke.Status -cne 'USER_CONFIRMED_NORMAL_SIGN_IN_AND_OPEN_CASE' -or $smoke.ServerSHA256 -cne $plan.ServerSHA256){throw 'NORMAL_SHALE_SMOKE_REQUIRED'}
if(-not $Configure){Write-Output 'REVIEW ONLY: exact configuration inputs validated. No credentials decrypted, Azure/SQL calls, settings or restart.';exit}
foreach($name in @('report.json','journal.json','original-appsettings.dpapi.json')){if(Test-Path -LiteralPath (Join-Path $PSScriptRoot $name)){throw 'PRESERVED_CONFIGURATION_NO_RETRY'}}
$appId='/subscriptions/cd334e90-1e97-4b68-b4e3-80bf7b438546/resourceGroups/Shale/providers/Microsoft.Web/sites/shale-api';$arm='https://management.azure.com'+$appId
$scm='https://shale-api-hsd6hrcya0g4amhv.scm.southcentralus-01.azurewebsites.net';$origin='https://api.myshale.com'
$client=$null;$publicClient=$null;$token=$null;$records=$null;$changes=$null;$outcome=$null;$backup=$null;$current=$null;$live=$null;$snapshot=$null;$beforeHash=$null;$wantedHash=$null;$offsets=@{};$lastProjection=$null
$status='FAILED';$failure='UNTIL_REVOKED_CONFIGURATION_FAILED';$phase='approval';$approved=$false;$writeCount=0;$requestAttempted=$false;$locks=[Collections.Generic.List[IDisposable]]::new()
$backupPath=Join-Path $PSScriptRoot 'original-appsettings.dpapi.json';$binding='ShaleUntilRevokedConfigurationV1|'+$appId+'|'+(Split-Path $PSScriptRoot -Leaf)
$legacyMap=@(Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'selected-map.json')|ConvertFrom-Json);$proposal=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'dormant-proposal.json')|ConvertFrom-Json -AsHashtable
function Event([string]$State){@{State=$State;Approved=$script:approved;SettingsWriteRequests=$script:writeCount;Target=$script:appId;Utc=[datetime]::UtcNow.ToString('o')}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $PSScriptRoot 'journal.json')}
function Assert-Resource {
 $resource=Invoke-PrivateConfigurationApi 'GET' ($script:arm+'?api-version=2024-11-01')
 if($resource['id'] -ine $script:appId -or $resource['properties']['state'] -cne 'Running' -or -not $resource['properties']['httpsOnly'] -or $resource['properties']['clientAffinityEnabled'] -cne $false){throw 'FIXED_RUNNING_COOKIE_FREE_API_REQUIRED'}
 $web=(Invoke-PrivateConfigurationApi 'GET' ($script:arm+'/config/web?api-version=2024-11-01'))['properties']
 if($web['numberOfWorkers'] -ne 1 -or $web['linuxFxVersion'] -cne 'JAVA|21-java21' -or [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes([string]$web['appCommandLine']))) -cne $script:plan.StartupSHA256){throw 'REVIEWED_SINGLE_WORKER_STARTUP_REQUIRED'}
 $code="import hashlib,pathlib; print(hashlib.sha256(pathlib.Path('/home/site/wwwroot/"+$script:plan.ServerFile+"').read_bytes()).hexdigest().upper())"
 $hash=(Invoke-RememberedScm ('python3 -c "'+$code+'"')).Trim()
 if($hash -cne $script:plan.ServerSHA256){throw 'DEPLOYED_SERVER_HASH_DRIFT'}
}
function Read-Settings {Assert-Resource;return (Invoke-PrivateConfigurationApi 'POST' ($script:arm+'/config/appsettings/list?api-version=2024-11-01'))['properties']}
function Assert-OffHttp {
 foreach($path in @('/api/health','/api/health/db','/mcp','/.well-known/oauth-authorization-server/oauth/mcp','/.well-known/oauth-protected-resource/mcp')){
  $r=$null;try{$r=$script:publicClient.GetAsync($script:origin+$path).GetAwaiter().GetResult();$expected=if($path.StartsWith('/api/health')){200}else{404};if([int]$r.StatusCode -ne $expected){throw 'HEALTH_OR_OFF_ROUTE_NOT_CONFIRMED'}}finally{if($r){$r.Dispose()}}
 }
}
function Confirm-FreshOffBoot {
 $script:phase='fresh-startup-health-off';$watch=[Diagnostics.Stopwatch]::StartNew()
 while($watch.Elapsed.TotalSeconds -lt 900){
  try{
   $projection=Get-WorkerProjection $script:plan.ServerFile
   if($projection['Fatal'] -gt 0){throw 'REVIEWED_SERVER_STARTUP_FAILED'}
   if($projection['BoundLaunch'] -gt 0 -and $projection['Started'] -gt 0 -and $projection['Off'] -gt 0){Assert-OffHttp;Assert-Resource;$script:lastProjection=@{Started=$projection['Started'];Off=$projection['Off'];BoundLaunch=$projection['BoundLaunch']};return}
  }catch{if($_.Exception.Message -ceq 'REVIEWED_SERVER_STARTUP_FAILED'){throw}}
  Write-Host ('Waiting for fresh production startup and OFF evidence; '+[int]$watch.Elapsed.TotalSeconds+' seconds');Start-Sleep -Seconds 10
 }
 throw 'FRESH_STARTUP_OR_OFF_TIMEOUT'
}
try {
 Write-Host 'PRODUCTION DORMANT CONFIGURATION ONLY: shale-api / Shale. MCP serving controls stay OFF.'
 Write-Host 'Selects UNTIL_REVOKED_V1; replaces seven isolated case/OAuth/approval consumers. Exactly 22 setting entries are allowed.'
 Write-Host 'Uses the seven already-provisioned Windows-encrypted service credentials. No owner password or service-password entry needed.'
 Write-Host 'Preserves ordinary auth/runtime, signing secret, session cutover, CORS, other consumers and every serving flag.'
 Write-Host 'Settings changes briefly restart the normal API. No SQL changes, JAR upload, frontend publication, tenant enablement, Hermes launch or MCP activation.'
 Write-Host 'Approval includes private settings readback, decrypting only the seven-account bundle, verified encrypted settings rollback, fresh startup/OFF checks and guarded restoration if there is no concurrent drift.'
 Write-Host ('Reviewed configuration plan SHA256: '+(Get-FileHash -LiteralPath (Join-Path $PSScriptRoot 'configuration-plan.json')).Hash)
 $clock=[Diagnostics.Stopwatch]::StartNew();$phrase=Read-Host 'Type CONFIGURE_SHALE_MCP_UNTIL_REVOKED_PRODUCTION_OFF to approve ONLY this dormant settings phase, brief API restart and guarded settings restoration'
 Assert-UntilRevokedConfigurationApproval $phrase;if($clock.Elapsed.TotalMinutes -gt 15){throw 'APPROVAL_WINDOW_EXPIRED'};$approved=$true
 foreach($p in $pinned){if((Get-FileHash -LiteralPath $p.Path).Hash -cne $p.SHA256){throw 'CONFIGURATION_INPUT_CHANGED'}}
 foreach($name in @('production-mcp-installation.lock','production-mcp-inventory.lock')){$locks.Add([IO.File]::Open((Join-Path $root ('work/'+$name)),'OpenOrCreate','ReadWrite','None'))}
 $phase='private-azure-session';$token=Invoke-HermesAzureRaw -Arguments @('account','get-access-token','--resource','https://management.azure.com/','--subscription','cd334e90-1e97-4b68-b4e3-80bf7b438546','--query','accessToken','--output','tsv')
 if([string]::IsNullOrWhiteSpace($token)){throw 'EXISTING_AZURE_SIGNIN_REQUIRED'}
 $handler=[Net.Http.HttpClientHandler]::new();$handler.UseCookies=$false;$handler.AllowAutoRedirect=$false;$client=[Net.Http.HttpClient]::new($handler);$client.Timeout=[TimeSpan]::FromSeconds(180);$client.DefaultRequestHeaders.Authorization=[Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer',$token.Trim());$token=$null
 $ph=[Net.Http.HttpClientHandler]::new();$ph.UseCookies=$false;$ph.AllowAutoRedirect=$false;$publicClient=[Net.Http.HttpClient]::new($ph);$publicClient.Timeout=[TimeSpan]::FromSeconds(30)
 $phase='private-settings-preflight';$current=Read-Settings
 Assert-UntilRevokedConfigurationBaseline $current $legacyMap $proposal
 if((Get-SettingsFingerprint $current) -cne $plan.BaselineSettingsSHA256){throw 'REVIEWED_BASELINE_SETTINGS_DRIFT'}
 Assert-OffHttp;$current=$null
 $phase='protected-seven-consumer-load';$records=@(Read-UntilRevokedIdentitySecrets $identityPlan $plan.ProtectedCredentials);$changes=New-UntilRevokedConfigurationChanges $records;$records=$null
 $outcome=Invoke-ApprovedUntilRevokedConfiguration $legacyMap $proposal $changes $phrase {Read-Settings} {
  param($settings)
  $script:backup=Save-DormantSettingsBackup $settings $script:backupPath $script:binding
  Event 'ORIGINAL_SETTINGS_ENCRYPTED_AND_VERIFIED';return $script:backup
 } {
  param($settings)
  $script:phase='write-exact-dormant-settings';Assert-Resource
  $script:offsets=(Get-WorkerProjection $script:plan.ServerFile -CaptureOnly)['Offsets']
  $script:requestAttempted=$true;$script:writeCount++;Event 'AZURE_SETTINGS_REQUEST_ATTEMPTING'
  $null=Invoke-PrivateConfigurationApi 'PUT' ($script:arm+'/config/appsettings?api-version=2024-11-01') @{properties=$settings}
 } {Confirm-FreshOffBoot} {param($state)Event $state}
 $status=$outcome.Status;$failure=$null
}catch{
 if($_.Exception.Message -cmatch '^[A-Z][A-Z0-9_]{5,100}$'){$failure=$_.Exception.Message}
}finally{
 if($client){$client.Dispose()};if($publicClient){$publicClient.Dispose()};foreach($held in $locks){$held.Dispose()}
 $client=$null;$publicClient=$null;$token=$null;$records=$null;$changes=$null;$current=$null;$live=$null;$snapshot=$null;$Error.Clear()
 @{Status=$status;FailureCode=$failure;LastPhase=$phase;Approved=$approved;SettingsWriteAttempted=$requestAttempted;SettingsWriteRequests=$writeCount;Target=$appId;Contract='UNTIL_REVOKED_V1';AllowedSettingEntries=22;VerifiedSevenCredentialReport=(Join-Path $plan.IdentityPacket 'operator-report.json');StartupBackup=$backup;StartupBackupPath=$(if(Test-Path -LiteralPath $backupPath){$backupPath}else{$null});FreshStartupProjection=$lastProjection;NoSqlChanges=$true;NoCredentialRotation=$true;NoServerDeployment=$true;NoFrontendPublication=$true;NoMcpActivation=$true;OrdinarySmoke='NOT_RUN';CompletedUtc=[datetime]::UtcNow.ToString('o')}|ConvertTo-Json -Depth 5|Set-Content -LiteralPath (Join-Path $PSScriptRoot 'report.json')
 Write-Host ('Until-revoked dormant configuration: '+$status+'; safe code: '+$failure+'; report: '+(Join-Path $PSScriptRoot 'report.json'))
 Write-Host 'Keep encrypted credentials and settings backup. No automatic retry, deployment, tenant enablement or activation.'
}
