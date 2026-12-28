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
-- Observer. No EXECUTE AS. Explicit and inherited ACLs are not effective access.
WITH roots AS (
 SELECT a,CAST(USER_ID(n) AS int) id FROM (VALUES('B',@b),('C',@c),('E',@e),('F',@f)) v(a,n)
), tree AS (
 SELECT a,id,0 depth FROM roots UNION ALL SELECT a,CAST(USER_ID('public') AS int),1 FROM roots
 UNION ALL SELECT t.a,r.role_principal_id,t.depth+1 FROM tree t JOIN sys.database_role_members r ON r.member_principal_id=t.id
)
SELECT DISTINCT a,CASE WHEN depth=0 THEN 'direct' ELSE USER_NAME(t.id) END AS viaRole,
 p.authentication_type_desc,p.is_fixed_role,dp.state_desc,dp.permission_name,dp.class_desc,
 CASE WHEN dp.class=1 THEN OBJECT_SCHEMA_NAME(dp.major_id) WHEN dp.class=3 THEN SCHEMA_NAME(dp.major_id) END AS schemaScope,
 CASE WHEN dp.class=1 THEN OBJECT_NAME(dp.major_id) END AS obj,
 CASE WHEN dp.class=1 THEN COL_NAME(dp.major_id,dp.minor_id) END AS col
FROM tree t LEFT JOIN sys.database_principals p ON p.principal_id=t.id
LEFT JOIN sys.database_permissions dp ON dp.grantee_principal_id=t.id
WHERE dp.class IS NULL OR dp.class<>1 OR dp.major_id>0 ORDER BY 1,2,7,8;
SELECT a, COUNT(p.principal_id) present, MAX(p.authentication_type_desc) authType,
 (SELECT COUNT(*) FROM sys.schemas WHERE principal_id=USER_ID(v.n)) ownedSchemas,
 (SELECT COUNT(*) FROM sys.objects WHERE principal_id=USER_ID(v.n)) ownedObjects,
 (SELECT COUNT(*) FROM sys.database_principals WHERE owning_principal_id=USER_ID(v.n)) ownedPrincipals
FROM (VALUES('B',@b),('C',@c),('E',@e),('F',@f)) v(a,n)
LEFT JOIN sys.database_principals p ON p.name=v.n GROUP BY a,n;
SELECT OBJECT_NAME(target_object_id) targetTable, s.is_enabled, predicate_type_desc,predicate_definition
FROM sys.security_predicates r JOIN sys.security_policies s ON s.object_id=r.object_id WHERE target_object_id IN (OBJECT_ID('dbo.Users'),OBJECT_ID('dbo.UserSessions'),OBJECT_ID('dbo.DesktopRememberCredentials'),OBJECT_ID('dbo.Cases'));
SELECT OBJECT_SCHEMA_NAME(m.object_id) schemaName, OBJECT_NAME(m.object_id) moduleName,
 CASE WHEN m.execute_as_principal_id=-2 THEN 1 ELSE 0 END ownerExecution,
 CASE WHEN CHARINDEX(@b,m.definition)>0 OR CHARINDEX(@c,m.definition)>0 THEN 1 ELSE 0 END reviewNameDependency,
 CONVERT(varchar(66),HASHBYTES('SHA2_256',m.definition),1) moduleDigest
FROM sys.sql_modules m WHERE CHARINDEX(@b,m.definition)>0 OR CHARINDEX(@c,m.definition)>0 OR m.definition IS NULL OR m.object_id IN (OBJECT_ID('dbo.LookupAuthenticationCredentialV1'),OBJECT_ID('dbo.ResolveDesktopRememberCredentialV2'));
SELECT o.name AS visibleObject, c.name AS visibleColumn FROM sys.objects o LEFT JOIN sys.columns c ON c.object_id=o.object_id WHERE o.is_ms_shipped=0 AND o.type IN ('U','V','P','IF','FN','TF') ORDER BY 1,2;
