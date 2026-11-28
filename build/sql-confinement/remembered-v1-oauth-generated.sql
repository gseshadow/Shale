CREATE PROCEDURE dbo.AiRememberedIssueV1
 @TransactionId uniqueidentifier,@ClientId nvarchar(max),@Issuer nvarchar(max),@Resource nvarchar(max),@GrantId uniqueidentifier,
 @KeyId uniqueidentifier,@Scopes tinyint,@AccessHash varbinary(max),@RefreshHash varbinary(max),@CorrelationId uniqueidentifier
AS BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 -- This seam is callable only within the validated exchange transaction. It never accepts a caller tenant/user.
 IF @@TRANCOUNT<>1 THROW 58702,'Validated exchange transaction required.',1;
 EXEC dbo.AiLockV1; EXEC dbo.AiActorV1; EXEC dbo.AiEnabledV1;
 DECLARE @t int=CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),@now datetime2(7)=SYSUTCDATETIME();
 IF @AccessHash IS NULL OR @RefreshHash IS NULL OR DATALENGTH(@AccessHash)<>32 OR DATALENGTH(@RefreshHash)<>32 OR @AccessHash=@RefreshHash
 OR @CorrelationId IS NULL OR @Scopes IS NULL OR @Scopes NOT BETWEEN 1 AND 3 THROW 58702,'Credential binding unavailable.',1;
 DECLARE @i uniqueidentifier,@deadline datetime2(7),@consent datetime2(7),@s uniqueidentifier=NEWID(),@revision bigint;
 SELECT @i=a.IntegrationId,@consent=g.ConsentedAt,@deadline=d.Deadline
 FROM dbo.AiCimdAuthorizationV1 a WITH(UPDLOCK,HOLDLOCK)
 JOIN dbo.AiIntegrationRegistration r WITH(HOLDLOCK) ON r.ShaleClientId=a.ShaleClientId AND r.IntegrationId=a.IntegrationId
 JOIN dbo.AiDelegationGrant g WITH(HOLDLOCK) ON g.ShaleClientId=a.ShaleClientId AND g.GrantId=a.GrantId AND g.IntegrationId=a.IntegrationId AND g.UserId=a.UserId
 JOIN dbo.UserSessions w WITH(HOLDLOCK) ON w.ShaleClientId=a.ShaleClientId AND w.UserId=a.UserId AND w.SessionId=a.WebSessionId
 LEFT JOIN dbo.AiIntegrationClientKey k WITH(HOLDLOCK) ON k.ShaleClientId=a.ShaleClientId AND k.IntegrationId=a.IntegrationId AND k.CredentialId=a.CredentialId
 CROSS APPLY(SELECT MIN(v.Expiry) Deadline FROM(VALUES(g.ExpiresAt),(r.ExpiresAt),(w.ExpiresAt),(DATEADD(hour,24,g.ConsentedAt)),(COALESCE(k.ExpiresAt,g.ExpiresAt)))v(Expiry))d
 WHERE a.TransactionId=@TransactionId AND a.ShaleClientId=@t AND a.UserId=@u AND a.GrantId=@GrantId AND a.ConsumedAt IS NOT NULL
 AND a.ApprovedScopeMask=@Scopes AND a.DeniedAt IS NULL AND r.RowVer=a.RegistrationVersion
 AND a.ExternalClientId=@ClientId AND DATALENGTH(a.ExternalClientId)=DATALENGTH(@ClientId) AND r.ClientId=a.ClientId
 AND a.Issuer=@Issuer AND DATALENGTH(a.Issuer)=DATALENGTH(@Issuer) AND r.Issuer=a.Issuer
 AND a.Resource=@Resource AND DATALENGTH(a.Resource)=DATALENGTH(@Resource) AND r.Resource=a.Resource
 AND r.Status='SUSPENDED' AND r.Revision=1 AND r.RevokedAt IS NULL AND r.ExpiresAt>@now AND (r.ScopeMask & @Scopes)=@Scopes
 AND g.RevokedAt IS NULL AND g.ExpiresAt>@now AND (g.ScopeMask & @Scopes)=@Scopes
 AND w.ClientType='WEB' AND w.RevokedAt IS NULL AND w.ExpiresAt>@now
 AND ((r.ClientType='PUBLIC' AND @KeyId IS NULL AND a.CredentialId IS NULL) OR
 (r.ClientType='CONFIDENTIAL' AND @KeyId=a.CredentialId AND k.RevokedAt IS NULL AND k.ValidFrom<=@now AND k.ExpiresAt>@now));
 SELECT @deadline=CASE WHEN p.ExpiresAt<@deadline THEN p.ExpiresAt ELSE @deadline END FROM dbo.AiCimdAuthorizationV1 a JOIN dbo.AiTenantApplicationApproval p ON p.ShaleClientId=a.ShaleClientId AND p.ApprovalId=a.ApprovalId WHERE a.TransactionId=@TransactionId AND a.ShaleClientId=@t;
 IF @i IS NULL OR @deadline<=SYSUTCDATETIME() THROW 58702,'Exchange authority unavailable.',1;
 SELECT @revision=Revision FROM dbo.AiProductCapability WHERE Id=1 AND Enabled=1;
 DECLARE @accessExpiry datetime2(7)=CASE WHEN @deadline<DATEADD(minute,5,@now) THEN @deadline ELSE DATEADD(minute,5,@now) END,
 @refreshExpiry datetime2(7)=CASE WHEN @deadline<DATEADD(hour,8,@now) THEN @deadline ELSE DATEADD(hour,8,@now) END;
 INSERT dbo.AiDelegatedSession(ShaleClientId,IntegrationId,UserId,GrantId,SessionId,CredentialId,ScopeMask,IssuedAt,ExpiresAt,IdleExpiresAt,
 TransactionId,ClientId,Issuer,Resource,ConsentAt,CapabilityRevision)
 VALUES(@t,@i,@u,@GrantId,@s,@KeyId,@Scopes,@now,@deadline,@refreshExpiry,NULL,(SELECT ClientId FROM dbo.AiCimdAuthorizationV1 WHERE TransactionId=@TransactionId),@Issuer,@Resource,@consent,@revision);

 INSERT dbo.AiCimdFamilyV1(ShaleClientId,SessionId,IntegrationId,GrantId,UserId,TransactionId,WebSessionId,ApplicationId,ApplicationRevision,ApprovalId,ApprovalVersion,MetadataDigest,ExternalClientId,ClientId,Issuer,Resource,CredentialId,AuthMethod,RedirectUri,Challenge,CodeHash,CodeIssuedAt,CodeExpiresAt,ConsumedAt)
 SELECT ShaleClientId,@s,IntegrationId,GrantId,UserId,TransactionId,WebSessionId,ApplicationId,ApplicationRevision,ApprovalId,ApprovalVersion,MetadataDigest,ExternalClientId,ClientId,Issuer,Resource,CredentialId,AuthMethod,RedirectUri,Challenge,CodeHash,IssuedAt,CodeExpiresAt,ConsumedAt
 FROM dbo.AiCimdAuthorizationV1 WHERE TransactionId=@TransactionId AND ShaleClientId=@t AND UserId=@u;
 IF @@ROWCOUNT<>1 THROW 59501,'CIMD family receipt unavailable.',1;
 DECLARE @root uniqueidentifier;
 EXEC dbo.AiRememberedCreateRootV1 @s,@RefreshHash,@CorrelationId,@root OUTPUT;
 INSERT dbo.AiRememberedAccessV1(ShaleClientId,IntegrationId,UserId,GrantId,SessionId,CredentialHash,Kind,ScopeMask,Generation,IssuedAt,ExpiresAt)
 VALUES(@t,@i,@u,@GrantId,@s,@AccessHash,'ACCESS',@Scopes,0,@now,@accessExpiry);
 INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,CorrelationId,Source,Metadata)
 SELECT @t,@u,'AI_DELEGATED_SESSION',Id,'CREATED',@CorrelationId,'SHALE_SERVICE',CONCAT(N'{"AI_SCOPE_MASK":',@Scopes,N'}')
 FROM dbo.AiDelegatedSession WHERE ShaleClientId=@t AND SessionId=@s;
 IF @@ROWCOUNT<>1 THROW 58703,'Credential audit unavailable.',1;
 SELECT @now AS IssuedAt,@accessExpiry AS AccessExpiresAt,@Scopes AS ScopeMask;
