#Requires -Version 7.4
param([Parameter(Mandatory)][string]$Packet,[Parameter(Mandatory)][string]$ManifestHash,[switch]$Provision)
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'UntilRevokedIdentities.ps1')
$plan=Get-UntilRevokedIdentityPlan $Packet $ManifestHash
$m=Get-Content -Raw -LiteralPath (Join-Path $Packet 'manifest.json')|ConvertFrom-Json
if((Get-FileHash -LiteralPath $PSCommandPath).Hash -cne $m.Files.'operator.ps1'){throw 'OPERATOR_CHANGED'}
. (Join-Path $Packet 'owner-helper.ps1')
. (Join-Path $Packet 'connection.ps1')
if(-not $Provision){Write-Output 'REVIEW ONLY: seven-identity packet validated. No prompt, SQL, secrets or network.';exit}
$publicPreflight=@{HealthStatus=$null;McpStatus=$null}
$phase='preflight';$status='NOT_PROVISIONED';$failure='IDENTITY_PHASE_FAILED';$errorNumbers=@();$approved=$false;$attempted=$false;$nativeVerified=0;$offVerified=$false;$preserved=$false
$owner=$null;$password=$null;$credential=$null;$ownerCredential=$null;$connection=$null;$command=$null;$reader=$null;$nativePassword=$null;$secrets=$null;$protected=$null;$cmd=$null;$s=$null;$lastRows=@()
$locks=[Collections.Generic.List[IDisposable]]::new();$nativeChecks=[Collections.Generic.List[object]]::new();$journal=[Collections.Generic.List[object]]::new()
$secretPath=Join-Path $Packet 'until-revoked-service-credentials.encrypted.json';$report=Join-Path $Packet 'operator-report.json'
if((Test-Path -LiteralPath $report) -or (Test-Path -LiteralPath $secretPath)){throw 'PRESERVE_EXISTING_RUN_NO_RETRY'}
function Event([string]$Name){
 $script:journal.Add(@{Event=$Name;Utc=[datetime]::UtcNow.ToString('o')})
 [IO.File]::WriteAllText((Join-Path $Packet 'operator-journal.json'),($script:journal.ToArray()|ConvertTo-Json -Depth 4));Write-Host $Name
}
try {
 foreach($name in @('production-mcp-installation.lock','production-mcp-inventory.lock')){$locks.Add([IO.File]::Open((Join-Path $PSScriptRoot ('../../work/'+$name)),'OpenOrCreate','ReadWrite','None'))}
 Write-Host 'PRODUCTION IDENTITIES ONLY: shale.database.windows.net / Shale; controls stay OFF.'
 Write-Host 'Creates seven NEW contained service users with their sole reviewed until-revoked approval roles. Existing users/passwords/permissions remain unchanged.'
 Write-Host 'Independent passwords are generated only after approval; a verified Windows-encrypted recovery copy is saved BEFORE SQL.'
 Write-Host ('Protected file: '+$secretPath)
 Write-Host 'No application-user changes, business data, app settings, deployment, restart, tenant enablement or MCP activation.'
 $health=Invoke-WebRequest -Uri 'https://api.myshale.com/api/health' -SkipHttpErrorCheck -TimeoutSec 30
 $mcp=Invoke-WebRequest -Uri 'https://api.myshale.com/mcp' -SkipHttpErrorCheck -TimeoutSec 30
 $publicPreflight.HealthStatus=[int]$health.StatusCode;$publicPreflight.McpStatus=[int]$mcp.StatusCode
 if([int]$health.StatusCode -ne 200 -or [int]$mcp.StatusCode -ne 404){throw 'PUBLIC_HEALTH_AND_MCP_OFF_REQUIRED'}
 $phase='credential-construction';$owner=Read-Host 'Existing PRODUCTION Shale owner brian; seven new service identities ONLY; memory only; separate approval follows read-only checks' -AsSecureString
 $ownerCredential=New-RememberedOwnerCredential $owner;$credential=$ownerCredential
 $userList=($plan.Rows|ForEach-Object {"N'$($_.ProposedNewUser)'"}) -join ','
 $roleList=($plan.Rows|ForEach-Object {"N'$($_.Role)'"}) -join ','
 $guard="IF EXISTS(SELECT 1 FROM sys.database_principals WHERE name IN($userList)) OR (SELECT COUNT(*) FROM sys.database_principals WHERE name IN($roleList) AND type='R' AND owning_principal_id=1)<>7 OR EXISTS(SELECT 1 FROM sys.database_role_members WHERE role_principal_id IN(SELECT principal_id FROM sys.database_principals WHERE name IN($roleList))) THROW 59911,'Existing user, missing role or nonempty role; reconcile, no adoption.',1;"
 $fp=[IO.File]::ReadAllText((Join-Path $Packet 'preservation.sql'));$native=[IO.File]::ReadAllText((Join-Path $Packet 'native.sql'))
 Invoke-IdentitySQL ($plan.Session+"`nGO`n"+$plan.Postcheck+"`nGO`n"+$guard+"`nGO`n"+$fp) 'read-only-identity-precheck'
 $before=@($lastRows|Where-Object {$_.PSObject.Properties.Name -contains 'PreservedMetadataFingerprint'})
 if($before.Count -ne 1 -or $before[0].PreservedMetadataFingerprint -cnotmatch '^[A-F0-9]{64}$'){throw 'PRESERVATION_FINGERPRINT_REQUIRED'}
 $before=$before[0].PreservedMetadataFingerprint;$offVerified=$true
 $phase='approval';Write-Host ('Reviewed identity packet SHA256: '+$ManifestHash)
 $clock=[Diagnostics.Stopwatch]::StartNew()
 $phrase=Read-Host 'Type PROVISION_SHALE_MCP_UNTIL_REVOKED_IDENTITIES_OFF to approve ONLY these seven new service users, encrypted retention and native verification'
 Assert-UntilRevokedIdentityApproval $phrase
 if($clock.Elapsed.TotalMinutes -gt 15){throw 'APPROVAL_WINDOW_EXPIRED'}
 $approved=$true;[void](Get-UntilRevokedIdentityPlan $Packet $ManifestHash)
 $secrets=@(New-UntilRevokedIdentitySecrets $plan $phrase)
 $protected=Save-UntilRevokedIdentitySecrets $plan $secrets $secretPath $phrase
 if(-not $protected.RoundtripVerified){throw 'SECRET_STORE_ROUNDTRIP_FAILED'}
 Event 'encrypted-recovery-verified'
 $cmd=ConvertTo-UntilRevokedIdentityCommand $plan $secrets $phrase
 Event 'identity-transaction-start';$attempted=$true
 Invoke-IdentitySQL ($plan.Session+"`nGO`n"+$cmd.Body) 'provision-seven-contained-users' $cmd.Parameters;$cmd=$null
 Event 'identity-transaction-committed'
 $mapSql="IF EXISTS(SELECT 1 FROM sys.database_principals n JOIN sys.database_principals o ON o.sid=n.sid AND o.principal_id<>n.principal_id WHERE n.name IN($userList)) THROW 59911,'Distinct SIDs required.',1;SELECT p.name AS CallerName,r.name AS RoleName,p.authentication_type AS AuthenticationType,CONVERT(varchar(64),HASHBYTES('SHA2_256',p.sid),2) AS SidFingerprint FROM sys.database_role_members m JOIN sys.database_principals r ON r.principal_id=m.role_principal_id JOIN sys.database_principals p ON p.principal_id=m.member_principal_id WHERE p.name IN($userList) ORDER BY p.name;"
 Invoke-IdentitySQL ($plan.Session+"`nGO`n"+$mapSql) 'read-only-provisioned-principals'
 $registered=@($lastRows|Where-Object {$_.PSObject.Properties.Name -contains 'SidFingerprint'})
 if($registered.Count -ne 7 -or @($registered.SidFingerprint|Select-Object -Unique).Count -ne 7){throw 'SEVEN_PRINCIPALS_REQUIRED'}
 foreach($s in $secrets){
  $expected=@($registered|Where-Object {$_.CallerName -ceq $s.User -and $_.RoleName -ceq $s.Role -and $_.AuthenticationType -eq 2})
  if($expected.Count -ne 1){throw 'PRINCIPAL_ROLE_MISMATCH'}
  $nativePassword=ConvertTo-SecureString $s.Secret -AsPlainText -Force;$nativePassword.MakeReadOnly()
  try{
   $credential=[System.Data.SqlClient.SqlCredential]::new($s.User,$nativePassword)
   Invoke-IdentitySQL $native ('native-identity-'+$s.Role)
   $identity=@($lastRows|Where-Object {$_.PSObject.Properties.Name -contains 'CallerName'})
   $tokens=@($lastRows|Where-Object {$_.PSObject.Properties.Name -contains 'TokenName'}|ForEach-Object TokenName)
   if($identity.Count -ne 1 -or $identity[0].CallerName -cne $s.User -or $identity[0].AuthenticationType -ne 2 -or $identity[0].SidFingerprint -cne $expected[0].SidFingerprint -or $tokens.Count -ne 3 -or @($tokens|Where-Object {$_ -cnotin @($s.User,'public',$s.Role)}).Count -ne 0){throw 'NATIVE_IDENTITY_MISMATCH'}
   $nativeVerified++;$nativeChecks.Add(@{Role=$s.Role;Status='PASS'});Write-Host ('Native restricted identity verified '+$nativeVerified+'/7: '+$s.Role)
  }finally{$credential=$ownerCredential;$nativePassword.Dispose();$nativePassword=$null}
 }
 Invoke-IdentitySQL ($plan.Session+"`nGO`n"+$plan.Postcheck+"`nGO`n"+$fp) 'read-only-catalog-preservation-postcheck'
 $after=@($lastRows|Where-Object {$_.PSObject.Properties.Name -contains 'PreservedMetadataFingerprint'})
 if($after.Count -ne 1 -or $after[0].PreservedMetadataFingerprint -cne $before){throw 'EXISTING_SECURITY_METADATA_CHANGED'}
 $preserved=$true;$offVerified=$true;[void](Get-UntilRevokedIdentityPlan $Packet $ManifestHash)
 Event 'native-and-catalog-postcheck-complete'
 $status='UNTIL_REVOKED_IDENTITIES_PROVISIONED_CONTROLS_OFF';$failure=$null
}catch{
 $cause=$_.Exception;while($cause -and $cause -isnot [System.Data.SqlClient.SqlException]){$cause=$cause.InnerException}
 if($cause){$errorNumbers=@($cause.Errors|ForEach-Object Number|Select-Object -Unique -First 16)}
 $safe=@('PACKET_CHANGED','OWNER_CREDENTIAL_REQUIRED','APPROVAL_WINDOW_EXPIRED','SEVEN_PRINCIPALS_REQUIRED','PRINCIPAL_ROLE_MISMATCH','NATIVE_IDENTITY_MISMATCH','SECRET_STORE_EXISTS_NO_OVERWRITE','SECRET_STORE_ROUNDTRIP_FAILED','SECRET_SHAPE_REFUSED','EXISTING_SECURITY_METADATA_CHANGED','PUBLIC_HEALTH_AND_MCP_OFF_REQUIRED','EXPLICIT_IDENTITY_APPROVAL_REQUIRED')
 if($_.Exception.Message -cin $safe){$failure=$_.Exception.Message}
 $credential=$ownerCredential
 if($attempted){$status='RECONCILIATION_REQUIRED_NO_RETRY';$offVerified=$false;if($ownerCredential){try{Invoke-IdentitySQL $plan.Session 'read-only-off-after-failure';$offVerified=$true}catch{}}}
}finally{
 if($reader){$reader.Dispose()};if($command){$command.Dispose()};if($connection){$connection.Dispose()};foreach($held in $locks){$held.Dispose()}
 $credential=$null;$ownerCredential=$null;if($owner){$owner.Dispose()};$owner=$null;$password=$null;$secrets=$null;$cmd=$null;$s=$null;$nativePassword=$null
 @{Status=$status;FailureCode=$failure;LastPhase=$phase;PublicPreflight=$publicPreflight;SqlErrorNumbers=$errorNumbers;Approved=$approved;ProvisioningAttempted=$attempted;NativeIdentitiesVerified=$nativeVerified;ExistingSecurityMetadataUnchanged=$preserved;ControlsOffVerified=$offVerified;Target='shale.database.windows.net/Shale';ManifestSHA256=$ManifestHash;ProtectedStore=$protected;ProtectedStorePath=$(if(Test-Path -LiteralPath $secretPath){$secretPath}else{$null});NativeChecks=$nativeChecks.ToArray();Journal=$journal.ToArray();NoExistingCredentialChanges=$true;NoBusinessData=$true;NoAppChanges=$true;NoDeploymentOrActivation=$true;CompletedUtc=[datetime]::UtcNow.ToString('o')}|ConvertTo-Json -Depth 7|Set-Content -LiteralPath $report
 $Error.Clear();Write-Host ('Until-revoked identities: '+$status+'; native verified '+$nativeVerified+'/7; safe code: '+$failure+'; report: '+$report)
 Write-Host 'Owner credential released. Preserve encrypted new credentials and journal. No automatic retry, rotation, configuration or activation.'
}
