CREATE VIEW dbo.AiRememberedFamilyV1 AS
SELECT l.ShaleClientId,l.SessionId,l.GrantId,l.IntegrationId,l.UserId,r.SecuritySessionId AS WebSessionId,f.ApplicationId,f.ApplicationRevision,f.ApprovalId,f.ApprovalVersion,f.MetadataDigest,f.ExternalClientId,f.ClientId,f.Issuer,f.Resource,f.CredentialId,f.AuthMethod,f.ConsumedAt,f.DeniedAt
FROM dbo.AiRememberedLeafV1 l JOIN dbo.AiRememberedConnectionV1 r ON r.ShaleClientId=l.ShaleClientId AND r.ConnectionId=l.ConnectionId AND r.UserId=l.UserId AND r.IntegrationId=l.IntegrationId
JOIN dbo.AiCimdFamilyV1 f ON f.ShaleClientId=r.ShaleClientId AND f.SessionId=r.OriginalSessionId AND f.GrantId=r.OriginalGrantId AND f.IntegrationId=r.IntegrationId AND f.UserId=r.UserId;
GO
CREATE PROCEDURE dbo.AiRememberedDataLocateAccessOwnerV1 @ProofDigest varbinary(max),
 @t int OUTPUT,@u int OUTPUT,@IntegrationId uniqueidentifier OUTPUT,@GrantId uniqueidentifier OUTPUT,@SessionId uniqueidentifier OUTPUT,
 @AccessCredentialId bigint OUTPUT,@ClientId varchar(64) OUTPUT,@KeyId uniqueidentifier OUTPUT,@Issuer nvarchar(256) OUTPUT,@Resource nvarchar(256) OUTPUT
 WITH EXECUTE AS OWNER AS BEGIN
 SET NOCOUNT ON;
 IF USER_NAME()<>N'dbo' OR @ProofDigest IS NULL OR DATALENGTH(@ProofDigest)<>32 THROW 59101,'Integration authentication failed.',1;
 DECLARE @fixedDigest binary(32)=CONVERT(binary(32),@ProofDigest);
 SET @t=NULL; SET @u=NULL; SET @AccessCredentialId=NULL;
 SELECT @t=c.ShaleClientId,@u=c.UserId,@IntegrationId=c.IntegrationId,@GrantId=c.GrantId,@SessionId=c.SessionId,@AccessCredentialId=c.Id,
 @ClientId=s.ClientId,@KeyId=s.CredentialId,@Issuer=d.Issuer,@Resource=d.Resource
 FROM dbo.AiRememberedAccessV1 c JOIN dbo.AiDelegatedSession s ON s.ShaleClientId=c.ShaleClientId AND s.UserId=c.UserId AND s.IntegrationId=c.IntegrationId AND s.GrantId=c.GrantId AND s.SessionId=c.SessionId
 JOIN dbo.AiRememberedFamilyV1 a ON a.ShaleClientId=s.ShaleClientId AND a.SessionId=s.SessionId AND s.TransactionId IS NULL AND a.UserId=s.UserId AND a.IntegrationId=s.IntegrationId AND a.GrantId=s.GrantId
 JOIN dbo.AiIntegrationRegistration i ON i.ShaleClientId=s.ShaleClientId AND i.IntegrationId=s.IntegrationId
 JOIN dbo.AiCaseDataDeployment d ON d.Id=1 AND d.Contract='case-read-v1'
 WHERE c.CredentialHash=@fixedDigest AND c.Kind='ACCESS'
 AND s.ClientId=i.ClientId AND DATALENGTH(s.ClientId)=DATALENGTH(i.ClientId) AND s.ClientId=a.ClientId AND DATALENGTH(s.ClientId)=DATALENGTH(a.ClientId)
 AND s.Issuer=d.Issuer AND DATALENGTH(s.Issuer)=DATALENGTH(d.Issuer) AND i.Issuer=d.Issuer AND DATALENGTH(i.Issuer)=DATALENGTH(d.Issuer) AND a.Issuer=d.Issuer AND DATALENGTH(a.Issuer)=DATALENGTH(d.Issuer)
 AND s.Resource=d.Resource AND DATALENGTH(s.Resource)=DATALENGTH(d.Resource) AND i.Resource=d.Resource AND DATALENGTH(i.Resource)=DATALENGTH(d.Resource) AND a.Resource=d.Resource AND DATALENGTH(a.Resource)=DATALENGTH(d.Resource);
 IF @AccessCredentialId IS NULL OR @t IS NULL OR @u IS NULL THROW 59101,'Integration authentication failed.',1;
END;

GO
CREATE PROCEDURE dbo.AiRememberedDataLoadAuthorityV1 @ProofDigest varbinary(max),@InvocationId uniqueidentifier,@CorrelationId uniqueidentifier,@Live bit,@RequireInvocation bit,@RequiredScope tinyint,
 @t int OUTPUT,@u int OUTPUT,@IntegrationId uniqueidentifier OUTPUT,@GrantId uniqueidentifier OUTPUT,@SessionId uniqueidentifier OUTPUT,
 @AccessCredentialId bigint OUTPUT,@ClientId varchar(64) OUTPUT,@KeyId uniqueidentifier OUTPUT,@Issuer nvarchar(256) OUTPUT,@Resource nvarchar(256) OUTPUT,
 @mask tinyint OUTPUT,@deadline datetime2(7) OUTPUT,@revision bigint OUTPUT,@policy bigint OUTPUT,@registration bigint OUTPUT,@grantRevision bigint OUTPUT
AS BEGIN
 SET NOCOUNT ON;
 IF @@TRANCOUNT<>1 OR @ProofDigest IS NULL OR DATALENGTH(@ProofDigest)<>32 OR @InvocationId IS NULL OR @CorrelationId IS NULL THROW 59101,'Integration authentication failed.',1;
 DECLARE @fixedDigest binary(32)=CONVERT(binary(32),@ProofDigest);
 EXEC dbo.AiRememberedDataLocateAccessOwnerV1 @ProofDigest,@t OUTPUT,@u OUTPUT,@IntegrationId OUTPUT,@GrantId OUTPUT,@SessionId OUTPUT,@AccessCredentialId OUTPUT,@ClientId OUTPUT,@KeyId OUTPUT,@Issuer OUTPUT,@Resource OUTPUT;
 EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=@t;
 EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=@u;
 IF @t<=0 OR @u<=0 OR ISNULL(TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),0)<>@t OR ISNULL(TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),0)<>@u THROW 59101,'Integration authentication failed.',1;
 DECLARE @rc int,@tenantLock nvarchar(255)=CONCAT(N'AiTenantV1:',@t),@held bigint,@transaction uniqueidentifier,@web uniqueidentifier;
 EXEC @rc=sys.sp_getapplock @Resource=N'AiCapabilityV1',@LockMode='Shared',@LockOwner='Transaction',@LockTimeout=3000;
 IF @rc<0 THROW 59101,'Integration authentication failed.',1;
 EXEC @rc=sys.sp_getapplock @Resource=@tenantLock,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;
 IF @rc<0 THROW 59101,'Integration authentication failed.',1;
/* Inserted into the live loader after capability/tenant locks and before legacy authority rows.
   Publication holds its row through commit; decisions serialize on the existing tenant lock.
   Registry publication never waits for a tenant, so this adds no reverse lock edge. */
DECLARE @application uniqueidentifier,@approval uniqueidentifier,@cimdHeld bigint;
SELECT @application=ApplicationId,@approval=ApprovalId FROM dbo.AiRememberedFamilyV1
 WHERE ShaleClientId=@t AND SessionId=@SessionId AND UserId=@u;
