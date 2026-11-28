$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
$repo='C:\Eclipse\Workspace\shale-parent';$root=Join-Path $repo ('work/production-mcp-audit-performance-preparation/staging-'+[guid]::NewGuid().ToString('N'));New-Item -ItemType Directory -Path (Join-Path $root 'sql') -Force|Out-Null
Copy-Item -LiteralPath (Join-Path $repo 'work/production-mcp-hermes-4382eb3c45fa4b22baae7bed8f2d9378/Start-ProductionHermes.ps1') -Destination $root
Copy-Item -LiteralPath (Join-Path $repo 'work/production-mcp-hermes-4382eb3c45fa4b22baae7bed8f2d9378/sql/audit-summary.sql') -Destination (Join-Path $root 'sql/audit-summary.sql')
$pins=@();foreach($name in @('Start-ProductionHermes.ps1','sql/audit-summary.sql')){$p=Join-Path $root $name;$pins+=@{Path=$p;SHA256=(Get-FileHash -LiteralPath $p).Hash}};$pins|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $root 'pinned-files.json')
& (Join-Path $repo 'build/production-mcp/Set-PilotReadAudit.ps1') -Phase $root
$source=Get-Content -Raw -LiteralPath (Join-Path $root 'Start-ProductionHermes.ps1');if($source -notmatch 'Assert-ProductionReadAuditResult \$audit' -or -not(Test-Path -LiteralPath (Join-Path $root 'ProductionReadAudit.ps1'))){throw 'STAGING_INCOMPLETE'}
foreach($p in (Get-Content -Raw -LiteralPath (Join-Path $root 'pinned-files.json')|ConvertFrom-Json)){if((Get-FileHash -LiteralPath $p.Path).Hash -cne $p.SHA256){throw 'STAGED_PIN_INVALID'}}
'{}'|Set-Content -LiteralPath (Join-Path $root 'report.json');$hash=(Get-FileHash -LiteralPath (Join-Path $root 'Start-ProductionHermes.ps1')).Hash;$caught=$false
try{& (Join-Path $repo 'build/production-mcp/Set-PilotReadAudit.ps1') -Phase $root}catch{if($_.Exception.Message -cne 'PRESERVED_PILOT_NO_REWRITE'){throw};$caught=$true}
if(-not $caught -or (Get-FileHash -LiteralPath (Join-Path $root 'Start-ProductionHermes.ps1')).Hash -cne $hash){throw 'FINISHED_PILOT_REWRITTEN'}
@{Status='PASS';UpdateAndPinCheck='PASS';PreservedReportRefusal='PASS';NoProductionChanges=$true}|ConvertTo-Json
