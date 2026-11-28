# Definitions only. Dot-sourcing never connects to SQL or Azure.
Set-StrictMode -Version Latest
function Expand-SchemaSource([string]$Path,[string[]]$Stack,[string]$Root){
  $full=[IO.Path]::GetFullPath($Path)
  if(-not $full.StartsWith($root+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase) -or $Stack -contains $full){throw 'INCLUDE_REFUSED'}
  $next=@($Stack)+@($full)
  return [regex]::Replace([IO.File]::ReadAllText($full),'(?m)^:r ([A-Za-z0-9_./-]+)\s*$',{param($m) Expand-SchemaSource (Join-Path $Root $m.Groups[1].Value) $next $Root}.GetNewClosure())
 }

function Get-ProductionSchemaPlan([string]$Packet,[string]$ManifestHash,[string]$HashListHash) {
 $root=[IO.Path]::GetFullPath($Packet)
 $work=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../work'))+[IO.Path]::DirectorySeparatorChar
 if(-not $root.StartsWith($work,[StringComparison]::OrdinalIgnoreCase)){throw 'PACKET_OUTSIDE_WORK'}
 if((Get-FileHash -LiteralPath (Join-Path $root 'manifest.json')).Hash -cne $ManifestHash -or
    (Get-FileHash -LiteralPath (Join-Path $root 'sha256.json')).Hash -cne $HashListHash){throw 'PACKET_CHANGED'}
 $manifest=Get-Content -LiteralPath (Join-Path $root 'manifest.json') -Raw|ConvertFrom-Json
 if($manifest.Status -cne 'PREPARED_NOT_AUTHORIZED' -or $manifest.ProductionSqlTarget -cne 'shale.database.windows.net/Shale'){throw 'PRODUCTION_PACKET_REQUIRED'}
 $hashes=@(Get-Content -LiteralPath (Join-Path $root 'sha256.json') -Raw|ConvertFrom-Json)
 foreach($entry in $hashes){
  $full=[IO.Path]::GetFullPath((Join-Path $root $entry.File))
  if(-not $full.StartsWith($root+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase) -or
     ((Get-Item -LiteralPath $full).Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0 -or
     (Get-FileHash -LiteralPath $full).Hash -cne $entry.SHA256){throw 'PACKET_CHANGED'}
 }
 $parser=Join-Path $PSScriptRoot '../azure-mcp-acceptance/CleanSql.cs'
 if(-not ('CleanSql' -as [type])){Add-Type -Path $parser}
 $stages=[Collections.Generic.List[object]]::new()
 foreach($file in @('01a-bridge-new-only.sql','02-registry.sql','03-proof.sql','04-oauth.sql','05-reviewer.sql','06-onboarding.sql','07-external.sql','08-dcr.sql')){
  $source=Expand-SchemaSource (Join-Path $root ('sql/'+$file)) @() $root
  if([regex]::Matches($source,'DECLARE @ProductionSqlApproved bit=0;').Count -ne 1){throw 'APPROVAL_ANCHOR_CHANGED'}
  [void][CleanSql]::Batches($source)
  $stages.Add([pscustomobject]@{Name=$file;Source=$source})
 }
 $postcheck=Expand-SchemaSource (Join-Path $root 'sql/10-readonly-postcheck.sql') @() $root
 [void][CleanSql]::Batches($postcheck)
 return [pscustomobject]@{Packet=$root;ManifestHash=$ManifestHash;HashListHash=$HashListHash;Stages=$stages.ToArray();Postcheck=$postcheck;Session=[IO.File]::ReadAllText((Join-Path $root 'sql/session.sql'))}
}
function Invoke-ApprovedProductionSchemaPlan($Plan,[string]$Approval,[scriptblock]$Execute,[scriptblock]$Event) {
 if($Approval -cne 'INSTALL_SHALE_MCP_PRODUCTION_SCHEMA_OFF'){throw 'EXPLICIT_SCHEMA_APPROVAL_REQUIRED'}
 $expected=@('01a-bridge-new-only.sql','02-registry.sql','03-proof.sql','04-oauth.sql','05-reviewer.sql','06-onboarding.sql','07-external.sql','08-dcr.sql')
 if($Plan.Stages.Count -ne $expected.Count){throw 'SCHEMA_STAGE_REFUSED'}
 for($n=0;$n -lt $expected.Count;$n++){
  if($Plan.Stages[$n].Name -cne $expected[$n]){throw 'SCHEMA_STAGE_REFUSED'}
  if([regex]::Matches($Plan.Stages[$n].Source,'DECLARE @ProductionSqlApproved bit=0;').Count -ne 1){throw 'APPROVAL_ANCHOR_CHANGED'}
 }
 $index=0
 foreach($stage in $Plan.Stages){
  if($stage.Name -cnotin @('01a-bridge-new-only.sql','02-registry.sql','03-proof.sql','04-oauth.sql','05-reviewer.sql','06-onboarding.sql','07-external.sql','08-dcr.sql')){throw 'SCHEMA_STAGE_REFUSED'}
  $body=$stage.Source.Replace('DECLARE @ProductionSqlApproved bit=0;','DECLARE @ProductionSqlApproved bit=1;')
  if($body -ceq $stage.Source){throw 'APPROVAL_ANCHOR_CHANGED'}
  & $Event 'stage-start' $stage.Name $index
  & $Execute $body $stage.Name
  $index++
  & $Event 'stage-complete' $stage.Name $index
 }
 & $Execute $Plan.Postcheck 'readonly-postcheck'
 & $Event 'postcheck-complete' 'readonly-postcheck' $index
}
