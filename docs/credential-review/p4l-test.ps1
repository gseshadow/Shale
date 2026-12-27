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
function Check-Report($route,$data=$null,$who=0,$expected=@(200)){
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


 $m='workspace/directory/report'
 $q=@{operation='STATUSES'}
 $ids=@((Check-Report "$m/cases" $q).statuses.id)
 if(!$ids.Count){throw 'statuses'}
 $q=@{operation='SUMMARY';statuses=$ids}
 $summary=(Check-Report "$m/cases" $q).summary
 $first=$summary|Where-Object caseCount -gt 0|Select-Object -First 1
 if(!$first){throw 'fixture'}
 $details=(Check-Report "$m/cases" @{operation='DETAILS';statuses=@($first.statusId)}).details
 if($details.Count -ne $first.caseCount){throw 'detail'}
 $q.operation='EXPORT'
 $rows=(Check-Report "$m/cases" $q).details
 if($rows.Count -ne ($summary|Measure-Object caseCount -Sum).Sum){throw 'export'}
 "statuses $($ids.Count) details $($details.Count) exported $($rows.Count)"
 $ids2=@((Check-Report "$m/cases" @{operation='STATUSES'} 2).statuses.id)
 $other=(Check-Report "$m/cases" @{operation='EXPORT';statuses=$ids2;tenant=1} 2).details
 if($other.Count -and ($rows.row.id|Where-Object {$_ -in $other.row.id})){throw 'tenant leak'}
 Check-Report "$m/cases" @{operation='SUMMARY';statuses=@(-1)} 0 400
 $empty=(Check-Report "$m/cases" @{operation='SUMMARY';statuses=$ids;start='2200-01-01'}).summary
 if(($empty|Measure-Object caseCount -Sum).Sum -ne 0){throw 'future'}
 foreach($mode in 'ALL','ENTITY_ACTIVITY','PHI_AUDIT'){
    $f=@{mode=$mode;admin=$true}
    Check-Report "$m/history" $f 0 403
    Check-Report "$m/history" $f 2 403
    $h=Check-Report "$m/history" $f 1
    if($h.events|Where-Object shaleClientId -ne 1){throw 'event tenant'}
    if($h.fields.Count -gt 500 -or $h.events.Count -gt 500){throw 'limit'}
    if($h.fields.Count -and 'stringValue' -in $h.fields[0].PSObject.Properties.Name){throw 'payload'}
    "$mode fields $($h.fields.Count) events $($h.events.Count)"
 }
 $result=Check-Report "$m/history" @{mode='PHI_AUDIT';fieldName='Case.Report.Export';userId=13} 1
 if(!($result.fields|Where-Object {$_.field -eq 'Case.Report.Export' -and $_.action -eq 'READ'})){throw 'read audit'}
 'PASS'
}catch{throw "verification failed at line $($_.InvocationInfo.ScriptLineNumber) status $($r.StatusCode)"}finally{$cn.Dispose()}
