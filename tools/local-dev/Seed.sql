SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME()<>N'ShaleDev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'SQLEXPRESS'
 OR CONVERT(nvarchar(128),SERVERPROPERTY('MachineName'))<>HOST_NAME()
 OR ISNULL(CONVERT(nvarchar(40),CONNECTIONPROPERTY('net_transport')),'')<>'Shared memory'
 THROW 51000,'Local ShaleDev only',1;
BEGIN TRAN;
DECLARE @lock int;
EXEC @lock=sys.sp_getapplock @Resource='ShaleDevFixtures',@LockMode='Exclusive',@LockOwner='Transaction';
IF @lock<0 THROW 51006,'Fixture lock failed',1;
IF OBJECT_ID('dbo.ShaleDevFixtures') IS NULL
 CREATE TABLE dbo.ShaleDevFixtures(Code varchar(10) PRIMARY KEY,TenantId int NOT NULL UNIQUE,CaseId int NOT NULL,TaskId int NOT NULL,ContactId int NOT NULL,AdminId int NOT NULL);
DECLARE @Seeds TABLE(SystemKey nvarchar(64) NOT NULL PRIMARY KEY, Name nvarchar(100) NOT NULL, CalendarCategory varchar(32) NOT NULL, Color nvarchar(20) NOT NULL, SupportsTime bit NOT NULL, SortOrder int NOT NULL);
INSERT @Seeds VALUES
(N'intake',N'Intake','OTHER',N'#475569',1,5),(N'date_of_injury',N'Date of Injury','MILESTONE',N'#7C3AED',0,40),(N'date_of_medical_negligence',N'Date of Medical Negligence','MILESTONE',N'#9333EA',0,50),(N'date_medical_negligence_discovered',N'Date Medical Negligence Was Discovered','MILESTONE',N'#A855F7',0,60),(N'statute_of_limitations',N'Statute of Limitations','DEADLINE',N'#DC2626',0,10),(N'tort_notice_deadline',N'Tort Notice Deadline','NOTICE',N'#EA580C',0,20),(N'discovery_deadline',N'Discovery Deadline','DEADLINE',N'#D97706',0,30),(N'fee_agreement_signed',N'Fee Agreement Signed','MILESTONE',N'#16A34A',0,110),(N'non_engagement_letter_sent',N'Non-Engagement Letter Sent','MILESTONE',N'#64748B',0,120);
IF EXISTS (SELECT 1 FROM dbo.CaseDateTypes t JOIN @Seeds s ON s.SystemKey=t.SystemKey WHERE t.ShaleClientId IS NULL AND (t.CalendarCategory<>s.CalendarCategory OR t.SupportsTime<>s.SupportsTime OR ISNULL(t.IsDeleted,0)<>0)) THROW 56101, 'Conflicting global CaseDateType definition exists.', 1;
IF EXISTS (SELECT 1 FROM dbo.CaseDateTypes WHERE ShaleClientId IS NULL AND SystemKey IN (SELECT SystemKey FROM @Seeds) GROUP BY SystemKey HAVING COUNT(*)>1) THROW 56102, 'Duplicate global CaseDateType system key exists.', 1;
INSERT dbo.CaseDateTypes(ShaleClientId,SystemKey,Name,Description,CalendarCategory,Color,SupportsTime,SortOrder,IsActive,IsDeleted,CreatedByUserId)
SELECT NULL,s.SystemKey,s.Name,N'Global default for legacy dbo.Cases date migration.',s.CalendarCategory,s.Color,s.SupportsTime,s.SortOrder,1,0,NULL FROM @Seeds s WHERE NOT EXISTS (SELECT 1 FROM dbo.CaseDateTypes t WHERE t.ShaleClientId IS NULL AND t.SystemKey=s.SystemKey);
IF EXISTS (SELECT 1 FROM dbo.CaseDateTypes t JOIN @Seeds s ON s.SystemKey=t.SystemKey WHERE t.ShaleClientId IS NULL AND (t.Name<>s.Name OR t.CalendarCategory<>s.CalendarCategory OR t.SupportsTime<>s.SupportsTime OR ISNULL(t.IsActive,0)<>1 OR ISNULL(t.IsDeleted,0)<>0)) THROW 56103, 'Post-seed CaseDateType verification failed.', 1;
-- Global compatibility families required by CaseServiceAdapter.
INSERT dbo.CaseDateSemanticRoles(RoleKey,IsProtected)
 SELECT k,1 FROM (VALUES('INTAKE'),('STATUTE_OF_LIMITATIONS'),('TORT_NOTICE_DEADLINE')) r(k)
 WHERE NOT EXISTS(SELECT 1 FROM dbo.CaseDateSemanticRoles WHERE RoleKey=k);
