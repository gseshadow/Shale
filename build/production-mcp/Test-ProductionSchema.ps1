# Offline control-flow tests only. Execute callbacks never connect to SQL.
param([Parameter(Mandatory)][string]$PacketDirectory,[Parameter(Mandatory)][string]$ManifestHash,[Parameter(Mandatory)][string]$HashListHash)
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'ProductionSchema.ps1')
$plan=Get-ProductionSchemaPlan $PacketDirectory $ManifestHash $HashListHash
if($plan.Stages.Count -ne 8){throw 'EXPECTED_EIGHT_STAGES'}
$script:calls=0;$script:events=0
$fake={param($sql,$name) $script:calls++;if($name -ne 'readonly-postcheck' -and ($sql -notmatch 'DECLARE @ProductionSqlApproved bit=1;' -or $sql -match 'DECLARE @ProductionSqlApproved bit=0;')){throw 'APPROVAL_NOT_APPLIED_IN_MEMORY'}}
$journal={param($kind,$name,$count) $script:events++}
foreach($wrong in @('','yes','INSTALL_SHALE_MCP_PRODUCTION_SCHEMA_OFF ')){
 $refused=$false
 try {Invoke-ApprovedProductionSchemaPlan $plan $wrong $fake $journal}catch{if($_.Exception.Message -cne 'EXPLICIT_SCHEMA_APPROVAL_REQUIRED'){throw};$refused=$true}
 if(-not $refused -or $script:calls -ne 0 -or $script:events -ne 0){throw 'UNAPPROVED_SQL_CALLBACK_EXECUTED'}
}
Invoke-ApprovedProductionSchemaPlan $plan 'INSTALL_SHALE_MCP_PRODUCTION_SCHEMA_OFF' $fake $journal
if($script:calls -ne 9 -or $script:events -ne 17){throw 'APPROVED_PLAN_ORDER_FAILED'}
if(@($plan.Stages|Where-Object {$_.Source -notmatch 'DECLARE @ProductionSqlApproved bit=0;'}).Count){throw 'SEALED_PLAN_WAS_MUTATED'}
$script:calls=0;$script:events=0
$fault={param($sql,$name) $script:calls++;if($script:calls -eq 3){throw 'SYNTHETIC_SQL_FAILURE'}}
$failed=$false
try{Invoke-ApprovedProductionSchemaPlan $plan 'INSTALL_SHALE_MCP_PRODUCTION_SCHEMA_OFF' $fault $journal}catch{if($_.Exception.Message -cne 'SYNTHETIC_SQL_FAILURE'){throw};$failed=$true}
if(-not $failed -or $script:calls -ne 3){throw 'FAILURE_DID_NOT_STOP_PLAN'}
$bad=[pscustomobject]@{Stages=@([pscustomobject]@{Name='09-identities.template.sql';Source='no SQL'});Postcheck=''}
$script:calls=0;$refused=$false
try{Invoke-ApprovedProductionSchemaPlan $bad 'INSTALL_SHALE_MCP_PRODUCTION_SCHEMA_OFF' $fake $journal}catch{if($_.Exception.Message -cne 'SCHEMA_STAGE_REFUSED'){throw};$refused=$true}
if(-not $refused -or $script:calls -ne 0){throw 'IDENTITY_STAGE_WAS_NOT_REFUSED'}
[pscustomobject]@{Status='PASS';Checks=@('Packet integrity','All eight sources parse','No callback before exact approval','Ordered approved stages and postcheck','Sealed sources unchanged','Failure stops without retry','Identity stage refused');SqlConnections=0}|ConvertTo-Json