SELECT @cimdHeld=Revision FROM dbo.AiExternalApplication WITH(HOLDLOCK) WHERE ApplicationId=@application;
SELECT @cimdHeld=Id FROM dbo.AiTenantApplicationApproval WITH(HOLDLOCK) WHERE ShaleClientId=@t AND ApprovalId=@approval;
SELECT @cimdHeld=UserId FROM dbo.AiRememberedFamilyV1 WITH(HOLDLOCK) WHERE ShaleClientId=@t AND SessionId=@SessionId;

 -- Acquire every row explicitly in fixed order, BEFORE the validation join and UTC sample.
 SELECT @revision=Revision FROM dbo.AiProductCapability WITH(HOLDLOCK) WHERE Id=1;
 SELECT @policy=Revision FROM dbo.TenantAiIntegrationPolicy WITH(HOLDLOCK) WHERE ShaleClientId=@t;
 SELECT @registration=Revision FROM dbo.AiIntegrationRegistration WITH(HOLDLOCK) WHERE ShaleClientId=@t AND IntegrationId=@IntegrationId;
 SELECT @grantRevision=Revision FROM dbo.AiDelegationGrant WITH(HOLDLOCK) WHERE ShaleClientId=@t AND GrantId=@GrantId;
 SELECT @held=Id,@transaction=TransactionId FROM dbo.AiDelegatedSession WITH(HOLDLOCK) WHERE ShaleClientId=@t AND SessionId=@SessionId;
 SELECT @held=id FROM dbo.Users WITH(HOLDLOCK) WHERE ShaleClientId=@t AND id=@u;
 SELECT @held=Id FROM dbo.ShaleClients WITH(HOLDLOCK) WHERE Id=@t;
 SELECT @web=WebSessionId FROM dbo.AiRememberedFamilyV1 WITH(HOLDLOCK) WHERE ShaleClientId=@t AND SessionId=@SessionId;
 SELECT @held=UserId FROM dbo.UserSessions WITH(HOLDLOCK) WHERE ShaleClientId=@t AND SessionId=@web;
 IF @KeyId IS NOT NULL SELECT @held=Id FROM dbo.AiIntegrationClientKey WITH(HOLDLOCK) WHERE ShaleClientId=@t AND IntegrationId=@IntegrationId AND CredentialId=@KeyId;
 SELECT @held=Id FROM dbo.AiRememberedAccessV1 WITH(HOLDLOCK) WHERE Id=@AccessCredentialId;
 SELECT @held=AccessCredentialId FROM dbo.AiRememberedInvocationV1 WITH(UPDLOCK,HOLDLOCK) WHERE InvocationId=@InvocationId;
 SELECT @held=Id FROM dbo.AiQuotaReservation WITH(UPDLOCK,HOLDLOCK) WHERE InvocationId=@InvocationId;
 -- A legacy reservation with the same UUID is never ownership evidence for another lineage.
 IF EXISTS(SELECT 1 FROM dbo.AiQuotaReservation WHERE InvocationId=@InvocationId AND (ShaleClientId<>@t OR UserId<>@u OR IntegrationId<>@IntegrationId OR GrantId<>@GrantId OR SessionId<>@SessionId)) THROW 59101,'Integration authentication failed.',1;
 -- Repeat the exact proof/immutable mapping under the held authority locks.
 IF NOT EXISTS(SELECT 1 FROM dbo.AiRememberedAccessV1 WHERE Id=@AccessCredentialId AND CredentialHash=@fixedDigest AND Kind='ACCESS' AND ShaleClientId=@t AND UserId=@u AND IntegrationId=@IntegrationId AND GrantId=@GrantId AND SessionId=@SessionId) THROW 59101,'Integration authentication failed.',1;
 IF EXISTS(SELECT 1 FROM dbo.AiRememberedInvocationV1 WHERE InvocationId=@InvocationId AND (ShaleClientId<>@t OR UserId<>@u OR AccessCredentialId<>@AccessCredentialId OR CorrelationId<>@CorrelationId OR IntegrationId<>@IntegrationId OR GrantId<>@GrantId OR SessionId<>@SessionId OR ClientId<>@ClientId OR DATALENGTH(ClientId)<>DATALENGTH(@ClientId) OR Issuer<>@Issuer OR DATALENGTH(Issuer)<>DATALENGTH(@Issuer) OR Resource<>@Resource OR DATALENGTH(Resource)<>DATALENGTH(@Resource))) THROW 59101,'Integration authentication failed.',1;
 IF @RequireInvocation=1 AND NOT EXISTS(SELECT 1 FROM dbo.AiRememberedInvocationV1 WHERE InvocationId=@InvocationId AND ShaleClientId=@t AND AccessCredentialId=@AccessCredentialId AND CorrelationId=@CorrelationId) THROW 59101,'Integration authentication failed.',1;
 DECLARE @PriorScopes tinyint=3,@keyStart datetime2(7);
 SELECT @PriorScopes=ScopeMask FROM dbo.AiRememberedInvocationV1 WHERE InvocationId=@InvocationId;
 SET @mask=NULL; SET @deadline=NULL;
 IF @Live=1 BEGIN
  SELECT @mask=(c.ScopeMask & s.ScopeMask & g.ScopeMask & i.ScopeMask & @PriorScopes & 3),@deadline=d.Deadline,@keyStart=k.ValidFrom
 FROM dbo.AiRememberedAccessV1 c WITH(HOLDLOCK)
 JOIN dbo.AiDelegatedSession s WITH(HOLDLOCK) ON s.ShaleClientId=c.ShaleClientId AND s.UserId=c.UserId AND s.IntegrationId=c.IntegrationId AND s.GrantId=c.GrantId AND s.SessionId=c.SessionId
 JOIN dbo.AiDelegationGrant g WITH(HOLDLOCK) ON g.ShaleClientId=s.ShaleClientId AND g.UserId=s.UserId AND g.IntegrationId=s.IntegrationId AND g.GrantId=s.GrantId
 JOIN dbo.AiIntegrationRegistration i WITH(HOLDLOCK) ON i.ShaleClientId=s.ShaleClientId AND i.IntegrationId=s.IntegrationId
 JOIN dbo.AiRememberedFamilyV1 a WITH(HOLDLOCK) ON a.ShaleClientId=s.ShaleClientId AND a.SessionId=s.SessionId AND s.TransactionId IS NULL AND a.UserId=s.UserId AND a.IntegrationId=s.IntegrationId AND a.GrantId=s.GrantId
 JOIN dbo.UserSessions w WITH(HOLDLOCK) ON w.ShaleClientId=s.ShaleClientId AND w.UserId=s.UserId AND w.SessionId=a.WebSessionId
 JOIN dbo.Users u WITH(HOLDLOCK) ON u.ShaleClientId=s.ShaleClientId AND u.id=s.UserId
 JOIN dbo.ShaleClients t WITH(HOLDLOCK) ON t.Id=s.ShaleClientId
 LEFT JOIN dbo.AiIntegrationClientKey k WITH(HOLDLOCK) ON k.ShaleClientId=s.ShaleClientId AND k.IntegrationId=s.IntegrationId AND k.CredentialId=s.CredentialId
 CROSS APPLY(SELECT MIN(v.Expiry) Deadline FROM(VALUES(c.ExpiresAt),(s.ExpiresAt),(s.IdleExpiresAt),(g.ExpiresAt),(i.ExpiresAt),(w.ExpiresAt),(COALESCE(k.ExpiresAt,s.ExpiresAt)))v(Expiry))d
 WHERE c.CredentialHash=@fixedDigest AND c.Id=@AccessCredentialId AND c.ShaleClientId=@t AND c.UserId=@u AND c.IntegrationId=@IntegrationId AND c.GrantId=@GrantId AND c.SessionId=@SessionId
 AND c.Kind='ACCESS' AND c.RevokedAt IS NULL AND c.ConsumedAt IS NULL
 AND s.RevokedAt IS NULL AND s.CapabilityRevision=@revision AND s.ConsentAt=g.ConsentedAt AND c.Generation<=s.RefreshGeneration
 AND g.RevokedAt IS NULL AND i.Status='SUSPENDED' AND i.Revision=1 AND i.RevokedAt IS NULL
 AND COALESCE(u.is_deleted,0)=0 AND COALESCE(u.IsRemoved,0)=0 AND t.IsActive=1
 AND w.ClientType='DESKTOP' AND w.ApplicationInstanceId IS NULL AND w.RevokedAt IS NULL AND a.ConsumedAt IS NOT NULL AND a.DeniedAt IS NULL
 AND s.ClientId=@ClientId COLLATE Latin1_General_100_BIN2 AND DATALENGTH(s.ClientId)=DATALENGTH(@ClientId)
 AND s.ClientId=i.ClientId AND DATALENGTH(s.ClientId)=DATALENGTH(i.ClientId) AND s.ClientId=a.ClientId AND DATALENGTH(s.ClientId)=DATALENGTH(a.ClientId)
 AND s.Issuer=@Issuer COLLATE Latin1_General_100_BIN2 AND DATALENGTH(s.Issuer)=DATALENGTH(@Issuer)
 AND s.Issuer=i.Issuer AND DATALENGTH(s.Issuer)=DATALENGTH(i.Issuer) AND s.Issuer=a.Issuer AND DATALENGTH(s.Issuer)=DATALENGTH(a.Issuer)
 AND s.Resource=@Resource COLLATE Latin1_General_100_BIN2 AND DATALENGTH(s.Resource)=DATALENGTH(@Resource)
 AND s.Resource=i.Resource AND DATALENGTH(s.Resource)=DATALENGTH(i.Resource) AND s.Resource=a.Resource AND DATALENGTH(s.Resource)=DATALENGTH(a.Resource)
 AND ((i.ClientType='PUBLIC' AND s.CredentialId IS NULL AND @KeyId IS NULL AND a.CredentialId IS NULL)
 OR (i.ClientType='CONFIDENTIAL' AND s.CredentialId=@KeyId AND s.CredentialId=a.CredentialId AND k.RevokedAt IS NULL AND k.Algorithm='RS256'));


 -- Same durable exact application/approval tuple is checked at admission, read and final handoff.
 DECLARE @approvalDeadline datetime2(7),@approvalMask tinyint;
 SELECT @approvalDeadline=p.ExpiresAt,@approvalMask=p.ScopeMask
 FROM dbo.AiRememberedFamilyV1 f
 JOIN dbo.AiExternalApplication e ON e.ApplicationId=f.ApplicationId
 JOIN dbo.AiTenantApplicationApproval p ON p.ShaleClientId=f.ShaleClientId AND p.ApprovalId=f.ApprovalId
 WHERE f.ShaleClientId=@t AND f.SessionId=@SessionId AND f.UserId=@u AND f.IntegrationId=@IntegrationId AND f.GrantId=@GrantId
 AND p.ApplicationId=f.ApplicationId AND p.ApplicationRevision=f.ApplicationRevision AND p.IntegrationId=f.IntegrationId
 AND p.RowVer=f.ApprovalVersion AND p.State='APPROVED' AND p.ClosedAt IS NULL
 AND e.Revision=f.ApplicationRevision AND e.MetadataDigest=f.MetadataDigest AND e.Disabled=0 AND (e.Source='CIMD' OR (e.Source='DCR' AND EXISTS(SELECT 1 FROM dbo.AiDcrMetadataV2 dm WHERE dm.ApplicationId=e.ApplicationId AND dm.ApplicationRevision=e.Revision AND dm.MetadataDigest=e.MetadataDigest) AND EXISTS(SELECT 1 FROM dbo.AiExternalControlV2 WITH(HOLDLOCK) WHERE Id=1 AND Enabled=1)))
 AND e.ExternalClientId=f.ExternalClientId COLLATE Latin1_General_100_BIN2 AND DATALENGTH(e.ExternalClientId)=DATALENGTH(f.ExternalClientId)
 AND e.Issuer=f.Issuer AND DATALENGTH(e.Issuer)=DATALENGTH(f.Issuer) AND e.Resource=f.Resource AND DATALENGTH(e.Resource)=DATALENGTH(f.Resource)
 AND ((f.AuthMethod='none' AND f.CredentialId IS NULL AND (e.MethodMask & 1)=1) OR
      (f.AuthMethod='private_key_jwt' AND f.CredentialId=@KeyId AND (e.MethodMask & 2)=2))
 AND EXISTS(SELECT 1 FROM dbo.AiCimdProofControlV1 WITH(HOLDLOCK) WHERE Id=1 AND Enabled=1);
 IF EXISTS(SELECT 1 FROM dbo.AiExternalApplication e JOIN dbo.AiDcrMetadataV2 ds ON ds.ApplicationId=e.ApplicationId AND ds.ApplicationRevision=e.Revision WHERE e.ApplicationId=@application AND e.Source='DCR' AND (ds.ScopeMask & @mask)<>@mask) THROW 59101,'DCR scope ceiling exceeded.',1;
 IF @approvalDeadline IS NULL OR @approvalMask IS NULL OR (@mask & @approvalMask)<>@mask
 THROW 59101,'Integration authentication failed.',1;
 IF @approvalDeadline<@deadline SET @deadline=@approvalDeadline;
 DECLARE @root uniqueidentifier,@rootScopes tinyint,@rootDeadline datetime2(7);
 SELECT @root=ConnectionId FROM dbo.AiRememberedLeafV1 WHERE ShaleClientId=@t AND SessionId=@SessionId AND UserId=@u AND IntegrationId=@IntegrationId AND GrantId=@GrantId;
 EXEC dbo.AiRememberedRequireAuthorityV1 @root,0,@rootScopes OUTPUT,@rootDeadline OUTPUT;
 SET @mask=(@mask & @rootScopes);
 IF @rootDeadline<@deadline SET @deadline=@rootDeadline;
 DECLARE @now datetime2(7)=SYSUTCDATETIME();
 IF @mask IS NULL OR @mask=0 OR @deadline IS NULL OR @deadline<=@now OR (@keyStart IS NOT NULL AND @keyStart>@now)
 OR NOT EXISTS(SELECT 1 FROM dbo.AiProductCapability WHERE Id=1 AND Enabled=1)
 OR NOT EXISTS(SELECT 1 FROM dbo.TenantAiIntegrationPolicy WHERE ShaleClientId=@t AND Enabled=1)
 OR (@RequiredScope<>0 AND (@mask & @RequiredScope)<>@RequiredScope)
 OR EXISTS(SELECT 1 FROM dbo.AiRememberedInvocationV1 WHERE InvocationId=@InvocationId AND (HistoricalOnly=1 OR ScopeMask<>@mask OR CapabilityRevision<>@revision OR PolicyRevision<>@policy OR IntegrationRevision<>@registration OR GrantRevision<>@grantRevision OR DeadlineUtc<=@now)) THROW 59101,'Integration authentication failed.',1;
 SELECT @deadline=CASE WHEN DeadlineUtc<@deadline THEN DeadlineUtc ELSE @deadline END FROM dbo.AiRememberedInvocationV1 WHERE InvocationId=@InvocationId;
 END ELSE BEGIN
  SELECT @mask=ScopeMask,@deadline=ExpiresAt FROM dbo.AiRememberedAccessV1 WHERE Id=@AccessCredentialId;
 END;
