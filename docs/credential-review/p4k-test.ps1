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
 $accounts+=Open-Pilot 'pilot@lumen.example.test'

 $m='workspace/directory/config'
 $tag=[guid]::NewGuid().ToString('N').Substring(0,9)
 foreach($path in 'contacts/CONTACT_TYPE','contacts/SPECIALTY','contacts/CREDENTIAL','organizations','areas','statuses','policy','mappings'){
    Check-Configuration "$m/$path" $null 0 403
    Check-Configuration "$m/$path" $null 1|Out-Null
 }
 'management reads and denials OK'
 $q=@{shaleClientId=1;actorUserId=15;category='CONTACT_TYPE';name="Fixture $tag";systemKey="TEST_$tag";color='#255566';active=$true;sortOrder=80}
 $url="$m/createDefinition/$([guid]::NewGuid())"
 Check-Configuration $url $q 0 403
 $id=(Check-Configuration $url $q 1).id
 if(!(Check-Configuration $url $q 1).replayed){throw 'receipt'}
 $q.name="Next $tag"
 Check-Configuration $url $q 1 409
 $q.definitionId=$id
 $q.expectedRowVer=((Check-Configuration "$m/contacts/CONTACT_TYPE" $null 1).items|Where-Object id -eq $id).rowVer
 Check-Configuration "$m/updateDefinition/$([guid]::NewGuid())" $q 1|Out-Null
 Check-Configuration "$m/updateDefinition/$([guid]::NewGuid())" $q 1 409
 'contact create replay and conflict OK'
 $org=@{shaleClientId=1;actorUserId=15;name="Fixture $tag";systemKey="org_$tag";color='#113366';active=$true;sortOrder=81}
 $oid=(Check-Configuration "$m/createOrganizationType/$([guid]::NewGuid())" $org 1).id
 if(!((Check-Configuration "$m/organizations" $null 1).items|Where-Object organizationTypeId -eq $oid)){throw 'organization'}
 'organization OK'
 $areas=Check-Configuration "$m/areas" $null 1
 $a=@{version=$areas.version;command=@{shaleClientId=1;name="Fixture $tag";color='#113366';active=$true}}
 $aid=(Check-Configuration "$m/createPracticeArea/$([guid]::NewGuid())" $a 1).id
 Check-Configuration "$m/createPracticeArea/$([guid]::NewGuid())" $a 1 409
 if(!((Check-Configuration "$m/areas" $null 1).tenant|Where-Object id -eq $aid)){throw 'area'}
 'practice area conflict OK'
 $statuses=Check-Configuration "$m/statuses" $null 1
 $b=@{version=$statuses.version;command=@{shaleClientId=1;name="Fixture $tag";color='#113366';closed=$false;sortOrder=81}}
 $sid=(Check-Configuration "$m/createCaseStatus/$([guid]::NewGuid())" $b 1).id
 Check-Configuration "$m/createCaseStatus/$([guid]::NewGuid())" $b 1 409
 if(!((Check-Configuration "$m/statuses" $null 1).tenant|Where-Object id -eq $sid)){throw 'status'}
 'status conflict OK'
 $word="fixture$tag"
 $id=(Check-Configuration "$m/addWord/$([guid]::NewGuid())" @{word=$word;id=0}).id
 if((Check-Configuration "$m/words" $null 2).items|Where-Object word -eq $word){throw 'tenant'}
 Check-Configuration "$m/removeWord/$([guid]::NewGuid())" @{word=$word;id=$id}|Out-Null
 'dictionary isolation OK'

 $p=Check-Configuration "$m/policy" $null 1
 $next=if($p.dueDatePolicy -eq 'WARN'){'OPTIONAL'}else{'WARN'}
 $change=@{shaleClientId=1;actorUserId=15;configurationId=$p.id;dueDatePolicy=$next;expectedRowVer=$p.rowVer}
 Check-Configuration "$m/policy/$([guid]::NewGuid())" $change 0 403
 $change.shaleClientId=2
 Check-Configuration "$m/policy/$([guid]::NewGuid())" $change 1 403
 $change.shaleClientId=1
 Check-Configuration "$m/policy/$([guid]::NewGuid())" $change 1|Out-Null
 Check-Configuration "$m/policy/$([guid]::NewGuid())" $change 1 409
 $fresh=Check-Configuration "$m/policy" $null 1
 if($fresh.dueDatePolicy -ne $next){throw 'policy'}
 $change.expectedRowVer=$fresh.rowVer
 $change.dueDatePolicy=$p.dueDatePolicy
 Check-Configuration "$m/policy/$([guid]::NewGuid())" $change 1|Out-Null
 'policy conflict and tenant check OK'
 $n=Check-Configuration "$m/notifications"
 $old=$n.values.PSObject.Properties['TASK_ASSIGNED_TO_ME']
 $value=if($old){!$old.Value}else{$false}
 $pref=@{version=$n.version;values=@{TASK_ASSIGNED_TO_ME=$value}}
 Check-Configuration "$m/notifications/$([guid]::NewGuid())" $pref|Out-Null
 Check-Configuration "$m/notifications/$([guid]::NewGuid())" $pref 0 409
 if((Check-Configuration "$m/notifications").values.TASK_ASSIGNED_TO_ME -ne $value){throw 'preference'}
 'preference conflict OK'
 foreach($pair in @(@{kind='PRACTICE_AREA';entity=$aid},@{kind='CASE_STATUS';entity=$sid})){
    if((Read-Ids "select count(*) from dbo.EntityActionAuditLog where ShaleClientId=1 and ActorUserId=15 and EntityType='$($pair.kind)' and EntityId=$([int]$pair.entity) and Action='CREATED'") -ne 1){throw 'audit'}
 }
 'audit OK'

} catch {
    throw "Disposable configuration verification failed at line $($_.InvocationInfo.ScriptLineNumber)"
} finally { $cn.Dispose() }
