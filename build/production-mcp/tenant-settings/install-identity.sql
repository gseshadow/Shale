-- @SettingsPassword is a memory-only parameter from the private operator runner.
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME()<>N'Shale' OR CONVERT(int,SERVERPROPERTY('EngineEdition'))<>5 OR USER_NAME()<>N'dbo'
 OR ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','CONTROL'),0)<>1
 OR @@TRANCOUNT<>0 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL
 OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 59834,'Fresh production owner lease required.',1;
IF @SettingsPassword IS NULL OR LEN(@SettingsPassword)<>68
 OR LEFT(@SettingsPassword,4) COLLATE Latin1_General_100_BIN2<>N'A!a1'
 OR SUBSTRING(@SettingsPassword,5,64) COLLATE Latin1_General_100_BIN2 LIKE N'%[^A-Za-z0-9+/]%'
 THROW 59834,'Generated Settings credential required.',1;
BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @LockResult int;
 EXEC @LockResult=sys.sp_getapplock @Resource=N'AiSchemaV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;
 IF @LockResult<0 THROW 59834,'Schema lock unavailable.',1;
 EXEC @LockResult=sys.sp_getapplock @Resource=N'AiCapabilityV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;
 IF @LockResult<0 THROW 59834,'Capability lock unavailable.',1;
 IF NOT EXISTS(SELECT 1 FROM dbo.AiProductCapability WHERE Id=1 AND Enabled=0)
  OR NOT EXISTS(SELECT 1 FROM dbo.AiCimdProofControlV1 WHERE Id=1 AND Enabled=0)
  OR NOT EXISTS(SELECT 1 FROM dbo.AiCimdOAuthControlV1 WHERE Id=1 AND Enabled=0)
  OR NOT EXISTS(SELECT 1 FROM dbo.AiExternalControlV2 WHERE Id=1 AND Enabled=0)
  OR NOT EXISTS(SELECT 1 FROM dbo.AiDcrControlV3 WHERE Id=1 AND Enabled=0)
  THROW 59834,'All global AI controls must be OFF.',1;
 IF DATABASE_PRINCIPAL_ID(N'shale_prod_ai_tenant_policy_settings_v1') IS NOT NULL
  OR EXISTS(SELECT 1 FROM sys.database_role_members
   WHERE role_principal_id=DATABASE_PRINCIPAL_ID(N'AiTenantPolicySettingsRoleV1'))
  THROW 59834,'New exclusive Settings identity required.',1;
 DECLARE @CreateUser nvarchar(400)=N'CREATE USER [shale_prod_ai_tenant_policy_settings_v1] WITH PASSWORD='
  +QUOTENAME(@SettingsPassword,'''')+N', DEFAULT_SCHEMA=[dbo];';
 EXEC sys.sp_executesql @CreateUser;
 ALTER ROLE AiTenantPolicySettingsRoleV1 ADD MEMBER shale_prod_ai_tenant_policy_settings_v1;
 -- The checked-in supplemental verifier is inserted here by the runner, inside this transaction.
 /* SETTINGS_CATALOG_VERIFICATION */
 COMMIT TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
