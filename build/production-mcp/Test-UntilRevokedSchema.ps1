# Offline controller tests. Execute delegates are recording stubs; no SQL/Azure connection.
param([string]$Packet = (Join-Path $PSScriptRoot '../../work/production-mcp-remembered-connection/approval-lifetime-correction/schema-review-20261127'))
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'UntilRevokedSchema.ps1')
$hash=(Get-FileHash -LiteralPath (Join-Path $packet 'manifest.json')).Hash
$plan=Get-UntilRevokedSchemaPlan $packet $hash
$script:executed=[Collections.Generic.List[string]]::new();$script:events=[Collections.Generic.List[string]]::new()
$execute={param($body,$name)if(-not $body.Contains('Fixed production target')){throw 'MISSING_TARGET_GUARD'};$script:executed.Add($name)}
$event={param($name)$script:events.Add($name)}
try{Invoke-UntilRevokedSchemaPlan $plan 'wrong' $execute $event;throw 'WRONG_GATE_ACCEPTED'}catch{if($_.Exception.Message -cne 'EXPLICIT_UNTIL_REVOKED_SCHEMA_APPROVAL_REQUIRED'){throw}}
if($executed.Count -ne 0){throw 'UNAPPROVED_EXECUTION'}
Invoke-UntilRevokedSchemaPlan $plan 'INSTALL_SHALE_MCP_UNTIL_REVOKED_SCHEMA_OFF' $execute $event
if(($executed -join ',') -cne 'schema-install,read-only-postcheck' -or ($events -join ',') -cne 'schema-start,schema-committed,postcheck-complete'){throw 'PHASE_ORDER_CHANGED'}
$script:executed.Clear();$script:events.Clear()
try{Invoke-UntilRevokedSchemaPlan $plan 'INSTALL_SHALE_MCP_UNTIL_REVOKED_SCHEMA_OFF' {param($body,$name)throw 'SYNTHETIC_UNCERTAIN_SQL_RESULT'} $event;throw 'FAILURE_IGNORED'}catch{if($_.Exception.Message -cne 'SYNTHETIC_UNCERTAIN_SQL_RESULT'){throw}}
if(($events -join ',') -cne 'schema-start'){throw 'UNCERTAIN_RESULT_CONTINUED'}
try{Get-UntilRevokedSchemaPlan $packet ('0'*64)|Out-Null;throw 'BAD_HASH_ACCEPTED'}catch{if($_.Exception.Message -cne 'PACKET_CHANGED'){throw}}
Write-Output 'PASS: fixed packet, approval, phase order, stop on uncertainty, changed manifest rejected; no network or SQL'

# Real driver credential construction, deliberately no connection.Open or real password.
$synthetic=ConvertTo-SecureString 'synthetic-local-fixture-not-real' -AsPlainText -Force
try {
 if($synthetic.IsReadOnly()){throw 'MUTABLE_FIXTURE_REQUIRED'}
 $credential=New-RememberedOwnerCredential $synthetic
 if(-not $synthetic.IsReadOnly() -or $credential.UserId -cne 'brian' -or -not $credential.Password.IsReadOnly()){throw 'OWNER_CREDENTIAL_NOT_READY'}
 $again=New-RememberedOwnerCredential $synthetic
 if($again.UserId -cne 'brian'){throw 'READONLY_INPUT_FAILED'}
}finally{$credential=$null;$again=$null;$synthetic.Dispose()}
$empty=[Security.SecureString]::new()
try{try{New-RememberedOwnerCredential $empty;throw 'EMPTY_PASSWORD_ACCEPTED'}catch{if($_.Exception.Message -cne 'OWNER_CREDENTIAL_REQUIRED'){throw}}}finally{$empty.Dispose()}
Write-Output 'PASS: real SqlCredential construction from mutable and read-only synthetic inputs; empty input rejected; no SQL connection'
