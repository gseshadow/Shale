# OFF-only recovery for the recorded standing phase; no input owner/tenant IDs.
#Requires -Version 7.5
param([switch]$RecoverOff)
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
$root='C:\Eclipse\Workspace\shale-parent';Set-Location -LiteralPath $root
foreach($pin in @(Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'pinned-files.json')|ConvertFrom-Json)){if((Get-FileHash -LiteralPath $pin.Path).Hash -cne $pin.SHA256){throw 'STANDING_RECOVERY_INPUT_CHANGED'}}
. (Join-Path $PSScriptRoot 'ProductionStanding.ps1')
. (Join-Path $PSScriptRoot 'ProductionStandingAdapters.ps1')
. (Join-Path $PSScriptRoot 'PrivateAzureTransport.ps1')
. (Join-Path $PSScriptRoot 'HermesProcess.ps1')
. (Join-Path $root 'build/production-mcp/ProductionDormantConfiguration.ps1')
. (Join-Path $root 'build/production-mcp/RememberedSchema.ps1')
if(-not $RecoverOff){Write-Output 'REVIEW ONLY: OFF recovery definitions validated. No private credentials, Azure/SQL or mutations.';exit}
$appId='/subscriptions/cd334e90-1e97-4b68-b4e3-80bf7b438546/resourceGroups/Shale/providers/Microsoft.Web/sites/shale-api';$arm='https://management.azure.com'+$appId;$scm='https://shale-api-hsd6hrcya0g4amhv.scm.southcentralus-01.azurewebsites.net';$origin='https://api.myshale.com'
$plan=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'standing-plan.json')|ConvertFrom-Json;$jarHash=$plan.ServerSHA256;$startup=$null
$client=$null;$publicClient=$null;$token=$null;$ownerSql=$null;$sqlPassword=$null;$baseline=$null;$wanted=$null;$productBefore=$null;$productAfter=$null;$sqlAttempted=$true;$appAttempted=$true;$offRestartExpected=$false;$offOffsets=@{};$lastBootDiagnostic=$null;$sqlFailures=[Collections.Generic.List[object]]::new();$admins=[Collections.Generic.List[object]]::new();$flags=@{SqlOff=$false;AppOff=$false;TenantsOff=$false;OffVerified=$false};$status='OFF_RECOVERY_NOT_CONFIRMED';$approved=$false;$failure=$null;$locks=[Collections.Generic.List[IDisposable]]::new()
$reportPath=Join-Path $PSScriptRoot ('off-recovery-'+[guid]::NewGuid().ToString('N')+'.json')
# SQL's existing policy routines revalidate the recorded actor's CURRENT admin status.
# No expired temporary web bearer is needed for owner-approved OFF-only recovery.
function Assert-PilotAdmin($Admin){if($Admin.Tenant -le 0 -or $Admin.User -le 0){throw 'RECORDED_ADMIN_REQUIRED'}}
try{
 $journal=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'journal.json')|ConvertFrom-Json
 if(($journal.LatestRecovery -isnot [int] -and $journal.LatestRecovery -isnot [long]) -or $journal.LatestRecovery -lt 1 -or $journal.LatestRecovery -gt 1000){throw 'RECORDED_CONTROL_RECOVERY_REQUIRED'}
 Write-Host 'PRODUCTION OFF RECOVERY ONLY: disables the recorded standing setup. No activation, deployment, password changes or Case business edits.'
 Write-Host 'SQL controls use the recorded post-enable row version; recorded tenant policies use their recorded versions and original admin actors. Unknown/concurrent drift is not overwritten.'
 Write-Host 'Application settings restore only the exact recorded ON -> OFF snapshot; normal Shale remains running and may briefly restart. Unknown results require reconciliation.'
 $clock=[Diagnostics.Stopwatch]::StartNew();$answer=Read-Host 'Type DISABLE_SHALE_MCP_STANDING_PRODUCTION to approve ONLY this recorded global/tenant/application OFF recovery'
 if($answer -cne 'DISABLE_SHALE_MCP_STANDING_PRODUCTION' -or $clock.Elapsed.TotalMinutes -gt 15){throw 'EXACT_FRESH_OFF_APPROVAL_REQUIRED'};$approved=$true
 foreach($name in @('production-mcp-installation.lock','production-mcp-inventory.lock')){$locks.Add([IO.File]::Open((Join-Path $root ('work/'+$name)),'OpenOrCreate','ReadWrite','None'))}
 $token=Invoke-HermesAzureRaw -Arguments @('account','get-access-token','--resource','https://management.azure.com/','--subscription','cd334e90-1e97-4b68-b4e3-80bf7b438546','--query','accessToken','--output','tsv')
 if([string]::IsNullOrWhiteSpace($token)){throw 'EXISTING_AZURE_SIGNIN_REQUIRED'}
 $h=[Net.Http.HttpClientHandler]::new();$h.AllowAutoRedirect=$false;$h.UseCookies=$false;$client=[Net.Http.HttpClient]::new($h);$client.Timeout=[TimeSpan]::FromSeconds(180);$client.DefaultRequestHeaders.Authorization=[Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer',$token.Trim());$token=$null
 $ph=[Net.Http.HttpClientHandler]::new();$ph.AllowAutoRedirect=$false;$ph.UseCookies=$false;$publicClient=[Net.Http.HttpClient]::new($ph);$publicClient.Timeout=[TimeSpan]::FromSeconds(30)
 Assert-PilotResource
 $snapshot=Read-DormantSettingsBackup (Join-Path $PSScriptRoot ('control-recovery-'+$journal.LatestRecovery+'.dpapi.json')) ('ShaleStandingControlV1|'+$appId+'|'+$plan.PhaseId)
 foreach($actor in @($snapshot.Actors|ConvertFrom-Json)){
  $admin=@{Tenant=[int]$actor.Tenant;User=[int]$actor.User;Attempted=[bool]$actor.Attempted;Before=$null;After=$null}
  if($actor.Before){$admin.Before=[Convert]::FromBase64String($actor.Before)};if($actor.After){$admin.After=[Convert]::FromBase64String($actor.After)};$admins.Add($admin)
 }
 if($admins.Count -lt 1 -or $admins.Count -gt 5 -or @($admins.Tenant|Select-Object -Unique).Count -ne $admins.Count){throw 'RECORDED_ACTOR_SET_REQUIRED'}
 if($snapshot.ProductAfter){$productAfter=[Convert]::FromBase64String($snapshot.ProductAfter)}
 $binding='ShaleStandingSettingsV1|'+$appId+'|'+$plan.PhaseId;$baseline=Read-DormantSettingsBackup (Join-Path $PSScriptRoot 'app-settings-before.dpapi.json') $binding;$baselineHash=Get-SettingsFingerprint $baseline;$wanted=New-ProductionStandingSettings $baseline;$wantedHash=Get-SettingsFingerprint $wanted
 $sqlPassword=Read-Host 'Existing PRODUCTION Shale owner brian; recorded OFF recovery ONLY; memory only' -AsSecureString;$ownerSql=New-RememberedOwnerCredential $sqlPassword
 try{$null=Invoke-PilotSql 'verify-controls-off';$flags.SqlOff=$true}catch{try{Set-PilotSqlControls $false;$null=Invoke-PilotSql 'verify-controls-off';$flags.SqlOff=$true}catch{}}
 try{Restore-PilotAppControls;if($offRestartExpected){Wait-PilotBoot $false}else{Assert-PilotOffHttp};$flags.AppOff=$true}catch{}
 try{Disable-PilotTenants;$flags.TenantsOff=$true}catch{}
 try{$null=Invoke-PilotSql 'verify-off';Assert-PilotOffHttp;if((Get-SettingsFingerprint (Get-PilotSettings)) -cne $baselineHash){throw 'RECORDED_OFF_SETTINGS_REQUIRED'};$flags.OffVerified=$true}catch{}
 if(@($flags.Values|Where-Object {$_ -ne $true}).Count -eq 0){$status='ALL_RECORDED_STANDING_CONTROLS_OFF';[IO.File]::WriteAllText((Join-Path $PSScriptRoot 'normal-off-confirmed.marker'),'OFF verified')}
}catch{$failure=if($_.Exception.Message -cmatch '^[A-Z][A-Z0-9_]{5,100}$'){$_.Exception.Message}else{'OFF_RECOVERY_RECONCILIATION_REQUIRED'}}
finally{
 $ownerSql=$null;if($sqlPassword){$sqlPassword.Dispose()};$sqlPassword=$null;$token=$null;$snapshot=$null;$baseline=$null;$wanted=$null;if($client){$client.Dispose()};if($publicClient){$publicClient.Dispose()};foreach($held in $locks){$held.Dispose()};$Error.Clear()
 @{Status=$status;FailureCode=$failure;Approved=$approved;Target=$appId;Cleanup=$flags;SqlDiagnostics=$sqlFailures.ToArray();OwnerPasswordPersisted=$false;NoActivation=$true;NoApiStop=$true;NoBusinessEdits=$true;CompletedUtc=[datetime]::UtcNow.ToString('o')}|ConvertTo-Json -Depth 5|Set-Content -LiteralPath $reportPath
 Write-Host ('Standing OFF recovery: '+$status+'; report: '+$reportPath)
 Write-Host 'Do not retry or overwrite unknown state. Preserve all recovery files; reconcile any unconfirmed result.'
}

