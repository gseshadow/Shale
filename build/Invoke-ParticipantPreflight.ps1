#requires -Version 5.1
[CmdletBinding()]
param(
    [ValidateSet('Review','Local','Production')][string]$Mode='Review',
    [ValidatePattern('^[a-zA-Z0-9_][a-zA-Z0-9_.@-]{0,127}$')][string]$Login,
    [ValidatePattern('^[a-zA-Z0-9_][a-zA-Z0-9_.@-]{0,127}$')][string]$ExpectedUser,
    [string]$ReferenceCounts,
    [int]$LegacyAuthId, [int]$LegacyRuntimeId,
    [int]$ReplacementAuthId, [int]$ReplacementRuntimeId
)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$source=Join-Path $root 'docs\sql\participant_release_preflight.sql'
$exe=Join-Path $env:ProgramFiles 'Microsoft SQL Server\Client SDK\ODBC\180\Tools\Binn\SQLCMD.EXE'
if(!(Test-Path -LiteralPath $exe -PathType Leaf)){throw 'Install Microsoft ODBC sqlcmd in the 180 Tools directory.'}
$adapter=[IO.File]::ReadAllText((Join-Path $root 'build\production-mcp\ProductionStandingAdapters.ps1'))
$schema=[IO.File]::ReadAllText((Join-Path $root 'build\production-mcp\ProductionSchema.ps1'))
if(!$adapter.Contains("'tcp:shale.database.windows.net,1433'") -or !$adapter.Contains("['Initial Catalog']='Shale'") -or
   !$schema.Contains("'shale.database.windows.net/Shale'")){throw 'Production references changed. Review the fixed destination.'}

$sql=[IO.File]::ReadAllText($source).Replace([string][char]13,'')
$sha=[Security.Cryptography.SHA256]::Create()
try{$hash=[BitConverter]::ToString($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($sql))).Replace('-','')}
finally{$sha.Dispose()}
if($hash -ne '2a0b1d8d31aac04e50fbc0b9957e0bb53b5ec83e1ca4184b8892cf52d126f75c'){throw 'Reviewed SQL changed. Stop for source review.'}
$names=('Database Checkpoint DatabaseRights SchemaRights ObjectRights Columns ExpansionColumns ExpansionObjects Triggers Policies Prerequisites Checks ForeignKeys Indexes BoundDependencies Blockers RequiredInsertColumns RoleMapping DuplicateLinks MissingLegacyKeys InactiveRoles InvalidScopes Tenants LegacyRoles TeamDefinitions DuplicateMemberships PrimaryConflicts InvalidMemberships DuplicateDefinitions MissingInheritance InvalidAssignments Catalog Associations Principals Memberships Grants SchemaOwners RlsCoverage HistoricalAssociations HistoricalRoleLinks RoleUsage').Split(' ')
$queries=@(($sql -replace '(?m)^--.*$|^GO$','').Split(';') | ForEach-Object {$_.Trim()} | Where-Object {$_})
if($queries.Count -ne $names.Count -or @($queries | Where-Object {$_ -notmatch '^(SELECT|WITH)\s'}).Count){throw 'Unexpected SQL inventory.'}
if($Mode -eq 'Review'){
    Write-Output "Offline only. $($names.Count) reviewed queries. SHA256 $hash"
    Write-Output "Production references agree on tcp:shale.database.windows.net,1433 / Shale. Tool $exe"
    return
}
if(!$Login -or !$ExpectedUser){throw 'Supply the expected SQL login and database user separately.'}
if($Login -match '[^a-zA-Z0-9_.@-]' -or $ExpectedUser -match '[^a-zA-Z0-9_.@-]'){throw 'Unsupported principal format.'}
$local=$Mode -eq 'Local'
if($local){
    $server='lpc:.\SQLEXPRESS'
    $database='ShaleDev_Participants_Audit2037'
    $identity="SERVERPROPERTY('EngineEdition')=4 AND CONVERT(nvarchar(128),SERVERPROPERTY('ServerName'))=N'PC-000\SQLEXPRESS'"
}else{
    $server='tcp:shale.database.windows.net,1433'
    $database='Shale'
    $identity="SERVERPROPERTY('EngineEdition')=5 AND LOWER(CONVERT(nvarchar(128),SERVERPROPERTY('ServerName'))) IN ('shale','shale.database.windows.net')"
    if($Host.Name -ne 'ConsoleHost' -or [Console]::IsInputRedirected){throw 'Use an interactive Windows console.'}
}
foreach($key in [Environment]::GetEnvironmentVariables().Keys){
    if($key -match '^SQLCMD'){throw 'Start with no SQLCMD environment overrides.'}
}
$reference=@()
if($ReferenceCounts){
    $reference=@(Import-Csv -LiteralPath $ReferenceCounts)
    if(!$reference.Count){throw 'Empty reference file.'}
}
$guard=@"
SET NOCOUNT ON;
SET LOCK_TIMEOUT 5000;
IF CASE WHEN $identity AND DB_NAME() COLLATE Latin1_General_100_BIN2=N'$database'
 AND CONVERT(nvarchar(30),CONNECTIONPROPERTY('auth_scheme'))='SQL'
 AND ORIGINAL_LOGIN() COLLATE Latin1_General_100_BIN2=N'$Login'
 AND SUSER_SNAME()=ORIGINAL_LOGIN()
 AND USER_NAME() COLLATE Latin1_General_100_BIN2=N'$ExpectedUser'
 AND (USER_NAME()=N'dbo' OR IS_MEMBER(N'ShaleAdmins')=1)
 AND SESSION_CONTEXT(N'ShaleClientId') IS NULL AND SESSION_CONTEXT(N'PrincipalUserId') IS NULL
 AND HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','VIEW DEFINITION')=1
 AND HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','CONNECT')=1
 THEN 1 ELSE 0 END=0 THROW 51870,'Wrong target, authentication, context or metadata access.',1;
