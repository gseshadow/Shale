/* Generated private successor: original metadata, account, tenant, scope, key and control checks retained.
   Only the independently issued native anchor replaces original WEB liveness. No grants. */
CREATE PROCEDURE dbo.AiRememberedOAuthAuthorityV1
 @ApplicationId uniqueidentifier,@Revision bigint,@Approval uniqueidentifier,@ApprovalVersion varbinary(max),@Digest varbinary(max),
 @External nvarchar(max),@Issuer nvarchar(max),@Resource nvarchar(max),@Integration uniqueidentifier,@Anchor uniqueidentifier,@Scopes tinyint,
 @Method varchar(max),@Key uniqueidentifier,@RequireFresh bit,@Deadline datetime2(7) OUTPUT
AS BEGIN
 SET NOCOUNT ON;
 IF @@TRANCOUNT<>1 THROW 59501,'CIMD authority unavailable.',1;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),@held bigint;
 SELECT @held=Revision FROM dbo.AiExternalApplication WITH(HOLDLOCK) WHERE ApplicationId=@ApplicationId;
 SELECT @held=Id FROM dbo.AiTenantApplicationApproval WITH(HOLDLOCK) WHERE ShaleClientId=@t AND ApprovalId=@Approval;
 SELECT @held=Id FROM dbo.AiIntegrationRegistration WITH(HOLDLOCK) WHERE ShaleClientId=@t AND IntegrationId=@Integration;
 EXEC dbo.AiActorV1; EXEC dbo.AiEnabledV1;
 SET @Deadline=NULL;
 DECLARE @now datetime2(7)=SYSUTCDATETIME();
 SELECT @Deadline=d.Deadline FROM dbo.AiExternalApplication e
 JOIN dbo.AiTenantApplicationApproval p ON p.ApplicationId=e.ApplicationId AND p.ShaleClientId=@t AND p.ApprovalId=@Approval
 JOIN dbo.AiIntegrationRegistration i ON i.ShaleClientId=@t AND i.IntegrationId=p.IntegrationId
 JOIN dbo.UserSessions w WITH(HOLDLOCK) ON w.ShaleClientId=@t AND w.UserId=@u AND w.SessionId=@Anchor
 JOIN dbo.AiCimdPublicationV1 m WITH(HOLDLOCK) ON m.ApplicationId=e.ApplicationId AND m.ApplicationRevision=e.Revision
 LEFT JOIN dbo.AiIntegrationClientKey k WITH(HOLDLOCK) ON k.ShaleClientId=@t AND k.IntegrationId=i.IntegrationId AND k.CredentialId=@Key
 CROSS APPLY(SELECT MIN(v.Expiry) Deadline FROM(VALUES(p.ExpiresAt),(i.ExpiresAt),(w.ExpiresAt),(COALESCE(k.ExpiresAt,p.ExpiresAt)))v(Expiry))d
 WHERE e.ApplicationId=@ApplicationId AND e.Revision=@Revision AND e.MetadataDigest=@Digest AND (e.Source='CIMD' OR (e.Source='DCR' AND EXISTS(SELECT 1 FROM dbo.AiDcrMetadataV2 dm WHERE dm.ApplicationId=e.ApplicationId AND dm.ApplicationRevision=e.Revision AND dm.MetadataDigest=e.MetadataDigest) AND EXISTS(SELECT 1 FROM dbo.AiExternalControlV2 WITH(HOLDLOCK) WHERE Id=1 AND Enabled=1))) AND e.Disabled=0 AND (e.Source<>'DCR' OR EXISTS(SELECT 1 FROM dbo.AiDcrMetadataV2 ds WHERE ds.ApplicationId=e.ApplicationId AND ds.ApplicationRevision=e.Revision AND (ds.ScopeMask & @Scopes)=@Scopes))
 AND e.ExternalClientId=@External COLLATE Latin1_General_100_BIN2 AND DATALENGTH(e.ExternalClientId)=DATALENGTH(@External)
 AND e.Issuer=@Issuer COLLATE Latin1_General_100_BIN2 AND DATALENGTH(e.Issuer)=DATALENGTH(@Issuer)
 AND e.Resource=@Resource COLLATE Latin1_General_100_BIN2 AND DATALENGTH(e.Resource)=DATALENGTH(@Resource)
 AND p.ApplicationRevision=@Revision AND p.RowVer=@ApprovalVersion AND DATALENGTH(@ApprovalVersion)=8 AND p.State='APPROVED' AND p.ClosedAt IS NULL
 AND p.IntegrationId=@Integration AND @Scopes BETWEEN 1 AND 3 AND (p.ScopeMask & @Scopes)=@Scopes
 AND i.Status='SUSPENDED' AND i.Revision=1 AND i.RevokedAt IS NULL AND (i.ScopeMask & @Scopes)=@Scopes
 AND i.Issuer=e.Issuer AND DATALENGTH(i.Issuer)=DATALENGTH(e.Issuer) AND i.Resource=e.Resource AND DATALENGTH(i.Resource)=DATALENGTH(e.Resource)
 AND w.ClientType='DESKTOP' AND w.ApplicationInstanceId IS NULL AND w.RevokedAt IS NULL
 AND (@RequireFresh=0 OR m.FreshUntil>@now)
 AND ((@Method='none' AND DATALENGTH(@Method)=4 AND i.ClientType='PUBLIC' AND @Key IS NULL AND (e.MethodMask & 1)=1)
 OR (@Method='private_key_jwt' AND DATALENGTH(@Method)=15 AND i.ClientType='CONFIDENTIAL' AND (e.MethodMask & 2)=2 AND @Key IS NOT NULL
 AND k.RevokedAt IS NULL AND k.Algorithm='RS256' AND k.ValidFrom<=@now AND k.ExpiresAt>@now
 AND EXISTS(SELECT 1 FROM dbo.AiCimdKeyBindingV1 b WHERE b.ShaleClientId=@t AND b.IntegrationId=@Integration AND b.ApplicationId=@ApplicationId AND b.ApplicationRevision=@Revision AND b.CredentialId=@Key)))
 AND EXISTS(SELECT 1 FROM dbo.AiCimdProofControlV1 WITH(HOLDLOCK) WHERE Id=1 AND Enabled=1)
 AND EXISTS(SELECT 1 FROM dbo.AiCimdOAuthControlV1 WITH(HOLDLOCK) WHERE Id=1 AND Enabled=1);
 IF @Deadline IS NULL OR @Deadline<=SYSUTCDATETIME() THROW 59501,'CIMD authority unavailable.',1;
