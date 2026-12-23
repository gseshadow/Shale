# SQL Server session revocation

## Read-only SSMS diagnostic

Run in the database under review with permission to see trigger metadata. An empty result is
inconclusive if the operator lacks metadata visibility. No user or session data is read.

```sql
SELECT DB_NAME() AS DatabaseName, SCHEMA_NAME(t.schema_id) AS SchemaName,
       t.name AS TableName, tr.name AS TriggerName, tr.is_disabled AS IsDisabled,
       tr.is_instead_of_trigger AS InsteadOfTrigger, ev.type_desc AS TriggerEvent
FROM sys.tables AS t
JOIN sys.triggers AS tr ON tr.parent_id = t.object_id
JOIN sys.trigger_events AS ev ON ev.object_id = tr.object_id
WHERE t.object_id = OBJECT_ID(N'dbo.UserSessions', N'U')
ORDER BY tr.name, ev.type_desc;
```

An enabled UPDATE trigger makes a bare UPDATE OUTPUT illegal (SQL Server error 334),
even when the predicate matches no rows. Keep the trigger enabled. The application captures
matched public UUIDs with OUTPUT INTO and selects them in the same batch on the original
connection. No migration or permission change is required. Deploy the corrected API through
the ordinary release process after review. A previously failed request was rolled back.
Recheck any sessions that operators intended to revoke and retry if still active.

## HTTP impact

On the affected source the SQL error escapes the service as IllegalStateException.
ApiExceptionHandler returns a sanitized HTTP 500. No successful response, security audit,
or invalidation event is produced. Existing tokens may remain usable until separately invalidated
or expired. These local observations apply to authorized requests reaching the update.

| POST route | Before | Corrected success |
| --- | --- | --- |
| /api/admin/sessions/{sessionId}/revoke | 500 | 204 |
| /api/sessions/{sessionId}/revoke | 500 | 204 |
| /api/sessions/revoke-others | 500 | 200 with revokedCount |
| /api/sessions/current/revoke | 500 | 204 |
| /api/auth/logout | Separate UserSessionDao update without OUTPUT | 200 |

Single-session retries preserve the original timestamp and reason and retain the existing
matched-row audit and notification semantics. Bulk revocation excludes the current session
and previously revoked rows. Current logout publishes no hint. SessionSecurityAuditLog and
the trigger's EntityActionAuditLog are transactional. No credential material enters either.

## Local verification

Use Windows PowerShell 7 with the initialized PR #2038 ShaleDev fixtures, JDK 21, the offline
Maven cache and integrated local SQL administration. Sign out Cedar assistant2 first.
From the fix checkout run the following in a fresh process.

```powershell
pwsh -NoProfile -File build/test-session-revocation.ps1
```

This runs a rollback-only cascade fixture and Maven tests against the actual service classes.
Only the local runtime login is used for service calls. The tests create synthetic sessions,
retire them and retain normal audit history. The cascade fixture exercises a linked authorization
transaction and both ACCESS and REFRESH credentials. AiCascade_Web marks the delegated session
revoked with SECURITY and writes one deactivation audit. It preserves grant, credential and
authorization history. Both AiValidateAccessV1 and AiRefreshCredentialsV1 require an unrevoked
session. Resolving a credential owner alone does not authorize use. The test checks that shared
eligibility condition and rollback. AI capability and tenant policy remain off in ShaleDev,
so end-to-end AI authorization with an enabled integration requires an isolated AI test environment.

The PR #2036 service at e99bc17 matched the original base. PR #2038's conditional SQL rewrite
does not match the fixed batch. Retain it only for older worktrees if needed. Remove the SQL
rewrite when legacy support ends, keeping the independent local notification substitution.
For direct verification exclude the entire service overlay and use a fresh private classes
directory so a stale compiled overlay cannot take precedence. Test two signed-in clients for
live hint delivery and confirm that a revoked remembered session cannot reconnect.
