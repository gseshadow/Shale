# Executes actual setup watcher against local synthetic fixtures and mock transport only.
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'ProductionDormantConfiguration.ps1')
. (Join-Path $PSScriptRoot 'ProductionStanding.ps1')
$base=Join-Path $PSScriptRoot ('../../work/production-mcp-remembered-connection/watchdog-offline-'+[guid]::NewGuid().ToString('N'));[void][IO.Directory]::CreateDirectory($base)
$baseline=@{SHALE_AI_ENABLED='false';ORDINARY='SYNTHETIC_ONLY'};$wanted=$baseline.Clone();$wanted.SHALE_AI_ENABLED='true';$startup='java -jar /home/site/wwwroot/synthetic.jar';$startupHash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($startup)))
$states=[Collections.Generic.List[object]]::new()
foreach($case in @('success','missing','receipt-only','failed-report','settings-drift','startup-drift','backup-drift','already-off','off-marker')){
 $dir=Join-Path $base $case;[void][IO.Directory]::CreateDirectory($dir)
 foreach($file in @('ProductionStanding.ps1','ProductionStandingWatchdog.ps1')){Copy-Item -LiteralPath (Join-Path $PSScriptRoot $file) -Destination (Join-Path $dir $file)}
 Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'TestStandingAzureMock.ps1') -Destination (Join-Path $dir 'PrivateAzureTransport.ps1')
 Set-Content -LiteralPath (Join-Path $dir 'HermesProcess.ps1') -Value "function Invoke-HermesAzureRaw {param(`$Arguments)return 'SYNTHETIC_NOT_REAL_TOKEN'}" -Encoding utf8
 $vault=Join-Path $dir 'backup.dpapi.json';$backup=Save-DormantSettingsBackup $baseline $vault 'SYNTHETIC_BINDING'
 $plan=@{AppId='/subscriptions/cd334e90-1e97-4b68-b4e3-80bf7b438546/resourceGroups/Shale/providers/Microsoft.Web/sites/shale-api';PhaseId='SYNTHETIC_PHASE';ServerSHA256=('A'*64);DeadlineUtc=[datetime]::UtcNow.AddSeconds(-1).ToString('o');BaselineFingerprint=(Get-SettingsFingerprint $baseline);EnabledFingerprint=(Get-SettingsFingerprint $wanted);StartupFingerprint=$startupHash;BackupPath=$vault;BackupHash=$backup.CipherSHA256;BackupBinding='SYNTHETIC_BINDING'}
 $live=$wanted.Clone();if($case -ceq 'settings-drift'){$live.ORDINARY='EXTERNAL_CHANGE'};if($case -ceq 'already-off'){$live=$baseline.Clone()};if($case -ceq 'startup-drift'){$plan.StartupFingerprint='B'*64};if($case -ceq 'backup-drift'){$plan.BackupHash='C'*64}
 $live|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $dir 'live.json');$plan|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $dir 'watchdog-plan.json')
 $receipt=@{Status='STANDING_ACTIVE';Target=$plan.AppId;EnabledFingerprint=$plan.EnabledFingerprint;BaselineFingerprint=$plan.BaselineFingerprint;StartupFingerprint=$plan.StartupFingerprint;ServerSHA256=$plan.ServerSHA256;PhaseId=$plan.PhaseId}
 $report=@{Status='STANDING_ACTIVE';Target=$plan.AppId;SuccessKeepsServing=$true;ResidentReadinessVerified=$true;ParticipatingTenantCount=1;ServerSHA256=$plan.ServerSHA256;PhaseId=$plan.PhaseId}
 if($case -cin @('success','receipt-only','failed-report')){$receipt|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $dir 'standing-completion.json')}
 if($case -cin @('success','failed-report')){if($case -ceq 'failed-report'){$report.Status='FAILED_CONTAINED_OFF'};$report|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $dir 'report.json')}
 if($case -ceq 'off-marker'){Set-Content -LiteralPath (Join-Path $dir 'normal-off-confirmed.marker') -Value 'OFF confirmed'}
 & (Join-Path $dir 'ProductionStandingWatchdog.ps1')
 $result=Get-Content -Raw -LiteralPath (Join-Path $dir 'watchdog-report.json')|ConvertFrom-Json
 $wrote=Test-Path -LiteralPath (Join-Path $dir 'mock-put-called.marker');$read=Test-Path -LiteralPath (Join-Path $dir 'mock-read-called.marker')
 if($case -ceq 'success'){if($result.Status -cne 'STANDING_SUCCESS_WATCHDOG_EXITED_WITHOUT_CHANGES' -or $wrote -or $read){throw 'SUCCESS_WATCHER_CHANGED_OR_READ_AZURE'}}
 elseif($case -cin @('missing','receipt-only','failed-report')){if($result.Status -cne 'APPLICATION_FLAGS_RESTORED_OFF_SQL_RECONCILIATION_REQUIRED' -or -not $wrote){throw 'INCOMPLETE_SUCCESS_DID_NOT_CONTAIN'}}
 elseif($case -ceq 'already-off'){if($result.Status -cne 'APPLICATION_ALREADY_OFF' -or $wrote){throw 'ALREADY_OFF_MUTATED'}}
 elseif($case -ceq 'off-marker'){if($result.Status -cne 'NORMAL_CLEANUP_CONFIRMED' -or $wrote -or $read){throw 'CONFIRMED_OFF_MUTATED'}}
 else{if($result.Status -cne 'WATCHDOG_RECONCILIATION_REQUIRED' -or $wrote){throw 'WATCHER_OVERWROTE_DRIFT'}}
 $states.Add(@{Case=$case;Status=$result.Status;AzureCalls=0;SqlConnections=0})
}
@{Status='PASS';Cases=$states.ToArray();ExactWatchdogSourceExecuted=$true;TestDirectory=$base}|ConvertTo-Json -Depth 5
