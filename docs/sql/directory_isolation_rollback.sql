-- Keep access fenced. Removing these filters restores the earlier exposure.
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF @@TRANCOUNT<>0 OR USER_NAME()<>N'dbo' OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL
 THROW 52300,'Use a fresh, fully visible database owner connection without tenant context.',1;
DECLARE @apply bit=0;
BEGIN TRANSACTION;
IF NOT EXISTS(SELECT 1 FROM sys.security_policies WHERE object_id=OBJECT_ID('sec.DirectoryIsolationV1') AND is_enabled=1 AND is_schema_bound=1)
 OR OBJECT_ID('sec.DirectoryPartyV1','IF') IS NULL
 OR (SELECT COUNT(*) FROM sys.security_predicates WHERE object_id=OBJECT_ID('sec.DirectoryIsolationV1'))<>19
 OR EXISTS(
 SELECT 1 FROM (VALUES('Contacts'),('Organizations'),('PartyRoles'),('PartySides'),('CaseParties')) t(tbl)
 CROSS JOIN (VALUES('FILTER'),('AFTER INSERT'),('AFTER UPDATE'),('BEFORE UPDATE'),('BEFORE DELETE')) k(op)
 WHERE (k.op NOT LIKE 'BEFORE%' OR t.tbl IN('PartyRoles','PartySides'))
 AND NOT EXISTS(SELECT 1 FROM sys.security_predicates p WHERE p.object_id=OBJECT_ID('sec.DirectoryIsolationV1')
 AND p.target_object_id=OBJECT_ID('dbo.'+t.tbl)
 AND CASE WHEN p.predicate_type_desc='FILTER' THEN 'FILTER' ELSE p.operation_desc END=k.op
 AND p.predicate_definition=CASE
 WHEN t.tbl='CaseParties' THEN '([sec].[DirectoryPartyV1]([CaseId],[ContactId],[OrganizationId],[PartyRoleId]))'
 WHEN t.tbl IN('PartyRoles','PartySides') AND k.op='FILTER' THEN '([sec].[fn_FilterByTenantOrGlobal]([ShaleClientId]))'
 ELSE '([sec].[fn_FilterByTenant]([ShaleClientId]))' END))
 THROW 52305,'Policy absent, disabled or changed. Inspect inventory.',1;
DROP SECURITY POLICY sec.DirectoryIsolationV1;
DROP FUNCTION sec.DirectoryPartyV1;
IF @apply=1 COMMIT;
ELSE ROLLBACK;
