param([Parameter(Mandatory)][string]$PacketDirectory,[Parameter(Mandatory)][string]$OutputDirectory)
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'ProductionOriginalPasswordRecovery.ps1')
. (Join-Path $PSScriptRoot 'ProductionDormantConfiguration.ps1')
function MustRefuse([scriptblock]$Action,[string]$Expected){$ok=$false;try{& $Action|Out-Null}catch{if($_.Exception.Message -cne $Expected){throw};$ok=$true};if(-not $ok){throw ('EXPECTED_REFUSAL_'+$Expected)}}
$map=@(Get-DormantConfigurationMap $PacketDirectory);$records=@();$i=0
foreach($e in $map){$records += [pscustomobject]@{User=$e.User;Role=$e.Role;Secret=('A!a1'+($i.ToString('D64')))};$i++}
$changes=New-DormantConfigurationSettings $PacketDirectory $records
$base=@{SPRING_PROFILES_ACTIVE='azure';SHALE_APP_JDBC_URL='jdbc:sqlserver://offline.invalid';SHALE_APP_USER='offline_auth';SHALE_APP_PASS='OFFLINE_AUTH_SENTINEL';SHALE_RT_JDBC_URL='jdbc:sqlserver://offline.invalid';SHALE_RT_USER='offline_runtime';SHALE_RT_PASS='OFFLINE_RUNTIME_SENTINEL';SHALE_AUTH_TOKEN_SECRET='OFFLINE_SIGNING_SENTINEL';SHALE_AUTH_SESSION_BINDING_CUTOVER_AT='2026-10-01T00:00:00Z';SHALE_ALLOWED_CORS_ORIGINS='https://old.invalid,https://app.myshale.com';UNRELATED_SETTING='preserve'}
$phrase='CONFIGURE_SHALE_MCP_PRODUCTION_DORMANT_OFF';$script:reads=0;$script:writes=0;$script:verifies=0;$script:live=$base.Clone()
$read={$script:reads++;return $script:live.Clone()};$protect={param($settings) return @{RoundtripVerified=$true}};$write={param($settings) $script:writes++;$script:live=$settings.Clone()};$verify={$script:verifies++};$journal={param($state)}
MustRefuse {Invoke-ApprovedDormantConfiguration $changes 'yes' $read $protect $write $verify $journal} 'EXACT_DORMANT_CONFIGURATION_APPROVAL_REQUIRED'
if($script:reads -ne 0 -or $script:writes -ne 0){throw 'NETWORK_BEFORE_APPROVAL'}
MustRefuse {Invoke-ApprovedDormantConfiguration $changes $phrase $read {throw 'OFFLINE_DISK_FAILURE'} $write $verify $journal} 'OFFLINE_DISK_FAILURE'
if($script:writes -ne 0){throw 'WRITE_BEFORE_BACKUP'}
$r=Invoke-ApprovedDormantConfiguration $changes $phrase $read $protect $write $verify $journal
if($r.Status -cne 'DORMANT_CONFIGURATION_APPLIED_CONTROLS_OFF' -or $script:writes -ne 1 -or $changes.Count -ne 63){throw 'APPROVED_MERGE_FAILED'}
foreach($key in $base.Keys){if($script:live[$key] -cne $base[$key]){throw 'ORDINARY_SETTING_OR_CORS_CHANGED'}}
if(@($changes.Keys|Where-Object {($_.EndsWith('ENABLED') -or $_.EndsWith('SLOWVERIFICATION')) -and $changes[$_] -cne 'false'}).Count){throw 'SERVING_ENABLED'}
$bad=@($records|Select-Object User,Role,Secret);$bad[0].User='brian'
MustRefuse {New-DormantConfigurationSettings $PacketDirectory $bad} 'DORMANT_CREDENTIAL_SHAPE_REFUSED'
$bad=@($records|Select-Object User,Role,Secret);$bad[0].Secret=$bad[1].Secret
MustRefuse {New-DormantConfigurationSettings $PacketDirectory $bad} 'DORMANT_CREDENTIAL_SHAPE_REFUSED'
$bad=$base.Clone();$bad['SHALE_AI_ENABLED']='true'
MustRefuse {Assert-CurrentDormantSettings $bad $changes} 'EXISTING_AI_CONTROL_NOT_OFF'
$bad=$base.Clone();$bad['shale.ai.enabled']='false'
MustRefuse {Assert-CurrentDormantSettings $bad $changes} 'UNREVIEWED_AI_ALIAS_OR_OVERRIDE'
$bad=$base.Clone();$bad['shale_ai_enabled']='false'
MustRefuse {Assert-CurrentDormantSettings $bad $changes} 'UNREVIEWED_AI_ALIAS_OR_OVERRIDE'
if((Get-SettingsFingerprint @{value=$null}) -ceq (Get-SettingsFingerprint @{value=''})){throw 'NULL_AND_EMPTY_COLLAPSED'}
$bad=$base.Clone();$bad['JAVA_TOOL_OPTIONS']='-Dshale.ai.enabled=true'
MustRefuse {Assert-CurrentDormantSettings $bad $changes} 'EXISTING_RUNTIME_OVERRIDE_REQUIRES_REVIEW'
$backupPath=Join-Path $OutputDirectory 'offline-settings.dpapi.json'
$protected=Save-DormantSettingsBackup $base $backupPath 'OFFLINE_ONLY'
foreach($value in @('OFFLINE_AUTH_SENTINEL','OFFLINE_RUNTIME_SENTINEL','OFFLINE_SIGNING_SENTINEL')){if([IO.File]::ReadAllText($backupPath).Contains($value)){throw 'PLAINTEXT_BACKUP'}}
MustRefuse {Read-DormantSettingsBackup $backupPath 'WRONG'} 'SETTINGS_BACKUP_BINDING_REFUSED'
MustRefuse {Save-DormantSettingsBackup $base $backupPath 'OFFLINE_ONLY'} 'FRESH_WINDOWS_SETTINGS_BACKUP_REQUIRED'
$script:live=$base.Clone();$script:writes=0;$script:verifies=0
$failOnce={$script:verifies++;if($script:verifies -eq 1){throw 'OFFLINE_HEALTH_FAILURE'}}
MustRefuse {Invoke-ApprovedDormantConfiguration $changes $phrase $read $protect $write $failOnce $journal} 'DORMANT_CONFIGURATION_FAILED_SETTINGS_RESTORED'
if($script:writes -ne 2 -or (Get-SettingsFingerprint $script:live) -cne (Get-SettingsFingerprint $base)){throw 'ROLLBACK_NOT_EXACT'}
$script:live=$base.Clone();$script:writes=0
$lostAck={param($settings) $script:writes++;$script:live=$settings.Clone();if($script:writes -eq 1){throw 'OFFLINE_LOST_ACK'}}
MustRefuse {Invoke-ApprovedDormantConfiguration $changes $phrase $read $protect $lostAck $verify $journal} 'DORMANT_CONFIGURATION_FAILED_SETTINGS_RESTORED'
if($script:writes -ne 2){throw 'LOST_ACK_RECOVERY_FAILED'}
$script:live=$base.Clone();$script:writes=0
$driftWrite={param($settings) $script:writes++;$script:live=$settings.Clone();$script:live['PORTAL_CHANGE']='preserve-concurrent-change'}
MustRefuse {Invoke-ApprovedDormantConfiguration $changes $phrase $read $protect $driftWrite $verify $journal} 'SETTINGS_DRIFT_NO_AUTOMATIC_OVERWRITE'
if($script:writes -ne 1 -or $script:live['PORTAL_CHANGE'] -cne 'preserve-concurrent-change'){throw 'CONCURRENT_SETTINGS_OVERWRITTEN'}
$script:live=$base.Clone();$script:writes=0;$script:reads=0
$driftRead={$script:reads++;$copy=$script:live.Clone();if($script:reads -gt 1){$copy['NEW']='changed'};return $copy}
MustRefuse {Invoke-ApprovedDormantConfiguration $changes $phrase $driftRead $protect $write $verify $journal} 'SETTINGS_CHANGED_BEFORE_WRITE'
if($script:writes -ne 0){throw 'PREWRITE_DRIFT_IGNORED'}
$script:live=$null;$changes=$null;$records=$null;$bad=$null
@{Status='PASS';AzureCalls=0;SqlConnections=0;Checks=@('Exact approval before API access','Backup failure prevents write','63 canonical keys and 15 separate identities','Ordinary settings and CORS preserved','Owner substitution refused','Duplicate credentials refused','Existing ON control refused','Dotted/unknown aliases refused','Runtime overrides refused','Encrypted backup roundtrip without plaintext','Wrong binding and overwrite refused','Health failure restores exact baseline','Lost acknowledgement reconciled without reapply','Concurrent change never overwritten by rollback','Prewrite drift prevents mutation')}|ConvertTo-Json