INSERT dbo.CaseDateTypeSemanticRoleMappings(ShaleClientId,SemanticRoleKey,CaseDateTypeId)
 SELECT NULL,r.RoleKey,d.Id FROM dbo.CaseDateSemanticRoles r JOIN dbo.CaseDateTypes d ON d.SystemKey=LOWER(r.RoleKey)
 WHERE d.ShaleClientId IS NULL AND NOT EXISTS(SELECT 1 FROM dbo.CaseDateTypeSemanticRoleMappings m WHERE m.ShaleClientId IS NULL AND m.SemanticRoleKey=r.RoleKey);
IF NOT EXISTS(SELECT 1 FROM dbo.ApplicationPolicy WHERE ReleaseChannel='DEVELOPMENT') INSERT dbo.ApplicationPolicy(ReleaseChannel,RevisionNumber,IsCurrent,PublishedAt) VALUES('DEVELOPMENT',1,1,SYSUTCDATETIME());
IF NOT EXISTS(SELECT 1 FROM dbo.AuthConfig) INSERT dbo.AuthConfig DEFAULT VALUES;
IF NOT EXISTS(SELECT 1 FROM dbo.Counters WHERE CounterName='CaseNumber') INSERT dbo.Counters(CounterName,NextId) VALUES('CaseNumber',10001);
DECLARE @i int=0,@code varchar(10),@tenant int,@actor int,@lawyer int,@assistant int,@org int,@contact int,@case int,@task int,@area int,@status int,@priority int,@type int,@role int,@request bigint,@location int,@now datetime2=SYSUTCDATETIME();
WHILE @i<2 BEGIN
 SET @i+=1;
 SET @code=IIF(@i=1,'cedar','lumen');
 IF EXISTS(SELECT 1 FROM dbo.ShaleDevFixtures WHERE Code=@code) CONTINUE;
 IF EXISTS(SELECT 1 FROM dbo.ShaleClients WHERE Code='DEV-'+@code) OR EXISTS(SELECT 1 FROM dbo.Users WHERE email LIKE '%@'+@code+'.example.test') THROW 51009,'Fixture namespace already in use',1;
 INSERT dbo.ShaleClients(Code,DisplayName,IsActive) VALUES('DEV-'+@code,IIF(@i=1,'Cedar Quay Law (DEVELOPMENT)','Lumen Vale Legal (DEVELOPMENT)'),1);
 SET @tenant=SCOPE_IDENTITY();
 EXEC sys.sp_set_session_context N'ShaleClientId',@tenant;
 INSERT dbo.Users(ShaleClientId,name_first,name_last,email,password_hash,password_alg,is_admin,is_attorney,is_deleted,color,initials)
 SELECT @tenant,firstName,IIF(@i=1,'Quill','Marlowe'),alias+'@'+@code+'.example.test',IIF(@i=1,@cedar,@lumen),'bcrypt',adm,att,0,'#285B79',LEFT(firstName,1)+IIF(@i=1,'Q','M')
 FROM (VALUES('admin','Morgan',1,0),('attorney1','Rowan',0,1),('attorney2','Inez',0,1),('assistant1','Kit',0,0),('assistant2','Remy',0,0),('employee','Ellis',0,0)) u(alias,firstName,adm,att);
 SELECT @actor=MAX(IIF(is_admin=1,id,NULL)),@lawyer=MIN(IIF(is_attorney=1,id,NULL)),@assistant=MIN(IIF(email LIKE 'assistant1@%',id,NULL)) FROM dbo.Users WHERE ShaleClientId=@tenant;
 EXEC sys.sp_set_session_context N'PrincipalUserId',@actor;
 INSERT dbo.PracticeAreas(ShaleClientId,Name,SystemKey,IsActive,IsDeleted) VALUES(@tenant,'Medical Malpractice',NULL,1,0);
 SET @area=SCOPE_IDENTITY();
 INSERT dbo.Statuses(ShaleClientId,Name,LifecycleKey,IsClosed,SortOrder,Color) VALUES(@tenant,'Accepted','accepted',0,10,'#285B79');
 SET @status=SCOPE_IDENTITY();
 INSERT dbo.Statuses(ShaleClientId,Name,LifecycleKey,IsClosed,SortOrder,Color) VALUES(@tenant,'Intake',NULL,0,1,'#285B79'),(@tenant,'Denied','denied',1,20,'#B54836'),(@tenant,'Closed','closed',1,30,'#445566');
 INSERT dbo.OrganizationTypes(ShaleClientId,Name,SystemKey,Color) VALUES(@tenant,'Hospital','hospital','#285B79');
 SET @type=SCOPE_IDENTITY();
 INSERT dbo.Organizations(ShaleClientId,Name,OrganizationTypeId,CreatedAt,UpdatedAt,IsDeleted) VALUES(@tenant,IIF(@i=1,'Amberwick Teaching Hospital','Northmere Medical Center'),@type,@now,@now,0);
 SET @org=SCOPE_IDENTITY();
 INSERT dbo.Contacts(ShaleClientId,Name,FirstName,LastName,IsClient,IsDeleted,CreatedAt,UpdatedAt,EmailPersonal)
 VALUES(@tenant,IIF(@i=1,'Avery Moss','Jamie Wren'),IIF(@i=1,'Avery','Jamie'),IIF(@i=1,'Moss','Wren'),1,0,@now,@now,'client@'+@code+'.example.test');
 SET @contact=SCOPE_IDENTITY();
 INSERT dbo.Cases(ShaleClientId,Name,CaseNumber,PracticeAreaId,ClientEstate,FollowUpMeetWithClient,FollowUpNurseReview,FollowUpExpertReview,FollowUpCaseTransferred,AcceptedChronology,AcceptedConsultantExpertSearch,AcceptedTestifyingExpertSearch,AcceptedMedicalLiterature,DeniedChronology,FeeAgreementSigned,IsDeleted,MedicalRecordsRequested,CreatedAt,UpdatedAt,Description)
 VALUES(@tenant,IIF(@i=1,'Moss - delayed diagnosis','Wren - surgical follow-up'),'DEV-'+@code+'-001',@area,0,0,0,0,0,0,0,0,0,0,1,0,1,@now,@now,'Synthetic medical negligence review');
 SET @case=SCOPE_IDENTITY();
 INSERT dbo.CaseStatuses(CaseId,StatusId,EffectiveDate,IsPrimary) VALUES(@case,@status,@now,1);
 INSERT dbo.Roles(ShaleClientId,Name) VALUES(@tenant,'Client '+@code);
 SET @role=SCOPE_IDENTITY();
 INSERT dbo.CaseContacts(CaseId,ContactId,IsPrimary,Role) VALUES(@case,@contact,1,@role);
 INSERT dbo.CaseUsers(ShaleClientId,CaseId,UserId,IsPrimary,CreatedAt,UpdatedAt)
 VALUES(@tenant,@case,@lawyer,1,@now,@now),(@tenant,@case,@assistant,0,@now,@now),(@tenant,@case,@actor,0,@now,@now);
 INSERT dbo.CaseUpdates(CaseId,ShaleClientId,NoteText,CreatedByUserId) VALUES(@case,@tenant,'Client authorization received. Compare discharge summary with nursing notes.',@lawyer);
 INSERT dbo.TaskStatuses(ShaleClientId,Name,SystemKey,SortOrder,IsClosed,ColorHex) VALUES(@tenant,'Open','open',1,0,'#285B79');
 SET @status=SCOPE_IDENTITY();
 INSERT dbo.TaskStatuses(ShaleClientId,Name,SystemKey,SortOrder,IsClosed,ColorHex) VALUES(@tenant,'Completed','completed',2,1,'#317663');
 INSERT dbo.Priorities(ShaleClientId,Name,ColorHex,SortOrder,SystemKey) VALUES(@tenant,'Normal','#285B79',2,'normal');
 SET @priority=SCOPE_IDENTITY();
 INSERT dbo.Tasks(ShaleClientId,Title,StatusId,PriorityId,CaseId,DueAt,CreatedByUserId) VALUES(@tenant,'Review discharge summary',@status,@priority,@case,DATEADD(day,7,@now),@actor);
 SET @task=SCOPE_IDENTITY();
 INSERT dbo.TaskAssignments(TaskId,UserId,ShaleClientId,Role,IsPrimary,AssignedByUserId) VALUES(@task,@assistant,@tenant,1,1,@actor);
 INSERT dbo.CalendarEventTypes(ShaleClientId,Name,ColorHex) VALUES(@tenant,'Conference','#285B79');
 SET @type=SCOPE_IDENTITY();
 INSERT dbo.CalendarEvents(ShaleClientId,CalendarEventTypeId,CaseId,Title,StartsAt,EndsAt,AssignedToUserId,CreatedByUserId)
 VALUES(@tenant,@type,@case,'Expert review conference',DATEADD(day,9,@now),DATEADD(hour,217,@now),@lawyer,@actor);
 INSERT dbo.MaterialTypes(ShaleClientId,Name,Color) VALUES(@tenant,'Hospital records','#285B79');
 SET @type=SCOPE_IDENTITY();
 INSERT dbo.MaterialRequests(ShaleClientId,CaseId,MaterialTypeId,Title,RequestedFromOrganizationId,RequestMethod,RequestedAt,CreatedByUserId)
 VALUES(@tenant,@case,@type,'Complete inpatient chart',@org,'PORTAL',@now,@actor);
 SET @request=SCOPE_IDENTITY();
 INSERT dbo.MaterialStorageLocations(ShaleClientId,Name,Kind,CreatedByUserId) VALUES(@tenant,'Training archive','DIGITAL',@actor);
 SET @location=SCOPE_IDENTITY();
 INSERT dbo.MaterialItems(ShaleClientId,CaseId,MaterialRequestId,MaterialTypeId,Format,Name,SourceOrganizationId,ReceivedByUserId,ReceivedAt,CreatedByUserId,StorageLocationId,CustodyStatus)
 VALUES(@tenant,@case,@request,@type,'ELECTRONIC_FILE','Discharge summary',@org,@assistant,@now,@actor,@location,'IN_FIRM_CUSTODY');
 INSERT dbo.ShaleDevFixtures(Code,TenantId,CaseId,TaskId,ContactId,AdminId) VALUES(@code,@tenant,@case,@task,@contact,@actor);
