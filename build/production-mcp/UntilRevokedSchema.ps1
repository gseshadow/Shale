# Definitions only; import does not connect, prompt, or mutate.
Set-StrictMode -Version Latest
function Get-UntilRevokedSchemaPlan([string]$Packet,[string]$ManifestHash) {
 $root=[IO.Path]::GetFullPath($Packet);$work=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../work'))+[IO.Path]::DirectorySeparatorChar
 if(-not $root.StartsWith($work,[StringComparison]::OrdinalIgnoreCase) -or (Get-Item -LiteralPath $root).Attributes -band [IO.FileAttributes]::ReparsePoint){throw 'PACKET_SCOPE_REQUIRED'}
 if((Get-FileHash -LiteralPath (Join-Path $root 'manifest.json')).Hash -cne $ManifestHash){throw 'PACKET_CHANGED'}
 $m=Get-Content -Raw -LiteralPath (Join-Path $root 'manifest.json')|ConvertFrom-Json
 if($m.Status -cne 'PREPARED_NOT_AUTHORIZED' -or $m.Target -cne 'shale.database.windows.net/Shale' -or $m.Gate -cne 'INSTALL_SHALE_MCP_UNTIL_REVOKED_SCHEMA_OFF'){throw 'EXACT_SCOPE_REQUIRED'}
 $expected=@('install.sql','verify.sql','source-manifest.json','controller.ps1','operator.ps1','CleanSql.cs','session.sql')
 if(@($m.Files.PSObject.Properties).Count -ne $expected.Count){throw 'PACKET_CHANGED'}
 foreach($name in $expected){
  $full=Join-Path $root $name
  if(-not ($m.Files.PSObject.Properties.Name -ccontains $name) -or (Get-Item -LiteralPath $full).Attributes -band [IO.FileAttributes]::ReparsePoint -or (Get-FileHash -LiteralPath $full).Hash -cne $m.Files.$name){throw 'PACKET_CHANGED'}
 }
 if((Get-FileHash -LiteralPath $PSCommandPath).Hash -cne $m.Files.'controller.ps1'){throw 'CONTROLLER_CHANGED'}
 if(-not ('CleanSql' -as [type])){Add-Type -Path (Join-Path $root 'CleanSql.cs')}
 $install=[IO.File]::ReadAllText((Join-Path $root 'install.sql'));$verify=[IO.File]::ReadAllText((Join-Path $root 'verify.sql'));$session=[IO.File]::ReadAllText((Join-Path $root 'session.sql'))
 [void][CleanSql]::Batches($install);[void][CleanSql]::Batches($verify);[void][CleanSql]::Batches($session)
 return [pscustomobject]@{Packet=$root;Hash=$ManifestHash;Session=$session;Install=$install;Verify=$verify}
}
function Invoke-UntilRevokedSchemaPlan($Plan,[string]$Approval,[scriptblock]$Execute,[scriptblock]$Event){
 if($Approval -cne 'INSTALL_SHALE_MCP_UNTIL_REVOKED_SCHEMA_OFF'){throw 'EXPLICIT_UNTIL_REVOKED_SCHEMA_APPROVAL_REQUIRED'}
 $fresh=Get-UntilRevokedSchemaPlan $Plan.Packet $Plan.Hash
 & $Event 'schema-start'
 & $Execute ($fresh.Session+"`nGO`n"+$fresh.Install) 'schema-install'
 & $Event 'schema-committed'
 & $Execute ($fresh.Session+"`nGO`n"+$fresh.Verify) 'read-only-postcheck'
 & $Event 'postcheck-complete'
}

function New-RememberedOwnerCredential([Security.SecureString]$Password){
 if($null -eq $Password -or $Password.Length -eq 0){throw 'OWNER_CREDENTIAL_REQUIRED'}
 if(-not $Password.IsReadOnly()){$Password.MakeReadOnly()}
 return [System.Data.SqlClient.SqlCredential]::new('brian',$Password)
}
