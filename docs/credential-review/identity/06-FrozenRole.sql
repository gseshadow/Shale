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
DECLARE @commit bit=0;
SET XACT_ABORT ON;
IF USER_NAME()<>'dbo' OR USER_ID('ShaleApiRuntime140') IS NOT NULL OR USER_ID(@f) IS NULL OR USER_ID(@e) IS NULL
 OR (SELECT COUNT(*) FROM sys.database_permissions WHERE grantee_principal_id IN (USER_ID(@b),USER_ID(@c)) AND class=0 AND permission_name='CONNECT' AND state='D')<>2
 OR EXISTS(SELECT 1 FROM sys.dm_exec_sessions WHERE database_id=DB_ID() AND original_security_id IN (SELECT sid FROM sys.database_principals WHERE name IN (@b,@c)))
 THROW 51620,'Require independently verified legacy isolation, empty sessions and unused role.',1;
BEGIN TRY
 BEGIN TRANSACTION;
 CREATE ROLE ShaleApiRuntime140 AUTHORIZATION dbo;
 IF @commit=1 COMMIT ELSE ROLLBACK;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK;
 THROW;
END CATCH;
