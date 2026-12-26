# Phase 1 · Desktop credential decision

[Current P4C policy and acceptance](p4c-role-acceptance.md) covers firm permissions and the outstanding staging checks.

[P4C case profiles and 1.1.140 deployment register](p4c.md) extends [P4B task management](p4b.md) updates the [P4A dashboard, lifecycle and screen tracker](p4a.md), which extends the [P3 workspace bootstrap and acceptance](p3-workspace.md), which supersedes the [P2 count-only startup](p2-desktop.md). The release assessment below describes the legacy workspace. The regenerated inventory covers both paths.

**Hold 1.1.140.** Employees currently receive software capable of talking directly to the database. The reported populated password fields in both published 1.1.139 update ZIPs must be treated as exposed. That does not establish misuse, current validity or the identity of any downloader. Removing the properties file alone breaks startup and leaves the database dependency intact. Signing proves provenance, not confidentiality.

Restrict distribution and investigate access now. Replace exposed authority without waiting for the feature migration, accepting an interruption if necessary. Build the new client incrementally in isolation, then retire all direct writers together before changing production data. [Operator plan](operations.md) · [Implementation sequence](roadmap.md)

Evidence baseline **gseshadow/Shale e3d8642f5528df5be089cd3da297c7a4553269ca**, remote codex/latest at fetch. #2037 head fc27e11c is an ancestor. #2043 head e68c70ef was reviewed separately. The older production stack, pending migrations, package observations and release number are incident inputs. No production state, credential validity, published binary contents or deployment was verified. Root POM still declares 1.1.139.

## Implementation and operator guides

[Release inspection and remaining native checks](p0-release-gate.md) · [P1 read-only diagnostics and containment sequence](p1-operator.md)

## Where authority lives today

~~~mermaid
flowchart LR
  ZIP[MSI / DMG / update ZIP] --> J[Desktop JAR resources]
  J --> C[DesktopConfig]
  C --> A[Auth pool]
  C --> R[Runtime pool]
  UI[JavaFX controllers and workers] --> D[DAOs and service adapters]
  D --> R
  A --> SQL[(SQL)]
  R --> SQL
  UI --> S[Desktop server session]
  S --> API[Session and material HTTP routes]
  API --> SQL
  UI --> L[Negotiate and live bus]
~~~

| Source or consumer | Finding and consequence |
|---|---|
| shale-desktop DesktopConfig.load, loadProperties, require, pushToSystemProperty | Loads desktop-production.properties then application.properties into one Properties object. Later duplicate wins, even blank. Nonblank resource precedes environment for desktop reads and writes JVM properties for bridged keys. NEGOTIATE_ENDPOINT_URL is mandatory before pool construction. LIVE_NEGOTIATE_ENDPOINT_URL is not its substitute. |
| DesktopApiOrigin.resolve | JVM SHALE_SERVER_API_BASE_URL then environment override. Unpackaged development can omit server or use explicit loopback HTTP. Otherwise validated HTTPS packaged origin from SHALE_PACKAGED_SERVER_API_BASE_URL. Tracked desktop-production.properties provides that origin alone. HTTPS syntax alone does not establish an approved destination. |
| shale-data Config.must/get | For each APP and RT family, SHALE_{APP,RT}_DB_URL / DB_USER / DB_PASSWORD precede JDBC_URL / USER / PASS aliases. Per key environment first, JVM only if absent, then first nonblank candidate. Desktop bridges short aliases. A resource can overwrite -D yet lose to environment at this layer. Check URL-embedded credentials too. |
| DataSources, AuthServiceImpl.login | Hikari auth pool at construction. Callable dbo.LookupAuthenticationCredentialV1 then local BCrypt verification. Review module EXECUTE and permission-cutover evidence separately from runtime DML. Runtime factory is lazy but DesktopConfig calls runtime() during startup. Both ordinary pools check ParticipantRelease on checkout. |
| SceneRouter, DesktopUiAuthService, DesktopUiRuntimeBridge | LoginController.onSignIn reaches SQL login then stages personal enrollment. Instance enrollment, heartbeat and end currently use an adapter backed by ApplicationInstanceDao. Passwordless restore exchanges rotating installation-bound material via DesktopSessionEnrollmentLifecycle and ProtectedRememberCredentialStore. Successful restore still leads to SQL-backed UI. Test resume, lease interruption, expiry, logout, revocation and no late reactivation. |
| DesktopRuntimeSessionProvider.requireConnection | DbSessionProvider bridge to data RuntimeSessionService.getConnection, setting ShaleClientId and PrincipalUserId via sys.sp_set_session_context. JdbcLease and session generation protect in-flight work. A copied SQL identity can bypass client checks. Do not confuse UI runtime interfaces with the data connection factory. |
| ShaleServerServiceConfiguration | Same Config/DataSources families for API authentication, app DB health and runtime services. RequestScopedDbSessionProvider uses request identity. GlobalControlPlaneDbSessionProvider uses runtime outside ordinary tenant requests. Include release jobs, session services, workers and integration hosts in dependency checks. Shared configuration names do not prove identical deployed principals. SHALE_AI_DATA_* is separate. Never fall back to APP/RT. |
| NegotiateClient.negotiateForTenant, LiveBus, DesktopUiRuntimeBridge | Client supplies tenantId and userId and publishes updates. Verify external negotiation authorization independently. Treat any function code or signed query as a secret. Check URL and exception logging, reconnects, tenant groups, policy channel and NotificationPollingService. A missed event must trigger an authorized refresh. |
| Build scripts and updater | Ignored shale-desktop/src/main/resources/application.properties can enter target/classes then shale-desktop-version.jar, runtime input, jpackage app image and MSI/DMG or update ZIP. Inspect build-shale-release.bat, build-shale-windows-msi.bat and build-shale-macos.sh plus signing and release staging. Updater copies staged trees and backs up install content excluding updater. Old JARs can survive in backups. Installed-version and automatic-update preference files do not supply the missing configuration. |

