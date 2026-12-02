-- @FromEnabled and @ToEnabled are supplied by the operator runner. NULL @ToEnabled means read-only.
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME()<>N'Shale' OR CONVERT(int,SERVERPROPERTY('EngineEdition'))<>5 OR USER_NAME()<>N'dbo'
 OR ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','CONTROL'),0)<>1
 OR @@TRANCOUNT<>0 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL
 OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 59833,'Fresh production owner lease required.',1;

BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @LockResult int;
 EXEC @LockResult=sys.sp_getapplock @Resource=N'AiCapabilityV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;
 IF @LockResult<0 THROW 59833,'Capability lock unavailable.',1;

 DECLARE @ProductVersion varbinary(8),@Product bit;
 SELECT @ProductVersion=RowVer,@Product=Enabled FROM dbo.AiProductCapability WITH(UPDLOCK,HOLDLOCK) WHERE Id=1;
 IF @ProductVersion IS NULL
  OR NOT EXISTS(SELECT 1 FROM dbo.AiCimdProofControlV1 WITH(UPDLOCK,HOLDLOCK) WHERE Id=1 AND Enabled=@Product)
  OR NOT EXISTS(SELECT 1 FROM dbo.AiCimdOAuthControlV1 WITH(UPDLOCK,HOLDLOCK) WHERE Id=1 AND Enabled=@Product)
  OR NOT EXISTS(SELECT 1 FROM dbo.AiExternalControlV2 WITH(UPDLOCK,HOLDLOCK) WHERE Id=1 AND Enabled=@Product)
  OR NOT EXISTS(SELECT 1 FROM dbo.AiDcrControlV3 WITH(UPDLOCK,HOLDLOCK) WHERE Id=1 AND Enabled=@Product)
  THROW 59833,'Expected a complete, uniform control set.',1;
 IF @Product<>@FromEnabled OR (@ExpectedVersion IS NOT NULL AND @ExpectedVersion<>@ProductVersion)
  THROW 59833,'Product control changed since review.',1;

 -- Only a digest of policy rows leaves SQL. No tenant, user, approval or credential rows are returned.
 DECLARE @PolicyDigest varbinary(32);
 SELECT @PolicyDigest=HASHBYTES('SHA2_256',(
  SELECT Id,ShaleClientId,Enabled,Revision,RowVer FROM dbo.TenantAiIntegrationPolicy WITH(HOLDLOCK)
  ORDER BY Id FOR JSON PATH, INCLUDE_NULL_VALUES));
 SET @PolicyDigest=COALESCE(@PolicyDigest,HASHBYTES('SHA2_256',N'[]'));
 IF @ExpectedPolicyDigest IS NOT NULL AND @ExpectedPolicyDigest<>@PolicyDigest
  THROW 59833,'Tenant policy changed since maintenance snapshot.',1;

 IF @ToEnabled IS NOT NULL
 BEGIN
  IF @ExpectedVersion IS NULL OR @ToEnabled=@FromEnabled OR @Correlation IS NULL
   THROW 59833,'Fresh reviewed control transition required.',1;
  UPDATE dbo.AiCimdProofControlV1 SET Enabled=@ToEnabled WHERE Id=1;
  UPDATE dbo.AiCimdOAuthControlV1 SET Enabled=@ToEnabled WHERE Id=1;
  UPDATE dbo.AiExternalControlV2 SET Enabled=@ToEnabled WHERE Id=1;
  UPDATE dbo.AiDcrControlV3 SET Enabled=@ToEnabled WHERE Id=1;
  UPDATE dbo.AiProductCapability SET Enabled=@ToEnabled,Revision=Revision+1,
   UpdatedAt=SYSUTCDATETIME(),UpdatedByOperator=USER_NAME()
   WHERE Id=1 AND RowVer=@ExpectedVersion;
  IF @@ROWCOUNT<>1 THROW 59833,'Product control concurrency conflict.',1;
  INSERT dbo.GlobalControlPlaneAuditLog(OperatorId,EntityType,EntityId,Action,Metadata)
   VALUES(USER_NAME(),'AI_PRODUCT_CAPABILITY',1,CASE WHEN @ToEnabled=1 THEN 'AI_ENABLED' ELSE 'AI_DISABLED' END,
    CONCAT(N'{"CORRELATION_ID":"',CONVERT(nvarchar(36),@Correlation),N'"}'));
  IF @@ROWCOUNT<>1 THROW 59833,'Product control audit unavailable.',1;
  SELECT @ProductVersion=RowVer,@Product=Enabled FROM dbo.AiProductCapability WHERE Id=1;
 END;
 COMMIT TRANSACTION;
 SELECT @Product AS Enabled,@ProductVersion AS ProductVersion,@PolicyDigest AS PolicyDigest;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
