# Definitions only. Import has no Azure, SQL, filesystem mutation or credential side effects.
Set-StrictMode -Version Latest
function Assert-DormantServerApproval([string]$Approval){if($Approval -cne 'DEPLOY_SHALE_MCP_PRODUCTION_SERVER_OFF'){throw 'EXACT_DORMANT_SERVER_APPROVAL_REQUIRED'}}
function Get-DormantServerCommand([string]$Original,[string]$FileName){
 if($FileName -cnotmatch '^shale-mcp-dormant-[a-f0-9]{32}\.jar$' -or [regex]::Matches($Original,'/home/site/wwwroot/shale-server\.jar').Count -ne 1 -or $Original -imatch 'shale[._-]ai|spring[._-]config|spring[._-]application[._-]json|profiles.active\s*=\s*(dev|local|test)'){throw 'SERVER_STARTUP_SCOPE_REFUSED'}
 return $Original.Replace('/home/site/wwwroot/shale-server.jar','/home/site/wwwroot/'+$FileName)
}
function Invoke-ApprovedDormantServerDeployment($Plan,[string]$Approval,[scriptblock]$Read,[scriptblock]$Protect,[scriptblock]$Upload,[scriptblock]$Switch,[scriptblock]$Restart,[scriptblock]$Verify,[scriptblock]$Journal){
 Assert-DormantServerApproval $Approval
 if($Plan.OriginalHash -cnotmatch '^[A-F0-9]{64}$' -or $Plan.CandidateHash -cnotmatch '^[A-F0-9]{64}$' -or $Plan.OriginalHash -ceq $Plan.CandidateHash){throw 'SERVER_ARTIFACT_PLAN_REFUSED'}
 $baseline=& $Read
 $wanted=Get-DormantServerCommand $baseline.Startup $Plan.FileName
 if($baseline.OriginalHash -cne $Plan.OriginalHash -or $baseline.Workers -ne 1 -or $null -ne $baseline.CandidateHash){throw 'SERVER_BASELINE_DRIFT_OR_STAGED_FILE_EXISTS'}
 $backup=& $Protect $baseline
 if($null -eq $backup -or -not $backup.RoundtripVerified){throw 'VERIFIED_STARTUP_ROLLBACK_REQUIRED'}
 & $Journal 'UPLOADING_DISTINCT_CANDIDATE_FILE'
 & $Upload
 $staged=& $Read
 if($staged.Startup -cne $baseline.Startup -or $staged.SettingsFingerprint -cne $baseline.SettingsFingerprint -or $staged.Workers -ne 1 -or $staged.OriginalHash -cne $Plan.OriginalHash -or $staged.CandidateHash -cne $Plan.CandidateHash){throw 'STAGED_SERVER_OR_BASELINE_DRIFT'}
 $attempted=$false
 try{
  & $Journal 'STARTUP_SWITCH_ATTEMPTING'
  $attempted=$true;& $Switch $baseline.Startup $wanted
  & $Journal 'RESTARTING_REVIEWED_CANDIDATE'
  & $Restart
  & $Verify $Plan.FileName
  $after=& $Read
  if($after.Startup -cne $wanted -or $after.SettingsFingerprint -cne $baseline.SettingsFingerprint -or $after.OriginalHash -cne $Plan.OriginalHash -or $after.CandidateHash -cne $Plan.CandidateHash -or $after.Workers -ne 1){throw 'SERVER_POSTCHECK_DRIFT'}
  & $Journal 'SERVER_DEPLOYED_HEALTHY_CONTROLS_OFF'
  return @{Status='SERVER_DEPLOYED_HEALTHY_CONTROLS_OFF';Backup=$backup;FileName=$Plan.FileName;SettingsUnchanged=$true;OriginalJarUnchanged=$true}
 }catch{
  if($attempted){
   $live=& $Read
   if($live.SettingsFingerprint -cne $baseline.SettingsFingerprint -or $live.OriginalHash -cne $Plan.OriginalHash -or $live.Workers -ne 1){& $Journal 'CONCURRENT_DRIFT_NO_AUTOMATIC_OVERWRITE';throw 'SERVER_DRIFT_RECONCILE_NO_AUTOMATIC_ROLLBACK'}
   if($live.Startup -ceq $wanted){
    & $Journal 'RESTORING_ONLY_ORIGINAL_STARTUP_POINTER'
    & $Switch $wanted $baseline.Startup
    & $Restart
    & $Verify 'shale-server.jar'
    $restored=& $Read
    if($restored.Startup -cne $baseline.Startup -or $restored.SettingsFingerprint -cne $baseline.SettingsFingerprint -or $restored.OriginalHash -cne $Plan.OriginalHash){throw 'SERVER_ROLLBACK_READBACK_FAILED'}
    & $Journal 'ORIGINAL_SERVER_RESTORED_HEALTHY_OFF'
    throw 'SERVER_DEPLOYMENT_FAILED_ORIGINAL_RESTORED'
   }
   if($live.Startup -ceq $baseline.Startup){& $Journal 'ORIGINAL_STARTUP_UNCHANGED';throw 'SERVER_DEPLOYMENT_FAILED_ORIGINAL_POINTER_UNCHANGED'}
   & $Journal 'UNKNOWN_STARTUP_NO_AUTOMATIC_OVERWRITE'
   throw 'SERVER_STARTUP_DRIFT_NO_AUTOMATIC_OVERWRITE'
  }
  throw
 }finally{$baseline=$null;$staged=$null;$live=$null;$after=$null;$restored=$null;$wanted=$null}
}
