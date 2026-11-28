# Definitions only. No SQL connection or credential generation occurs on import.
Set-StrictMode -Version Latest
function Get-ProductionIdentityPlan($BasePlan){
 $rows=@(Get-Content -LiteralPath (Join-Path $BasePlan.Packet 'config/capability-identities.proposal.json') -Raw|ConvertFrom-Json)
 if($rows.Count -ne 12 -or @($rows.ProposedNewUser|Select-Object -Unique).Count -ne 12 -or @($rows.Role|Select-Object -Unique).Count -ne 12){throw 'TWELVE_INDEPENDENT_CAPABILITIES_REQUIRED'}
 foreach($r in $rows){if($r.ProposedNewUser -cnotmatch '^shale_prod_mcp_[a-z_]+$' -or $r.Role -cnotmatch '^Ai[A-Za-z0-9]+$'){throw 'IDENTITY_PLAN_REFUSED'}}
 $source=Expand-SchemaSource (Join-Path $BasePlan.Packet 'sql/09-identities.template.sql') @() $BasePlan.Packet
 if([regex]::Matches($source,'DECLARE @ProvisionApproved bit=0;').Count -ne 1){throw 'IDENTITY_APPROVAL_ANCHOR_CHANGED'}
 foreach($r in $rows){$tuple="(N'$($r.ProposedNewUser)',N'$($r.Role)',NULL)";if([regex]::Matches($source,[regex]::Escape($tuple)).Count -ne 1){throw 'IDENTITY_TEMPLATE_CHANGED'}}
 return [pscustomobject]@{Rows=$rows;Source=$source;Session=$BasePlan.Session;Postcheck=$BasePlan.Postcheck;Binding=('ShaleProductionMcpIdentitiesV1|shale.database.windows.net|Shale|'+$BasePlan.ManifestHash)}
}
function Assert-ProductionIdentityApproval([string]$Approval){
 if($Approval -cne 'PROVISION_SHALE_MCP_PRODUCTION_IDENTITIES_OFF'){throw 'EXPLICIT_IDENTITY_APPROVAL_REQUIRED'}
}
function New-ProductionIdentitySecrets($Plan,[string]$Approval){
 Assert-ProductionIdentityApproval $Approval
 $records=[Collections.Generic.List[object]]::new()
 foreach($r in $Plan.Rows){
  $bytes=[Security.Cryptography.RandomNumberGenerator]::GetBytes(48)
  try{$value='A!a1'+[Convert]::ToBase64String($bytes)}finally{[Security.Cryptography.CryptographicOperations]::ZeroMemory($bytes)}
  $records.Add([pscustomobject]@{User=$r.ProposedNewUser;Role=$r.Role;Secret=$value})
 }
 return $records.ToArray()
}
function ConvertTo-ProductionIdentityCommand($Plan,$Secrets,[string]$Approval){
 Assert-ProductionIdentityApproval $Approval
 if(@($Secrets).Count -ne 12){throw 'SECRET_SHAPE_REFUSED'}
 $seen=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
 $text=$Plan.Source.Replace('DECLARE @ProvisionApproved bit=0;','DECLARE @ProvisionApproved bit=1;')
 $parameters=[Collections.Generic.List[object]]::new();$n=0
 foreach($r in $Plan.Rows){
  $found=@($Secrets|Where-Object {$_.User -ceq $r.ProposedNewUser -and $_.Role -ceq $r.Role})
  if($found.Count -ne 1 -or $found[0].Secret -cnotmatch '^A!a1[A-Za-z0-9+/]{64}$' -or -not $seen.Add($found[0].Secret)){throw 'SECRET_SHAPE_REFUSED'}
  $tuple="(N'$($r.ProposedNewUser)',N'$($r.Role)',NULL)";$name='@ProdSecret'+$n
  if([regex]::Matches($text,[regex]::Escape($tuple)).Count -ne 1){throw 'IDENTITY_TEMPLATE_CHANGED'}
  $text=$text.Replace($tuple,"(N'$($r.ProposedNewUser)',N'$($r.Role)',$name)")
  $parameters.Add([pscustomobject]@{Name=$name;Value=$found[0].Secret});$n++
 }
 if([regex]::Matches($text,'BEGIN TRANSACTION;').Count -ne 1){throw 'IDENTITY_TRANSACTION_SHAPE_CHANGED'}
 $lock="BEGIN TRANSACTION;`n DECLARE @ProdIdentityLockResult int;`n EXEC @ProdIdentityLockResult=sys.sp_getapplock @Resource=N'AiSchemaV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;`n IF @ProdIdentityLockResult<0 THROW 59911,'Identity schema lock unavailable.',1;`n IF EXISTS(SELECT 1 FROM sys.database_role_members m JOIN @NewUsers n ON DATABASE_PRINCIPAL_ID(n.RoleName)=m.role_principal_id) THROW 59911,'Expected empty new capability roles; no adoption.',1;"
 $text=$text.Replace('BEGIN TRANSACTION;',$lock)
 [void][CleanSql]::Batches($text)
 return @{Body=$text;Parameters=$parameters.ToArray()}
}
function Save-ProductionIdentitySecrets($Plan,$Secrets,[string]$Path,[string]$Approval){
 Assert-ProductionIdentityApproval $Approval
 [void](ConvertTo-ProductionIdentityCommand $Plan $Secrets $Approval)
 if(-not $IsWindows){throw 'WINDOWS_PROTECTED_STORAGE_REQUIRED'}
 if(Test-Path -LiteralPath $Path){throw 'SECRET_STORE_EXISTS_NO_OVERWRITE'}
 $plain=[Text.Encoding]::UTF8.GetBytes(($Secrets|Select-Object User,Role,Secret|ConvertTo-Json -Compress))
 $entropy=[Text.Encoding]::UTF8.GetBytes($Plan.Binding)
 try {
  $cipher=[Security.Cryptography.ProtectedData]::Protect($plain,$entropy,[Security.Cryptography.DataProtectionScope]::CurrentUser)
  $envelope=@{Version=1;Mode='DPAPI-CurrentUser';Target='shale.database.windows.net/Shale';Binding=$Plan.Binding;Count=12;Ciphertext=[Convert]::ToBase64String($cipher)}
  $bytes=[Text.Encoding]::UTF8.GetBytes(($envelope|ConvertTo-Json -Compress))
  $stream=[IO.FileStream]::new($Path,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None,4096,[IO.FileOptions]::WriteThrough)
  try{$stream.Write($bytes,0,$bytes.Length);$stream.Flush($true)}finally{$stream.Dispose()}
 } finally {[Security.Cryptography.CryptographicOperations]::ZeroMemory($plain)}
 $verified=@(Read-ProductionIdentitySecrets $Plan $Path)
 foreach($r in $Secrets){$match=@($verified|Where-Object {$_.User -ceq $r.User -and $_.Role -ceq $r.Role});if($match.Count -ne 1 -or $match[0].Secret -cne $r.Secret){throw 'SECRET_STORE_ROUNDTRIP_FAILED'}}
 $verified=$null
 return @{Mode='DPAPI-CurrentUser';Count=12;CipherSHA256=(Get-FileHash -LiteralPath $Path).Hash;RoundtripVerified=$true}
}
function Read-ProductionIdentitySecrets($Plan,[string]$Path){
 $e=Get-Content -LiteralPath $Path -Raw|ConvertFrom-Json
 if(-not $IsWindows -or $e.Version -ne 1 -or $e.Mode -cne 'DPAPI-CurrentUser' -or $e.Target -cne 'shale.database.windows.net/Shale' -or $e.Binding -cne $Plan.Binding -or $e.Count -ne 12){throw 'SECRET_STORE_BINDING_REFUSED'}
 $plain=$null
 try {
  $plain=[Security.Cryptography.ProtectedData]::Unprotect([Convert]::FromBase64String($e.Ciphertext),[Text.Encoding]::UTF8.GetBytes($Plan.Binding),[Security.Cryptography.DataProtectionScope]::CurrentUser)
  return @([Text.Encoding]::UTF8.GetString($plain)|ConvertFrom-Json)
 } finally {if($plain){[Security.Cryptography.CryptographicOperations]::ZeroMemory($plain)}}
}