Git history added the resource at 86d92169, changed it at c1e3dfe7 and deleted it at 72ecbedb. Neither sampled revision nor the original local checkout yielded populated APP_PASS or RT_PASS under a literal single-line key check. This does not clear other encodings, aliases, branches, ignored build inputs or any release. No historical distribution range can safely be excluded without artifact receipts. No matching module target reports were available in the original checkout. Surefire/Failsafe XML system properties, captured console, crash dumps, CI caches and diagnostic bundles are potential secondary copies because desktop setup mutates JVM properties. No report disclosure is confirmed.

## Desktop coverage matrix

[Method inventory](inventory.csv) · [Caller edges](calls.csv) · [HTTP contracts](api.csv) · [Server classes](server.csv) · [DTO and service types](types.csv)

**290 distinct SQL-dependent entry signatures** across 481 caller-to-target pairs (499 pairs including the HTTP binding). 154 likely reads, 133 likely writes, one manual review, one login and one connection setup. The table groups by target class to avoid counting multi-feature methods twice. Shared means the identical signature also lies below an HTTP handler. It does not prove equivalent scope, fields, pagination, side effects or deployability.

| Entry family | SQL | Shared | Reuse and gaps to verify | Required controls |
|---|---:|---:|---|---|
| AuthService, RuntimeSessionService | 2 | 2 | POST /api/auth/desktop-session and /restore, login, refresh, me, logout. Remove SQL bootstrap and local connection setup. | Authenticate before tenant selection, bind instance and rotation atomically. Never expose connection setup as an endpoint. |
| ApplicationInstanceServicePort, ApplicationReleaseReadServicePort, UserReleaseStateServicePort | 8 | 6 | Instance enroll/heartbeat/end, release list and policy. Add per-user acknowledgement parity. | Own instance only, admin distribution separate, global public policy minimized, control-plane import restricted. |
| CaseDao, CaseServicePort, CaseSummaryDao | 129 | 12 | ApiReadController case create, assigned, details, status, assignment, core patches, updates and lookups. MinimizedCaseReadController v2 pages and overview. Missing full intake duplicate/merge, links, Parties, team, dates, confirmation, deletion, history, reports and document projections. | Case visibility, archive state, RowVer, atomic intake/party/team edits, same-connection audit. |
| ContactDao/ServicePort, OrganizationDao/ServicePort | 41 | 8 | Contact and organization searches, detail, create and v2 patch, contact validation. Extend structured profiles, overlays, types, soft deletion and restoration. | Tenant and global definition rules, validation, aggregate transactions. |
| TaskWorkflow, TaskDao and task policy | 28 | 18 | Authenticated editor, lifecycle, assignments, activity, notes and due policy. Case-profile entry pending. | Case/assignee rights, concurrent edits, notification atomicity. |
| Calendar event, type and feed DAOs | 10 | 0 | Need schedules, feeds, event CRUD and task overlays. | User visibility, date semantics and atomic assignment. |
| MaterialRequestDao and port | 29 | 0 | Inventory does not cover request CRUD, notes, status history, lookups or due/follow-up candidates. | Case authorization, transactional history, deduplicate jobs. |
| NotificationDao and port | 10 | 6 | Unread, page, count, high-water, activation target, read and dismiss. Move generation and due scans. | Current recipient only, idempotent acknowledgement. |
| UserDao and UserServicePort | 22 | 3 | User directory reads. Add lifecycle, password administration, tenant removal and firm roles. | Recheck elevated rights, revoke sessions, audit changes. |
| AuditLogDao and EntityActionAuditDao | 3 | 1 | Shared audit append is internal. Need authorized viewer queries. | No client-authored authoritative events, redact sensitive values. |
| Form configuration, preferences, board lanes, dictionary and SuggestionDao | 8 | 3 | Theme and task order use scoped contracts. Migrate remaining preferences, forms, words and suggestions. | Self versus administrator, atomic replacements. |

