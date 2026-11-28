param()
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'ProductionDormantServer.ps1')
function MustRefuse([scriptblock]$Action,[string]$Code){$ok=$false;try{& $Action|Out-Null}catch{if($_.Exception.Message -cne $Code){throw};$ok=$true};if(-not $ok){throw ('REFUSAL_MISSING_'+$Code)}}
$plan=@{FileName='shale-mcp-dormant-'+('a'*32)+'.jar';OriginalHash=('A'*64);CandidateHash=('B'*64)}
$original='java -Xmx512m -jar /home/site/wwwroot/shale-server.jar --spring.profiles.active=azure'
$script:state=@{Startup=$original;SettingsFingerprint='OFFLINE_SETTINGS_HASH';OriginalHash=$plan.OriginalHash;CandidateHash=$null;Workers=1}
$script:events=@();$script:reads=0;$script:uploads=0;$script:switches=0;$script:restarts=0;$script:verifies=0
$read={$script:reads++;return [pscustomobject]$script:state.Clone()}
$protect={param($baseline) return @{RoundtripVerified=$true}}
$upload={$script:uploads++;$script:state.CandidateHash=$plan.CandidateHash}
$switch={param($expected,$wanted) if($script:state.Startup -cne $expected){throw 'OFFLINE_POINTER_DRIFT'};$script:switches++;$script:state.Startup=$wanted}
$restart={$script:restarts++};$verify={param($file) $script:verifies++};$journal={param($s) $script:events += $s}
$phrase='DEPLOY_SHALE_MCP_PRODUCTION_SERVER_OFF'
MustRefuse {Invoke-ApprovedDormantServerDeployment $plan 'yes' $read $protect $upload $switch $restart $verify $journal} 'EXACT_DORMANT_SERVER_APPROVAL_REQUIRED'
if($script:reads -ne 0 -or $script:uploads -ne 0){throw 'NETWORK_BEFORE_APPROVAL'}
MustRefuse {Get-DormantServerCommand $original '../other.jar'} 'SERVER_STARTUP_SCOPE_REFUSED'
MustRefuse {Get-DormantServerCommand ($original+' -Dshale.ai.enabled=true') $plan.FileName} 'SERVER_STARTUP_SCOPE_REFUSED'
MustRefuse {Invoke-ApprovedDormantServerDeployment $plan $phrase $read {throw 'OFFLINE_BACKUP_FAILURE'} $upload $switch $restart $verify $journal} 'OFFLINE_BACKUP_FAILURE'
if($script:uploads -ne 0){throw 'UPLOAD_BEFORE_RECOVERY_COPY'}
$script:state.Workers=2
MustRefuse {Invoke-ApprovedDormantServerDeployment $plan $phrase $read $protect $upload $switch $restart $verify $journal} 'SERVER_BASELINE_DRIFT_OR_STAGED_FILE_EXISTS'
$script:state.Workers=1
$r=Invoke-ApprovedDormantServerDeployment $plan $phrase $read $protect $upload $switch $restart $verify $journal
if($r.Status -cne 'SERVER_DEPLOYED_HEALTHY_CONTROLS_OFF' -or $script:switches -ne 1 -or $script:restarts -ne 1 -or $script:state.Startup -cne $original.Replace('/home/site/wwwroot/shale-server.jar','/home/site/wwwroot/'+$plan.FileName) -or $script:state.OriginalHash -cne $plan.OriginalHash){throw 'APPROVED_SERVER_ORDER_OR_PRESERVATION_FAILED'}
function Reset-Fake {$script:state.Startup=$original;$script:state.CandidateHash=$null;$script:state.SettingsFingerprint='OFFLINE_SETTINGS_HASH';$script:switches=0;$script:verifies=0;$script:restarts=0}
Reset-Fake
$badUpload={$script:state.CandidateHash=('C'*64)}
MustRefuse {Invoke-ApprovedDormantServerDeployment $plan $phrase $read $protect $badUpload $switch $restart $verify $journal} 'STAGED_SERVER_OR_BASELINE_DRIFT'
if($script:switches -ne 0){throw 'BAD_UPLOAD_PROMOTED'}
Reset-Fake
$failVerify={param($f) $script:verifies++;if($f -cne 'shale-server.jar'){throw 'OFFLINE_STARTUP_FAILED'}}
MustRefuse {Invoke-ApprovedDormantServerDeployment $plan $phrase $read $protect $upload $switch $restart $failVerify $journal} 'SERVER_DEPLOYMENT_FAILED_ORIGINAL_RESTORED'
if($script:switches -ne 2 -or $script:state.Startup -cne $original -or $script:restarts -ne 2){throw 'ORIGINAL_POINTER_NOT_RESTORED'}
Reset-Fake
$lostAck={param($expected,$wanted) & $script:switch $expected $wanted;if($script:switches -eq 1){throw 'OFFLINE_SWITCH_ACK_LOST'}}
MustRefuse {Invoke-ApprovedDormantServerDeployment $plan $phrase $read $protect $upload $lostAck $restart $verify $journal} 'SERVER_DEPLOYMENT_FAILED_ORIGINAL_RESTORED'
if($script:switches -ne 2){throw 'LOST_ACK_SWITCH_RETRIED'}
Reset-Fake
$driftVerify={param($f) $script:state.SettingsFingerprint='EXTERNAL_CHANGE';throw 'OFFLINE_EXTERNAL_DRIFT'}
MustRefuse {Invoke-ApprovedDormantServerDeployment $plan $phrase $read $protect $upload $switch $restart $driftVerify $journal} 'SERVER_DRIFT_RECONCILE_NO_AUTOMATIC_ROLLBACK'
if($script:switches -ne 1){throw 'CONCURRENT_SETTINGS_OVERWRITTEN'}
Reset-Fake
$otherStartup={param($f) $script:state.Startup='external command';throw 'OFFLINE_OTHER_STARTUP'}
MustRefuse {Invoke-ApprovedDormantServerDeployment $plan $phrase $read $protect $upload $switch $restart $otherStartup $journal} 'SERVER_STARTUP_DRIFT_NO_AUTOMATIC_OVERWRITE'
if($script:switches -ne 1 -or $script:state.Startup -cne 'external command'){throw 'EXTERNAL_STARTUP_OVERWRITTEN'}
@{Status='PASS';AzureCalls=0;SqlConnections=0;Checks=@('No callback before exact approval','Fixed filename and startup scope','AI overrides refused','Verified recovery before upload','Single-worker baseline required','Exact path-only switch preserves arguments/settings/original JAR','Bad staged hash prevents switch','Startup failure restores original pointer','Lost ACK reconciled without deployment retry','Concurrent settings prevent automatic overwrite','External startup pointer preserved')}|ConvertTo-Json
