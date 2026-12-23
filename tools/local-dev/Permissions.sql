SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME()<>N'ShaleDev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'SQLEXPRESS'
 OR CONVERT(nvarchar(128),SERVERPROPERTY('MachineName'))<>HOST_NAME()
 OR ISNULL(CONVERT(nvarchar(40),CONNECTIONPROPERTY('net_transport')),'')<>'Shared memory'
 THROW 51000,'Local ShaleDev only',1;
BEGIN TRAN;
-- Dedicated instance logins map to the conventional database principals.
DECLARE @s nvarchar(max), @n sysname, @pred nvarchar(max);
IF SUSER_ID('ShaleDev_app') IS NULL BEGIN
 SET @s=N'CREATE LOGIN ShaleDev_app WITH PASSWORD='+QUOTENAME(@app,'''')+N',DEFAULT_DATABASE=ShaleDev,CHECK_POLICY=ON,CHECK_EXPIRATION=OFF';
 EXEC(@s);
END;
IF SUSER_ID('ShaleDev_runtime') IS NULL BEGIN
 SET @s=N'CREATE LOGIN ShaleDev_runtime WITH PASSWORD='+QUOTENAME(@runtime,'''')+N',DEFAULT_DATABASE=ShaleDev,CHECK_POLICY=ON,CHECK_EXPIRATION=OFF';
 EXEC(@s);
END;
IF USER_ID('shale_app') IS NULL CREATE USER shale_app FOR LOGIN ShaleDev_app;
IF USER_ID('shale_runtime') IS NULL CREATE USER shale_runtime FOR LOGIN ShaleDev_runtime;
IF EXISTS(SELECT 1 FROM sys.database_principals WHERE name IN ('shale_app','shale_runtime') AND sid<>SUSER_SID('ShaleDev_'+SUBSTRING(name,7,20)))
 OR IS_SRVROLEMEMBER('sysadmin','ShaleDev_app')=1 OR IS_SRVROLEMEMBER('sysadmin','ShaleDev_runtime')=1
 THROW 51002,'Identity conflict',1;
IF IS_ROLEMEMBER('shale_runtime_role','shale_runtime')=0 ALTER ROLE shale_runtime_role ADD MEMBER shale_runtime;
IF IS_ROLEMEMBER('ShaleAuthTableFenceV1','shale_app')=0 ALTER ROLE ShaleAuthTableFenceV1 ADD MEMBER shale_app;
IF IS_ROLEMEMBER('ShaleRuntimeHashFenceV1','shale_runtime')=0 ALTER ROLE ShaleRuntimeHashFenceV1 ADD MEMBER shale_runtime;
-- docs/sql/auth/permission-cutover/install.sql and restrict-reads.sql
GRANT EXECUTE ON dbo.LookupAuthenticationCredentialV1 TO shale_app;
GRANT EXECUTE ON dbo.ResolveDesktopRememberCredentialV2 TO shale_app;
DENY SELECT ON dbo.Users TO ShaleAuthTableFenceV1;
DENY SELECT ON dbo.DesktopRememberCredentials TO ShaleAuthTableFenceV1;
DENY SELECT ON dbo.Users(password_hash) TO ShaleRuntimeHashFenceV1;
DENY EXECUTE ON dbo.LookupAuthenticationCredentialV1 TO shale_runtime_role;
DENY EXECUTE ON dbo.ResolveDesktopRememberCredentialV2 TO shale_runtime_role;
IF OBJECT_ID('sec.ShaleDevCase') IS NULL EXEC(N'CREATE FUNCTION sec.ShaleDevCase(@id int)
RETURNS TABLE WITH SCHEMABINDING AS RETURN SELECT 1 AS ok WHERE USER_NAME()=''dbo'' OR EXISTS
(SELECT 1 FROM dbo.Cases c WHERE c.Id=@id AND c.ShaleClientId=TRY_CONVERT(int,SESSION_CONTEXT(N''ShaleClientId'')))');
-- Only named application objects. No schema-wide grants or access to AI, control-plane secrets or admin roles.
DECLARE objects CURSOR LOCAL FAST_FORWARD FOR SELECT value FROM string_split(
'ExternalLinks,ContactContactTypes,ContactCredentials,ContactSpecialties,ContactTypes,CredentialDefinitions,FieldConfirmationPolicies,FirmWideRoleDefinitions,FormConfigurations,FormConfigurationSections,FormConfiguredFields,FormFieldPolicyKeys,IntakePhoneAvailability,Users,ShaleClients,Roles,UserSessions,DesktopRememberCredentials,ApplicationInstances,UserReleaseState,UserPreferences,UserBoardLanePreferences,UserDictionaryWords,UserFirmWideRoleAssignments,Contacts,ContactAddresses,ContactPhoneNumbers,ContactEmailAddresses,Organizations,OrganizationAddresses,OrganizationPhoneNumbers,OrganizationEmailAddresses,OrganizationOrganizationTypes,OrganizationTypes,OrganizationWebsites,PracticeAreas,Statuses,CaseStatuses,Cases,CaseUsers,CaseUpdates,CaseContacts,CaseOrganizations,CaseParties,CaseTeamMemberRoles,CaseTeamRoleDefinitions,PartyRoles,PartySides,CaseDates,CaseDateTypes,CaseDateTypeSemanticRoleMappings,CaseOverviewConfigurations,CaseOverviewDateSelections,CaseDatePresentationSelections,CaseDatePresentationConfigurations,CaseTimelineEvents,CaseLinks,CaseLinkShares,LinkTypes,Tasks,TaskAssignments,TaskCategories,TaskStatuses,TaskUpdates,TaskTimelineEvents,TaskPolicyConfigurations,Priorities,Categories,CalendarEvents,CalendarEventTypes,CalendarCaseDateTypeMappings,Notifications,RequestMethods,RequestStatuses,MaterialRequests,MaterialRequestUpdates,MaterialRequestFollowUps,MaterialItems,MaterialTypes,MaterialStorageLocations,MaterialCustodyEvents,Facilities,Providers,Specialties,SavedValueConfirmationRequirements,SavedValueConfirmations,CaseDateConfirmationTargets,auditLog,EntityActionAuditLog,AdministrativeReadAuditLog,SessionSecurityAuditLog',',');
OPEN objects;
FETCH NEXT FROM objects INTO @n;
WHILE @@FETCH_STATUS=0 BEGIN
 IF OBJECT_ID('dbo.'+@n,'U') IS NOT NULL BEGIN
  SET @pred=CASE WHEN @n='ShaleClients' THEN 'sec.fn_FilterByTenant(Id)'
   WHEN @n IN ('CaseContacts','CaseParties','CaseStatuses','CaseOrganizations') THEN 'sec.ShaleDevCase(CaseId)'
   WHEN COL_LENGTH('dbo.'+@n,'ShaleClientId') IS NOT NULL THEN
    CASE WHEN @n IN ('CalendarEventTypes','TaskStatuses','Priorities','Roles','PartyRoles','PartySides') THEN 'sec.fn_FilterByTenantOrGlobal(ShaleClientId)' ELSE 'sec.fn_FilterByTenant(ShaleClientId)' END END;
  IF @pred IS NULL THROW 51003,'No tenant predicate',1;
  IF NOT EXISTS(SELECT 1 FROM sys.security_predicates WHERE target_object_id=OBJECT_ID('dbo.'+@n) AND predicate_type_desc='FILTER')
  BEGIN
   SET @s='CREATE SECURITY POLICY sec.'+QUOTENAME('ShaleDev_'+@n)+' ADD FILTER PREDICATE '+@pred+' ON dbo.'+QUOTENAME(@n)
    +', ADD BLOCK PREDICATE '+@pred+' ON dbo.'+QUOTENAME(@n)+' AFTER INSERT, ADD BLOCK PREDICATE '+@pred+' ON dbo.'+QUOTENAME(@n)+' AFTER UPDATE WITH (STATE=ON)';
   EXEC(@s);
  END;
  SET @s='GRANT '+CASE WHEN @n IN ('MaterialCustodyEvents','ShaleClients') THEN 'SELECT'
    WHEN @n LIKE '%AuditLog' THEN 'SELECT,INSERT'
    WHEN @n IN ('DesktopRememberCredentials','CaseContacts','CaseOrganizations','CaseParties','TaskAssignments','TaskCategories','UserPreferences') THEN 'SELECT,INSERT,UPDATE,DELETE'
    ELSE 'SELECT,INSERT,UPDATE' END+' ON dbo.'+QUOTENAME(@n)+' TO shale_runtime_role';
  EXEC(@s);
 END;
 FETCH NEXT FROM objects INTO @n;
END;
CLOSE objects;
DEALLOCATE objects;
GRANT SELECT ON dbo.CaseDateSemanticRoles TO shale_runtime_role;
GRANT SELECT ON dbo.ApplicationPolicy TO shale_runtime_role;
GRANT SELECT ON dbo.ApplicationReleases TO shale_runtime_role;
GRANT SELECT ON dbo.ApplicationReleaseItems TO shale_runtime_role;
COMMIT;

