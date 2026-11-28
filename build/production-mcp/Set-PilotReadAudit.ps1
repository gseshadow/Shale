param([Parameter(Mandatory)][string]$Phase)
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../work'))+[IO.Path]::DirectorySeparatorChar
$full=[IO.Path]::GetFullPath($Phase)
if(-not $full.StartsWith($root,[StringComparison]::OrdinalIgnoreCase) -or ((Get-Item -LiteralPath $full).Attributes -band [IO.FileAttributes]::ReparsePoint)){throw 'PILOT_STAGING_SCOPE_REFUSED'}
foreach($name in @('report.json','journal.json')){if(Test-Path -LiteralPath (Join-Path $full $name)){throw 'PRESERVED_PILOT_NO_REWRITE'}}
$file=Join-Path $full 'Start-ProductionHermes.ps1';$source=[IO.File]::ReadAllText($file)
$old='if([long]$audit[''AllowedReads''] -ne [long]$audit[''DurableReads'']){throw ''READ_HANDOFF_QUOTA_AUDIT_MISMATCH''}'
if($source.Split($old,[StringSplitOptions]::None).Length -ne 2){throw 'PILOT_AUDIT_ANCHOR_REQUIRED'}
$anchor='. (Join-Path $PSScriptRoot ''ProductionPilot.ps1'')'
if($source.Split($anchor,[StringSplitOptions]::None).Length -ne 2){throw 'PILOT_IMPORT_ANCHOR_REQUIRED'}
$pins=@(Get-Content -Raw -LiteralPath (Join-Path $full 'pinned-files.json')|ConvertFrom-Json)
foreach($pin in $pins){if((Get-FileHash -LiteralPath $pin.Path).Hash -cne $pin.SHA256){throw 'PILOT_INPUT_DRIFT_BEFORE_STAGING'}}
$source=$source.Replace($anchor,$anchor+"`n"+'. (Join-Path $PSScriptRoot ''ProductionReadAudit.ps1'')').Replace($old,'Assert-ProductionReadAuditResult $audit')
$summary='DECLARE @AccessEnd bigint=NULL;'+[IO.File]::ReadAllText((Join-Path $PSScriptRoot 'ProductionReadAudit.sql'))
[IO.File]::WriteAllText($file,$source)
[IO.File]::WriteAllText((Join-Path $full 'sql/audit-summary.sql'),$summary)
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'ProductionReadAudit.ps1') -Destination (Join-Path $full 'ProductionReadAudit.ps1')
foreach($pin in $pins){if($pin.Path -cin @($file,(Join-Path $full 'sql/audit-summary.sql'))){$pin.SHA256=(Get-FileHash -LiteralPath $pin.Path).Hash}} 
$pins+=@{Path=(Join-Path $full 'ProductionReadAudit.ps1');SHA256=(Get-FileHash -LiteralPath (Join-Path $full 'ProductionReadAudit.ps1')).Hash}
$pins|ConvertTo-Json -Depth 5|Set-Content -LiteralPath (Join-Path $full 'pinned-files.json')
Write-Output 'UNSTARTED_PILOT_READ_AUDIT_UPDATED'

