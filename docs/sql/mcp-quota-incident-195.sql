-- Offline-validated diagnostic. Production SSMS use is blocked until an approved
-- quota-specific operator boundary is available. A standard fresh operator
-- connection is neutral. Preserve the matching tenant-context guard.
-- Enter independently verified synthetic inputs only within the approved boundary.
-- Do not change RLS, grant access, impersonate a runtime login or use NOLOCK.
SET NOCOUNT ON;
SET LOCK_TIMEOUT 3000;
SET DEADLOCK_PRIORITY LOW;
SET TRANSACTION ISOLATION LEVEL READ COMMITTED;

DECLARE @SyntheticTenantId int = NULL;
DECLARE @SyntheticUserId int = NULL;
DECLARE @FailedAtUtc datetime2(7) = '2026-12-17T19:02:36.1833530';
DECLARE @WindowStartUtc datetime2(7) = DATEADD(hour, -24, @FailedAtUtc);
DECLARE @ExpectedUnits bigint = 195;

IF DB_NAME() <> N'Shale' OR @@TRANCOUNT <> 0
   OR ISNULL(@SyntheticTenantId, 0) < 1 OR ISNULL(@SyntheticUserId, 0) < 1
    THROW 50000, 'APPROVED_SYNTHETIC_SCOPE_REQUIRED', 1;

IF ISNULL(TRY_CONVERT(int, SESSION_CONTEXT(N'ShaleClientId')), 0) <> @SyntheticTenantId
    THROW 50000, 'SYNTHETIC_TENANT_CONTEXT_REQUIRED', 1;

-- Require visibility of the enabled FILTER predicates and direct SELECT on all
-- evidence objects. Runtime principals are deliberately ineligible.
IF EXISTS (
    SELECT 1
    FROM (VALUES (N'dbo.AiQuotaReservation'), (N'dbo.AiRememberedInvocationV1'),
                 (N'dbo.AiCaseDataInvocation'), (N'dbo.AiCimdInvocationV1'),
                 (N'dbo.IntegrationAccessAuditLog'), (N'dbo.AiRememberedUseV1')) required(ObjectName)
    WHERE ISNULL(HAS_PERMS_BY_NAME(required.ObjectName, 'OBJECT', 'SELECT'), 0) <> 1
       OR NOT EXISTS (
           SELECT 1 FROM sys.security_predicates p
           JOIN sys.security_policies s ON s.object_id = p.object_id
           WHERE p.target_object_id = OBJECT_ID(required.ObjectName, 'U')
             AND p.predicate_type = 0 AND s.is_enabled = 1
             AND s.name = N'TenantFilter' AND SCHEMA_NAME(s.schema_id) = N'sec'
       )
)
    THROW 50000, 'EVIDENCE_SELECT_OR_ENABLED_TENANT_FILTER_NOT_VISIBLE', 1;

