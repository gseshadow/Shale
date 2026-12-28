SET NOCOUNT ON;
SET LOCK_TIMEOUT 5000;
DECLARE @db sysname=N'CHANGE_DB', @host sysname=N'CHANGE_SERVER';
IF @db=N'CHANGE_DB' OR @host=N'CHANGE_SERVER' OR DB_NAME()<>@db OR ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')),N'')<>@host
 OR DB_NAME() IN ('master','tempdb','model','msdb') OR @@TRANCOUNT<>0 OR (@@OPTIONS & 2)=2
 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 51500,'Use a fresh unscoped connection on the approved server and database.',1;
-- Optional, approved insert-only catalog window. Never execute as part of normal provisioning.
SET XACT_ABORT ON;
DECLARE @f sysname=N'CHANGE_F', @sidF varbinary(85)=NULL, @action varchar(8)='HOLD', @commit bit=0;
IF @f LIKE 'CHANGE%' OR @action NOT IN ('OPEN','CLOSE') OR USER_NAME()<>'dbo'
 OR NOT EXISTS(SELECT 1 FROM sys.database_principals WHERE name=@f AND type='S' AND authentication_type=1 AND sid=@sidF)
 OR NOT EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id=USER_ID(@f) AND role_principal_id=USER_ID('ShaleRuntimeHashFenceV1'))
 OR EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id=USER_ID(@f) AND role_principal_id=USER_ID('shale_runtime_role'))
 THROW 51630,'Check replacement runtime SID, role and action.',1;
BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @tables TABLE(n sysname);
 INSERT @tables VALUES('ApplicationReleases'),('ApplicationReleaseItems'),('GlobalControlPlaneAuditLog');
 IF EXISTS(SELECT 1 FROM @tables WHERE OBJECT_ID('dbo.'+n,'U') IS NULL)
 OR EXISTS(SELECT 1 FROM sys.database_permissions p JOIN @tables t ON OBJECT_ID('dbo.'+t.n)=p.major_id
 WHERE p.class=1 AND p.grantee_principal_id=USER_ID(@f) AND p.permission_name IN ('INSERT','UPDATE','DELETE') AND
 (@action='OPEN' OR p.permission_name<>'INSERT' OR p.minor_id<>0 OR p.state<>'G' OR p.grantor_principal_id<>USER_ID('dbo')))
 OR (@action='CLOSE' AND (SELECT COUNT(*) FROM sys.database_permissions p JOIN @tables t ON OBJECT_ID('dbo.'+t.n)=p.major_id
 WHERE p.class=1 AND p.grantee_principal_id=USER_ID(@f) AND p.permission_name='INSERT')<>3)
 THROW 51631,'Catalog ACL mismatch. Reconcile before proceeding.',1;
 DECLARE @sql nvarchar(max);
 SELECT @sql=STRING_AGG(CONVERT(nvarchar(max),IIF(@action='OPEN','GRANT','REVOKE')+' INSERT ON dbo.'+QUOTENAME(n)+IIF(@action='OPEN',' TO ',' FROM ')+QUOTENAME(@f)+';'),N'') FROM @tables;
 EXEC sys.sp_executesql @sql;
 IF @commit=1 COMMIT ELSE ROLLBACK;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK;
 THROW;
END CATCH;
