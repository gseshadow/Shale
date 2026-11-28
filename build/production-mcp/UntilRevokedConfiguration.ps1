# Definitions only. No settings read, password decryption, Azure or SQL on import.
Set-StrictMode -Version Latest
function Assert-UntilRevokedConfigurationApproval([string]$Approval){if($Approval -cne 'CONFIGURE_SHALE_MCP_UNTIL_REVOKED_PRODUCTION_OFF'){throw 'EXACT_UNTIL_REVOKED_CONFIGURATION_APPROVAL_REQUIRED'}}
function Get-UntilRevokedConfigurationMap {
 return @(
 [pscustomobject]@{Prefix='SHALE_AI_CIMD_RUNTIME_CASE';User='shale_prod_ai_persistent_case_v1';Role='AiPersistentCaseRuntimeV1'}
 [pscustomobject]@{Prefix='SHALE_AI_CIMD_RUNTIME_ISSUER';User='shale_prod_ai_persistent_issuer_v1';Role='AiPersistentOAuthIssuerV1'}
 [pscustomobject]@{Prefix='SHALE_AI_CIMD_RUNTIME_RESOLVER';User='shale_prod_ai_persistent_resolver_v1';Role='AiPersistentOAuthResolverV1'}
 [pscustomobject]@{Prefix='SHALE_AI_CIMD_RUNTIME_CONNECTIONS';User='shale_prod_ai_persistent_connections_v1';Role='AiPersistentConnectionUserV1'}
 [pscustomobject]@{Prefix='SHALE_AI_CIMD_RUNTIME_BROWSER';User='shale_prod_ai_persistent_browser_v1';Role='AiPersistentOAuthBrowserV1'}
 [pscustomobject]@{Prefix='SHALE_AI_CIMD_RUNTIME_ONBOARDING';User='shale_prod_ai_persistent_onboarding_v1';Role='AiPersistentOnboardingV1'}
 [pscustomobject]@{Prefix='SHALE_AI_CIMD_RUNTIME_APPROVAL';User='shale_prod_ai_persistent_approval_v1';Role='AiPersistentApplicationTenantV1'}
 )
}
function New-UntilRevokedConfigurationChanges($Records){
 if(@($Records).Count -ne 7){throw 'SEVEN_UNTIL_REVOKED_CREDENTIALS_REQUIRED'}
 $result=@{SHALE_AI_CIMD_CONTRACTVERSION='UNTIL_REVOKED_V1'};$seen=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
 foreach($m in (Get-UntilRevokedConfigurationMap)){
  $r=@($Records|Where-Object {$_.User -ceq $m.User -and $_.Role -ceq $m.Role})
  if($r.Count -ne 1 -or $r[0].Secret -cnotmatch '^A!a1[A-Za-z0-9+/]{64}$' -or -not $seen.Add($r[0].Secret)){throw 'UNTIL_REVOKED_CREDENTIAL_SHAPE_REFUSED'}
  $result[$m.Prefix+'_JDBCURL']='jdbc:sqlserver://shale.database.windows.net;databaseName=Shale'
  $result[$m.Prefix+'_USERNAME']=$r[0].User;$result[$m.Prefix+'_PASSWORD']=$r[0].Secret
 }
 Assert-UntilRevokedConfigurationChanges $result
 return $result
}
function Assert-UntilRevokedConfigurationChanges($Changes){
 if($Changes.Count -ne 22 -or $Changes['SHALE_AI_CIMD_CONTRACTVERSION'] -cne 'UNTIL_REVOKED_V1'){throw 'TWENTY_TWO_FIXED_SETTING_ENTRIES_REQUIRED'}
 $keys=@('SHALE_AI_CIMD_CONTRACTVERSION');$seen=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
 foreach($m in (Get-UntilRevokedConfigurationMap)){
  foreach($suffix in @('JDBCURL','USERNAME','PASSWORD')){$keys+=$m.Prefix+'_'+$suffix}
  if($Changes[$m.Prefix+'_JDBCURL'] -cne 'jdbc:sqlserver://shale.database.windows.net;databaseName=Shale' -or $Changes[$m.Prefix+'_USERNAME'] -cne $m.User -or $Changes[$m.Prefix+'_PASSWORD'] -cnotmatch '^A!a1[A-Za-z0-9+/]{64}$' -or -not $seen.Add($Changes[$m.Prefix+'_PASSWORD'])){throw 'UNTIL_REVOKED_CONFIGURATION_SCOPE_REFUSED'}
 }
 foreach($key in $Changes.Keys){if($key -cnotin $keys){throw 'UNTIL_REVOKED_CONFIGURATION_SCOPE_REFUSED'}}
}
function Assert-UntilRevokedConfigurationBaseline($Current,$LegacyMap,$Proposal){
 if($Current['SPRING_PROFILES_ACTIVE'] -cne 'azure' -or $LegacyMap.Count -ne 16 -or $Proposal.Count -ne 18){throw 'REVIEWED_AZURE_BASELINE_REQUIRED'}
 $known=@($Proposal.Keys);$seen=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
 foreach($key in $Proposal.Keys){if($Current[$key] -cne $Proposal[$key]){throw 'EXISTING_DORMANT_PROPOSAL_DRIFT'}}
 foreach($m in $LegacyMap){
  foreach($suffix in @('JDBCURL','USERNAME','PASSWORD')){$known+=$m.Prefix+'_'+$suffix}
  if($Current[$m.Prefix+'_JDBCURL'] -cne 'jdbc:sqlserver://shale.database.windows.net;databaseName=Shale' -or $Current[$m.Prefix+'_USERNAME'] -cne $m.User -or [string]::IsNullOrWhiteSpace($Current[$m.Prefix+'_PASSWORD']) -or -not $seen.Add($Current[$m.Prefix+'_PASSWORD'])){throw 'EXISTING_CONSUMER_DRIFT'}
 }
 foreach($key in $Current.Keys){
  if($key -imatch '^shale[._-]ai' -and $key -cnotin $known){throw 'UNREVIEWED_AI_ALIAS_OR_OVERRIDE'}
  if($key -imatch '^(JAVA_OPTS|JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS|SPRING_APPLICATION_JSON|SPRING_CONFIG_.*|SPRING_MAIN_.*)$' -and -not [string]::IsNullOrWhiteSpace($Current[$key])){throw 'EXISTING_RUNTIME_OVERRIDE_REQUIRES_REVIEW'}
 }
 foreach($key in @('SHALE_APP_JDBC_URL','SHALE_APP_USER','SHALE_APP_PASS','SHALE_RT_JDBC_URL','SHALE_RT_USER','SHALE_RT_PASS','SHALE_AUTH_TOKEN_SECRET','SHALE_AUTH_SESSION_BINDING_CUTOVER_AT')){if([string]::IsNullOrWhiteSpace($Current[$key])){throw 'ORDINARY_PRODUCTION_SETTING_MISSING'}}
}
function Invoke-ApprovedUntilRevokedConfiguration($LegacyMap,$Proposal,$Changes,[string]$Approval,[scriptblock]$Read,[scriptblock]$Protect,[scriptblock]$Write,[scriptblock]$Verify,[scriptblock]$Journal){
 Assert-UntilRevokedConfigurationApproval $Approval
 Assert-UntilRevokedConfigurationChanges $Changes
 $current=& $Read;Assert-UntilRevokedConfigurationBaseline $current $LegacyMap $Proposal
 $beforeHash=Get-SettingsFingerprint $current
 $backup=& $Protect $current
 if($null -eq $backup -or -not $backup.RoundtripVerified){throw 'VERIFIED_SETTINGS_ROLLBACK_COPY_REQUIRED'}
 $wanted=@{};foreach($k in $current.Keys){$wanted[$k]=$current[$k]};foreach($k in $Changes.Keys){$wanted[$k]=$Changes[$k]}
 $wantedHash=Get-SettingsFingerprint $wanted
 if((Get-SettingsFingerprint (& $Read)) -cne $beforeHash){throw 'SETTINGS_CHANGED_BEFORE_WRITE'}
 $attempted=$false
 try{
  & $Journal 'SETTINGS_WRITE_ATTEMPTING'
  $attempted=$true;& $Write $wanted
  if((Get-SettingsFingerprint (& $Read)) -cne $wantedHash){throw 'SETTINGS_READBACK_DIFFERS'}
  & $Verify
  & $Journal 'DORMANT_CONFIGURATION_VERIFIED'
  return @{Status='UNTIL_REVOKED_CONFIGURATION_APPLIED_CONTROLS_OFF';Rollback=$false;Backup=$backup;AddedOrUpdatedSettings=$Changes.Count}
 }catch{
  if($attempted){
   $live=& $Read;$liveHash=Get-SettingsFingerprint $live
   if($liveHash -ceq $wantedHash){
    & $Journal 'RESTORING_ONLY_RECORDED_SETTINGS'
    & $Write $current
    if((Get-SettingsFingerprint (& $Read)) -cne $beforeHash){throw 'SETTINGS_ROLLBACK_READBACK_FAILED'}
    & $Verify
    & $Journal 'RECORDED_SETTINGS_RESTORED'
    throw 'DORMANT_CONFIGURATION_FAILED_SETTINGS_RESTORED'
   }
   if($liveHash -ceq $beforeHash){& $Journal 'NO_SETTINGS_CHANGE_CONFIRMED';throw 'DORMANT_CONFIGURATION_FAILED_NO_SETTINGS_CHANGE'}
   & $Journal 'SETTINGS_DRIFT_REQUIRES_RECONCILIATION'
   throw 'SETTINGS_DRIFT_NO_AUTOMATIC_OVERWRITE'
  }
  throw
 }finally{$current=$null;$wanted=$null;$live=$null}
}
