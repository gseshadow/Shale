SET NOCOUNT ON;
SET LOCK_TIMEOUT 5000;
DECLARE @db sysname=N'CHANGE_DB', @host sysname=N'CHANGE_SERVER';
IF @db=N'CHANGE_DB' OR @host=N'CHANGE_SERVER' OR DB_NAME()<>@db OR ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')),N'')<>@host
 OR DB_NAME() IN ('master','tempdb','model','msdb') OR @@TRANCOUNT<>0 OR (@@OPTIONS & 2)=2
 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 51500,'Use a fresh unscoped connection on the approved server and database.',1;
DECLARE @b sysname=N'CHANGE_B', @c sysname=N'CHANGE_C', @e sysname=N'CHANGE_E', @f sysname=N'CHANGE_F';
IF (SELECT COUNT(DISTINCT n) FROM (VALUES(@b),(@c),(@e),(@f)) x(n)
 WHERE n NOT LIKE N'CHANGE%' AND LEN(n)>0 AND n=LTRIM(n) AND DATALENGTH(n)=DATALENGTH(RTRIM(n)))<>4
 OR NOT EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id=USER_ID(@b) AND role_principal_id=USER_ID('ShaleAuthTableFenceV1'))
 OR NOT EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id=USER_ID(@c) AND role_principal_id=USER_ID('shale_runtime_role'))
 OR ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','VIEW DEFINITION'),0)<>1
 THROW 51501,'Check four distinct names, metadata visibility and legacy mappings.',1;
SET XACT_ABORT ON;
-- 139 requires two fresh standalone login mappings. 140 extends those mappings only after certification.
DECLARE @stage int=0, @commit bit=0, @sidE varbinary(85)=NULL, @sidF varbinary(85)=NULL;
DECLARE @lookup varchar(66)='', @remember varchar(66)='';
IF @stage NOT IN (139,140) OR @sidE IS NULL OR @sidF IS NULL OR @sidE=@sidF
 OR EXISTS(SELECT 1 FROM sys.database_principals WHERE sid IN (@sidE,@sidF) AND name NOT IN (@e,@f))
 OR USER_NAME()<>'dbo'
 THROW 51503,'Confirm stage, independent login SIDs and authorized database owner context.',1;
BEGIN TRY
BEGIN TRANSACTION;
IF (SELECT COUNT(*) FROM sys.sql_modules m JOIN sys.objects o ON o.object_id=m.object_id
 JOIN sys.schemas s ON s.schema_id=o.schema_id
 WHERE o.type='P' AND s.name='dbo' AND COALESCE(o.principal_id,s.principal_id)=USER_ID('dbo') AND m.execute_as_principal_id=-2
 AND o.name IN ('LookupAuthenticationCredentialV1','ResolveDesktopRememberCredentialV2')
 AND CONVERT(varchar(66),HASHBYTES('SHA2_256',m.definition),1)=CASE o.name WHEN 'LookupAuthenticationCredentialV1' THEN @lookup ELSE @remember END)<>2
 THROW 51504,'Credential module ownership or approved hash mismatch.',1;
IF EXISTS(SELECT 1 FROM sys.database_permissions WHERE grantee_principal_id IN (USER_ID('ShaleAuthTableFenceV1'),USER_ID('ShaleRuntimeHashFenceV1')) AND state<>'D')
 OR EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id IN (USER_ID('ShaleAuthTableFenceV1'),USER_ID('ShaleRuntimeHashFenceV1')))
 OR (SELECT COUNT(*) FROM sys.database_principals WHERE type='R' AND name IN ('ShaleAuthTableFenceV1','ShaleRuntimeHashFenceV1','shale_runtime_role'))<>3
 OR EXISTS(SELECT 1 FROM sys.database_permissions AS p WHERE grantee_principal_id=USER_ID('public') AND state IN ('G','W') AND major_id>=0 AND NOT (class=0 AND permission_name IN ('CONNECT','VIEW ANY COLUMN ENCRYPTION KEY DEFINITION','VIEW ANY COLUMN MASTER KEY DEFINITION'))
   -- Azure SQL exposes this single read to connected users. Unknown metadata remains a failure.
   AND NOT EXISTS (
     SELECT 1 FROM sys.all_objects AS az
     WHERE CONVERT(int,SERVERPROPERTY('EngineEdition'))=5
       AND p.class=1 AND p.minor_id=0 AND p.state='G' AND p.type='SL' AND p.permission_name='SELECT'
       AND p.grantor_principal_id=USER_ID('sys')
       AND az.object_id=p.major_id AND az.object_id=OBJECT_ID(N'sys.database_firewall_rules')
       AND az.schema_id=SCHEMA_ID(N'sys') AND az.name=N'database_firewall_rules' AND az.is_ms_shipped=1
   ))
 THROW 51505,'Review fence roles or public authority before continuing.',1;