END;

GO
CREATE PROCEDURE dbo.AiRememberedDataAuthenticateV1 @ProofDigest varbinary(max),@InvocationId uniqueidentifier,@CorrelationId uniqueidentifier,@RequestDeadlineUtc datetime2(7)
 AS BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON; SET LOCK_TIMEOUT 3000;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR @ProofDigest IS NULL OR DATALENGTH(@ProofDigest)<>32 OR @InvocationId IS NULL OR @CorrelationId IS NULL THROW 59101,'Integration authentication failed.',1;
 DECLARE @fixedDigest binary(32)=CONVERT(binary(32),@ProofDigest);
 DECLARE @FailureCode int=59101;
 DECLARE @oldTenant sql_variant=SESSION_CONTEXT(N'ShaleClientId'),@oldUser sql_variant=SESSION_CONTEXT(N'PrincipalUserId');
 DECLARE @t int,@u int,@IntegrationId uniqueidentifier,@GrantId uniqueidentifier,@SessionId uniqueidentifier,@AccessCredentialId bigint,@ClientId varchar(64),@KeyId uniqueidentifier,
 @Issuer nvarchar(256),@Resource nvarchar(256),@mask tinyint,@deadline datetime2(7),@revision bigint,@policy bigint,@registration bigint,@grantRevision bigint;
 BEGIN TRY

 BEGIN TRANSACTION;
 EXEC dbo.AiRememberedDataLoadAuthorityV1 @ProofDigest,@InvocationId,@CorrelationId,1,0,0,@t OUTPUT,@u OUTPUT,@IntegrationId OUTPUT,@GrantId OUTPUT,@SessionId OUTPUT,@AccessCredentialId OUTPUT,@ClientId OUTPUT,@KeyId OUTPUT,@Issuer OUTPUT,@Resource OUTPUT,@mask OUTPUT,@deadline OUTPUT,@revision OUTPUT,@policy OUTPUT,@registration OUTPUT,@grantRevision OUTPUT;
 DECLARE @now datetime2(7)=SYSUTCDATETIME(),@historical bit=0;
 IF @RequestDeadlineUtc IS NULL OR @RequestDeadlineUtc<=@now THROW 59101,'Integration authentication failed.',1;
 SELECT @deadline=MIN(v) FROM(VALUES(@deadline),(@RequestDeadlineUtc),(DATEADD(second,10,@now)))d(v);
 IF NOT EXISTS(SELECT 1 FROM dbo.AiRememberedInvocationV1 WHERE InvocationId=@InvocationId) BEGIN INSERT dbo.AiRememberedInvocationV1(InvocationId,CorrelationId,ShaleClientId,UserId,IntegrationId,GrantId,SessionId,AccessCredentialId,ClientId,KeyId,Issuer,Resource,ScopeMask,CapabilityRevision,PolicyRevision,IntegrationRevision,GrantRevision,AdmittedAt,DeadlineUtc,HistoricalOnly)
 VALUES(@InvocationId,@CorrelationId,@t,@u,@IntegrationId,@GrantId,@SessionId,@AccessCredentialId,@ClientId,@KeyId,@Issuer,@Resource,@mask,COALESCE(@revision,0),COALESCE(@policy,0),COALESCE(@registration,0),COALESCE(@grantRevision,0),@now,@deadline,@historical); END
 ELSE UPDATE dbo.AiRememberedInvocationV1 SET DeadlineUtc=CASE WHEN @deadline<DeadlineUtc THEN @deadline ELSE DeadlineUtc END WHERE InvocationId=@InvocationId;
 COMMIT TRANSACTION;
 -- Only bounded identity metadata; no digest, key bytes, Case or inventory.
 SELECT @t ShaleClientId,@u UserId,@IntegrationId IntegrationId,@GrantId GrantId,@SessionId SessionId,@AccessCredentialId AccessCredentialId,@ClientId ClientId,@KeyId KeyId,
 @Issuer Issuer,@Resource Resource,@mask ScopeMask,@revision CapabilityRevision,@policy PolicyRevision,@registration IntegrationRevision,@grantRevision GrantRevision,@deadline Deadline,@InvocationId InvocationId,@CorrelationId CorrelationId;

 EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=@oldTenant;
 EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=@oldUser;
 END TRY BEGIN CATCH
  DECLARE @ErrorCode int=ERROR_NUMBER();
  IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
  EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=@oldTenant;
  EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=@oldUser;
  IF @ErrorCode BETWEEN 59101 AND 59109 OR @ErrorCode IN(1222,1205) THROW;
  THROW @FailureCode,'Protected operation unavailable.',1;
 END CATCH;
 END;

GO
CREATE PROCEDURE dbo.AiRememberedDataAppendAccessV1
 @InvocationId uniqueidentifier,@Tool varchar(20),@Outcome varchar(14),@Reason varchar(20),@Page int,@Requested int,@Ids dbo.AiCaseDataIds READONLY,@EventId bigint OUTPUT
