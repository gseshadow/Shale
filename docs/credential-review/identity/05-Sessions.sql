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
-- Current database only. Requires complete session visibility, see runbook.
IF EXISTS (SELECT 1 FROM (VALUES (@b),(@c),(@e),(@f)) x(n)
 WHERE NOT EXISTS (SELECT 1 FROM sys.database_principals p WHERE p.name=n AND p.authentication_type=1))
 THROW 51530,'All four instance mappings are required.',1;
WITH ids AS (
 SELECT a,p.sid FROM (VALUES ('B',@b),('C',@c),('E',@e),('F',@f)) x(a,n)
 JOIN sys.database_principals p ON p.name=x.n
)
SELECT SYSUTCDATETIME() sampledUtc,i.a AS principalAlias,COUNT(s.session_id) sessions,
 COUNT(CASE WHEN s.status='running' THEN 1 END) running,
 COUNT(CASE WHEN s.open_transaction_count>0 THEN 1 END) openTransactions,
 MAX(s.login_time) newestLoginServerTime,MAX(s.last_request_start_time) lastRequestServerTime
FROM ids i LEFT JOIN sys.dm_exec_sessions s ON s.original_security_id=i.sid AND s.database_id=DB_ID() AND s.is_user_process=1
GROUP BY i.a ORDER BY i.a;