WITH WindowReservations AS (
    SELECT q.ShaleClientId, q.UserId, q.IntegrationId, q.GrantId, q.SessionId,
           q.InvocationId, q.Operation, q.Admitted, q.RowCost,
           DATEADD(hour, DATEDIFF(hour, CONVERT(datetime2(7), '2000-01-01'), q.AdmittedAt),
                   CONVERT(datetime2(7), '2000-01-01')) AS UtcHour
    FROM dbo.AiQuotaReservation q
    WHERE q.ShaleClientId = @SyntheticTenantId AND q.UserId = @SyntheticUserId
      AND q.AdmittedAt > @WindowStartUtc AND q.AdmittedAt < @FailedAtUtc
),
Evidence AS (
    SELECT q.Operation, q.Admitted, q.RowCost, q.UtcHour, q.IntegrationId,
           CASE route.RouteCount
               WHEN 0 THEN 'UNMATCHED_INVOCATION'
               WHEN 1 THEN CASE WHEN r.InvocationId IS NOT NULL THEN 'REMEMBERED'
                                WHEN p.InvocationId IS NOT NULL THEN 'PREDECESSOR'
                                ELSE 'EXTERNAL' END
               ELSE 'AMBIGUOUS_INVOCATION'
           END AS QuotaRoute,
           CASE
               WHEN route.RouteCount > 1 THEN 'AMBIGUOUS_INVOCATION'
               WHEN allowed.Id IS NOT NULL AND route.HasHandoff = 1
                 AND (r.InvocationId IS NULL OR u.InvocationId IS NOT NULL) THEN 'AUDITED_HANDOFF'
               WHEN allowed.Id IS NOT NULL THEN 'AUDITED_READ_HANDOFF_UNVERIFIED'
               WHEN ISNULL(a.QuotaDenial, 0) = 1 THEN 'AUDITED_QUOTA_DENIAL'
               WHEN ISNULL(a.InvalidInput, 0) = 1 THEN 'AUDITED_INVALID_INPUT'
               WHEN ISNULL(a.OtherFailure, 0) = 1 THEN 'AUDITED_OTHER_FAILURE'
               ELSE 'NO_MATCHED_OUTCOME_AUDIT'
           END AS OutcomeEvidence,
           ISNULL(a.TerminalFailure, 0) AS TerminalFailure
    FROM WindowReservations q
    LEFT JOIN dbo.AiRememberedInvocationV1 r
      ON r.InvocationId = q.InvocationId AND r.ShaleClientId = q.ShaleClientId AND r.UserId = q.UserId
     AND r.IntegrationId = q.IntegrationId AND r.GrantId = q.GrantId AND r.SessionId = q.SessionId
    LEFT JOIN dbo.AiCaseDataInvocation p
      ON p.InvocationId = q.InvocationId AND p.ShaleClientId = q.ShaleClientId AND p.UserId = q.UserId
     AND p.IntegrationId = q.IntegrationId AND p.GrantId = q.GrantId AND p.SessionId = q.SessionId
    LEFT JOIN dbo.AiCimdInvocationV1 c
      ON c.InvocationId = q.InvocationId AND c.ShaleClientId = q.ShaleClientId AND c.UserId = q.UserId
     AND c.IntegrationId = q.IntegrationId AND c.GrantId = q.GrantId AND c.SessionId = q.SessionId
    LEFT JOIN dbo.AiRememberedUseV1 u
      ON u.InvocationId = r.InvocationId AND u.ShaleClientId = r.ShaleClientId
    CROSS APPLY (VALUES (
        CASE WHEN r.InvocationId IS NULL THEN 0 ELSE 1 END
      + CASE WHEN p.InvocationId IS NULL THEN 0 ELSE 1 END
      + CASE WHEN c.InvocationId IS NULL THEN 0 ELSE 1 END,
        COALESCE(r.CorrelationId, p.CorrelationId, c.CorrelationId),
        COALESCE(r.ReadEventId, p.ReadEventId, c.ReadEventId),
        COALESCE(r.HandoffConsumed, p.HandoffConsumed, c.HandoffConsumed)
    )) route(RouteCount, CorrelationId, ReadEventId, HasHandoff)
    LEFT JOIN dbo.IntegrationAccessAuditLog allowed
      ON allowed.InvocationId = q.InvocationId AND allowed.ShaleClientId = q.ShaleClientId
     AND allowed.UserId = q.UserId AND allowed.IntegrationId = q.IntegrationId
     AND allowed.GrantId = q.GrantId AND allowed.SessionId = q.SessionId
     AND allowed.Tool = CASE q.Operation WHEN 'SEARCH' THEN 'search_cases' WHEN 'OVERVIEW' THEN 'get_case_overview' END
     AND allowed.Stage = 'READ' AND allowed.Outcome = 'ALLOWED_READ'
     AND (route.RouteCount = 0 OR (route.RouteCount = 1
          AND allowed.CorrelationId = route.CorrelationId AND allowed.Id = route.ReadEventId))
    OUTER APPLY (
        SELECT MAX(CASE WHEN l.Outcome = 'THROTTLED' AND l.Reason = 'QUOTA' THEN 1 ELSE 0 END) AS QuotaDenial,
               MAX(CASE WHEN l.Outcome = 'INVALID_INPUT' THEN 1 ELSE 0 END) AS InvalidInput,
               MAX(CASE WHEN l.Outcome <> 'ALLOWED_READ' THEN 1 ELSE 0 END) AS OtherFailure,
               MAX(CASE WHEN l.Stage = 'TERMINAL' AND l.Outcome <> 'ALLOWED_READ' THEN 1 ELSE 0 END) AS TerminalFailure
        FROM dbo.IntegrationAccessAuditLog l
        WHERE l.InvocationId = q.InvocationId AND l.ShaleClientId = q.ShaleClientId AND l.UserId = q.UserId
          AND l.IntegrationId = q.IntegrationId AND l.GrantId = q.GrantId AND l.SessionId = q.SessionId
          AND l.Tool = CASE q.Operation WHEN 'SEARCH' THEN 'search_cases' WHEN 'OVERVIEW' THEN 'get_case_overview' END
          AND (route.RouteCount = 0 OR (route.RouteCount = 1 AND l.CorrelationId = route.CorrelationId))
    ) a
)
SELECT CASE WHEN GROUPING(Operation) = 1 THEN 'TOTAL'
            WHEN GROUPING(UtcHour) = 0 THEN 'UTC_HOUR' ELSE 'ATTRIBUTION' END AS Summary,
       Operation, Admitted, RowCost, UtcHour, QuotaRoute, OutcomeEvidence,
       COUNT_BIG(RowCost) AS ReservationCount,
       COALESCE(SUM(CONVERT(bigint, RowCost)), 0) AS ChargedUnits,
       COUNT_BIG(DISTINCT IntegrationId) AS DistinctIntegrationRegistrations,
       COUNT_BIG(DISTINCT CASE WHEN RowCost > 0 THEN IntegrationId END) AS DistinctChargedRegistrations,
       COALESCE(SUM(CONVERT(bigint, TerminalFailure)), 0) AS ReservationsWithTerminalFailure,
       CASE WHEN GROUPING(Operation) = 1
            THEN COALESCE(SUM(CONVERT(bigint, RowCost)), 0) - @ExpectedUnits END AS DeltaFrom195