AS BEGIN
 SET NOCOUNT ON;
 DECLARE @t int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),@u int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId')),@stage varchar(8)='READ',@count int=(SELECT COUNT(*) FROM @Ids);
 IF @@TRANCOUNT<>1 OR @count>10 OR (@Outcome<>'ALLOWED_READ' AND @count<>0) OR (@Requested IS NOT NULL AND (@Tool<>'get_case_overview' OR @Outcome='ALLOWED_READ')) THROW 59103,'Required audit unavailable.',1;
 IF @Outcome<>'ALLOWED_READ' AND EXISTS(SELECT 1 FROM dbo.IntegrationAccessAuditLog WHERE InvocationId=@InvocationId AND Outcome='ALLOWED_READ' AND Stage='READ') SET @stage='TERMINAL';
 IF EXISTS(SELECT 1 FROM dbo.IntegrationAccessAuditLog WHERE InvocationId=@InvocationId AND Stage=@stage) BEGIN
  SELECT @EventId=Id FROM dbo.IntegrationAccessAuditLog WHERE InvocationId=@InvocationId AND ShaleClientId=@t AND UserId=@u AND Stage=@stage AND Tool=@Tool AND Outcome=@Outcome AND Reason=@Reason AND ReturnedCount=@count AND (SearchPage=@Page OR SearchPage IS NULL AND @Page IS NULL);
  IF @EventId IS NULL OR EXISTS(SELECT CaseId FROM dbo.IntegrationAccessAuditResource WHERE EventId=@EventId AND Relation='REQUESTED' EXCEPT SELECT @Requested WHERE @Requested IS NOT NULL)
   OR EXISTS(SELECT @Requested WHERE @Requested IS NOT NULL EXCEPT SELECT CaseId FROM dbo.IntegrationAccessAuditResource WHERE EventId=@EventId AND Relation='REQUESTED') THROW 59103,'Required audit unavailable.',1;
  RETURN;
 END;
 INSERT dbo.IntegrationAccessAuditLog(ShaleClientId,InvocationId,CorrelationId,UserId,IntegrationId,GrantId,SessionId,ClientId,Source,Contract,Tool,Operation,Outcome,Reason,Stage,ReturnedCount,SearchPage,SearchSize)
 SELECT ShaleClientId,InvocationId,CorrelationId,UserId,IntegrationId,GrantId,SessionId,ClientId,'MCP','case-read-v1',@Tool,
 CASE @Tool WHEN 'search_cases' THEN 'SEARCH_MINIMIZED_CASES' ELSE 'READ_MINIMIZED_CASE_OVERVIEW' END,@Outcome,@Reason,@stage,@count,@Page,CASE WHEN @Tool='search_cases' THEN 10 END
 FROM dbo.AiRememberedInvocationV1 WHERE InvocationId=@InvocationId AND ShaleClientId=@t AND UserId=@u;
 IF @@ROWCOUNT<>1 THROW 59103,'Required audit unavailable.',1;
 SET @EventId=SCOPE_IDENTITY();
 IF NOT EXISTS(SELECT 1 FROM dbo.IntegrationAccessAuditLog WHERE Id=@EventId AND InvocationId=@InvocationId AND Stage=@stage) THROW 59103,'Required audit unavailable.',1;
 INSERT dbo.IntegrationAccessAuditResource(ShaleClientId,EventId,CaseId,Relation)
 SELECT @t,@EventId,CaseId,'RETURNED' FROM @Ids UNION ALL SELECT @t,@EventId,@Requested,'REQUESTED' WHERE @Requested IS NOT NULL;
 IF (SELECT COUNT(*) FROM dbo.IntegrationAccessAuditResource WHERE ShaleClientId=@t AND EventId=@EventId)<>@count+CASE WHEN @Requested IS NULL THEN 0 ELSE 1 END THROW 59103,'Required audit unavailable.',1;
END;

GO
CREATE PROCEDURE dbo.AiRememberedDataAdmitV1 @ProofDigest varbinary(max),@InvocationId uniqueidentifier,@CorrelationId uniqueidentifier,@Operation tinyint,@Page int,@CaseId int,@Admitted bit OUTPUT
AS BEGIN
 SET NOCOUNT ON;
 DECLARE @t int,@u int,@IntegrationId uniqueidentifier,@GrantId uniqueidentifier,@SessionId uniqueidentifier,@AccessCredentialId bigint,@ClientId varchar(64),@KeyId uniqueidentifier,
 @Issuer nvarchar(256),@Resource nvarchar(256),@mask tinyint,@deadline datetime2(7),@revision bigint,@policy bigint,@registration bigint,@grantRevision bigint;
 EXEC dbo.AiRememberedDataLoadAuthorityV1 @ProofDigest,@InvocationId,@CorrelationId,1,1,@Operation,@t OUTPUT,@u OUTPUT,@IntegrationId OUTPUT,@GrantId OUTPUT,@SessionId OUTPUT,@AccessCredentialId OUTPUT,@ClientId OUTPUT,@KeyId OUTPUT,@Issuer OUTPUT,@Resource OUTPUT,@mask OUTPUT,@deadline OUTPUT,@revision OUTPUT,@policy OUTPUT,@registration OUTPUT,@grantRevision OUTPUT;
 IF EXISTS(SELECT 1 FROM dbo.AiRememberedInvocationV1 WHERE InvocationId=@InvocationId AND (DispatchClaimed=1 OR ReadFailed=1 OR ReadEventId IS NOT NULL OR HandoffConsumed=1)) THROW 59101,'Integration authentication failed.',1;
 UPDATE dbo.AiRememberedInvocationV1 SET Operation=@Operation,SearchPage=@Page,RequestedCaseId=@CaseId,DispatchClaimed=1 WHERE InvocationId=@InvocationId;
 DECLARE @RequiredScope tinyint=@Operation,@now datetime2(7)=SYSUTCDATETIME();
  DECLARE @cost int=CASE WHEN @RequiredScope=1 THEN 10 ELSE 1 END,@admit bit=1;
 IF EXISTS(SELECT 1 FROM dbo.AiQuotaReservation WHERE InvocationId=@InvocationId) THROW 58407,'AI reservation already accounted.',1;
 SELECT @admit=CASE WHEN
  COALESCE(SUM(CONVERT(int,RowCost)),0)+@cost>1000 OR
  COALESCE(SUM(CASE WHEN UserId=@u THEN CONVERT(int,RowCost) ELSE 0 END),0)+@cost>200 OR
  COALESCE(SUM(CASE WHEN IntegrationId=@IntegrationId THEN CONVERT(int,RowCost) ELSE 0 END),0)+@cost>500 OR
  COUNT(CASE WHEN AdmittedAt>DATEADD(second,-60,@now) THEN 1 END)>=60 OR
  COUNT(CASE WHEN AdmittedAt>DATEADD(second,-60,@now) AND UserId=@u THEN 1 END)>=10 OR
  COUNT(CASE WHEN AdmittedAt>DATEADD(second,-60,@now) AND IntegrationId=@IntegrationId THEN 1 END)>=20 OR
  COUNT(CASE WHEN Admitted=1 AND ReleasedAt IS NULL AND LeaseExpiresAt>@now THEN 1 END)>=5 OR
  COUNT(CASE WHEN Admitted=1 AND ReleasedAt IS NULL AND LeaseExpiresAt>@now AND UserId=@u THEN 1 END)>=1 OR
  COUNT(CASE WHEN Admitted=1 AND ReleasedAt IS NULL AND LeaseExpiresAt>@now AND IntegrationId=@IntegrationId THEN 1 END)>=2
 THEN 0 ELSE 1 END FROM dbo.AiQuotaReservation WHERE ShaleClientId=@t AND AdmittedAt>DATEADD(hour,-24,@now);
 INSERT dbo.AiQuotaReservation(ShaleClientId,IntegrationId,UserId,GrantId,SessionId,InvocationId,Operation,RowCost,Admitted,AdmittedAt,LeaseExpiresAt)
 VALUES(@t,@IntegrationId,@u,@GrantId,@SessionId,@InvocationId,CASE WHEN @RequiredScope=1 THEN 'SEARCH' ELSE 'OVERVIEW' END,
 CASE WHEN @admit=1 THEN @cost ELSE 0 END,@admit,@now,DATEADD(second,15,@now));

 SET @Admitted=@admit;
 EXEC dbo.AiRememberedDataLoadAuthorityV1 @ProofDigest,@InvocationId,@CorrelationId,1,1,@Operation,@t OUTPUT,@u OUTPUT,@IntegrationId OUTPUT,@GrantId OUTPUT,@SessionId OUTPUT,@AccessCredentialId OUTPUT,@ClientId OUTPUT,@KeyId OUTPUT,@Issuer OUTPUT,@Resource OUTPUT,@mask OUTPUT,@deadline OUTPUT,@revision OUTPUT,@policy OUTPUT,@registration OUTPUT,@grantRevision OUTPUT;
END;

