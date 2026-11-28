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
