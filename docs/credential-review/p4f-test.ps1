# Disposable revision-2 fixture only. Local revision-2 test API only.
param([switch]$Barrier,[switch]$BrowseFixture)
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
function Invoke-Activity($route,$data=$null,$who=0,$expected=@(200)){
 $argsMap=@{Uri="$api/api/workspace/directory/activity/$route";Headers=$accounts[$who];NoProxy=$true;SkipHttpErrorCheck=$true}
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
 $accounts+=Open-Pilot 'pilot@cedar.example.test'
 $tag=[guid]::NewGuid().ToString('N').Substring(0,6)
 $mark="P4F $tag"
 $query=@{caseId=1;text=$mark;pageSize=2;dateZone='America/Denver';sort='NEWEST'}
 $add=@{caseId=1;shaleClientId=2;actorUserId=14;noteText="$mark literal %_["}
 $null=Invoke-Activity 'updates' $query 2 @(404,403)
 $null=Invoke-Activity '1/authors' $null 2 @(404,403)
 $null=Invoke-Activity '1/timeline' $null 2 @(404,403)
 $null=Invoke-Activity "add/$([guid]::NewGuid())" $add 2 @(404,403)
 $url="add/$([guid]::NewGuid())"
 $addOriginal=$add.noteText
 $saved=Invoke-Activity $url $add
 $again=Invoke-Activity $url $add
 if($saved.replayed -or !$again.replayed){throw 'replay'}
 $add.noteText="$mark other"
 $null=Invoke-Activity $url $add 0 @(409)
 $page=Invoke-Activity updates $query
 $second=Invoke-Activity updates $query 3
 $first=$page.items[0]
 if($page.items.Count -ne 1 -or $first.createdByUserId -ne 13 -or !$first.rowVersion -or $first.deleted -or $second.items[0].rowVersion -ne $first.rowVersion){throw 'wrong page'}
 function Check-Projections($expected){
  $summary=Invoke-RestMethod "$api/api/workspace/cases/1" -NoProxy -Headers $accounts[0]
  $board=Invoke-RestMethod "$api/api/workspace/dashboard?paged=true&today=$(Get-Date -Format yyyy-MM-dd)&created=false&descending=false&completed=false" -NoProxy -Headers $accounts[0]
  foreach($surface in $summary,$board){
   $found=@($surface.updates|Where-Object id -eq $first.id)
   if($null -eq $expected){if($found.Count){throw 'projection retained deleted row'}}
   elseif($found.Count -ne 1 -or $found[0].noteText -ne $expected){throw 'projection mismatch'}
  }
 }
 Check-Projections $addOriginal
 $edit=@{id=$first.id;caseId=1;shaleClientId=2;actorUserId=14;text="$mark edited";expectedRowVersion=$first.rowVersion}
 $null=Invoke-Activity "edit/$([guid]::NewGuid())" $edit 1 @(409,403)
 $null=Invoke-Activity "edit/$([guid]::NewGuid())" $edit
 $edit.text="$mark stale"
 $null=Invoke-Activity "edit/$([guid]::NewGuid())" $edit 3 @(409)
 $delete=@{id=$first.id;caseId=1;shaleClientId=2;actorUserId=14;expectedRowVersion=$first.rowVersion}
 $null=Invoke-Activity "delete/$([guid]::NewGuid())" $delete 0 @(409)
 $latest=(Invoke-Activity updates $query).items[0]
 if($latest.noteText -ne "$mark edited"){throw 'lost edit'}
 Check-Projections $latest.noteText
 $delete.expectedRowVersion=$latest.rowVersion
 $null=Invoke-Activity "delete/$([guid]::NewGuid())" $delete 1
 if((Invoke-Activity updates $query).items.Count){throw 'active visibility'}
 Check-Projections $null
 $query.visibility='DELETED'
 $null=Invoke-Activity updates $query 0 @(400,403)
 $gone=(Invoke-Activity updates $query 1).items[0]
 if(!$gone.deleted -or $gone.id -ne $first.id){throw 'admin deleted visibility'}
 $query.visibility='ACTIVE'
 if((Read-Ids "select count(*) from dbo.AuditLog where ShaleClientId=1 and ObjectTypeId=3 and objectId=$([long]$first.id) and fieldName='CaseUpdates.NoteText'") -ne 3){throw 'audit'}
 'PASS session scope, creator edit, stale edit/delete, admin deletion, visibility, replay, audit'
 foreach($i in 1..5){
  $add.noteText="$mark %_[ note $i"
  $null=Invoke-Activity "add/$([guid]::NewGuid())" $add ($i%2)
 }
 $query.text="$mark %_["
 foreach($sort in 'OLDEST','NEWEST','EDITED'){
  $query.sort=$sort;$query.after=$null;$ids=@()
  do{
   $page=Invoke-Activity updates $query
   if($page.items.Count -gt 2){throw 'bound'}
   $ids+=$page.items.id
   $query.after=$page.next
  }while($page.next -and $ids.Count -lt 10)
  $order=if($sort -eq 'OLDEST'){'CreatedAt,Id'}elseif($sort -eq 'NEWEST'){'CreatedAt desc,Id desc'}else{'coalesce(UpdatedAt,CreatedAt) desc,Id desc'}
  $expected=@(Read-Ids "select Id from dbo.CaseUpdates where CaseId=1 and ShaleClientId=1 and IsDeleted=0 and NoteText like '$mark %' order by $order")
  if($ids.Count -ne 5 -or ($ids -join ',') -ne ($expected -join ',')){throw "order $sort"}
 }
 $query.after=$null;$query.pageSize=50;$query.authorUserIds=@(13)
 if((Invoke-Activity updates $query).items.Count -ne 2){throw 'author'}
 $query.authorUserIds=@(13,15)
 if((Invoke-Activity updates $query).items.Count -ne 5){throw 'multiple authors'}
 $other=(Invoke-Activity updates $query).items|Where-Object createdByUserId -eq 15|Select-Object -First 1
 $unauthorized=@{id=$other.id;caseId=1;shaleClientId=1;actorUserId=15;expectedRowVersion=$other.rowVersion}
 $null=Invoke-Activity "delete/$([guid]::NewGuid())" $unauthorized 0 @(409,403)
 if((Invoke-Activity updates $query).items.Count -ne 5){throw 'author deletion'}
 $query.through='2000-01-01'
 if((Invoke-Activity updates $query).items.Count){throw 'through'}
 $authors=(Invoke-Activity '1/authors').items.id
 if($authors -notcontains 13 -or $authors -notcontains 15){throw 'picker'}
 $items=(Invoke-Activity '1/timeline').items
 $expected=@(Read-Ids "select Id from dbo.CaseTimelineEvents where CaseId=1 and ShaleClientId=1 and EventType not like 'TASK[_]%' order by OccurredAt desc,Id desc")
 if(!$items -or ($items.id -join ',') -ne ($expected -join ',')){throw 'timeline'}
 'PASS literal search, 3 orders, paging, author and date filters, timeline'
 if($Barrier){
  # Lab-only copy produced by p4d-barrier.py. No production hook.
  $lab="$PWD/target/p4dlab"
  $id=[guid]::NewGuid()
  $cmd=@{caseId=1;shaleClientId=2;actorUserId=14;noteText="$mark interrupted"}
  $client=[Net.Http.HttpClient]::new([Net.Http.HttpClientHandler]@{UseProxy=$false})
  $client.DefaultRequestHeaders.Authorization=[Net.Http.Headers.AuthenticationHeaderValue]::Parse($accounts[0].Authorization)
  $content=[Net.Http.StringContent]::new(($cmd|ConvertTo-Json -Depth 10),[Text.Encoding]::UTF8,'application/json')
  $null=New-Item -ItemType File "$lab/committed.arm"
  try{
   $job=$client.PostAsync("$api/api/workspace/directory/activity/add/$id",$content)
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
  $again=Invoke-Activity "add/$id" $cmd
  if(!$again.replayed){throw 'replay'}
  if((Read-Ids "select count(*) from dbo.CaseUpdates u join dbo.auditLog a on a.objectId=u.id and a.ShaleClientId=u.ShaleClientId and a.objectTypeId=3 and a.fieldName='CaseUpdates.NoteText' where u.CaseId=1 and u.ShaleClientId=1 and u.NoteText='$mark interrupted'") -ne 1){throw 'duplicate audit'}
  'PASS postcommit disconnect, durable receipt and one audited update'
 }
 $fault=[guid]::NewGuid()
 $trigger="P4FReceipt$tag"
 $sql=$cn.CreateCommand()
 $sql.CommandText="CREATE TRIGGER dbo.$trigger ON dbo.DirectoryReceipts AFTER INSERT AS IF EXISTS(SELECT 1 FROM inserted WHERE RequestId='$fault') THROW 51740,'Synthetic failure',1;"
 $add.noteText="$mark rollback"
 $before=Read-Ids "select count(*) from dbo.auditLog where objectTypeId=3 and ShaleClientId=1 and userId=13"
 $version=Read-Ids "select convert(varchar(30),RowVer,1) from dbo.Cases where Id=1"
 $null=$sql.ExecuteNonQuery()
 try{$null=Invoke-Activity "add/$fault" $add 0 @(500)}
 finally{$sql.CommandText="DROP TRIGGER dbo.$trigger";$null=$sql.ExecuteNonQuery()}
 if((Read-Ids "select count(*) from dbo.auditLog where objectTypeId=3 and ShaleClientId=1 and userId=13") -ne $before -or
    (Read-Ids "select convert(varchar(30),RowVer,1) from dbo.Cases where Id=1") -ne $version -or
    (Read-Ids "select count(*) from dbo.CaseUpdates where CaseId=1 and NoteText='$mark rollback'") -ne 0 -or
    (Read-Ids "select count(*) from dbo.DirectoryReceipts where RequestId='$fault'") -ne 0){throw 'rollback'}
 'PASS rollback of note, audit, case version and receipt'
 if($BrowseFixture){
  foreach($i in 1..51){
   $add.noteText="P4F browse $tag item $i"
   $null=Invoke-Activity "add/$([guid]::NewGuid())" $add
  }
  "P4F browse $tag"
 }
}finally{
 $cn.Dispose()
 foreach($h in $accounts){$null=Invoke-WebRequest "$api/api/auth/logout" -NoProxy -Headers $h -Method Post -SkipHttpErrorCheck}
}