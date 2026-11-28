#Requires -Version 7.4
param([Parameter(Mandatory)][string]$Packet,[Parameter(Mandatory)][string]$ManifestHash,[switch]$Install)
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'UntilRevokedSchema.ps1')
$plan=Get-UntilRevokedSchemaPlan $Packet $ManifestHash
if(-not $Install){Write-Output 'REVIEW ONLY: packet validated. No network or SQL; -Install is required for private owner prompt and separate approval.';exit}
$credential=$null;$owner=$null;$status='NOT_INSTALLED';$phase='preflight';$approved=$false;$attempted=$false;$off=$false;$failureCode=$null;$sqlNumbers=@();$events=[Collections.Generic.List[object]]::new()
$report=Join-Path $Packet 'operator-report.json'
if(Test-Path -LiteralPath $report){throw 'PRESERVE_EXISTING_RUN_NO_RETRY'}
function Execute-Owner([string]$Body,[string]$Name){
 $script:phase=$Name
 $b=[System.Data.SqlClient.SqlConnectionStringBuilder]::new();$b['Data Source']='tcp:shale.database.windows.net,1433';$b['Initial Catalog']='Shale';$b['Encrypt']=$true;$b['TrustServerCertificate']=$false;$b['Pooling']=$false;$b['MultipleActiveResultSets']=$false;$b['ConnectRetryCount']=0;$b['Connect Timeout']=30;$b['Application Name']='Shale until-revoked schema OFF'
 $c=[System.Data.SqlClient.SqlConnection]::new($b.ConnectionString,$script:credential)
 try{$c.Open();foreach($part in [CleanSql]::Batches($Body)){
  $command=$c.CreateCommand();$command.CommandTimeout=600;$command.CommandText=$part
  try{$r=$command.ExecuteReader();try{do{while($r.Read()){
   for($n=0;$n -lt $r.FieldCount;$n++){if($r.GetName($n) -cmatch 'FindingCount$' -and ($r.IsDBNull($n) -or [long]$r.GetValue($n) -ne 0)){throw 'CATALOG_FINDINGS_PRESENT'}}
  }}while($r.NextResult())}finally{$r.Dispose()}}finally{$command.Dispose()}
 }}finally{$c.Dispose()}
}
function Event([string]$Name){
 $script:events.Add(@{Event=$Name;Utc=[datetime]::UtcNow.ToString('o')})
 [IO.File]::WriteAllText((Join-Path $Packet 'operator-journal.json'),($script:events.ToArray()|ConvertTo-Json -Depth 4))
 Write-Host $Name
}
try{
 Write-Host 'PRODUCTION SCHEMA ONLY: Shale. Additive until-revoked approval objects and seven EMPTY capability roles; controls stay OFF.'
 Write-Host 'No user/password changes, business data, settings, deployment, restart or activation. No automatic retry or drop.'
 $health=Invoke-WebRequest -Uri 'https://api.myshale.com/api/health' -SkipHttpErrorCheck -TimeoutSec 30
 $mcp=Invoke-WebRequest -Uri 'https://api.myshale.com/mcp' -SkipHttpErrorCheck -TimeoutSec 30
 if([int]$health.StatusCode -ne 200 -or [int]$mcp.StatusCode -ne 404){throw 'PUBLIC_HEALTH_AND_MCP_OFF_REQUIRED'}
 $owner=Read-Host 'Existing PRODUCTION Shale owner brian; schema ONLY; memory only; separate approval follows read-only checks' -AsSecureString
 $phase='credential-construction'
 $credential=New-RememberedOwnerCredential $owner
 Execute-Owner ($plan.Session+"`nGO`nIF EXISTS(SELECT 1 FROM sys.objects WHERE schema_id=SCHEMA_ID(N'dbo') AND (name LIKE N'AiPersistent%' OR name LIKE N'AiUntilRevoked%')) THROW 59800,'Reconcile existing until-revoked installation; no retry.',1;") 'read-only-target-off-absence'
 $script:off=$true
 Write-Host ('Reviewed packet SHA256: '+$ManifestHash)
 Write-Host 'One schema transaction; a connection loss requires catalog reconciliation. No automatic retry or schema removal.'
 $clock=[Diagnostics.Stopwatch]::StartNew()
 $answer=Read-Host 'Type INSTALL_SHALE_MCP_UNTIL_REVOKED_SCHEMA_OFF to approve ONLY this schema installation with serving OFF'
 if($clock.Elapsed.TotalMinutes -gt 15){throw 'APPROVAL_EXPIRED'}
 if($answer -cne 'INSTALL_SHALE_MCP_UNTIL_REVOKED_SCHEMA_OFF'){throw 'EXPLICIT_UNTIL_REVOKED_SCHEMA_APPROVAL_REQUIRED'}
 $approved=$true
 Invoke-UntilRevokedSchemaPlan $plan $answer {param($body,$name)$script:attempted=$true;Execute-Owner $body $name} {param($name)Event $name}
 $status='UNTIL_REVOKED_SCHEMA_INSTALLED_CONTROLS_OFF';$off=$true
}catch{
 $failureCode=switch($phase){'credential-construction'{'OWNER_CREDENTIAL_CONSTRUCTION_FAILED'} 'preflight'{'PUBLIC_PREFLIGHT_FAILED'} default{'SCHEMA_PHASE_FAILED'}}
 $cause=$_.Exception;while($cause -and $cause -isnot [System.Data.SqlClient.SqlException]){$cause=$cause.InnerException}
 if($cause){$failureCode='SQL_PHASE_FAILED';$sqlNumbers=@($cause.Errors|ForEach-Object Number|Select-Object -Unique -First 16)}
 if($attempted){$status='RECONCILIATION_REQUIRED_NO_RETRY';$off=$false;if($credential){try{Execute-Owner $plan.Session 'read-only-off-after-failure';$off=$true}catch{}}}
 else{$status='NOT_INSTALLED'}
}finally{
 $credential=$null;if($owner){$owner.Dispose();$owner=$null}
 @{Status=$status;FailureCode=$failureCode;Target='shale.database.windows.net/Shale';ManifestSHA256=$ManifestHash;Approved=$approved;MutationAttempted=$attempted;LastPhase=$phase;SqlErrorNumbers=$sqlNumbers;ControlsOffVerified=$off;Events=$events.ToArray();NoBusinessData=$true;NoUserOrPasswordChanges=$true;NoApplicationChanges=$true;CompletedUtc=[datetime]::UtcNow.ToString('o')}|ConvertTo-Json -Depth 6|Set-Content -LiteralPath $report
 Write-Host ('Remembered schema: '+$status+'; safe code: '+$failureCode+'; report: '+$report)
 Write-Host 'Owner credential released. No automatic continuation, retry or activation.'
}


