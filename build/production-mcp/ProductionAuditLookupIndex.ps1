# Definitions only; no side effects on import.
Set-StrictMode -Version Latest
function Invoke-ApprovedAuditLookupIndex([string]$Approval,[scriptblock]$Read,[scriptblock]$Create,[scriptblock]$Record){
 if($Approval -cne 'INSTALL_SHALE_MCP_AUDIT_LOOKUP_INDEX_OFF'){throw 'EXACT_AUDIT_INDEX_APPROVAL_REQUIRED'}
 $before=& $Read
 if(-not $before.ControlsOff -or -not $before.SchemaKeysValid -or $before.IndexPresent){throw 'AUDIT_INDEX_BASELINE_DRIFT'}
 & $Record 'INDEX_CREATE_ATTEMPTING'
 & $Create
 $after=& $Read
 if(-not $after.ControlsOff -or -not $after.SchemaKeysValid -or -not $after.IndexPresent -or -not $after.IndexExact -or $before.ModuleFingerprint -cne $after.ModuleFingerprint){throw 'AUDIT_INDEX_POSTCHECK_UNCONFIRMED'}
 & $Record 'INDEX_CREATED_CATALOG_VERIFIED_CONTROLS_OFF'
 return @{Status='INDEX_CREATED_CATALOG_VERIFIED_CONTROLS_OFF';NoActivation=$true;NoAutomaticDropOrRetry=$true}
}

