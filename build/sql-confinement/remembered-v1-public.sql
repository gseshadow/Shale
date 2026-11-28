/* Public remembered issuer/management roots. All transactions are SQL-owned. */
CREATE PROCEDURE dbo.AiRememberedMintLeafV1 @ConnectionId uniqueidentifier,@AccessHash varbinary(max),@CorrelationId uniqueidentifier,
 @IssuedAt datetime2(7) OUTPUT,@AccessExpiresAt datetime2(7) OUTPUT,@ScopeMask tinyint OUTPUT
AS BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 IF @@TRANCOUNT<>1 OR @AccessHash IS NULL OR DATALENGTH(@AccessHash)<>32 OR @CorrelationId IS NULL THROW 58702,'Credential unavailable.',1;
 DECLARE @deadline datetime2(7),@t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),
 @integration uniqueidentifier,@key uniqueidentifier,@client varchar(64),@issuer nvarchar(256),@resource nvarchar(256),@generation int,@parent bigint,@revision bigint;
 EXEC dbo.AiRememberedRequireAuthorityV1 @ConnectionId,1,@ScopeMask OUTPUT,@deadline OUTPUT;
 SELECT @integration=r.IntegrationId,@generation=r.RefreshGeneration,@key=f.CredentialId,@client=f.ClientId,@issuer=f.Issuer,@resource=f.Resource,@parent=g.Id
 FROM dbo.AiRememberedConnectionV1 r JOIN dbo.AiCimdFamilyV1 f ON f.ShaleClientId=r.ShaleClientId AND f.SessionId=r.OriginalSessionId AND f.GrantId=r.OriginalGrantId AND f.UserId=r.UserId AND f.IntegrationId=r.IntegrationId
 JOIN dbo.AiDelegationGrant g ON g.ShaleClientId=r.ShaleClientId AND g.GrantId=r.OriginalGrantId AND g.UserId=r.UserId AND g.IntegrationId=r.IntegrationId
 WHERE r.ShaleClientId=@t AND r.UserId=@u AND r.ConnectionId=@ConnectionId AND r.RevokedAt IS NULL;
 SELECT @revision=Revision FROM dbo.AiProductCapability WITH(HOLDLOCK) WHERE Id=1 AND Enabled=1;
 SET @IssuedAt=SYSUTCDATETIME();
 IF @parent IS NULL OR @revision IS NULL OR @deadline<=@IssuedAt THROW 58702,'Credential unavailable.',1;
 DECLARE @grant uniqueidentifier=NEWID(),@session uniqueidentifier=NEWID(),@grantExpiry datetime2(7)=DATEADD(hour,1,@IssuedAt);
 IF @deadline<@grantExpiry SET @grantExpiry=@deadline;
 SET @AccessExpiresAt=DATEADD(minute,5,@IssuedAt);IF @grantExpiry<@AccessExpiresAt SET @AccessExpiresAt=@grantExpiry;
 INSERT dbo.AiDelegationGrant(ShaleClientId,IntegrationId,UserId,GrantId,ScopeMask,ConsentedAt,ExpiresAt)
 VALUES(@t,@integration,@u,@grant,@ScopeMask,@IssuedAt,@grantExpiry);
 DECLARE @grantRow bigint=SCOPE_IDENTITY();
 INSERT dbo.AiDelegatedSession(ShaleClientId,IntegrationId,UserId,GrantId,SessionId,CredentialId,ScopeMask,IssuedAt,ExpiresAt,IdleExpiresAt,RefreshGeneration,TransactionId,ClientId,Issuer,Resource,ConsentAt,CapabilityRevision)
 VALUES(@t,@integration,@u,@grant,@session,@key,@ScopeMask,@IssuedAt,@grantExpiry,@grantExpiry,@generation,NULL,@client,@issuer,@resource,@IssuedAt,@revision);
 DECLARE @sessionRow bigint=SCOPE_IDENTITY();
 INSERT dbo.AiRememberedLeafV1(ShaleClientId,SessionId,GrantId,IntegrationId,UserId,ConnectionId) VALUES(@t,@session,@grant,@integration,@u,@ConnectionId);
 INSERT dbo.AiRememberedAccessV1(ShaleClientId,IntegrationId,UserId,GrantId,SessionId,CredentialHash,Kind,ScopeMask,Generation,IssuedAt,ExpiresAt)
 VALUES(@t,@integration,@u,@grant,@session,@AccessHash,'ACCESS',@ScopeMask,@generation,@IssuedAt,@AccessExpiresAt);
 INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,ParentEntityType,ParentEntityId,CorrelationId,Source,Metadata)
 VALUES(@t,@u,'AI_DELEGATION_GRANT',@grantRow,'CREATED','AI_DELEGATION_GRANT',@parent,@CorrelationId,'SHALE_SERVICE',CONCAT(N'{"AI_SCOPE_MASK":',@ScopeMask,N'}')),
 (@t,@u,'AI_DELEGATED_SESSION',@sessionRow,'CREATED','AI_DELEGATION_GRANT',@grantRow,@CorrelationId,'SHALE_SERVICE',CONCAT(N'{"AI_SCOPE_MASK":',@ScopeMask,N'}'));
 IF @@ROWCOUNT<>2 THROW 58703,'Delegation audit unavailable.',1;
 IF @AccessExpiresAt<=SYSUTCDATETIME() THROW 58702,'Credential unavailable.',1;
