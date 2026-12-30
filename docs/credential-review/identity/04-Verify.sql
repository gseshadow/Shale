SET NOCOUNT ON;
SET LOCK_TIMEOUT 5000;
DECLARE @db sysname=N'CHANGE_DB', @host sysname=N'CHANGE_SERVER';
IF @db=N'CHANGE_DB' OR @host=N'CHANGE_SERVER' OR DB_NAME()<>@db OR ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')),N'')<>@host
 OR DB_NAME() IN ('master','tempdb','model','msdb') OR @@TRANCOUNT<>0 OR (@@OPTIONS & 2)=2
 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 51500,'Use a fresh unscoped connection on the approved server and database.',1;
DECLARE @expected sysname=N'CHANGE_USER', @kind char(1)='?', @stage int=0;
IF @expected LIKE 'CHANGE%' OR USER_NAME()<>@expected OR @kind NOT IN ('E','F') OR @stage NOT IN (139,140)
 OR ISNULL(IS_MEMBER('db_owner'),1)<>0 OR ISNULL(IS_MEMBER('db_datareader'),1)<>0 OR ISNULL(IS_MEMBER('db_datawriter'),1)<>0
 OR EXISTS(SELECT 1 FROM sys.fn_my_permissions(NULL,'DATABASE') WHERE permission_name NOT IN ('CONNECT','VIEW ANY COLUMN ENCRYPTION KEY DEFINITION','VIEW ANY COLUMN MASTER KEY DEFINITION'))
 OR EXISTS(SELECT 1 FROM sys.fn_my_permissions('dbo','SCHEMA') WHERE permission_name IN ('ALTER','CONTROL','EXECUTE','SELECT','UPDATE','DELETE','INSERT'))
 THROW 51520,'Identity, role or elevated authority mismatch.',1;
IF ISNULL(HAS_PERMS_BY_NAME('dbo.LookupAuthenticationCredentialV1','OBJECT','EXECUTE'),0)<>IIF(@kind='E',1,0)
 OR ISNULL(HAS_PERMS_BY_NAME('dbo.ResolveDesktopRememberCredentialV2','OBJECT','EXECUTE'),0)<>IIF(@kind='E',1,0)
 OR ISNULL(HAS_PERMS_BY_NAME('dbo.ResolveDesktopRememberCredential','OBJECT','EXECUTE'),0)<>0
 OR EXISTS(SELECT 1 FROM (VALUES('password_hash'),('password_salt'),('password_iters'),('password_alg')) v(n)
 WHERE HAS_PERMS_BY_NAME('dbo.Users','OBJECT','SELECT',n,'COLUMN')=1 OR HAS_PERMS_BY_NAME('dbo.Users','OBJECT','UPDATE',n,'COLUMN')=1)
 OR HAS_PERMS_BY_NAME('dbo.Users','OBJECT','INSERT')=1
 THROW 51521,'Credential boundary violation.',1;
IF ISNULL(HAS_PERMS_BY_NAME('dbo.Users','OBJECT','SELECT','organization_id','COLUMN'),0)<>IIF(@stage=140 AND @kind='F',1,0)
 OR HAS_PERMS_BY_NAME('dbo.Users','OBJECT','UPDATE','organization_id','COLUMN')=1
 THROW 51529,'Workspace organization column authority mismatch.',1;
IF IS_MEMBER('shale_runtime_role')=1 OR IS_MEMBER('ShaleAdmins')=1
 OR EXISTS(SELECT 1 FROM (VALUES('SELECT'),('INSERT'),('UPDATE'),('DELETE'),('EXECUTE'),('ALTER'),('CONTROL')) x(op)
 WHERE HAS_PERMS_BY_NAME('dbo','SCHEMA',op)=1)
 THROW 51526,'Unexpected shared role or schema grant.',1;
IF @kind='E' AND (ISNULL(IS_MEMBER('ShaleAuthTableFenceV1'),0)<>1 OR EXISTS(
 SELECT 1 FROM sys.objects o CROSS APPLY sys.fn_my_permissions(QUOTENAME(OBJECT_SCHEMA_NAME(o.object_id))+'.'+QUOTENAME(o.name),'OBJECT') p
 WHERE o.is_ms_shipped=0 AND o.parent_object_id=0 AND NOT (o.object_id IN (OBJECT_ID('dbo.LookupAuthenticationCredentialV1'),OBJECT_ID('dbo.ResolveDesktopRememberCredentialV2')) AND permission_name='EXECUTE')
 AND NOT (@stage=140 AND o.name='ParticipantRelease' AND permission_name='SELECT')))
 THROW 51522,'Unexpected auth authority.',1;
