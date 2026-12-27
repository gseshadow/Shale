# Disposable revision-2 fixture only. Local revision-2 test API only.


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
function Check-Configuration($route,$data=$null,$who=0,$expected=@(200)){
 $argsMap=@{Uri="$api/api/$route";Headers=$accounts[$who];NoProxy=$true;SkipHttpErrorCheck=$true}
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

 $caseId=Read-Ids "select CaseId from dbo.ShaleDevFixtures where Code='cedar' and TenantId=1"
 $m="workspace/task-editor"
 $seed=Check-Configuration "$m/case/$caseId"
 $tag=[guid]::NewGuid().ToString('N').Substring(0,10)
 $create=@{requestId=[guid]::NewGuid().ToString();operation='CREATE';title="Replay $tag";description='Synthetic';dueAt='2030-03-01T12:00:00';assignees=@(13);priorityId=$seed.editor.priorities[0].id}
 $created=Check-Configuration "$m/case/$caseId" $create
 $id=[long]$created.taskId
 if($id -le 0 -or (Check-Configuration "$m/case/$caseId" $create).taskId -ne $id){throw 'create'}
 $create.title="Changed $tag"
 Check-Configuration "$m/case/$caseId" $create 0 409
 'create replay OK'
 $title="Edited $tag"
 $requests=@($create.requestId)
 foreach($op in 'SAVE','COMPLETE','NOTE'){
    $e=(Check-Configuration "$m/$id").editor
    $q=@{operation=$op;requestId=[guid]::NewGuid().ToString();revision=$e.revision}
    if($op -eq 'SAVE'){
      $q.title=$title;$q.description='Edited';$q.dueAt=$create.dueAt;$q.priorityId=$e.detail.priorityId;$q.statusId=$e.detail.statusId
    }
    if($op -eq 'NOTE'){$q.body="Note $tag"}
    $requests+=$q.requestId
    foreach($attempt in 1,2){
       if((Check-Configuration "$m/$id" $q).taskId -ne $id){throw 'mutation'}
    }
    if($op -eq 'NOTE'){
       $q.body="Changed note $tag"
       Check-Configuration "$m/$id" $q 0 409
    }
    "$op replay OK"
 }
 $e=(Check-Configuration "$m/$id").editor
 if($e.detail.title -ne $title -or !$e.detail.completedAt -or $e.notes.Count -ne 1 -or $e.notes[0].body -ne "Note $tag"){throw 'readback'}
 foreach($rid in $requests){
    if((Read-Ids "select count(*) from dbo.EntityActionAuditLog where ShaleClientId=1 and ActorUserId=13 and EntityType='TASK' and EntityId=$id and CorrelationId='$rid' and TaskRequestDigest is not null") -ne 1){throw 'receipt'}
 }
 'task state and receipts OK'
 $m='workspace/directory/config'
 $areas=Check-Configuration "$m/areas" $null 1
 $a=@{version=$areas.version;command=@{shaleClientId=1;name="Fixture $tag";color='#113366';active=$true}}
 $aid=(Check-Configuration "$m/createPracticeArea/$([guid]::NewGuid())" $a 1).id
 Check-Configuration "$m/createPracticeArea/$([guid]::NewGuid())" $a 1 409
 if(!((Check-Configuration "$m/areas" $null 1).tenant|Where-Object id -eq $aid)){throw 'area'}
 'practice area conflict OK'

 if((Read-Ids "select count(*) from dbo.EntityActionAuditLog where ShaleClientId=1 and ActorUserId=15 and EntityType='PRACTICE_AREA' and EntityId=$([int]$aid) and Action='CREATED'") -ne 1){throw 'audit'}
 'practice audit OK'
} catch {
    throw "Disposable task compatibility test failed at line $($_.InvocationInfo.ScriptLineNumber)"
} finally { $cn.Dispose() }