END;
-- Enrich only the two fixture roots, including installations made by an earlier run.
EXEC sys.sp_set_session_context N'ShaleClientId',NULL;
EXEC sys.sp_set_session_context N'PrincipalUserId',NULL;
INSERT dbo.ContactTypes(ShaleClientId,SystemKey,Name,Color)
 SELECT TenantId,'dev_patient','Patient','#285B79' FROM dbo.ShaleDevFixtures f
 WHERE NOT EXISTS(SELECT 1 FROM dbo.ContactTypes t WHERE t.ShaleClientId=f.TenantId AND SystemKey='dev_patient');
INSERT dbo.ContactContactTypes(ShaleClientId,ContactId,ContactTypeId,CreatedByUserId)
 SELECT f.TenantId,f.ContactId,t.Id,f.AdminId FROM dbo.ShaleDevFixtures f JOIN dbo.ContactTypes t ON t.ShaleClientId=f.TenantId AND t.SystemKey='dev_patient'
 WHERE NOT EXISTS(SELECT 1 FROM dbo.ContactContactTypes v WHERE v.ShaleClientId=f.TenantId AND v.ContactId=f.ContactId AND v.ContactTypeId=t.Id);
INSERT dbo.OrganizationOrganizationTypes(ShaleClientId,OrganizationId,OrganizationTypeId,IsPrimary,CreatedByUserId)
 SELECT DISTINCT f.TenantId,o.Id,o.OrganizationTypeId,1,f.AdminId FROM dbo.ShaleDevFixtures f
 JOIN dbo.MaterialRequests r ON r.ShaleClientId=f.TenantId AND r.CaseId=f.CaseId AND r.Title='Complete inpatient chart'
 JOIN dbo.Organizations o ON o.Id=r.RequestedFromOrganizationId AND o.ShaleClientId=f.TenantId
 WHERE NOT EXISTS(SELECT 1 FROM dbo.OrganizationOrganizationTypes v WHERE v.OrganizationId=o.Id);
