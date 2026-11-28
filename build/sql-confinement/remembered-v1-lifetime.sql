/* Candidate private lifetime core. NOT an installer: no grants, root issuance or runtime dispatch.
   Successor final handoff calls this inside its existing transaction AFTER live authorization,
   exact PHI/read proof, quota release and HandoffConsumed, BEFORE COMMIT. Rollback undoes use.
   It is NOT an authentication/authorization substitute. Legacy OAuth contracts stay untouched. */
CREATE TABLE dbo.AiRememberedConnectionV1(
 Id bigint IDENTITY NOT NULL,
 ShaleClientId int NOT NULL, ConnectionId uniqueidentifier NOT NULL,
 UserId int NOT NULL, IntegrationId uniqueidentifier NOT NULL,
 ScopeMask tinyint NOT NULL CONSTRAINT CK_AiRememberedConnectionV1_Scope CHECK(ScopeMask BETWEEN 1 AND 3),
 OriginalSessionId uniqueidentifier NOT NULL, OriginalGrantId uniqueidentifier NOT NULL, SecuritySessionId uniqueidentifier NOT NULL,
 ConsentedAt datetime2(7) NOT NULL, LastUsedAt datetime2(7) NULL,
 IdleExpiresAt datetime2(7) NOT NULL, RevokedAt datetime2(7) NULL,
 RefreshGeneration int NOT NULL CONSTRAINT DF_AiRememberedConnectionV1_Generation DEFAULT(0),
 CONSTRAINT CK_AiRememberedConnectionV1_Generation CHECK(RefreshGeneration>=0),
 CONSTRAINT PK_AiRememberedConnectionV1 PRIMARY KEY(ShaleClientId,ConnectionId),
 CONSTRAINT UQ_AiRememberedConnectionV1_Id UNIQUE(Id),
 CONSTRAINT UQ_AiRememberedConnectionV1_Owner UNIQUE(ShaleClientId,ConnectionId,IntegrationId,UserId),
 CONSTRAINT UQ_AiRememberedConnectionV1_Origin UNIQUE(ShaleClientId,OriginalSessionId),
 CONSTRAINT UQ_AiRememberedConnectionV1_Anchor UNIQUE(SecuritySessionId),
 CONSTRAINT FK_AiRememberedConnectionV1_Origin FOREIGN KEY(ShaleClientId,OriginalSessionId,OriginalGrantId,IntegrationId,UserId)
 REFERENCES dbo.AiCimdFamilyV1(ShaleClientId,SessionId,GrantId,IntegrationId,UserId),
 CONSTRAINT FK_AiRememberedConnectionV1_User FOREIGN KEY(ShaleClientId,UserId) REFERENCES dbo.Users(ShaleClientId,Id),
 CONSTRAINT FK_AiRememberedConnectionV1_Anchor FOREIGN KEY(SecuritySessionId) REFERENCES dbo.UserSessions(SessionId),
 CONSTRAINT CK_AiRememberedConnectionV1_Lifetime CHECK(
 (LastUsedAt IS NULL OR LastUsedAt>=ConsentedAt)
 AND IdleExpiresAt=DATEADD(day,30,COALESCE(LastUsedAt,ConsentedAt))
 AND (RevokedAt IS NULL OR RevokedAt>=ConsentedAt))
);
CREATE TABLE dbo.AiRememberedLeafV1(
 ShaleClientId int NOT NULL, SessionId uniqueidentifier NOT NULL, GrantId uniqueidentifier NOT NULL,
 IntegrationId uniqueidentifier NOT NULL, UserId int NOT NULL, ConnectionId uniqueidentifier NOT NULL,
 CONSTRAINT PK_AiRememberedLeafV1 PRIMARY KEY(ShaleClientId,SessionId),
 CONSTRAINT UQ_AiRememberedLeafV1_Owner UNIQUE(ShaleClientId,SessionId,GrantId,IntegrationId,UserId),
 CONSTRAINT FK_AiRememberedLeafV1_Root FOREIGN KEY(ShaleClientId,ConnectionId,IntegrationId,UserId)
 REFERENCES dbo.AiRememberedConnectionV1(ShaleClientId,ConnectionId,IntegrationId,UserId),
 CONSTRAINT FK_AiRememberedLeafV1_Session FOREIGN KEY(ShaleClientId,SessionId,GrantId,IntegrationId,UserId)
 REFERENCES dbo.AiDelegatedSession(ShaleClientId,SessionId,GrantId,IntegrationId,UserId)
);
CREATE TABLE dbo.AiRememberedUseV1(
 ShaleClientId int NOT NULL, InvocationId uniqueidentifier NOT NULL, ConnectionId uniqueidentifier NOT NULL,
 UsedAt datetime2(7) NOT NULL,
 CONSTRAINT PK_AiRememberedUseV1 PRIMARY KEY(InvocationId),
 CONSTRAINT FK_AiRememberedUseV1_Root FOREIGN KEY(ShaleClientId,ConnectionId)
 REFERENCES dbo.AiRememberedConnectionV1(ShaleClientId,ConnectionId),
 CONSTRAINT FK_AiRememberedUseV1_Invocation FOREIGN KEY(InvocationId) REFERENCES dbo.AiRememberedInvocationV1(InvocationId)
);
GO
ALTER SECURITY POLICY sec.TenantFilter
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedConnectionV1,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedConnectionV1 AFTER INSERT,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedConnectionV1 AFTER UPDATE,
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedLeafV1,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedLeafV1 AFTER INSERT,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedLeafV1 AFTER UPDATE,
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedUseV1,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedUseV1 AFTER INSERT,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedUseV1 AFTER UPDATE;
GO
/* Lifetime check only: successor token/client and live user/tenant authority are mandatory
   in the caller. Refresh/discovery may check this deadline but cannot change it. */
