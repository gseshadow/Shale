-- Run in the approved production Shale database using the existing read-only operator context.
-- Supply the affected owner and connection locally, or leave the values NULL to skip the scoped row.
-- These parameters are not included in any result. This batch does not call operational procedures.
SET NOCOUNT ON;
SET LOCK_TIMEOUT 1500;
DECLARE @TenantId int = NULL, @OwnerId int = NULL, @ConnectionId uniqueidentifier = NULL;
DECLARE @StartUtc datetimeoffset(0) = '2026-12-15T17:43:00+00:00';
DECLARE @EndUtc datetimeoffset(0) = '2026-12-15T18:12:00+00:00';
DECLARE @NowUtc datetime2(7) = SYSUTCDATETIME();

IF @TenantId > 0 AND @OwnerId > 0 AND @ConnectionId IS NOT NULL
BEGIN
    -- One root only. Distinguish a base integration from its explicit persistent trust.
    SELECT
      CAST(CASE WHEN r.ConnectionId IS NULL THEN 0 ELSE 1 END AS bit) AS RootFound,
      CAST(CASE WHEN oi.IntegrationId IS NULL THEN 0 ELSE 1 END AS bit) AS BaseIntegrationPresent,
      CAST(CASE WHEN trust.Id IS NULL THEN 0 ELSE 1 END AS bit) AS PersistentTrustPresent,
      CAST(CASE WHEN r.RevokedAt IS NOT NULL THEN 1 ELSE 0 END AS bit) AS RootRevoked,
      CAST(CASE WHEN r.IdleExpiresAt <= @NowUtc THEN 1 ELSE 0 END AS bit) AS IdleWindowExpiredNow,
      CAST(CASE WHEN g.Id IS NOT NULL AND g.RevokedAt IS NULL THEN 1 ELSE 0 END AS bit) AS OriginalGrantUnrevoked,
      CAST(CASE WHEN s.Id IS NOT NULL AND s.RevokedAt IS NULL THEN 1 ELSE 0 END AS bit) AS OriginalSessionUnrevoked,
      CAST(CASE WHEN cap.Enabled=1 AND s.CapabilityRevision=cap.Revision THEN 1 ELSE 0 END AS bit) AS CapabilityRevisionCurrent,
      CAST(CASE WHEN a.ClientType='DESKTOP' AND a.ApplicationInstanceId IS NULL AND a.RevokedAt IS NULL
                   AND a.ExpiresAt>@NowUtc THEN 1 ELSE 0 END AS bit) AS SecurityAnchorCurrent,
      CAST(CASE WHEN ap.State='APPROVED' AND ap.ClosedAt IS NULL AND ap.ExpiresAt>@NowUtc
                   AND ap.RowVer=f.ApprovalVersion AND ap.ApplicationRevision=f.ApplicationRevision
                   AND ap.IntegrationId=r.IntegrationId AND ap.ApplicationId=f.ApplicationId
                   AND (ap.ScopeMask & r.ScopeMask)=r.ScopeMask THEN 1 ELSE 0 END AS bit) AS PersistentApprovalBindingCurrent,
      CAST(CASE WHEN m.FreshUntil>@NowUtc THEN 1 ELSE 0 END AS bit) AS PublicationFreshNow,
      CAST(COALESCE(p.Enabled,0) AS bit) AS TenantPolicyEnabled,
      CAST(CASE WHEN u.Id IS NOT NULL AND COALESCE(u.is_deleted,0)=0 AND COALESCE(u.IsRemoved,0)=0
                   AND t.IsActive=1 THEN 1 ELSE 0 END AS bit) AS OwnerAndTenantActive,
      CAST(CASE WHEN EXISTS (SELECT 1 FROM dbo.UserSessions w
                   WHERE w.ShaleClientId=@TenantId AND w.UserId=@OwnerId AND w.ClientType='WEB'
                     AND w.RevokedAt IS NULL AND w.ExpiresAt>@NowUtc) THEN 1 ELSE 0 END AS bit) AS AnyOwnerWebSessionCurrent,
      COALESCE(history.RefreshRows,0) AS RefreshRows,
      COALESCE(history.ConsumedRows,0) AS ConsumedRefreshRows,
      COALESCE(history.RevokedRows,0) AS RevokedRefreshRows,
      COALESCE(events.RefreshAuditRows,0) AS RefreshAuditRowsInWindow,
      COALESCE(events.ReplayAuditRows,0) AS ReplayAuditRowsInWindow,
      COALESCE(events.DisconnectAuditRows,0) AS DisconnectAuditRowsInWindow
    FROM (VALUES(1)) AS requested(n)
    LEFT JOIN dbo.AiRememberedConnectionV1 r
      ON r.ShaleClientId=@TenantId AND r.UserId=@OwnerId AND r.ConnectionId=@ConnectionId
    LEFT JOIN dbo.AiIntegrationRegistration oi ON oi.ShaleClientId=r.ShaleClientId AND oi.IntegrationId=r.IntegrationId
    LEFT JOIN dbo.AiDelegationGrant g ON g.ShaleClientId=r.ShaleClientId AND g.UserId=r.UserId
      AND g.IntegrationId=r.IntegrationId AND g.GrantId=r.OriginalGrantId
    LEFT JOIN dbo.AiDelegatedSession s ON s.ShaleClientId=r.ShaleClientId AND s.UserId=r.UserId
      AND s.IntegrationId=r.IntegrationId AND s.GrantId=r.OriginalGrantId AND s.SessionId=r.OriginalSessionId
    LEFT JOIN dbo.AiCimdFamilyV1 f ON f.ShaleClientId=r.ShaleClientId AND f.UserId=r.UserId
      AND f.IntegrationId=r.IntegrationId AND f.GrantId=r.OriginalGrantId AND f.SessionId=r.OriginalSessionId
    LEFT JOIN dbo.AiUntilRevokedTrustV1 trust ON trust.ShaleClientId=r.ShaleClientId
      AND trust.IntegrationId=r.IntegrationId AND trust.ApprovalId=f.ApprovalId
    LEFT JOIN dbo.AiUntilRevokedTenantApprovalV1 ap ON ap.ShaleClientId=r.ShaleClientId AND ap.ApprovalId=f.ApprovalId
    LEFT JOIN dbo.AiCimdPublicationV1 m ON m.ApplicationId=f.ApplicationId AND m.ApplicationRevision=f.ApplicationRevision
    LEFT JOIN dbo.UserSessions a ON a.ShaleClientId=r.ShaleClientId AND a.UserId=r.UserId AND a.SessionId=r.SecuritySessionId
    LEFT JOIN dbo.AiProductCapability cap ON cap.Id=1
    LEFT JOIN dbo.TenantAiIntegrationPolicy p ON p.ShaleClientId=r.ShaleClientId
    LEFT JOIN dbo.Users u ON u.ShaleClientId=r.ShaleClientId AND u.Id=r.UserId
    LEFT JOIN dbo.ShaleClients t ON t.Id=r.ShaleClientId
    OUTER APPLY (
        SELECT COUNT_BIG(*) AS RefreshRows,
           SUM(CASE WHEN h.ConsumedAt IS NOT NULL THEN 1 ELSE 0 END) AS ConsumedRows,
           SUM(CASE WHEN h.RevokedAt IS NOT NULL THEN 1 ELSE 0 END) AS RevokedRows
        FROM dbo.AiRememberedRefreshV1 h WHERE h.ShaleClientId=r.ShaleClientId AND h.ConnectionId=r.ConnectionId
    ) history
    OUTER APPLY (
        SELECT SUM(CASE WHEN e.Action='UPDATED' AND JSON_VALUE(e.Metadata,'$.AI_CONNECTION_EVENT')='REFRESHED' THEN 1 ELSE 0 END) AS RefreshAuditRows,
               SUM(CASE WHEN e.Action='DEACTIVATED' AND JSON_VALUE(e.Metadata,'$.AI_CONNECTION_EVENT')='REFRESH_REUSE' THEN 1 ELSE 0 END) AS ReplayAuditRows,
               SUM(CASE WHEN e.Action='DEACTIVATED' AND JSON_VALUE(e.Metadata,'$.AI_CONNECTION_EVENT')='DISCONNECTED' THEN 1 ELSE 0 END) AS DisconnectAuditRows
        FROM dbo.EntityActionAuditLog e
        WHERE e.ShaleClientId=r.ShaleClientId AND e.ActorUserId=r.UserId AND e.EntityId=g.Id
          AND e.EntityType='AI_DELEGATION_GRANT' AND e.Source='SHALE_SERVICE'
          AND e.OccurredAt >= CONVERT(datetime2(7),@StartUtc)
          AND e.OccurredAt < CONVERT(datetime2(7),@EndUtc)
    ) events;
