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
function Invoke-Material($route,$data=$null,$who=0,$expected=@(200)){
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
 $p='workspace/directory/requests/1'
 $inv='cases/1/materials'
 $q=@{shaleClientId=2;actorUserId=14;caseId=1;materialTypeId=1;title="P4G $tag";requestedFromContactId=1;requestMethod='PORTAL';status='DRAFT';requestedByUserId=15;requestedAt='2026-12-21T12:00:00'}
 $key=[guid]::NewGuid()
 $first=Invoke-Material "$p/create/$key" $q 1
 $id=[int]$first.id
 $again=Invoke-Material "$p/create/$key" $q 1
 if(!$again.replayed -or $again.id -ne $id){throw 'request replay'}
 $q.title+=" edited"
 $null=Invoke-Material "$p/create/$key" $q 1 @(409)
 $null=Invoke-Material "$p/detail/$id" $null 2 @(403,404)
 $null=Invoke-Material "workspace/directory/requests/settings/listMaterialTypesForAdministration" $null 0 @(403)
 $null=Invoke-Material "workspace/directory/requests/settings/listMaterialTypesForAdministration" $null 1
 $det=Invoke-Material "$p/detail/$id" $null 1
 if($det.createdByUserId -ne 15 -or $det.shaleClientId -ne 1){throw 'scope'}
 $q.materialRequestId=$id
 $q.rowVer=$det.rowVer
 $null=Invoke-Material "$p/edit/$([guid]::NewGuid())" $q 1
 $null=Invoke-Material "$p/edit/$([guid]::NewGuid())" $q 3 @(409)
 'PASS request scope, administrator checks, durable replay, changed payload and stale edit'
 $item=@{caseId=1;materialRequestId=$id;materialTypeId=1;format='ELECTRONIC_FILE';name="P4G item $tag";sourceContactId=1;receivedByUserId=15;receivedAt='2026-12-22T12:00:00';completeness='UNKNOWN';custodyStatus='IN_FIRM_CUSTODY'}
 foreach($choice in 'PARTIAL','FULFILLED'){
  $det=Invoke-Material "$p/detail/$id" $null 1
  $body=@{item=$item;token=[guid]::NewGuid();requestVersion=$det.rowVer;choice=$choice}
  $res=Invoke-Material "$inv/receive" $body 1
  $again=Invoke-Material "$inv/receive" $body 1
  if(!$again.replayed -or $again.id -ne $res.id){throw 'receipt replay'}
  $expected=if($choice -eq 'PARTIAL'){'PARTIALLY_RECEIVED'}else{'FULLY_RECEIVED'}
  if((Invoke-Material "$p/detail/$id" $null 1).status -ne $expected){throw 'status'}
  $null=Invoke-Material "$inv/$($res.id)" $null 2 @(403,404)
 }
 if((Read-Ids "select count(*) from dbo.MaterialItems where ShaleClientId=1 and CaseId=1 and MaterialRequestId=$id") -ne 2){throw 'duplicate'}
 $material=[int]$res.id
 $detail=Invoke-Material "$inv/$material" $null 1
 $move=@{caseId=1;materialItemId=$material;storageLocation='P4G first';expectedRowVer=$detail.rowVer}
 $null=Invoke-Material "$inv/changeMaterialItemLocation" $move 1
 $move.storageLocation='P4G stale'
 $null=Invoke-Material "$inv/changeMaterialItemLocation" $move 3 @(409)
 if((Invoke-Material "$inv/$material" $null 1).storageLocation -ne 'P4G first'){throw 'unexpected move'}
 'PASS committed move, stale location conflict and authoritative reload'
 'PASS partial and complete fulfillment, duplicate suppression, cross-tenant denial and two associated items'
}finally{
 $cn.Dispose()
 foreach($h in $accounts){$null=Invoke-WebRequest "$api/api/auth/logout" -NoProxy -Headers $h -Method Post -SkipHttpErrorCheck}
}