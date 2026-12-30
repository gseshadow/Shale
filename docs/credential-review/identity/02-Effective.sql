SET NOCOUNT ON;
SET LOCK_TIMEOUT 5000;
DECLARE @db sysname=N'CHANGE_DB', @host sysname=N'CHANGE_SERVER';
IF @db=N'CHANGE_DB' OR @host=N'CHANGE_SERVER' OR DB_NAME()<>@db OR ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')),N'')<>@host
 OR DB_NAME() IN ('master','tempdb','model','msdb') OR @@TRANCOUNT<>0 OR (@@OPTIONS & 2)=2
 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 51500,'Use a fresh unscoped connection on the approved server and database.',1;
DECLARE @expected sysname=N'CHANGE_USER';
IF @expected LIKE 'CHANGE%' OR USER_NAME()<>@expected THROW 51502,'Unexpected database principal.',1;
SELECT permission_name FROM sys.fn_my_permissions(NULL,'DATABASE');
SELECT s.name AS schemaName,p.permission_name FROM sys.schemas s CROSS APPLY sys.fn_my_permissions(QUOTENAME(s.name),'SCHEMA') p WHERE s.name NOT IN ('sys','INFORMATION_SCHEMA');
SELECT s.name AS schemaName,o.name AS objectName,p.subentity_name AS columnName,p.permission_name
FROM sys.objects o JOIN sys.schemas s ON s.schema_id=o.schema_id
CROSS APPLY sys.fn_my_permissions(QUOTENAME(s.name)+'.'+QUOTENAME(o.name),'OBJECT') p
WHERE o.is_ms_shipped=0 AND o.type IN ('U','V','P','IF','FN','TF') ORDER BY 1,2,3,4;
SELECT n,IS_MEMBER(n) AS membership FROM (VALUES ('db_owner'),('db_datareader'),('db_datawriter'),('db_securityadmin'),('ShaleAdmins'),('shale_runtime_role'),('ShaleRuntimeHashFenceV1'),('ShaleAuthTableFenceV1')) r(n);
SELECT o,op,HAS_PERMS_BY_NAME('dbo.'+o,'OBJECT',op) AS effective FROM (VALUES
 ('LookupAuthenticationCredentialV1','EXECUTE'),('ResolveDesktopRememberCredentialV2','EXECUTE'),('ResolveDesktopRememberCredential','EXECUTE'),
 ('CaseParties','DELETE'),('MaterialCustodyEvents','INSERT'),('Users','INSERT'),('DesktopRememberCredentials','SELECT'),('ParticipantRelease','SELECT'),('ParticipantRelease','UPDATE'),('DirectoryReceipts','UPDATE')) v(o,op);
SELECT c,HAS_PERMS_BY_NAME('dbo.Users','OBJECT','SELECT',c,'COLUMN') canRead,
HAS_PERMS_BY_NAME('dbo.Users','OBJECT','UPDATE',c,'COLUMN') canWrite
FROM (VALUES ('password_hash'),('password_salt'),('password_iters'),('password_alg'),('email'),('organization_id')) v(c);
