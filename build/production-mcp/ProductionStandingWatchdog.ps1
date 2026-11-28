# Independent application containment. Never holds or uses the owner password.
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
. 'C:\Eclipse\Workspace\shale-parent\build\production-mcp\ProductionDormantConfiguration.ps1'
. (Join-Path $PSScriptRoot 'PrivateAzureTransport.ps1')
. (Join-Path $PSScriptRoot 'HermesProcess.ps1')
. (Join-Path $PSScriptRoot 'ProductionStanding.ps1')
$client=$null;$state='FAILED';$changed=$false
try{
 $plan=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'watchdog-plan.json') -Raw|ConvertFrom-Json -DateKind String
 if($plan.AppId -cne '/subscriptions/cd334e90-1e97-4b68-b4e3-80bf7b438546/resourceGroups/Shale/providers/Microsoft.Web/sites/shale-api'){throw 'FIXED_APP_REQUIRED'}
 $deadline=[datetimeoffset]::Parse($plan.DeadlineUtc).UtcDateTime
 function Test-ConfirmedStanding {
  if(-not (Test-Path -LiteralPath (Join-Path $PSScriptRoot 'standing-completion.json')) -or -not (Test-Path -LiteralPath (Join-Path $PSScriptRoot 'report.json'))){return $false}
  try{$receipt=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'standing-completion.json')|ConvertFrom-Json;$report=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'report.json')|ConvertFrom-Json;return Test-StandingCompletion $plan $receipt $report}catch{return $false}
 }
 while([datetime]::UtcNow -lt $deadline){
  if(Test-ConfirmedStanding){$state='STANDING_SUCCESS_WATCHDOG_EXITED_WITHOUT_CHANGES';return}
  if(Test-Path -LiteralPath (Join-Path $PSScriptRoot 'normal-off-confirmed.marker')){$state='NORMAL_CLEANUP_CONFIRMED';return}
  Start-Sleep -Seconds 15
 }
 if(Test-ConfirmedStanding){$state='STANDING_SUCCESS_WATCHDOG_EXITED_WITHOUT_CHANGES';return}
 if(Test-Path -LiteralPath (Join-Path $PSScriptRoot 'normal-off-confirmed.marker')){$state='NORMAL_CLEANUP_CONFIRMED';return}

 $token=Invoke-HermesAzureRaw -Arguments @('account','get-access-token','--resource','https://management.azure.com/','--subscription','cd334e90-1e97-4b68-b4e3-80bf7b438546','--query','accessToken','--output','tsv')
 if([string]::IsNullOrWhiteSpace($token)){throw 'AZURE_LOGIN_REQUIRED'}
 $h=[Net.Http.HttpClientHandler]::new();$h.AllowAutoRedirect=$false;$h.UseCookies=$false;$client=[Net.Http.HttpClient]::new($h);$client.Timeout=[TimeSpan]::FromSeconds(180);$client.DefaultRequestHeaders.Authorization=[Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer',$token.Trim());$token=$null
 $arm='https://management.azure.com'+$plan.AppId
 $settings=(Invoke-PrivateConfigurationApi 'POST' ($arm+'/config/appsettings/list?api-version=2024-11-01'))['properties'];$fingerprint=Get-SettingsFingerprint $settings
 if($fingerprint -ceq $plan.BaselineFingerprint){$state='APPLICATION_ALREADY_OFF';return}
 if($fingerprint -cne $plan.EnabledFingerprint){throw 'DRIFT_NO_AUTOMATIC_OVERWRITE'}
 $web=(Invoke-PrivateConfigurationApi 'GET' ($arm+'/config/web?api-version=2024-11-01'))['properties'];$startupHash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes([string]$web['appCommandLine'])))
 if($startupHash -cne $plan.StartupFingerprint){throw 'STARTUP_DRIFT_NO_AUTOMATIC_OVERWRITE'}
 if((Get-FileHash -LiteralPath $plan.BackupPath).Hash -cne $plan.BackupHash){throw 'BACKUP_HASH_CHANGED'}
 $baseline=Read-DormantSettingsBackup $plan.BackupPath $plan.BackupBinding
 if((Get-SettingsFingerprint $baseline) -cne $plan.BaselineFingerprint){throw 'BACKUP_FINGERPRINT_CHANGED'}
 $changed=$true;$null=Invoke-PrivateConfigurationApi 'PUT' ($arm+'/config/appsettings?api-version=2024-11-01') @{properties=$baseline}
 $actual=(Invoke-PrivateConfigurationApi 'POST' ($arm+'/config/appsettings/list?api-version=2024-11-01'))['properties']
 if((Get-SettingsFingerprint $actual) -cne $plan.BaselineFingerprint){throw 'WATCHDOG_OFF_READBACK_FAILED'}
 $state='APPLICATION_FLAGS_RESTORED_OFF_SQL_RECONCILIATION_REQUIRED'
}catch{$state='WATCHDOG_RECONCILIATION_REQUIRED'}finally{
 if($client){$client.Dispose()};$token=$null;$settings=$null;$baseline=$null;$actual=$null;$Error.Clear()
 @{Status=$state;SettingsWriteAttempted=$changed;NoSqlChanges=$true;SqlServingState='NOT_VERIFIED_BY_WATCHDOG_CHECK_PARENT_REPORT';NoApiStop=$true;SetupOnly=$true;SuccessDisarmsWatcher=$true;CompletedUtc=[datetime]::UtcNow.ToString('o')}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $PSScriptRoot 'watchdog-report.json') -Encoding utf8
}
