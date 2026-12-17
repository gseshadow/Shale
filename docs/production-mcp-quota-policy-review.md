# MCP Case quota policy proposal

**Design draft. Production approval requires the capacity and disclosure gates below.**

Source baseline is the deployed PR #2026 application commit
`c49de3edba478acf9770ed03a88bb9d81e5a5dae`, with SQL catalog V2. The reported
195-unit synthetic balance correctly refused a 10-unit search at the 200-unit
user ceiling. It establishes an interactive usability limit, with no evidence
of SQL saturation from that event alone.

## Reconcile the synthetic user's 195 units

The [scoped incident diagnostic](sql/mcp-quota-incident-195.sql) is **blocked for
production SSMS**. Its matching tenant-context guard is deliberate, but the
earlier draft assumed a supported operator setup without establishing one. The
reported production operator session is connected to Shale with no open
transaction and a missing tenant context. Keep the guard and retain the failure.

The [production operator connection](production-mcp-binding-operator-discovery.md#4-read-sql-state-and-evaluate-the-mapping)
is a fresh, certificate-validated SSMS connection to
`tcp:shale.database.windows.net,1433`, database `Shale`, using existing
authorized operator credentials. The documented metadata batch expects a
neutral session. The [Contacts Phase 3A wrapper](contacts-phase-3a-readiness-runbook.md#method-b-sqlcmd-same-session-wrapper)
sets caller-supplied context for that specific Contacts gate in one connection.
Its approval does not extend to MCP quota history. MCP data procedures derive
context internally from their own authority and restore it. Their service roles
cannot read the evidence tables directly.

The historical [authoritative RLS export](testing/case-read-local-security-verification.md#evidence-schema-and-contract-decision)
documents explicit administrative branches in the predicate for `dbo` and
`ShaleAdmins`. Verify the live predicate separately if a later design depends
on it. Visibility through an administrative branch cannot establish tenant
authorization or satisfy the current matching-context guard.

The [dedicated operator packet](production-mcp-quota-operator-runbook.md)
implements that aggregate-only boundary. Its independent approver binds the
individual SQL operator to the fixed synthetic actor, interval and purpose.
Issuance seals the complete incident and deployment revisions plus the evidence
target fingerprint. The countersigned procedure rejects stale approvals, resets
caller ROWCOUNT and commits consumption and audit before it releases results.
It uses the existing RLS predicate unchanged and
leaves the caller's session neutral. Static ownership chaining supplies the six
fixed reads without adding grants to the V2 ledger or audit objects. Review of
the live predicate, marker role, target pins, and V2 receipt compatibility and separate
production approval remain required. The ad hoc tenant-context batch remains an
offline reference.

The diagnostic uses the strict UTC interval
`(2026-12-16 19:02:36.1833530, 2026-12-17 19:02:36.1833530)`.
It shows the hourly ledger, route/outcome attribution, and one reconciliation
total. The exact failed timestamp is checked separately for its zero-cost
search denial. Tenant/user filters apply to every row contributing to either
result. Expected readout is `DeltaFrom195=0` with one zero-cost search denial
at the boundary. If the boundary row is absent or there are coincident rows,
verify the reservation timestamp (the admission clock and HTTP completion can
differ) before interpreting a discrepancy. Simultaneous rows at the supplied
timestamp cannot be ordered by this diagnostic.

In catalog V2 the ledger stores only SEARCH and OVERVIEW. Admitted rows charge
10 and 1 respectively, including an empty result or some failures after
admission. Denied and pre-admission invalid attempts charge zero. If 195
reconciles, it must have the form `10 × charged searches + charged overviews`.
The balance allows at most 19 charged searches and requires at least five
charged overviews. If exactly three searches were charged, 165 overview charges
are needed, including the one verified successful overview. The verified
overview accounts for one unit. Three *reported* searches do not establish
30 charged units, so attribution remains open for the other 194.
The 17:45–17:57 UTC production worker sample below contained 19 successful
search executions. That is numerically compatible with 190 search units and
five overview units. The worker sample carries no tenant/user attribution and
covers only part of the day, so it cannot establish that breakdown.

The ledger's unique invocation key prevents a second reservation for the same
invocation. A fresh client submission can receive a new invocation. The ledger
does not preserve prompt text or establish whether distinct invocations were
manual actions, automated client fanout, or retries. The diagnostic matches
route invocations on the full reservation ownership tuple, joins closed audit
outcomes, and counts committed handoff markers. Persistent handoff also requires
its recorded use. A read audit alone does not establish client receipt. An
unmatched invocation can indicate a legacy writer, missing evidence or visibility
limits. It is not proof of a particular client or predecessor route. Historical
accounting and the confined predecessor/external routes share the reservation
table. OAuth token, consent and metadata operations are not charged Case reads.

Compare the total distinct registrations with the **distinct charged**
registrations. Multiple registrations may create reservations for this same
user without resetting the user limit. Given the reported equality of tenant,
user and the failed request's integration at the same SQL quota snapshot,
all 195 positive units would be in the intersection of that user and
integration. Another registration could still have zero-cost attempts. This
equality alone does not identify the client or proof namespace. The live scoped
result is needed to establish the actual operation counts and attribution.

Offline validation used SQL Server 2022 Developer with the six table definitions
extracted from the reviewed source. The disposable fixture omitted unrelated
foreign key dependencies and applied the documented tenant context predicate to
all six tables. It reconciled 19 fixture searches and five fixture overviews
to 195 through both report breakdowns, preserved a separate zero-cost boundary
denial, and counted a second registration with zero charges only. It also
exercised exact timestamp boundaries, all three namespace joins, unmatched
invocations, read/handoff/terminal distinctions, a different user, an empty
window, the wrong tenant, missing SELECT and disabled RLS. The SQL batch passed
SQL Server 160 grammar and read-only statement checks. All workload and
integration-share cells were recomputed and checked against the table.
The available production SQL login returned 18456, state 235. No production
reservation rows were read by this investigation.

## Enforcement today

| Layer | Responsibility and evidence |
| --- | --- |
| HTTP ingress | `McpBodyFilter` and `McpGate` each allow five active requests per JVM, including applicable non-tool traffic. Saturation returns HTTP 429 with a one-second hint. They bound request bodies at 8 KiB and enforce the transport envelope and original 10-second admission deadline. |
| Tool and resource authority | `McpSearchHandler`, `McpOverviewHandler` and `AiCaseDataAccess` validate arguments and scope. The retained Case reader also has a five-operation JVM semaphore. Verified access creates a server invocation and correlation ID. The request can claim only one dispatch. Tool admission failures return an MCP error under HTTP 200, including `THROTTLED` for SQL 59105. |
| SQL route | `AiPersistentRememberedDataAdmitV1` is the observed production route. `AiDataAdmitV1` and `AiExternalDataAdmitV2` cover predecessor and V2 external proofs. Inspect all live variants and compatibility wrappers during catalog migration. Historical `AiReserveQuotaV1` is a separate legacy entry point, denied to the confined Case runtime. Every enabled path must consume the same policy and tenant ledger. |
| Policy and lock ownership | Live loaders bind the trusted actor, tenant, client, integration, grant, session and operation. The persistent loader takes a transaction-owned shared capability lock and exclusive `AiTenantV1:<tenant>` lock, each with a three-second acquisition bound. Admit reads and inserts a reservation under this authority, then commits before the Case read. Read and final handoff independently recheck authority. More requests in flight for one tenant do not make this serialized work parallel. |
| Ledger | `dbo.AiQuotaReservation` is tenant-owned and RLS protected, with a unique invocation and tenant-qualified owner FK. The tenant/time covering index includes user, integration, cost, admission state, lease expiry and release. Grants and sessions are provenance. Reauthorizing, rotating credentials or changing the integration cannot reset a user's or tenant's window. The immutability trigger allows permanent release of the live lease and protects admission history. |
| Read and disclosure | The quota reservation precedes the Case query. Search normalizes a literal substring, then uses `LOWER(Name) LIKE '%…%'` and tenant/soft-delete filters. Page size 10, pages 0–9, and an 11-row probe bound output and pagination, while work can still grow with the tenant Case population. Overview uses the tenant and Case ID. Separate committed audit and final handoff are required before any response. Handoff or cleanup releases the lease. A crash leaves at most a 15-second lease. Release does not refund the charge. |

The deployed numeric thresholds and charge weights are SQL constants. They are
applied separately by tenant, user within tenant and integration registration
within tenant, with **the same limits for each tenant**. The existing product
controls and tenant policy govern enablement and authorization. They hold no
quota values. No current runtime environment setting changes these numbers.
The cost is also pinned in ledger constraints, proof/handoff checks and the
Java operation model. A price change requires more than changing the admit
procedure. Sources include
[persistent runtime](../build/sql-confinement/until-revoked-v1-runtime.sql),
[external modules](../build/sql-confinement/external-v2-modules.sql),
[predecessor modules](sql/ai-integration/phase3b7-confinement.sql),
[ledger DDL](sql/ai-integration/phase3b1.sql), and
[architecture quota contract](architecture/ai-integration-and-mcp.md).

The normal Case SQL pool is bounded at ten leases per JVM, with zero minimum
idle, three-second acquisition and JDBC login limits, and a five-second socket
bound. The Case RPC opens, initializes, executes and drains each lease before
closing it. Authorization, read, handoff and failure-audit/cleanup are distinct
RPCs. Budget each RPC and its pool occupancy inside the original request deadline.
The external route uses its own confined sources. Scheduled attestation shares
the relevant Case connection resources and the database with foreground work.
Measure overlap explicitly. Search has 32 KiB structured and 64 KiB transport
limits. Overview has 8 KiB and 32 KiB limits. Several representations can be
resident at once, so these limits do not measure total heap or SQL memory.

## Qualification matrix

| Budget | Scope order | Current | Proposed test ceiling |
| --- | --- | --- | --- |
| Trailing 24-hour units | Tenant / user / integration | 1,000 / 200 / 500 | 20,000 / 2,000 / 10,000 |
| Trailing 60-second attempts | Tenant / user / integration | 60 / 10 / 20 | 300 / 60 / 150 |
| Concurrent admission leases | Tenant / user / integration | 5 / 1 / 2 | 20 / 3 / 10 |
| Search / overview work charge | Per dispatched operation | 10 / 1 | Test 10 / 1, 3 / 1 and 2 / 1 |

For qualification, assume all 20 employees are MCP users, three integrations
share traffic, and one integration can carry 70% of calls. Repeat tests with
all load on one integration. Counts below exclude errors, retries and discovery.

| Workday scenario | Searches + overviews per employee | Tenant units at search cost 10 / 3 / 2 | Busiest integration at 70%, cost 10 / 3 / 2 |
| --- | --- | --- | --- |
| Regular | 8 + 20 | 2,000 / 880 / 720 | 1,400 / 616 / 504 |
| Busy | 20 + 40 | 4,800 / 2,000 / 1,600 | 3,360 / 1,400 / 1,120 |
| Add 25% headroom to busy | 25 + 50 | 6,000 / 2,500 / 2,000 | 4,200 / 1,750 / 1,400 |

The current tenant and integration ceilings can reject a normal model day even
though a regular employee uses only 100 units. A busy employee uses 240 units
today. At search cost 3, the busy tenant model plus 25% consumes 2,500 work units
and up to 6,000 result positions, including repeats. Usage assumptions need
validation with approved aggregate counts and no user or Case identifiers.
Use 2,500 tenant, 125 per user and 1,750 for the busiest integration as the
first **workload demand points**, with an all-on-one-integration repeat at
2,500. These are loads to sustain during tests. The requested 20,000 / 2,000 /
10,000 envelope is a separate stress point, and the user figure is 16 times
this modeled busy-user demand with headroom. Select the smallest qualified envelope
with measured headroom rather than carrying all upper test points into a pilot.

A coordinated minute of three searches and five overviews each yields 160
tenant calls and 112 on the 70%-share integration. All users on one integration
would offer 160 against its proposed 150/minute. At the proposed maximum of
300/minute (5 requests/sec), a five-slot worker requires mean admitted slot
occupancy below one second even without headroom. A 70% occupancy target would
require below 700 ms at the same rate. A synchronized burst will still saturate
five slots even at a low minute average. Test the burst and time-spread mixes
separately. Qualify 20/3/10 at SQL independently. Keep the current HTTP and
JVM caps during the first quota-policy experiment. Any increase to those caps
requires separate end-to-end capacity evidence and review.

## Proposed accounting

- Use one SQL-owned, versioned quota policy. Start with a reviewed default and
  operator-approved tenant profile assignment within attested hard ceilings.
  Keep it outside tenant enablement, scope and publication controls. Validate
  all thresholds and operation prices in the database and audit activation
  atomically with policy ID, revision and scope using the approved control-plane
  audit path. Production runtime identities get no table writes or policy-admin
  capability. Missing, invalid or unreadable policy fails closed. Resolve the
  policy under the same tenant serialization boundary on each admission.
- Separate resource protection from disclosure. Keep rolling work units and
  request/lease guards. Reserve a second, independent maximum-disclosure budget
  of 10 positions per search and one per overview before reading. Count repeated
  identifiers, pages and changed terms. Set the initial disclosure ceilings from
  legitimate returned-position demand and an explicitly reviewed exposure cap.
  With 20,000 work units alone, prices of 3 and 2 would permit up to 66,660 and
  100,000 returned search positions per tenant per day. A lower price alone
  would materially enlarge the extraction budget without improving SQL work.
  Consider a separate heavy-operation budget for search, or weighted concurrency,
  if CPU, reads or tenant lock time justify it. New expensive tools require
  their own charge and disclosure contract before being enabled.
- Pre-admission failures such as invalid input, missing scope and quota denial
  have zero daily work and disclosure cost. Keep independent, bounded accounting
  for authenticated attempt and invalid/denied traffic, plus the existing audits.
  Reserve regular attempt capacity for admitted valid work so a retry storm
  cannot indefinitely displace it. Establish separate abuse limits and aggregate
  saturation signals for retries. Transport rejects and unauthenticated traffic
  remain under bounded ingress protection. Keep denial auditing as required.
- Once admitted, charge planned work on empty matches, unavailable Cases,
  cancellation and dependency failure. Keep worst-case disclosure reservations
  through the window in the first release. No refunds for unknown outcomes.
  A later unused-position reconciliation would need proof of no handoff and
  crash/rollback tests plus independent resource and rate budgets. Never price
  Case existence differently in an externally observable response.
- Return bounded retry guidance by denial class where doing so cannot expose
  another tenant's activity or protected data. Never return another actor's
  limits or counters. Audit and alert on sustained denial, deep repeated pages,
  broad low-selectivity search patterns and skewed registration usage, using
  aggregate signals and closed categories. Keep no-browse/no-export, literal
  matching, no batching, existing projection, deadline, authorization and audit
  checks unchanged.

The current one-statement aggregate enumerates the whole indexed tenant/day range
for nine checks, including rules for the shorter windows. At 300/minute, sustained
attempts alone could reach 432,000/day per tenant. Denials at and beyond the
threshold can add rows too. Qualify separate bounded minute and active-lease
reads and an exact paid-cost 24-hour path or transactionally maintained rollups
with exact boundary accounting. Compare covering/filtered indexes with measured
update, RLS, audit and transaction-log costs. Preserve the immutable ledger and
authority; derived counters are rebuildable, and any inconsistency fails closed.
Treat fuzzy matching, full-text search, data retention and lock-granularity
changes as separate designs with security and behavior reviews.

## Measurements and qualification gates

The bounded production log sample covers 17:45–17:57 UTC on 2026-12-17,
deduplicated by operation and server correlation. It contains timing for
one worker and one short interval. These are JDBC stage times in milliseconds.

| Persistent-path operation | Samples | Acquire median / max | Execute median / max | Approx. acquired lease duration median / max |
| --- | ---: | ---: | ---: | ---: |
| Authenticate, success | 50 | 432 / 785 | 49 / 291 | 51 / 291 |
| Search, success | 19 | 430 / 848 | 90 / 1,275 | 90 / 1,277 |
| Search, quota rejection | 16 | 401 / 501 | 73.5 / 759 | 73.5 / 759 |
| Overview, Case unavailable | 4 | 398.5 / 751 | 542 / 901 | 545.5 / 906 |
| Handoff, success | 19 | 423 / 1,315 | 59 / 964 | 59 / 965 |

Approximate hold time sums setup, execution, drain and close intervals.
Acquisition includes the full connection acquisition stage and does not
identify which portion was pool queuing, physical connection work or other
latency. Execution includes SQL and JDBC response work, not CPU alone.
Per-stage medians cannot be added to obtain a request percentile. There are
no successful overview samples in this window, so it cannot justify a
search-to-overview work-price ratio. The measured acquisition and tail durations
make a five-slot worker at 300 attempts/minute a qualification question even
before SQL accounting cost is considered.

The [native microbenchmark](../build/sql-confinement/mcp-quota-aggregate-benchmark.sql)
ran the current nine-predicate accounting aggregate on SQL Server 2022
Developer 16.0.4305.5, with 2 CPUs and a 4 GiB container cap. It used the same
tenant/time index shape, a same-sized second tenant and 25% denied rows. Each
size includes 101 executions. Synthetic numbers characterize the aggregate.

| Target tenant rows within 24h | Mean CPU ms | Mean elapsed ms | Logical reads | Max grant / used KiB | Cached plan access |
| ---: | ---: | ---: | ---: | ---: | --- |
| 1,000 | 0.709 | 0.709 | 13 | 0 / 0 | Index Seek |
| 10,000 | 7.051 | 7.052 | 85 | 0 / 0 | Index Seek |
| 50,000 | 35.414 | 35.419 | 411 | 0 / 0 | Index Seek |
| 100,000 | 71.580 | 71.582 | 817 | 0 / 0 | Index Seek |

The seek reads the selected tenant/day range and therefore does more work as
that range grows. At 100k rows and 5 attempts/sec, the microbenchmark mean
would imply approximately 358 ms of serialized aggregate work per second
before authorization, Case work, audits or ordinary workload. This is an
illustrative product of rate and service time, with no Azure capacity
equivalence. Zero execution memory grant describes this aggregate alone.
The fixture omits RLS, authorization, Case search and overview projections,
reservation writes, competing sessions, and ordinary traffic. It cannot
certify search prices, lease counts or an accepted Azure workload.

To reproduce, use a task-owned SQL Server 2022 Developer container with no
network or published port and a disposable password in `MSSQL_SA_PASSWORD`.
Run the following with the container name in `$container`. Remove the
container after collecting the aggregate table. Expected null-elimination
warnings come from the current `COUNT(CASE ...)` expressions.

```powershell
Get-Content -Raw ./build/sql-confinement/mcp-quota-aggregate-benchmark.sql |
    docker exec -i $container /bin/sh -c 'export SQLCMDPASSWORD="$MSSQL_SA_PASSWORD"; exec /opt/mssql-tools18/bin/sqlcmd -S tcp:127.0.0.1,1433 -U sa -d tempdb -C -b -W -s "|"'
if ($LASTEXITCODE -ne 0) { throw 'Quota aggregate benchmark failed.' }
```

1. Use the repository's disposable native SQL Case fixture and local HTTP entry
   point at the exact deployed application/V2 definitions. Test old behavior
   first, then limits alone, separate counters, each price, and finally approved
   concurrency variants. Re-run on an approved nonproduction target with
   production-shaped resource limits before selecting numbers. Remove test
   infrastructure after collecting aggregate evidence.
2. Use at least two synthetic tenants and three registration profiles, 20
   actors in the target tenant, representative median and upper tenant Case
   volumes, plus 10k/50k/100k/432k daily ledger entries. Include rare, common and
   empty terms, page 0 and page 9, multi-tool fanout from clients as individual
   requests, successful and absent overview IDs, cold and warm pools, duplicates
   and concurrent retries. Sweep 1/2/3/5/10/20 concurrent requests and 60/150/300
   attempts per minute, with an overload plateau. Run 30-minute steady plateaus
   three times plus a workday soak and an exact 24-hour boundary test with aged
   rows. Preserve a representative ordinary Web/API workload during at least
   two full scheduled verifier passes at nominal and peak load.
3. Capture sanitized worker admission rejection counts, per-stage p50/p95/p99,
   pool acquisition and hold time, active/pending leases, JVM heap/GC and
   response bytes. Pair with actual plans, rows read and returned, per-statement
   CPU, reads, memory grants/use, spills, latches, transaction-log cost and wait
   classes. Report ordinary login and Case outcomes, and verifier durations.
   Inspect admission, normalization, Case query, audit, handoff and cleanup
   individually. Preserve only safe aggregate evidence and synthetic plans.
4. Require correct exact windows, race-safe atomic reservations and audited
   handoff across all routes and replicas. Exercise connection reuse,
   credential rotation, reauthorization, cross-tenant denial, concurrent
   same-user calls, extended deny bursts, restart/lease expiry, failed audit and
   SQL timeouts, rollback during an in-flight call, corrupted policy and
   predecessor/new revision coexistence. Require no over-budget disclosure,
   fail-open, duplicate reserve or lost audit. Test normal latency against the
   existing ordinary service SLOs, reject any new ordinary deadline failures or
   failed verifier pass, and investigate systematic p95 regressions of 10% or
   more against matched controls before promotion. Treat these as test gates.
5. Estimate admitted throughput only from a stable mix meeting those gates.
   Protect normal interactive p99 demand plus agreed headroom, then cap the
   result by the verified capacity after reserving ordinary-traffic headroom
   and by the approved disclosure allowance. Require headroom in both resource
   metrics and connection duration for each scope. Compare measured marginal
   search and overview CPU, logical reads and lease occupancy at representative
   and upper-tail Case sizes. Prefer 3 for the first trial with an independent
   disclosure budget. Qualify 2 only if the measured work and abuse cases fit.
   Values in the qualification matrix are upper test points. Final production
   limits require the overlapping-load results and a disclosure decision.

## Migration and rollback design

1. Baseline the exact V2 catalog, accepted artifact and receipts, existing
   controls and tenant-policy digest, ledger windows, grants and ordinary
   health. Freeze relevant publishing for the change window. Prepare signed,
   versioned forward and reverse packets, expected module digests and verified
   API rollback artifact. Rehearse both directions with old V2 receipts and
   previous API using disposable SQL.
2. Under separate production authorization and the existing audited OFF gates,
   add the policy and accounting compatibility seam with V2-equivalent limits
   and attest the entire restricted procedure graph and constraints. Preserve
   all existing reservations, RLS, grants, user/tenant state and audit history.
   Pin compiled verifiers and installation receipts to the new reviewed version.
   Grant only the exact new procedure capabilities if required. No Web release
   is expected for a SQL/API-only change. Verify the previous JAR with the
   compatible catalog before relying on mixed-version rollback.
3. Stage policy weights only after proving cross-version accounting. Keep the
   immutable legacy charge column and its 10/1 checks for compatibility in the
   first migration. Store versioned work charge separately and derive the
   independent exposure charge from admitted operation. Backfill or derive old
   work conservatively, without creating a fresh 24-hour allowance. Avoid
   setting smaller weights in historical rows. Carry prior attempts and live
   leases forward. Enable the individually approved pilot profile only after
   readback, artifact attestation, protected recovery evidence and review of
   baseline-equivalent capacity. Verify synthetic and ordinary workload before
   widening.
4. For immediate containment, return the pilot assignment to its previous
   version using the audited operator path with a concurrency/version guard.
   No refund and no resetting windows. If policy or catalog integrity is
   uncertain, independently establish application and SQL OFF using the
   audited containment logic. Preserve additive records and diagnostics.
   Restore the exact previous tested module set and API only under separately
   authorized, OFF-gated rollback. Independently verify catalog, permissions,
   original JAR, controls and policy digest, leases, and consistent carryover
   accounting. Unknown outcomes require independent readback before any retry.
   Reactivation is separately approved after verification. A database restore
   that discards intervening production activity is outside this rollback.
