SET NOCOUNT ON;
IF @@TRANCOUNT<>0 OR USER_NAME()<>N'dbo' OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL
 THROW 52300,'Use a fresh, fully visible database owner connection without tenant context.',1;
SELECT OBJECT_NAME(p.target_object_id) AS TableName,s.name AS PolicyName,s.is_enabled,s.is_schema_bound,
 p.predicate_type_desc,p.operation_desc,p.predicate_definition
FROM sys.security_predicates p JOIN sys.security_policies s ON s.object_id=p.object_id
WHERE p.target_object_id IN (OBJECT_ID('dbo.Cases'),OBJECT_ID('dbo.Contacts'),OBJECT_ID('dbo.Organizations'),
 OBJECT_ID('dbo.PartyRoles'),OBJECT_ID('dbo.PartySides'),OBJECT_ID('dbo.CaseParties'))
ORDER BY TableName,p.predicate_type_desc,p.operation_desc;
SELECT o.name,CONVERT(varchar(64),HASHBYTES('SHA2_256',OBJECT_DEFINITION(o.object_id)),2) DefinitionHash
FROM sys.objects o WHERE o.schema_id=SCHEMA_ID('sec') AND o.name IN ('DirectoryPartyV1','fn_FilterByTenant','fn_FilterByTenantOrGlobal');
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
