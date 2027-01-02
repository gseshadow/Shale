-- Standalone RLS change. No participant expansion or role backfill required.
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF @@TRANCOUNT<>0 OR USER_NAME()<>N'dbo' OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL
 THROW 52300,'Use a fresh, fully visible database owner connection without tenant context.',1;

DECLARE @apply bit=0;
BEGIN TRANSACTION;
IF OBJECT_ID('sec.fn_FilterByTenant','IF') IS NULL OR OBJECT_ID('sec.fn_FilterByTenantOrGlobal','IF') IS NULL
 OR NOT EXISTS(SELECT 1 FROM sys.security_predicates p JOIN sys.security_policies s ON s.object_id=p.object_id
 WHERE p.target_object_id=OBJECT_ID('dbo.Cases') AND p.predicate_type_desc='FILTER'
 AND s.is_enabled=1 AND s.is_schema_bound=1 AND p.predicate_definition LIKE '%fn_FilterByTenant%')
 THROW 52301,'Check tenant functions and Cases policy.',1;
IF OBJECT_ID('sec.DirectoryIsolationV1') IS NOT NULL OR OBJECT_ID('sec.DirectoryPartyV1') IS NOT NULL
 OR EXISTS(SELECT 1 FROM sys.security_predicates WHERE target_object_id IN
 (OBJECT_ID('dbo.Contacts'),OBJECT_ID('dbo.Organizations'),OBJECT_ID('dbo.PartyRoles'),OBJECT_ID('dbo.PartySides'),OBJECT_ID('dbo.CaseParties')))
 THROW 52302,'Existing policy or object. Verify separately. Never replace other policies.',1;
IF EXISTS(SELECT 1 FROM dbo.CaseParties p
 LEFT JOIN dbo.Cases c ON c.Id=p.CaseId
 LEFT JOIN dbo.Contacts x ON x.Id=p.ContactId AND x.ShaleClientId=c.ShaleClientId
 LEFT JOIN dbo.Organizations o ON o.Id=p.OrganizationId AND o.ShaleClientId=c.ShaleClientId
 LEFT JOIN dbo.PartyRoles r ON r.Id=p.PartyRoleId AND (r.ShaleClientId IS NULL OR r.ShaleClientId=c.ShaleClientId)
 WHERE c.ShaleClientId IS NULL OR (p.ContactId IS NOT NULL AND x.Id IS NULL)
 OR (p.OrganizationId IS NOT NULL AND o.Id IS NULL) OR (p.PartyRoleId IS NOT NULL AND r.Id IS NULL))
 THROW 52303,'Resolve mismatched party references before installation.',1;

-- Evaluate both the parent tenant and all supplied foreign identities.
EXEC(N'CREATE FUNCTION sec.DirectoryPartyV1(@caseId int,@contact int,@org int,@role bigint)
RETURNS TABLE WITH SCHEMABINDING AS RETURN
 SELECT 1 AS allowed WHERE USER_NAME()=N''dbo'' OR IS_MEMBER(N''ShaleAdmins'')=1 OR EXISTS(
 SELECT 1 FROM dbo.Cases c
 WHERE c.Id=@caseId AND c.ShaleClientId=TRY_CONVERT(int,SESSION_CONTEXT(N''ShaleClientId''))
 AND (@contact IS NULL OR EXISTS(SELECT 1 FROM dbo.Contacts x WHERE x.Id=@contact AND x.ShaleClientId=c.ShaleClientId))
 AND (@org IS NULL OR EXISTS(SELECT 1 FROM dbo.Organizations o WHERE o.Id=@org AND o.ShaleClientId=c.ShaleClientId))
 AND (@role IS NULL OR EXISTS(SELECT 1 FROM dbo.PartyRoles r WHERE r.Id=@role AND (r.ShaleClientId IS NULL OR r.ShaleClientId=c.ShaleClientId)))
 );');

-- Shared rows can be read. Check both images so a user cannot claim a global row.
EXEC(N'CREATE SECURITY POLICY sec.DirectoryIsolationV1
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.Contacts,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.Contacts AFTER INSERT,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.Contacts AFTER UPDATE,
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.Organizations,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.Organizations AFTER INSERT,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.Organizations AFTER UPDATE,
 ADD FILTER PREDICATE sec.fn_FilterByTenantOrGlobal(ShaleClientId) ON dbo.PartyRoles,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.PartyRoles AFTER INSERT,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.PartyRoles AFTER UPDATE,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.PartyRoles BEFORE UPDATE,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.PartyRoles BEFORE DELETE,
 ADD FILTER PREDICATE sec.fn_FilterByTenantOrGlobal(ShaleClientId) ON dbo.PartySides,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.PartySides AFTER INSERT,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.PartySides AFTER UPDATE,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.PartySides BEFORE UPDATE,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.PartySides BEFORE DELETE,
 ADD FILTER PREDICATE sec.DirectoryPartyV1(CaseId,ContactId,OrganizationId,PartyRoleId) ON dbo.CaseParties,
 ADD BLOCK PREDICATE sec.DirectoryPartyV1(CaseId,ContactId,OrganizationId,PartyRoleId) ON dbo.CaseParties AFTER INSERT,
 ADD BLOCK PREDICATE sec.DirectoryPartyV1(CaseId,ContactId,OrganizationId,PartyRoleId) ON dbo.CaseParties AFTER UPDATE
 WITH (STATE=ON,SCHEMABINDING=ON);');
IF (SELECT COUNT(*) FROM sys.security_predicates WHERE object_id=OBJECT_ID('sec.DirectoryIsolationV1'))<>19
 THROW 52304,'Incomplete policy.',1;
IF @apply=1 COMMIT;
ELSE ROLLBACK;
