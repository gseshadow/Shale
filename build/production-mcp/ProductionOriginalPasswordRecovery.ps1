# Definitions only: importing never prompts, generates credentials or connects.
Set-StrictMode -Version Latest
function Assert-OriginalRecoveryApproval([string]$Approval){
 if($Approval -cne 'ROTATE_SHALE_MCP_PRODUCTION_ORIGINAL_PASSWORDS_OFF'){throw 'EXPLICIT_ORIGINAL_ROTATION_APPROVAL_REQUIRED'}
}
function Get-OriginalRecoveryIdentities {
 return @(
  [pscustomobject]@{User='shale_prod_ai_case_runtime';Role='AiCaseDataRuntime';SidFingerprint='B26AC6652AF8AD75D91780DC24F24CBD955073A2A529C64D94177864A8F36D41'},
  [pscustomobject]@{User='shale_prod_ai_catalog_verifier';Role='AiCaseDataCatalogVerifier';SidFingerprint='6D4786130EFF554EBF6487A1D9F056F23DCEEF4B375EEB70AFBE49C4757C273D'},
  [pscustomobject]@{User='shale_prod_ai_oauth_bootstrap';Role='AiIntegrationBootstrap';SidFingerprint='448C9D2B8B48FB1BC08F0EC4D71B87512B42032FD94D9C615FC0881316971065'})
}
function New-OriginalRecoverySecrets([string]$Approval){
 Assert-OriginalRecoveryApproval $Approval
 $result=@()
 foreach($e in (Get-OriginalRecoveryIdentities)){
  $bytes=[Security.Cryptography.RandomNumberGenerator]::GetBytes(48)
  try{$secret='A!a1'+[Convert]::ToBase64String($bytes)}finally{[Security.Cryptography.CryptographicOperations]::ZeroMemory($bytes)}
  $result += [pscustomobject]@{User=$e.User;Role=$e.Role;Secret=$secret}
 }
 return $result
}
function Get-OriginalRecoveryGuard {
 $parts=@('DECLARE @ExpectedOriginals table(UserName sysname PRIMARY KEY,RoleName sysname,SidHash varchar(64));')
 $tuples=@(Get-OriginalRecoveryIdentities | ForEach-Object {"(N'$($_.User)',N'$($_.Role)','$($_.SidFingerprint)')"})
 $parts += 'INSERT @ExpectedOriginals VALUES '+($tuples -join ',')+';'
 $parts += @'
IF EXISTS(SELECT 1 FROM @ExpectedOriginals e LEFT JOIN sys.database_principals p ON p.name=e.UserName
 WHERE p.principal_id IS NULL OR p.type<>'S' OR p.authentication_type<>2 OR p.principal_id<=4
 OR CONVERT(varchar(64),HASHBYTES('SHA2_256',p.sid),2)<>e.SidHash
 OR (SELECT COUNT(*) FROM sys.database_role_members m WHERE m.member_principal_id=p.principal_id)<>1
 OR NOT EXISTS(SELECT 1 FROM sys.database_role_members m JOIN sys.database_principals r ON r.principal_id=m.role_principal_id WHERE m.member_principal_id=p.principal_id AND r.name=e.RoleName))
 THROW 59912,'Original identity SID/authentication/sole-role drift; no repair.',1;
'@
 return $parts -join "`n"
}
function ConvertTo-OriginalRecoveryCommand($Plan,$Records,[string]$Approval){
 Assert-OriginalRecoveryApproval $Approval
 $expected=Get-OriginalRecoveryIdentities
 Assert-OriginalCredentialShape $expected $Records
 $parameters=@();$statements=@();$index=0
 foreach($e in $expected){
  $r=@($Records | Where-Object {$_.User -ceq $e.User -and $_.Role -ceq $e.Role})[0]
  if($r.Secret -cnotmatch '^A!a1[A-Za-z0-9+/]{64}$'){throw 'GENERATED_ORIGINAL_SECRET_REQUIRED'}
  $name='@ProdSecret'+$index
  $parameters += [pscustomobject]@{Name=$name;Value=$r.Secret}
  # ALTER USER requires a quoted literal; values stay in bound parameters until SQL executes.
  $statements += "SET @PasswordDdl=N'ALTER USER [$($e.User)] WITH PASSWORD='+QUOTENAME($name,CHAR(39))+N';'; EXEC sys.sp_executesql @PasswordDdl; SET @PasswordDdl=NULL;"
  $index++
 }
 if([regex]::Matches($Plan.Session,'@@TRANCOUNT<>0').Count -ne 1){throw 'SESSION_GUARD_CHANGED'}
 $inside=$Plan.Session.Replace('@@TRANCOUNT<>0','@@TRANCOUNT<>1')
 $inside=$inside.Replace('FROM dbo.AiProductCapability WHERE','FROM dbo.AiProductCapability WITH(UPDLOCK,HOLDLOCK) WHERE')
 $inside=$inside.Replace('FROM dbo.TenantAiIntegrationPolicy WHERE','FROM dbo.TenantAiIntegrationPolicy WITH(UPDLOCK,HOLDLOCK) WHERE')
 $inside=$inside.Replace("+N' WHERE Enabled<>0)","+N' WITH(UPDLOCK,HOLDLOCK) WHERE Enabled<>0)")
 # The fresh-session guard is executed before BEGIN; controls are checked again under transaction locks.
 $body=$Plan.Session+"`nBEGIN TRY`nBEGIN TRANSACTION;`nDECLARE @RotationLock int;`nEXEC @RotationLock=sys.sp_getapplock @Resource=N'AiSchemaV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;`nIF @RotationLock<0 THROW 59912,'Schema lock unavailable.',1;`n"+$inside+"`n"+(Get-OriginalRecoveryGuard)+"`nDECLARE @PasswordDdl nvarchar(max);`n"+($statements -join "`n")+"`nCOMMIT TRANSACTION;`nSELECT 3 AS RotatedOriginalPasswordCount;`nEND TRY`nBEGIN CATCH`nIF XACT_STATE()<>0 ROLLBACK TRANSACTION;`nTHROW;`nEND CATCH;"
 # Both copies declare the control cursor/variables: separate batches retain the same connection.
 $body=$Plan.Session+"`nGO`n"+$body.Substring($Plan.Session.Length)
 [void][CleanSql]::Batches($body)
 return @{Body=$body;Parameters=$parameters}
}
function Invoke-OriginalRecoveryChange($Plan,$Records,[string]$Approval,[scriptblock]$Protect,[scriptblock]$Execute){
 $command=ConvertTo-OriginalRecoveryCommand $Plan $Records $Approval
 $protected=& $Protect
 if($null -eq $protected -or -not $protected.RoundtripVerified -or $protected.Count -ne 3){throw 'PROTECTED_ORIGINAL_RECOVERY_COPY_REQUIRED'}
 & $Execute $command
 return $protected
}