END;
GO
CREATE PROCEDURE dbo.AiRememberedRedeemV1
@CodeHash varbinary(max),@ClientId nvarchar(max),@Issuer nvarchar(max),@Resource nvarchar(max),
 @RedirectUri nvarchar(max),@Challenge varchar(max),@KeyId uniqueidentifier,@JtiHash varbinary(max),
 @AssertionIssuedAt datetime2(7),@AssertionExpiresAt datetime2(7),@CorrelationId uniqueidentifier,@AccessHash varbinary(max),@RefreshHash varbinary(max)
AS BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 THROW 59501,'Fresh CIMD lease required.',1;
BEGIN TRY
 BEGIN TRANSACTION;
 EXEC dbo.AiLockV1;
 EXEC dbo.AiActorV1;
 EXEC dbo.AiEnabledV1;
 DECLARE @t int=CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),@now datetime2(7)=SYSUTCDATETIME();

 IF @CodeHash IS NULL OR DATALENGTH(@CodeHash)<>32 OR @CorrelationId IS NULL
 OR DATALENGTH(@ClientId) NOT BETWEEN 2 AND 4096 OR DATALENGTH(@Issuer) NOT BETWEEN 1 AND 512
 OR DATALENGTH(@Resource) NOT BETWEEN 1 AND 512 OR DATALENGTH(@RedirectUri) NOT BETWEEN 1 AND 4096
 OR DATALENGTH(@Challenge)<>43 THROW 58602,'Invalid exchange binding.',1;
 DECLARE @WebSessionId uniqueidentifier;
 SELECT @WebSessionId=WebSessionId FROM dbo.AiCimdAuthorizationV1 WHERE ShaleClientId=@t AND UserId=@u AND CodeHash=@CodeHash;
 IF NOT EXISTS(SELECT 1 FROM dbo.UserSessions WITH(HOLDLOCK) WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@WebSessionId
 AND ClientType='WEB' AND RevokedAt IS NULL AND ExpiresAt>@now) THROW 58602,'WEB authority unavailable.',1;
 DECLARE @TransactionId uniqueidentifier;
 SELECT @TransactionId=TransactionId FROM dbo.AiCimdAuthorizationV1 WITH(UPDLOCK,HOLDLOCK)
 WHERE ShaleClientId=@t AND UserId=@u AND WebSessionId=@WebSessionId AND CodeHash=@CodeHash AND ConsumedAt IS NULL
 AND CodeExpiresAt>@now AND ExternalClientId=@ClientId COLLATE Latin1_General_100_BIN2 AND DATALENGTH(ExternalClientId)=DATALENGTH(@ClientId)
 AND Issuer=@Issuer AND DATALENGTH(Issuer)=DATALENGTH(@Issuer) AND Resource=@Resource AND DATALENGTH(Resource)=DATALENGTH(@Resource)
 AND RedirectUri=@RedirectUri AND DATALENGTH(RedirectUri)=DATALENGTH(@RedirectUri) AND Challenge=@Challenge COLLATE Latin1_General_100_BIN2 AND DATALENGTH(Challenge)=DATALENGTH(@Challenge);

 EXEC dbo.AiExternalValidateTransactionV2 @TransactionId,@WebSessionId;
 DECLARE @i uniqueidentifier,@scopes tinyint,@created datetime2(7),@v binary(8),@key uniqueidentifier;
 SELECT @i=IntegrationId,@scopes=RequestedScopeMask,@created=CreatedAt,@v=RegistrationVersion,@key=CredentialId
 FROM dbo.AiCimdAuthorizationV1 WITH(UPDLOCK,HOLDLOCK) WHERE TransactionId=@TransactionId AND ShaleClientId=@t AND UserId=@u
 AND WebSessionId=@WebSessionId AND DeniedAt IS NULL;
 IF @i IS NULL OR NOT EXISTS(SELECT 1 FROM dbo.AiIntegrationRegistration WITH(HOLDLOCK) WHERE ShaleClientId=@t AND IntegrationId=@i
 AND Status='SUSPENDED' AND Revision=1 AND RevokedAt IS NULL AND ExpiresAt>@now AND RowVer=@v AND (ScopeMask & @scopes)=@scopes)
 OR (@key IS NOT NULL AND NOT EXISTS(SELECT 1 FROM dbo.AiIntegrationClientKey WITH(HOLDLOCK) WHERE ShaleClientId=@t AND IntegrationId=@i
 AND CredentialId=@key AND RevokedAt IS NULL AND ValidFrom<=@now AND ExpiresAt>@now))
 THROW 58502,'OAuth authority unavailable.',1;

 IF NOT EXISTS(SELECT 1 FROM dbo.AiCimdAuthorizationV1 a JOIN dbo.AiDelegationGrant g WITH(HOLDLOCK)
 ON g.ShaleClientId=a.ShaleClientId AND g.GrantId=a.GrantId AND g.IntegrationId=a.IntegrationId AND g.UserId=a.UserId
 WHERE a.TransactionId=@TransactionId AND a.ShaleClientId=@t AND g.RevokedAt IS NULL AND g.ExpiresAt>@now
 AND (g.ScopeMask & a.ApprovedScopeMask)=a.ApprovedScopeMask) THROW 58502,'Grant unavailable.',1;
 SET @now=SYSUTCDATETIME();
 DECLARE @type varchar(16),@deadline datetime2(7),@grantId uniqueidentifier,@grantRow bigint;
 SELECT @type=ClientType FROM dbo.AiIntegrationRegistration WHERE ShaleClientId=@t AND IntegrationId=@i;
 IF (@type='PUBLIC' AND (@KeyId IS NOT NULL OR @JtiHash IS NOT NULL OR @AssertionIssuedAt IS NOT NULL OR @AssertionExpiresAt IS NOT NULL))
 OR (@type='CONFIDENTIAL' AND (@KeyId IS NULL OR @key IS NULL OR @KeyId<>@key OR @JtiHash IS NULL OR DATALENGTH(@JtiHash)<>32
 OR @AssertionIssuedAt IS NULL OR @AssertionExpiresAt IS NULL OR @AssertionIssuedAt>@now OR @AssertionExpiresAt<=@now
 OR @AssertionExpiresAt<=@AssertionIssuedAt OR @AssertionExpiresAt>DATEADD(second,60,@AssertionIssuedAt)))
 THROW 58602,'Client authentication unavailable.',1;
 IF @type='CONFIDENTIAL' BEGIN
 DECLARE @ja uniqueidentifier,@jr bigint,@ji uniqueidentifier,@jk nvarchar(128); SELECT @ja=ApplicationId,@jr=ApplicationRevision,@ji=IntegrationId FROM dbo.AiCimdAuthorizationV1 WHERE ShaleClientId=@t AND TransactionId=@TransactionId; SELECT @jk=Kid FROM dbo.AiCimdKeyBindingV1 WHERE ShaleClientId=@t AND IntegrationId=@ji AND ApplicationId=@ja AND ApplicationRevision=@jr AND CredentialId=@KeyId; EXEC dbo.AiExternalReserveAssertionV2 @ja,@jr,@jk,@JtiHash,@AssertionIssuedAt,@AssertionExpiresAt;

 -- Bounded cleanup under the same exclusive tenant lock. No valid-window record can be removed.
 DELETE TOP(256) FROM dbo.AiCimdAssertionReplayV1 WHERE ShaleClientId=@t AND ExpiresAt<=@now;
 INSERT dbo.AiCimdAssertionReplayV1(ShaleClientId,IntegrationId,CredentialId,JtiHash,AcceptedAt,ExpiresAt)
 VALUES(@t,@i,@KeyId,@JtiHash,@now,@AssertionExpiresAt);
 END;
 SELECT @grantId=g.GrantId,@grantRow=g.Id,@deadline=d.Deadline FROM dbo.AiCimdAuthorizationV1 a
 JOIN dbo.AiDelegationGrant g ON g.ShaleClientId=a.ShaleClientId AND g.GrantId=a.GrantId AND g.UserId=a.UserId AND g.IntegrationId=a.IntegrationId
 JOIN dbo.AiIntegrationRegistration r ON r.ShaleClientId=a.ShaleClientId AND r.IntegrationId=a.IntegrationId
 JOIN dbo.UserSessions w ON w.ShaleClientId=a.ShaleClientId AND w.UserId=a.UserId AND w.SessionId=a.WebSessionId
 CROSS APPLY(SELECT MIN(v.Expiry) Deadline FROM(VALUES(g.ExpiresAt),(r.ExpiresAt),(w.ExpiresAt),
 (CASE WHEN @key IS NULL THEN g.ExpiresAt ELSE (SELECT ExpiresAt FROM dbo.AiIntegrationClientKey WHERE ShaleClientId=@t AND IntegrationId=@i AND CredentialId=@key) END))v(Expiry))d
 WHERE a.TransactionId=@TransactionId AND a.ShaleClientId=@t AND a.UserId=@u;
 IF @deadline IS NULL OR @deadline<=SYSUTCDATETIME() OR (@key IS NOT NULL AND @AssertionExpiresAt<=SYSUTCDATETIME()) THROW 58602,'Exchange deadline elapsed.',1;
 UPDATE dbo.AiCimdAuthorizationV1 SET ConsumedAt=@now WHERE TransactionId=@TransactionId AND ShaleClientId=@t AND UserId=@u AND ConsumedAt IS NULL AND CodeExpiresAt>SYSUTCDATETIME();
 IF @@ROWCOUNT<>1 THROW 58503,'Code unavailable.',1;
 INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,CorrelationId,Source,Metadata)
 VALUES(@t,@u,'AI_DELEGATION_GRANT',@grantRow,'UPDATED',@CorrelationId,'SHALE_SERVICE',CONCAT(N'{"AI_SCOPE_MASK":',
 (SELECT ApprovedScopeMask FROM dbo.AiCimdAuthorizationV1 WHERE TransactionId=@TransactionId AND ShaleClientId=@t),N'}'));
 IF @@ROWCOUNT<>1 THROW 58603,'Exchange audit unavailable.',1;
 DECLARE @scopesApproved tinyint; SELECT @scopesApproved=ApprovedScopeMask FROM dbo.AiCimdAuthorizationV1 WHERE TransactionId=@TransactionId AND ShaleClientId=@t;
 EXEC dbo.AiRememberedIssueV1 @TransactionId,@ClientId,@Issuer,@Resource,@grantId,@KeyId,@scopesApproved,@AccessHash,@RefreshHash,@CorrelationId;
 COMMIT TRANSACTION;
 END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW; END CATCH;