END;

SELECT actual_state_desc AS QueryStoreState, wait_stats_capture_mode_desc AS WaitCaptureMode
FROM sys.database_query_store_options;

-- Query Store buckets can exceed this incident window. Runtime and waits are separate to avoid fanout.
DECLARE @Procedures TABLE (ObjectId int PRIMARY KEY, ProcedureName sysname NOT NULL);
INSERT @Procedures
SELECT object_id,name FROM sys.procedures WHERE schema_id=SCHEMA_ID(N'dbo') AND name IN (
 'AiPersistentRememberedResolveRefreshV1','AiPersistentRememberedLoadClientProofV1',
 'AiPersistentRememberedRefreshTokensV1','AiPersistentRememberedRotateRefreshV1',
 'AiPersistentRememberedRequireAuthorityV1','AiPersistentRememberedRequireLifetimeV1',
 'AiPersistentRememberedDataAuthenticateV1','AiRememberedDataAuthenticateV1','AiDataAuthenticateV1',
 'AiPersistentRememberedDisconnectV1','AiPersistentRememberedRevokeRootV1','AiPersistentRememberedListConnectionsV1',
 'AiRememberedDisconnectV1','AiLockV1','AiActorV1');
SELECT p.ProcedureName, i.start_time AS BucketStartUtc, i.end_time AS BucketEndUtc, r.execution_type_desc AS ExecutionType,
       SUM(r.count_executions) AS ExecutionCount,
       CONVERT(decimal(18,2),SUM(r.avg_duration*r.count_executions)/NULLIF(SUM(r.count_executions),0)/1000.0) AS MeanMilliseconds,
       CONVERT(decimal(18,2),MAX(r.max_duration)/1000.0) AS MaxMilliseconds
