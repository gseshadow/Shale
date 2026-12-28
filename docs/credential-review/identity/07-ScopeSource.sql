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
-- Read-only source attribution. Role IDs allow private DBA correlation.
;WITH paths AS (
 SELECT CAST(USER_ID(@c) AS int) AS id,0 AS depth
 UNION ALL SELECT CAST(USER_ID('public') AS int),0
 UNION ALL SELECT r.role_principal_id,depth+1 FROM paths p JOIN sys.database_role_members r ON r.member_principal_id=p.id
)
SELECT DISTINCT CASE p.id WHEN USER_ID(@c) THEN 'DB-C direct' WHEN USER_ID('public') THEN 'public'
 WHEN USER_ID('shale_runtime_role') THEN 'legacy runtime role' WHEN USER_ID('ShaleRuntimeHashFenceV1') THEN 'runtime fence'
 ELSE 'other inherited role' END AS via,p.id AS localId,u.is_fixed_role,dp.state_desc,dp.permission_name,
 CASE WHEN dp.class=0 THEN 'database' WHEN dp.class=3 THEN IIF(dp.major_id=SCHEMA_ID('dbo'),'dbo','other schema') END scopeName
FROM paths p JOIN sys.database_principals u ON u.principal_id=p.id LEFT JOIN sys.database_permissions dp
 ON dp.grantee_principal_id=p.id AND dp.class IN (0,3) ORDER BY 1,2;
SELECT o.name, o.type_desc, IIF(m.execute_as_principal_id=-2 AND COALESCE(o.principal_id,s.principal_id)=USER_ID('dbo'),1,0) ownerBound,
 CONVERT(varchar(66),HASHBYTES('SHA2_256',m.definition),1) moduleDigest
FROM sys.objects o JOIN sys.schemas s ON s.schema_id=o.schema_id JOIN sys.sql_modules m ON m.object_id=o.object_id
WHERE s.name='dbo' AND o.name IN ('LookupAuthenticationCredentialV1','ResolveDesktopRememberCredentialV2');