GO
CREATE PROCEDURE dbo.AiRememberedDataSearchCasesV1 @ProofDigest varbinary(max),@InvocationId uniqueidentifier,@CorrelationId uniqueidentifier,@NormalizedQuery nvarchar(max),@Page int
 AS BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON; SET LOCK_TIMEOUT 3000;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR @ProofDigest IS NULL OR DATALENGTH(@ProofDigest)<>32 OR @InvocationId IS NULL OR @CorrelationId IS NULL THROW 59101,'Integration authentication failed.',1;
 DECLARE @fixedDigest binary(32)=CONVERT(binary(32),@ProofDigest);
 DECLARE @FailureCode int=59101;
 DECLARE @oldTenant sql_variant=SESSION_CONTEXT(N'ShaleClientId'),@oldUser sql_variant=SESSION_CONTEXT(N'PrincipalUserId');
 DECLARE @t int,@u int,@IntegrationId uniqueidentifier,@GrantId uniqueidentifier,@SessionId uniqueidentifier,@AccessCredentialId bigint,@ClientId varchar(64),@KeyId uniqueidentifier,
 @Issuer nvarchar(256),@Resource nvarchar(256),@mask tinyint,@deadline datetime2(7),@revision bigint,@policy bigint,@registration bigint,@grantRevision bigint;
 BEGIN TRY
 DECLARE @admitted bit;
 BEGIN TRANSACTION;
 EXEC dbo.AiRememberedDataLoadAuthorityV1 @ProofDigest,@InvocationId,@CorrelationId,1,1,1,@t OUTPUT,@u OUTPUT,@IntegrationId OUTPUT,@GrantId OUTPUT,@SessionId OUTPUT,@AccessCredentialId OUTPUT,@ClientId OUTPUT,@KeyId OUTPUT,@Issuer OUTPUT,@Resource OUTPUT,@mask OUTPUT,@deadline OUTPUT,@revision OUTPUT,@policy OUTPUT,@registration OUTPUT,@grantRevision OUTPUT;
 DECLARE @pattern nvarchar(max)=dbo.AiDataNormalizeV1(@NormalizedQuery); IF @pattern IS NULL OR @Page IS NULL OR @Page NOT BETWEEN 0 AND 9 THROW 59102,'Invalid input.',1;
 EXEC dbo.AiRememberedDataAdmitV1 @ProofDigest,@InvocationId,@CorrelationId,1,@Page,NULL,@admitted OUTPUT;
 COMMIT TRANSACTION;
 IF @admitted<>1 THROW 59105,'Quota unavailable.',1;
 BEGIN TRANSACTION;
 EXEC dbo.AiRememberedDataLoadAuthorityV1 @ProofDigest,@InvocationId,@CorrelationId,1,1,1,@t OUTPUT,@u OUTPUT,@IntegrationId OUTPUT,@GrantId OUTPUT,@SessionId OUTPUT,@AccessCredentialId OUTPUT,@ClientId OUTPUT,@KeyId OUTPUT,@Issuer OUTPUT,@Resource OUTPUT,@mask OUTPUT,@deadline OUTPUT,@revision OUTPUT,@policy OUTPUT,@registration OUTPUT,@grantRevision OUTPUT;
 DECLARE @lease datetime2(7);
 SELECT @lease=LeaseExpiresAt FROM dbo.AiQuotaReservation WHERE InvocationId=@InvocationId AND ShaleClientId=@t AND UserId=@u AND Admitted=1 AND ReleasedAt IS NULL AND RowCost=10;
 IF @lease IS NULL OR @lease<=SYSUTCDATETIME() OR EXISTS(SELECT 1 FROM dbo.AiRememberedInvocationV1 WHERE InvocationId=@InvocationId AND (ReadFailed=1 OR ReadEventId IS NOT NULL OR HandoffConsumed=1 OR Operation<>1)) THROW 59101,'Integration authentication failed.',1;
 DECLARE @rows table(Ordinal int,Id int,CaseNumber nvarchar(max),Name nvarchar(max),StatusId int,StatusName nvarchar(max),StatusColor nvarchar(max),PracticeAreaId int,PracticeAreaName nvarchar(max),ResponsibleAttorneyId int,ResponsibleAttorneyName nvarchar(max),PrimaryLegalAssistantId int,PrimaryLegalAssistantName nvarchar(max),UpdatedAt datetime2(7));
 SET @FailureCode=59107;
 INSERT @rows SELECT ROW_NUMBER() OVER(ORDER BY c.Name,c.Id),c.Id,c.CaseNumber,COALESCE(c.Name,N''),status_row.StatusId,status_row.StatusName,status_row.StatusColor,pa.Id,pa.Name,attorney_user.id,attorney_user.DisplayName,assistant_user.id,assistant_user.DisplayName,c.UpdatedAt
 FROM dbo.Cases c OUTER APPLY (
			 SELECT TOP (1) s.Id StatusId, s.SystemKey, s.LifecycleKey, s.Name StatusName, s.Color StatusColor, s.SortOrder StatusSortOrder
			 FROM dbo.CaseStatuses cs JOIN dbo.Statuses s ON s.Id=cs.StatusId
			  AND (s.ShaleClientId=c.ShaleClientId OR s.ShaleClientId IS NULL)
			 WHERE cs.CaseId=c.Id AND cs.EndDate IS NULL
			 ORDER BY cs.IsPrimary DESC, cs.EffectiveDate DESC, cs.UpdatedAt DESC, cs.CreatedAt DESC, cs.Id DESC
			) status_row
 LEFT JOIN dbo.PracticeAreas pa ON pa.Id=c.PracticeAreaId AND (pa.ShaleClientId=c.ShaleClientId OR pa.ShaleClientId IS NULL)
 OUTER APPLY (SELECT TOP(1) cu.UserId FROM dbo.CaseUsers cu WHERE cu.CaseId=c.Id AND cu.ShaleClientId=c.ShaleClientId AND cu.RoleId=4 ORDER BY cu.IsPrimary DESC,cu.UpdatedAt DESC,cu.CreatedAt DESC,cu.Id DESC) attorney
 OUTER APPLY (SELECT u.id,LTRIM(RTRIM(CONCAT(u.name_first,' ',u.name_last))) DisplayName FROM dbo.Users u WHERE u.id=attorney.UserId AND u.ShaleClientId=c.ShaleClientId) attorney_user
 OUTER APPLY (SELECT TOP(1) cu.UserId FROM dbo.CaseUsers cu WHERE cu.CaseId=c.Id AND cu.ShaleClientId=c.ShaleClientId AND cu.RoleId=11 ORDER BY cu.IsPrimary DESC,cu.UpdatedAt DESC,cu.CreatedAt DESC,cu.Id DESC) assistant
 OUTER APPLY (SELECT u.id,LTRIM(RTRIM(CONCAT(u.name_first,' ',u.name_last))) DisplayName FROM dbo.Users u WHERE u.id=assistant.UserId AND u.ShaleClientId=c.ShaleClientId) assistant_user
 WHERE c.ShaleClientId=@t AND ISNULL(c.IsDeleted,0)=0 AND LOWER(COALESCE(c.Name,N'')) LIKE @pattern ORDER BY c.Name,c.Id OFFSET (@Page*10) ROWS FETCH NEXT 11 ROWS ONLY;

 -- Validate source widths before audits/COMMIT; never truncate names or transfer an oversized source.
 IF EXISTS(SELECT 1 FROM @rows WHERE DATALENGTH(CaseNumber)>400 OR DATALENGTH(Name)>510 OR DATALENGTH(StatusName)>510 OR DATALENGTH(StatusColor)>40 OR DATALENGTH(PracticeAreaName)>510 OR DATALENGTH(ResponsibleAttorneyName)>510 OR DATALENGTH(PrimaryLegalAssistantName)>510) THROW 59106,'Projection unavailable.',1;
 DECLARE @hasMore bit=CASE WHEN (SELECT COUNT(*) FROM @rows)>10 THEN 1 ELSE 0 END;
 DELETE FROM @rows WHERE Ordinal>@Page*10+10;
 SET @FailureCode=59103;

 DECLARE @ids dbo.AiCaseDataIds,@event bigint;
 INSERT @ids SELECT Id FROM @rows;
 EXEC dbo.AiRememberedDataAppendAccessV1 @InvocationId,'search_cases','ALLOWED_READ','NONE',@Page,NULL,@ids,@event OUTPUT;
 UPDATE dbo.AiRememberedInvocationV1 SET ReadEventId=@event WHERE InvocationId=@InvocationId;
 EXEC dbo.AiRememberedDataLoadAuthorityV1 @ProofDigest,@InvocationId,@CorrelationId,1,1,1,@t OUTPUT,@u OUTPUT,@IntegrationId OUTPUT,@GrantId OUTPUT,@SessionId OUTPUT,@AccessCredentialId OUTPUT,@ClientId OUTPUT,@KeyId OUTPUT,@Issuer OUTPUT,@Resource OUTPUT,@mask OUTPUT,@deadline OUTPUT,@revision OUTPUT,@policy OUTPUT,@registration OUTPUT,@grantRevision OUTPUT;
 SET @FailureCode=59108;
 IF @lease<=SYSUTCDATETIME() THROW 59101,'Integration authentication failed.',1;
 COMMIT TRANSACTION;
 SELECT Id,CaseNumber,Name,StatusId,StatusName,StatusColor,PracticeAreaId,PracticeAreaName,ResponsibleAttorneyId,ResponsibleAttorneyName,PrimaryLegalAssistantId,PrimaryLegalAssistantName,UpdatedAt,@InvocationId InvocationId,@CorrelationId CorrelationId,@event ReadEventId,@deadline Deadline,@Page Page,10 Size,@hasMore HasMore,CONVERT(bit,CASE WHEN @Page=9 AND @hasMore=1 THEN 1 ELSE 0 END) WindowExhausted FROM @rows ORDER BY Ordinal;
 -- Empty search still returns a separate bounded receipt, never a total or probe row.
 SELECT @InvocationId InvocationId,@CorrelationId CorrelationId,@event ReadEventId,@deadline Deadline,@Page Page,10 Size,@hasMore HasMore,CONVERT(bit,CASE WHEN @Page=9 AND @hasMore=1 THEN 1 ELSE 0 END) WindowExhausted;

 EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=@oldTenant;
 EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=@oldUser;
 END TRY BEGIN CATCH
  DECLARE @ErrorCode int=ERROR_NUMBER();
  IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
  EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=@oldTenant;
  EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=@oldUser;
  IF @ErrorCode BETWEEN 59101 AND 59109 OR @ErrorCode IN(1222,1205) THROW;
  THROW @FailureCode,'Protected operation unavailable.',1;
 END CATCH;
 END;

