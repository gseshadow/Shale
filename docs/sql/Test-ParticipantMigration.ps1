# Synthetic-only fixture. No connection parameter and no existing database is reused.
$ErrorActionPreference='Stop'
$c=[System.Data.SqlClient.SqlConnection]::new('Server=(localdb)\ShaleParticipant2037;Integrated Security=True;Database=master;TrustServerCertificate=True')
$c.Open()
function Invoke-ParticipantFixture([string]$sql) {
    $command=$c.CreateCommand()
    $command.CommandText=$sql
    try { [void]$command.ExecuteNonQuery() } finally { $command.Dispose() }
}
function Read-ParticipantMigration([string]$name) {
    Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot ($name+'.sql'))
}
try {
    $db='SyntheticParticipants_'+[Guid]::NewGuid().ToString('N')
    Invoke-ParticipantFixture "CREATE DATABASE [$db]"
    $c.ChangeDatabase($db)
    Invoke-ParticipantFixture @"
CREATE SCHEMA sec
"@
    Invoke-ParticipantFixture @"
CREATE FUNCTION sec.fn_FilterByTenant(@t int) RETURNS TABLE WITH SCHEMABINDING
AS RETURN SELECT 1 AS permitted WHERE @t=CONVERT(int,SESSION_CONTEXT(N'ShaleClientId'));
"@
    Invoke-ParticipantFixture @"
CREATE TABLE dbo.EntityActionAuditLog(EntityType nvarchar(80) CONSTRAINT CK_EntityActionAuditLog_EntityType CHECK(EntityType='CASE_TEAM_MEMBER_ROLE'));
CREATE TABLE dbo.Cases(Id int PRIMARY KEY,ShaleClientId int NOT NULL,IsDeleted bit,UNIQUE(Id,ShaleClientId));
CREATE TABLE dbo.Users(Id int PRIMARY KEY);
CREATE TABLE dbo.Contacts(Id int PRIMARY KEY,ShaleClientId int);
CREATE TABLE dbo.Organizations(Id int PRIMARY KEY,ShaleClientId int);
CREATE TABLE dbo.PartyRoles(Id int IDENTITY PRIMARY KEY,ShaleClientId int,Name nvarchar(128),SystemKey nvarchar(64));
CREATE TABLE dbo.PartySides(Id bigint IDENTITY PRIMARY KEY,ShaleClientId int,Name nvarchar(128),SystemKey nvarchar(64));
CREATE TABLE dbo.CaseParties(Id bigint IDENTITY PRIMARY KEY,CaseId int,ContactId int,OrganizationId int,
 PartyRoleId int NOT NULL,Side nvarchar(64),IsPrimary bit,Notes nvarchar(128),CreatedAt datetime2,UpdatedAt datetime2);
CREATE TABLE dbo.CaseUsers(Id int PRIMARY KEY,ShaleClientId int,CaseId int,UserId int,RoleId int,IsPrimary bit,Notes nvarchar(200),CreatedAt datetime2,UpdatedAt datetime2,RowVer rowversion);
CREATE TABLE dbo.CaseTeamRoleDefinitions(Id int PRIMARY KEY,ShaleClientId int,SystemKey nvarchar(64),IsActive bit,IsDeleted bit);
CREATE TABLE dbo.CaseTeamMemberRoles(ShaleClientId int,CaseId int,CaseUserId int,CaseTeamRoleDefinitionId int,RoleDefinitionTenantKey int,IsDeleted bit DEFAULT 0);
"@
    Invoke-ParticipantFixture @"
CREATE SECURITY POLICY sec.TenantFilter ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.CaseUsers WITH(STATE=ON);
INSERT dbo.Cases VALUES(1,7,0),(2,8,0);
INSERT dbo.Contacts VALUES(1,7),(2,7),(3,8);
INSERT dbo.Organizations VALUES(1,7);
INSERT dbo.PartyRoles VALUES(7,'Custom witness','witness'),(NULL,'Party','party');
INSERT dbo.CaseParties(CaseId,ContactId,OrganizationId,PartyRoleId,Side,IsPrimary,Notes) VALUES(1,1,NULL,2,'represented',1,'retain'),(1,NULL,1,1,NULL,0,'organization'),
 (1,2,NULL,1,'neutral',0,'first'),(1,2,NULL,2,'opposing',0,'second'),(2,3,NULL,2,'neutral',1,'other tenant');
INSERT dbo.CaseUsers(Id,ShaleClientId,CaseId,UserId,RoleId,IsPrimary) VALUES(1,7,1,1,4,1),(2,7,1,2,11,1),(3,8,2,3,4,1);
INSERT dbo.CaseTeamRoleDefinitions VALUES(1,NULL,'attorney',1,0),(2,7,'legal_assistant',1,0),(3,NULL,'responsible_attorney',1,0);
"@
    foreach ($name in 'participant_team_history','participant_catalog','participant_associations','participant_audit') {
        1..2 | ForEach-Object {Invoke-ParticipantFixture (Read-ParticipantMigration $name)}
    }
    Invoke-ParticipantFixture "EXEC sys.sp_set_session_context N'ShaleClientId',7;"
    foreach ($name in 'participant_primary_reconciliation','participant_conversion') {
        $migration=Read-ParticipantMigration $name
        Invoke-ParticipantFixture $migration
        1..2 | ForEach-Object { Invoke-ParticipantFixture ($migration.Replace('@apply bit=0','@apply bit=1')) }
    }
    Invoke-ParticipantFixture @"
INSERT dbo.Users VALUES(1);
INSERT dbo.CaseUsers(Id,ShaleClientId,CaseId,UserId,RoleId,IsPrimary) VALUES(4,7,1,4,NULL,0);
UPDATE dbo.CaseUsers SET TeamRemovedAt=SYSUTCDATETIME(),TeamRemovedByUserId=1 WHERE Id=4;
IF EXISTS(SELECT 1 FROM dbo.ActiveCaseUsers WHERE Id=4) THROW 51509,'Removed member still visible.',1;
UPDATE dbo.CaseUsers SET TeamRemovedAt=NULL,TeamRemovedByUserId=NULL WHERE Id=4;
IF NOT EXISTS(SELECT 1 FROM dbo.ActiveCaseUsers WHERE Id=4) THROW 51510,'Restore failed.',1;
INSERT dbo.EntityActionAuditLog VALUES('CASE_PARTY'),('CASE_AFFILIATION'),('CASE_PARTY_ROLE'),('CASE_PARTY_ASSIGNMENT');
IF EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID('dbo.CaseParties') AND name='PartyRoleId' AND is_nullable=0)
 THROW 51508,'Roleless association blocked.',1;
