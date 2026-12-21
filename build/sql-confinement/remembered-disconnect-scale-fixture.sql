-- Task-owned SQL Server only. Parameters come from the native test's newly issued root.
SET NOCOUNT ON;
SET XACT_ABORT ON;
DECLARE @root uniqueidentifier=?, @generations int=?, @currentHash binary(32)=?;
IF @generations NOT IN(1000,5000,10000) THROW 59800,'Unexpected disposable benchmark scale.',1;
DECLARE @t int,@u int,@integration uniqueidentifier,@original uniqueidentifier,@originalGrant uniqueidentifier,@scope tinyint,@revision bigint,@issued datetime2(7);
DECLARE @now datetime2(7)=SYSUTCDATETIME();
SELECT @t=ShaleClientId,@u=UserId,@integration=IntegrationId,@original=OriginalSessionId,
 @originalGrant=OriginalGrantId,@scope=ScopeMask FROM dbo.AiRememberedConnectionV1 WHERE ConnectionId=@root AND RefreshGeneration=0;
IF @t<>7 OR @u<>72 OR @original IS NULL THROW 59800,'Disposable root missing.',1;
SELECT @revision=CapabilityRevision,@issued=IssuedAt FROM dbo.AiDelegatedSession WHERE ShaleClientId=@t AND SessionId=@original;
DECLARE @originId bigint=(SELECT Id FROM dbo.AiDelegationGrant WHERE ShaleClientId=@t AND GrantId=@originalGrant);
DECLARE @history table(Generation int PRIMARY KEY, GrantId uniqueidentifier, SessionId uniqueidentifier,
 LeafIssued datetime2(7), RefreshIssued datetime2(7), Correlation uniqueidentifier);
INSERT @history
SELECT n,NEWID(),NEWID(),DATEADD(minute,6*(n-@generations),DATEADD(second,-1,@now)),
 DATEADD(microsecond,n-@generations, @now),NEWID()
FROM (SELECT TOP(@generations) CONVERT(int,ROW_NUMBER() OVER(ORDER BY a.object_id,b.object_id)) n
 FROM sys.all_objects a CROSS JOIN sys.all_objects b ORDER BY a.object_id,b.object_id) sequence;
BEGIN TRANSACTION;
UPDATE dbo.AiRememberedRefreshV1 SET ConsumedAt=@now WHERE ShaleClientId=@t AND ConnectionId=@root AND Generation=0;
INSERT dbo.AiRememberedRefreshV1(ShaleClientId,ConnectionId,CredentialHash,Generation,IssuedAt,ConsumedAt)
SELECT @t,@root,CASE WHEN Generation=@generations THEN @currentHash ELSE HASHBYTES('SHA2_256',CONVERT(binary(16),NEWID())) END,
 Generation, CASE WHEN RefreshIssued<@issued THEN @issued ELSE RefreshIssued END,
 CASE WHEN Generation<@generations THEN @now END FROM @history;
UPDATE dbo.AiRememberedConnectionV1 SET RefreshGeneration=@generations WHERE ShaleClientId=@t AND ConnectionId=@root;
INSERT dbo.AiDelegationGrant(ShaleClientId,IntegrationId,UserId,GrantId,ScopeMask,ConsentedAt,ExpiresAt)
 SELECT @t,@integration,@u,GrantId,@scope,LeafIssued,DATEADD(hour,1,LeafIssued) FROM @history;
INSERT dbo.AiDelegatedSession(ShaleClientId,IntegrationId,UserId,GrantId,SessionId,ScopeMask,IssuedAt,ExpiresAt,IdleExpiresAt,RefreshGeneration,ClientId,Issuer,Resource,ConsentAt,CapabilityRevision)
 SELECT @t,@integration,@u,h.GrantId,h.SessionId,@scope,h.LeafIssued,DATEADD(hour,1,h.LeafIssued),
 DATEADD(hour,1,h.LeafIssued),h.Generation,s.ClientId,s.Issuer,s.Resource,h.LeafIssued,@revision
 FROM @history h CROSS JOIN dbo.AiDelegatedSession s WHERE s.ShaleClientId=@t AND s.SessionId=@original;
INSERT dbo.AiRememberedLeafV1(ShaleClientId,SessionId,GrantId,IntegrationId,UserId,ConnectionId)
 SELECT @t,SessionId,GrantId,@integration,@u,@root FROM @history;
INSERT dbo.AiRememberedAccessV1(ShaleClientId,IntegrationId,UserId,GrantId,SessionId,CredentialHash,Kind,ScopeMask,Generation,IssuedAt,ExpiresAt)
 SELECT @t,@integration,@u,GrantId,SessionId,HASHBYTES('SHA2_256',CONVERT(binary(16),NEWID())),'ACCESS',@scope,Generation,LeafIssued,DATEADD(minute,5,LeafIssued) FROM @history;
INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,CorrelationId,OccurredAt,Source,Metadata)
 SELECT @t,@u,'AI_DELEGATION_GRANT',@originId,'UPDATED',Correlation,LeafIssued,'SHALE_SERVICE',N'{"AI_CONNECTION_EVENT":"REFRESHED"}' FROM @history;
INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,ParentEntityType,ParentEntityId,CorrelationId,OccurredAt,Source,Metadata)
 SELECT @t,@u,'AI_DELEGATION_GRANT',g.Id,'CREATED','AI_DELEGATION_GRANT',@originId,h.Correlation,h.LeafIssued,'SHALE_SERVICE',CONCAT(N'{"AI_SCOPE_MASK":',@scope,N'}')
 FROM @history h JOIN dbo.AiDelegationGrant g ON g.ShaleClientId=@t AND g.GrantId=h.GrantId
 UNION ALL
 SELECT @t,@u,'AI_DELEGATED_SESSION',s.Id,'CREATED','AI_DELEGATION_GRANT',g.Id,h.Correlation,h.LeafIssued,'SHALE_SERVICE',CONCAT(N'{"AI_SCOPE_MASK":',@scope,N'}')
 FROM @history h JOIN dbo.AiDelegationGrant g ON g.ShaleClientId=@t AND g.GrantId=h.GrantId
 JOIN dbo.AiDelegatedSession s ON s.ShaleClientId=@t AND s.SessionId=h.SessionId;
COMMIT;
