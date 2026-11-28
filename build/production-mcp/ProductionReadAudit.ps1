# Definitions only. No SQL, credentials or network on import.
Set-StrictMode -Version Latest
function Assert-ProductionReadAuditResult($Audit){
 foreach($name in @('ReadEvents','AllowedReads','DurableReads','WithheldReads','UnresolvedReads','EmptyDurableReads','TerminalEvents')){
  if(-not $Audit.ContainsKey($name) -or $null -eq $Audit[$name] -or [long]$Audit[$name] -lt 0){throw 'READ_AUDIT_RESULT_REQUIRED'}
 }
 if([long]$Audit.UnresolvedReads -ne 0 -or [long]$Audit.AllowedReads -ne ([long]$Audit.DurableReads+[long]$Audit.WithheldReads) -or [long]$Audit.EmptyDurableReads -gt [long]$Audit.DurableReads -or [long]$Audit.WithheldReads -gt [long]$Audit.TerminalEvents){throw 'READ_HANDOFF_QUOTA_AUDIT_MISMATCH'}
}
