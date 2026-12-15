# MCP OAuth and connection-management investigation after PR #2023

The [long-lived disconnect follow-up](production-mcp-disconnect-scale-followup.md) covers the later scoped production evidence and the optional catalog upgrade. This page describes the original deployed behavior and diagnostic patch.

The supplied production evidence identifies merge `96d8d1b05a0c7c7174f00d2a89bffeddc2700f11` and JAR SHA-256 `D88FF3D5A52312CAE51BD63C55081CC51297AB31A55038E93D22017585E55D97`. This investigation used that source and a disposable SQL fixture. No production query or mutation was run.

## Incident evidence

| UTC on December 15, 2026 | Observation |
| --- | --- |
| 17:50:14, 17:56:49, 18:03:26 | Scheduled installation verification passed. |
| 18:03:43, 18:03:45, 18:03:49 | Shale logged client-auth-stage SQL 59101, SQLState S0001. |
| 18:04:10 | One persistent resource-authentication SQL execution succeeded in 52 ms. |
| 18:04:45.702852915 | Settings disconnect returned HTTP 503 with the generic management message. |

Hermes Desktop initially reported connectivity for synthetic and ordinary accounts. The remote agent reported refresh HTTP 400, then a noninteractive OAuth error, parking and callback timeout. The three Shale entries contain neither a grant kind nor a request identifier that matches the Hermes attempt. HTTP 400 alone cannot distinguish the OAuth response codes. Establish the remote runtime instance and client version, the status timeline, whether its token request reached Shale, and whether the callback listener was reached. Treat the desktop profile, the remote credential cache, and the callback transport as separate evidence. The successful resource check does not identify the affected grant or establish that a previous refresh worked.

## Client authentication and refresh

`CimdOAuthProviders.clients()` uses `CLIENT_AUTH` for external code exchange, refresh and revocation. During an exchange, `CimdOAuthLifecycle.authenticateExchange` prepares governed metadata, resolves the credential owner through the neutral store, loads scoped client proof, and verifies the client method and any assertion. Application security/input rejections map to `invalid_client`. A SQL exception wrapped by `AiSql` as an availability failure maps to `server_error` at this stage. A failure after client authentication in the grant provider maps to `invalid_grant` and logs `REFRESH` or `CODE_EXCHANGE` separately.

| Selected contract | Refresh owner resolver | Client proof | Refresh mutation |
| --- | --- | --- | --- |
| `UNTIL_REVOKED_V1` | `AiPersistentRememberedResolveRefreshV1` | `AiPersistentRememberedLoadClientProofV1` | `AiPersistentRememberedRefreshTokensV1` → `AiPersistentRememberedRotateRefreshV1` |
| `REMEMBERED_V1` | `AiRememberedResolveRefreshV1` | `AiRememberedLoadClientProofV1` | `AiRememberedRefreshTokensV1` → `AiRememberedRotateRefreshV1` |
| Earlier external V2/DCR V3 | `AiExternalResolveRefreshV2` | `AiExternalLoadClientProofV2` | `AiExternalRefreshV2` |

The trusted contract selects the resolver and scoped issuer together. The neutral lookup requires the exact refresh digest internally, client ID, issuer and resource, and a unique owner. The persistent resolver uses shared tables, so an older remembered refresh credential can resolve to an owner without meeting successor authority. The OAuth provider does not fall back to a predecessor issuer. PR #2023's fallback is for resource ACCESS authentication only, after a qualifying SQL rejection. The alternate path is the manual/legacy Case runtime, which is distinct from a predecessor external OAuth issuer. Deadline, failed lease cleanup and proof-validation failures do not qualify.

For persistent **refresh client proof**, the reviewed source exposes these 59101 paths:

- `AiPersistentRememberedRequireAuthorityV1` requires one committable transaction and the expected root and freshness arguments. It rejects a missing or foreign root, missing joined family, grant or original session, revoked root/grant/original session, insufficient grant scope, disabled product or an original session tied to another capability revision.
- `AiPersistentRememberedRequireLifetimeV1` requires the matching unrevoked grant, a current synthetic security anchor for the same owner of type `DESKTOP` without an application instance, and a valid root inactivity window. A missing/revoked/expired anchor, missing or elapsed idle deadline, or a future last-use time denies the operation.
- After the governed metadata check, `AiPersistentRememberedRequireAuthorityV1` checks the deadline again. Elapsed time while waiting on authority and metadata locks can also produce 59101.
- The nested `AiPersistentRememberedOAuthAuthorityV1` uses 59501 for failed persistent approval or publication binding, disabled or stale metadata, disallowed scope, registration or key; actor and capability gates have their own 58403 and 58404 errors. A fresh lease/binding failure uses 59501. The application-lock helper can return 58401. The code exchange uses `AiPersistentOAuthAuthorityV1`, not the remembered refresh lifetime branch. The predecessor remembered authority and lifetime helpers can also issue 59101 when that contract is selected.