END;
GO
/* Client proof and one-use assertion are repeated in the consuming transaction. */
CREATE PROCEDURE dbo.AiRememberedValidateRefreshClientV1 @ConnectionId uniqueidentifier,@KeyId uniqueidentifier,@JtiHash varbinary(max),
 @AssertionIssuedAt datetime2(7),@AssertionExpiresAt datetime2(7)
AS BEGIN
 SET NOCOUNT ON;
 IF @@TRANCOUNT<>1 THROW 58702,'Client unavailable.',1;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),
 @application uniqueidentifier,@revision bigint,@integration uniqueidentifier,@key uniqueidentifier,@method varchar(16),@kid nvarchar(128),@now datetime2(7)=SYSUTCDATETIME();
 SELECT @application=f.ApplicationId,@revision=f.ApplicationRevision,@integration=r.IntegrationId,@key=f.CredentialId,@method=f.AuthMethod
 FROM dbo.AiRememberedConnectionV1 r JOIN dbo.AiCimdFamilyV1 f ON f.ShaleClientId=r.ShaleClientId AND f.SessionId=r.OriginalSessionId AND f.GrantId=r.OriginalGrantId AND f.UserId=r.UserId AND f.IntegrationId=r.IntegrationId
 WHERE r.ShaleClientId=@t AND r.UserId=@u AND r.ConnectionId=@ConnectionId;
 IF @method='none' AND @key IS NULL AND @KeyId IS NULL AND @JtiHash IS NULL AND @AssertionIssuedAt IS NULL AND @AssertionExpiresAt IS NULL RETURN;
 IF @method IS NULL OR @method<>'private_key_jwt' OR @key IS NULL OR @KeyId IS NULL OR @KeyId<>@key OR @JtiHash IS NULL OR DATALENGTH(@JtiHash)<>32
 OR @AssertionIssuedAt IS NULL OR @AssertionExpiresAt IS NULL OR @AssertionIssuedAt>@now OR @AssertionExpiresAt<=@now OR @AssertionExpiresAt<=@AssertionIssuedAt OR @AssertionExpiresAt>DATEADD(second,60,@AssertionIssuedAt)
 OR NOT EXISTS(SELECT 1 FROM dbo.AiIntegrationClientKey WITH(HOLDLOCK) WHERE ShaleClientId=@t AND IntegrationId=@integration AND CredentialId=@key AND RevokedAt IS NULL AND ValidFrom<=@now AND ExpiresAt>@now)
 THROW 58702,'Client unavailable.',1;
 SELECT @kid=Kid FROM dbo.AiCimdKeyBindingV1 WHERE ShaleClientId=@t AND ApplicationId=@application AND ApplicationRevision=@revision AND IntegrationId=@integration AND CredentialId=@KeyId;
 IF @kid IS NULL THROW 58702,'Client unavailable.',1;
 EXEC dbo.AiExternalReserveAssertionV2 @application,@revision,@kid,@JtiHash,@AssertionIssuedAt,@AssertionExpiresAt;
 DELETE TOP(256) FROM dbo.AiCimdAssertionReplayV1 WHERE ShaleClientId=@t AND ExpiresAt<=@now;
 INSERT dbo.AiCimdAssertionReplayV1(ShaleClientId,IntegrationId,CredentialId,JtiHash,AcceptedAt,ExpiresAt) VALUES(@t,@integration,@key,@JtiHash,@now,@AssertionExpiresAt);
END;
GO
CREATE PROCEDURE dbo.AiRememberedRefreshTokensV1 @Hash varbinary(max),@ClientId nvarchar(max),@Issuer nvarchar(max),@Resource nvarchar(max),@KeyId uniqueidentifier,
 @JtiHash varbinary(max),@AssertionIssuedAt datetime2(7),@AssertionExpiresAt datetime2(7),@AccessHash varbinary(max),@RefreshHash varbinary(max),@CorrelationId uniqueidentifier
