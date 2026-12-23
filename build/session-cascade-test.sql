SET QUOTED_IDENTIFIER ON;
-- Local ShaleDev only. Exercise the real security cascade without persisting AI fixtures.
SET XACT_ABORT ON;
SET NOCOUNT ON;
IF DB_NAME() <> 'ShaleDev' OR @@TRANCOUNT <> 0 OR SERVERPROPERTY('InstanceName') <> 'SQLEXPRESS'
    THROW 51000, 'Requires the local ShaleDev instance and a fresh connection.', 1;
BEGIN TRANSACTION;
DECLARE @t int, @u int, @now datetime2(7)=SYSUTCDATETIME(), @web uniqueidentifier=NEWID(),
    @integration uniqueidentifier=NEWID(), @grant uniqueidentifier=NEWID(), @sid uniqueidentifier=NEWID(),
    @tx uniqueidentifier=NEWID(), @intent binary(32)=CRYPT_GEN_RANDOM(32), @row bigint,
    @client varchar(64)=CONVERT(varchar(36),NEWID()), @version binary(8);
SELECT @t=TenantId,@u=AdminId FROM dbo.ShaleDevFixtures WHERE Code='cedar';
IF @t IS NULL THROW 51001, 'Seed ShaleDev first.', 1;
EXEC sys.sp_set_session_context N'ShaleClientId',@t;
EXEC sys.sp_set_session_context N'PrincipalUserId',@u;
INSERT dbo.UserSessions(ShaleClientId,UserId,SessionId,ClientType,CurrentAccessJti,ExpiresAt)
VALUES(@t,@u,@web,'WEB',NEWID(),DATEADD(hour,1,@now));
INSERT dbo.AiIntegrationRegistration(ShaleClientId,IntegrationId,ClientId,Issuer,Resource,Name,ClientType,Status,ScopeMask,CreatedByUserId,UpdatedByUserId,ExpiresAt)
VALUES(@t,@integration,@client,N'https://issuer.invalid',N'https://resource.invalid','Synthetic cascade','PUBLIC','ACTIVE',1,@u,@u,DATEADD(day,1,@now));
SELECT @version=RowVer FROM dbo.AiIntegrationRegistration WHERE ShaleClientId=@t AND IntegrationId=@integration;
INSERT dbo.AiConsentIntent(ShaleClientId,IntegrationId,UserId,IntentHash,ScopeMask,CreatedAt,ExpiresAt,GrantExpiresAt,ConsumedAt)
VALUES(@t,@integration,@u,@intent,1,@now,DATEADD(minute,5,@now),DATEADD(hour,1,@now),@now);
INSERT dbo.AiDelegationGrant(ShaleClientId,IntegrationId,UserId,GrantId,ScopeMask,ConsentedAt,ExpiresAt)
VALUES(@t,@integration,@u,@grant,1,@now,DATEADD(hour,1,@now));
INSERT dbo.AiAuthorizationTransaction(TransactionId,ShaleClientId,IntegrationId,UserId,WebSessionId,IntentHash,ClientId,Issuer,Resource,
    RedirectUri,Challenge,ClientState,RequestedScopeMask,RegistrationVersion,CreatedAt,IntentExpiresAt,ApprovedScopeMask,CodeHash,IssuedAt,CodeExpiresAt,GrantId,ConsumedAt)
VALUES(@tx,@t,@integration,@u,@web,@intent,@client,N'https://issuer.invalid',N'https://resource.invalid',
    N'https://client.invalid',REPLICATE('x',43),N'fixture',1,@version,@now,DATEADD(minute,5,@now),1,CRYPT_GEN_RANDOM(32),@now,DATEADD(second,60,@now),@grant,@now);
INSERT dbo.AiDelegatedSession(ShaleClientId,IntegrationId,UserId,GrantId,SessionId,ScopeMask,IssuedAt,ExpiresAt,IdleExpiresAt,
    RefreshGeneration,ClientId,Issuer,Resource,ConsentAt,CapabilityRevision,TransactionId)