IF EXISTS(SELECT 1 FROM (VALUES('CaseUsers'),('CaseTeamRoleDefinitions'),('CaseTeamMemberRoles'),
 ('Cases'),('CaseParties'),('PartyRoles'),('PartySides'),('Contacts'),('Organizations'),
 ('Users'),('ShaleClients'),('Roles')) v(tbl)
 WHERE OBJECT_ID('dbo.'+tbl,'U') IS NULL OR ISNULL(HAS_PERMS_BY_NAME('dbo.'+tbl,'OBJECT','SELECT'),0)<>1)
 THROW 51871,'Required original object missing or unreadable.',1;
SELECT 'PF_ID';
SELECT CONVERT(nvarchar(128),SERVERPROPERTY('ServerName')) AS ServerName,DB_NAME() AS DatabaseName,
 USER_ID() AS PrincipalId,CONVERT(int,SERVERPROPERTY('EngineEdition')) AS Engine,
 'SQL' AS Authentication,1 AS LoginAndUserMatched,1 AS ContextClear,
 SYSUTCDATETIME() AS StartedUtc FOR JSON PATH;
GO
"@
$parts=New-Object Text.StringBuilder
[void]$parts.AppendLine($guard)
for($i=0;$i -lt $names.Count;$i++){
    [void]$parts.AppendLine("SELECT 'PF_$($names[$i])';")
    [void]$parts.AppendLine($queries[$i]+' FOR JSON PATH, INCLUDE_NULL_VALUES;')
    [void]$parts.AppendLine('GO')
}
[void]$parts.AppendLine("SELECT 'PF_END';")
[void]$parts.AppendLine('GO')