CREATE PROCEDURE dbo.AiRememberedRequireLifetimeV1 @ConnectionId uniqueidentifier,
 @DatabaseUtc datetime2(7) OUTPUT,@IdleDeadline datetime2(7) OUTPUT
AS BEGIN
 SET NOCOUNT ON;
 SET @DatabaseUtc=NULL;SET @IdleDeadline=NULL;
 IF @@TRANCOUNT<>1 OR XACT_STATE()<>1 OR @ConnectionId IS NULL THROW 59101,'Integration authentication failed.',1;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),
 @u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),@anchor uniqueidentifier,@last datetime2(7),@held bigint;
 SELECT @anchor=SecuritySessionId FROM dbo.AiRememberedConnectionV1 WITH(HOLDLOCK)
 WHERE ShaleClientId=@t AND UserId=@u AND ConnectionId=@ConnectionId;
 SELECT @held=g.Id FROM dbo.AiRememberedConnectionV1 r JOIN dbo.AiDelegationGrant g WITH(HOLDLOCK)
 ON g.ShaleClientId=r.ShaleClientId AND g.UserId=r.UserId AND g.IntegrationId=r.IntegrationId AND g.GrantId=r.OriginalGrantId
 WHERE r.ShaleClientId=@t AND r.UserId=@u AND r.ConnectionId=@ConnectionId AND g.RevokedAt IS NULL;
 IF @held IS NULL THROW 59101,'Integration authentication failed.',1;
 SELECT @held=Id FROM dbo.Users WITH(HOLDLOCK) WHERE ShaleClientId=@t AND Id=@u;
 SELECT @held=Id FROM dbo.UserSessions WITH(HOLDLOCK) WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@anchor;
 SET @DatabaseUtc=SYSUTCDATETIME();
 SELECT @IdleDeadline=IdleExpiresAt,@last=COALESCE(LastUsedAt,ConsentedAt) FROM dbo.AiRememberedConnectionV1
 WHERE ShaleClientId=@t AND UserId=@u AND ConnectionId=@ConnectionId AND RevokedAt IS NULL;
 IF @IdleDeadline IS NULL OR @IdleDeadline<=@DatabaseUtc OR @last>@DatabaseUtc
 OR NOT EXISTS(SELECT 1 FROM dbo.UserSessions WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@anchor
 AND ClientType='DESKTOP' AND ApplicationInstanceId IS NULL AND RevokedAt IS NULL AND ExpiresAt>@DatabaseUtc)
 THROW 59101,'Integration authentication failed.',1;