IF @kind='F' AND (ISNULL(IS_MEMBER('ShaleRuntimeHashFenceV1'),0)<>1
 OR ISNULL(HAS_PERMS_BY_NAME('dbo.Users','OBJECT','SELECT','Id','COLUMN'),0)<>1
 OR ISNULL(HAS_PERMS_BY_NAME('dbo.CaseParties','OBJECT','DELETE'),1)<>0
 OR ISNULL(HAS_PERMS_BY_NAME('dbo.MaterialCustodyEvents','OBJECT','INSERT'),1)<>0
 OR EXISTS(SELECT 1 FROM (VALUES ('UserSessions'),('ApplicationInstances'),('DesktopRememberCredentials')) t(n)
 CROSS JOIN (VALUES('SELECT'),('INSERT'),('UPDATE')) p(op) WHERE ISNULL(HAS_PERMS_BY_NAME('dbo.'+n,'OBJECT',op),0)<>1))
 THROW 51523,'Runtime authority mismatch.',1;
IF @stage=140
BEGIN
 IF ISNULL(HAS_PERMS_BY_NAME('dbo.ParticipantRelease','OBJECT','SELECT'),0)<>1
 OR EXISTS(SELECT 1 FROM (VALUES('INSERT'),('UPDATE'),('DELETE')) v(op) WHERE ISNULL(HAS_PERMS_BY_NAME('dbo.ParticipantRelease','OBJECT',op),1)<>0)
 THROW 51524,'Checkpoint access mismatch.',1;
 IF @kind='F' AND (ISNULL(IS_MEMBER('ShaleApiRuntime140'),0)<>1 OR
 EXISTS(SELECT 1 FROM (VALUES('CheckTaskReplay'),('DirectoryCommitVersion'),('ShaleRemoveManualEvent'),('ShaleClearDateSelections'),('WriteEmployeeCredentialV1')) v(n)
 WHERE ISNULL(HAS_PERMS_BY_NAME('dbo.'+n,'OBJECT','EXECUTE'),0)<>1)
 OR ISNULL(HAS_PERMS_BY_NAME('dbo.FirmRolePermissions','OBJECT','UPDATE','Enabled','COLUMN'),0)<>1
 OR ISNULL(HAS_PERMS_BY_NAME('dbo.Users','OBJECT','UPDATE','is_admin','COLUMN'),0)<>1
 OR ISNULL(HAS_PERMS_BY_NAME('dbo.Users','OBJECT','UPDATE','ShaleClientId','COLUMN'),1)<>0)
 THROW 51525,'Post-migration scope mismatch.',1;
END;
IF @kind='F'
BEGIN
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

 IF EXISTS(SELECT 1 FROM @allow WHERE ISNULL(HAS_PERMS_BY_NAME('dbo.'+obj,'OBJECT',op),0)<>1)
 THROW 51527,'Missing explicit runtime operation.',1;
 IF EXISTS(SELECT 1 FROM sys.objects o CROSS APPLY sys.fn_my_permissions(QUOTENAME(OBJECT_SCHEMA_NAME(o.object_id))+'.'+QUOTENAME(o.name),'OBJECT') p
 WHERE o.is_ms_shipped=0 AND o.parent_object_id=0 AND o.type IN ('U','V','P','IF','TF','FN')
 AND NOT (OBJECT_SCHEMA_NAME(o.object_id)='dbo' AND (
 EXISTS(SELECT 1 FROM @allow a WHERE a.obj=o.name COLLATE DATABASE_DEFAULT AND a.op=p.permission_name COLLATE DATABASE_DEFAULT)
 OR (o.name='Users' AND ((p.permission_name='SELECT' AND p.subentity_name IN ('Id','ShaleClientId','name_first','name_last','email','email_norm','Color','Initials','is_admin','is_deleted','IsRemoved','is_attorney','Phone','UpdatedAt','RowVer'))
 OR (@stage=140 AND p.permission_name='SELECT' AND p.subentity_name='organization_id')
 OR (@stage=140 AND p.permission_name='UPDATE' AND p.subentity_name IN ('name_first','name_last','email','Initials','Color','is_admin','is_attorney','Phone','UpdatedAt','is_deleted','IsRemoved','RemovedAt','RemovedByUserId'))))
 OR (@stage=140 AND o.name='FirmRolePermissions' AND p.permission_name='UPDATE' AND p.subentity_name='Enabled'))))
 THROW 51528,'Unapproved effective runtime operation.',1;
END;
SELECT @kind AS identityAlias,@stage AS stage,'Core probes passed. Compare full inventory separately.' AS finding;
