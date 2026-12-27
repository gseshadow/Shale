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
function Invoke-Calendar($route,$data=$null,$who=0,$expected=@(200)){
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
 $accounts+=Open-Pilot 'pilot@lumen.example.test'
 $accounts+=Open-Pilot 'pilot@cedar.example.test'
 $tag=[guid]::NewGuid().ToString('N').Substring(0,6)
 $p='workspace/directory/calendar'
 $cases='workspace/cases'
 $title="H-$tag"
 $event=@{value=@{calendarEventTypeId=1;shaleClientId=2;createdByUserId=14;assignedToUserId=13;title=$title;caseId=1;startsAt='2028-02-29T00:00:00';endsAt='2028-02-29T00:45:00';sourceType='MANUAL'}}
 $key=[guid]::NewGuid()
 $saved=Invoke-Calendar "$p/save/$key" $event 1
 $id=[int]$saved.id
 $again=Invoke-Calendar "$p/save/$key" $event 1
 if(!$again.replayed -or $again.id -ne $id){throw 'event replay'}
 $event.value.title='changed'
 $null=Invoke-Calendar "$p/save/$key" $event 1 @(409)
 if((Read-Ids "select count(*) from dbo.CalendarEvents where ShaleClientId=1 and CalendarEventId=$id and CreatedByUserId=15 and CaseId=1") -ne 1){throw 'actor'}
 if((Read-Ids "select count(*) from dbo.Notifications where ShaleClientId=1 and UserId=13 and EventKey='calendar-event-assigned:$($id):13'") -ne 1){throw 'notice'}
 $null=Invoke-Calendar "$p/event/$id" $null 2 @(400,403,404)
 $null=Invoke-Calendar "$p/feed" @{caseId=1;start='2028-02-29T00:00:00';end='2028-03-01T00:00:00'} 2 @(403,404)
 foreach($range in @(
    @{start='2028-02-28T00:00:00';end='2028-02-29T00:00:00';count=0},
    @{start='2028-02-29T00:00:00';end='2028-03-01T00:00:00';count=1}
 )){
  $feed=Invoke-Calendar "$p/feed" @{start=$range.start;end=$range.end;caseId=1}
  if(@($feed.items|Where-Object title -eq $title).Count -ne $range['count']){throw 'range'}
 }
 $edit=Invoke-Calendar "$p/event/$id" $null 1
 $edit.value.title="edited-$tag"
 $null=Invoke-Calendar "$p/save/$([guid]::NewGuid())" $edit 1
 $null=Invoke-Calendar "$p/save/$([guid]::NewGuid())" $edit 3 @(409)
 $null=Invoke-Calendar "$p/remove/$([guid]::NewGuid())" @{id=$id;version=$edit.version} 1 @(409)
 $fresh=Invoke-Calendar "$p/event/$id" $null 1
 $null=Invoke-Calendar "$p/remove/$([guid]::NewGuid())" @{id=$id;version=$fresh.version} 1
 if((Read-Ids "select count(*) from dbo.CalendarEvents where CalendarEventId=$id") -ne 0){throw 'delete'}
 'PASS event boundaries, replay, assignment, stale edit/delete and tenant isolation'
 if($Barrier){
  # Lab-only copy produced by p4d-barrier.py. No production hook.
  $lab="$PWD/target/p4dlab"
  $id=[guid]::NewGuid()
  $cmd=@{value=@{calendarEventTypeId=1;title="retry-$tag";startsAt="2028-02-29T10:00:00";endsAt="2028-02-29T11:00:00";caseId=1}}
  $client=[Net.Http.HttpClient]::new([Net.Http.HttpClientHandler]@{UseProxy=$false})
  $client.DefaultRequestHeaders.Authorization=[Net.Http.Headers.AuthenticationHeaderValue]::Parse($accounts[0].Authorization)
  $content=[Net.Http.StringContent]::new(($cmd|ConvertTo-Json -Depth 10),[Text.Encoding]::UTF8,'application/json')
  $null=New-Item -ItemType File "$lab/committed.arm"
  try{
   $job=$client.PostAsync("$api/api/workspace/directory/calendar/save/$id",$content)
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

  $again=Invoke-Calendar "$p/save/$id" $cmd
  if(!$again.replayed){throw 'replay'}
  if((Read-Ids "select count(*) from dbo.CalendarEvents e join dbo.EntityActionAuditLog a on a.EntityId=e.CalendarEventId and a.ShaleClientId=e.ShaleClientId and a.EntityType='CALENDAR_EVENT' and a.Action='CREATED' where e.Title='retry-$tag' and e.ShaleClientId=1") -ne 1){throw 'duplicate'}
  'PASS canceled HTTP response after durable receipt and single audited replay'
 }
 $presentation=Invoke-Calendar "$p/getCaseDatePresentationConfiguration/CASE_CARD" $null 1
 $values=@($presentation.selections.selectionIdentity)
 $payload=@{purpose='CASE_CARD';orderedSelectionIdentities=$values;expectedRowVer=$presentation.rowVer}
 $null=Invoke-Calendar "$p/replaceCaseDatePresentationConfiguration/$([guid]::NewGuid())" $payload 0 @(403)
 $null=Invoke-Calendar "$p/replaceCaseDatePresentationConfiguration/$([guid]::NewGuid())" $payload 1
 $null=Invoke-Calendar "$p/replaceCaseDatePresentationConfiguration/$([guid]::NewGuid())" $payload 1 @(409)
 $after=Invoke-Calendar "$p/getCaseDatePresentationConfiguration/CASE_CARD" $null 1
 if(($values -join ',') -ne ($after.selections.selectionIdentity -join ',')){throw 'presentation'}
 'PASS administrator-only ordered selection replacement and stale version rejection'
 $type=Invoke-Calendar "$p/createCaseDateType/$([guid]::NewGuid())" @{name="Review $tag";calendarCategory='DEADLINE';color='#64748B';active=$true;supportsTime=$true;sortOrder=600} 1
 $role=(Invoke-Calendar "$p/listConfirmationRoles" $null 1).items|Where-Object name -eq ADMIN
 $null=Invoke-Calendar "$p/listCaseDateTypesForAdministration" $null 0 @(403)
 $null=Invoke-Calendar "$p/setFieldConfirmationPolicy/$([guid]::NewGuid())" @{caseDateTypeId=$type.id;requiresConfirmation=$true;requiredFirmWideRoleDefinitionId=$role.id} 1
 $q=@{caseId=1;caseDateTypeId=$type.id;title=$title;startsAt='2028-02-29T23:45:00';endsAt='2028-03-01T00:15:00';allDay=$false}
 $key=[guid]::NewGuid()
 $result=Invoke-Calendar "$p/createCaseDate/$key" $q
 $date=[int]$result.id
 if(!(Invoke-Calendar "$p/createCaseDate/$key" $q).replayed){throw 'date replay'}
 $null=Invoke-Calendar "$p/getCaseDate/$date" $null 2 @(400,403,404)
 $confirmation=(Invoke-Calendar "$p/listCaseDateConfirmationsForCase/1").items|Where-Object {$_.caseDate.id -eq $date}
 if($confirmation.status -ne 'PENDING'){throw 'pending'}
 $inputData=@{date=$date;requirement=$confirmation.confirmationRequirementId;revision=$confirmation.businessValueRevision;dateVersion=$confirmation.caseDate.rowVer;requirementVersion=$confirmation.confirmationRequirementRowVer}
 $null=Invoke-Calendar "$cases/1/date-confirmations" $inputData 0 @(400,403,409)
 $null=Invoke-Calendar "$cases/1/date-confirmations" $inputData 1 @(204)
 $checked=(Invoke-Calendar "$p/listCaseDateConfirmationsForCase/1").items|Where-Object {$_.caseDate.id -eq $date}
 if($checked.status -ne 'CONFIRMED' -or $checked.confirmedByUserId -ne 15){throw 'confirmation'}
 $q.caseDateId=$date
 $q.expectedRowVer=$checked.caseDate.rowVer
 $q.startsAt='2028-02-29T23:55:00'
 $null=Invoke-Calendar "$p/updateCaseDate/$([guid]::NewGuid())" $q
 $null=Invoke-Calendar "$p/updateCaseDate/$([guid]::NewGuid())" $q 3 @(409)
 $d=Invoke-Calendar "$p/getCaseDate/$date"
 $null=Invoke-Calendar "$p/deleteCaseDate/$([guid]::NewGuid())" @{caseDateId=$date;caseId=1;expectedRowVer=$d.rowVer}
 $gone=(Invoke-Calendar "$p/listDeletedCaseDatesForCase/1").items|Where-Object id -eq $date
 if(!$gone){throw 'removed'}
 $null=Invoke-Calendar "$p/restoreCaseDate/$([guid]::NewGuid())" @{caseDateId=$date;caseId=1;expectedRowVer=$gone.rowVer}
 if((Read-Ids "select count(*) from dbo.CaseDates where Id=$date and ShaleClientId=1 and CaseId=1 and IsDeleted=0 and StartsAt='20280229 23:55'") -ne 1){throw 'restored'}
 'PASS date configuration, leap-day deadline, confirmation role, stale edit, removal and restoration'
}finally{
 $cn.Dispose()
 foreach($h in $accounts){$null=Invoke-WebRequest "$api/api/auth/logout" -NoProxy -Headers $h -Method Post -SkipHttpErrorCheck}
}