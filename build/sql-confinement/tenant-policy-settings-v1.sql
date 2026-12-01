CREATE PROCEDURE dbo.AiTenantPolicySettingsV1
 @WebSessionId uniqueidentifier,@Enable bit,@ExpectedRowVer varbinary(8),@CorrelationId uniqueidentifier
AS
BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR @Enable IS NULL THROW 59830,'Fresh Settings lease required.',1;
 BEGIN TRY
  BEGIN TRANSACTION;
  EXEC dbo.AiLockV1 @Exclusive=@Enable;
  EXEC dbo.AiActorV1 @Admin=1;

  DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId'));
  IF NOT EXISTS(SELECT 1 FROM dbo.UserSessions WITH(HOLDLOCK)
    WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@WebSessionId AND ClientType='WEB'
    AND RevokedAt IS NULL AND ExpiresAt>SYSUTCDATETIME()) THROW 59831,'Current WEB session required.',1;

  IF @Enable=1 AND NOT EXISTS(SELECT 1 FROM dbo.TenantAiIntegrationPolicy WHERE ShaleClientId=@t AND Enabled=1)
  BEGIN
   DECLARE @Enabled bit=1,@now datetime2(7)=SYSUTCDATETIME(),@id bigint;
   IF @CorrelationId IS NULL THROW 58406,'AI correlation required.',1;
   SELECT @id=Id FROM dbo.TenantAiIntegrationPolicy WHERE ShaleClientId=@t;
   IF @id IS NULL
   BEGIN
    IF @ExpectedRowVer IS NOT NULL THROW 58407,'AI concurrency conflict.',1;
    INSERT dbo.TenantAiIntegrationPolicy(ShaleClientId,Enabled,UpdatedByUserId) VALUES(@t,@Enabled,@u);
    SET @id=SCOPE_IDENTITY();
   END
   ELSE BEGIN
    UPDATE dbo.TenantAiIntegrationPolicy SET Enabled=@Enabled,Revision=Revision+1,UpdatedAt=@now,UpdatedByUserId=@u
    WHERE Id=@id AND ShaleClientId=@t AND RowVer=@ExpectedRowVer;
    IF @@ROWCOUNT<>1 THROW 58407,'AI concurrency conflict.',1;
   END;
   INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,CorrelationId,Source,Metadata)
   VALUES(@t,@u,'TENANT_AI_POLICY',@id,'UPDATED',@CorrelationId,'SHALE_SERVICE',CONCAT(N'{"ACTIVE":',CASE WHEN @Enabled=1 THEN N'true' ELSE N'false' END,N'}'));
   IF @@ROWCOUNT<>1 THROW 58405,'AI audit unavailable.',1;
  END;

  SELECT COALESCE(p.Enabled,CONVERT(bit,0)) Enabled,p.RowVer FROM (SELECT 1 AS OneRow) seed
  LEFT JOIN dbo.TenantAiIntegrationPolicy p ON p.ShaleClientId=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId'));

  COMMIT TRANSACTION;
 END TRY
 BEGIN CATCH
  IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
  THROW;
 END CATCH;
END;
