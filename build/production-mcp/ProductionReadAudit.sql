-- Final run reconciliation. An authorized handoff is not proof of network delivery.
IF DB_NAME()<>N'Shale' THROW 59940,'Fixed production database required.',1;
DECLARE @tenants table(Id int PRIMARY KEY);
INSERT @tenants SELECT CONVERT(int,[value]) FROM OPENJSON(@TenantIds);
IF (SELECT COUNT(*) FROM @tenants) NOT BETWEEN 1 AND 5 OR EXISTS(SELECT 1 FROM @tenants WHERE Id<=0) THROW 59940,'Recorded tenant scope required.',1;
;WITH scoped AS (
 SELECT a.* FROM dbo.IntegrationAccessAuditLog a WHERE a.Id>@AccessStart AND (@AccessEnd IS NULL OR a.Id<=@AccessEnd) AND a.ShaleClientId IN(SELECT Id FROM @tenants)
), matches AS (
 SELECT a.Outcome,a.ReturnedCount,
 CASE WHEN i.InvocationId IS NOT NULL AND q.ReleasedAt IS NOT NULL AND rc.ResourceCount=a.ReturnedCount
   AND (rc.ResourceCount=0 OR (rc.MinimumTenant=a.ShaleClientId AND rc.MaximumTenant=a.ShaleClientId)) THEN 1 ELSE 0 END AS CompleteReadProof,
 CASE WHEN i.HandoffConsumed=1 THEN 1 ELSE 0 END AS HandoffConsumed,
 CASE WHEN terminal.TerminalCount=1 THEN 1 ELSE 0 END AS TerminalFailure
 FROM scoped a
 LEFT JOIN dbo.AiCimdInvocationV1 i ON i.InvocationId=a.InvocationId AND i.ReadEventId=a.Id AND i.ShaleClientId=a.ShaleClientId AND i.UserId=a.UserId
 LEFT JOIN dbo.AiQuotaReservation q ON q.InvocationId=i.InvocationId AND q.ShaleClientId=i.ShaleClientId AND q.UserId=i.UserId
 OUTER APPLY(SELECT COUNT_BIG(*) AS ResourceCount,MIN(r.ShaleClientId) AS MinimumTenant,MAX(r.ShaleClientId) AS MaximumTenant
   FROM dbo.IntegrationAccessAuditResource r WHERE r.EventId=a.Id AND r.Relation='RETURNED') rc
 OUTER APPLY(SELECT COUNT_BIG(*) AS TerminalCount FROM scoped t WHERE t.InvocationId=a.InvocationId AND t.ShaleClientId=a.ShaleClientId
   AND t.UserId=a.UserId AND t.IntegrationId=a.IntegrationId AND t.GrantId=a.GrantId AND t.SessionId=a.SessionId AND t.ClientId=a.ClientId
   AND DATALENGTH(t.ClientId)=DATALENGTH(a.ClientId) AND t.Tool=a.Tool AND t.Operation=a.Operation AND t.Stage='TERMINAL'
   AND t.Outcome IN('UNAVAILABLE','DENIED','CANCELLED') AND t.Reason<>'NONE' AND t.ReturnedCount=0) terminal
 WHERE a.Stage='READ'
)
SELECT COUNT_BIG(*) AS ReadEvents,
 COALESCE(SUM(CASE WHEN Outcome='ALLOWED_READ' THEN CONVERT(bigint,1) ELSE 0 END),0) AS AllowedReads,
 COALESCE(SUM(CASE WHEN Outcome='ALLOWED_READ' AND CompleteReadProof=1 AND HandoffConsumed=1 THEN CONVERT(bigint,1) ELSE 0 END),0) AS DurableReads,
 COALESCE(SUM(CASE WHEN Outcome='ALLOWED_READ' AND CompleteReadProof=1 AND HandoffConsumed=1 AND ReturnedCount=0 THEN CONVERT(bigint,1) ELSE 0 END),0) AS EmptyDurableReads,
 COALESCE(SUM(CASE WHEN Outcome='ALLOWED_READ' AND CompleteReadProof=1 AND HandoffConsumed=0 AND TerminalFailure=1 THEN CONVERT(bigint,1) ELSE 0 END),0) AS WithheldReads,
 COALESCE(SUM(CASE WHEN Outcome='ALLOWED_READ' AND NOT(CompleteReadProof=1 AND (HandoffConsumed=1 OR TerminalFailure=1)) THEN CONVERT(bigint,1) ELSE 0 END),0) AS UnresolvedReads,
 (SELECT COUNT_BIG(*) FROM scoped WHERE Stage='TERMINAL') AS TerminalEvents
FROM matches;