INSERT dbo.CaseTeamRoleDefinitions(ShaleClientId,Name,Color,CreatedByUserId)
 SELECT f.TenantId,'Chart reviewer','#285B79',f.AdminId FROM dbo.ShaleDevFixtures f
 WHERE NOT EXISTS(SELECT 1 FROM dbo.CaseTeamRoleDefinitions d WHERE d.ShaleClientId=f.TenantId AND d.Name='Chart reviewer');
INSERT dbo.CaseTeamMemberRoles(ShaleClientId,CaseId,CaseUserId,CaseTeamRoleDefinitionId,RoleDefinitionTenantKey,CreatedByUserId)
 SELECT f.TenantId,f.CaseId,cu.Id,d.Id,d.TenantKey,f.AdminId FROM dbo.ShaleDevFixtures f
 JOIN dbo.CaseUsers cu ON cu.ShaleClientId=f.TenantId AND cu.CaseId=f.CaseId
 JOIN dbo.Users u ON u.Id=cu.UserId AND u.ShaleClientId=f.TenantId AND u.email='attorney1@'+f.Code+'.example.test'
 JOIN dbo.CaseTeamRoleDefinitions d ON d.ShaleClientId=f.TenantId AND d.Name='Chart reviewer'
 WHERE NOT EXISTS(SELECT 1 FROM dbo.CaseTeamMemberRoles v WHERE v.CaseUserId=cu.Id AND v.CaseTeamRoleDefinitionId=d.Id);
COMMIT;
