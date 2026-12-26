# Run on a dedicated, disposable P4C revision-2 copy only. See p4d-followup.md.
param([ValidateSet('disable-first','commit-first','revoke','logout','employee','tenant','drop')][string]$Scenario,
      [switch]$ReadOnly)
$ErrorActionPreference='Stop'
if(!$Scenario -or ($ReadOnly -and $Scenario -in 'disable-first','commit-first','drop')){throw 'Invalid scenario'}
$who=if($Scenario -eq 'drop'){'pilotadmin@cedar.example.test'}else{'pilot@cedar.example.test'}
. ./tools/local-dev/Common.ps1
if ($api -notmatch '^http://(127[.]0[.]0[.]1|localhost):8080$'){throw 'scope'}
$headers=$null
$y=$null
try{
$body=@{email=$who;password=(Get-LocalSecret cedar)}|ConvertTo-Json
$x=Invoke-RestMethod "$api/api/auth/desktop-session" -NoProxy -Method Post -ContentType 'application/json' -Body $body
$headers=@{Authorization="Bearer $($x.accessToken)"}
$url="$api/api/workspace/role-permissions"
$cases="$api/api/workspace/cases"
function Invoke-RoleCheck($uri,$payload=$null){
 $r=if($null -eq $payload){Invoke-WebRequest $uri -NoProxy -Headers $headers -SkipHttpErrorCheck}else{Invoke-WebRequest $uri -NoProxy -Headers $headers -ContentType application/json -Method Post -Body ($payload|ConvertTo-Json -Depth 8) -SkipHttpErrorCheck}
 Write-Host "HTTP $($r.StatusCode)"
 if($r.StatusCode -eq 200){return ($r.Content|ConvertFrom-Json)}
}
$base="$api/api/workspace/directory"
if($Scenario -eq 'drop'){
$cn=[Data.SqlClient.SqlConnection]::new('Data Source=lpc:.\SQLEXPRESS;Initial Catalog=ShaleDev_P4CDev;Integrated Security=true;TrustServerCertificate=true;Pooling=false');try{$cn.Open();$q=$cn.CreateCommand();$q.CommandText="IF SERVERPROPERTY('InstanceName')<>N'SQLEXPRESS' OR CONNECTIONPROPERTY('net_transport')<>N'Shared memory' OR DB_NAME()<>N'ShaleDev_P4CDev' THROW 51000,'scope',1;";$null=$q.ExecuteNonQuery()
$q.CommandText="IF NOT EXISTS(SELECT 1 FROM dbo.ShaleDevFixtures WHERE Code='cedar' AND TenantId=1) OR NOT EXISTS(SELECT 1 FROM dbo.Contacts WHERE Id=6009 AND ShaleClientId=1 AND Name LIKE 'P4D%') THROW 51499,'Unexpected fixture',1"
$null=$q.ExecuteNonQuery()
function Set-Fixture([string]$sql){$q.CommandText=$sql;$null=$q.ExecuteNonQuery()}
function Read-Number($sql){$q.CommandText=$sql;return $q.ExecuteScalar()}
$client=[Net.Http.HttpClient]::new([Net.Http.HttpClientHandler]@{UseProxy=$false})
$client.DefaultRequestHeaders.Authorization=[Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer',$x.accessToken)
$o=Invoke-RoleCheck "$base/contacts/6009"
if(!$o.detail.updatedAt){throw 'fixture'}
$lab="$PWD\target\p4dlab"
function Invoke-Dropped($route,$payload){
$rid=[guid]::NewGuid()
$url="$base/$route/$rid"
$content=[Net.Http.StringContent]::new(($payload|ConvertTo-Json -Depth 9),[Text.Encoding]::UTF8,'application/json')
$null=New-Item -ItemType File "$lab/committed.arm"
try{
$job=$client.PostAsync($url,$content)
for($i=0;$i -lt 800;$i++){if((Test-Path "$lab/waiting") -or $job.IsCompleted){break};Start-Sleep -Milliseconds 25}
if(!(Test-Path "$lab/waiting") -or $job.IsCompleted){"$route failed $([int]$job.Result.StatusCode)"|Write-Host;throw 'no commit'}
$check="SELECT COUNT(*) FROM dbo.DirectoryReceipts WHERE RequestId='$rid' AND ShaleClientId=1"
if((Read-Number $check) -ne 1){throw 'receipt'}
$client.CancelPendingRequests()
try{$null=$job.GetAwaiter().GetResult()}catch{}
if(!$job.IsCanceled){throw 'not canceled'}
}finally{
if(Test-Path "$lab/waiting"){Remove-Item -LiteralPath "$lab/waiting";$null=New-Item -ItemType File "$lab/release"}
if(Test-Path "$lab/committed.arm"){Remove-Item -LiteralPath "$lab/committed.arm"}
}
$again=Invoke-RoleCheck $url $payload
if(!$again.replayed -or (Read-Number $check) -ne 1){throw 'duplicate'}
Write-Host "$route interrupted and reconciled $($again.id)"
return $again.id
}
$tag=[guid]::NewGuid().ToString('N').Substring(0,6)
$create=@{displayName="Replay Test $tag";structuredName=@{firstName='Replay';lastName="Test $tag"};contactTypes=@();specialties=@();credentials=@();phoneNumbers=@();emailAddresses=@();addresses=@()}
$person=Invoke-Dropped contacts/create $create
$p=Invoke-RoleCheck "$base/contacts/$person"
$create.contactId=$person;$create.expectedContactUpdatedAt=$p.detail.updatedAt;$create.notes='Edited'
$null=Invoke-Dropped contacts/edit $create
$empty=@{owned=$true;rows=@()}
$org=@{id=0;fields=@{name="P4D Replay $tag"};assignments=@(@{organizationTypeId=1;primary=$true;sortOrder=1});methods=@{phones=$empty;emails=$empty;addresses=$empty;websites=$empty}}

$firm=Invoke-Dropped organizations/save $org
$profile=Invoke-RoleCheck "$base/organizations/$firm"
$assignment=$profile.types.assignments[0]
$org.id=$firm;$org.version=$profile.version;$org.fields.notes='Edited'
$org.assignments[0].assignmentId=$assignment.assignmentId;$org.assignments[0].expectedRowVer=$assignment.rowVer
$null=Invoke-Dropped organizations/save $org
foreach($id in @($firm,4,$null)){
$p=Invoke-RoleCheck "$base/contacts/$person"
$null=Invoke-Dropped contacts/organization @{id=$person;updated=$p.detail.updatedAt;organization=$id}
}
$p=Invoke-RoleCheck "$base/contacts/$person"
$null=Invoke-Dropped contacts/remove @{id=$person;updated=$p.detail.updatedAt}
$profile=Invoke-RoleCheck "$base/organizations/$firm"
$null=Invoke-Dropped organizations/remove @{id=$firm;version=$profile.version}
$removed=Invoke-RoleCheck "$base/organizations" @{shaleClientId=1;pageSize=100;offset=0;searchText=$tag;lifecycleMode='REMOVED_ONLY'}
$row=$removed.page.items|Where-Object id -eq $firm
$null=Invoke-Dropped organizations/restore @{id=$firm;version=$row.rowVer}
}finally{$cn.Dispose();$client.Dispose()}
return
}
$cn=[Data.SqlClient.SqlConnection]::new('Data Source=lpc:.\SQLEXPRESS;Initial Catalog=ShaleDev_P4CDev;Integrated Security=true;TrustServerCertificate=true;Pooling=false');try{$cn.Open();$q=$cn.CreateCommand();$q.CommandText="IF SERVERPROPERTY('InstanceName')<>N'SQLEXPRESS' OR CONNECTIONPROPERTY('net_transport')<>N'Shared memory' OR DB_NAME()<>N'ShaleDev_P4CDev' THROW 51000,'scope',1;";$null=$q.ExecuteNonQuery()
$q.CommandText="IF NOT EXISTS(SELECT 1 FROM dbo.ShaleDevFixtures WHERE Code='cedar' AND TenantId=1) OR NOT EXISTS(SELECT 1 FROM dbo.Contacts WHERE Id=6009 AND ShaleClientId=1 AND Name LIKE 'P4D%') THROW 51499,'Unexpected fixture',1"
$null=$q.ExecuteNonQuery()
function Set-Fixture([string]$sql){$q.CommandText=$sql;$null=$q.ExecuteNonQuery()}
function Read-Number($sql){$q.CommandText=$sql;return $q.ExecuteScalar()}
$client=[Net.Http.HttpClient]::new([Net.Http.HttpClientHandler]@{UseProxy=$false})
$client.DefaultRequestHeaders.Authorization=[Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer',$x.accessToken)
$o=Invoke-RoleCheck "$base/contacts/6009"
if(!$o.detail.updatedAt){throw 'fixture'}
$lab="$PWD\target\p4dlab"
$restore=$false
$rid=[guid]::NewGuid()
$original=Read-Number "SELECT OrganizationId FROM dbo.Contacts WHERE Id=6009 AND ShaleClientId=1"
$org=if($original -eq 4){1}else{4}
$check="SELECT COUNT(*) FROM dbo.DirectoryReceipts WHERE RequestId='$rid' and ActorId=13 and ShaleClientId=1 and EntityId=6009"
$count="SELECT COUNT(*) FROM dbo.EntityActionAuditLog WHERE EntityType='CONTACT' AND EntityId=6009"
$view="SELECT COUNT(*) FROM dbo.auditLog WHERE objectId=6009 AND userId=13"
$before=Read-Number $count
$v=Read-Number $view
$phase=switch($Scenario){'disable-first'{'before'} 'commit-first'{'committed'} default{'pending'}}
$expect=[int]($phase -eq 'committed')
$status=if($expect){200}elseif($phase -eq 'before'){403}else{401}

if((Test-Path "$lab/waiting") -or (Test-Path "$lab/release")){throw 'unexpected'}
$content=[Net.Http.StringContent]::new((@{id=6009;organization=$org;updated=$o.detail.updatedAt}|ConvertTo-Json),[Text.Encoding]::UTF8,'application/json')
$null=New-Item -ItemType File "$lab/$phase.arm"
$job=if($readOnly){$client.GetAsync("$base/contacts/6009")}else{$client.PostAsync("$base/contacts/organization/$rid",$content)}
for($i=0;$i -lt 600;$i++){if(Test-Path "$lab/waiting"){break};if($job.IsCompleted){break};Start-Sleep -Milliseconds 25}
if(!(Test-Path "$lab/waiting") -or $job.IsCompleted){throw 'no barrier'}
"reached $phase"
if($phase -eq 'committed' -and ((Read-Number $check) -ne 1 -or (Read-Number $count) -ne ($before+1))){throw 'commit order'}
switch($Scenario){
 {$_ -in 'disable-first','commit-first'} {
  if((Read-Number "SELECT count(*) FROM dbo.Users WHERE Id=13 AND ShaleClientId=1 AND is_deleted=0") -ne 1){throw 'fixture'}
  $restore=$true
  Set-Fixture "UPDATE dbo.Users SET is_deleted=1 WHERE Id=13 AND ShaleClientId=1"
  if((Read-Number "SELECT count(*) FROM dbo.Users WHERE Id=13 AND ShaleClientId=1 AND is_deleted=1") -ne 1){throw 'disable'}
 }
 'revoke' {
  $admin=Invoke-RestMethod "$api/api/auth/desktop-session" -NoProxy -Method Post -ContentType application/json -Body ($body.Replace('pilot@','pilotadmin@'))
$old=$headers;$headers=@{Authorization="Bearer $($admin.accessToken)"}
try{$result=Invoke-WebRequest "$api/api/admin/sessions/$($x.sessionId)/revoke" -NoProxy -Headers $headers -Method Post -ContentType application/json -Body '{}'
  if($result.StatusCode -ne 204){throw 'revocation failed'}}finally{Invoke-RoleCheck "$api/api/auth/logout" @{};$headers=$old}
 }
 default {
  $r0=Invoke-RoleCheck "$api/api/auth/logout" @{}
  if(!$r0.revoked){throw 'logout'}
  if($Scenario -ne 'logout'){
   $target=if($Scenario -eq 'employee'){'pilotadmin@cedar.example.test'}else{'pilot@lumen.example.test'}
   $y=Invoke-RestMethod "$api/api/auth/desktop-session" -NoProxy -Method Post -ContentType application/json -Body ($body.Replace($who,$target))
   if(!$y.accessToken -or $y.sessionId -eq $x.sessionId){throw 'switch'}
  }
 }
}
if($job.IsCompleted){throw 'barrier expired'}
$null=New-Item -ItemType File "$lab/release"
$r=$job.GetAwaiter().GetResult()
$receipts=Read-Number $check
$edits=(Read-Number $count)-$before
$reads=(Read-Number $view)-$v
$changed=(Read-Number "SELECT OrganizationId FROM dbo.Contacts WHERE Id=6009 AND ShaleClientId=1") -eq $org
"response $([int]$r.StatusCode) receipts $receipts editAudit $edits readAudit $reads changed $changed"
if($receipts -ne $expect -or $edits -ne $expect -or $reads -ne 0 -or [int]$changed -ne $expect -or [int]$r.StatusCode -notin @($status)){throw 'state'}
'PASS'
}finally{
if($restore){Set-Fixture "UPDATE dbo.Users SET is_deleted=0 WHERE id=13 and ShaleClientId=1"}
if(Test-Path "$lab/waiting"){Remove-Item -LiteralPath "$lab/waiting"}
if(Test-Path "$lab/$phase.arm"){Remove-Item -LiteralPath "$lab/$phase.arm"}
$cn.Dispose();$client.Dispose()}
}finally{
 if($headers){$null=Invoke-WebRequest "$api/api/auth/logout" -NoProxy -Headers $headers -Method Post -SkipHttpErrorCheck}
 if($y){$null=Invoke-WebRequest "$api/api/auth/logout" -NoProxy -Headers @{Authorization="Bearer $($y.accessToken)"} -Method Post -SkipHttpErrorCheck}
}