END;
GO
CREATE PROCEDURE dbo.AiRememberedLoadClientProofV1 @Hash varbinary(max),@External nvarchar(max),@Issuer nvarchar(max),@Resource nvarchar(max),@Kind varchar(max)
AS BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 THROW 59501,'Fresh CIMD issuer lease required.',1;
 BEGIN TRY BEGIN TRANSACTION; EXEC dbo.AiLockV1;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),
 @a uniqueidentifier,@r bigint,@p uniqueidentifier,@v binary(8),@d binary(32),@e nvarchar(2048),@i uniqueidentifier,@w uniqueidentifier,@sc tinyint,@m varchar(16),@k uniqueidentifier,@deadline datetime2(7),@root uniqueidentifier;
 IF @Kind='CODE' BEGIN
 SELECT @a=ApplicationId,@r=ApplicationRevision,@p=ApprovalId,@v=ApprovalVersion,@d=MetadataDigest,@e=ExternalClientId,@i=IntegrationId,@w=WebSessionId,@sc=RequestedScopeMask,@m=AuthMethod,@k=CredentialId
 FROM dbo.AiCimdAuthorizationV1 WHERE ShaleClientId=@t AND UserId=@u AND CodeHash=@Hash;
 END ELSE IF @Kind='REFRESH' BEGIN
 SELECT @a=f.ApplicationId,@r=f.ApplicationRevision,@p=f.ApprovalId,@v=f.ApprovalVersion,@d=f.MetadataDigest,@e=f.ExternalClientId,@i=r.IntegrationId,@w=r.SecuritySessionId,@sc=r.ScopeMask,@m=f.AuthMethod,@k=f.CredentialId,@root=r.ConnectionId
 FROM dbo.AiRememberedRefreshV1 c JOIN dbo.AiRememberedConnectionV1 r ON r.ShaleClientId=c.ShaleClientId AND r.ConnectionId=c.ConnectionId
 JOIN dbo.AiCimdFamilyV1 f ON f.ShaleClientId=r.ShaleClientId AND f.SessionId=r.OriginalSessionId AND f.UserId=r.UserId AND f.IntegrationId=r.IntegrationId AND f.GrantId=r.OriginalGrantId
 WHERE r.ShaleClientId=@t AND r.UserId=@u AND c.CredentialHash=@Hash
 AND f.Issuer=@Issuer COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Issuer)=DATALENGTH(@Issuer)
 AND f.Resource=@Resource COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Resource)=DATALENGTH(@Resource);
 END;
 IF @e IS NULL OR @e<>@External COLLATE Latin1_General_100_BIN2 OR DATALENGTH(@e)<>DATALENGTH(@External) THROW 59501,'CIMD client unavailable.',1;
 IF @Kind='CODE' BEGIN EXEC dbo.AiExternalOAuthAuthorityV2 @a,@r,@p,@v,@d,@e,@Issuer,@Resource,@i,@w,@sc,@m,@k,1,@deadline OUTPUT; END ELSE BEGIN
 IF @root IS NULL THROW 59501,'Credential unavailable.',1;
 EXEC dbo.AiRememberedRequireAuthorityV1 @root,1,@sc OUTPUT,@deadline OUTPUT;
 END;
 SELECT @m AS AuthMethod,@k AS CredentialId,b.Kid,k.Modulus,k.Exponent,k.ValidFrom,k.ExpiresAt AS KeyExpiresAt,@deadline AS Deadline
 FROM (VALUES(1))x(n) LEFT JOIN dbo.AiCimdKeyBindingV1 b ON b.ShaleClientId=@t AND b.IntegrationId=@i AND b.ApplicationId=@a AND b.ApplicationRevision=@r AND b.CredentialId=@k
 LEFT JOIN dbo.AiIntegrationClientKey k ON k.ShaleClientId=@t AND k.IntegrationId=@i AND k.CredentialId=@k;
 COMMIT TRANSACTION;
 END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW; END CATCH;
