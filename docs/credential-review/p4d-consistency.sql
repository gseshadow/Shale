-- Operator only. Run in the intended database after explicitly enabling database
-- change tracking with the DBA-approved retention interval. No CHANGETABLE grants.
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF CHANGE_TRACKING_CURRENT_VERSION() IS NULL THROW 51411,'Enable database change tracking first.',1;
BEGIN TRANSACTION;
DECLARE @targets TABLE (n sysname PRIMARY KEY);
INSERT @targets SELECT value FROM STRING_SPLIT('Contacts ContactContactTypes ContactSpecialties ContactCredentials ContactEmailAddresses ContactPhoneNumbers ContactTypes Specialties CredentialDefinitions Organizations OrganizationOrganizationTypes OrganizationTypes OrganizationEmailAddresses OrganizationPhoneNumbers Users Cases CaseParties CasePartyAssignments CaseUsers CaseLinkShares CaseLinks ExternalLinks LinkTypes Tasks TaskAssignments CalendarEvents',' ');
IF EXISTS (SELECT 1 FROM @targets WHERE OBJECT_ID(N'dbo.'+n,'U') IS NULL)
 THROW 51412,'Missing directory dependency.',1;
DECLARE @sql nvarchar(max);
SELECT @sql=STRING_AGG(CONVERT(nvarchar(max),N'ALTER TABLE dbo.'+QUOTENAME(n)+N' ENABLE CHANGE_TRACKING;'),CHAR(10))
FROM @targets t WHERE NOT EXISTS(SELECT 1 FROM sys.change_tracking_tables c WHERE c.object_id=OBJECT_ID(N'dbo.'+t.n));
IF @sql IS NOT NULL EXEC sys.sp_executesql @sql;
IF EXISTS (SELECT 1 FROM @targets t WHERE NOT EXISTS(
 SELECT 1 FROM sys.change_tracking_tables c WHERE c.object_id=OBJECT_ID(N'dbo.'+t.n)))
 THROW 51413,'Incomplete directory change tracking.',1;
-- Fixed metadata read only. No runtime access to change rows or extra domain tables.
EXEC(N'CREATE OR ALTER PROCEDURE dbo.DirectoryCommitVersion WITH EXECUTE AS OWNER AS
BEGIN
 SET NOCOUNT ON;
 DECLARE @v bigint=CHANGE_TRACKING_CURRENT_VERSION();
 IF @v IS NULL OR EXISTS (
   SELECT 1 FROM STRING_SPLIT(''Contacts ContactContactTypes ContactSpecialties ContactCredentials ContactEmailAddresses ContactPhoneNumbers ContactTypes Specialties CredentialDefinitions Organizations OrganizationOrganizationTypes OrganizationTypes OrganizationEmailAddresses OrganizationPhoneNumbers Users Cases CaseParties CasePartyAssignments CaseUsers CaseLinkShares CaseLinks ExternalLinks LinkTypes Tasks TaskAssignments CalendarEvents'','' '') t
   WHERE NOT EXISTS(SELECT 1 FROM sys.change_tracking_tables c WHERE c.object_id=OBJECT_ID(N''dbo.''+t.value))
 ) THROW 51414,''Directory tracking is incomplete.'',1;
 SELECT @v;
END');
GRANT EXECUTE ON dbo.DirectoryCommitVersion TO shale_runtime_role;
COMMIT;