END;
GO
CREATE PROCEDURE dbo.AiRememberedRecordHandoffV1 @InvocationId uniqueidentifier,@CorrelationId uniqueidentifier
AS BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 IF @@TRANCOUNT<>1 OR XACT_STATE()<>1 OR @InvocationId IS NULL OR @CorrelationId IS NULL
 THROW 59101,'Integration authentication failed.',1;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),
 @u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),
 @root uniqueidentifier,@anchor uniqueidentifier,@held bigint,@idle datetime2(7);
 IF @t IS NULL OR @u IS NULL OR @t<=0 OR @u<=0 THROW 59101,'Integration authentication failed.',1;
 /* The successor already holds capability/tenant/authority/invocation locks in the fixed graph order.
    Repeat exact owner proof here; a root ID supplied by a client is never accepted. */
 SELECT @root=l.ConnectionId,@anchor=r.SecuritySessionId
 FROM dbo.AiRememberedInvocationV1 v WITH(UPDLOCK,HOLDLOCK)
 JOIN dbo.AiRememberedLeafV1 l WITH(HOLDLOCK) ON l.ShaleClientId=v.ShaleClientId
 AND l.UserId=v.UserId AND l.IntegrationId=v.IntegrationId AND l.GrantId=v.GrantId AND l.SessionId=v.SessionId
 JOIN dbo.AiRememberedConnectionV1 r WITH(UPDLOCK,HOLDLOCK) ON r.ShaleClientId=l.ShaleClientId
 AND r.ConnectionId=l.ConnectionId AND r.IntegrationId=l.IntegrationId AND r.UserId=l.UserId
 WHERE v.InvocationId=@InvocationId AND v.CorrelationId=@CorrelationId AND v.ShaleClientId=@t AND v.UserId=@u
 AND v.HistoricalOnly=0 AND v.DispatchClaimed=1 AND v.ReadFailed=0 AND v.HandoffConsumed=1
 AND v.Operation IN(1,2) AND (v.ScopeMask & v.Operation)=v.Operation
 AND EXISTS(SELECT 1 FROM dbo.IntegrationAccessAuditLog a WITH(HOLDLOCK) WHERE a.Id=v.ReadEventId
 AND a.ShaleClientId=v.ShaleClientId AND a.UserId=v.UserId AND a.IntegrationId=v.IntegrationId
 AND a.GrantId=v.GrantId AND a.SessionId=v.SessionId AND a.InvocationId=v.InvocationId AND a.CorrelationId=v.CorrelationId
 AND a.Stage='READ' AND a.Outcome='ALLOWED_READ'
 AND a.Tool=CASE v.Operation WHEN 1 THEN 'search_cases' ELSE 'get_case_overview' END)
 AND EXISTS(SELECT 1 FROM dbo.AiQuotaReservation q WITH(HOLDLOCK) WHERE q.InvocationId=v.InvocationId
 AND q.ShaleClientId=v.ShaleClientId AND q.UserId=v.UserId AND q.IntegrationId=v.IntegrationId
 AND q.GrantId=v.GrantId AND q.SessionId=v.SessionId AND q.Admitted=1 AND q.ReleasedAt IS NOT NULL
 AND q.RowCost=CASE v.Operation WHEN 1 THEN 10 ELSE 1 END);
 IF @root IS NULL THROW 59101,'Integration authentication failed.',1;
 SELECT @held=g.Id FROM dbo.AiRememberedConnectionV1 r JOIN dbo.AiDelegationGrant g WITH(HOLDLOCK)
 ON g.ShaleClientId=r.ShaleClientId AND g.UserId=r.UserId AND g.IntegrationId=r.IntegrationId AND g.GrantId=r.OriginalGrantId
 WHERE r.ShaleClientId=@t AND r.ConnectionId=@root;
 SELECT @held=Id FROM dbo.Users WITH(HOLDLOCK) WHERE ShaleClientId=@t AND Id=@u;
 SELECT @held=Id FROM dbo.UserSessions WITH(UPDLOCK,HOLDLOCK)
 WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@anchor;
 SELECT @held=ShaleClientId FROM dbo.AiRememberedUseV1 WITH(UPDLOCK,HOLDLOCK) WHERE InvocationId=@InvocationId;
 /* Sample database UTC AFTER lock acquisition. Neither refresh nor client time reaches this seam. */
 DECLARE @now datetime2(7);
 EXEC dbo.AiRememberedRequireLifetimeV1 @root,@now OUTPUT,@idle OUTPUT;
 IF EXISTS(SELECT 1 FROM dbo.AiRememberedUseV1 WITH(UPDLOCK,HOLDLOCK) WHERE InvocationId=@InvocationId)
 OR NOT EXISTS(SELECT 1 FROM dbo.AiRememberedInvocationV1 WHERE InvocationId=@InvocationId AND DeadlineUtc>@now)
 OR NOT EXISTS(SELECT 1 FROM dbo.UserSessions WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@anchor
 AND ClientType='DESKTOP' AND ApplicationInstanceId IS NULL AND RevokedAt IS NULL AND ExpiresAt>@now)
 THROW 59101,'Integration authentication failed.',1;
 INSERT dbo.AiRememberedUseV1(ShaleClientId,InvocationId,ConnectionId,UsedAt) VALUES(@t,@InvocationId,@root,@now);
 UPDATE dbo.AiRememberedConnectionV1 SET LastUsedAt=@now,IdleExpiresAt=DATEADD(day,30,@now)
 WHERE ShaleClientId=@t AND ConnectionId=@root AND RevokedAt IS NULL AND IdleExpiresAt>@now;
 IF @@ROWCOUNT<>1 THROW 59101,'Integration authentication failed.',1;
 UPDATE dbo.UserSessions SET ExpiresAt=DATEADD(day,30,@now),UpdatedAt=@now
 WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@anchor AND RevokedAt IS NULL AND ExpiresAt>@now;
 IF @@ROWCOUNT<>1 THROW 59101,'Integration authentication failed.',1;
END;
GO
/* No deployment artifact may include this component until successor issuance, lifecycle audit,
   native manifest projection and the complete public-root role graph have been reviewed. */
