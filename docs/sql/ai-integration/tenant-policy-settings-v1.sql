SET NOCOUNT ON; SET XACT_ABORT ON; SET ANSI_NULLS ON; SET QUOTED_IDENTIFIER ON;
IF @@TRANCOUNT<>0 THROW 59832,'Fresh owner installation lease required.',1;
BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @SettingsLockResult int;
 EXEC @SettingsLockResult=sys.sp_getapplock @Resource=N'AiSchemaV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;
 IF @SettingsLockResult<0 THROW 59832,'Settings schema lock unavailable.',1;
 EXEC @SettingsLockResult=sys.sp_getapplock @Resource=N'AiCapabilityV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;
 IF @SettingsLockResult<0 THROW 59832,'Settings capability lock unavailable.',1;
 IF OBJECT_ID(N'dbo.AiPersistentCompatibilityV1',N'P') IS NULL
  THROW 59832,'The verified until-revoked installation is required.',1;
 IF EXISTS(SELECT 1 FROM dbo.AiProductCapability WHERE Enabled<>0)
  OR EXISTS(SELECT 1 FROM dbo.AiCimdProofControlV1 WHERE Enabled<>0)
  OR EXISTS(SELECT 1 FROM dbo.AiCimdOAuthControlV1 WHERE Enabled<>0)
  OR EXISTS(SELECT 1 FROM dbo.AiExternalControlV2 WHERE Enabled<>0)
  OR EXISTS(SELECT 1 FROM dbo.AiDcrControlV3 WHERE Enabled<>0)
  THROW 59832,'Global AI controls must remain OFF during installation.',1;
 EXEC sys.sp_executesql N'CREATE PROCEDURE dbo.AiTenantPolicySettingsV1
 @WebSessionId uniqueidentifier,@Enable bit,@ExpectedRowVer varbinary(8),@CorrelationId uniqueidentifier
AS
BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR @Enable IS NULL THROW 59830,''Fresh Settings lease required.'',1;
 BEGIN TRY
  BEGIN TRANSACTION;
  EXEC dbo.AiLockV1 @Exclusive=@Enable;
  EXEC dbo.AiActorV1 @Admin=1;

  DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N''ShaleClientId'')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N''PrincipalUserId''));
  IF NOT EXISTS(SELECT 1 FROM dbo.UserSessions WITH(HOLDLOCK)
    WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@WebSessionId AND ClientType=''WEB''
    AND RevokedAt IS NULL AND ExpiresAt>SYSUTCDATETIME()) THROW 59831,''Current WEB session required.'',1;

  IF @Enable=1 AND NOT EXISTS(SELECT 1 FROM dbo.TenantAiIntegrationPolicy WHERE ShaleClientId=@t AND Enabled=1)
  BEGIN
   DECLARE @Enabled bit=1,@now datetime2(7)=SYSUTCDATETIME(),@id bigint;
   IF @CorrelationId IS NULL THROW 58406,''AI correlation required.'',1;
   SELECT @id=Id FROM dbo.TenantAiIntegrationPolicy WHERE ShaleClientId=@t;
   IF @id IS NULL
   BEGIN
    IF @ExpectedRowVer IS NOT NULL THROW 58407,''AI concurrency conflict.'',1;
    INSERT dbo.TenantAiIntegrationPolicy(ShaleClientId,Enabled,UpdatedByUserId) VALUES(@t,@Enabled,@u);
    SET @id=SCOPE_IDENTITY();
   END
   ELSE BEGIN
    UPDATE dbo.TenantAiIntegrationPolicy SET Enabled=@Enabled,Revision=Revision+1,UpdatedAt=@now,UpdatedByUserId=@u
    WHERE Id=@id AND ShaleClientId=@t AND RowVer=@ExpectedRowVer;
    IF @@ROWCOUNT<>1 THROW 58407,''AI concurrency conflict.'',1;
   END;
   INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,CorrelationId,Source,Metadata)
   VALUES(@t,@u,''TENANT_AI_POLICY'',@id,''UPDATED'',@CorrelationId,''SHALE_SERVICE'',CONCAT(N''{"ACTIVE":'',CASE WHEN @Enabled=1 THEN N''true'' ELSE N''false'' END,N''}''));
   IF @@ROWCOUNT<>1 THROW 58405,''AI audit unavailable.'',1;
  END;

  SELECT COALESCE(p.Enabled,CONVERT(bit,0)) Enabled,p.RowVer FROM (SELECT 1 AS OneRow) seed
  LEFT JOIN dbo.TenantAiIntegrationPolicy p ON p.ShaleClientId=TRY_CONVERT(int,SESSION_CONTEXT(N''ShaleClientId''));

  COMMIT TRANSACTION;
 END TRY
 BEGIN CATCH
  IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
  THROW;
 END CATCH;
