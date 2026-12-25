# Target and delivery order

~~~mermaid
flowchart LR
  UI[Shared JavaFX UI] --> P[Service ports]
  P --> H[Shared desktop HTTPS client]
  H --> A[Authenticated server handlers]
  A --> S[Request principal and authorization]
  S --> D[Services and transaction owners]
  D --> B[(SQL with RLS and audit)]
  A --> N[Scoped live negotiation]
  D --> E[Post-commit invalidation]
  E --> N
  N --> UI
~~~

Keep SceneManager, controllers, local rendering and core DTOs. Replace concrete DAO construction with explicit port delegation. Put shared HTTP transport in shale-desktop for Windows and macOS. Use a signed, allowlisted production origin without secrets. Prevent release overrides to untrusted hosts, cross-origin redirects and token logging. Separate ShaleDev origin, signing channel, storage and tenant fixtures. Never retry writes blindly. Use deadlines, cancellation, correlation IDs, stable errors and explicit idempotency or RowVer conflicts.

Authenticate employees once on the server. Derive actor, tenant, roles and session from verified server authority on every request. Reject conflicting identifiers, recheck membership, case scope and sensitive operations. Keep personal access credentials short-lived and remembered credentials installation-bound in protected storage with rotation and revocation. No SQL fallback or generic SQL proxy. Restrict SQL network access to service hosts. Validate fresh context on every borrowed connection, quarantine failures and test tenant switching. Evaluate distinct managed identities for auth and runtime after proving driver token renewal, pool recycling and equivalent grants.

Keep PHI read/view and export audit at authoritative service boundaries. Record meaningful changes on the business connection before commit, roll back on audit failure, preserve actor, tenant, entity, parent and case, allowlist metadata and exclude payloads, SQL, credentials and RowVer. No audit for purely local layout changes. Extend existing audit schema only through a separately reviewed gap. Publish minimal invalidations after commit and refetch through the API.

## Reviewable PR sequence

**First implementation task — P0.** Add a local fail-closed package verifier under build/scripts and call it from Windows and Mac staging and final release verification before signing/promotion as applicable. Use synthetic fixtures only. Reject desktop application.properties, database settings and credential-bearing URI/query content even inside nested JARs. Allow only enumerated nonsecret settings. Bound archive recursion and sizes, fail on unreadable content and emit only rule IDs and counts. Test clean, dirty, duplicate, escaped, malformed and nested inputs plus output redaction. Do not rebuild historical packages with real inputs. This gate is expected to block current releases. Incident response starts independently.

Each row is a review boundary. Split large feature rows by aggregate using the same acceptance gate. Unless specified, no DDL. Develop behind isolated configuration only. Before cutover roll back by withdrawing the candidate in isolation. After cutover retain compatible server contracts or close the affected workflow, never restore direct SQL.

| PR / dependency / size | Files, DB and server | Desktop and acceptance | Deployment, compatibility and fallback |
|---|---|---|---|
| P0 urgent / none / M | build/scripts and fixture tests. No server changes. | Both package families and updater pass negative tests above. | Local release hosts first. Failure holds promotion. |
| P1 containment / operator inventory / M | docs/sql/auth, deployment runbooks, separate grants and replacement pool bindings. | Inventory old installations, simulate denied access and saved-work recovery. | Stage old API compatibility and rotate urgently per operator plan. Fail closed if replacement fails. |
| [P2 permanent proof](p2-desktop.md) / isolated fixture / M | DesktopSessionController, ServerAuthSessionService, ApiReadController. Reuse POST /api/auth/desktop-session without instance where permitted and GET /api/notifications/unread-count. Verify principal and response shape. | DesktopConfig, session client, NotificationPollingService. Standalone API-only launch path, sign in, show own count, revoke and reject next read. No pools, SQL network or fallback. | Dev only, disposable certified DB. Test both OS, wrong tenant, 401, timeout and no secret logs. Remove proof switch on failure. |
| [P3 identity and workspace](p3-workspace.md) / P2 / L | Auth, application-instances, sessions, admin and live negotiation. Reuse remember store and request providers. | SceneRouter, DesktopUiAuthService, runtime bridge, heartbeat and live bus. Replace staged double login, bind enrolled instance, test replay, resume, disconnect, logout, revoked refresh and group isolation. | Additive server first. Keep previous API contract during rehearsal. Disable pilot on failure. |
| P4 reads / P3 / L | Extend ApiReadController and v2 projections for directory, case, universal search, reports and documents. | Replace DAO reads via ports. Compare paging, filters, deleted rows, XLSX/PDF content and PHI audit. | Shadow compare on synthetic data only. Withhold mismatched views. |
| P5 mutations / P4 / XL | Case, intake, contacts, organizations, Parties, team, dates and links services. Reuse #2037 schema on restore. | Replace aggregate commands one domain per PR. Test duplicate merges, role scope, RowVer, trigger results, audit failure rollback and history. | Server first, no mixed legacy writers. Restore fixture on divergence. |
| P6 work queues / P3–5 / L | Task, calendar, notification and material request APIs. Retain inventory client. Move due scans to one server owner. | Replace workers and edits. Verify receipts, request links, concurrency, time zones, deduplication and cancellation. | Stop old generators before enabling new. Pause jobs and reconcile on failure. |
| P7 privileged paths / P3 / L | User lifecycle, roles, settings, audit viewer, preferences and release state. Preserve isolated control plane. | Migrate admin panes and update policy. Test self/admin denials, read audit, acknowledgement, offline update and revocation. | Deploy scoped endpoints before UI. Disable failed privileged operations. |
| P8 removal / P4–7 / L | Maven dependencies, shale-ui models, desktop launch, packaging and network policy. Move DAO-owned data types into core. | Remove SQL driver, pools, data module and shared secrets from client. Scan installers, updates, backups and reports. Clean and upgrade tests on both platforms with DB blocked. | Signed private canaries only. Withdraw failed builds. Never ship a fallback key. |
| P9 conversion / P1, P8, reviewed #2043 / XL | Participant scripts, directory predicates and runbooks. Deploy certified API with least privilege. | Enforce matching clients. Require full rehearsal, cross-tenant denials, old-writer fence and recovery proof. | One coordinated outage. Follow operations.md recovery boundaries. |

**Release gate.** Require incident owner clearance, verified retirement of exposed authority, fresh evidence for all unresolved paths, protected endpoints in the deployed API, independent security acceptance, certified Parties database, signed and scanned clean/upgrade packages, working unconfigured launch, renewal, live updates and audit, and tested recovery. If those gates miss 1.1.140, defer the release. Unrelated UI polish, broad module rewrites and historical test modernization stay out. Managed identity is a follow-up hardening option.