A public client's binding stays `none`. A confidential client must prove the original allowed key with a valid short `private_key_jwt`, a fresh assertion identifier and the expected audience. The resolver and issuer recheck exact client, issuer and resource. Rotation serializes on the root and consumes one generation before minting a replacement refresh and ACCESS pair. A correctly bound second use of a consumed refresh credential takes the replay path. It commits root/family revocation and a `REFRESH_REUSE` audit, then returns denial. A later client proof can fail with 59101 before rotation runs. A concurrent attempt that starts after the revocation can stop at that proof itself. Parallel refresh, or retry after losing a successful response, could produce these observations. The production evidence does not establish either sequence, a wrong client, or which grant failed. Keep the replay and binding rules in force. [OAuth 2.0 Security BCP](https://www.rfc-editor.org/rfc/rfc9700.html#name-refresh-token-protection)

## Disconnect and older connections

Settings sends a root UUID through ordinary authenticated Shale Web. `RememberedConnectionController` checks that the bound bearer agrees with the authenticated principal, derives the owner from that principal, and takes the session ID from the token. Missing or unbound authorization fails before the store. A malformed UUID fails request binding. The exact generic 503 occurs when the store factory or management call throws `IllegalStateException` or `SecurityException`.

For the production contract, `AiRememberedConnectionStore` calls `AiPersistentRememberedDisconnectV1`. The predecessor calls `AiRememberedDisconnectV1`. The paths to the controller's 503 cover:

- A dedicated connection lease, login, tenant-context or autocommit preflight, statement preparation or bound parameter, execution, result drain or close failure. The existing connection provider deliberately redacts some failures before the controller sees them. A procedure SQL exception carried by `AiSql` retains its numeric error and can carry its procedure.
- SQL can reject an ambient or implicit transaction, an unavailable application lock or actor, or a WEB session that is expired, revoked, foreign, or missing. Permission or module failures, SQL 1222, deadlock, connection loss or driver deadlines also enter the generic path.
- `AiPersistentRememberedRevokeRootV1` rejects invalid transaction/arguments, an absent or foreign root, missing required linkage, or a failed guarded update. It revokes the selected root and its family under the same transaction as the existing `DISCONNECTED` entity-action audit. Required audit failure rolls the operation back. Connection loss or a close error after commit can also produce 503. Use a separate read to establish whether the action committed.
- `AiUntilRevokedIntegrationV1` is a view over the shared `AiIntegrationRegistration` table with optional persistent trust. The current list can therefore show an older remembered root. Its `CONNECTED` state checks root, grant and anchor lifecycle fields. It does not attest persistent approval, current capability revision, metadata freshness or eligibility to refresh. A current owner with a valid WEB session can disconnect that root through the normal audited procedure. Older non-remembered external V2 families have no remembered root for this endpoint. A missing root UUID alone cannot identify whether such a family existed.

