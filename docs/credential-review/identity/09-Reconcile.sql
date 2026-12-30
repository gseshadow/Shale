-- Companion to 02-Effective.sql. One batch, fresh dedicated SSMS connection.
-- Edit the four private DECLARE values only. No passwords, login names or SQLCMD.
SET NOCOUNT ON;
SET LOCK_TIMEOUT 5000;
DECLARE @db sysname=N'CHANGE_DB', @host sysname=N'CHANGE_SERVER';
IF @db=N'CHANGE_DB' OR @host=N'CHANGE_SERVER' OR DB_NAME()<>@db OR ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')),N'')<>@host
 OR DB_NAME() IN ('master','tempdb','model','msdb') OR @@TRANCOUNT<>0 OR (@@OPTIONS & 2)=2
 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 51500,'Use a fresh unscoped connection on the approved server and database.',1;
-- Private operator mode returns object metadata only for masked differences
-- and unplanned EXECUTE rights. Do not export the private result grid.
DECLARE @dependencyOnly bit=0;
-- For the private follow-up, use the declaration printed by source_fingerprints.py.
DECLARE @lookup varchar(66)='', @remember varchar(66)='';
IF @dependencyOnly=1
BEGIN
 IF LEN(@lookup)<>66 OR LEN(@remember)<>66 OR @lookup IS NULL OR @remember IS NULL
  THROW 51708,'Supply the independently derived reference pair.',1;
 SELECT r.routine,CASE WHEN o.type='P' AND m.execute_as_principal_id=-2
    AND COALESCE(o.principal_id,s.principal_id)=USER_ID('dbo')
    AND HASHBYTES('SHA2_256',m.definition)=TRY_CONVERT(varbinary(32),r.expected,1)
   THEN 'MATCH' ELSE 'HOLD' END AS sourceCheck
 FROM (VALUES('LookupAuthenticationCredentialV1',@lookup),('ResolveDesktopRememberCredentialV2',@remember)) r(routine,expected)
 LEFT JOIN sys.objects o ON o.object_id=OBJECT_ID('dbo.'+r.routine)
 LEFT JOIN sys.schemas s ON s.schema_id=o.schema_id
 LEFT JOIN sys.sql_modules m ON m.object_id=o.object_id;
END;
DECLARE @b sysname=N'CHANGE_B', @c sysname=N'CHANGE_C';
DECLARE @origin int=USER_ID(),@originName sysname=USER_NAME(),@login sysname=ORIGINAL_LOGIN(),
 @sid varbinary(85)=SUSER_SID(),@spid int=@@SPID,@database int=DB_ID();
IF @origin IS NULL OR @originName IS NULL OR @login IS NULL OR @sid IS NULL
 OR @db IS NULL OR @host IS NULL OR @b LIKE 'CHANGE%' OR @c LIKE 'CHANGE%' OR @b=@c
 OR ISNULL(IS_MEMBER('db_owner'),0)<>1
 OR ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','CONTROL'),0)<>1
 OR ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','VIEW DEFINITION'),0)<>1
 OR ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','VIEW DATABASE STATE'),0)<>1
 OR ISNULL(HAS_PERMS_BY_NAME(QUOTENAME(@b),'USER','IMPERSONATE'),0)<>1
 OR ISNULL(HAS_PERMS_BY_NAME(QUOTENAME(@c),'USER','IMPERSONATE'),0)<>1
 OR (SELECT COUNT(DISTINCT sid) FROM sys.database_principals WHERE name IN (@b,@c)
     AND principal_id>4 AND principal_id<>@origin AND type='S' AND authentication_type=1)<>2
 OR NOT EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id=USER_ID(@b) AND role_principal_id=USER_ID('ShaleAuthTableFenceV1'))
 OR NOT EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id=USER_ID(@c) AND role_principal_id=USER_ID('shale_runtime_role'))
 OR NOT EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id=USER_ID(@c) AND role_principal_id=USER_ID('ShaleRuntimeHashFenceV1'))
 THROW 51700,'Stop. Verify DBA context, instance mappings, fence roles and impersonation authority.',1;