**59/290 (20.3%)** shared, 231 without traced identical handler dependency. No functional parity percentage is asserted. Separately, 16 MaterialItemServicePort signatures have a desktop HTTP binding via MaterialInventoryClient. Do not count the alternate SQL implementation as installed-client SQL. Test locations, custody, request links and history against MaterialInventoryController and MaterialLocationController. Session management clients also already use HTTP. The inventory is SQL-oriented and excludes purely HTTP and local actions from the denominator.

ReportsController and CaseExportService use case/summary reads for XLSX. CaseDocumentService builds models from CaseDao, CaseSummaryDao and ContactDao for local rendering. Preserve local formatting while authorizing and auditing export data centrally. Universal search must preserve entity visibility across domains. Notification polling, heartbeat and due candidate scans require background tests even with no open case. Keep live invalidations free of sensitive payloads.

## Method and limits

JDK 21, local Maven cache, Python 3.12, repository root, PowerShell 7. Use an isolated trusted dependency cache. No annotation processors or application startup.

~~~powershell
java -Xmx3g docs/credential-review/Trace.java > trace.tsv
python -c "import sys,runpy;sys.stdin=open('trace.tsv',encoding='utf8');runpy.run_path('docs/credential-review/inventory.py')"
~~~

Trace visits six production modules, resolves calls, constructors, references and direct interface implementations. inventory.py walks 69 main/start and FXML callback roots, conservatively includes nested callbacks, stops desktop dispatch through the verified HTTP material port and intersects with reverse JDBC paths. Entry counts deduplicate UI/desktop/updater to non-UI targets by signature, excluding constructors. An entry can be a port or DAO and multiple entries may implement one workflow. A route is one shortest witness among 101 distinct annotated HTTP mappings, including public, dev and privileged handlers. See handler signatures and source lines for request DTOs. Types is a name-based index, not a serialization schema.

Internal rows include 452 desktop-reachable JDBC methods, 66 reached only from API roots and 128 unresolved candidates. Unresolved does not establish dead code. Unreferenced helpers, reflection, factories, field initializers, inherited dispatch, external functions and dynamic SQL need additional review. Classpath uses cached jars rather than Maven mediation. Nine javac diagnostics in server MCP/OAuth sources (McpAiCaseData, McpTransportConfiguration, OAuthFailureDiagnostics, CimdRuntimeConnections, OAuthCodeBootstrapConfiguration) limit conclusions there. No desktop resolution errors in the final run. Do not interpret possible paths as observed runtime transactions. Intent uses method names, authorization and transaction columns are review requirements and M/L are relative estimates. Validate each against actual service checks before implementation. No production behavior, database object or audit schema changed.
