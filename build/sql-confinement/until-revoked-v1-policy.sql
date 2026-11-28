/* Private additive UNTIL_REVOKED_V1 policy. Not an installation or production activation script.
   Frozen approval/registration dates, procedures and receipts are never modified. */
CREATE TABLE dbo.AiUntilRevokedApprovalV1(
 Id bigint IDENTITY NOT NULL CONSTRAINT PK_AiUntilRevokedApprovalV1 PRIMARY KEY,
 ShaleClientId int NOT NULL,
 ApprovalId uniqueidentifier NOT NULL,
 IntegrationId uniqueidentifier NOT NULL,
 ApplicationId uniqueidentifier NOT NULL,
 ApplicationRevision bigint NOT NULL,
 ApprovalVersion binary(8) NOT NULL,
 MetadataDigest binary(32) NOT NULL,
 ScopeMask tinyint NOT NULL CONSTRAINT CK_AiUntilRevokedApprovalV1_Scope CHECK(ScopeMask BETWEEN 1 AND 3),
 GrantedByUserId int NOT NULL,
 GrantedAt datetime2(7) NOT NULL CONSTRAINT DF_AiUntilRevokedApprovalV1_Granted DEFAULT(SYSUTCDATETIME()),
 CONSTRAINT UQ_AiUntilRevokedApprovalV1_Approval UNIQUE(ShaleClientId,ApprovalId),
 CONSTRAINT FK_AiUntilRevokedApprovalV1_Approval FOREIGN KEY(ShaleClientId,ApprovalId) REFERENCES dbo.AiTenantApplicationApproval(ShaleClientId,ApprovalId),
 CONSTRAINT FK_AiUntilRevokedApprovalV1_Integration FOREIGN KEY(ShaleClientId,IntegrationId) REFERENCES dbo.AiIntegrationRegistration(ShaleClientId,IntegrationId),
 CONSTRAINT FK_AiUntilRevokedApprovalV1_Revision FOREIGN KEY(ApplicationId,ApplicationRevision) REFERENCES dbo.AiExternalApplicationRevision(ApplicationId,Revision),
 CONSTRAINT FK_AiUntilRevokedApprovalV1_Actor FOREIGN KEY(ShaleClientId,GrantedByUserId) REFERENCES dbo.Users(ShaleClientId,Id)
);
GO
ALTER SECURITY POLICY sec.TenantFilter
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiUntilRevokedApprovalV1,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiUntilRevokedApprovalV1 AFTER INSERT,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiUntilRevokedApprovalV1 AFTER UPDATE;
GO
CREATE TRIGGER dbo.AiUntilRevokedImmutableV1 ON dbo.AiUntilRevokedApprovalV1 AFTER UPDATE,DELETE
AS BEGIN SET NOCOUNT ON;IF EXISTS(SELECT 1 FROM deleted) THROW 59820,'Persistent approval history is immutable.',1;END;
GO
/* The bound predecessor approval is a live revocation/scope/version authority, not a lifetime clock.
   A grant does not survive approval replacement, reduction, publication change or integration revocation. */
CREATE VIEW dbo.AiUntilRevokedTrustV1 AS
SELECT t.Id,t.ShaleClientId,t.ApprovalId,t.IntegrationId,t.ApplicationId,t.ApplicationRevision,
 t.ApprovalVersion,t.MetadataDigest,t.ScopeMask,t.GrantedByUserId,t.GrantedAt
FROM dbo.AiUntilRevokedApprovalV1 t
JOIN dbo.AiTenantApplicationApproval p ON p.ShaleClientId=t.ShaleClientId AND p.ApprovalId=t.ApprovalId
 AND p.IntegrationId=t.IntegrationId AND p.ApplicationId=t.ApplicationId AND p.ApplicationRevision=t.ApplicationRevision
 AND p.RowVer=t.ApprovalVersion AND p.ScopeMask=t.ScopeMask AND p.State='APPROVED' AND p.ClosedAt IS NULL