END;';
 CREATE ROLE AiTenantPolicySettingsRoleV1 AUTHORIZATION dbo;
 GRANT EXECUTE ON dbo.AiTenantPolicySettingsV1 TO AiTenantPolicySettingsRoleV1;

/* Read-only supplemental attestation for the Settings capability. */
DECLARE @SettingsModule int=OBJECT_ID(N'dbo.AiTenantPolicySettingsV1',N'P'),
 @SettingsRole int=DATABASE_PRINCIPAL_ID(N'AiTenantPolicySettingsRoleV1');

IF ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','VIEW DEFINITION'),0)<>1
 OR NOT EXISTS(SELECT 1 FROM sys.sql_modules m JOIN sys.objects o ON o.object_id=m.object_id
  JOIN sys.schemas s ON s.schema_id=o.schema_id
  WHERE m.object_id=@SettingsModule AND COALESCE(o.principal_id,s.principal_id)=1
  AND m.uses_ansi_nulls=1 AND m.uses_quoted_identifier=1 AND m.execute_as_principal_id IS NULL
  AND HASHBYTES('SHA2_256',m.definition) IN(0x8bcf48c01e18952f3dc886e3524c8ede89767118b308d8a22043753df1769c36,0x41b82df212f11818ba46daf70ca7e45ffb019a2b8963f537fe9ace794277b907))
 OR EXISTS(SELECT 1 FROM sys.crypt_properties WHERE major_id=@SettingsModule)
 OR NOT EXISTS(SELECT 1 FROM sys.database_principals WHERE principal_id=@SettingsRole AND type='R' AND owning_principal_id=1)
 OR NOT EXISTS(SELECT 1 FROM sys.database_permissions WHERE grantee_principal_id=@SettingsRole AND major_id=@SettingsModule
  AND class=1 AND minor_id=0 AND permission_name='EXECUTE' AND state='G' AND grantor_principal_id=1)
 OR EXISTS(SELECT 1 FROM sys.database_permissions WHERE (grantee_principal_id=@SettingsRole OR class=1 AND major_id=@SettingsModule)
  AND NOT(grantee_principal_id=@SettingsRole AND major_id=@SettingsModule AND class=1 AND minor_id=0
   AND permission_name='EXECUTE' AND state='G' AND grantor_principal_id=1))
 THROW 59832,'Tenant policy Settings module or grant drift.',1;

DECLARE @SettingsMembers table(Id int PRIMARY KEY);
INSERT @SettingsMembers SELECT member_principal_id FROM sys.database_role_members WHERE role_principal_id=@SettingsRole;
IF EXISTS(SELECT 1 FROM @SettingsMembers a JOIN sys.database_principals p ON p.principal_id=a.Id
  WHERE p.type<>'S' OR p.principal_id<=4 OR (CONVERT(int,SERVERPROPERTY('EngineEdition'))=5 AND p.authentication_type<>2))
 OR EXISTS(SELECT 1 FROM sys.database_role_members r JOIN @SettingsMembers a ON a.Id=r.member_principal_id WHERE r.role_principal_id<>@SettingsRole)
 OR EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id=@SettingsRole)
 OR EXISTS(SELECT 1 FROM sys.database_permissions p JOIN @SettingsMembers a ON a.Id=p.grantee_principal_id
  WHERE NOT(p.class=0 AND p.permission_name='CONNECT' AND p.state='G'))
 THROW 59832,'Tenant policy Settings role membership drift.',1;

INSERT @SettingsMembers VALUES(@SettingsRole);
IF EXISTS(SELECT 1 FROM sys.schemas WHERE principal_id IN(SELECT Id FROM @SettingsMembers))
 OR EXISTS(SELECT 1 FROM sys.objects WHERE principal_id IN(SELECT Id FROM @SettingsMembers))
 OR EXISTS(SELECT 1 FROM sys.database_principals WHERE owning_principal_id IN(SELECT Id FROM @SettingsMembers))
 OR EXISTS(SELECT 1 FROM sys.types WHERE is_user_defined=1 AND principal_id IN(SELECT Id FROM @SettingsMembers))
 OR EXISTS(SELECT 1 FROM sys.certificates WHERE principal_id IN(SELECT Id FROM @SettingsMembers))
 OR EXISTS(SELECT 1 FROM sys.asymmetric_keys WHERE principal_id IN(SELECT Id FROM @SettingsMembers))
 OR EXISTS(SELECT 1 FROM sys.assemblies WHERE principal_id IN(SELECT Id FROM @SettingsMembers))
 THROW 59832,'Tenant policy Settings ownership drift.',1;

 COMMIT TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
