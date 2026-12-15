# Long-lived MCP connection disconnect follow-up

## Production evidence

The scoped owner readback found an unrevoked remembered root, original grant, and security anchor. The owner and tenant are active. The persistent approval binding is current. The original delegation's capability revision is stale and the publication freshness window has elapsed. There are 991 refresh rows, 990 consumed rows, and zero revoked rows. The root was still unrevoked after Settings returned HTTP 503 and the incident window contains no disconnect, replay, or refresh audit for that grant. These observations concern this connection only. The current Hermes refresh failure and remote callback outcome remain uncorrelated.

`AiPersistentRememberedRequireAuthorityV1` requires the original delegation to match the current enabled product capability revision. Audited global enable/disable advances that revision even when a later transition enables the same product. This is intentional invalidation. Compare the allowed global control event times with the operator change record. The rows supplied here establish a mismatch without identifying the transition that originally advanced it.

Refresh and code proof also require applicable current publication metadata. The DCR prepare procedure checks the registered revision before renewing its four-minute publication window. CIMD prepares the exact governed metadata revision and refreshes its publication only after validation. These requests can restore transient freshness, while an older capability revision remains ineligible. The resource path uses the remembered authority helper with `RequireFresh=0` and still checks its own binding and authority. An elapsed publication window alone cannot be used to infer that an existing ACCESS proof failed. The former Settings status computed only root, grant, anchor and idle lifecycle fields. It had no signal for either the stale revision or an elapsed publication window.

### Production statement-level Query Store evidence, December 15, 2026

| Statement | Query / plan | UTC window or end time | Aborted | Mean duration | Mean logical reads |
| --- | --- | --- | ---: | ---: | ---: |
| `ORIGIN_OR_FAMILY_GRANTS` | 43078 / 5395 | 17:00–18:00 | 2 | 4,973.07 ms | 986,974.50 |
| `ORIGIN_OR_FAMILY_GRANTS` | 43078 / 5395 | 18:00–19:00 (partial) | 2 | 4,714.75 ms | 646,647 |
| `REFRESH_ROWS` | 43084 / 5399 | ended 18:04:45.703 | 1 | 3,192.45 ms | 711,666 |

The browser's disconnect returned HTTP 503 at 18:04:45.702852915 UTC. The end of the refresh-row update falls in the same rounded millisecond. The last observed root marker update preceded it at 18:04:40.693 UTC. Together with the root still unrevoked and the absent disconnect audit, the timing strongly supports an aborted disconnect transaction during historical credential work. Query Store aggregates carry no request correlation key, so this is temporal corroboration rather than a formal request-level attribution. The four grant-update aborts independently corroborate the expensive statement found in the disposable reproduction. The required audit inserts completed in under 0.4 ms.

The projection returned no AI capability control transitions in the selected 17:00–19:00 UTC interval. The origin's current revision mismatch remains established. The evidence does not date the transition that produced it. The Hermes refresh failures and remote OAuth callback remain separate open issues.

At 19:27:06 UTC on December 15, 2026, a fresh production SSMS session returned zero registry-confinement findings and V1 for the hash-pinned catalog batch. The PowerShell parser had rejected that first expected result set before reading the catalog version. The fix checks both result sets while retaining the same SQL bytes. [Live catalog record and operator procedure](production-mcp-disconnect-deployment.md)

## Disconnect work and audit boundaries

The original procedure updates every unrevoked refresh row for the connection, including consumed generations, and revokes expired grants, sessions and credential leaves. Those historical writes invoke immutable-table triggers and RLS write predicates even though they do not stop another valid use. The original grant/session and the security anchor have a different role and are closed explicitly. Query Store currently shows statement totals grouped by the module: 70 regular and two aborted in 17:00–18:00 UTC, then 31 regular and three aborted in the partial 18:00–19:00 bucket. The approximately five-second aborted executions match the order of the current JDBC query budget. These are statement records and cannot be counted as five failed HTTP requests. CPU, buffer latch and unclassified waits support investigating statement work; the current snapshots establish no blocking only at the sample times.

### Native reproduction and actual plans

The disposable test used the pinned Developer SQL Server image, the installed schema, the restricted connection-management login and the real owner/root and audit path. It preserved RLS and triggers. Each case seeded one grant, session, leaf, ACCESS and refresh record per generation with representative expired and live leaves. Each size also retained the earlier roots, so reads in the table below include cumulative background history. Timings with actual-plan collection include plan overhead and are not normal-path latency.

| Generations | Original profiled elapsed | Original grant logical reads | Original ACCESS logical reads | Refresh rows examined | Required audit logical reads |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 1,000 | 1,425 ms | 4,203 | 4,039 | 1,001 | 6 |
| 5,000 | 25,796 ms | 23,195 | 10,206 | 6,002 | 7 |
| 10,000 | 118,168 ms | 54,774 | 40,557 | 16,003 | 7 |