AS BEGIN
 SET NOCOUNT ON;SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR @Hash IS NULL OR DATALENGTH(@Hash)<>32 OR @AccessHash IS NULL OR DATALENGTH(@AccessHash)<>32
 OR @RefreshHash IS NULL OR DATALENGTH(@RefreshHash)<>32 OR @Hash=@AccessHash OR @Hash=@RefreshHash OR @AccessHash=@RefreshHash OR @CorrelationId IS NULL THROW 58702,'Credential unavailable.',1;
 BEGIN TRY BEGIN TRANSACTION;EXEC dbo.AiLockV1;EXEC dbo.AiActorV1;EXEC dbo.AiEnabledV1;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),@root uniqueidentifier;
 SELECT @root=r.ConnectionId FROM dbo.AiRememberedRefreshV1 c JOIN dbo.AiRememberedConnectionV1 r ON r.ShaleClientId=c.ShaleClientId AND r.ConnectionId=c.ConnectionId
 JOIN dbo.AiCimdFamilyV1 f ON f.ShaleClientId=r.ShaleClientId AND f.SessionId=r.OriginalSessionId AND f.GrantId=r.OriginalGrantId AND f.IntegrationId=r.IntegrationId AND f.UserId=r.UserId
 WHERE c.CredentialHash=@Hash AND r.ShaleClientId=@t AND r.UserId=@u
 AND f.ExternalClientId=@ClientId COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.ExternalClientId)=DATALENGTH(@ClientId)
 AND f.Issuer=@Issuer COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Issuer)=DATALENGTH(@Issuer)
 AND f.Resource=@Resource COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Resource)=DATALENGTH(@Resource);
 IF @root IS NULL THROW 58702,'Credential unavailable.',1;
 EXEC dbo.AiRememberedValidateRefreshClientV1 @root,@KeyId,@JtiHash,@AssertionIssuedAt,@AssertionExpiresAt;
 DECLARE @rotated table(Denied bit,ConnectionId uniqueidentifier,IssuedAt datetime2(7),AuthorityDeadline datetime2(7));
 INSERT @rotated EXEC dbo.AiRememberedRotateRefreshV1 @Hash,@RefreshHash,@ClientId,@Issuer,@Resource,@CorrelationId;
 IF (SELECT COUNT(*) FROM @rotated)<>1 THROW 58702,'Credential unavailable.',1;
 IF EXISTS(SELECT 1 FROM @rotated WHERE Denied=1) BEGIN COMMIT;SELECT CAST(1 AS bit) Denied;RETURN;END;
 DECLARE @issued datetime2(7),@expiry datetime2(7),@scope tinyint;
 EXEC dbo.AiRememberedMintLeafV1 @root,@AccessHash,@CorrelationId,@issued OUTPUT,@expiry OUTPUT,@scope OUTPUT;
 IF @KeyId IS NOT NULL AND @AssertionExpiresAt<=SYSUTCDATETIME() THROW 58702,'Client unavailable.',1;
 COMMIT;SELECT CAST(0 AS bit) Denied,@issued IssuedAt,@expiry AccessExpiresAt,@scope ScopeMask;
 END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK;THROW;END CATCH;
END;
GO
CREATE PROCEDURE dbo.AiRememberedRevokeCredentialV1 @Hash varbinary(max),@External nvarchar(max),@Issuer nvarchar(max),@Resource nvarchar(max),@Digest varbinary(max),@Method varchar(max),
 @Kid nvarchar(max),@JtiHash varbinary(max),@Issued datetime2(7),@Expires datetime2(7),@Correlation uniqueidentifier