IF (SELECT COUNT(*) FROM dbo.CasePartyAssignments)<>2 THROW 51501,'Incorrect converted count.',1;
IF (SELECT COUNT(*) FROM dbo.CaseTeamMemberRoles)<>3 THROW 51502,'Unexpected primary roles.',1;
IF EXISTS(SELECT 1 FROM dbo.CaseParties WHERE Id>=3 AND ParticipantTenant IS NOT NULL) THROW 51503,'Unsafe conversion.',1;
IF NOT EXISTS(SELECT 1 FROM dbo.CaseParties WHERE Id=1 AND IsPrimary=1 AND Notes='retain') THROW 51504,'Primary metadata lost.',1;
IF NOT EXISTS(SELECT 1 FROM dbo.PartyRoles WHERE Id=1 AND Name='Custom witness' AND AllowsOrganization=0) THROW 51505,'Custom role changed.',1;
IF (SELECT COUNT(*) FROM dbo.PartyRoles WHERE ShaleClientId IS NULL)<>32 THROW 51506,'Seed count changed.',1;
INSERT dbo.CasePartyAssignments(ShaleClientId,CaseId,CasePartyId,PartyRoleId,RoleScope,OverrideSideId,OverrideScope,AssignedLabel)
SELECT 7,1,1,1,7,Id,0,'Historical Witness' FROM dbo.PartySides WHERE SystemKey='neutral';
IF (SELECT COUNT(*) FROM dbo.EffectiveCasePartyRoles WHERE Id=1)<>2 THROW 51513,'Missing projected role.',1;
IF NOT EXISTS(SELECT 1 FROM dbo.EffectiveCasePartyRoles WHERE Id=1 AND PartyRoleId=1 AND Side='neutral' AND IsPrimary=0)
 THROW 51514,'Override or primary leaked across roles.',1;
IF NOT EXISTS(SELECT 1 FROM dbo.EffectiveCasePartyRoles WHERE Id=1 AND PartyRoleId=2 AND Side='represented' AND IsPrimary=1)
 THROW 51515,'Legacy primary projection lost.',1;
UPDATE dbo.CaseParties SET RemovedAtUtc=SYSUTCDATETIME(),RemovedByUserId=1 WHERE Id=1;
IF EXISTS(SELECT 1 FROM dbo.ActiveCaseParties WHERE Id=1) THROW 51511,'Removed association visible.',1;
UPDATE dbo.CaseParties SET RemovedAtUtc=NULL,RemovedByUserId=NULL WHERE Id=1;
IF NOT EXISTS(SELECT 1 FROM dbo.ActiveCaseParties WHERE Id=1 AND Notes='retain') THROW 51512,'Association not restored.',1;
EXEC sys.sp_set_session_context N'ShaleClientId',8;
IF EXISTS(SELECT 1 FROM dbo.CasePartyAssignments) THROW 51507,'Tenant leak.',1;
"@
    Write-Output "Passed in isolated LocalDB database $db"
} finally {
    $c.Dispose()
}
