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
function Invoke-CaseCheck($route,$data=$null,$who=0,$expected=@(200)){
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

 $m='workspace/directory/management'
 $q=@{page=0;size=25;order='INTAKE_NEWEST';mode='UNRESTRICTED';statuses=@();text=''}
 $rows=Invoke-CaseCheck "$m/grid" $q
 if($rows.items.Count -gt 25 -or $rows.total -ne (Invoke-CaseCheck "$m/count" $q).value){throw 'grid'}
 foreach($route in 'statuses','defaults','contacts','organizations','form','number/1'){
    "checking $route"
    $null=Invoke-CaseCheck "$m/$route"
 }
 $null=Invoke-CaseCheck "$m/dates" @{ids=@(1)}
 $null=Invoke-CaseCheck "$m/duplicates" @{name='Synthetic'}
 $lumen=Read-Ids "select CaseId from dbo.ShaleDevFixtures where Code='lumen'"
 $profile=Invoke-CaseCheck "workspace/cases/$lumen" $null 2
 if($profile.tenant -ne 2){throw 'tenant'}
 $null=Invoke-CaseCheck "workspace/cases/1" $null 2 @(403,404)
 $null=Invoke-CaseCheck "$m/presentation/1" $null 0 @(403)
 $null=Invoke-CaseCheck "$m/presentation/1" $null 1
 $null=Invoke-CaseCheck "$m/intake-users/1" $null 1
 'profile and grid OK'
$defaults=Invoke-CaseCheck "$m/defaults"
$statuses=(Invoke-CaseCheck "$m/statuses").items
$form=Invoke-CaseCheck "$m/form"
$tag='P4I-'+[guid]::NewGuid().ToString('N').Substring(0,12)
$kind=$defaults.intakeType
$intake=@{shaleClientId=1;createdByUserId=13;caseName=$tag;intakeDate='2028-02-29';intakeTime='09:30:00';practiceAreaId=$defaults.areas[0].id;statusId=$statuses[0].id;clientFirstName='Synthetic';clientLastName='Fixture';clientPhone='2025550124';callerIsClient=$true;callerFirstName='Synthetic';callerLastName='Fixture';callerPhone='2025550124';description='Synthetic intake';summary='Synthetic summary';pendingParties=@();formConfigurationId=$form.id;formConfigurationRowVer=$form.rowVer;configuredDates=@(@{fieldKey="case_date:$kind";caseDateTypeId=$kind;value='2028-02-29';required=$false})}
$submit=@{intake=$intake}
$path="$m/submit/$([guid]::NewGuid())"
$saved=Invoke-CaseCheck $path $submit
$id=$saved.id
if($id -le 0 -or (Invoke-CaseCheck $path $submit).id -ne $id){throw 'receipt'}
$submit.intake.caseName="$tag-changed"
$null=Invoke-CaseCheck $path $submit 0 @(409)
$submit.intake.caseName=$tag
$null=Invoke-CaseCheck "$m/submit/$([guid]::NewGuid())" $submit 2 @(403)
'creation and replay OK'
if((Invoke-CaseCheck "$m/duplicates" @{name=$tag}).items.caseId -notcontains $id){throw 'match'}
'duplicate OK'
$detail=Invoke-CaseCheck "$m/detail/$id"
$null=Invoke-CaseCheck "$m/summary/$id"
$null=Invoke-CaseCheck "$m/loadMigratedCompatibilityDateSnapshot/$id"
'details OK'
$submit.mergeId=$id
$path="$m/submit/$([guid]::NewGuid())"
if((Invoke-CaseCheck $path $submit).id -ne $id -or (Invoke-CaseCheck $path $submit).id -ne $id){throw 'merge'}
'merge OK'
$detail=Invoke-CaseCheck "$m/detail/$id"
$types=(Invoke-CaseCheck "$m/listLinkTypes").items
"links $($types.Count)"
$contact=(Invoke-CaseCheck "$m/listCaseLinkShareContacts").items[0]
$create=@{caseId=$id;shaleClientId=1;actorUserId=13;linkTypeId=$types[0].id;displayName='Synthetic';url="https://example.test/$tag";primary=$true;shares=@(@{contactId=$contact.contactId;sharedAt='2028-02-29T12:00:00'})}
$path="$m/createCaseLinkWithShares/$([guid]::NewGuid())"
$linkId=(Invoke-CaseCheck $path $create).id
if((Invoke-CaseCheck $path $create).id -ne $linkId){throw 'link replay'}
$link=(Invoke-CaseCheck "$m/listCaseLinks/$id").items[0]
if($link.shares[0].contactId -ne $contact.contactId -or $link.caseLinkId -ne $linkId -or !$link.primary){throw 'primary'}
'link OK'
$change=@{caseId=$id;shaleClientId=1;actorUserId=13;caseLinkId=$linkId;expectedCaseLinkRowVer=$link.caseLinkRowVer}
$null=Invoke-CaseCheck "$m/deleteCaseLink/$([guid]::NewGuid())" $change
if((Invoke-CaseCheck "$m/listCaseLinks/$id").items.Count -ne 0){throw 'link delete'}
'link delete OK'
$s=Invoke-CaseCheck "$m/loadMigratedCompatibilityDateSnapshot/$id"
$changes=@{}
foreach($key in $s.dates.psobject.properties.Name){$changes[$key]=@{intent='UNCHANGED'}}
$changes.DATE_OF_INJURY=@{intent='CREATE';version=$s.dates.DATE_OF_INJURY.expectedAbsent.observedCaseRowVer;value=@{startsAt='2028-02-29T00:00:00';allDay=$true}}
$dates=@{caseId=$id;version=$s.caseRowVer;changes=$changes}
$path="$m/mutateMigratedCompatibilityDates/$([guid]::NewGuid())"
$null=Invoke-CaseCheck $path $dates
$null=Invoke-CaseCheck $path $dates
$null=Invoke-CaseCheck "$m/mutateMigratedCompatibilityDates/$([guid]::NewGuid())" $dates 0 @(409)
foreach($intent in 'UPDATE','CLEAR'){
 $s=Invoke-CaseCheck "$m/loadMigratedCompatibilityDateSnapshot/$id"
 $old=$s.dates.DATE_OF_INJURY
 if(!$old.occurrenceId){throw 'date missing'}
 $dates.version=$s.caseRowVer
 $changes.DATE_OF_INJURY=@{intent=$intent;version=$old.occurrenceRowVer;occurrenceId=$old.occurrenceId}
 if($intent -eq 'UPDATE'){
    if(([datetime]$old.startsAt).Day -ne 29){throw 'date boundary'}
    $changes.DATE_OF_INJURY.value=@{startsAt='2028-03-01T00:00:00';allDay=$true}
 }elseif(([datetime]$old.startsAt).Month -ne 3){throw 'update failed'}
 $null=Invoke-CaseCheck "$m/mutateMigratedCompatibilityDates/$([guid]::NewGuid())" $dates
}
$s=Invoke-CaseCheck "$m/loadMigratedCompatibilityDateSnapshot/$id"
if($s.dates.DATE_OF_INJURY.occurrenceId){throw 'clear failed'}
'embedded date OK'
$detail=Invoke-CaseCheck "$m/detail/$id"
$profile=Invoke-CaseCheck "workspace/cases/$id"
$edit=@{expectedRowVer=$detail.rowVer;name=$detail.caseName;primaryStatusId=$profile.overview.primaryStatusId;baselinePrimaryStatusId=$profile.overview.primaryStatusId}
foreach($field in 'caseId','caseNumber','practiceAreaId','description','acceptedDate','closedDate','deniedDate','clientEstate','officePrinterCode','medicalRecordsRequested','feeAgreementSigned','nonEngagementLetterSent','acceptedChronology','acceptedConsultantExpertSearch','acceptedTestifyingExpertSearch','acceptedMedicalLiterature','acceptedDetail','deniedChronology','deniedDetail','receivedUpdates'){$edit[$field]=$detail.$field}
$edit.summary="Edited $tag"
$path="$m/edit/$([guid]::NewGuid())"
$null=Invoke-CaseCheck $path $edit
$null=Invoke-CaseCheck $path $edit
$after=Invoke-CaseCheck "$m/detail/$id"
if($after.summary -ne $edit.summary){throw 'summary'}
'edit OK'
$null=Invoke-CaseCheck "$m/edit/$([guid]::NewGuid())" $edit 0 @(409)
$null=Invoke-CaseCheck "$m/edit/$([guid]::NewGuid())" $edit 2 @(403,404)
'conflict OK'
$delete=@{id=$id;version=$after.rowVer}
$path="$m/delete/$([guid]::NewGuid())"
$null=Invoke-CaseCheck $path $delete 1
$null=Invoke-CaseCheck $path $delete 1
$null=Invoke-CaseCheck "$m/detail/$id" $null 1 @(403,404)
'delete OK'
$delete.version=[Convert]::ToBase64String([byte[]]@(Read-Ids "SELECT RowVer FROM dbo.Cases WHERE Id=$id AND ShaleClientId=1 AND IsDeleted=1"))
$null=Invoke-CaseCheck "$m/restore/$([guid]::NewGuid())" $delete 1
$null=Invoke-CaseCheck "$m/detail/$id"
if((Read-Ids "select count(*) from dbo.EntityActionAuditLog where ShaleClientId=1 and EntityType='CASE' and EntityId=$id and Action in ('DELETED','RESTORED')") -ne 2){throw 'lifecycle audit'}
'restore OK'
}finally{$cn.Dispose()}