END;
GO
CREATE PROCEDURE dbo.AiRememberedResolveCodeV1 @Hash varbinary(max),@External nvarchar(max),@Issuer nvarchar(max),@Resource nvarchar(max) AS BEGIN SET NOCOUNT ON; EXEC dbo.AiExternalResolveCodeV2 @Hash,@External,@Issuer,@Resource; END;
GO
CREATE PROCEDURE dbo.AiRememberedResolveRefreshV1 @Hash varbinary(max),@External nvarchar(max),@Issuer nvarchar(max),@Resource nvarchar(max)
 WITH EXECUTE AS OWNER AS BEGIN SET NOCOUNT ON;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL OR @Hash IS NULL OR DATALENGTH(@Hash)<>32 THROW 59501,'Neutral resolver required.',1;
 SELECT DISTINCT r.ShaleClientId,r.UserId FROM (SELECT ShaleClientId,ConnectionId FROM dbo.AiRememberedRefreshV1 WHERE CredentialHash=@Hash)c JOIN dbo.AiRememberedConnectionV1 r ON r.ShaleClientId=c.ShaleClientId AND r.ConnectionId=c.ConnectionId
 JOIN dbo.AiCimdFamilyV1 f ON f.ShaleClientId=r.ShaleClientId AND f.SessionId=r.OriginalSessionId AND f.GrantId=r.OriginalGrantId AND f.IntegrationId=r.IntegrationId AND f.UserId=r.UserId
 WHERE f.ExternalClientId=@External COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.ExternalClientId)=DATALENGTH(@External)
 AND f.Issuer=@Issuer COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Issuer)=DATALENGTH(@Issuer)
 AND f.Resource=@Resource COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Resource)=DATALENGTH(@Resource);
 END;
