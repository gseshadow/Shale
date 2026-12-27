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
function Check-Admin($route,$data=$null,$who=0,$expected=@(200)){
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



 foreach($path in 'admin/sessions','admin/application-instances','admin/application-instances/version-distribution'){
    Check-Admin $path $null 0 403
    Check-Admin $path $null 2 403
    $result=Check-Admin $path $null 1
    if($path -eq 'admin/application-instances' -and ($result.items|Where-Object userId -eq 14)){throw 'instance scope'}
    "read $path OK"
 }
 $releases=Check-Admin 'application-releases?channel=DEVELOPMENT&after=0.0.0'
 if(!$releases.Count){throw 'synthetic metadata required'}
 "synthetic releases $($releases.Count)"
 Check-Admin 'application-releases/policy/current?channel=DEVELOPMENT' $null 0 @(200,204)|Out-Null
 $list=Check-Admin 'admin/sessions?activeOnly=true&userId=13' $null 1
 if(!$list.items.Count -or ($list.items|Where-Object userId -ne 13)){throw 'filter'}
 foreach($index in 0,2){
   $self=Check-Admin 'sessions' $null $index
   $sid=($self|Where-Object currentSession).sessionId
   if(!$sid){throw 'current'}
   if($index -eq 2){$outside=$sid}else{$target=$sid}
 }
 Check-Admin "admin/sessions/$target/revoke" @{} 2 403
 Check-Admin "admin/sessions/$outside/revoke" @{} 1 @(204,403,404)
 Check-Admin 'sessions' $null 2|Out-Null
 Check-Admin "admin/sessions/$target/revoke" @{} 1 204
 Check-Admin 'sessions' $null 0 401
 if(!(Read-Ids "SELECT COUNT(*) FROM dbo.SessionSecurityAuditLog WHERE TargetSessionId='$target' AND ActorUserId=15 AND ShaleClientId=1")){throw 'audit'}
 if((Read-Ids "SELECT COUNT(DISTINCT ReadType) FROM dbo.AdministrativeReadAuditLog WHERE ShaleClientId=1 AND ActorUserId=15 AND ReadType IN ('APPLICATION_INSTANCE_RECENT_LIST','APPLICATION_INSTANCE_VERSION_DISTRIBUTION') AND OccurredAt>=DATEADD(minute,-1,SYSUTCDATETIME())") -ne 2){throw 'instance audit'}
 'revocation and audit OK'
}catch{throw "verification failed at line $($_.InvocationInfo.ScriptLineNumber) $($_.Exception.Message -replace '^(?!Unexpected [0-9]+).*','')"}finally{$cn.Dispose()}
