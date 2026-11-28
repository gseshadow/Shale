DECLARE @ProvisionApproved bit=0;
DECLARE @NewUsers table(UserName sysname PRIMARY KEY, RoleName sysname NULL, Secret nvarchar(128) NULL);
INSERT @NewUsers VALUES
(N'shale_prod_ai_persistent_case_v1',N'AiPersistentCaseRuntimeV1',NULL),
(N'shale_prod_ai_persistent_issuer_v1',N'AiPersistentOAuthIssuerV1',NULL),
(N'shale_prod_ai_persistent_resolver_v1',N'AiPersistentOAuthResolverV1',NULL),
(N'shale_prod_ai_persistent_connections_v1',N'AiPersistentConnectionUserV1',NULL),
(N'shale_prod_ai_persistent_browser_v1',N'AiPersistentOAuthBrowserV1',NULL),
(N'shale_prod_ai_persistent_onboarding_v1',N'AiPersistentOnboardingV1',NULL),
(N'shale_prod_ai_persistent_approval_v1',N'AiPersistentApplicationTenantV1',NULL);
IF @ProvisionApproved<>1 OR (SELECT COUNT(*) FROM @NewUsers)<>7
 OR EXISTS(SELECT 1 FROM @NewUsers WHERE Secret IS NULL OR LEN(Secret)<20)
 OR (SELECT COUNT(DISTINCT CONVERT(varbinary(256),Secret)) FROM @NewUsers)<>7
 THROW 59805,'STOP: explicit approval and 7 unique independent secrets required.',1;
IF EXISTS(SELECT 1 FROM @NewUsers n JOIN sys.database_principals p ON p.name COLLATE Latin1_General_100_BIN2=n.UserName COLLATE Latin1_General_100_BIN2)
 OR EXISTS(SELECT 1 FROM @NewUsers WHERE RoleName IS NOT NULL AND DATABASE_PRINCIPAL_ID(RoleName) IS NULL)
 THROW 59805,'STOP: existing user or missing role; no adoption/regrant.',1;
SET XACT_ABORT ON;
BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @UserName sysname,@RoleName sysname,@Secret nvarchar(128),@UserSql nvarchar(max);
 DECLARE NewUsers CURSOR LOCAL FAST_FORWARD FOR SELECT UserName,RoleName,Secret FROM @NewUsers;
 OPEN NewUsers; FETCH NEXT FROM NewUsers INTO @UserName,@RoleName,@Secret;
 WHILE @@FETCH_STATUS=0
 BEGIN
  SET @UserSql=N'CREATE USER '+QUOTENAME(@UserName)+N' WITH PASSWORD=N'''+REPLACE(@Secret,N'''',N'''''')+N''';';
  EXEC sys.sp_executesql @UserSql;
  IF @RoleName IS NOT NULL
  BEGIN
   SET @UserSql=N'ALTER ROLE '+QUOTENAME(@RoleName)+N' ADD MEMBER '+QUOTENAME(@UserName)+N';';
   EXEC sys.sp_executesql @UserSql;
  END;
  FETCH NEXT FROM NewUsers INTO @UserName,@RoleName,@Secret;
 END;
 CLOSE NewUsers; DEALLOCATE NewUsers;
 IF (SELECT COUNT(*) FROM sys.database_principals p JOIN @NewUsers n ON p.name COLLATE Latin1_General_100_BIN2=n.UserName COLLATE Latin1_General_100_BIN2
 WHERE p.type='S' AND p.authentication_type=2 AND p.owning_principal_id IS NULL)<>7
 OR (SELECT COUNT(DISTINCT p.sid) FROM sys.database_principals p JOIN @NewUsers n ON p.name COLLATE Latin1_General_100_BIN2=n.UserName COLLATE Latin1_General_100_BIN2)<>7
 THROW 59805,'STOP: expected 7 distinct contained SQL principals.',1;
 COMMIT;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK;
 THROW;
END CATCH;