END;
GO
/* Private full live authority composition. Called under capability/tenant locks by the
   versioned public root; no request can choose this namespace or supply identity snapshots. */
CREATE PROCEDURE dbo.AiRememberedRequireAuthorityV1 @ConnectionId uniqueidentifier,@RequireFresh bit,
 @ScopeMask tinyint OUTPUT,@Deadline datetime2(7) OUTPUT
AS BEGIN
 SET NOCOUNT ON;SET XACT_ABORT ON;SET @ScopeMask=NULL;SET @Deadline=NULL;
 IF @@TRANCOUNT<>1 OR XACT_STATE()<>1 OR @ConnectionId IS NULL OR @RequireFresh IS NULL
 THROW 59101,'Integration authentication failed.',1;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),
 @application uniqueidentifier,@revision bigint,@approval uniqueidentifier,@version binary(8),@digest binary(32),
 @external nvarchar(2048),@issuer nvarchar(256),@resource nvarchar(256),@integration uniqueidentifier,
 @anchor uniqueidentifier,@method varchar(16),@key uniqueidentifier,@idle datetime2(7),@sample datetime2(7);
 SELECT @application=f.ApplicationId,@revision=f.ApplicationRevision,@approval=f.ApprovalId,@version=f.ApprovalVersion,
 @digest=f.MetadataDigest,@external=f.ExternalClientId,@issuer=f.Issuer,@resource=f.Resource,@integration=r.IntegrationId,
 @anchor=r.SecuritySessionId,@ScopeMask=r.ScopeMask,@method=f.AuthMethod,@key=f.CredentialId
 FROM dbo.AiRememberedConnectionV1 r WITH(HOLDLOCK)
 JOIN dbo.AiCimdFamilyV1 f WITH(HOLDLOCK) ON f.ShaleClientId=r.ShaleClientId AND f.SessionId=r.OriginalSessionId
 AND f.GrantId=r.OriginalGrantId AND f.IntegrationId=r.IntegrationId AND f.UserId=r.UserId
 JOIN dbo.AiDelegationGrant g WITH(HOLDLOCK) ON g.ShaleClientId=r.ShaleClientId AND g.GrantId=r.OriginalGrantId
 AND g.IntegrationId=r.IntegrationId AND g.UserId=r.UserId
 JOIN dbo.AiDelegatedSession original WITH(HOLDLOCK) ON original.ShaleClientId=r.ShaleClientId AND original.SessionId=r.OriginalSessionId AND original.GrantId=r.OriginalGrantId AND original.IntegrationId=r.IntegrationId AND original.UserId=r.UserId
 JOIN dbo.AiProductCapability cap WITH(HOLDLOCK) ON cap.Id=1 AND cap.Enabled=1 AND original.CapabilityRevision=cap.Revision
 WHERE r.ShaleClientId=@t AND r.UserId=@u AND r.ConnectionId=@ConnectionId AND r.RevokedAt IS NULL AND g.RevokedAt IS NULL AND original.RevokedAt IS NULL
 AND (g.ScopeMask & r.ScopeMask)=r.ScopeMask;
 IF @ScopeMask IS NULL THROW 59101,'Integration authentication failed.',1;
 EXEC dbo.AiRememberedRequireLifetimeV1 @ConnectionId,@sample OUTPUT,@idle OUTPUT;
 EXEC dbo.AiRememberedOAuthAuthorityV1 @application,@revision,@approval,@version,@digest,@external,@issuer,@resource,
 @integration,@anchor,@ScopeMask,@method,@key,@RequireFresh,@Deadline OUTPUT;
 IF @idle<@Deadline SET @Deadline=@idle;
 /* Re-sample after metadata/application lock waits; an expired idle window cannot be renewed. */
 IF @Deadline IS NULL OR @Deadline<=SYSUTCDATETIME() THROW 59101,'Integration authentication failed.',1;
END;
GO