DECLARE @EName nvarchar(258)=QUOTENAME(@e),@FName nvarchar(258)=QUOTENAME(@f),@sql nvarchar(max);
IF @stage=139 AND (OBJECT_ID('dbo.ParticipantRelease') IS NOT NULL
 OR EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id IN (USER_ID(@e),USER_ID(@f)))
 OR EXISTS(SELECT 1 FROM sys.database_permissions WHERE grantee_principal_id IN (USER_ID(@e),USER_ID(@f)) AND NOT (class=0 AND permission_name='CONNECT' AND state='G')))
 THROW 51506,'Initial grants require two empty login mappings and the approved pre-expansion schema.',1;
IF (SELECT COUNT(*) FROM sys.database_principals WHERE type='S' AND authentication_type=1 AND ((name=@e AND sid=@sidE) OR (name=@f AND sid=@sidF)))<>2
 THROW 51507,'New login mapping mismatch.',1;
IF EXISTS(SELECT 1 FROM sys.schemas WHERE principal_id IN (USER_ID(@e),USER_ID(@f),USER_ID('shale_runtime_role')))
 OR EXISTS(SELECT 1 FROM sys.objects WHERE principal_id IN (USER_ID(@e),USER_ID(@f),USER_ID('shale_runtime_role')))
 OR EXISTS(SELECT 1 FROM sys.database_principals WHERE owning_principal_id IN (USER_ID(@e),USER_ID(@f),USER_ID('shale_runtime_role')))
 THROW 51508,'Unexpected ownership.',1;
IF @stage=139
BEGIN
 SET @sql=N'GRANT CONNECT TO '+@EName+'; GRANT CONNECT TO '+@FName+';
 ALTER ROLE ShaleAuthTableFenceV1 ADD MEMBER '+@EName+';
 ALTER ROLE ShaleRuntimeHashFenceV1 ADD MEMBER '+@FName+';
 GRANT EXECUTE ON dbo.LookupAuthenticationCredentialV1 TO '+@EName+';
 GRANT EXECUTE ON dbo.ResolveDesktopRememberCredentialV2 TO '+@EName+';
 DENY SELECT,INSERT,UPDATE,DELETE ON dbo.Users TO '+@EName+';
 DENY SELECT,INSERT,UPDATE,DELETE ON dbo.DesktopRememberCredentials TO '+@EName+';
 DENY EXECUTE ON dbo.LookupAuthenticationCredentialV1 TO '+@FName+';
 DENY EXECUTE ON dbo.ResolveDesktopRememberCredentialV2 TO '+@FName+';
 DENY INSERT,DELETE ON dbo.Users TO '+@FName+';
 DENY SELECT,UPDATE ON dbo.Users(password_hash,password_alg,password_salt,password_iters) TO '+@FName+';
 DENY DELETE ON dbo.CaseParties TO '+@FName+';
 DENY INSERT,UPDATE,DELETE ON dbo.MaterialCustodyEvents TO '+@FName+';';
 IF OBJECT_ID('dbo.ResolveDesktopRememberCredential','P') IS NOT NULL
 SET @sql+=N'DENY EXECUTE ON dbo.ResolveDesktopRememberCredential TO '+@EName+'; DENY EXECUTE ON dbo.ResolveDesktopRememberCredential TO '+@FName+';';
 EXEC sys.sp_executesql @sql;