FROM @Procedures p
JOIN sys.query_store_query q ON q.object_id=p.ObjectId
JOIN sys.query_store_plan pl ON pl.query_id=q.query_id
JOIN sys.query_store_runtime_stats r ON r.plan_id=pl.plan_id
JOIN sys.query_store_runtime_stats_interval i ON i.runtime_stats_interval_id=r.runtime_stats_interval_id
WHERE i.start_time < @EndUtc AND i.end_time > @StartUtc
GROUP BY p.ProcedureName,i.start_time,i.end_time,r.execution_type_desc
ORDER BY BucketStartUtc,p.ProcedureName,ExecutionType;

SELECT p.ProcedureName,i.start_time AS BucketStartUtc,i.end_time AS BucketEndUtc,w.execution_type_desc AS ExecutionType,
       w.wait_category_desc AS WaitCategory,SUM(w.total_query_wait_time_ms) AS TotalWaitMilliseconds
FROM @Procedures p
JOIN sys.query_store_query q ON q.object_id=p.ObjectId
JOIN sys.query_store_plan pl ON pl.query_id=q.query_id
JOIN sys.query_store_wait_stats w ON w.plan_id=pl.plan_id
JOIN sys.query_store_runtime_stats_interval i ON i.runtime_stats_interval_id=w.runtime_stats_interval_id
WHERE i.start_time < @EndUtc AND i.end_time > @StartUtc
GROUP BY p.ProcedureName,i.start_time,i.end_time,w.execution_type_desc,w.wait_category_desc
ORDER BY BucketStartUtc,p.ProcedureName,WaitCategory;

-- Run during a future overlap using existing database monitoring permissions.
-- Returns a current aggregate only, without SQL text, lock resources, usernames or session IDs.
SELECT SYSUTCDATETIME() AS SampleUtc,
       CASE WHEN wait_type LIKE 'LCK[_]M[_]%' THEN 'LOCK'
            WHEN wait_type IN ('RESOURCE_SEMAPHORE','RESOURCE_SEMAPHORE_QUERY_COMPILE') THEN 'MEMORY'
            WHEN wait_type IN ('SOS_SCHEDULER_YIELD','THREADPOOL') THEN 'CPU_OR_WORKER'
            WHEN wait_type LIKE 'PAGEIOLATCH[_]%' THEN 'DATA_IO'
            ELSE 'OTHER' END AS WaitClass,
       COUNT_BIG(*) AS Requests, SUM(CASE WHEN blocking_session_id>0 THEN 1 ELSE 0 END) AS BlockedRequests,
       MAX(wait_time) AS MaxCurrentWaitMilliseconds
FROM sys.dm_exec_requests
WHERE database_id=DB_ID() AND session_id<>@@SPID AND wait_type IS NOT NULL
GROUP BY CASE WHEN wait_type LIKE 'LCK[_]M[_]%' THEN 'LOCK'
              WHEN wait_type IN ('RESOURCE_SEMAPHORE','RESOURCE_SEMAPHORE_QUERY_COMPILE') THEN 'MEMORY'
              WHEN wait_type IN ('SOS_SCHEDULER_YIELD','THREADPOOL') THEN 'CPU_OR_WORKER'
              WHEN wait_type LIKE 'PAGEIOLATCH[_]%' THEN 'DATA_IO'
              ELSE 'OTHER' END;
