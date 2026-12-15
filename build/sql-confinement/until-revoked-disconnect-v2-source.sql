-- Disconnect V2. These are replacement definitions for the reviewed upgrade generator.
ALTER PROCEDURE dbo.AiPersistentRememberedRevokeRootV1 @ConnectionId uniqueidentifier,@CorrelationId uniqueidentifier,@Reason varchar(16)
AS BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 IF @@TRANCOUNT<>1 OR XACT_STATE()<>1 OR @ConnectionId IS NULL OR @CorrelationId IS NULL
 OR @Reason IS NULL OR NOT((@Reason COLLATE Latin1_General_100_BIN2='SELF' AND DATALENGTH(@Reason)=4) OR (@Reason COLLATE Latin1_General_100_BIN2='REUSE' AND DATALENGTH(@Reason)=5))
 THROW 59101,'Integration authentication failed.',1;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),
 @grant uniqueidentifier,@integration uniqueidentifier,@original uniqueidentifier,@anchor uniqueidentifier,
 @parent bigint,@revoked datetime2(7),@owner bigint,@anchorRow bigint,@generation int;
 SELECT @grant=OriginalGrantId,@integration=IntegrationId,@original=OriginalSessionId,@anchor=SecuritySessionId,
        @revoked=RevokedAt,@generation=RefreshGeneration
 FROM dbo.AiRememberedConnectionV1 WITH(UPDLOCK,HOLDLOCK) WHERE ShaleClientId=@t AND UserId=@u AND ConnectionId=@ConnectionId;
 IF @grant IS NULL THROW 59101,'Integration authentication failed.',1;
 SELECT @parent=Id FROM dbo.AiDelegationGrant WITH(UPDLOCK,HOLDLOCK)
 WHERE ShaleClientId=@t AND UserId=@u AND IntegrationId=@integration AND GrantId=@grant;
 SELECT @owner=Id FROM dbo.Users WITH(HOLDLOCK) WHERE ShaleClientId=@t AND Id=@u;
 SELECT @anchorRow=Id FROM dbo.UserSessions WITH(UPDLOCK,HOLDLOCK) WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@anchor;
 IF @parent IS NULL OR @owner IS NULL OR @anchorRow IS NULL THROW 59101,'Integration authentication failed.',1;
 IF @revoked IS NOT NULL RETURN;

 DECLARE @now datetime2(7)=SYSUTCDATETIME();
 DECLARE @grantReason varchar(16)=CASE @Reason WHEN 'SELF' THEN 'SELF' ELSE 'SECURITY' END;
 UPDATE dbo.AiRememberedConnectionV1 SET RevokedAt=@now WHERE ShaleClientId=@t AND ConnectionId=@ConnectionId AND RevokedAt IS NULL;
 IF @@ROWCOUNT<>1 THROW 59101,'Integration authentication failed.',1;

 -- Original consent can outlive its bootstrap expiry. Always close the original grant and session.
 UPDATE dbo.AiDelegationGrant SET RevokedAt=@now,RevokedByUserId=@u,RevocationReason=@grantReason
 WHERE Id=@parent AND ShaleClientId=@t AND UserId=@u AND RevokedAt IS NULL;
 UPDATE dbo.AiDelegatedSession SET RevokedAt=@now,RevocationReason=@Reason
 WHERE ShaleClientId=@t AND UserId=@u AND IntegrationId=@integration
 AND SessionId=@original AND GrantId=@grant AND RevokedAt IS NULL;

 -- Leaf and credential expiry are immutable. Historical rows still retain their exact relationships.
 UPDATE g SET RevokedAt=@now,RevokedByUserId=@u,RevocationReason=@grantReason
 FROM dbo.AiDelegationGrant g
 JOIN dbo.AiRememberedLeafV1 l ON l.ShaleClientId=g.ShaleClientId AND l.GrantId=g.GrantId
 AND l.IntegrationId=g.IntegrationId AND l.UserId=g.UserId
 WHERE l.ShaleClientId=@t AND l.UserId=@u AND l.IntegrationId=@integration AND l.ConnectionId=@ConnectionId
 AND g.Id<>@parent AND g.RevokedAt IS NULL AND g.ExpiresAt>@now;
 UPDATE s SET RevokedAt=@now,RevocationReason=@Reason FROM dbo.AiDelegatedSession s
 JOIN dbo.AiRememberedLeafV1 l ON l.ShaleClientId=s.ShaleClientId AND l.SessionId=s.SessionId
 AND l.GrantId=s.GrantId AND l.IntegrationId=s.IntegrationId AND l.UserId=s.UserId
 WHERE l.ShaleClientId=@t AND l.UserId=@u AND l.IntegrationId=@integration AND l.ConnectionId=@ConnectionId
 AND s.SessionId<>@original AND s.RevokedAt IS NULL AND s.ExpiresAt>@now;
 UPDATE c SET RevokedAt=@now FROM dbo.AiCimdCredentialV1 c JOIN dbo.AiRememberedLeafV1 l
 ON l.ShaleClientId=c.ShaleClientId AND l.SessionId=c.SessionId AND l.GrantId=c.GrantId
 AND l.IntegrationId=c.IntegrationId AND l.UserId=c.UserId
 WHERE l.ShaleClientId=@t AND l.UserId=@u AND l.IntegrationId=@integration AND l.ConnectionId=@ConnectionId
 AND c.RevokedAt IS NULL AND c.ExpiresAt>@now;
 UPDATE c SET RevokedAt=@now FROM dbo.AiRememberedAccessV1 c JOIN dbo.AiRememberedLeafV1 l
 ON l.ShaleClientId=c.ShaleClientId AND l.SessionId=c.SessionId AND l.GrantId=c.GrantId
 AND l.IntegrationId=c.IntegrationId AND l.UserId=c.UserId
 WHERE l.ShaleClientId=@t AND l.UserId=@u AND l.IntegrationId=@integration AND l.ConnectionId=@ConnectionId
 AND c.RevokedAt IS NULL AND c.ExpiresAt>@now;

 -- The root generation is read under lock. Earlier generations remain usable as replay evidence only.
 UPDATE dbo.AiRememberedRefreshV1 SET RevokedAt=@now
 WHERE ShaleClientId=@t AND ConnectionId=@ConnectionId AND Generation=@generation AND RevokedAt IS NULL;
 UPDATE dbo.UserSessions SET RevokedAt=@now,RevocationReason=CASE @Reason WHEN 'SELF' THEN 'USER_LOGOUT' ELSE 'SECURITY' END,UpdatedAt=@now
 WHERE ShaleClientId=@t AND UserId=@u AND Id=@anchorRow AND RevokedAt IS NULL;
 INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,CorrelationId,Source,Metadata)
 VALUES(@t,@u,'AI_DELEGATION_GRANT',@parent,'DEACTIVATED',@CorrelationId,'SHALE_SERVICE',
 CASE @Reason WHEN 'SELF' THEN N'{"ACTIVE":false,"AI_CONNECTION_EVENT":"DISCONNECTED"}' ELSE N'{"ACTIVE":false,"AI_CONNECTION_EVENT":"REFRESH_REUSE"}' END);
 IF @@ROWCOUNT<>1 THROW 58703,'Connection audit unavailable.',1;
