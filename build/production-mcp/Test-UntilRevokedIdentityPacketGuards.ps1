param([Parameter(Mandatory)][string]$Packet,[Parameter(Mandatory)][string]$ManifestHash)
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'UntilRevokedIdentities.ps1')
$original=Get-UntilRevokedIdentityPlan $Packet $ManifestHash
$root=Join-Path $Packet ('invalid-packet-fixtures-'+[guid]::NewGuid().ToString('N'));[void][IO.Directory]::CreateDirectory($root)
$checks=[Collections.Generic.List[string]]::new()
function Refused([string]$Name,[string]$Expected,[scriptblock]$Action){
 try{& $Action;throw 'INVALID_PACKET_ACCEPTED'}catch{if($_.Exception.Message -cne $Expected){throw}}
 $checks.Add($Name)
}
Refused 'Incorrect manifest hash rejected' 'PACKET_CHANGED' {Get-UntilRevokedIdentityPlan $Packet ('0'*64)|Out-Null}
foreach($scenario in @('incomplete-schema','unknown-role','missing-user','duplicate-user','modified-file')){
 $trial=Join-Path $root $scenario;[void][IO.Directory]::CreateDirectory($trial)
 $manifest=Get-Content -Raw -LiteralPath (Join-Path $Packet 'manifest.json')|ConvertFrom-Json
 foreach($entry in $manifest.Files.PSObject.Properties){Copy-Item -LiteralPath (Join-Path $Packet $entry.Name) -Destination (Join-Path $trial $entry.Name)}
 $expected='IDENTITY_PLAN_REFUSED'
 if($scenario -ceq 'incomplete-schema'){
  $schema=Get-Content -Raw -LiteralPath (Join-Path $trial 'schema-report.json')|ConvertFrom-Json;$schema.Status='NOT_INSTALLED';$schema|ConvertTo-Json -Depth 8|Set-Content -LiteralPath (Join-Path $trial 'schema-report.json');$expected='COMPLETED_SCHEMA_REQUIRED'
 }elseif($scenario -ceq 'modified-file'){
  Add-Content -LiteralPath (Join-Path $trial 'native.sql') -Value '-- synthetic unpinned mutation';$expected='PACKET_CHANGED'
 }else{
  $rows=@(Get-Content -Raw -LiteralPath (Join-Path $trial 'identities.json')|ConvertFrom-Json)
  if($scenario -ceq 'unknown-role'){$rows[0].Role='UnapprovedRole'}
  if($scenario -ceq 'missing-user'){$rows=@($rows|Select-Object -SkipLast 1);$expected='SEVEN_FIXED_IDENTITIES_REQUIRED'}
  if($scenario -ceq 'duplicate-user'){$rows[1].ProposedNewUser=$rows[0].ProposedNewUser;$expected='SEVEN_FIXED_IDENTITIES_REQUIRED'}
  $rows|ConvertTo-Json -Depth 4|Set-Content -LiteralPath (Join-Path $trial 'identities.json')
 }
 if($scenario -cne 'modified-file'){foreach($entry in $manifest.Files.PSObject.Properties){$manifest.Files.($entry.Name)=(Get-FileHash -LiteralPath (Join-Path $trial $entry.Name)).Hash}}
 $manifest|ConvertTo-Json -Depth 8|Set-Content -LiteralPath (Join-Path $trial 'manifest.json')
 $testHash=(Get-FileHash -LiteralPath (Join-Path $trial 'manifest.json')).Hash
 Refused $scenario $expected {Get-UntilRevokedIdentityPlan $trial $testHash|Out-Null}
}
@{Status='PASS';Checks=$checks.ToArray();SqlConnections=0;GeneratedCredentials=0;ProductionChanges=$false}|ConvertTo-Json -Depth 4|Tee-Object -FilePath (Join-Path $root 'report.json')