GO
CREATE PROCEDURE dbo.AiRememberedDataGetCaseOverviewV1 @ProofDigest varbinary(max),@InvocationId uniqueidentifier,@CorrelationId uniqueidentifier,@CaseId bigint
 AS BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON; SET LOCK_TIMEOUT 3000;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR @ProofDigest IS NULL OR DATALENGTH(@ProofDigest)<>32 OR @InvocationId IS NULL OR @CorrelationId IS NULL THROW 59101,'Integration authentication failed.',1;
 DECLARE @fixedDigest binary(32)=CONVERT(binary(32),@ProofDigest);
 DECLARE @FailureCode int=59101;
 DECLARE @oldTenant sql_variant=SESSION_CONTEXT(N'ShaleClientId'),@oldUser sql_variant=SESSION_CONTEXT(N'PrincipalUserId');
 DECLARE @t int,@u int,@IntegrationId uniqueidentifier,@GrantId uniqueidentifier,@SessionId uniqueidentifier,@AccessCredentialId bigint,@ClientId varchar(64),@KeyId uniqueidentifier,
 @Issuer nvarchar(256),@Resource nvarchar(256),@mask tinyint,@deadline datetime2(7),@revision bigint,@policy bigint,@registration bigint,@grantRevision bigint;
 BEGIN TRY
 DECLARE @admitted bit;
 BEGIN TRANSACTION;
 EXEC dbo.AiRememberedDataLoadAuthorityV1 @ProofDigest,@InvocationId,@CorrelationId,1,1,2,@t OUTPUT,@u OUTPUT,@IntegrationId OUTPUT,@GrantId OUTPUT,@SessionId OUTPUT,@AccessCredentialId OUTPUT,@ClientId OUTPUT,@KeyId OUTPUT,@Issuer OUTPUT,@Resource OUTPUT,@mask OUTPUT,@deadline OUTPUT,@revision OUTPUT,@policy OUTPUT,@registration OUTPUT,@grantRevision OUTPUT;
 IF @CaseId IS NULL OR @CaseId NOT BETWEEN 1 AND 2147483647 THROW 59102,'Invalid input.',1;
 EXEC dbo.AiRememberedDataAdmitV1 @ProofDigest,@InvocationId,@CorrelationId,2,NULL,@CaseId,@admitted OUTPUT;
 COMMIT TRANSACTION;
 IF @admitted<>1 THROW 59105,'Quota unavailable.',1;
 BEGIN TRANSACTION;
 EXEC dbo.AiRememberedDataLoadAuthorityV1 @ProofDigest,@InvocationId,@CorrelationId,1,1,2,@t OUTPUT,@u OUTPUT,@IntegrationId OUTPUT,@GrantId OUTPUT,@SessionId OUTPUT,@AccessCredentialId OUTPUT,@ClientId OUTPUT,@KeyId OUTPUT,@Issuer OUTPUT,@Resource OUTPUT,@mask OUTPUT,@deadline OUTPUT,@revision OUTPUT,@policy OUTPUT,@registration OUTPUT,@grantRevision OUTPUT;
 DECLARE @lease datetime2(7);
 SELECT @lease=LeaseExpiresAt FROM dbo.AiQuotaReservation WHERE InvocationId=@InvocationId AND ShaleClientId=@t AND UserId=@u AND Admitted=1 AND ReleasedAt IS NULL AND RowCost=1;
 IF @lease IS NULL OR @lease<=SYSUTCDATETIME() OR EXISTS(SELECT 1 FROM dbo.AiRememberedInvocationV1 WHERE InvocationId=@InvocationId AND (ReadFailed=1 OR ReadEventId IS NOT NULL OR HandoffConsumed=1 OR Operation<>2)) THROW 59101,'Integration authentication failed.',1;
 DECLARE @rows table(Ordinal int,Id int,CaseNumber nvarchar(max),Name nvarchar(max),StatusId int,StatusName nvarchar(max),StatusColor nvarchar(max),PracticeAreaId int,PracticeAreaName nvarchar(max),ResponsibleAttorneyId int,ResponsibleAttorneyName nvarchar(max),PrimaryLegalAssistantId int,PrimaryLegalAssistantName nvarchar(max),UpdatedAt datetime2(7));
 SET @FailureCode=59107;
 INSERT @rows SELECT ROW_NUMBER() OVER(ORDER BY c.Name,c.Id),c.Id,c.CaseNumber,COALESCE(c.Name,N''),status_row.StatusId,status_row.StatusName,status_row.StatusColor,pa.Id,pa.Name,attorney_user.id,attorney_user.DisplayName,assistant_user.id,assistant_user.DisplayName,c.UpdatedAt
 FROM dbo.Cases c OUTER APPLY (
			 SELECT TOP (1) s.Id StatusId, s.SystemKey, s.LifecycleKey, s.Name StatusName, s.Color StatusColor, s.SortOrder StatusSortOrder
			 FROM dbo.CaseStatuses cs JOIN dbo.Statuses s ON s.Id=cs.StatusId
			  AND (s.ShaleClientId=c.ShaleClientId OR s.ShaleClientId IS NULL)
			 WHERE cs.CaseId=c.Id AND cs.EndDate IS NULL
			 ORDER BY cs.IsPrimary DESC, cs.EffectiveDate DESC, cs.UpdatedAt DESC, cs.CreatedAt DESC, cs.Id DESC
			) status_row
 LEFT JOIN dbo.PracticeAreas pa ON pa.Id=c.PracticeAreaId AND (pa.ShaleClientId=c.ShaleClientId OR pa.ShaleClientId IS NULL)
 OUTER APPLY (SELECT TOP(1) cu.UserId FROM dbo.CaseUsers cu WHERE cu.CaseId=c.Id AND cu.ShaleClientId=c.ShaleClientId AND cu.RoleId=4 ORDER BY cu.IsPrimary DESC,cu.UpdatedAt DESC,cu.CreatedAt DESC,cu.Id DESC) attorney
 OUTER APPLY (SELECT u.id,LTRIM(RTRIM(CONCAT(u.name_first,' ',u.name_last))) DisplayName FROM dbo.Users u WHERE u.id=attorney.UserId AND u.ShaleClientId=c.ShaleClientId) attorney_user
 OUTER APPLY (SELECT TOP(1) cu.UserId FROM dbo.CaseUsers cu WHERE cu.CaseId=c.Id AND cu.ShaleClientId=c.ShaleClientId AND cu.RoleId=11 ORDER BY cu.IsPrimary DESC,cu.UpdatedAt DESC,cu.CreatedAt DESC,cu.Id DESC) assistant
 OUTER APPLY (SELECT u.id,LTRIM(RTRIM(CONCAT(u.name_first,' ',u.name_last))) DisplayName FROM dbo.Users u WHERE u.id=assistant.UserId AND u.ShaleClientId=c.ShaleClientId) assistant_user
 WHERE c.ShaleClientId=@t AND ISNULL(c.IsDeleted,0)=0 AND c.Id=@CaseId ORDER BY c.Name,c.Id OFFSET 0 ROWS FETCH NEXT 1 ROWS ONLY;

 -- Validate source widths before audits/COMMIT; never truncate names or transfer an oversized source.
 IF EXISTS(SELECT 1 FROM @rows WHERE DATALENGTH(CaseNumber)>400 OR DATALENGTH(Name)>510 OR DATALENGTH(StatusName)>510 OR DATALENGTH(StatusColor)>40 OR DATALENGTH(PracticeAreaName)>510 OR DATALENGTH(ResponsibleAttorneyName)>510 OR DATALENGTH(PrimaryLegalAssistantName)>510) THROW 59106,'Projection unavailable.',1;
 DECLARE @hasMore bit=CASE WHEN (SELECT COUNT(*) FROM @rows)>10 THEN 1 ELSE 0 END;

 SET @FailureCode=59103;
 IF NOT EXISTS(SELECT 1 FROM @rows) THROW 59104,'Case unavailable.',1;
 DECLARE @before bigint=(SELECT COUNT_BIG(*) FROM dbo.auditLog WITH(UPDLOCK,HOLDLOCK) WHERE ShaleClientId=@t AND UserId=@u AND ObjectTypeId=1 AND ObjectId=@CaseId AND FieldName='Case.Overview.Read' AND TRY_CONVERT(int,FieldCode)=4 AND StringValue='action=READ;screen=Case.Overview');
 DECLARE @zone sysname=(SELECT SqlTimeZone FROM dbo.AiCaseDataDeployment WHERE Id=1);
 INSERT dbo.auditLog(ShaleClientId,userId,objectTypeId,objectId,fieldName,fieldCode,stringValue,dateValue,booleanValue,intValue,entryDate)
 VALUES(@t,@u,1,@CaseId,'Case.Overview.Read',4,'action=READ;screen=Case.Overview',NULL,NULL,NULL,CONVERT(varchar(50),CONVERT(datetime2(7),(SYSUTCDATETIME() AT TIME ZONE 'UTC') AT TIME ZONE @zone),121));
 IF (SELECT COUNT_BIG(*) FROM dbo.auditLog WHERE ShaleClientId=@t AND UserId=@u AND ObjectTypeId=1 AND ObjectId=@CaseId AND FieldName='Case.Overview.Read' AND TRY_CONVERT(int,FieldCode)=4 AND StringValue='action=READ;screen=Case.Overview')<>@before+1 THROW 59103,'Required audit unavailable.',1;
 DECLARE @ids dbo.AiCaseDataIds,@event bigint;
 INSERT @ids SELECT Id FROM @rows;
 EXEC dbo.AiRememberedDataAppendAccessV1 @InvocationId,'get_case_overview','ALLOWED_READ','NONE',NULL,NULL,@ids,@event OUTPUT;
 UPDATE dbo.AiRememberedInvocationV1 SET ReadEventId=@event WHERE InvocationId=@InvocationId;
 EXEC dbo.AiRememberedDataLoadAuthorityV1 @ProofDigest,@InvocationId,@CorrelationId,1,1,2,@t OUTPUT,@u OUTPUT,@IntegrationId OUTPUT,@GrantId OUTPUT,@SessionId OUTPUT,@AccessCredentialId OUTPUT,@ClientId OUTPUT,@KeyId OUTPUT,@Issuer OUTPUT,@Resource OUTPUT,@mask OUTPUT,@deadline OUTPUT,@revision OUTPUT,@policy OUTPUT,@registration OUTPUT,@grantRevision OUTPUT;
 SET @FailureCode=59108;
 IF @lease<=SYSUTCDATETIME() THROW 59101,'Integration authentication failed.',1;
 COMMIT TRANSACTION;
 SELECT Id,CaseNumber,Name,StatusId,StatusName,StatusColor,PracticeAreaId,PracticeAreaName,ResponsibleAttorneyId,ResponsibleAttorneyName,PrimaryLegalAssistantId,PrimaryLegalAssistantName,UpdatedAt,@InvocationId InvocationId,@CorrelationId CorrelationId,@event ReadEventId,@deadline Deadline,0 Page,10 Size,@hasMore HasMore,CONVERT(bit,CASE WHEN 0=9 AND @hasMore=1 THEN 1 ELSE 0 END) WindowExhausted FROM @rows ORDER BY Ordinal;
 -- Empty search still returns a separate bounded receipt, never a total or probe row.
 SELECT @InvocationId InvocationId,@CorrelationId CorrelationId,@event ReadEventId,@deadline Deadline,0 Page,10 Size,@hasMore HasMore,CONVERT(bit,CASE WHEN 0=9 AND @hasMore=1 THEN 1 ELSE 0 END) WindowExhausted;

 EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=@oldTenant;
 EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=@oldUser;
 END TRY BEGIN CATCH
  DECLARE @ErrorCode int=ERROR_NUMBER();
  IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
  EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=@oldTenant;
  EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=@oldUser;
  IF @ErrorCode BETWEEN 59101 AND 59109 OR @ErrorCode IN(1222,1205) THROW;
  THROW @FailureCode,'Protected operation unavailable.',1;
 END CATCH;
 END;

