/* Private remembered-consent refresh/revocation core; no public grant or runtime dispatch.
   Caller owns exactly one transaction, verified client proof and complete live authority.
   A returned Denied=1 MUST be committed before returning invalid_grant. Never retry rotation.
   New short delegation/access issuance belongs in the SAME caller transaction before success. */
CREATE TABLE dbo.AiRememberedRefreshV1(
 Id bigint IDENTITY NOT NULL CONSTRAINT PK_AiRememberedRefreshV1 PRIMARY KEY,
 ShaleClientId int NOT NULL, ConnectionId uniqueidentifier NOT NULL,
 CredentialHash binary(32) NOT NULL CONSTRAINT UQ_AiRememberedRefreshV1_Hash UNIQUE,
 Generation int NOT NULL, IssuedAt datetime2(7) NOT NULL, ConsumedAt datetime2(7) NULL, RevokedAt datetime2(7) NULL,
 CONSTRAINT UQ_AiRememberedRefreshV1_Generation UNIQUE(ShaleClientId,ConnectionId,Generation),
 CONSTRAINT FK_AiRememberedRefreshV1_Root FOREIGN KEY(ShaleClientId,ConnectionId)
 REFERENCES dbo.AiRememberedConnectionV1(ShaleClientId,ConnectionId),
 CONSTRAINT CK_AiRememberedRefreshV1_State CHECK(Generation>=0
 AND (ConsumedAt IS NULL OR ConsumedAt>=IssuedAt) AND (RevokedAt IS NULL OR RevokedAt>=IssuedAt))
);
GO
ALTER SECURITY POLICY sec.TenantFilter
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedRefreshV1,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedRefreshV1 AFTER INSERT,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedRefreshV1 AFTER UPDATE;
GO
CREATE PROCEDURE dbo.AiRememberedRevokeRootV1 @ConnectionId uniqueidentifier,@CorrelationId uniqueidentifier,@Reason varchar(16)
AS BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 IF @@TRANCOUNT<>1 OR XACT_STATE()<>1 OR @ConnectionId IS NULL OR @CorrelationId IS NULL
 OR @Reason IS NULL OR NOT((@Reason COLLATE Latin1_General_100_BIN2='SELF' AND DATALENGTH(@Reason)=4) OR (@Reason COLLATE Latin1_General_100_BIN2='REUSE' AND DATALENGTH(@Reason)=5))
 THROW 59101,'Integration authentication failed.',1;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),
 @grant uniqueidentifier,@integration uniqueidentifier,@anchor uniqueidentifier,@parent bigint,@revoked datetime2(7),@held bigint;
 SELECT @grant=OriginalGrantId,@integration=IntegrationId,@anchor=SecuritySessionId,@revoked=RevokedAt
 FROM dbo.AiRememberedConnectionV1 WITH(UPDLOCK,HOLDLOCK) WHERE ShaleClientId=@t AND UserId=@u AND ConnectionId=@ConnectionId;
 IF @grant IS NULL THROW 59101,'Integration authentication failed.',1;
 SELECT @parent=Id FROM dbo.AiDelegationGrant WITH(UPDLOCK,HOLDLOCK)
 WHERE ShaleClientId=@t AND UserId=@u AND IntegrationId=@integration AND GrantId=@grant;
 SELECT @held=Id FROM dbo.Users WITH(HOLDLOCK) WHERE ShaleClientId=@t AND Id=@u;
 SELECT @held=Id FROM dbo.UserSessions WITH(UPDLOCK,HOLDLOCK) WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@anchor;
 IF @parent IS NULL OR @held IS NULL THROW 59101,'Integration authentication failed.',1;
 IF @revoked IS NOT NULL RETURN;
 DECLARE @now datetime2(7)=SYSUTCDATETIME();
 UPDATE dbo.AiRememberedConnectionV1 SET RevokedAt=@now WHERE ShaleClientId=@t AND ConnectionId=@ConnectionId AND RevokedAt IS NULL;
 IF @@ROWCOUNT<>1 THROW 59101,'Integration authentication failed.',1;
 UPDATE dbo.AiDelegationGrant SET RevokedAt=@now,RevokedByUserId=@u,RevocationReason=CASE @Reason WHEN 'SELF' THEN 'SELF' ELSE 'SECURITY' END
 WHERE ShaleClientId=@t AND UserId=@u AND IntegrationId=@integration AND RevokedAt IS NULL
 AND (GrantId=@grant OR EXISTS(SELECT 1 FROM dbo.AiRememberedLeafV1 l WHERE l.ShaleClientId=@t AND l.ConnectionId=@ConnectionId AND l.GrantId=AiDelegationGrant.GrantId));
 UPDATE s SET RevokedAt=@now,RevocationReason=@Reason FROM dbo.AiDelegatedSession s
 JOIN dbo.AiRememberedLeafV1 l ON l.ShaleClientId=s.ShaleClientId AND l.SessionId=s.SessionId
 AND l.GrantId=s.GrantId AND l.IntegrationId=s.IntegrationId AND l.UserId=s.UserId
 WHERE l.ShaleClientId=@t AND l.UserId=@u AND l.ConnectionId=@ConnectionId AND s.RevokedAt IS NULL;
 UPDATE c SET RevokedAt=@now FROM dbo.AiCimdCredentialV1 c JOIN dbo.AiRememberedLeafV1 l
 ON l.ShaleClientId=c.ShaleClientId AND l.SessionId=c.SessionId AND l.GrantId=c.GrantId AND l.IntegrationId=c.IntegrationId AND l.UserId=c.UserId
 WHERE l.ShaleClientId=@t AND l.UserId=@u AND l.ConnectionId=@ConnectionId AND c.RevokedAt IS NULL;
 UPDATE c SET RevokedAt=@now FROM dbo.AiRememberedAccessV1 c JOIN dbo.AiRememberedLeafV1 l
 ON l.ShaleClientId=c.ShaleClientId AND l.SessionId=c.SessionId AND l.GrantId=c.GrantId AND l.IntegrationId=c.IntegrationId AND l.UserId=c.UserId
 WHERE l.ShaleClientId=@t AND l.UserId=@u AND l.ConnectionId=@ConnectionId AND c.RevokedAt IS NULL;
 UPDATE dbo.AiRememberedRefreshV1 SET RevokedAt=@now WHERE ShaleClientId=@t AND ConnectionId=@ConnectionId AND RevokedAt IS NULL;
 UPDATE dbo.UserSessions SET RevokedAt=@now,RevocationReason=CASE @Reason WHEN 'SELF' THEN 'USER_LOGOUT' ELSE 'SECURITY' END,UpdatedAt=@now
 WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@anchor AND RevokedAt IS NULL;
 INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,CorrelationId,Source,Metadata)
 VALUES(@t,@u,'AI_DELEGATION_GRANT',@parent,'DEACTIVATED',@CorrelationId,'SHALE_SERVICE',
 CASE @Reason WHEN 'SELF' THEN N'{"ACTIVE":false,"AI_CONNECTION_EVENT":"DISCONNECTED"}' ELSE N'{"ACTIVE":false,"AI_CONNECTION_EVENT":"REFRESH_REUSE"}' END);
 IF @@ROWCOUNT<>1 THROW 58703,'Connection audit unavailable.',1;
