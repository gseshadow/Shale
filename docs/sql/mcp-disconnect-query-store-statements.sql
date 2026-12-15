-- Read-only. Run in Shale with existing Query Store monitoring permissions.
-- This projects fixed statement labels and numeric IDs, never SQL text or plan XML.
SET NOCOUNT ON;
SET LOCK_TIMEOUT 1500;
DECLARE @FromUtc datetimeoffset(0)='2026-12-15T17:00:00+00:00';
DECLARE @ToUtc datetimeoffset(0)='2026-12-15T19:00:00+00:00';
DECLARE @ObjectId int=OBJECT_ID(N'dbo.AiPersistentRememberedRevokeRootV1',N'P');

-- These control transitions advance the product revision in the audited controls batch.
SELECT OccurredAt AS TransitionUtc, Action AS ControlAction
FROM dbo.GlobalControlPlaneAuditLog
WHERE EntityType='AI_PRODUCT_CAPABILITY' AND EntityId=1 AND Action IN('AI_ENABLED','AI_DISABLED')
AND OccurredAt>=CONVERT(datetime2(7),@FromUtc) AND OccurredAt<CONVERT(datetime2(7),@ToUtc)
ORDER BY OccurredAt;

DECLARE @Statements table(QueryId bigint PRIMARY KEY, StatementLabel varchar(40) NOT NULL);
INSERT @Statements
SELECT q.query_id,
 CASE
  WHEN t.query_sql_text LIKE '%UPDATE dbo.AiRememberedRefreshV1 SET RevokedAt%' THEN 'REFRESH_ROWS'
  WHEN t.query_sql_text LIKE '%UPDATE dbo.AiRememberedConnectionV1 SET RevokedAt%' THEN 'ROOT_MARKER'
  WHEN t.query_sql_text LIKE '%UPDATE dbo.AiDelegationGrant SET RevokedAt%' THEN 'ORIGIN_OR_FAMILY_GRANTS'
  WHEN t.query_sql_text LIKE '%UPDATE g SET RevokedAt%' AND t.query_sql_text LIKE '%dbo.AiDelegationGrant%' THEN 'LIVE_LEAF_GRANTS'
  WHEN t.query_sql_text LIKE '%UPDATE dbo.AiDelegatedSession SET RevokedAt%' THEN 'ORIGINAL_SESSION'
  WHEN t.query_sql_text LIKE '%UPDATE s SET RevokedAt%' AND t.query_sql_text LIKE '%dbo.AiDelegatedSession%' THEN 'LEAF_SESSIONS'
  WHEN t.query_sql_text LIKE '%UPDATE c SET RevokedAt%' AND t.query_sql_text LIKE '%dbo.AiCimdCredentialV1%' THEN 'CIMD_CREDENTIALS'
  WHEN t.query_sql_text LIKE '%UPDATE c SET RevokedAt%' AND t.query_sql_text LIKE '%dbo.AiRememberedAccessV1%' THEN 'REMEMBERED_ACCESS'
  WHEN t.query_sql_text LIKE '%UPDATE dbo.UserSessions SET RevokedAt%' THEN 'SECURITY_ANCHOR'
  WHEN t.query_sql_text LIKE '%INSERT dbo.EntityActionAuditLog%' THEN 'REQUIRED_AUDIT'
  WHEN t.query_sql_text LIKE '%FROM dbo.AiRememberedConnectionV1 WITH(UPDLOCK%' THEN 'LOCK_ROOT'
  WHEN t.query_sql_text LIKE '%FROM dbo.AiDelegationGrant WITH(UPDLOCK%' THEN 'LOCK_ORIGINAL_GRANT'
  WHEN t.query_sql_text LIKE '%FROM dbo.UserSessions WITH(UPDLOCK%' THEN 'LOCK_SECURITY_ANCHOR'
  WHEN t.query_sql_text LIKE '%FROM dbo.Users WITH(HOLDLOCK)%' THEN 'LOCK_OWNER'
  ELSE 'OTHER_REVIEWED_MODULE_STATEMENT'
 END
FROM sys.query_store_query q
JOIN sys.query_store_query_text t ON t.query_text_id=q.query_text_id
WHERE q.object_id=@ObjectId;

-- Active intervals can have several in-memory and persisted rows for one plan and execution type.
-- Weight resource averages by execution count. These are statement executions, not HTTP requests.
SELECT s.StatementLabel,s.QueryId,p.plan_id AS PlanId,
 i.start_time AS BucketStartUtc,i.end_time AS BucketEndUtc,r.execution_type_desc AS ExecutionType,
 SUM(r.count_executions) AS StatementExecutions,
 CONVERT(decimal(19,2),SUM(r.avg_duration*r.count_executions)/NULLIF(SUM(r.count_executions),0)/1000.0) AS MeanDurationMs,
 CONVERT(decimal(19,2),MAX(r.max_duration)/1000.0) AS MaxDurationMs,
 CONVERT(decimal(19,2),SUM(r.avg_cpu_time*r.count_executions)/NULLIF(SUM(r.count_executions),0)/1000.0) AS MeanCpuMs,
 CONVERT(decimal(19,2),SUM(r.avg_logical_io_reads*r.count_executions)/NULLIF(SUM(r.count_executions),0)) AS MeanLogicalReads,
 CONVERT(decimal(19,2),SUM(r.avg_logical_io_writes*r.count_executions)/NULLIF(SUM(r.count_executions),0)) AS MeanLogicalWrites,
 MIN(r.first_execution_time) AS FirstObservedEndUtc,MAX(r.last_execution_time) AS LastObservedEndUtc
FROM @Statements s
JOIN sys.query_store_plan p ON p.query_id=s.QueryId
JOIN sys.query_store_runtime_stats r ON r.plan_id=p.plan_id
JOIN sys.query_store_runtime_stats_interval i ON i.runtime_stats_interval_id=r.runtime_stats_interval_id
WHERE i.start_time<@ToUtc AND i.end_time>@FromUtc
GROUP BY s.StatementLabel,s.QueryId,p.plan_id,i.start_time,i.end_time,r.execution_type,r.execution_type_desc
ORDER BY i.start_time,CASE WHEN r.execution_type=3 THEN 0 ELSE 1 END,MaxDurationMs DESC;

-- Keep wait aggregation separate so wait categories cannot multiply execution counts.
SELECT s.StatementLabel,s.QueryId,p.plan_id AS PlanId,i.start_time AS BucketStartUtc,
 i.end_time AS BucketEndUtc,w.execution_type_desc AS ExecutionType,
 w.wait_category_desc AS WaitCategory,SUM(w.total_query_wait_time_ms) AS WaitMs
FROM @Statements s
JOIN sys.query_store_plan p ON p.query_id=s.QueryId
JOIN sys.query_store_wait_stats w ON w.plan_id=p.plan_id
JOIN sys.query_store_runtime_stats_interval i ON i.runtime_stats_interval_id=w.runtime_stats_interval_id
WHERE i.start_time<@ToUtc AND i.end_time>@FromUtc AND w.execution_type IN(3,4)
GROUP BY s.StatementLabel,s.QueryId,p.plan_id,i.start_time,i.end_time,w.execution_type_desc,w.wait_category_desc
ORDER BY i.start_time,WaitMs DESC;
