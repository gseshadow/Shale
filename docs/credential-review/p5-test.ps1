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
function Check-Release($route,$data=$null,$who=0,$expected=@(200)){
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




 $m='workspace/release-state'
 $catalog=Check-Release 'application-releases?channel=PRODUCTION&after=0.0.0'
 $fixture=@($catalog|Where-Object summary -eq 'P5 synthetic notes')
 if($fixture.Count -ne 1){throw 'synthetic release required'}
 $target=$fixture[0].id
 $state=(Check-Release $m).current
 if(!$state -or $state.releaseId -ne $target){throw 'dismiss from the pilot desktop first'}
 $other=(Check-Release $m $null 2).current
 if($other){throw 'other firm must start fresh'}
 $repeat=(Check-Release $m @{releaseId=$target;tenant=2;userId=14}).current
 if($repeat.rowVersion -ne $state.rowVersion -or $repeat.userId -ne 13){throw 'idempotence'}
 if((Check-Release $m $null 2).current){throw 'cross-tenant state'}
 Check-Release $m @{releaseId=-1} 0 400
 Check-Release $m @{releaseId=$target;expectedRowVersion='AQ=='} 0 400
 'PASS release replay, owner and isolation'
}finally{$cn.Dispose()}