# Fresh private directory outside the checkout, including all intermediate files.
$parent=[Environment]::GetFolderPath('LocalApplicationData')
$folder=Join-Path $parent ('Shale-Participant-'+$Mode+'-'+[guid]::NewGuid().ToString('N'))
$acl=New-Object Security.AccessControl.DirectorySecurity
$acl.SetAccessRuleProtection($true,$false)
$me=[Security.Principal.WindowsIdentity]::GetCurrent().User
$acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($me,'FullControl','ContainerInherit,ObjectInherit','None','Allow'))
$directory=[IO.DirectoryInfo]::new($folder)
if($PSVersionTable.PSVersion.Major -eq 5){$directory.Create($acl)}
else{[IO.FileSystemAclExtensions]::Create($directory,$acl)}
$inputPath=Join-Path $folder 'query.sql'
$outputPath=Join-Path $folder 'capture.txt'
$file=Join-Path $folder 'report.json'
$encoding=[Text.UTF8Encoding]::new($false,$true)
try {
    [IO.File]::WriteAllText($inputPath,$parts.ToString(),$encoding)
    $options=@('-S',$server,'-d',$database,'-U',$Login,'-N','-b','-X1','-x','-l','15','-t','120','-y','0','-w','65535','-f','65001','-i',$inputPath,'-o',$outputPath)
    if($local){$options+='-C'}
    Write-Host "Read-only inventory on $server / $database. Use the native SQL password prompt."
    & $exe @options
    if($LASTEXITCODE -ne 0){
        $code='connection or SQL error'
        if(Test-Path -LiteralPath $outputPath){
            $raw=[IO.File]::ReadAllText($outputPath)
            if($raw -match 'Msg ([0-9]+),'){$code='SQL '+$Matches[1]}
        }
        throw "STOP ($code). Check destination, identity, context, permissions and original schema. No report accepted."
    }
    $data=[ordered]@{}
    $sequence=@('ID')+$names+@('END')
    $position=0
    $json=New-Object Text.StringBuilder
    $reader=[IO.StreamReader]::new($outputPath,$encoding)
    try{while($null -ne ($line=$reader.ReadLine())){
        if($line -ceq 'Warning: Null value is eliminated by an aggregate or other SET operation.'){continue}
        if($line -match '^PF_[a-zA-Z]+$'){
            if($position -ge $sequence.Count -or $line -cne ('PF_'+$sequence[$position])){throw 'Unexpected result sequence.'}
            if($position -gt 0){
                $key=$sequence[$position-1]
                $data[$key]=@()
                if($json.Length){
                    try{
                        $parsed=$json.ToString() | ConvertFrom-Json -ErrorAction Stop
                        if($null -ne $parsed){$data[$key]=@($parsed)}
                    }
                    catch{throw "Invalid JSON section $key. No report accepted."}
                }
                [void]$json.Clear()
            }
            $position++
        }else{
            if(!$position -or $position -eq $sequence.Count){throw 'Unexpected output outside inventory.'}
            [void]$json.Append($line)
        }
    }
    }finally{$reader.Dispose()}
    if($position -ne $sequence.Count -or $data.ID.Count -ne 1 -or $data.Database.Count -ne 1 -or
        !$data.Database[0].CanInspect -or !$data.Columns.Count -or !$data.Principals.Count -or !$data.Tenants.Count){
        throw "Incomplete results or insufficient visibility. Sections $position of $($sequence.Count), identity $($data.ID.Count), database $($data.Database.Count), metadata $($data.Database[0].CanInspect), columns $($data.Columns.Count), principals $($data.Principals.Count), tenants $($data.Tenants.Count)."
    }

    $issues=New-Object 'System.Collections.Generic.List[string]'
    $coverage='UNVERIFIED'
    if($reference.Count){
        $cols='TenantId','CasesVisible','MembershipsVisible','AssociationsVisible','RoleLinksVisible','ContactsVisible','OrganizationsVisible','UsersVisible','TeamDefinitionsVisible','RolesVisible','SidesVisible'
        $expected=@{}
        foreach($row in $reference){
            foreach($col in $cols){if($row.$col -notmatch '^(0|[1-9][0-9]*)$'){throw 'Reference must use unsigned integer totals.'}}
            if($expected.ContainsKey($row.TenantId)){throw 'Repeated reference tenant.'}
            $expected[$row.TenantId]=$row
        }
        $coverage='MATCH'
        if($expected.Count -ne $data.Tenants.Count){$coverage='MISMATCH'}
        foreach($row in $data.Tenants){
            $id=[string]$row.TenantId
            if(!$expected.ContainsKey($id)){$coverage='MISMATCH'; continue}
            foreach($col in $cols){if([string]$row.$col -ne $expected[$id].$col){$coverage='MISMATCH'}}
        }
    }
    if($coverage -ne 'MATCH'){$issues.Add('Independent tenant counts absent or different. Do not rely on data totals.')}
    $writers=[ordered]@{LegacyAuth=$LegacyAuthId;LegacyRuntime=$LegacyRuntimeId;ReplacementAuth=$ReplacementAuthId;ReplacementRuntime=$ReplacementRuntimeId}
    $groups=@()
    $separation='DISTINCT_DATABASE_IDENTITIES_ONLY'
    foreach($id in $writers.Values){
        $p=@($data.Principals | Where-Object {$_.PrincipalId -eq $id -and $_.PrincipalId -gt 4 -and $_.type_desc -eq 'SQL_USER'})
        if($p.Count -ne 1 -or !$p[0].IdentityGroup){$separation='UNMAPPED';continue}
        if($groups -contains $p[0].IdentityGroup){$separation='SHARED'}
        $groups+=$p[0].IdentityGroup
    }
    if($separation -ne 'DISTINCT_DATABASE_IDENTITIES_ONLY'){$issues.Add('Confirm separate old and replacement auth/runtime identities.')}
    $paths=[ordered]@{}
    foreach($tag in $writers.Keys){
        $id=$writers[$tag]
        if(!$id){ continue }
        # Include public and the transitive closure of database role membership.
        $ids=@($id,0)
        do{
            $before=$ids.Count
            foreach($link in $data.Memberships){
                if($ids -contains $link.MemberId -and $ids -notcontains $link.RoleId){$ids+=$link.RoleId}
            }
        }while($before -ne $ids.Count)
        $paths[$tag]=[ordered]@{
            PermissionSourceIds=$ids
            ExplicitPermissions=@($data.Grants | Where-Object {$ids -contains $_.PrincipalId}).Count
            OwnedSchemaIds=@($data.SchemaOwners|Where-Object {$ids -contains $_.OwnerId}|ForEach-Object {$_.schema_id})
        }
    }
    $req=$data.Prerequisites[0]
    if(!$req.RequiredFunction -or $req.TenantFilterCount -ne 1 -or !$req.CaseUsersFilters -or !$req.AuditPredecessor){
        $issues.Add('Missing required tenant filter, function or audit predecessor.')
    }
    if($data.Checkpoint[0].ExistingReleaseCheckpoint -or $data.ExpansionColumns.Count -or $data.ExpansionObjects.Count){
        $issues.Add('Existing participant artifacts. Determine migration state before any retry.')
    }
    $mismatch=@($data.Columns|Where-Object {$_.Comparison -ne 'MATCH'})
    if($mismatch.Count){$issues.Add('Resolve schema differences in Columns.')}
    $rights=@($data.DatabaseRights|Where-Object {!$_.Allowed})
    if($rights.Count -or !$data.Database[0].CatalogOwner -or !$data.SchemaRights[0].AlterDbo -or
        !$data.SchemaRights[0].AlterSec -or !$data.SchemaRights[0].ReferencePredicate){
        $issues.Add('Observer lacks one or more deployment rights. Verify a separate deployment identity.')
    }
    foreach($key in 'Blockers','RequiredInsertColumns','BoundDependencies','DuplicateLinks','MissingLegacyKeys','InvalidScopes','DuplicateMemberships','PrimaryConflicts','InvalidMemberships','DuplicateDefinitions','InvalidAssignments','HistoricalAssociations'){
        if($data[$key].Count){$issues.Add("Resolve or disposition $key.")}
    }
    if(@($data.RlsCoverage|Where-Object {!$_.EnabledFilters -or !$_.InsertBlocks -or !$_.UpdateBlocks}).Count){
        $issues.Add('Review policy gaps against approved table-specific RLS rules.')
    }
    if(@($data.RoleMapping|Where-Object {!$_.LegacyActive -or !$_.DefinitionActive -or $_.IsDeleted -or $_.LegacyRoleId -ne $_.RoleId}).Count){
        $issues.Add('Confirm role IDs 4, 7 and 11 and their protected definitions.')
    }
    $risky=@($data.Triggers | Where-Object {$_.Risk})
    if($risky.Count){$issues.Add('Review enabled triggers against OUTPUT inventory.')}
    $review=@($data.Catalog | Where-Object {$_.Finding -ne 'MATCH'})
    if($review.Count){$issues.Add('Review catalog mappings, including custom or ambiguous keys.')}
    if(@($data.MissingInheritance|Where-Object {$_.Finding -ne 'RECONCILE'}).Count){$issues.Add('Resolve missing definitions and deferred team responsibilities.')}
    $affected=@($data.Associations | Select-Object -ExpandProperty AssociationId -Unique)
    if($affected.Count){$issues.Add('Review affected associations by ID and finding.')}
    $totals=[ordered]@{}
    foreach($field in 'CasesVisible','MembershipsVisible','AssociationsVisible','RoleLinksVisible','ContactsVisible','OrganizationsVisible','UsersVisible'){
        $totals[$field]=($data.Tenants|Measure-Object -Property $field -Sum).Sum
    }
    $counts=[ordered]@{}
    foreach($key in $names){$counts[$key]=$data[$key].Count}
    $byReason=@($data.Associations|Group-Object Finding|Select-Object Name,Count)
    $report=[ordered]@{
        Disposition='STOP_FOR_REVIEW'; Mode=$Mode; SqlSha256=$hash; FinishedUtc=[DateTime]::UtcNow.ToString('o')
        IndependentCounts=$coverage; WriterIds=$writers; IdentitySeparation=$separation; WriterPermissionPaths=$paths
        Limits='No proof of credential distribution, complete RLS visibility, effective writer rights or release approval.'
        Review=$issues.ToArray(); VisibleTotals=$totals; SectionRows=$counts
        SchemaDifferences=$mismatch.Count; TriggerEventsForReview=$risky.Count; CatalogFindings=$review.Count
        AffectedAssociationIds=$affected.Count; AssociationReasons=$byReason; Inventory=$data
    }
    $text=ConvertTo-Json -InputObject $report -Depth 12
    [IO.File]::WriteAllText($file,$text,$encoding)
    Write-Output "STOP FOR REVIEW. Independent counts $coverage. Writer mapping $separation. Report $file"
}finally{
    foreach($path in $inputPath,$outputPath){
        if(Test-Path -LiteralPath $path){Remove-Item -LiteralPath $path -Force}
    }
}
