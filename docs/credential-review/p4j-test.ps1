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
function Invoke-Employee($route,$data=$null,$who=0,$expected=@(200)){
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

 $m='workspace/directory/employees'
 foreach($path in 'team','detail/13','cases/13','tasks/13','roles','assignments/13','management/true','definitions'){
    $x=Invoke-Employee "$m/$path" $null 1
    "$path OK"
 }
 Invoke-Employee "$m/management/true" $null 0 403
 Invoke-Employee "$m/detail/13" $null 2 404
 'denials OK'
 $tag=[guid]::NewGuid().ToString('N').Substring(0,10)
 $nonce=[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
 $new=@{nonce=$nonce;user=@{firstName='Test';lastName="Pilot$tag";initials='TP';color='#113355';email="j$tag@cedar.example.test";temporaryPassword=([guid]::NewGuid().ToString('N')+'!3Ab');admin=$false;attorney=$false}}
 $url="$m/create/$([guid]::NewGuid())"
 Invoke-Employee $url $new 0 403
 $id=(Invoke-Employee $url $new 1).id
 if(!(Invoke-Employee $url $new 1).replayed){throw 'replay'}
 $temporary=Invoke-RestMethod "$api/api/auth/desktop-session" -NoProxy -Method Post -ContentType application/json -Body (@{email=$new.user.email;password=$new.user.temporaryPassword}|ConvertTo-Json)
 $accounts+=@{Authorization="Bearer $($temporary.accessToken)"}
 Invoke-Employee "$m/detail/$id" $null 3|Out-Null
 $new.user.firstName='Other'
 Invoke-Employee $url $new 1 409
 'create replay OK'
 function TargetRow { (Invoke-Employee "$m/management/true" $null 1).users|Where-Object id -eq $id }
 $role=@{shaleClientId=1;actorUserId=15;name="Fixture $tag"}
 $rid=(Invoke-Employee "$m/role-add/$([guid]::NewGuid())" $role 1).id
 $row=TargetRow
 $profile=@{userId=$id;expectedRowVer=$row.rowVer;firstName='Edited';lastName=$row.lastName;email=$row.email;phone=$row.phone;initials='TP';color=$row.color;roleIds=@()}
 $edit=@{profile=$profile;desired=@($rid);baseline=@()}
 Invoke-Employee "$m/edit/$([guid]::NewGuid())" $edit 0 403
 Invoke-Employee "$m/edit/$([guid]::NewGuid())" $edit 1|Out-Null
 Invoke-Employee "$m/edit/$([guid]::NewGuid())" $edit 1 409
 if((TargetRow).firstName -ne 'Edited' -or !(Invoke-Employee "$m/assignments/$id" $null 1).items){throw 'assignment'}
 $profile.expectedRowVer=(TargetRow).rowVer
 $profile.firstName='Rollback'
 Invoke-Employee "$m/edit/$([guid]::NewGuid())" $edit 1 409
 $edit.baseline=@((Invoke-Employee "$m/management/true" $null 1).assignments."$id")
 $edit.desired=@(-1)
 Invoke-Employee "$m/edit/$([guid]::NewGuid())" $edit 1 409
 if((TargetRow).firstName -ne 'Edited'){throw 'rollback'}
 $audit=Read-Ids "select count(*) from dbo.EntityActionAuditLog where ShaleClientId=1 and EntityType='USER' and EntityId=$([int]$id) and Action='UPDATED'"
 if($audit -ne 1){throw 'audit'}
 'edit assignment stale rollback audit OK'
 foreach($op in 'deactivate','reactivate','remove'){
    $version=@{userId=$id;rowVer=(TargetRow).rowVer}
    Invoke-Employee "$m/$op/$([guid]::NewGuid())" $version 1|Out-Null
    if($op -eq 'remove'){if(TargetRow){throw 'removed'}}
    elseif((TargetRow).deleted -ne ($op -eq 'deactivate')){throw 'status'}
    if($op -eq 'deactivate'){Invoke-Employee "$m/detail/$id" $null 3 @(401,403)}
    "$op OK"
 }
 } catch {
    throw "Disposable employee verification failed at line $($_.InvocationInfo.ScriptLineNumber)"
 } finally { $cn.Dispose() }