-- Keep a single zero-valued TOTAL even when no reservations are visible.
FROM (VALUES (1)) report(Anchor)
LEFT JOIN Evidence ON report.Anchor = 1
GROUP BY GROUPING SETS ((), (Operation, Admitted, RowCost, UtcHour),
                      (Operation, Admitted, RowCost, QuotaRoute, OutcomeEvidence))
HAVING GROUPING(Operation) = 1 OR COUNT_BIG(RowCost) > 0
ORDER BY GROUPING(Operation) DESC, GROUPING(UtcHour), UtcHour, Operation, Admitted, RowCost,
         QuotaRoute, OutcomeEvidence
OPTION (MAXDOP 1);

-- Separately check the reported failed search at the exact upper boundary.
-- Zero or several matching rows warrant verification of the timestamp/visibility.
SELECT @WindowStartUtc AS ExclusiveWindowStartUtc, @FailedAtUtc AS ExclusiveWindowEndUtc,
       @ExpectedUnits AS ExpectedPriorChargedUnits,
       COUNT_BIG(*) AS ReservationsAtEndForSyntheticActor,
       COUNT_BIG(CASE WHEN q.Operation = 'SEARCH' AND q.Admitted = 0 AND q.RowCost = 0 THEN 1 END)
           AS ZeroCostSearchDenialsAtEnd
FROM dbo.AiQuotaReservation q
WHERE q.ShaleClientId = @SyntheticTenantId AND q.UserId = @SyntheticUserId AND q.AdmittedAt = @FailedAtUtc
OPTION (MAXDOP 1);