GO
CREATE PROCEDURE dbo.AiRememberedDataFinishCaseQuotaV1 @ProofDigest varbinary(max),@InvocationId uniqueidentifier,@CorrelationId uniqueidentifier
 AS BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON; SET LOCK_TIMEOUT 3000;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR @ProofDigest IS NULL OR DATALENGTH(@ProofDigest)<>32 OR @InvocationId IS NULL OR @CorrelationId IS NULL THROW 59101,'Integration authentication failed.',1;
 DECLARE @fixedDigest binary(32)=CONVERT(binary(32),@ProofDigest);
 DECLARE @FailureCode int=59101;
 DECLARE @oldTenant sql_variant=SESSION_CONTEXT(N'ShaleClientId'),@oldUser sql_variant=SESSION_CONTEXT(N'PrincipalUserId');
 DECLARE @t int,@u int,@IntegrationId uniqueidentifier,@GrantId uniqueidentifier,@SessionId uniqueidentifier,@AccessCredentialId bigint,@ClientId varchar(64),@KeyId uniqueidentifier,
 @Issuer nvarchar(256),@Resource nvarchar(256),@mask tinyint,@deadline datetime2(7),@revision bigint,@policy bigint,@registration bigint,@grantRevision bigint;
 BEGIN TRY

 BEGIN TRANSACTION;
 EXEC dbo.AiRememberedDataLoadAuthorityV1 @ProofDigest,@InvocationId,@CorrelationId,0,1,0,@t OUTPUT,@u OUTPUT,@IntegrationId OUTPUT,@GrantId OUTPUT,@SessionId OUTPUT,@AccessCredentialId OUTPUT,@ClientId OUTPUT,@KeyId OUTPUT,@Issuer OUTPUT,@Resource OUTPUT,@mask OUTPUT,@deadline OUTPUT,@revision OUTPUT,@policy OUTPUT,@registration OUTPUT,@grantRevision OUTPUT;
 UPDATE dbo.AiQuotaReservation SET ReleasedAt=SYSUTCDATETIME() WHERE InvocationId=@InvocationId AND ShaleClientId=@t AND UserId=@u AND IntegrationId=@IntegrationId AND GrantId=@GrantId AND SessionId=@SessionId AND ReleasedAt IS NULL;
 COMMIT TRANSACTION;
 SELECT CONVERT(bit,1) Finished;

 EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=@oldTenant;
 EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=@oldUser;
 END TRY BEGIN CATCH
  DECLARE @ErrorCode int=ERROR_NUMBER();
  IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
  EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=@oldTenant;
  EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=@oldUser;
  IF @ErrorCode BETWEEN 59101 AND 59109 OR @ErrorCode IN(1222,1205) THROW;
  THROW @FailureCode,'Protected operation unavailable.',1;
 END CATCH;
 END;

GO
CREATE PROCEDURE dbo.AiRememberedDataAuthorizeCaseHandoffV1 @ProofDigest varbinary(max),@InvocationId uniqueidentifier,@CorrelationId uniqueidentifier
 AS BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON; SET LOCK_TIMEOUT 3000;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR @ProofDigest IS NULL OR DATALENGTH(@ProofDigest)<>32 OR @InvocationId IS NULL OR @CorrelationId IS NULL THROW 59101,'Integration authentication failed.',1;
 DECLARE @fixedDigest binary(32)=CONVERT(binary(32),@ProofDigest);
 DECLARE @FailureCode int=59101;
 DECLARE @oldTenant sql_variant=SESSION_CONTEXT(N'ShaleClientId'),@oldUser sql_variant=SESSION_CONTEXT(N'PrincipalUserId');
 DECLARE @t int,@u int,@IntegrationId uniqueidentifier,@GrantId uniqueidentifier,@SessionId uniqueidentifier,@AccessCredentialId bigint,@ClientId varchar(64),@KeyId uniqueidentifier,
 @Issuer nvarchar(256),@Resource nvarchar(256),@mask tinyint,@deadline datetime2(7),@revision bigint,@policy bigint,@registration bigint,@grantRevision bigint;
 BEGIN TRY

 BEGIN TRANSACTION;
 EXEC dbo.AiRememberedDataLoadAuthorityV1 @ProofDigest,@InvocationId,@CorrelationId,1,1,0,@t OUTPUT,@u OUTPUT,@IntegrationId OUTPUT,@GrantId OUTPUT,@SessionId OUTPUT,@AccessCredentialId OUTPUT,@ClientId OUTPUT,@KeyId OUTPUT,@Issuer OUTPUT,@Resource OUTPUT,@mask OUTPUT,@deadline OUTPUT,@revision OUTPUT,@policy OUTPUT,@registration OUTPUT,@grantRevision OUTPUT;
 DECLARE @operation tinyint,@event bigint,@lease datetime2(7);
 SELECT @operation=Operation,@event=ReadEventId FROM dbo.AiRememberedInvocationV1 WHERE InvocationId=@InvocationId AND DispatchClaimed=1 AND ReadFailed=0 AND HandoffConsumed=0;
 SELECT @lease=LeaseExpiresAt FROM dbo.AiQuotaReservation WHERE InvocationId=@InvocationId AND ShaleClientId=@t AND UserId=@u AND Admitted=1 AND ReleasedAt IS NULL AND RowCost=CASE @operation WHEN 1 THEN 10 WHEN 2 THEN 1 ELSE -1 END;
 IF @operation IS NULL OR @event IS NULL OR @lease IS NULL OR (@mask & @operation)<>@operation
 OR NOT EXISTS(SELECT 1 FROM dbo.IntegrationAccessAuditLog WHERE Id=@event AND InvocationId=@InvocationId AND CorrelationId=@CorrelationId AND Stage='READ' AND Outcome='ALLOWED_READ') THROW 59101,'Integration authentication failed.',1;
 UPDATE dbo.AiQuotaReservation SET ReleasedAt=SYSUTCDATETIME() WHERE InvocationId=@InvocationId AND ShaleClientId=@t AND UserId=@u AND IntegrationId=@IntegrationId AND GrantId=@GrantId AND SessionId=@SessionId AND ReleasedAt IS NULL;
 IF @@ROWCOUNT<>1 THROW 59101,'Integration authentication failed.',1;
 UPDATE dbo.AiRememberedInvocationV1 SET HandoffConsumed=1 WHERE InvocationId=@InvocationId AND HandoffConsumed=0;
 IF @@ROWCOUNT<>1 THROW 59101,'Integration authentication failed.',1;
 EXEC dbo.AiRememberedRecordHandoffV1 @InvocationId,@CorrelationId;
 -- Reauthenticate after every housekeeping/authority lock; no stale pre-wait clock can authorize.
 EXEC dbo.AiRememberedDataLoadAuthorityV1 @ProofDigest,@InvocationId,@CorrelationId,1,1,0,@t OUTPUT,@u OUTPUT,@IntegrationId OUTPUT,@GrantId OUTPUT,@SessionId OUTPUT,@AccessCredentialId OUTPUT,@ClientId OUTPUT,@KeyId OUTPUT,@Issuer OUTPUT,@Resource OUTPUT,@mask OUTPUT,@deadline OUTPUT,@revision OUTPUT,@policy OUTPUT,@registration OUTPUT,@grantRevision OUTPUT;
 DECLARE @sample datetime2(7)=SYSUTCDATETIME(),@remaining bigint;
 IF @lease<@deadline SET @deadline=@lease;
 SET @remaining=DATEDIFF_BIG(millisecond,@sample,@deadline)-1;
 IF @remaining<1 THROW 59101,'Integration authentication failed.',1;
 COMMIT TRANSACTION;
 SELECT @InvocationId InvocationId,@CorrelationId CorrelationId,@mask ScopeMask,@sample DatabaseUtc,@deadline Deadline,@remaining RemainingMillis;

 EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=@oldTenant;
 EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=@oldUser;
 END TRY BEGIN CATCH
  DECLARE @ErrorCode int=ERROR_NUMBER();
  IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
  EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=@oldTenant;
  EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=@oldUser;
  IF @ErrorCode BETWEEN 59101 AND 59109 OR @ErrorCode IN(1222,1205) THROW;
  THROW @FailureCode,'Protected operation unavailable.',1;
 END CATCH;
 END;