JOIN dbo.AiExternalApplication e ON e.ApplicationId=t.ApplicationId AND e.Revision=t.ApplicationRevision
 AND e.MetadataDigest=t.MetadataDigest AND e.Disabled=0
JOIN dbo.AiIntegrationRegistration i ON i.ShaleClientId=t.ShaleClientId AND i.IntegrationId=t.IntegrationId
 AND i.Status='SUSPENDED' AND i.Revision=1 AND i.RevokedAt IS NULL AND i.ScopeMask=t.ScopeMask
 AND i.Issuer=e.Issuer AND DATALENGTH(i.Issuer)=DATALENGTH(e.Issuer)
 AND i.Resource=e.Resource AND DATALENGTH(i.Resource)=DATALENGTH(e.Resource);
GO
/* A fresh, explicit administrator grant is mandatory. This never repairs expired predecessor rows. */
CREATE PROCEDURE dbo.AiGrantUntilRevokedApprovalV1
 @ApprovalId uniqueidentifier,@ExpectedApprovalVersion varbinary(max),@CorrelationId uniqueidentifier
AS BEGIN
 SET NOCOUNT ON;SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 THROW 59820,'Fresh persistent approval lease required.',1;
 IF @ApprovalId IS NULL OR @ExpectedApprovalVersion IS NULL OR DATALENGTH(@ExpectedApprovalVersion)<>8 OR @CorrelationId IS NULL
 THROW 59820,'Persistent approval unavailable.',1;
 BEGIN TRY BEGIN TRANSACTION;
 EXEC dbo.AiLockV1;EXEC dbo.AiActorV1 @Admin=1;EXEC dbo.AiEnabledV1;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),
 @id bigint,@application uniqueidentifier,@revision bigint,@integration uniqueidentifier,@digest binary(32),@scopes tinyint,
 @now datetime2(7),@held bigint;
 SELECT @held=Id FROM dbo.AiTenantApplicationApproval WITH(UPDLOCK,HOLDLOCK) WHERE ShaleClientId=@t AND ApprovalId=@ApprovalId;
 SELECT @held=i.Id FROM dbo.AiIntegrationRegistration i WITH(HOLDLOCK) JOIN dbo.AiTenantApplicationApproval p ON p.ShaleClientId=i.ShaleClientId AND p.IntegrationId=i.IntegrationId WHERE p.ShaleClientId=@t AND p.ApprovalId=@ApprovalId;
 SELECT @held=e.Revision FROM dbo.AiExternalApplication e WITH(HOLDLOCK) JOIN dbo.AiTenantApplicationApproval p ON p.ApplicationId=e.ApplicationId WHERE p.ShaleClientId=@t AND p.ApprovalId=@ApprovalId;
 SET @now=SYSUTCDATETIME();
 SELECT @id=p.Id,@application=p.ApplicationId,@revision=p.ApplicationRevision,@integration=p.IntegrationId,@digest=e.MetadataDigest,@scopes=p.ScopeMask
 FROM dbo.AiTenantApplicationApproval p
 JOIN dbo.AiExternalApplication e ON e.ApplicationId=p.ApplicationId AND e.Revision=p.ApplicationRevision AND e.Disabled=0
 JOIN dbo.AiIntegrationRegistration i ON i.ShaleClientId=p.ShaleClientId AND i.IntegrationId=p.IntegrationId
 WHERE p.ShaleClientId=@t AND p.ApprovalId=@ApprovalId AND p.RowVer=@ExpectedApprovalVersion
 AND p.State='APPROVED' AND p.ClosedAt IS NULL AND p.ExpiresAt>@now AND p.ScopeMask BETWEEN 1 AND 3
 AND i.Status='SUSPENDED' AND i.Revision=1 AND i.RevokedAt IS NULL AND i.ExpiresAt>@now AND i.ScopeMask=p.ScopeMask
 AND i.Issuer=e.Issuer AND DATALENGTH(i.Issuer)=DATALENGTH(e.Issuer)
 AND i.Resource=e.Resource AND DATALENGTH(i.Resource)=DATALENGTH(e.Resource);
 IF @id IS NULL THROW 59820,'Fresh reviewed approval required.',1;
 IF NOT EXISTS(SELECT 1 FROM dbo.AiUntilRevokedApprovalV1 WITH(UPDLOCK,HOLDLOCK) WHERE ShaleClientId=@t AND ApprovalId=@ApprovalId) BEGIN
 INSERT dbo.AiUntilRevokedApprovalV1(ShaleClientId,ApprovalId,IntegrationId,ApplicationId,ApplicationRevision,ApprovalVersion,MetadataDigest,ScopeMask,GrantedByUserId,GrantedAt)
 VALUES(@t,@ApprovalId,@integration,@application,@revision,CONVERT(binary(8),@ExpectedApprovalVersion),@digest,@scopes,@u,@now);
 INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,CorrelationId,Source,Metadata)
 VALUES(@t,@u,'AI_APPLICATION_APPROVAL',@id,'UPDATED',@CorrelationId,'SHALE_SERVICE',CONCAT(N'{"AI_SCOPE_MASK":',@scopes,N',"AI_APPROVAL_STATE":"APPROVED","AI_APPROVAL_LIFETIME":"UNTIL_REVOKED"}'));
 IF @@ROWCOUNT<>1 THROW 59820,'Persistent approval audit unavailable.',1;
 END;
 IF NOT EXISTS(SELECT 1 FROM dbo.AiUntilRevokedTrustV1 WHERE ShaleClientId=@t AND ApprovalId=@ApprovalId AND ApprovalVersion=@ExpectedApprovalVersion)
 THROW 59820,'Persistent approval binding unavailable.',1;
 SELECT CONVERT(bit,1) AS UntilRevoked;
 COMMIT TRANSACTION;
 END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK TRANSACTION;THROW;END CATCH;