END;
IF EXISTS(SELECT 1 FROM sys.database_role_members WHERE (member_principal_id=USER_ID(@e) AND role_principal_id<>USER_ID('ShaleAuthTableFenceV1')) OR (member_principal_id=USER_ID(@f) AND role_principal_id<>USER_ID('ShaleRuntimeHashFenceV1')))
 OR NOT EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id=USER_ID(@e) AND role_principal_id=USER_ID('ShaleAuthTableFenceV1'))
 OR NOT EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id=USER_ID(@f) AND role_principal_id=USER_ID('ShaleRuntimeHashFenceV1'))
 THROW 51509,'Unexpected replacement membership or stage already applied.',1;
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
DECLARE @allow TABLE(obj sysname,op sysname,PRIMARY KEY(obj,op));
INSERT @allow SELECT DISTINCT x.value,a.op FROM @rules r CROSS APPLY STRING_SPLIT(r.objects,' ') x
 CROSS JOIN (VALUES('S','SELECT'),('I','INSERT'),('U','UPDATE'),('D','DELETE'),('X','EXECUTE')) a(symbol,op)
WHERE r.stage<=@stage AND CHARINDEX(a.symbol,r.ops)>0;
IF EXISTS(SELECT 1 FROM @allow a WHERE NOT EXISTS(SELECT 1 FROM sys.objects o WHERE o.schema_id=SCHEMA_ID('dbo') AND o.name COLLATE DATABASE_DEFAULT=a.obj AND ((a.op='EXECUTE' AND o.type='P') OR (a.op='SELECT' AND o.type IN ('U','V')) OR (a.op IN ('INSERT','DELETE','UPDATE') AND o.type='U'))))
BEGIN
 SELECT DISTINCT obj AS missingObject FROM @allow WHERE OBJECT_ID('dbo.'+QUOTENAME(obj)) IS NULL;
 THROW 51510,'Required contract missing or incompatible.',1;
END;
IF @stage=139
BEGIN
 SET @sql=N'GRANT SELECT ON dbo.Users(Id,ShaleClientId,name_first,name_last,email,email_norm,Color,Initials,is_admin,is_deleted,IsRemoved,is_attorney,Phone,UpdatedAt,RowVer) TO '+@FName+';
';
 EXEC sys.sp_executesql @sql;
END;
IF @stage=140
BEGIN
 EXEC sys.sp_executesql N'IF (SELECT COUNT(*) FROM dbo.ParticipantRelease WHERE SingletonId=1 AND Revision=2 AND Phase=''VERIFIED'' AND VerifiedAt IS NOT NULL)<>1 THROW 51511,''Revision 2 certification required.'',1;';
 IF (SELECT COUNT(*) FROM sys.database_permissions WHERE grantee_principal_id IN (USER_ID(@b),USER_ID(@c)) AND class=0 AND permission_name='CONNECT' AND state='D')<>2
 OR NOT EXISTS(SELECT 1 FROM sys.database_principals WHERE name='ShaleApiRuntime140' AND type='R' AND owning_principal_id=USER_ID('dbo'))
 OR EXISTS(SELECT 1 FROM sys.database_role_members WHERE role_principal_id=USER_ID('ShaleApiRuntime140') OR member_principal_id=USER_ID('ShaleApiRuntime140'))
 OR EXISTS(SELECT 1 FROM sys.schemas WHERE principal_id=USER_ID('ShaleApiRuntime140'))
 OR EXISTS(SELECT 1 FROM sys.objects WHERE principal_id=USER_ID('ShaleApiRuntime140'))
 OR EXISTS(SELECT 1 FROM sys.database_principals WHERE owning_principal_id=USER_ID('ShaleApiRuntime140'))
 OR EXISTS(SELECT 1 FROM sys.database_permissions p WHERE grantee_principal_id=USER_ID('ShaleApiRuntime140') AND
 (class<>1 OR state<>'G' OR minor_id<>0 OR ISNULL(OBJECT_SCHEMA_NAME(major_id),'')<>'dbo' OR NOT EXISTS(
 SELECT 1 FROM @allow a WHERE a.obj=OBJECT_NAME(p.major_id) AND a.op=p.permission_name COLLATE DATABASE_DEFAULT)))
 THROW 51514,'Check freeze and dedicated role purity.',1;
 SET @sql=N'ALTER ROLE ShaleApiRuntime140 ADD MEMBER '+@FName+';'; EXEC sys.sp_executesql @sql;
 -- No membership in the legacy shared runtime role. All F rights are explicit.
 IF EXISTS(SELECT 1 FROM sys.database_permissions WHERE grantee_principal_id=USER_ID(@f) AND major_id=OBJECT_ID('dbo.WriteEmployeeCredentialV1') AND permission_name='EXECUTE')
 THROW 51512,'Stage 140 already applied or credential authority drift.',1;
 SET @sql=N'GRANT SELECT ON dbo.ParticipantRelease TO '+@EName+';
 DENY INSERT,UPDATE,DELETE ON dbo.ParticipantRelease TO '+@EName+';
 DENY INSERT,UPDATE,DELETE ON dbo.ParticipantRelease TO '+@FName+';
 DENY UPDATE,DELETE ON dbo.DirectoryReceipts TO '+@FName+';
 GRANT UPDATE ON dbo.FirmRolePermissions(Enabled) TO '+@FName+';
 GRANT SELECT ON dbo.Users(organization_id) TO '+@FName+';
 DENY UPDATE ON dbo.Users TO '+@FName+';
 GRANT UPDATE ON dbo.Users(name_first,name_last,email,Initials,Color,is_admin,is_attorney,Phone,UpdatedAt,is_deleted,IsRemoved,RemovedAt,RemovedByUserId) TO '+@FName+';