The Settings display can therefore say `Connected` for a predecessor root which the new issuer rejects. This is a status-versus-authority gap. It does not explain a 503 for a valid owner and current WEB session. The draft corrects the diagnostics gap and retains the deployed status vocabulary. It adds closed metadata for management failures and the OAuth client-auth stage, including the flow and an allowlisted procedure if JDBC supplies one. SQL definitions, privileges, HTTP/OAuth responses and audit transactions stay as deployed. Any richer status indicator should distinguish saved connections from current OAuth eligibility without hiding the ability to disconnect. [Microsoft JDBC error metadata](https://learn.microsoft.com/en-us/sql/connect/jdbc/handling-errors?view=sql-server-ver17)

## Foreground SQL contention

The scheduler waits five minutes after each pass returns and runs one pass at a time per worker. Subtract logged elapsed time from pass completion to estimate each verification interval. On the same uninterrupted worker, the 18:03:26 completion puts the next ordinary scheduled start at or after 18:08:26. The three immediate client-auth failures and the 18:04:45 disconnect therefore fall outside that worker's next scheduled pass. Other workers or operator-triggered checks require separate evidence.

Foreground requests wait on credential and authority rows and can take the transaction-owned capability and tenant application locks. A resource SQL 1222 is treated as a deadline, while a driver execute or network deadline can cover other causes. The verifier probes catalogs and identities with separate sources and does not acquire the foreground authority graph's application locks. Shared SQL CPU, worker/session capacity, metadata locks and some predecessor pools can still contribute to overlap. Historical timestamps alone do not identify a blocking statement, blocking writer or capacity bottleneck. [Azure SQL performance bottlenecks](https://learn.microsoft.com/en-us/azure/azure-sql/database/identify-query-performance-issues?view=azuresql)

## Read-only operator commands

Run [the SQL batch](sql/mcp-oauth-connection-triage.sql) in the approved existing Shale SQL session. Set the three scoped variables locally only if the operator already knows the owner and connection from the incident. Leave them `NULL` to skip the scoped row query. The output contains booleans and aggregate counts, with no identifiers, tokens or credential hashes. Current approval, idle and session states cannot establish their historical values. Audit counts are tied to the selected original grant and UTC window. Query Store may aggregate a wider interval than the incident, and the DMV output describes only the current instant. A denied or empty result is an evidence gap. [Query Store wait statistics](https://learn.microsoft.com/en-us/sql/relational-databases/system-catalog-views/sys-query-store-wait-stats-transact-sql?view=sql-server-ver17)

From the repository root, query the existing workspace where Shale already ingests App Service console and HTTP logs.

```powershell
$workspace = Read-Host 'Existing Shale Log Analytics workspace customer ID'
$projection = Get-Content -LiteralPath .\docs\sql\mcp-oauth-connection-triage.kql -Raw
az monitor log-analytics query --workspace $workspace --analytics-query $projection --output table
```

The query returns allowlisted event classes, time, HTTP status, and numeric metrics. It leaves request payloads, cookies, path IDs, client network information, user agents and raw text in the log store. Flow and SQL procedure fields remain empty on the deployed build. Log ingestion time can differ from application event time. Similar timestamps do not join separate requests. [Azure App Service HTTP log columns](https://learn.microsoft.com/en-us/azure/azure-monitor/reference/tables/appservicehttplogs) · [App Service console and HTTP queries](https://learn.microsoft.com/en-us/azure/app-service/tutorial-troubleshoot-monitor)

Run this projection separately on a local log export from each affected Hermes runtime. It selects literal event labels and an ISO-style timestamp when available.

```powershell
$log = Read-Host 'Local Hermes diagnostic log path'
Get-Content -LiteralPath $log | ForEach-Object {
    $at = [regex]::Match($_, '^\[?(\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}:\d{2}(?:[.,]\d{1,9})?(?:Z|[+-]\d{2}:\d{2})?)').Groups[1].Value
    $event = switch -Regex ($_) {
        '(?i)\brefresh\b.{0,120}\b(?:HTTP(?:/[0-9.]+)?[ =:]*)400\b' { 'REFRESH_HTTP_400'; break }
        '\bOAuthNonInteractiveError\b' { 'NON_INTERACTIVE_OAUTH'; break }
        '(?i)\bpark(?:ed|ing)\b' { 'CONNECTION_PARKED'; break }
        '(?i)\bcallback\b.{0,100}\b(?:timeout|timed out)\b' { 'CALLBACK_TIMEOUT'; break }
    }
    if ($event) { [pscustomobject]@{Timestamp=$at; Event=$event} }
}
```

## Disposable reproductions

Use the existing [hash-gated TLS fixture](production-mcp-resource-authentication.md#recreate-the-pr-2018-fixture). The native cases exercise concurrent refresh replay, owner isolation and audited disconnect for a predecessor root, and a foreground lock timeout that clears on release. The lock is induced in a disposable transaction and does not implicate the scheduled verifier.

```powershell
mvn -B -ntp -pl shale-data -am '-Dtest=AiUntilRevokedPublicLocalSqlServerTest#concurrentBoundRefreshRotatesOnceAndCommitsReplayRevocation+successorListsOlderRememberedRootAndAllowsAuditedOwnerDisconnectWithoutRefreshAuthority+clientProofSqlLockTimeoutIsDistinctFromAuthorityRejection' '-Dsurefire.failIfNoSpecifiedTests=false' test
```