VALUES(@t,@integration,@u,@grant,@sid,1,@now,DATEADD(hour,1,@now),DATEADD(hour,1,@now),
    0,@client,N'https://issuer.invalid',N'https://resource.invalid',@now,1,@tx);
SET @row=SCOPE_IDENTITY();
INSERT dbo.AiOAuthCredential(ShaleClientId,IntegrationId,UserId,GrantId,SessionId,CredentialHash,Kind,ScopeMask,Generation,IssuedAt,ExpiresAt)
SELECT @t,@integration,@u,@grant,@sid,CRYPT_GEN_RANDOM(32),kind,1,0,@now,DATEADD(minute,4,@now)
FROM (VALUES('ACCESS'),('REFRESH')) v(kind);

-- Session eligibility shared by AiValidateAccessV1 and AiRefreshCredentialsV1.
DECLARE @eligible int;
SELECT @eligible=COUNT(*) FROM dbo.AiOAuthCredential c JOIN dbo.AiDelegatedSession s
 ON s.ShaleClientId=c.ShaleClientId AND s.SessionId=c.SessionId
 WHERE c.ShaleClientId=@t AND c.SessionId=@sid AND c.RevokedAt IS NULL AND s.RevokedAt IS NULL;
IF @eligible<>2 THROW 51002, 'Missing delegated credentials before revocation.', 1;
SAVE TRANSACTION BeforeRevoke;
DECLARE @changed TABLE (SessionId uniqueidentifier);
EXECUTE AS USER = 'shale_runtime';
UPDATE dbo.UserSessions SET RevokedAt=SYSUTCDATETIME(),RevocationReason='ADMIN_REVOKED',UpdatedAt=SYSUTCDATETIME()
OUTPUT INSERTED.SessionId INTO @changed WHERE ShaleClientId=@t AND SessionId=@web;
REVERT;
IF NOT EXISTS(SELECT 1 FROM @changed WHERE SessionId=@web) THROW 51003, 'Missing revoked web session.', 1;
IF NOT EXISTS(SELECT 1 FROM dbo.AiDelegatedSession WHERE ShaleClientId=@t AND SessionId=@sid AND RevokedAt IS NOT NULL AND RevocationReason='SECURITY')
 THROW 51004, 'Delegated authorization still active.', 1;
IF EXISTS(SELECT 1 FROM dbo.AiOAuthCredential c JOIN dbo.AiDelegatedSession s
 ON s.ShaleClientId=c.ShaleClientId AND s.SessionId=c.SessionId
 WHERE c.ShaleClientId=@t AND c.SessionId=@sid AND c.RevokedAt IS NULL AND s.RevokedAt IS NULL)
 THROW 51005, 'Credential retained an active delegated session.', 1;
IF (SELECT COUNT(*) FROM dbo.EntityActionAuditLog WHERE ShaleClientId=@t AND EntityType='AI_DELEGATED_SESSION' AND EntityId=@row AND Action='DEACTIVATED' AND ActorUserId=@u)<>1
 THROW 51006, 'Missing cascade audit.', 1;
ROLLBACK TRANSACTION BeforeRevoke;
IF EXISTS(SELECT 1 FROM dbo.AiDelegatedSession WHERE ShaleClientId=@t AND SessionId=@sid AND RevokedAt IS NOT NULL)
 OR EXISTS(SELECT 1 FROM dbo.EntityActionAuditLog WHERE ShaleClientId=@t AND EntityType='AI_DELEGATED_SESSION' AND EntityId=@row)
 OR EXISTS(SELECT 1 FROM dbo.UserSessions WHERE ShaleClientId=@t AND SessionId=@web AND RevokedAt IS NOT NULL)
 THROW 51007, 'Cascade rollback failed.', 1;
ROLLBACK TRANSACTION;
PRINT 'Web session, delegated authorization, credential eligibility, cascade audit and rollback verified.';