GO
CREATE PROCEDURE dbo.AiRememberedResolveRevocationV1 @Hash varbinary(max),@External nvarchar(max),@Issuer nvarchar(max),@Resource nvarchar(max)
 WITH EXECUTE AS OWNER AS BEGIN SET NOCOUNT ON;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL OR @Hash IS NULL OR DATALENGTH(@Hash)<>32 THROW 59501,'Neutral resolver required.',1;
 SELECT DISTINCT r.ShaleClientId,r.UserId FROM (SELECT ShaleClientId,ConnectionId FROM dbo.AiRememberedRefreshV1 WHERE CredentialHash=@Hash UNION SELECT a.ShaleClientId,l.ConnectionId FROM dbo.AiRememberedAccessV1 a JOIN dbo.AiRememberedLeafV1 l ON l.ShaleClientId=a.ShaleClientId AND l.SessionId=a.SessionId AND l.GrantId=a.GrantId AND l.IntegrationId=a.IntegrationId AND l.UserId=a.UserId WHERE a.CredentialHash=@Hash)c JOIN dbo.AiRememberedConnectionV1 r ON r.ShaleClientId=c.ShaleClientId AND r.ConnectionId=c.ConnectionId
 JOIN dbo.AiCimdFamilyV1 f ON f.ShaleClientId=r.ShaleClientId AND f.SessionId=r.OriginalSessionId AND f.GrantId=r.OriginalGrantId AND f.IntegrationId=r.IntegrationId AND f.UserId=r.UserId
 WHERE f.ExternalClientId=@External COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.ExternalClientId)=DATALENGTH(@External)
 AND f.Issuer=@Issuer COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Issuer)=DATALENGTH(@Issuer)
 AND f.Resource=@Resource COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Resource)=DATALENGTH(@Resource);
 END;
GO