The original grant update ran a scan with a leaf existence check; the ACCESS update ran scans/seeks, joins and filters. Logical reads and rows examined rose with retained history. The original refresh update stamped 1,001, 5,001 and 10,001 rows on the three roots. The required audit remained one insert. The plans include tenant filters and write predicates under the restricted login. The measurements do not isolate RLS CPU from joins, triggers or other write work. As a separate check without plan streaming or a larger query budget, the original 10,000-generation call hit the existing deadline after 5,027 ms. Local Query Store identified the `UPDATE dbo.AiDelegationGrant` statement as the aborted statement in that probe. This attribution is specific to the disposable reproduction.

| Generations | Corrected profiled elapsed | Corrected grant logical reads (original + live leaves) | Corrected ACCESS logical reads | Refresh rows examined | Required audit logical reads |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 1,000 | 397 ms | 4,179 | 426 | 2 | 7 |
| 5,000 | 425 ms | 640 | 516 | 2 | 7 |
| 10,000 | 554 ms | 1,017 | 841 | 2 | 7 |

SQL Server used an indexed generation seek at each corrected scale. The leaf plans still examined historical rows, but only wrote live leaves. Table sizes and optimizer plan choices differed between the original and corrected fixture runs, so the individual read totals are plan observations rather than controlled scaling coefficients. The separate corrected 10,000-generation call through the ordinary Java store, with the original five-second statement budget, completed in 435 ms. The native test also verified that consumed-token replay still closes the root, an audit fault rolls back the disconnect, a stale publication can recover through the reviewed DCR prepare path, and a changed capability revision still denies client proof.

Use the [sanitized statement projection](sql/mcp-disconnect-query-store-statements.sql) in the existing authorized read-only Shale session. Each fixed label corresponds to a specific revocation statement. Inspect rows with `ExecutionType=Aborted` and their `QueryId` and `PlanId`. Wait statistics are joined separately to avoid multiplying execution counts. First/last execution times identify statement-end ranges within a Query Store interval. Client timeout versus other cancellation and exact correlation with a single HTTP attempt require independent evidence. Query text, plan XML, cached parameter values, root IDs, and principals stay on the diagnostic server. [Query Store runtime and statement attribution](https://learn.microsoft.com/en-us/sql/relational-databases/system-catalog-views/sys-query-store-query-transact-sql)

The correction closes the owner root, original grant/session, still-live mapped leaves, the current refresh generation, and the security anchor in the same transaction as the existing `DISCONNECTED` or `REFRESH_REUSE` audit. The current generation is read under the root lock and addressed through the existing unique `(ShaleClientId, ConnectionId, Generation)` index. Consumed generation digests remain present for replay detection. Expired leaf expiry is immutable; the historical links and their prior audits remain available. The revocation path remains callable by the owner with a current bound WEB session independently of OAuth eligibility. It does not check publication freshness or match the current capability revision to revoke. Failed audit still rolls the action back.

Under the corrected procedure, a successful disconnect is established by the root marker and committed audit. It normally stamps one refresh row and leaves consumed generations with their previous timestamps.

Settings returns an Unavailable state for an owner-visible saved root whose authority snapshot cannot be confirmed. It keeps Disconnect available for unavailable and expired roots. This is a status projection; issuance and resource calls continue to enforce live authority independently.

## Review and release boundaries

The optional `until-revoked-disconnect-v2.sql` upgrade validates existing receipts, uses the existing schema and capability application locks, and requires a fresh owner session with all five controls OFF. It changes two procedures, introduces no tables, indexes, grants, or identities, and records a separate sealed disconnect variant. Original V1 source/catalog receipts are retained. The revised runtime verifier checks the complete graph with either exact installed version and fails closed on unknown variants. The old server's verifier requires the original SQL definitions, and the old Web bundle cannot render the new status. The [coordinated deployment and rollback plan](production-mcp-disconnect-deployment.md) specifies the compatibility order and separate approval for each mutation. No upgrade, deployment, restart, or production revocation was performed.

Credential retention is a separate security design. Removing consumed digests can turn a replay into an ordinary unresolved credential. Moving or pruning records can also change referential lineage and evidence retention. The draft keeps all history. Compare the per-statement CPU and I/O from the production projection and the disposable actual plans before proposing any new index. An added index would require verifying the deployed table and catalog receipts and recording its insertion/storage cost under continuous rotation.

Run the benchmark with the existing [hash-gated TLS fixture](production-mcp-resource-authentication.md#recreate-the-pr-2018-fixture). Import the disposable certificate into the native harness truststore with the synthetic passphrase shown below. In that disposable environment select:

```powershell
mvn -B -ntp '-Duser.timezone=Etc/UTC' "-Djavax.net.ssl.trustStore=$env:SHALE_AI_SQL_TRUSTSTORE" '-Djavax.net.ssl.trustStorePassword=synthetic-trust' -pl shale-data -am '-Dtest=AiRememberedDisconnectScaleLocalSqlServerTest#longHistoriesUseBoundedRevocationWritesAndRetainAudit' '-Dsurefire.failIfNoSpecifiedTests=false' test
```