';
 EXEC sys.sp_executesql @sql;
END;
SET @sql=N'';
SELECT @sql=STRING_AGG(CONVERT(nvarchar(max),N'GRANT '+op+' ON dbo.'+QUOTENAME(obj)+' TO '+@FName+';'),N'') FROM @allow;
EXEC sys.sp_executesql @sql;
-- Reject any unreviewed positive direct authority, including schema grants and column exceptions.
IF EXISTS(
 SELECT 1 FROM sys.database_permissions p
 WHERE p.grantee_principal_id IN (USER_ID(@e),USER_ID(@f)) AND p.state<>'D' AND NOT (
 p.state='G' AND ((p.class=0 AND p.permission_name='CONNECT') OR
 (p.class=1 AND ISNULL(OBJECT_SCHEMA_NAME(p.major_id),'')='dbo' AND (
 (p.grantee_principal_id=USER_ID(@e) AND p.minor_id=0 AND (
 (p.permission_name='EXECUTE' AND p.major_id IN (OBJECT_ID('dbo.LookupAuthenticationCredentialV1'),OBJECT_ID('dbo.ResolveDesktopRememberCredentialV2')))
 OR (@stage=140 AND p.permission_name='SELECT' AND p.major_id=ISNULL(OBJECT_ID('dbo.ParticipantRelease'),-1))))
 OR (p.grantee_principal_id=USER_ID(@f) AND (
 (p.minor_id=0 AND EXISTS(SELECT 1 FROM @allow a WHERE a.obj=OBJECT_NAME(p.major_id) AND a.op=p.permission_name COLLATE DATABASE_DEFAULT))
 OR (p.minor_id>0 AND p.major_id=OBJECT_ID('dbo.Users') AND (
 (p.permission_name='SELECT' AND COL_NAME(p.major_id,p.minor_id) IN ('Id','ShaleClientId','name_first','name_last','email','email_norm','Color','Initials','is_admin','is_deleted','IsRemoved','is_attorney','Phone','UpdatedAt','RowVer'))
 OR (@stage=140 AND p.permission_name='SELECT' AND COL_NAME(p.major_id,p.minor_id)='organization_id')
 OR (@stage=140 AND p.permission_name='UPDATE' AND COL_NAME(p.major_id,p.minor_id) IN ('name_first','name_last','email','Initials','Color','is_admin','is_attorney','Phone','UpdatedAt','is_deleted','IsRemoved','RemovedAt','RemovedByUserId'))))
 OR (@stage=140 AND p.major_id=ISNULL(OBJECT_ID('dbo.FirmRolePermissions'),-1) AND p.minor_id>0 AND COL_NAME(p.major_id,p.minor_id)='Enabled' AND p.permission_name='UPDATE')
 )) )))))
 THROW 51513,'Unexpected direct permission. No changes retained.',1;
SELECT @stage AS reviewedStage,COUNT(*) AS runtimeObjectRules,@commit AS requestedCommit FROM @allow;
IF @commit=1 COMMIT ELSE ROLLBACK;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK;
 THROW;
END CATCH;
