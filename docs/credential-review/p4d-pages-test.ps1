# Disposable revision-2 fixture only. Requires the seeded LoadFixture batch.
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
function Invoke-Directory($route,$data,$who=0){
 $uri="$api/api/workspace/directory/$route"
 $headers=$accounts[$who]
 $r=if($null -eq $data){Invoke-WebRequest $uri -Headers $headers -NoProxy}else{
 Invoke-WebRequest $uri -Headers $headers -Method Post -ContentType application/json -Body ($data|ConvertTo-Json -Depth 10) -NoProxy}
 $v=$r.Headers['X-Shale-Directory-Revision'] -join ''
 return @{revision=$v;data=($r.Content|ConvertFrom-Json)}
}
function Read-Batch([int]$page,[int]$size=100){
 Invoke-Directory contacts @{page=$page;size=$size;text='LoadFixture'}
}
function Assert-Changed($before,$after){
 if(!$before.revision -or !$after.revision -or $before.revision -eq $after.revision){throw 'Missed a committed change'}
}
function Compare-Settled {
 $ids=@();$i=0;$revision=$null
 do{
  $part=Read-Batch $i
  if(!$revision){$revision=$part.revision}
  if(!$revision -or $revision -ne $part.revision){throw 'Unexpected mutation during comparison'}
  $ids+=$part.data.items.id
  $i++
 }while($ids.Count -lt $part.data.total -and $i -lt 40)
 $expected=@(Read-Ids "SELECT Id FROM dbo.Contacts WHERE ShaleClientId=1 AND IsDeleted=0 AND Name LIKE '%LoadFixture%' ORDER BY Name,Id")
 if(($expected -join ',') -ne ($ids -join ',') -or $ids.Count -ne ($ids|Sort-Object -Unique).Count){throw 'Authoritative mismatch'}
 "ordered $($ids.Count) across $i pages"
}
function Add-Pilot($suffix){
 $c=@{displayName="LoadFixture $suffix";structuredName=@{firstName='LoadFixture';lastName=$suffix};contactTypes=@();specialties=@();credentials=@();phoneNumbers=@();emailAddresses=@();addresses=@()}
 return (Invoke-Directory "contacts/create/$([guid]::NewGuid())" $c 1).data.id
}
function Remove-Pilot($id){
 $p=(Invoke-Directory "contacts/$id" $null 1).data
 $null=Invoke-Directory "contacts/remove/$([guid]::NewGuid())" @{id=$id;updated=$p.detail.updatedAt} 1
}
function Rename-Pilot($id,$name){
 $p=(Invoke-Directory "contacts/$id" $null 1).data
 $c=@{contactId=$id;displayName="LoadFixture $name";structuredName=@{firstName='LoadFixture';lastName=$name};expectedContactUpdatedAt=$p.detail.updatedAt;contactTypes=@();specialties=@();credentials=@();phoneNumbers=@();emailAddresses=@();addresses=@()}
 $null=Invoke-Directory "contacts/edit/$([guid]::NewGuid())" $c 1
}
try{
 $cn.Open()
 if((Read-Ids "select count(*) from dbo.ShaleDevFixtures where DB_NAME()='ShaleDev_P4CDev' and SERVERPROPERTY('InstanceName')='SQLEXPRESS' and CONNECTIONPROPERTY('net_transport')='Shared memory' and Code='cedar' and TenantId=1") -ne 1){throw 'scope'}
 $accounts+=Open-Pilot 'pilot@cedar.example.test'
 $accounts+=Open-Pilot 'pilotadmin@cedar.example.test'
 $accounts+=Open-Pilot 'pilot@lumen.example.test'
 $tag=[guid]::NewGuid().ToString('N').Substring(0,6)
 $before=Read-Batch 0
 if($before.data.total -lt 2000){throw 'Missing LoadFixture'}
 $id=Add-Pilot "AAA$tag"
 Assert-Changed $before (Read-Batch 1)
 Compare-Settled
 $before=Read-Batch 19
 $rank=Invoke-Directory search @{text='LoadFixture';page=0}
 Rename-Pilot $id "ZZZ$tag"
 $after=Read-Batch 20
 Assert-Changed $before $after
 if($before.data.total -ne $after.data.total -or $after.data.items[-1].id -ne $id){throw 'Wrong final boundary'}
 Assert-Changed $rank (Invoke-Directory search @{text='LoadFixture';page=1})
 Compare-Settled
 $before=Read-Batch 0 20
 Remove-Pilot $id
 $id=Add-Pilot "BBB$tag"
 $after=Read-Batch 1 20
 Assert-Changed $before $after
 if($before.data.total -ne $after.data.total){throw 'Replacement count'}
 foreach($name in 'CCC','AAA','ZZZ'){
   $before=Read-Batch 0
   Rename-Pilot $id "$name$tag"
   Assert-Changed $before (Read-Batch 1)
 }
 Compare-Settled
 $before=Read-Batch 19
 Remove-Pilot $id
 Assert-Changed $before (Read-Batch 20)
 Compare-Settled
 if((Invoke-Directory contacts @{page=0;size=20;text='LoadFixture'} 2).data.total -ne 0){throw 'Tenant leak'}
 # Move a synthetic partial match ahead of prefix matches by changing it to an exact surname.
 $id=Add-Pilot "ZLake199$tag"
 try {
  $rank=Invoke-Directory search @{text='Lake199';page=0}
  if($rank.data.contacts.id -contains $id){throw 'Initial rank'}
  Rename-Pilot $id 'Lake199'
  Assert-Changed $rank (Invoke-Directory search @{text='Lake199';page=1})
  $ids=@()
  for($i=0;$i -lt 10;$i++){
   $part=Invoke-Directory search @{text='Lake199';page=$i}
   if(!$i){$revision=$part.revision}
   if(!$revision -or $revision -ne $part.revision){throw 'Unsettled rank'}
   foreach($item in $part.data.contacts){$ids+=$item.id}
   if(!$part.data.more){break}
  }
  $expected=@(Read-Ids "select Id from dbo.Contacts where ShaleClientId=1 and IsDeleted=0 and FirstName='LoadFixture' and LastName like '%Lake199%' order by case when LastName='Lake199' then 0 else 1 end,Name,convert(varchar(20),Id)")
  if($ids.Count -lt 10 -or $ids[0..1] -notcontains $id -or ($ids -join ',') -ne ($expected -join ',')){throw 'Rank mismatch'}
  "ranked $($ids.Count)"
 } finally {Remove-Pilot $id}
 # Reassign one disposable member across the boundary.
 $m=(Read-Ids "select top 1 Id from dbo.Contacts where ShaleClientId=1 and OrganizationId=4 and FirstName='BatchP4D' order by LastName,Id")
 if(!$m){throw 'Missing member batch'}
 $previous=Invoke-Directory 'organizations/4/contacts/0' $null
 foreach($org in 1,4) {
  $row=(Invoke-Directory "revision/contacts/$m" $null 1).data
  $null=Invoke-Directory "contacts/organization/$([guid]::NewGuid())" @{id=$m;updated=$row.updated;organization=$org} 1
  $next=Invoke-Directory 'organizations/4/contacts/20' $null
  Assert-Changed $previous $next
  $previous=$next
 }
 $ids=@()
 for($offset=0;$offset -lt 400;$offset+=20){
  $part=Invoke-Directory "organizations/4/contacts/$offset" $null
  $ids+=$part.data.entries.id
  if(!$part.data.more){break}
 }
 $expected=@(Read-Ids "select Id from dbo.Contacts where ShaleClientId=1 and OrganizationId=4 and IsDeleted=0 order by LastName,FirstName,Id")
 if(($expected -join ',') -ne ($ids -join ',')){throw 'Member mismatch'}
 "members $($ids.Count)"

 # Legacy relationships have no directory write endpoint. Change only disposable
 # fixture keys and put them back before checking the complete post-change order.
 $old=Invoke-Directory 'related/contacts/1/0' $null
 $links=Invoke-Directory 'contacts/1/shared-links/0' $null
 $one=Read-Ids "select min(s.Id) from dbo.CaseLinkShares s join dbo.CaseLinks c on c.Id=s.CaseLinkId join dbo.ExternalLinks e on e.Id=c.ExternalLinkId where s.ContactId=1 and s.IsDeleted=0 and e.DisplayName like 'P4D Large fixture %'"
 $two=Read-Ids "select min(s.Id) from dbo.CaseLinkShares s join dbo.CaseLinks c on c.Id=s.CaseLinkId join dbo.ExternalLinks e on e.Id=c.ExternalLinkId where s.ContactId=1 and s.IsDeleted=1 and e.DisplayName like 'P4D Large fixture %'"
 if($one -is [DBNull] -or $two -is [DBNull]){throw 'Missing link fixture'}
 function Set-LabRelationships([int]$from,[int]$to,[long]$remove,[long]$restore) {
   $cmd=$cn.CreateCommand()
   $cmd.CommandText="SET XACT_ABORT ON;BEGIN TRAN;
   update dbo.CaseParties set CaseId=$to where Id=7 and ContactId=1 and CaseId=$from and ParticipantTenant is null and exists(select 1 from dbo.Cases where id=$to and ShaleClientId=1);
   if @@rowcount<>1 throw 51499,'case fixture',1;
   update dbo.CaseLinkShares set IsDeleted=1,DeletedAt=sysutcdatetime(),DeletedByUserId=13 where Id=$remove and ContactId=1 and ShaleClientId=1 and IsDeleted=0;
   if @@rowcount<>1 throw 51499,'link fixture',1;
   update dbo.CaseLinkShares set IsDeleted=0,DeletedAt=null,DeletedByUserId=null where Id=$restore and ContactId=1 and ShaleClientId=1 and IsDeleted=1;
   if @@rowcount<>1 throw 51499,'link fixture',1;
   COMMIT;"
   $null=$cmd.ExecuteNonQuery()
 }
 Set-LabRelationships 6 783 $one $two
 try{
  Assert-Changed $old (Invoke-Directory 'related/contacts/1/100' $null)
  Assert-Changed $links (Invoke-Directory 'contacts/1/shared-links/1' $null)
 }finally{Set-LabRelationships 783 6 $two $one}
 $ids=@()
 for($offset=0;$offset -lt 4000;$offset+=100){
  $part=Invoke-Directory "related/contacts/1/$offset" $null
  $ids+=$part.data.cases.relationshipId
  if(!$part.data.more){break}
 }
 $expected=@(Read-Ids "select cp.Id from dbo.ActiveCaseParties cp join dbo.Cases c on c.id=cp.CaseId and c.ShaleClientId=1 where cp.ContactId=1 and isnull(c.IsDeleted,0)=0 order by case when cp.IsPrimary=1 then 0 else 1 end,c.Name,c.Id,cp.Id")
 if(($expected -join ',') -ne ($ids -join ',')){throw 'Related mismatch'}
 "related $($ids.Count)"
 $ids=@()
 for($i=0;$i -lt 20;$i++){
  $part=Invoke-Directory "contacts/1/shared-links/$i" $null
  $ids+=@($part.data.rows|Select-Object -First 50|ForEach-Object {$_.caseLink.caseLinkId})
  if($part.data.rows.Count -le 50){break}
 }
 $expected=@(Read-Ids "select cl.Id from dbo.CaseLinkShares s join dbo.CaseLinks cl on cl.Id=s.CaseLinkId join dbo.ExternalLinks e on e.Id=cl.ExternalLinkId join dbo.Cases c on c.Id=cl.CaseId join dbo.LinkTypes lt on lt.Id=e.LinkTypeId where s.ShaleClientId=1 and s.ContactId=1 and s.IsDeleted=0 and cl.IsDeleted=0 and e.IsDeleted=0 order by lower(c.Name),c.Id,cl.IsPrimary desc,lower(lt.Name),cl.SortOrder,lower(e.DisplayName),cl.Id")
 if(($expected -join ',') -ne ($ids -join ',')){throw 'Links mismatch'}
 "links $($ids.Count)"
 'PASS'
} finally {
 foreach($h in $accounts){$null=Invoke-WebRequest "$api/api/auth/logout" -NoProxy -Headers $h -Method Post -SkipHttpErrorCheck}
 $cn.Dispose()
}