END;
GO
CREATE VIEW dbo.AiUntilRevokedTenantApprovalV1 AS
SELECT p.Id,
 p.ApprovalId,
 p.ShaleClientId,
 p.ApplicationId,
 p.ApplicationRevision,
 p.IntegrationId,
 CASE WHEN p.State='APPROVED' AND t.Id IS NULL THEN CONVERT(varchar(8),'PENDING') ELSE p.State END AS State,
 p.RequestedScopeMask,
 p.ScopeMask,
 p.RequestedByUserId,
 p.UpdatedByUserId,
 p.CreatedAt,
 p.UpdatedAt,
 CASE WHEN t.Id IS NOT NULL THEN CONVERT(datetime2(7),'9999-12-31T23:59:59.9999999',126) ELSE p.ExpiresAt END AS ExpiresAt,
 p.ClosedAt,
 p.RowVer
FROM dbo.AiTenantApplicationApproval p LEFT JOIN dbo.AiUntilRevokedTrustV1 t ON t.ShaleClientId=p.ShaleClientId AND t.ApprovalId=p.ApprovalId;
GO

CREATE VIEW dbo.AiUntilRevokedIntegrationV1 AS
SELECT i.Id,
 i.ShaleClientId,
 i.IntegrationId,
 i.ClientId,
 i.Issuer,
 i.Resource,
 i.Name,
 i.ClientType,
 i.Status,
 i.ScopeMask,
 i.CreatedAt,
 i.CreatedByUserId,
 i.UpdatedAt,
 i.UpdatedByUserId,
 CASE WHEN t.Id IS NOT NULL THEN CONVERT(datetime2(7),'9999-12-31T23:59:59.9999999',126) ELSE i.ExpiresAt END AS ExpiresAt,
 i.RevokedAt,
 i.RevokedByUserId,
 i.RevocationReason,
 i.Revision,
 i.RowVer
FROM dbo.AiIntegrationRegistration i LEFT JOIN dbo.AiUntilRevokedTrustV1 t ON t.ShaleClientId=i.ShaleClientId AND t.IntegrationId=i.IntegrationId;
GO