END;
GO
CREATE PROCEDURE dbo.AiRememberedRotateRefreshV1 @Hash varbinary(max),@ReplacementHash varbinary(max),
 @External nvarchar(max),@Issuer nvarchar(max),@Resource nvarchar(max),@CorrelationId uniqueidentifier
AS BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 IF @@TRANCOUNT<>1 OR XACT_STATE()<>1 OR @Hash IS NULL OR DATALENGTH(@Hash)<>32
 OR @ReplacementHash IS NULL OR DATALENGTH(@ReplacementHash)<>32 OR @Hash=@ReplacementHash OR @CorrelationId IS NULL
 OR @External IS NULL OR DATALENGTH(@External) NOT BETWEEN 2 AND 4096
 OR @Issuer IS NULL OR DATALENGTH(@Issuer) NOT BETWEEN 2 AND 512 OR @Resource IS NULL OR DATALENGTH(@Resource) NOT BETWEEN 2 AND 512
 THROW 58702,'Credential unavailable.',1;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),
 @root uniqueidentifier,@id bigint,@generation int,@current int,@consumed datetime2(7),@revoked datetime2(7),@parent bigint,@held bigint;
 /* Immutable hash-to-owner lookup first; serialize on root before changing any credential. */
 SELECT @root=c.ConnectionId FROM dbo.AiRememberedRefreshV1 c JOIN dbo.AiRememberedConnectionV1 r
 ON r.ShaleClientId=c.ShaleClientId AND r.ConnectionId=c.ConnectionId
 JOIN dbo.AiCimdFamilyV1 f ON f.ShaleClientId=r.ShaleClientId AND f.SessionId=r.OriginalSessionId
 AND f.UserId=r.UserId AND f.IntegrationId=r.IntegrationId AND f.GrantId=r.OriginalGrantId
 WHERE c.CredentialHash=@Hash AND c.ShaleClientId=@t AND r.UserId=@u
 AND f.ExternalClientId=@External COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.ExternalClientId)=DATALENGTH(@External)
 AND f.Issuer=@Issuer COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Issuer)=DATALENGTH(@Issuer)
 AND f.Resource=@Resource COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Resource)=DATALENGTH(@Resource);
 IF @root IS NULL THROW 58702,'Credential unavailable.',1;
 SELECT @current=RefreshGeneration FROM dbo.AiRememberedConnectionV1 WITH(UPDLOCK,HOLDLOCK)
 WHERE ShaleClientId=@t AND UserId=@u AND ConnectionId=@root;
 SELECT @id=Id,@generation=Generation,@consumed=ConsumedAt,@revoked=RevokedAt FROM dbo.AiRememberedRefreshV1 WITH(UPDLOCK,HOLDLOCK)
 WHERE ShaleClientId=@t AND ConnectionId=@root AND CredentialHash=@Hash;
 SELECT @parent=g.Id FROM dbo.AiRememberedConnectionV1 r JOIN dbo.AiDelegationGrant g WITH(HOLDLOCK)
 ON g.ShaleClientId=r.ShaleClientId AND g.UserId=r.UserId AND g.IntegrationId=r.IntegrationId AND g.GrantId=r.OriginalGrantId
 WHERE r.ShaleClientId=@t AND r.UserId=@u AND r.ConnectionId=@root;
 IF @id IS NULL OR @parent IS NULL THROW 58702,'Credential unavailable.',1;
 /* A consumed credential never rotates twice. Persist family revocation, then caller commits denial. */
 IF @consumed IS NOT NULL OR @generation<>@current BEGIN
 EXEC dbo.AiRememberedRevokeRootV1 @root,@CorrelationId,'REUSE';
 SELECT CAST(1 AS bit) Denied,CAST(NULL AS uniqueidentifier) ConnectionId,CAST(NULL AS datetime2(7)) IssuedAt,CAST(NULL AS datetime2(7)) AuthorityDeadline;RETURN;
 END;
 DECLARE @now datetime2(7),@deadline datetime2(7),@idle datetime2(7);
 DECLARE @scopes tinyint;
 EXEC dbo.AiRememberedRequireAuthorityV1 @root,1,@scopes OUTPUT,@deadline OUTPUT;
 EXEC dbo.AiRememberedRequireLifetimeV1 @root,@now OUTPUT,@idle OUTPUT;
 IF @revoked IS NOT NULL OR @deadline<=@now OR @current=2147483647 THROW 58702,'Credential unavailable.',1;
 UPDATE dbo.AiRememberedRefreshV1 SET ConsumedAt=@now WHERE Id=@id AND ShaleClientId=@t AND ConsumedAt IS NULL AND RevokedAt IS NULL;
 IF @@ROWCOUNT<>1 THROW 58702,'Credential unavailable.',1;
 INSERT dbo.AiRememberedRefreshV1(ShaleClientId,ConnectionId,CredentialHash,Generation,IssuedAt)
 VALUES(@t,@root,@ReplacementHash,@current+1,@now);
 UPDATE dbo.AiRememberedConnectionV1 SET RefreshGeneration=@current+1
 WHERE ShaleClientId=@t AND UserId=@u AND ConnectionId=@root AND RefreshGeneration=@current AND RevokedAt IS NULL;
 IF @@ROWCOUNT<>1 THROW 58702,'Credential unavailable.',1;
 INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,CorrelationId,Source,Metadata)
 VALUES(@t,@u,'AI_DELEGATION_GRANT',@parent,'UPDATED',@CorrelationId,'SHALE_SERVICE',N'{"AI_CONNECTION_EVENT":"REFRESHED"}');
 IF @@ROWCOUNT<>1 THROW 58703,'Rotation audit unavailable.',1;
 SELECT CAST(0 AS bit) Denied,@root ConnectionId,@now IssuedAt,@deadline AuthorityDeadline;