AS BEGIN
 SET NOCOUNT ON;SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR @Hash IS NULL OR DATALENGTH(@Hash)<>32 OR @Correlation IS NULL THROW 59501,'Credential unavailable.',1;
 BEGIN TRY BEGIN TRANSACTION;EXEC dbo.AiLockV1;
 DECLARE @application uniqueidentifier,@root uniqueidentifier,@t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId'));
 EXEC dbo.AiExternalAuthorizeRevocationV2 @External,@Issuer,@Resource,@Digest,@Method,@Kid,@JtiHash,@Issued,@Expires,@application OUTPUT;
 SELECT @root=r.ConnectionId FROM (SELECT ShaleClientId,ConnectionId FROM dbo.AiRememberedRefreshV1 WHERE CredentialHash=@Hash
 UNION SELECT a.ShaleClientId,l.ConnectionId FROM dbo.AiRememberedAccessV1 a JOIN dbo.AiRememberedLeafV1 l ON l.ShaleClientId=a.ShaleClientId AND l.SessionId=a.SessionId AND l.GrantId=a.GrantId AND l.IntegrationId=a.IntegrationId AND l.UserId=a.UserId WHERE a.CredentialHash=@Hash)c
 JOIN dbo.AiRememberedConnectionV1 r ON r.ShaleClientId=c.ShaleClientId AND r.ConnectionId=c.ConnectionId
 JOIN dbo.AiCimdFamilyV1 f ON f.ShaleClientId=r.ShaleClientId AND f.SessionId=r.OriginalSessionId AND f.GrantId=r.OriginalGrantId AND f.IntegrationId=r.IntegrationId AND f.UserId=r.UserId
 WHERE r.ShaleClientId=@t AND r.UserId=@u AND f.ApplicationId=@application
 AND f.ExternalClientId=@External COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.ExternalClientId)=DATALENGTH(@External)
 AND f.Issuer=@Issuer COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Issuer)=DATALENGTH(@Issuer)
 AND f.Resource=@Resource COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Resource)=DATALENGTH(@Resource);
 IF @root IS NOT NULL EXEC dbo.AiRememberedRevokeRootV1 @root,@Correlation,'SELF';
 IF @Method='private_key_jwt' AND @Expires<=SYSUTCDATETIME() THROW 59501,'Client unavailable.',1;
 COMMIT;END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK;THROW;END CATCH;
END;
GO
CREATE PROCEDURE dbo.AiRememberedListConnectionsV1 @WebSessionId uniqueidentifier
AS BEGIN
 SET NOCOUNT ON;SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 THROW 59101,'Fresh session required.',1;
 BEGIN TRY BEGIN TRANSACTION;EXEC dbo.AiLockV1;EXEC dbo.AiActorV1;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),@now datetime2(7)=SYSUTCDATETIME();
 IF NOT EXISTS(SELECT 1 FROM dbo.UserSessions WITH(HOLDLOCK) WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@WebSessionId AND ClientType='WEB' AND RevokedAt IS NULL AND ExpiresAt>@now) THROW 59101,'Current WEB session required.',1;
 SELECT TOP(100) r.ConnectionId,i.Name AS ClientName,r.ScopeMask,r.ConsentedAt,r.LastUsedAt,r.IdleExpiresAt,
 CAST(CASE WHEN r.RevokedAt IS NOT NULL OR a.RevokedAt IS NOT NULL OR g.RevokedAt IS NOT NULL THEN 'DISCONNECTED' WHEN r.IdleExpiresAt<=@now OR a.ExpiresAt<=@now THEN 'EXPIRED' ELSE 'CONNECTED' END AS varchar(16)) AS ConnectionState
 FROM dbo.AiRememberedConnectionV1 r JOIN dbo.AiIntegrationRegistration i ON i.ShaleClientId=r.ShaleClientId AND i.IntegrationId=r.IntegrationId
 JOIN dbo.UserSessions a ON a.ShaleClientId=r.ShaleClientId AND a.UserId=r.UserId AND a.SessionId=r.SecuritySessionId
 JOIN dbo.AiDelegationGrant g ON g.ShaleClientId=r.ShaleClientId AND g.UserId=r.UserId AND g.GrantId=r.OriginalGrantId AND g.IntegrationId=r.IntegrationId
 WHERE r.ShaleClientId=@t AND r.UserId=@u ORDER BY r.ConsentedAt DESC,r.ConnectionId;
 COMMIT;END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK;THROW;END CATCH;
END;
GO
CREATE PROCEDURE dbo.AiRememberedDisconnectV1 @WebSessionId uniqueidentifier,@ConnectionId uniqueidentifier,@CorrelationId uniqueidentifier
AS BEGIN
 SET NOCOUNT ON;SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 THROW 59101,'Fresh session required.',1;
 BEGIN TRY BEGIN TRANSACTION;EXEC dbo.AiLockV1;EXEC dbo.AiActorV1;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId'));
 IF NOT EXISTS(SELECT 1 FROM dbo.UserSessions WITH(HOLDLOCK) WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@WebSessionId AND ClientType='WEB' AND RevokedAt IS NULL AND ExpiresAt>SYSUTCDATETIME()) THROW 59101,'Current WEB session required.',1;
 EXEC dbo.AiRememberedRevokeRootV1 @ConnectionId,@CorrelationId,'SELF';COMMIT;
 END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK;THROW;END CATCH;
END;
GO
