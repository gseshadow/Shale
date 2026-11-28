# Offline only: recording callbacks and synthetic settings. No Azure, SQL or real credentials.
param([Parameter(Mandatory)][string]$Packet)
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'ProductionDormantConfiguration.ps1')
. (Join-Path $PSScriptRoot 'UntilRevokedConfiguration.ps1')
function MustRefuse([scriptblock]$Action,[string]$Expected){try{& $Action|Out-Null}catch{if($_.Exception.Message -ceq $Expected){return};throw};throw ('REFUSAL_MISSING_'+$Expected)}
$map=@(Get-Content -Raw -LiteralPath (Join-Path $Packet 'selected-map.json')|ConvertFrom-Json)
$proposal=Get-Content -Raw -LiteralPath (Join-Path $Packet 'dormant-proposal.json')|ConvertFrom-Json -AsHashtable
$base=@{SPRING_PROFILES_ACTIVE='azure';SHALE_APP_JDBC_URL='jdbc:sqlserver://offline.invalid';SHALE_APP_USER='offline_auth';SHALE_APP_PASS='OFFLINE_AUTH_SENTINEL';SHALE_RT_JDBC_URL='jdbc:sqlserver://offline.invalid';SHALE_RT_USER='offline_runtime';SHALE_RT_PASS='OFFLINE_RUNTIME_SENTINEL';SHALE_AUTH_TOKEN_SECRET='OFFLINE_SIGNING_SENTINEL';SHALE_AUTH_SESSION_BINDING_CUTOVER_AT='2026-10-01T00:00:00Z';SHALE_ALLOWED_CORS_ORIGINS='https://app.myshale.com';UNRELATED_SETTING='preserve'}
foreach($key in $proposal.Keys){$base[$key]=$proposal[$key]};$i=1
foreach($m in $map){$base[$m.Prefix+'_JDBCURL']='jdbc:sqlserver://shale.database.windows.net;databaseName=Shale';$base[$m.Prefix+'_USERNAME']=$m.User;$base[$m.Prefix+'_PASSWORD']='A!a1'+($i.ToString('D64'));$i++}
$records=@();foreach($m in (Get-UntilRevokedConfigurationMap)){$records+=[pscustomobject]@{User=$m.User;Role=$m.Role;Secret=('A!a1'+($i.ToString('D64')))};$i++}
$changes=New-UntilRevokedConfigurationChanges $records
$phrase='CONFIGURE_SHALE_MCP_UNTIL_REVOKED_PRODUCTION_OFF'
$script:reads=0;$script:writes=0;$script:verifies=0;$script:live=$base.Clone()
$read={$script:reads++;return $script:live.Clone()};$protect={param($current)return @{RoundtripVerified=$true}};$write={param($current)$script:writes++;$script:live=$current.Clone()};$verify={$script:verifies++};$journal={param($state)}
MustRefuse {Invoke-ApprovedUntilRevokedConfiguration $map $proposal $changes 'yes' $read $protect $write $verify $journal} 'EXACT_UNTIL_REVOKED_CONFIGURATION_APPROVAL_REQUIRED'
if($reads -ne 0 -or $writes -ne 0){throw 'CALLBACK_BEFORE_APPROVAL'}
MustRefuse {Invoke-ApprovedUntilRevokedConfiguration $map $proposal $changes $phrase $read {throw 'SYNTHETIC_DISK_FAILURE'} $write $verify $journal} 'SYNTHETIC_DISK_FAILURE'
if($writes -ne 0){throw 'WRITE_BEFORE_RECOVERY'}
$outcome=Invoke-ApprovedUntilRevokedConfiguration $map $proposal $changes $phrase $read $protect $write $verify $journal
if($outcome.Status -cne 'UNTIL_REVOKED_CONFIGURATION_APPLIED_CONTROLS_OFF' -or $writes -ne 1 -or $changes.Count -ne 22){throw 'APPROVED_MERGE_FAILED'}
foreach($key in $base.Keys){if(-not $changes.ContainsKey($key) -and $live[$key] -cne $base[$key]){throw 'UNRELATED_SETTING_CHANGED'}}
foreach($key in $live.Keys){if($key -cmatch '^SHALE_AI_.*(?:ENABLED|SLOWVERIFICATION)$' -and $live[$key] -cne 'false'){throw 'SERVING_FLAG_ENABLED'}}
$bad=$changes.Clone();$bad['SHALE_AUTH_TOKEN_SECRET']='forbidden';MustRefuse {Assert-UntilRevokedConfigurationChanges $bad} 'TWENTY_TWO_FIXED_SETTING_ENTRIES_REQUIRED'
$badRecords=@($records|Select-Object User,Role,Secret);$badRecords[0].Secret=$badRecords[1].Secret;MustRefuse {New-UntilRevokedConfigurationChanges $badRecords} 'UNTIL_REVOKED_CREDENTIAL_SHAPE_REFUSED'
$bad=$base.Clone();$bad.SHALE_AI_ENABLED='true';MustRefuse {Assert-UntilRevokedConfigurationBaseline $bad $map $proposal} 'EXISTING_DORMANT_PROPOSAL_DRIFT'
$bad=$base.Clone();$bad['shale.ai.enabled']='false';MustRefuse {Assert-UntilRevokedConfigurationBaseline $bad $map $proposal} 'UNREVIEWED_AI_ALIAS_OR_OVERRIDE'
$bad=$base.Clone();$bad['JAVA_OPTS']='-Dfake=true';MustRefuse {Assert-UntilRevokedConfigurationBaseline $bad $map $proposal} 'EXISTING_RUNTIME_OVERRIDE_REQUIRES_REVIEW'
function Reset-Fake {$script:live=$base.Clone();$script:reads=0;$script:writes=0;$script:verifies=0}
Reset-Fake
$failVerify={$script:verifies++;if($script:verifies -eq 1){throw 'SYNTHETIC_HEALTH_FAILURE'}}
MustRefuse {Invoke-ApprovedUntilRevokedConfiguration $map $proposal $changes $phrase $read $protect $write $failVerify $journal} 'DORMANT_CONFIGURATION_FAILED_SETTINGS_RESTORED'
if($writes -ne 2 -or (Get-SettingsFingerprint $live) -cne (Get-SettingsFingerprint $base)){throw 'BASELINE_NOT_RESTORED'}
Reset-Fake
$lostAck={param($current)& $script:write $current;if($script:writes -eq 1){throw 'SYNTHETIC_ACK_LOST'}}
MustRefuse {Invoke-ApprovedUntilRevokedConfiguration $map $proposal $changes $phrase $read $protect $lostAck $verify $journal} 'DORMANT_CONFIGURATION_FAILED_SETTINGS_RESTORED'
if($writes -ne 2){throw 'LOST_ACK_RETRIED'}
Reset-Fake
$driftVerify={$script:live.UNRELATED_SETTING='external';throw 'SYNTHETIC_DRIFT'}
MustRefuse {Invoke-ApprovedUntilRevokedConfiguration $map $proposal $changes $phrase $read $protect $write $driftVerify $journal} 'SETTINGS_DRIFT_NO_AUTOMATIC_OVERWRITE'
if($writes -ne 1 -or $live.UNRELATED_SETTING -cne 'external'){throw 'EXTERNAL_CHANGE_OVERWRITTEN'}
Reset-Fake
$driftRead={$script:reads++;if($script:reads -eq 2){$script:live.UNRELATED_SETTING='external'};return $script:live.Clone()}
MustRefuse {Invoke-ApprovedUntilRevokedConfiguration $map $proposal $changes $phrase $driftRead $protect $write $verify $journal} 'SETTINGS_CHANGED_BEFORE_WRITE'
if($writes -ne 0){throw 'PREWRITE_DRIFT_NOT_STOPPED'}
$vault=Join-Path $Packet ('offline-test-settings-'+[guid]::NewGuid().ToString('N')+'.dpapi.json')
$saved=Save-DormantSettingsBackup $base $vault 'synthetic-settings-binding'
if(-not $saved.RoundtripVerified -or [IO.File]::ReadAllText($vault).Contains('OFFLINE_SIGNING_SENTINEL')){throw 'SETTINGS_NOT_PROTECTED'}
MustRefuse {Read-DormantSettingsBackup $vault 'wrong-binding'} 'SETTINGS_BACKUP_BINDING_REFUSED'
MustRefuse {Save-DormantSettingsBackup $base $vault 'synthetic-settings-binding'} 'FRESH_WINDOWS_SETTINGS_BACKUP_REQUIRED'
@{Status='PASS';AzureCalls=0;SqlConnections=0;Checks=@('No callbacks before exact approval','Seven independent fixed consumers and exact 22 setting keys','Verified recovery before write','Unrelated settings and all OFF flags preserved','Extra changes/duplicate secrets/ON flags/aliases/overrides rejected','Health failure restores exact original','Lost ACK reconciled without reapply','Concurrent drift prevents automatic overwrite','Prewrite drift stops write','Real DPAPI roundtrip/no plaintext/wrong binding/no overwrite')}|ConvertTo-Json
