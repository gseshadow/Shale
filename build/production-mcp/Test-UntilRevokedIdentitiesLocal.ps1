# Disposable contained-identity contract test. No Azure connections or production credentials.
param([Parameter(Mandatory)][string]$Packet,[Parameter(Mandatory)][string]$ManifestHash)
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'UntilRevokedIdentities.ps1')
$plan=Get-UntilRevokedIdentityPlan $Packet $ManifestHash
$approval='PROVISION_SHALE_MCP_UNTIL_REVOKED_IDENTITIES_OFF'
$secrets=@(New-UntilRevokedIdentitySecrets $plan $approval);$cmd=ConvertTo-UntilRevokedIdentityCommand $plan $secrets $approval
$body=$cmd.Body;foreach($binding in $cmd.Parameters){$body=$body.Replace($binding.Name,('N'''+$binding.Value.Replace("'","''")+"'"))}
$name='shale-persistent-identities-local-'+[guid]::NewGuid().ToString('N');$db='UntilRevokedIdentityTest_'+[guid]::NewGuid().ToString('N')
$sa='Aa9!'+[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24));$created=$false
$phase=Join-Path $plan.Packet ('local-test-'+[guid]::NewGuid().ToString('N'));[void][IO.Directory]::CreateDirectory($phase)
function Local-Sql([string]$File){
 docker cp $File ($name+':/tmp/test.sql')|Out-Null;if($LASTEXITCODE -ne 0){throw 'LOCAL_COPY_FAILED'}
 $result=docker exec -e "SQLCMDPASSWORD=$sa" $name /opt/mssql-tools18/bin/sqlcmd -S tcp:127.0.0.1,1433 -U sa -C -I -l 5 -b -i /tmp/test.sql 2>&1
 if($LASTEXITCODE -ne 0){$result|Select-Object -Last 10;throw 'LOCAL_CONTAINED_IDENTITY_TEST_FAILED'}
}
try{
 docker run --detach --network none --name $name --label 'shale.task=persistent-identities-disposable' --memory 3g -e ACCEPT_EULA=Y -e "MSSQL_SA_PASSWORD=$sa" mcr.microsoft.com/mssql/server:2022-latest|Out-Null
 if($LASTEXITCODE -ne 0){throw 'LOCAL_SQL_START_FAILED'};$created=$true
 $ready=$false;for($i=0;$i -lt 45;$i++){
  $null=docker exec -e "SQLCMDPASSWORD=$sa" $name /opt/mssql-tools18/bin/sqlcmd -S tcp:127.0.0.1,1433 -U sa -C -l 3 -b -Q 'SELECT 1;' 2>&1
  if($LASTEXITCODE -eq 0){$ready=$true;break};Start-Sleep -Seconds 1
 };if(-not $ready){throw 'LOCAL_SQL_NOT_READY'}
 $setup="IF CONVERT(int,SERVERPROPERTY('EngineEdition'))<>3 THROW 51000,'Disposable SQL Server required.',1;EXEC sp_configure 'contained database authentication',1;RECONFIGURE;CREATE DATABASE [$db] CONTAINMENT=PARTIAL;`nGO`nUSE [$db];`nIF DB_NAME() NOT LIKE N'UntilRevokedIdentityTest[_]%' THROW 51000,'Disposable database required.',1;`n"
 foreach($role in $plan.Rows.Role){$setup+="CREATE ROLE [$role] AUTHORIZATION dbo;`n"}
 $setup+="CREATE USER LegacyUnchanged WITHOUT LOGIN;CREATE ROLE LegacyRole AUTHORIZATION dbo;ALTER ROLE LegacyRole ADD MEMBER LegacyUnchanged;`n"
 foreach($table in @('AiProductCapability','TenantAiIntegrationPolicy','AiCimdProofControlV1','AiCimdOAuthControlV1','AiExternalControlV2','AiDcrControlV3')){$setup+="CREATE TABLE dbo.$table(Enabled bit NOT NULL);INSERT dbo.$table VALUES(0);`n"}
 $setup|Set-Content -LiteralPath (Join-Path $phase 'setup.sql');Local-Sql (Join-Path $phase 'setup.sql')
 $fp=[IO.File]::ReadAllText((Join-Path $Packet 'preservation.sql'));$fp=$fp.Substring(0,$fp.IndexOf('SELECT CONVERT(varchar(64),HASHBYTES'))
 $hex=[Convert]::ToHexString([Text.Encoding]::Unicode.GetBytes($body))
 $issuer=@($plan.Rows|Where-Object {$_.Role -ceq 'AiPersistentOAuthIssuerV1'})[0].ProposedNewUser
 $trial="USE [$db];`nGO`nCREATE TRIGGER IdentityFault ON DATABASE FOR CREATE_USER AS IF EXISTS(SELECT 1 FROM sys.database_principals WHERE name=N'$issuer') THROW 51044,'Synthetic identity fault.',1;`nGO`n"
 $trial+=$fp+"DECLARE @before binary(32)=HASHBYTES('SHA2_256',@identityPreservation);DECLARE @trial nvarchar(max)=CONVERT(nvarchar(max),0x$hex);`n"
 $trial+="BEGIN TRY EXEC sys.sp_executesql @trial;THROW 51000,'Injected failure was ignored.',1;END TRY BEGIN CATCH IF ERROR_NUMBER()<>51044 THROW;END CATCH;`n"
 $users=($plan.Rows.ProposedNewUser|ForEach-Object {"N'$_'"}) -join ','
 $trial+="IF EXISTS(SELECT 1 FROM sys.database_principals WHERE name IN($users)) THROW 51000,'Partial identity transaction leaked.',1;DROP TRIGGER IdentityFault ON DATABASE;EXEC sys.sp_executesql @trial;`n"
 $trial+=$fp.Replace('@identityPreservation','@afterPreservation')+"IF HASHBYTES('SHA2_256',@afterPreservation)<>@before THROW 51000,'Existing security metadata changed.',1;`n"
 $trial+="IF (SELECT COUNT(*) FROM sys.database_principals WHERE name IN($users) AND type='S' AND authentication_type=2)<>7 THROW 51000,'Seven contained users required.',1;`n"
 $trial+="BEGIN TRY EXEC sys.sp_executesql @trial;THROW 51000,'Existing users were adopted.',1;END TRY BEGIN CATCH IF ERROR_NUMBER()<>59805 THROW;END CATCH;`n"
 $trial|Set-Content -LiteralPath (Join-Path $phase 'trial.sql');Local-Sql (Join-Path $phase 'trial.sql')
 foreach($s in $secrets){
  $result=docker exec -e "SQLCMDPASSWORD=$($s.Secret)" $name /opt/mssql-tools18/bin/sqlcmd -S tcp:127.0.0.1,1433 -d $db -U $s.User -C -I -l 5 -b -Q "IF DB_NAME() NOT LIKE N'UntilRevokedIdentityTest[_]%' OR USER_NAME()<>N'$($s.User)' OR (SELECT COUNT(*) FROM sys.user_token)<>3 OR EXISTS(SELECT 1 FROM sys.user_token WHERE name NOT IN(N'public',N'$($s.User)',N'$($s.Role)')) THROW 51000,'Contained token membership mismatch.',1;" 2>&1
  if($LASTEXITCODE -ne 0){throw 'LOCAL_NATIVE_CONTAINED_LOGIN_FAILED'}
 }
 @{Status='PASS';Tests=@('Fault after partial creation rolls back all seven','Seven contained users commit atomically','Existing security metadata unchanged','Existing usernames rejected without adoption','Seven native contained logins have exactly user/public/sole role');ProductionConnections=0}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $phase 'report.json')
 Write-Output 'PASS: atomic rollback, seven contained users, preserved existing security, no adoption, seven native logins; disposable SQL only'
}finally{
 $sa=$null;$secrets=$null;$body=$null;$cmd=$null;$s=$null
 if($created){if($name -cnotmatch '^shale-persistent-identities-local-[a-f0-9]{32}$'){throw 'LOCAL_CLEANUP_SCOPE_REQUIRED'};$label=docker inspect --format '{{index .Config.Labels "shale.task"}}' $name;if($label -cne 'persistent-identities-disposable'){throw 'LOCAL_CLEANUP_LABEL_REQUIRED'};docker rm --force $name|Out-Null;if($LASTEXITCODE -ne 0){throw 'LOCAL_CLEANUP_FAILED'}}
}