END;
GO
/* Post-PKCE issuance hook only. The reviewed successor redeem entry point owns the
   verified, freshly consumed code and transaction. Never grant this helper to a client role. */
CREATE PROCEDURE dbo.AiRememberedCreateRootV1 @InitialSessionId uniqueidentifier,@RefreshHash varbinary(max),
 @CorrelationId uniqueidentifier,@ConnectionId uniqueidentifier OUTPUT
AS BEGIN
 SET NOCOUNT ON;SET XACT_ABORT ON;SET @ConnectionId=NULL;
 IF @@TRANCOUNT<>1 OR XACT_STATE()<>1 OR @InitialSessionId IS NULL OR @CorrelationId IS NULL
 OR @RefreshHash IS NULL OR DATALENGTH(@RefreshHash)<>32 THROW 58702,'Credential unavailable.',1;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),
 @grant uniqueidentifier,@integration uniqueidentifier,@web uniqueidentifier,@parent bigint,@consent datetime2(7),@scope tinyint,@held bigint;
 SELECT @grant=f.GrantId,@integration=f.IntegrationId,@web=f.WebSessionId,@parent=g.Id,@consent=g.ConsentedAt,@scope=s.ScopeMask
 FROM dbo.AiCimdFamilyV1 f WITH(HOLDLOCK)
 JOIN dbo.AiDelegatedSession s WITH(HOLDLOCK) ON s.ShaleClientId=f.ShaleClientId AND s.SessionId=f.SessionId
 AND s.UserId=f.UserId AND s.GrantId=f.GrantId AND s.IntegrationId=f.IntegrationId
 JOIN dbo.AiDelegationGrant g WITH(HOLDLOCK) ON g.ShaleClientId=f.ShaleClientId AND g.GrantId=f.GrantId
 AND g.IntegrationId=f.IntegrationId AND g.UserId=f.UserId
 WHERE f.ShaleClientId=@t AND f.UserId=@u AND f.SessionId=@InitialSessionId AND f.ConsumedAt IS NOT NULL AND f.DeniedAt IS NULL
 AND s.RevokedAt IS NULL AND g.RevokedAt IS NULL AND s.ScopeMask BETWEEN 1 AND 3 AND (g.ScopeMask & s.ScopeMask)=s.ScopeMask;
 IF @parent IS NULL THROW 58702,'Credential unavailable.',1;
 SELECT @held=Id FROM dbo.Users WITH(HOLDLOCK) WHERE ShaleClientId=@t AND Id=@u;
 SELECT @held=Id FROM dbo.UserSessions WITH(HOLDLOCK) WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@web;
 DECLARE @now datetime2(7)=SYSUTCDATETIME(),@idle datetime2(7)=DATEADD(day,30,@consent),@anchor uniqueidentifier=NEWID();
 IF @consent>@now OR @idle<=@now OR NOT EXISTS(SELECT 1 FROM dbo.UserSessions WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@web
 AND ClientType='WEB' AND RevokedAt IS NULL AND ExpiresAt>@now)
 OR NOT EXISTS(SELECT 1 FROM dbo.AiDelegatedSession WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@InitialSessionId AND ExpiresAt>@now)
 OR NOT EXISTS(SELECT 1 FROM dbo.AiDelegationGrant WHERE ShaleClientId=@t AND UserId=@u AND GrantId=@grant AND ExpiresAt>@now)
 THROW 58702,'Credential unavailable.',1;
 /* Independent revocation anchor only: random JTI, no ordinary API JWT or remember credential. */
 INSERT dbo.UserSessions(ShaleClientId,UserId,SessionId,ApplicationInstanceId,ClientType,CurrentAccessJti,IssuedAt,ExpiresAt,CreatedAt,UpdatedAt)
 VALUES(@t,@u,@anchor,NULL,'DESKTOP',NEWID(),@now,@idle,@now,@now);
 SET @ConnectionId=NEWID();
 INSERT dbo.AiRememberedConnectionV1(ShaleClientId,ConnectionId,UserId,IntegrationId,ScopeMask,OriginalSessionId,OriginalGrantId,SecuritySessionId,ConsentedAt,IdleExpiresAt)
 VALUES(@t,@ConnectionId,@u,@integration,@scope,@InitialSessionId,@grant,@anchor,@consent,@idle);
 DECLARE @liveDeadline datetime2(7),@liveScopes tinyint;
 EXEC dbo.AiRememberedRequireAuthorityV1 @ConnectionId,1,@liveScopes OUTPUT,@liveDeadline OUTPUT;
 INSERT dbo.AiRememberedLeafV1(ShaleClientId,SessionId,GrantId,IntegrationId,UserId,ConnectionId)
 VALUES(@t,@InitialSessionId,@grant,@integration,@u,@ConnectionId);
 INSERT dbo.AiRememberedRefreshV1(ShaleClientId,ConnectionId,CredentialHash,Generation,IssuedAt)
 VALUES(@t,@ConnectionId,@RefreshHash,0,@now);
 INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,CorrelationId,Source,Metadata)
 VALUES(@t,@u,'AI_DELEGATION_GRANT',@parent,'UPDATED',@CorrelationId,'SHALE_SERVICE',
 CONCAT(N'{"AI_CONNECTION_EVENT":"CONNECTED","AI_IDLE_DAYS":30,"AI_SCOPE_MASK":',@scope,N'}'));
 IF @@ROWCOUNT<>1 THROW 58703,'Connection audit unavailable.',1;
END;
GO