GO
CREATE PROCEDURE dbo.AiRememberedDataRecordCaseFailureV1 @ProofDigest varbinary(max),@InvocationId uniqueidentifier,@CorrelationId uniqueidentifier,@Tool varchar(max),@Outcome varchar(max),@Reason varchar(max),@Page int=NULL,@RequestedCaseId bigint=NULL
 AS BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON; SET LOCK_TIMEOUT 3000;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR @ProofDigest IS NULL OR DATALENGTH(@ProofDigest)<>32 OR @InvocationId IS NULL OR @CorrelationId IS NULL THROW 59101,'Integration authentication failed.',1;
 DECLARE @fixedDigest binary(32)=CONVERT(binary(32),@ProofDigest);
 DECLARE @FailureCode int=59101;
 DECLARE @oldTenant sql_variant=SESSION_CONTEXT(N'ShaleClientId'),@oldUser sql_variant=SESSION_CONTEXT(N'PrincipalUserId');
 DECLARE @t int,@u int,@IntegrationId uniqueidentifier,@GrantId uniqueidentifier,@SessionId uniqueidentifier,@AccessCredentialId bigint,@ClientId varchar(64),@KeyId uniqueidentifier,
 @Issuer nvarchar(256),@Resource nvarchar(256),@mask tinyint,@deadline datetime2(7),@revision bigint,@policy bigint,@registration bigint,@grantRevision bigint;
 BEGIN TRY

 BEGIN TRANSACTION;
 EXEC dbo.AiRememberedDataLoadAuthorityV1 @ProofDigest,@InvocationId,@CorrelationId,0,0,0,@t OUTPUT,@u OUTPUT,@IntegrationId OUTPUT,@GrantId OUTPUT,@SessionId OUTPUT,@AccessCredentialId OUTPUT,@ClientId OUTPUT,@KeyId OUTPUT,@Issuer OUTPUT,@Resource OUTPUT,@mask OUTPUT,@deadline OUTPUT,@revision OUTPUT,@policy OUTPUT,@registration OUTPUT,@grantRevision OUTPUT;
 IF @Tool IS NULL OR DATALENGTH(@Tool) NOT IN(12,17) OR DATALENGTH(@Tool)<>LEN(@Tool) OR @Tool COLLATE Latin1_General_100_BIN2 NOT IN('search_cases','get_case_overview')
 OR @Outcome IS NULL OR DATALENGTH(@Outcome)<>LEN(@Outcome) OR @Outcome COLLATE Latin1_General_100_BIN2 NOT IN('DENIED','INVALID_INPUT','UNAVAILABLE','THROTTLED','CANCELLED')
 OR @Reason IS NULL OR DATALENGTH(@Reason)<>LEN(@Reason) OR @Reason COLLATE Latin1_General_100_BIN2 NOT IN('AUTHORITY','INPUT','READ','AUDIT','COMMIT','CLOSE','SERIALIZATION','OVERSIZED','DEADLINE','QUOTA','CANCELLED','CASE_UNAVAILABLE')
 OR (@Page IS NOT NULL AND (@Tool<>'search_cases' OR @Page NOT BETWEEN 0 AND 9))
 OR (@RequestedCaseId IS NOT NULL AND (@Tool<>'get_case_overview' OR @RequestedCaseId NOT BETWEEN 1 AND 2147483647)) THROW 59102,'Invalid input.',1;
 DECLARE @now datetime2(7)=SYSUTCDATETIME(),@historical bit=1,@operation tinyint=CASE @Tool WHEN 'search_cases' THEN 1 ELSE 2 END;
 IF NOT EXISTS(SELECT 1 FROM dbo.AiRememberedInvocationV1 WHERE InvocationId=@InvocationId) BEGIN SET @deadline=@now; INSERT dbo.AiRememberedInvocationV1(InvocationId,CorrelationId,ShaleClientId,UserId,IntegrationId,GrantId,SessionId,AccessCredentialId,ClientId,KeyId,Issuer,Resource,ScopeMask,CapabilityRevision,PolicyRevision,IntegrationRevision,GrantRevision,AdmittedAt,DeadlineUtc,HistoricalOnly)
 VALUES(@InvocationId,@CorrelationId,@t,@u,@IntegrationId,@GrantId,@SessionId,@AccessCredentialId,@ClientId,@KeyId,@Issuer,@Resource,@mask,COALESCE(@revision,0),COALESCE(@policy,0),COALESCE(@registration,0),COALESCE(@grantRevision,0),@now,@deadline,@historical); END;
 IF EXISTS(SELECT 1 FROM dbo.AiRememberedInvocationV1 WHERE InvocationId=@InvocationId AND Operation IS NOT NULL AND (Operation<>@operation OR ISNULL(SearchPage,-1)<>ISNULL(@Page,-1) OR ISNULL(RequestedCaseId,-1)<>ISNULL(@RequestedCaseId,-1))) THROW 59101,'Integration authentication failed.',1;
 IF NOT EXISTS(SELECT 1 FROM dbo.AiQuotaReservation WHERE InvocationId=@InvocationId)
 INSERT dbo.AiQuotaReservation(ShaleClientId,IntegrationId,UserId,GrantId,SessionId,InvocationId,Operation,RowCost,Admitted,AdmittedAt,LeaseExpiresAt)
 VALUES(@t,@IntegrationId,@u,@GrantId,@SessionId,@InvocationId,CASE @operation WHEN 1 THEN 'SEARCH' ELSE 'OVERVIEW' END,0,0,@now,DATEADD(second,15,@now));
 DECLARE @ids dbo.AiCaseDataIds,@event bigint;
 EXEC dbo.AiRememberedDataAppendAccessV1 @InvocationId,@Tool,@Outcome,@Reason,@Page,@RequestedCaseId,@ids,@event OUTPUT;
 UPDATE dbo.AiRememberedInvocationV1 SET ReadFailed=1,Operation=COALESCE(Operation,@operation),SearchPage=COALESCE(SearchPage,@Page),RequestedCaseId=COALESCE(RequestedCaseId,CONVERT(int,@RequestedCaseId)) WHERE InvocationId=@InvocationId;
 COMMIT TRANSACTION;
 SELECT @event FailureEventId;

 EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=@oldTenant;
 EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=@oldUser;
 END TRY BEGIN CATCH
  DECLARE @ErrorCode int=ERROR_NUMBER();
  IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
  EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=@oldTenant;
  EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=@oldUser;
  IF @ErrorCode BETWEEN 59101 AND 59109 OR @ErrorCode IN(1222,1205) THROW;
  THROW @FailureCode,'Protected operation unavailable.',1;
 END CATCH;
 END;

GO
