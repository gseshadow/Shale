# Definitions only. No prompt, connection or secret generation on import.
Set-StrictMode -Version Latest
function Get-UntilRevokedIdentityPlan([string]$Packet,[string]$ManifestHash){
 $root=[IO.Path]::GetFullPath($Packet);$work=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../work'))+[IO.Path]::DirectorySeparatorChar
 if(-not $root.StartsWith($work,[StringComparison]::OrdinalIgnoreCase) -or (Get-Item -LiteralPath $root).Attributes -band [IO.FileAttributes]::ReparsePoint){throw 'PACKET_SCOPE_REQUIRED'}
 if((Get-FileHash -LiteralPath (Join-Path $root 'manifest.json')).Hash -cne $ManifestHash){throw 'PACKET_CHANGED'}
 $m=Get-Content -Raw -LiteralPath (Join-Path $root 'manifest.json')|ConvertFrom-Json
 if($m.Status -cne 'PREPARED_NOT_AUTHORIZED' -or $m.Target -cne 'shale.database.windows.net/Shale' -or $m.Gate -cne 'PROVISION_SHALE_MCP_UNTIL_REVOKED_IDENTITIES_OFF'){throw 'IDENTITY_SCOPE_REQUIRED'}
 $expected=@('controller.ps1','operator.ps1','owner-helper.ps1','connection.ps1','CleanSql.cs','session.sql','verify.sql','identities.template.sql','identities.json','native.sql','preservation.sql','schema-report.json')
 if(@($m.Files.PSObject.Properties).Count -ne $expected.Count){throw 'PACKET_CHANGED'}
 foreach($name in $expected){
  $full=Join-Path $root $name
  if(-not ($m.Files.PSObject.Properties.Name -ccontains $name) -or (Get-Item -LiteralPath $full).Attributes -band [IO.FileAttributes]::ReparsePoint -or (Get-FileHash -LiteralPath $full).Hash -cne $m.Files.$name){throw 'PACKET_CHANGED'}
 }
 if((Get-FileHash -LiteralPath $PSCommandPath).Hash -cne $m.Files.'controller.ps1'){throw 'CONTROLLER_CHANGED'}
 $schema=Get-Content -Raw -LiteralPath (Join-Path $root 'schema-report.json')|ConvertFrom-Json
 if($m.SchemaManifestSHA256 -cne $schema.ManifestSHA256 -or $schema.ManifestSHA256 -cne '1A8E6FDAB1BC05A770C3A071F9B0F95D9F004688E0E3084C0CFABE79696A24E0' -or $schema.Status -cne 'UNTIL_REVOKED_SCHEMA_INSTALLED_CONTROLS_OFF' -or -not $schema.ControlsOffVerified -or -not $schema.Approved -or ($schema.Events.Event -join ',') -cne 'schema-start,schema-committed,postcheck-complete'){throw 'COMPLETED_SCHEMA_REQUIRED'}
 $rows=@(Get-Content -Raw -LiteralPath (Join-Path $root 'identities.json')|ConvertFrom-Json)
 $fixed=@{
  'shale_prod_ai_persistent_case_v1'='AiPersistentCaseRuntimeV1'
  'shale_prod_ai_persistent_issuer_v1'='AiPersistentOAuthIssuerV1'
  'shale_prod_ai_persistent_resolver_v1'='AiPersistentOAuthResolverV1'
  'shale_prod_ai_persistent_connections_v1'='AiPersistentConnectionUserV1'
  'shale_prod_ai_persistent_browser_v1'='AiPersistentOAuthBrowserV1'
  'shale_prod_ai_persistent_onboarding_v1'='AiPersistentOnboardingV1'
  'shale_prod_ai_persistent_approval_v1'='AiPersistentApplicationTenantV1'
}
 if($rows.Count -ne 7 -or @($rows.ProposedNewUser|Select-Object -Unique).Count -ne 7){throw 'SEVEN_FIXED_IDENTITIES_REQUIRED'}
 foreach($r in $rows){if(-not $fixed.ContainsKey($r.ProposedNewUser) -or $fixed[$r.ProposedNewUser] -cne $r.Role){throw 'IDENTITY_PLAN_REFUSED'}}
 if(-not ('CleanSql' -as [type])){Add-Type -Path (Join-Path $root 'CleanSql.cs')}
 $source=[IO.File]::ReadAllText((Join-Path $root 'identities.template.sql'))
 foreach($r in $rows){$tuple="(N'$($r.ProposedNewUser)',N'$($r.Role)',NULL)";if([regex]::Matches($source,[regex]::Escape($tuple)).Count -ne 1){throw 'IDENTITY_TEMPLATE_CHANGED'}}
 [void][CleanSql]::Batches($source)
 return [pscustomobject]@{Packet=$root;Hash=$ManifestHash;Rows=$rows;Source=$source;Session=[IO.File]::ReadAllText((Join-Path $root 'session.sql'));Postcheck=[IO.File]::ReadAllText((Join-Path $root 'verify.sql'));Binding=('ShaleUntilRevokedIdentitiesV1|shale.database.windows.net|Shale|'+$ManifestHash)}
}
function Assert-UntilRevokedIdentityApproval([string]$Approval){
 if($Approval -cne 'PROVISION_SHALE_MCP_UNTIL_REVOKED_IDENTITIES_OFF'){throw 'EXPLICIT_IDENTITY_APPROVAL_REQUIRED'}
}
function New-UntilRevokedIdentitySecrets($Plan,[string]$Approval){
 Assert-UntilRevokedIdentityApproval $Approval
 $records=[Collections.Generic.List[object]]::new()
 foreach($r in $Plan.Rows){
  $bytes=[Security.Cryptography.RandomNumberGenerator]::GetBytes(48)
  try{$value='A!a1'+[Convert]::ToBase64String($bytes)}finally{[Security.Cryptography.CryptographicOperations]::ZeroMemory($bytes)}
  $records.Add([pscustomobject]@{User=$r.ProposedNewUser;Role=$r.Role;Secret=$value})
 }
 return $records.ToArray()
}
function ConvertTo-UntilRevokedIdentityCommand($Plan,$Secrets,[string]$Approval){
 Assert-UntilRevokedIdentityApproval $Approval
 if(@($Secrets).Count -ne 7){throw 'SECRET_SHAPE_REFUSED'}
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
 $lock="BEGIN TRANSACTION;`n DECLARE @ProdIdentityLockResult int;`n EXEC @ProdIdentityLockResult=sys.sp_getapplock @Resource=N'AiSchemaV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;`n IF @ProdIdentityLockResult<0 THROW 59911,'Identity schema lock unavailable.',1;`n IF EXISTS(SELECT 1 FROM dbo.AiProductCapability WITH(HOLDLOCK) WHERE Enabled<>0) OR EXISTS(SELECT 1 FROM dbo.TenantAiIntegrationPolicy WITH(HOLDLOCK) WHERE Enabled<>0) OR EXISTS(SELECT 1 FROM dbo.AiCimdProofControlV1 WITH(HOLDLOCK) WHERE Enabled<>0) OR EXISTS(SELECT 1 FROM dbo.AiCimdOAuthControlV1 WITH(HOLDLOCK) WHERE Enabled<>0) OR EXISTS(SELECT 1 FROM dbo.AiExternalControlV2 WITH(HOLDLOCK) WHERE Enabled<>0) OR EXISTS(SELECT 1 FROM dbo.AiDcrControlV3 WITH(HOLDLOCK) WHERE Enabled<>0) THROW 59911,'Controls must stay OFF.',1; IF EXISTS(SELECT 1 FROM sys.database_role_members m JOIN @NewUsers n ON DATABASE_PRINCIPAL_ID(n.RoleName)=m.role_principal_id) THROW 59911,'Expected empty new capability roles; no adoption.',1;"
 $text=$text.Replace('BEGIN TRANSACTION;',$lock)
 [void][CleanSql]::Batches($text)
 return @{Body=$text;Parameters=$parameters.ToArray()}
}
function Save-UntilRevokedIdentitySecrets($Plan,$Secrets,[string]$Path,[string]$Approval){
 Assert-UntilRevokedIdentityApproval $Approval
 [void](ConvertTo-UntilRevokedIdentityCommand $Plan $Secrets $Approval)
 if(-not $IsWindows){throw 'WINDOWS_PROTECTED_STORAGE_REQUIRED'}
 if(Test-Path -LiteralPath $Path){throw 'SECRET_STORE_EXISTS_NO_OVERWRITE'}
 $plain=[Text.Encoding]::UTF8.GetBytes(($Secrets|Select-Object User,Role,Secret|ConvertTo-Json -Compress))
 $entropy=[Text.Encoding]::UTF8.GetBytes($Plan.Binding)
 try {
  $cipher=[Security.Cryptography.ProtectedData]::Protect($plain,$entropy,[Security.Cryptography.DataProtectionScope]::CurrentUser)
  $envelope=@{Version=1;Mode='DPAPI-CurrentUser';Target='shale.database.windows.net/Shale';Binding=$Plan.Binding;Count=7;Ciphertext=[Convert]::ToBase64String($cipher)}
  $bytes=[Text.Encoding]::UTF8.GetBytes(($envelope|ConvertTo-Json -Compress))
  $stream=[IO.FileStream]::new($Path,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None,4096,[IO.FileOptions]::WriteThrough)
  try{$stream.Write($bytes,0,$bytes.Length);$stream.Flush($true)}finally{$stream.Dispose()}
 } finally {[Security.Cryptography.CryptographicOperations]::ZeroMemory($plain)}
 $verified=@(Read-UntilRevokedIdentitySecrets $Plan $Path)
 foreach($r in $Secrets){$match=@($verified|Where-Object {$_.User -ceq $r.User -and $_.Role -ceq $r.Role});if($match.Count -ne 1 -or $match[0].Secret -cne $r.Secret){throw 'SECRET_STORE_ROUNDTRIP_FAILED'}}
 $verified=$null
 return @{Mode='DPAPI-CurrentUser';Count=7;CipherSHA256=(Get-FileHash -LiteralPath $Path).Hash;RoundtripVerified=$true}
}
function Read-UntilRevokedIdentitySecrets($Plan,[string]$Path){
 $e=Get-Content -LiteralPath $Path -Raw|ConvertFrom-Json
 if(-not $IsWindows -or $e.Version -ne 1 -or $e.Mode -cne 'DPAPI-CurrentUser' -or $e.Target -cne 'shale.database.windows.net/Shale' -or $e.Binding -cne $Plan.Binding -or $e.Count -ne 7){throw 'SECRET_STORE_BINDING_REFUSED'}
 $plain=$null
 try {
  $plain=[Security.Cryptography.ProtectedData]::Unprotect([Convert]::FromBase64String($e.Ciphertext),[Text.Encoding]::UTF8.GetBytes($Plan.Binding),[Security.Cryptography.DataProtectionScope]::CurrentUser)
  return @([Text.Encoding]::UTF8.GetString($plain)|ConvertFrom-Json)
 } finally {if($plain){[Security.Cryptography.CryptographicOperations]::ZeroMemory($plain)}}
}
