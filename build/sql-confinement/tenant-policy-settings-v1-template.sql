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
{{ENABLE_AND_AUDIT}}
  END;

{{READBACK}}

  COMMIT TRANSACTION;
 END TRY
 BEGIN CATCH
  IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
  THROW;
 END CATCH;
END;
