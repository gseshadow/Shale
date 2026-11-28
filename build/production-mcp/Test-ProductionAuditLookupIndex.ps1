$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'ProductionAuditLookupIndex.ps1')
$script:reads=0;$script:writes=0;$script:events=@();$script:state=@{ControlsOff=$true;SchemaKeysValid=$true;IndexPresent=$false;IndexExact=$true;ModuleFingerprint='SAME_REVIEWED_MODULE'}
$read={$script:reads++;return [pscustomobject]$script:state};$write={$script:writes++;$script:state.IndexPresent=$true};$record={param($s)$script:events+=$s}
function Refuses([scriptblock]$Action,[string]$Expected){$caught=$false;try{&$Action|Out-Null}catch{if($_.Exception.Message -cne $Expected){throw};$caught=$true};if(-not $caught){throw 'EXPECTED_REFUSAL_MISSING'}}
Refuses {Invoke-ApprovedAuditLookupIndex 'yes' $read $write $record} 'EXACT_AUDIT_INDEX_APPROVAL_REQUIRED'
if($script:reads -ne 0 -or $script:writes -ne 0){throw 'CALLBACK_BEFORE_APPROVAL'}
$phrase='INSTALL_SHALE_MCP_AUDIT_LOOKUP_INDEX_OFF'
foreach($key in @('ControlsOff','SchemaKeysValid')){$script:state[$key]=$false;Refuses {Invoke-ApprovedAuditLookupIndex $phrase $read $write $record} 'AUDIT_INDEX_BASELINE_DRIFT';$script:state[$key]=$true}
$script:state.IndexPresent=$true;Refuses {Invoke-ApprovedAuditLookupIndex $phrase $read $write $record} 'AUDIT_INDEX_BASELINE_DRIFT';$script:state.IndexPresent=$false
$r=Invoke-ApprovedAuditLookupIndex $phrase $read $write $record
if($r.Status -cne 'INDEX_CREATED_CATALOG_VERIFIED_CONTROLS_OFF' -or $script:writes -ne 1){throw 'EXACT_ONE_CREATE_REQUIRED'}
$script:state.IndexPresent=$false;$script:state.IndexExact=$false
Refuses {Invoke-ApprovedAuditLookupIndex $phrase $read $write $record} 'AUDIT_INDEX_POSTCHECK_UNCONFIRMED'
$script:state.IndexPresent=$false;$script:state.IndexExact=$true;$script:writes=0
Refuses {Invoke-ApprovedAuditLookupIndex $phrase $read {$script:writes++;throw 'ACK_LOST'} $record} 'ACK_LOST'
if($script:writes -ne 1){throw 'UNKNOWN_CREATE_RETRIED'}
@{Status='PASS';ApprovalAndDriftCases=7;NoNetworkOrSql=$true;NoRetryOrDrop=$true}|ConvertTo-Json