DECLARE @measure nvarchar(max)=N'DECLARE @switched bit=0;
BEGIN TRY
 EXECUTE AS USER=@who;
 SET @switched=1;
 IF ISNULL(USER_ID(),-1)<>@id OR ISNULL(USER_NAME(),'''')<>@who THROW 51706,''Unexpected user.'',1;
 SELECT @doc=(SELECT scopeName,oid,col,op,flag FROM (
 SELECT ''DATABASE'' scopeName,0 oid,CAST('''' AS sysname) col,permission_name COLLATE DATABASE_DEFAULT op,1 flag FROM sys.fn_my_permissions(NULL,''DATABASE'')
 UNION ALL SELECT ''SCHEMA'',s.schema_id,'''',p.permission_name,1 FROM sys.schemas s CROSS APPLY sys.fn_my_permissions(QUOTENAME(s.name),''SCHEMA'') p WHERE s.name NOT IN (''sys'',''INFORMATION_SCHEMA'')
 UNION ALL SELECT ''OBJECT'',o.object_id,COALESCE(p.subentity_name,''''),p.permission_name,1
 FROM sys.objects o JOIN sys.schemas s ON s.schema_id=o.schema_id
 CROSS APPLY sys.fn_my_permissions(QUOTENAME(s.name)+''.''+QUOTENAME(o.name),''OBJECT'') p
 WHERE o.is_ms_shipped=0 AND o.type IN (''U'',''V'',''P'',''IF'',''FN'',''TF'')
 UNION ALL SELECT ''ROLE'',0,'''',n,IS_MEMBER(n) FROM (VALUES (''db_owner''),(''db_datareader''),(''db_datawriter''),(''db_securityadmin''),(''ShaleAdmins''),(''shale_runtime_role''),(''ShaleRuntimeHashFenceV1''),(''ShaleAuthTableFenceV1'')) r(n)
 UNION ALL SELECT ''PROBE'',0,o,op,HAS_PERMS_BY_NAME(''dbo.''+o,''OBJECT'',op) FROM (VALUES
 (''LookupAuthenticationCredentialV1'',''EXECUTE''),(''ResolveDesktopRememberCredentialV2'',''EXECUTE''),(''ResolveDesktopRememberCredential'',''EXECUTE''),
 (''CaseParties'',''DELETE''),(''MaterialCustodyEvents'',''INSERT''),(''Users'',''INSERT''),(''DesktopRememberCredentials'',''SELECT''),(''ParticipantRelease'',''SELECT''),(''ParticipantRelease'',''UPDATE''),(''DirectoryReceipts'',''UPDATE'')) v(o,op)
 UNION ALL SELECT ''USERCOL'',0,c,op,HAS_PERMS_BY_NAME(''dbo.Users'',''OBJECT'',op,c,''COLUMN'')
 FROM (VALUES (''password_hash''),(''password_salt''),(''password_iters''),(''password_alg''),(''email''),(''organization_id'')) v(c) CROSS JOIN (VALUES(''SELECT''),(''UPDATE'')) x(op)
 ) q FOR JSON PATH,INCLUDE_NULL_VALUES);
 REVERT;
 SET @switched=0;
 IF ISNULL(USER_ID(),-1)<>@origin OR ISNULL(USER_NAME(),'''')<>@originName THROW 51707,''Caller mismatch.'',1;
 SET @ok=1;
END TRY
BEGIN CATCH
 IF @switched=1 AND ISNULL(USER_ID(),-1)=@id REVERT;
 THROW;
END CATCH;';
DECLARE @results TABLE (a char(4),scopeName varchar(10),oid int,col sysname,op sysname,flag int);
DECLARE @a char(4)='DB-B',@who sysname,@id int,@payload nvarchar(max),@ok bit;
WHILE 1=1
BEGIN
 SELECT @who=IIF(@a='DB-B',@b,@c),@payload=NULL,@ok=0;
 SET @id=USER_ID(@who);
 BEGIN TRY
  EXEC sys.sp_executesql @measure,
   N'@who sysname,@id int,@origin int,@originName sysname,@doc nvarchar(max) OUTPUT,@ok bit OUTPUT',
   @who,@id,@origin,@originName,@payload OUTPUT,@ok OUTPUT;
 END TRY
 BEGIN CATCH
  IF ISNULL(USER_ID(),-1)<>@origin OR ISNULL(USER_NAME(),'')<>@originName
    OR ISNULL(SUSER_SID(),0x)<>@sid OR ISNULL(ORIGINAL_LOGIN(),'')<>@login OR @@SPID<>@spid OR DB_ID()<>@database
   THROW 51701,'Context uncertain. Disconnect immediately. Do not reuse this session.',1;
  IF @a='DB-B' THROW 51702,'DB-B failed. Caller verified. Disconnect and discard results.',1;
  THROW 51703,'DB-C failed. Caller verified. Disconnect and discard results.',1;
 END CATCH;
 IF ISNULL(@ok,0)<>1 OR ISNULL(USER_ID(),-1)<>@origin OR ISNULL(USER_NAME(),'')<>@originName
    OR ISNULL(SUSER_SID(),0x)<>@sid OR ISNULL(ORIGINAL_LOGIN(),'')<>@login OR @@SPID<>@spid OR DB_ID()<>@database
    OR @@TRANCOUNT<>0 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
  THROW 51701,'Context uncertain. Disconnect immediately. Do not reuse this session.',1;
 IF ISNULL(ISJSON(@payload),0)<>1 THROW 51704,'Incomplete assessment. Disconnect.',1;
 INSERT @results SELECT @a,* FROM OPENJSON(@payload) WITH(scopeName varchar(10),oid int,col sysname,op sysname,flag int);
 IF NOT EXISTS(SELECT 1 FROM @results WHERE a=@a AND scopeName='DATABASE' AND op='CONNECT')
   OR (SELECT COUNT(*) FROM @results WHERE a=@a AND scopeName='ROLE')<>8
   THROW 51705,'Incomplete metadata. Disconnect.',1;
 SELECT @a AS assessed,'PASS' AS originalContextRestored;
 IF @a='DB-C' BREAK;
 SET @a='DB-C';
END;

-- Declare proposed grants locally. No provisioning SQL executes.
-- Reviewed allow-list. Never derive a grant from an existing user's ACL.
DECLARE @rules TABLE(stage int,ops varchar(5),objects varchar(max));
INSERT @rules VALUES
(139,'S','ApplicationPolicy ApplicationReleases ApplicationReleaseItems UserReleaseState ShaleClients Cases CaseUsers CaseStatuses PracticeAreas Statuses Priorities TaskStatuses Tasks TaskAssignments TaskUpdates TaskPolicyConfigurations Contacts Organizations ContactEmailAddresses ContactPhoneNumbers OrganizationEmailAddresses OrganizationPhoneNumbers CaseLinks ExternalLinks MaterialCustodyEvents MaterialRequestFollowUps FirmWideRoleDefinitions UserFirmWideRoleAssignments'),
(139,'SIU','ApplicationInstances UserSessions DesktopRememberCredentials Notifications MaterialItems MaterialRequests MaterialStorageLocations MaterialTypes RequestMethods RequestStatuses'),
(139,'SI','MaterialRequestUpdates CaseTimelineEvents TaskTimelineEvents CaseParties'),
(139,'S','CaseDateTypes CaseDateTypeSemanticRoleMappings CaseDates CaseLinks CaseLinkShares CaseTeamMemberRoles CaseTeamRoleDefinitions PartyRoles PartySides ContactTypes CredentialDefinitions Specialties OrganizationTypes LinkTypes FormConfigurations FormConfigurationSections FormConfiguredFields Roles'),
(139,'SIU','Cases CaseUsers CaseUpdates CaseContacts Tasks TaskAssignments TaskUpdates Contacts ContactAddresses ContactContactTypes ContactCredentials ContactEmailAddresses ContactPhoneNumbers ContactSpecialties Organizations OrganizationAddresses OrganizationEmailAddresses OrganizationOrganizationTypes OrganizationPhoneNumbers OrganizationWebsites'),
(139,'D','TaskAssignments DesktopRememberCredentials'),
(139,'I','SessionSecurityAuditLog AdministrativeReadAuditLog EntityActionAuditLog auditLog'),
(140,'S','CaseOverviewConfigurations CaseOverviewDateSelections'),
(140,'S','ParticipantRelease CasePrimaryResponsibilities CaseTeamRoleRows ActiveCaseUsers ActiveCaseParties EffectiveCasePartyRoles CaseDateSemanticRoles FormFieldPolicyKeys SavedValueConfirmationRequirements PartySides'),
(140,'SI','DirectoryReceipts TaskTimelineEvents CaseTimelineEvents SavedValueConfirmations FirmRolePermissions'),
(140,'I','CasePartyHistory'),
(140,'S','auditLog EntityActionAuditLog SessionSecurityAuditLog AdministrativeReadAuditLog'),
(140,'SIU','CaseParties CasePartyAssignments CaseTeamMemberRoles CaseTeamRoleDefinitions PartyRoles CaseUsers Cases CaseStatuses PracticeAreas CaseUpdates CaseDates CaseDateConfirmationTargets CaseDatePresentationConfigurations CaseDatePresentationSelections CaseDateTypes CaseDateTypeSemanticRoleMappings FieldConfirmationPolicies CaseLinks CaseLinkShares ExternalLinks LinkTypes CaseContacts CaseOrganizations CalendarEvents CalendarEventTypes CalendarCaseDateTypeMappings TaskPolicyConfigurations Tasks TaskUpdates TaskAssignments Contacts ContactAddresses ContactContactTypes ContactCredentials ContactEmailAddresses ContactPhoneNumbers ContactSpecialties ContactTypes CredentialDefinitions Specialties Organizations OrganizationAddresses OrganizationEmailAddresses OrganizationOrganizationTypes OrganizationPhoneNumbers OrganizationTypes OrganizationWebsites UserReleaseState UserPreferences UserBoardLanePreferences UserDictionaryWords FirmWideRoleDefinitions UserFirmWideRoleAssignments FormConfigurations FormConfigurationSections FormConfiguredFields IntakePhoneAvailability MaterialRequestFollowUps'),
(140,'D','UserDictionaryWords UserPreferences FormConfiguredFields FormConfigurationSections'),
(140,'I','FormFieldPolicyKeys SavedValueConfirmationRequirements'),
(140,'IU','Statuses'),
(140,'X','CheckTaskReplay DirectoryCommitVersion ShaleRemoveManualEvent ShaleClearDateSelections WriteEmployeeCredentialV1');

DECLARE @policy TABLE(a char(4),obj sysname,op sysname,col sysname,firstStage int);
INSERT @policy SELECT 'DB-C',x.value,p.op,'',MIN(stage) FROM @rules r CROSS APPLY STRING_SPLIT(r.objects,' ') x
 CROSS JOIN (VALUES('S','SELECT'),('I','INSERT'),('U','UPDATE'),('D','DELETE'),('X','EXECUTE')) p(symbol,op)
 WHERE CHARINDEX(p.symbol,r.ops)>0 GROUP BY x.value,p.op;
INSERT @policy VALUES ('DB-B','LookupAuthenticationCredentialV1','EXECUTE','',139),
 ('DB-B','ResolveDesktopRememberCredentialV2','EXECUTE','',139),('DB-B','ParticipantRelease','SELECT','',140),
 ('DB-C','FirmRolePermissions','UPDATE','Enabled',140);
INSERT @policy VALUES ('DB-C','Users','SELECT','organization_id',140);
INSERT @policy SELECT 'DB-C','Users','SELECT',value,139 FROM STRING_SPLIT('Id ShaleClientId name_first name_last email email_norm Color Initials is_admin is_deleted IsRemoved is_attorney Phone UpdatedAt RowVer',' ');
INSERT @policy SELECT 'DB-C','Users','UPDATE',value,140 FROM STRING_SPLIT('name_first name_last email Initials Color is_admin is_attorney Phone UpdatedAt is_deleted IsRemoved RemovedAt RemovedByUserId',' ');
-- Keep explicit policy separate from rights that an existing role might add.
IF @dependencyOnly=0
BEGIN
SELECT r.a AS assessed,r.col AS routine,r.flag AS effectiveExecute,
 IIF(OBJECT_ID('dbo.'+r.col,'P') IS NOT NULL,1,0) AS visibleToDBA,
 IIF(EXISTS(SELECT 1 FROM @results x WHERE x.a=r.a AND x.scopeName='OBJECT' AND x.oid=OBJECT_ID('dbo.'+r.col) AND x.op='EXECUTE'),1,0) enumerated
FROM @results r WHERE r.scopeName='PROBE' AND r.col IN ('LookupAuthenticationCredentialV1','ResolveDesktopRememberCredentialV2');
SELECT a AS assessed,scopeName,CASE WHEN scopeName='SCHEMA' THEN IIF(oid=SCHEMA_ID('dbo'),'dbo','other schema') ELSE col END AS target,op,flag,
 CASE WHEN flag IS NULL THEN 'Unknown or hidden'
 WHEN scopeName='DATABASE' AND op IN ('CONNECT','VIEW ANY COLUMN ENCRYPTION KEY DEFINITION','VIEW ANY COLUMN MASTER KEY DEFINITION') THEN 'Baseline or public'
 WHEN scopeName IN ('DATABASE','SCHEMA') THEN 'Review elevated scope'
 WHEN scopeName='ROLE' AND flag=1 AND op IN ('db_owner','db_datareader','db_datawriter','db_securityadmin','ShaleAdmins') THEN 'Elevated role'
 WHEN scopeName='ROLE' AND op='shale_runtime_role' AND a='DB-C' THEN 'Legacy only - never assign to DB-F'
 WHEN scopeName='USERCOL' AND col LIKE 'password[_]%' AND flag=1 THEN 'Exclude from replacements'
 WHEN scopeName='PROBE' AND flag=1 AND (col='ResolveDesktopRememberCredential' OR (col='CaseParties' AND op='DELETE') OR (col='MaterialCustodyEvents' AND op='INSERT') OR (col='Users' AND op='INSERT') OR (col IN ('ParticipantRelease','DirectoryReceipts') AND op='UPDATE')) THEN 'Exclude from replacements'
 ELSE 'See grant comparison' END AS review
FROM @results WHERE scopeName<>'OBJECT' ORDER BY a,scopeName,target,op;
END;

-- Object summary. Keep only reviewed identifiers, mask other objects/columns.
-- When SQL emits both object and subordinate permissions, keep the object row.
;WITH actual AS (
 SELECT r.a,r.oid,r.op,r.col,CASE WHEN OBJECT_SCHEMA_NAME(r.oid)='dbo' THEN OBJECT_NAME(r.oid) COLLATE DATABASE_DEFAULT END obj
 FROM @results r WHERE r.scopeName='OBJECT' AND (r.col='' OR NOT EXISTS
 (SELECT 1 FROM @results x WHERE x.a=r.a AND x.scopeName='OBJECT' AND x.oid=r.oid AND x.op=r.op AND x.col=''))
 UNION ALL
 SELECT h.a,OBJECT_ID('dbo.'+h.col),h.op,N'',h.col
 FROM @results h WHERE h.scopeName='PROBE' AND h.flag=1 AND h.a='DB-B' AND h.op='EXECUTE'
 AND h.col IN ('LookupAuthenticationCredentialV1','ResolveDesktopRememberCredentialV2')
 AND OBJECT_ID('dbo.'+h.col,'P') IS NOT NULL
 AND NOT EXISTS(SELECT 1 FROM @results z WHERE z.a=h.a AND z.scopeName='OBJECT' AND z.oid=OBJECT_ID('dbo.'+h.col) AND z.op=h.op AND z.col='')
), diff AS (
 SELECT COALESCE(p.a,t.a) a,COALESCE(p.obj,t.obj) obj,t.oid,COALESCE(p.op,t.op) op,COALESCE(p.col,t.col) col,
 p.firstStage,CASE WHEN t.oid IS NOT NULL THEN 'Observed'
 WHEN OBJECT_ID('dbo.'+QUOTENAME(p.obj)) IS NULL THEN 'Object absent'
 WHEN p.col<>'' AND COL_LENGTH('dbo.'+QUOTENAME(p.obj),p.col) IS NULL THEN 'Column absent'
 WHEN EXISTS(SELECT 1 FROM actual x WHERE x.a=p.a AND x.obj=p.obj AND x.op=p.op AND x.col='') THEN 'Broader object right'
 ELSE 'Not observed' END observed
 FROM actual t FULL JOIN @policy p ON p.a=t.a AND p.obj=t.obj AND p.op=t.op AND p.col=t.col
)
SELECT a assessed,IIF(a='DB-B','DB-E','DB-F') proposed,
 CASE WHEN @dependencyOnly=1 THEN QUOTENAME(OBJECT_SCHEMA_NAME(oid))+N'.'+QUOTENAME(OBJECT_NAME(oid))
 WHEN EXISTS(SELECT 1 FROM @policy x WHERE x.obj=d.obj) OR d.obj IN ('GlobalControlPlaneAuditLog','ResolveDesktopRememberCredential','Facilities','Providers','CaseOverviewConfigurations','CaseOverviewDateSelections','TaskCategories','Categories') THEN d.obj
 ELSE CONCAT('other object #',oid) END target,
 CASE WHEN @dependencyOnly=1 THEN OBJECTPROPERTY(oid,'IsProcedure') END AS procedureFlag,
 CASE WHEN @dependencyOnly=1 THEN (SELECT type_desc FROM sys.objects WHERE object_id=d.oid) END AS objectKind,
 op,CASE WHEN col='' THEN '(object)' WHEN firstStage IS NOT NULL OR (obj='Users' AND col IN ('password_hash','password_salt','password_iters','password_alg')) THEN col ELSE CONCAT('other column #',COLUMNPROPERTY(oid,col,'ColumnId')) END columnScope,
 observed,firstStage,
 CASE WHEN firstStage=139 THEN 'Included' ELSE 'Outside' END AS proposed139,
 CASE WHEN firstStage IS NOT NULL THEN 'Included' WHEN obj='Users' AND a='DB-C' AND op='SELECT' AND col NOT LIKE 'password[_]%' THEN 'Outside' ELSE 'Outside' END AS proposed140,
 CASE WHEN firstStage IS NULL AND obj IN ('ApplicationReleases','ApplicationReleaseItems','GlobalControlPlaneAuditLog') AND a='DB-C' AND op='INSERT' THEN 'Optional new import only'
 WHEN firstStage IS NULL AND a='DB-C' AND ((obj='ApplicationReleases' AND op='UPDATE') OR (obj='ApplicationReleaseItems' AND op='DELETE')) THEN 'Controlled revision excluded'
 WHEN firstStage IS NULL AND obj IN ('ApplicationReleases','ApplicationReleaseItems','GlobalControlPlaneAuditLog') THEN 'Outside release workflow'
 WHEN firstStage IS NULL AND obj='Users' AND a='DB-C' AND op='SELECT' AND col NOT LIKE 'password[_]%' THEN 'No inherited profile reads'
 WHEN firstStage IS NULL THEN 'Outside proposal - review excess'
 WHEN observed='Broader object right' THEN 'Narrow to proposed columns'
 WHEN observed='Observed' THEN 'In proposal'
 WHEN firstStage=140 THEN 'Post-migration requirement'
 ELSE 'Check current requirement or visibility' END decision
FROM diff d
WHERE @dependencyOnly=0 OR (firstStage IS NULL AND oid IS NOT NULL AND
 (op='EXECUTE' OR obj IS NULL OR NOT (EXISTS(SELECT 1 FROM @policy x WHERE x.obj=d.obj) OR d.obj IN ('GlobalControlPlaneAuditLog','ResolveDesktopRememberCredential','Facilities','Providers','CaseOverviewConfigurations','CaseOverviewDateSelections','TaskCategories','Categories'))))
ORDER BY assessed,target,op,columnScope;
SELECT 'COMPLETE' AS assessment,'Both original contexts verified' AS status;
