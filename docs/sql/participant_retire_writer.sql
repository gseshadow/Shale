-- Run once per dedicated old database user, after stopping ingress and jobs.
-- Edit the NULL placeholders in a reviewed copy. Requires full session visibility.
-- No password changes, server-wide login changes, or automatic session termination.
SET XACT_ABORT ON;
DECLARE @target sysname=NULL, @legacy sysname=NULL, @apply bit=0;
IF @target IS NULL OR @target<>DB_NAME() OR ISNULL(IS_MEMBER('db_owner'),0)<>1
 THROW 51830,'Confirm target and maintenance authority.',1;
DECLARE @sid varbinary(85)=(SELECT sid FROM sys.database_principals WHERE name=@legacy
 AND type IN ('S','E','U') AND principal_id>4);
IF @sid IS NULL OR @sid=SUSER_SID() OR @legacy=USER_NAME() OR IS_ROLEMEMBER('db_owner',@legacy)<>0
 OR IS_SRVROLEMEMBER('sysadmin',SUSER_SNAME(@sid))=1
 THROW 51831,'A separate nonprivileged application identity is required.',1;
IF @apply=1
BEGIN
 DECLARE @sql nvarchar(max)=N'DENY CONNECT, SELECT, INSERT, UPDATE, DELETE, EXECUTE TO '+QUOTENAME(@legacy);
 EXEC sys.sp_executesql @sql;
END;
SELECT permission_name,state_desc FROM sys.database_permissions
 WHERE class=0 AND grantee_principal_id=USER_ID(@legacy);
-- Stop and drain every matching connection, including idle pooled sessions.
SELECT session_id,login_time,status,open_transaction_count,database_id
 FROM sys.dm_exec_sessions WHERE is_user_process=1 AND (security_id=@sid OR original_security_id=@sid);
IF @apply=0 THROW 51832,'Preview only. No access was retired.',1;
IF EXISTS(SELECT 1 FROM sys.dm_exec_sessions WHERE is_user_process=1
 AND (security_id=@sid OR original_security_id=@sid))
 THROW 51833,'Access denied. Drain old sessions and rerun verification before DDL.',1;