END;
GO

ALTER PROCEDURE dbo.AiPersistentRememberedListConnectionsV1 @WebSessionId uniqueidentifier
AS BEGIN
 SET NOCOUNT ON;SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 THROW 59101,'Fresh session required.',1;
 BEGIN TRY BEGIN TRANSACTION;EXEC dbo.AiLockV1;EXEC dbo.AiActorV1;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),@now datetime2(7)=SYSUTCDATETIME();
 IF NOT EXISTS(SELECT 1 FROM dbo.UserSessions WITH(HOLDLOCK) WHERE ShaleClientId=@t AND UserId=@u AND SessionId=@WebSessionId AND ClientType='WEB' AND RevokedAt IS NULL AND ExpiresAt>@now) THROW 59101,'Current WEB session required.',1;
 -- Status is an owner-facing snapshot; issuance and resource calls still validate their own live authority.
 SELECT TOP(100) r.ConnectionId,i.Name AS ClientName,r.ScopeMask,r.ConsentedAt,r.LastUsedAt,r.IdleExpiresAt,
 CAST(CASE WHEN r.RevokedAt IS NOT NULL OR a.RevokedAt IS NOT NULL OR g.RevokedAt IS NOT NULL THEN 'DISCONNECTED'
 WHEN r.IdleExpiresAt<=@now OR a.ExpiresAt<=@now THEN 'EXPIRED'
 WHEN cap.Id IS NULL OR cap.Enabled=0 OR policy.Id IS NULL OR policy.Enabled=0
 OR original.Id IS NULL OR original.RevokedAt IS NOT NULL OR original.CapabilityRevision<>cap.Revision
 OR a.Id IS NULL OR a.ClientType<>'DESKTOP' OR a.ApplicationInstanceId IS NOT NULL
 OR e.ApplicationId IS NULL OR e.Disabled=1 OR e.Revision<>f.ApplicationRevision OR e.MetadataDigest<>f.MetadataDigest
 OR p.Id IS NULL OR p.State<>'APPROVED' OR p.ClosedAt IS NOT NULL OR p.ExpiresAt<=@now OR p.RowVer<>f.ApprovalVersion
 OR p.ApplicationRevision<>f.ApplicationRevision OR p.IntegrationId<>r.IntegrationId OR (p.ScopeMask & r.ScopeMask)<>r.ScopeMask
 OR i.Status<>'SUSPENDED' OR i.Revision<>1 OR i.RevokedAt IS NOT NULL OR i.ExpiresAt<=@now
 OR (i.ScopeMask & r.ScopeMask)<>r.ScopeMask OR (g.ScopeMask & r.ScopeMask)<>r.ScopeMask
 OR m.ApplicationId IS NULL OR m.FreshUntil<=@now THEN 'UNAVAILABLE'
 ELSE 'CONNECTED' END AS varchar(16)) AS ConnectionState
 FROM dbo.AiRememberedConnectionV1 r
 JOIN dbo.AiUntilRevokedIntegrationV1 i ON i.ShaleClientId=r.ShaleClientId AND i.IntegrationId=r.IntegrationId
 LEFT JOIN dbo.UserSessions a ON a.ShaleClientId=r.ShaleClientId AND a.UserId=r.UserId AND a.SessionId=r.SecuritySessionId
 JOIN dbo.AiDelegationGrant g ON g.ShaleClientId=r.ShaleClientId AND g.UserId=r.UserId AND g.GrantId=r.OriginalGrantId AND g.IntegrationId=r.IntegrationId
 LEFT JOIN dbo.AiDelegatedSession original ON original.ShaleClientId=r.ShaleClientId AND original.UserId=r.UserId
 AND original.SessionId=r.OriginalSessionId AND original.GrantId=r.OriginalGrantId AND original.IntegrationId=r.IntegrationId
 LEFT JOIN dbo.AiProductCapability cap ON cap.Id=1
 LEFT JOIN dbo.TenantAiIntegrationPolicy policy ON policy.ShaleClientId=r.ShaleClientId
 LEFT JOIN dbo.AiCimdFamilyV1 f ON f.ShaleClientId=r.ShaleClientId AND f.UserId=r.UserId AND f.SessionId=r.OriginalSessionId
 AND f.GrantId=r.OriginalGrantId AND f.IntegrationId=r.IntegrationId
 LEFT JOIN dbo.AiExternalApplication e ON e.ApplicationId=f.ApplicationId
 LEFT JOIN dbo.AiUntilRevokedTenantApprovalV1 p ON p.ShaleClientId=r.ShaleClientId AND p.ApprovalId=f.ApprovalId AND p.ApplicationId=f.ApplicationId
 LEFT JOIN dbo.AiCimdPublicationV1 m ON m.ApplicationId=f.ApplicationId AND m.ApplicationRevision=f.ApplicationRevision
 WHERE r.ShaleClientId=@t AND r.UserId=@u ORDER BY r.ConsentedAt DESC,r.ConnectionId;
 COMMIT;END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK;THROW;END CATCH;
END;
GO
