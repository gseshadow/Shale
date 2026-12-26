# Disposable revision-2 fixture only. Local revision-2 test API only.
param([switch]$Barrier)
$ErrorActionPreference='Stop'
. ./tools/local-dev/Common.ps1
if($api -notmatch '^http://(127[.]0[.]0[.]1|localhost):8080$'){throw 'loopback required'}
$cn=[Data.SqlClient.SqlConnection]::new('Data Source=lpc:.\SQLEXPRESS;Initial Catalog=ShaleDev_P4CDev;Integrated Security=true;TrustServerCertificate=true;Pooling=false')
$accounts=@()
function Read-Ids($sql){
 $q=$cn.CreateCommand()
 $q.CommandText=$sql
 $r=$q.ExecuteReader()
 try{while($r.Read()){$r.GetValue(0)}}finally{$r.Dispose()}
}
function Open-Pilot($login){
 $x=Invoke-RestMethod "$api/api/auth/desktop-session" -NoProxy -Method Post -ContentType application/json -Body (@{email=$login;password=(Get-LocalSecret cedar)}|ConvertTo-Json)
 return @{Authorization="Bearer $($x.accessToken)"}
}
function Invoke-Participant($route,$data=$null,$who=0,$expected=@(200)){
 $argsMap=@{Uri="$api/api/workspace/directory/participants/$route";Headers=$accounts[$who];NoProxy=$true;SkipHttpErrorCheck=$true}
 if($null -ne $data){$argsMap.Method='Post';$argsMap.ContentType='application/json';$argsMap.Body=$data|ConvertTo-Json -Depth 24}
 $r=Invoke-WebRequest @argsMap
 if($r.StatusCode -notin $expected){throw "Unexpected $($r.StatusCode) on $($route.Split('/')[0])"}
 if($r.StatusCode -eq 200){return $r.Content|ConvertFrom-Json}
}
try{
 $cn.Open()
 if((Read-Ids "select count(*) from dbo.ShaleDevFixtures where DB_NAME()='ShaleDev_P4CDev' and SERVERPROPERTY('InstanceName')='SQLEXPRESS' and CONNECTIONPROPERTY('net_transport')='Shared memory' and Code='cedar' and TenantId=1") -ne 1){throw 'scope'}
 $accounts+=Open-Pilot 'pilot@cedar.example.test'
 $accounts+=Open-Pilot 'pilotadmin@cedar.example.test'
 $accounts+=Open-Pilot 'pilot@lumen.example.test'
 $tag=[guid]::NewGuid().ToString('N').Substring(0,6)
 $null=Invoke-Participant '3' $null 2 @(403,404)
 $null=Invoke-Participant 'roles' $null 0 @(403)
 $v=Invoke-Participant '3'
 $s=Invoke-Participant 'roles' $null 1
 if(!$v.team -or !$s.roles){throw 'missing team or roles'}
 'PASS tenant and administration'
 $contact=Invoke-Participant "contact/$([guid]::NewGuid())" @{shaleClientId=2;actorUserId=14;firstName='P4E';lastName="Test$tag";client=$false}
 $context=@{tenant=2;actor=14;caseId=3}
 $cmd=@{context=$context;operation='ADD';id=0;expectedVersion=0;value=@{entity=@{kind='CONTACT';id=$contact.id};defaultId=1;roles=@(@{roleId=1},@{roleId=2;overrideId=3});notes='synthetic'}}
 $url="party/$([guid]::NewGuid())"
 $null=Invoke-Participant $url $cmd 2 @(403,404)
 $saved=Invoke-Participant $url $cmd
 $replay=Invoke-Participant $url $cmd
 if($saved.replayed -or !$replay.replayed){throw 'replay'}
 $cmd.value.defaultId=2
 $null=Invoke-Participant $url $cmd 0 @(409)
 function Read-Entry {
  $rows=@((Invoke-Participant '3').entries|Where-Object {$_.value.entity.kind -eq 'CONTACT' -and $_.value.entity.id -eq $contact.id})
  if($rows.Count -ne 1){throw 'duplicate or absent'}
  return $rows[0]
 }
 $entry=Read-Entry
 $cmd.operation='EDIT';$cmd.id=$entry.id;$cmd.expectedVersion=$entry.version
 $null=Invoke-Participant "party/$([guid]::NewGuid())" $cmd
 $null=Invoke-Participant "party/$([guid]::NewGuid())" $cmd 0 @(409)
 $entry=Read-Entry
 if($entry.value.defaultId -ne 2 -or $entry.value.roles.Count -ne 2 -or ($entry.value.roles|Where-Object roleId -eq 2).overrideId -ne 3){throw 'affiliation'}
 foreach($op in 'REMOVE','RESTORE'){
  $cmd.operation=$op;$cmd.expectedVersion=$entry.version;$cmd.value=$null
  $null=Invoke-Participant "party/$([guid]::NewGuid())" $cmd
  $entry=Read-Entry
  if($entry.removed -ne ($op -eq 'REMOVE')){throw 'lifecycle'}
 }
 $total=Read-Ids "select count(*) from dbo.EntityActionAuditLog where ActorUserId=13 and ShaleClientId=1 and EntityType='CASE_PARTY' and EntityId=$([long]$entry.id) and ParentEntityId=3"
 if($total -ne 4){throw "audit $total"}
 'PASS party add, edit, stale rejection, remove, restore, inheritance, replay, actor and audit'
 if($Barrier){
  # Lab-only copy produced by p4d-barrier.py. No production hook.
  $lab="$PWD/target/p4dlab"
  $id=[guid]::NewGuid()
  $cmd.expectedVersion=$entry.version
  $cmd.operation='REMOVE'
  $client=[Net.Http.HttpClient]::new([Net.Http.HttpClientHandler]@{UseProxy=$false})
  $client.DefaultRequestHeaders.Authorization=[Net.Http.Headers.AuthenticationHeaderValue]::Parse($accounts[0].Authorization)
  $content=[Net.Http.StringContent]::new(($cmd|ConvertTo-Json -Depth 10),[Text.Encoding]::UTF8,'application/json')
  $null=New-Item -ItemType File "$lab/committed.arm"
  try{
   $job=$client.PostAsync("$api/api/workspace/directory/participants/party/$id",$content)
   for($n=0;$n -lt 800;$n++){if((Test-Path "$lab/waiting") -or $job.IsCompleted){break};Start-Sleep -Milliseconds 25}
   if(!(Test-Path "$lab/waiting") -or $job.IsCompleted){throw 'commit barrier unavailable'}
   if((Read-Ids "select count(*) from dbo.DirectoryReceipts where RequestId='$id' and ShaleClientId=1 and ActorId=13") -ne 1){throw 'receipt'}
   $client.CancelPendingRequests()
   try{$null=$job.GetAwaiter().GetResult()}catch{}
   if(!$job.IsCanceled){throw 'response received'}
  }finally{
   $client.Dispose()
   if(Test-Path "$lab/committed.arm"){Remove-Item -LiteralPath "$lab/committed.arm"}
   if(Test-Path "$lab/waiting"){
    $null=New-Item -ItemType File "$lab/release"
    Remove-Item -LiteralPath "$lab/waiting"
   }
  }
  $again=Invoke-Participant "party/$id" $cmd
  if(!$again.replayed -or !(Read-Entry).removed){throw 'replay'}
  if((Read-Ids "select count(*) from dbo.EntityActionAuditLog where ActorUserId=13 and ShaleClientId=1 and EntityType='CASE_PARTY' and EntityId=$([long]$entry.id) and ParentEntityId=3") -ne 5){throw 'duplicate audit'}
  'PASS interrupted HTTP response after commit, single audit and replay'
 }
 $case=Read-Ids "select top 1 Id from dbo.Cases c where Id>=4 and ShaleClientId=1 and isnull(IsDeleted,0)=0 and not exists(select 1 from dbo.CaseUsers u where u.CaseId=c.Id and UserId in (3,4)) order by Id"
 function Save-Team($v,$add){
  $members=@(foreach($m in $v.team){
    if($m.userId -ne 4){
      $roles=@(foreach($r in $m.roles){$r.roleDefinitionId})
      @{membershipId=$m.membershipId;userId=$m.userId;membershipRowVer=$m.rowVer;roleDefinitionIds=$roles}
    }
  })
  if($add){$members+=@{membershipId=0;userId=4;roleDefinitionIds=@()}}
  $cmd=@{tenantId=2;actorUserId=14;caseId=$case;members=$members;baseline=$v.team}
  $null=Invoke-Participant "team/$([guid]::NewGuid())" $cmd
  $null=Invoke-Participant "team/$([guid]::NewGuid())" $cmd 0 @(409)
 }
 $v=Invoke-Participant "$case"
 Save-Team $v $true
 $v=Invoke-Participant "$case"
 if($v.team.userId -notcontains 4){throw 'team'}
 Save-Team $v $false
 $v=Invoke-Participant "$case"
 $m=$v.removed|Where-Object userId -eq 4
 $null=Invoke-Participant "restore/$([guid]::NewGuid())" @{tenantId=2;actorUserId=14;caseId=$case;membershipId=$m.membershipId;rowVer=$m.rowVer}
 if((Invoke-Participant "$case").team.userId -notcontains 4){throw 'team'}
 'PASS team add, removal, restore and stale rejection'
 foreach($kind in 'RESPONSIBLE_ATTORNEY','LEGAL_ASSISTANT'){
  $field=if($kind -eq 'LEGAL_ASSISTANT'){'holdsAssistant'}else{'holdsAttorney'}
  $target=if($kind -eq 'LEGAL_ASSISTANT'){4}else{3}
  $old=((Invoke-Participant "$case").team|Where-Object $field).userId
  foreach($user in $target,$old){
   $cmd=@{tenantId=2;actorUserId=14;caseId=$case;responsibility=$kind;userId=$user;expectedUserId=$(if($user -eq $target){$old}else{$target})}
   $null=Invoke-Participant "primary/$([guid]::NewGuid())" $cmd
   $null=Invoke-Participant "primary/$([guid]::NewGuid())" $cmd 0 @(409)
   $holding=@((Invoke-Participant "$case").team|Where-Object $field)
   if($holding.Count -ne 1 -or $holding[0].userId -ne $user){throw 'primary'}
  }
  "PASS $kind reassignment, limit, conflict and return"
 }
 $role=@{tenantId=2;actorUserId=14;name="P4E $tag";color='#215FA6';description='fixture';sortOrder=87;active=$true}
 $null=Invoke-Participant "role/$([guid]::NewGuid())" $role 0 @(403)
 $result=Invoke-Participant "role/$([guid]::NewGuid())" $role 1
 function Read-Role { (Invoke-Participant 'roles' $null 1).roles|Where-Object id -eq $result.id }
 $role.id=$result.id;$role.rowVer=(Read-Role).rowVer;$role.name="P4E Revised $tag"
 $null=Invoke-Participant "role/$([guid]::NewGuid())" $role 1
 $null=Invoke-Participant "role/$([guid]::NewGuid())" $role 1 @(409)
 foreach($op in 'REMOVE','RESTORE'){
  $null=Invoke-Participant "role/$op/$([guid]::NewGuid())" @{tenantId=2;actorUserId=14;id=$result.id;rowVer=(Read-Role).rowVer} 1
 }
 foreach($kind in 'ROLE','AFFILIATION'){
  $lookup=@{tenant=2;actor=14;type=$kind;name="P4E $tag";description='lab';color='#215FA6';order=82;active=$true;contacts=$true;organizations=$true}
  $null=Invoke-Participant "lookup/$([guid]::NewGuid())" $lookup 0 @(403)
  $null=Invoke-Participant "lookup/$([guid]::NewGuid())" $lookup 1
 }
 'PASS admin role create/edit/conflict/remove/restore and lookup configuration'
 $org=Read-Ids "select top 1 o.Id from dbo.Organizations o where o.ShaleClientId=1 and o.Name like 'LoadFixture Office%' and o.IsDeleted=0 and not exists(select 1 from dbo.CaseParties p where p.OrganizationId=o.Id and p.CaseId=3) order by o.Id"
 if(!$org){throw 'Missing disposable organization'}
 $organization=@{context=$context;operation='ADD';id=0;expectedVersion=0;value=@{entity=@{kind='ORGANIZATION';id=$org};defaultId=2;roles=@(@{roleId=2})}}
 $fault=[guid]::NewGuid()
 $trigger="P4ERollback$tag"
 $sql=$cn.CreateCommand()
 $sql.CommandText="CREATE TRIGGER dbo.$trigger ON dbo.DirectoryReceipts AFTER INSERT AS IF EXISTS (SELECT 1 FROM inserted WHERE RequestId='$fault') THROW 51740,'Disposable fixture receipt failure',1;"
 $beforeCount=Read-Ids "select count(*) from dbo.EntityActionAuditLog where ParentEntityId=3 and EntityType='CASE_PARTY' and ShaleClientId=1"
 $null=$sql.ExecuteNonQuery()
 try {
  $null=Invoke-Participant "party/$fault" $organization 0 @(500)
 } finally {
  $sql.CommandText="DROP TRIGGER dbo.$trigger"
  $null=$sql.ExecuteNonQuery()
 }
 if((Read-Ids "select count(*) from dbo.EntityActionAuditLog where ParentEntityId=3 and EntityType='CASE_PARTY' and ShaleClientId=1") -ne $beforeCount -or
    (Read-Ids "select count(*) from dbo.CaseParties where OrganizationId=$([int]$org) and CaseId=3") -ne 0 -or
    (Read-Ids "select count(*) from dbo.DirectoryReceipts where RequestId='$fault'") -ne 0){throw 'rollback'}
 $null=Invoke-Participant "party/$fault" $organization
 $match=@((Invoke-Participant '3').entries|Where-Object {$_.value.entity.kind -eq 'ORGANIZATION' -and $_.value.entity.id -eq $org})
 if($match.Count -ne 1){throw 'organization'}
 'PASS receipt failure rolls back association and audit, retry commits organization once'
}finally{
 $cn.Dispose()
 foreach($h in $accounts){$null=Invoke-WebRequest "$api/api/auth/logout" -NoProxy -Headers $h -Method Post -SkipHttpErrorCheck}
}