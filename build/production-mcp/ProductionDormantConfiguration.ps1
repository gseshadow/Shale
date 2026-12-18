# Offline definitions only. No Azure/SQL calls or secret reads occur on import.
Set-StrictMode -Version Latest
function Assert-DormantConfigurationApproval([string]$Approval){
 if($Approval -cne 'CONFIGURE_SHALE_MCP_PRODUCTION_DORMANT_OFF'){throw 'EXACT_DORMANT_CONFIGURATION_APPROVAL_REQUIRED'}
}
function Get-SettingsFingerprint($Settings){
 if($Settings -isnot [Collections.IDictionary]){throw 'AZURE_STRING_SETTINGS_REQUIRED'}
 $sorted=[ordered]@{};foreach($k in @($Settings.Keys|Sort-Object -CaseSensitive)){if($null -ne $Settings[$k] -and $Settings[$k] -isnot [string]){throw 'AZURE_STRING_SETTINGS_REQUIRED'};$sorted[$k]=$Settings[$k]}
 $bytes=[Text.Encoding]::UTF8.GetBytes(($sorted|ConvertTo-Json -Compress -Depth 4))
 try{return [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes))}finally{[Security.Cryptography.CryptographicOperations]::ZeroMemory($bytes)}
}
function Get-DormantConfigurationMap($Packet){
 $map=@();$prefix=@{'AiCaseDataRuntime'='SHALE_AI_DATA';'AiCaseDataCatalogVerifier'='SHALE_AI_DATA_VERIFIER';'AiIntegrationBootstrap'='SHALE_AI_OAUTH_BOOTSTRAP'}
 foreach($e in (Get-OriginalRecoveryIdentities)){$map+=[pscustomobject]@{User=$e.User;Role=$e.Role;Prefix=$prefix[$e.Role]}}
 foreach($e in @(Get-Content -LiteralPath (Join-Path $Packet 'config/capability-identities.proposal.json') -Raw|ConvertFrom-Json)){$map+=[pscustomobject]@{User=$e.ProposedNewUser;Role=$e.Role;Prefix=$e.EnvironmentPrefix}}
 if($map.Count -ne 15 -or @($map.User|Select-Object -Unique).Count -ne 15 -or @($map.Role|Select-Object -Unique).Count -ne 15 -or @($map.Prefix|Select-Object -Unique).Count -ne 15){throw 'FIFTEEN_INDEPENDENT_CONSUMERS_REQUIRED'}
 foreach($e in $map){if($e.Prefix -cnotmatch '^SHALE_AI_[A-Z0-9_]+$' -or $e.User -cnotmatch '^shale_prod_[a-z_]+$'){throw 'DORMANT_CONSUMER_SCOPE_REFUSED'}}
 return $map
}
function New-DormantConfigurationSettings($Packet,$Records){
 $map=@(Get-DormantConfigurationMap $Packet)
 if(@($Records).Count -ne 15){throw 'FIFTEEN_CREDENTIALS_REQUIRED'}
 $settings=Get-Content -LiteralPath (Join-Path $Packet 'config/dormant-settings.proposal.json') -Raw|ConvertFrom-Json -AsHashtable -DateKind String
 if($settings.Count -ne 18 -or $settings['SHALE_AI_DATA_DATABASE'] -cne 'Shale' -or $settings['SHALE_AI_OAUTH_IDENTITY'] -cne 'PRODUCTION' -or $settings['SHALE_AI_OAUTH_PUBLICORIGIN'] -cne 'https://api.myshale.com' -or $settings['SHALE_AI_OAUTH_BROWSERORIGIN'] -cne 'https://app.myshale.com'){throw 'DORMANT_PROPOSAL_SCOPE_REFUSED'}
 $seen=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
 foreach($e in $map){
  $r=@($Records|Where-Object {$_.User -ceq $e.User -and $_.Role -ceq $e.Role})
  if($r.Count -ne 1 -or $r[0].Secret -cnotmatch '^A!a1[A-Za-z0-9+/]{64}$' -or -not $seen.Add($r[0].Secret)){throw 'DORMANT_CREDENTIAL_SHAPE_REFUSED'}
  foreach($suffix in @('JDBCURL','USERNAME','PASSWORD')){
   $key=$e.Prefix+'_'+$suffix;if($settings.ContainsKey($key)){throw 'DORMANT_SETTING_COLLISION'}
   $settings[$key]=switch($suffix){'JDBCURL' {'jdbc:sqlserver://shale.database.windows.net;databaseName=Shale'} 'USERNAME' {$e.User} 'PASSWORD' {$r[0].Secret}}
  }
 }
 if($settings.Count -ne 63){throw 'DORMANT_SETTINGS_COUNT_REFUSED'}
 foreach($key in $settings.Keys){
  if($key -cnotmatch '^SHALE_AI_[A-Z0-9_]+$'){throw 'DORMANT_SETTING_NAME_REFUSED'}
  if(($key.EndsWith('ENABLED') -or $key -ceq 'SHALE_AI_ACCEPTANCE_SLOWVERIFICATION') -and $settings[$key] -cne 'false'){throw 'DORMANT_CONTROLS_MUST_BE_FALSE'}
 }
 return $settings
}
function Assert-CurrentDormantSettings($Current,$Changes){
 if($Current['SPRING_PROFILES_ACTIVE'] -cne 'azure'){throw 'EXISTING_AZURE_PROFILE_REQUIRED'}
 foreach($key in $Current.Keys){
  if($key -imatch '^shale[._-]ai' -and (-not $Changes.ContainsKey($key) -or $key -cnotin @($Changes.Keys))){throw 'UNREVIEWED_AI_ALIAS_OR_OVERRIDE'}
  if($key -cmatch '^SHALE_AI_.*(?:ENABLED|SLOWVERIFICATION)$' -and $Current[$key] -cne 'false'){throw 'EXISTING_AI_CONTROL_NOT_OFF'}
  if($key -imatch '^(JAVA_OPTS|JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS|SPRING_APPLICATION_JSON|SPRING_CONFIG_.*|SPRING_MAIN_.*)$' -and -not [string]::IsNullOrWhiteSpace($Current[$key])){throw 'EXISTING_RUNTIME_OVERRIDE_REQUIRES_REVIEW'}
  if($key -cmatch '^SHALE_AI_.*_(JDBCURL|USERNAME|PASSWORD)$'){throw 'EXISTING_MCP_CONSUMER_REQUIRES_RECONCILIATION'}
 }
 foreach($key in @('SHALE_APP_JDBC_URL','SHALE_APP_USER','SHALE_APP_PASS','SHALE_RT_JDBC_URL','SHALE_RT_USER','SHALE_RT_PASS','SHALE_AUTH_TOKEN_SECRET','SHALE_AUTH_SESSION_BINDING_CUTOVER_AT')){
  if(-not $Current.ContainsKey($key) -or [string]::IsNullOrWhiteSpace($Current[$key])){throw 'ORDINARY_PRODUCTION_SETTING_MISSING'}
 }
 if($Current.ContainsKey('SHALE_AI_OAUTH_IDENTITY') -and $Current['SHALE_AI_OAUTH_IDENTITY'] -cne 'PRODUCTION'){throw 'EXISTING_IDENTITY_NOT_PRODUCTION'}
 if($Current.ContainsKey('SHALE_AI_OAUTH_PUBLICORIGIN') -and $Current['SHALE_AI_OAUTH_PUBLICORIGIN'] -cne 'https://api.myshale.com'){throw 'EXISTING_PUBLIC_ORIGIN_DIFFERS'}
}
function Save-DormantSettingsBackup($Current,[string]$Path,[string]$Binding,[switch]$StructuredReceipt){
 if(-not $IsWindows -or (Test-Path -LiteralPath $Path)){throw 'FRESH_WINDOWS_SETTINGS_BACKUP_REQUIRED'}
 $depth=if($StructuredReceipt){16}else{4}
 $plain=[Text.Encoding]::UTF8.GetBytes(($Current|ConvertTo-Json -Compress -Depth $depth -WarningAction Stop))
 try{
  $cipher=[Security.Cryptography.ProtectedData]::Protect($plain,[Text.Encoding]::UTF8.GetBytes($Binding),[Security.Cryptography.DataProtectionScope]::CurrentUser)
  $bytes=[Text.Encoding]::UTF8.GetBytes((@{Version=1;Kind='SHALE_PRODUCTION_SETTINGS_ROLLBACK';Binding=$Binding;Mode='DPAPI-CurrentUser';Ciphertext=[Convert]::ToBase64String($cipher)}|ConvertTo-Json -Compress))
  $stream=[IO.FileStream]::new($Path,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None,4096,[IO.FileOptions]::WriteThrough)
  try{$stream.Write($bytes,0,$bytes.Length);$stream.Flush($true)}finally{$stream.Dispose()}
  if($StructuredReceipt){
   # Verify the exact serialized receipt, including nested values and types.
   $null=Read-DormantSettingsBackup $Path $Binding -ExpectedPlaintext $plain
  }else{
   $roundtrip=Read-DormantSettingsBackup $Path $Binding
   if((Get-SettingsFingerprint $roundtrip) -cne (Get-SettingsFingerprint $Current)){throw 'SETTINGS_BACKUP_ROUNDTRIP_FAILED'}
  }
 }finally{[Security.Cryptography.CryptographicOperations]::ZeroMemory($plain)}
 return @{RoundtripVerified=$true;CipherSHA256=(Get-FileHash -LiteralPath $Path).Hash;Mode='DPAPI-CurrentUser'}
}
function Read-DormantSettingsBackup([string]$Path,[string]$Binding,[byte[]]$ExpectedPlaintext){
 $e=Get-Content -LiteralPath $Path -Raw|ConvertFrom-Json
 if($e.Version -ne 1 -or $e.Kind -cne 'SHALE_PRODUCTION_SETTINGS_ROLLBACK' -or $e.Binding -cne $Binding -or $e.Mode -cne 'DPAPI-CurrentUser'){throw 'SETTINGS_BACKUP_BINDING_REFUSED'}
 $plain=$null
 try{
  $plain=[Security.Cryptography.ProtectedData]::Unprotect([Convert]::FromBase64String($e.Ciphertext),[Text.Encoding]::UTF8.GetBytes($Binding),[Security.Cryptography.DataProtectionScope]::CurrentUser)
  if($null -ne $ExpectedPlaintext -and -not [Security.Cryptography.CryptographicOperations]::FixedTimeEquals($plain,$ExpectedPlaintext)){
   throw 'SETTINGS_BACKUP_ROUNDTRIP_FAILED'
  }
  return [Text.Encoding]::UTF8.GetString($plain)|ConvertFrom-Json -AsHashtable -DateKind String
 }finally{if($plain){[Security.Cryptography.CryptographicOperations]::ZeroMemory($plain)}}
}
function Invoke-ApprovedDormantConfiguration($Changes,[string]$Approval,[scriptblock]$Read,[scriptblock]$Protect,[scriptblock]$Write,[scriptblock]$Verify,[scriptblock]$Journal){
 Assert-DormantConfigurationApproval $Approval
 $current=& $Read;Assert-CurrentDormantSettings $current $Changes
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
  return @{Status='DORMANT_CONFIGURATION_APPLIED_CONTROLS_OFF';Rollback=$false;Backup=$backup;AddedOrUpdatedSettings=$Changes.Count}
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
