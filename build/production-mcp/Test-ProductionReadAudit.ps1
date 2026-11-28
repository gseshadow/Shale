$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'ProductionReadAudit.ps1')
function Good {return @{ReadEvents=8;AllowedReads=6;DurableReads=5;EmptyDurableReads=1;WithheldReads=1;UnresolvedReads=0;TerminalEvents=1}}
Assert-ProductionReadAuditResult (Good)
$assertions=1
foreach($key in @('ReadEvents','AllowedReads','DurableReads','EmptyDurableReads','WithheldReads','UnresolvedReads','TerminalEvents')){
 $v=Good;$v.Remove($key);$caught=$false;try{Assert-ProductionReadAuditResult $v}catch{$caught=$true};if(-not $caught){throw 'MISSING_FIELD_ACCEPTED'};$assertions++
 $v=Good;$v[$key]=-1;$caught=$false;try{Assert-ProductionReadAuditResult $v}catch{$caught=$true};if(-not $caught){throw 'NEGATIVE_COUNT_ACCEPTED'};$assertions++
}
foreach($case in @(@{UnresolvedReads=1},@{AllowedReads=7},@{EmptyDurableReads=6},@{TerminalEvents=0})){
 $v=Good;foreach($key in $case.Keys){$v[$key]=$case[$key]};$caught=$false;try{Assert-ProductionReadAuditResult $v}catch{$caught=$true};if(-not $caught){throw 'INCOMPLETE_AUDIT_ACCEPTED'};$assertions++
}
@{Status='PASS';Assertions=$assertions;NoNetworkOrSql=$true}|ConvertTo-Json
