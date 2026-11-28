# Production MCP package — 2026-11-19

Prepared locally; no production SQL installation, provisioning, Azure setting change, deployment,
restart or activation occurred. The packet is for review and defaults to refusing SQL installation.

Private packet: `work/production-mcp-package-0aadf729f0724679833a2dbddb830a8f/`.
It includes a detailed README, manifest, whole-file SHA256 inventory, source patch/snapshots,
seven missing-only SQL extension installers, conditional bridge paths, twelve new-identity proposals,
read-only checks, OFF-only configuration proposals, server JAR and separate production frontend ZIP.
Existing V2, binding, original identities and historical acceptance reports remain unchanged.

Server version: 1.0.138. SHA256:
`9598A24657E48A383890B3E551F22D189C24EFF2947F72C61A2BD15E2D90C43E`.
Frontend ZIP SHA256:
`8E4F4AD719A8A8C5E84D6FD45CCE0E8D8CFCEB38F06FCF914C2D50C2CF23C832`.

Frontend API: `https://api.myshale.com`. Proposed browser hosting remains the documented existing
`https://app.myshale.com` / Shale-web-beta. The normal frontend deadline remains eight seconds.
The JAR contains the tested lifecycle-only verification-budget change and no embedded acceptance
browser. Production MCP request, proof, scope, audit, quota and handoff contracts are unchanged.
The two tools remain search_cases/get_case_overview, with multiple users and tenants through existing
approval/consent boundaries. No Brian/tenant allowlist or cross-tenant authority is introduced.

## Validation

- Seven offline package tests PASS, including wrong-target/binding/control refusal, preserving original
  users, disjoint bridge paths, byte-preserved SQL/source provenance and rejecting acceptance artifacts.
- Existing OAuthConsent frontend tests: 24 PASS; production typecheck/Vite build PASS.
- Normal server package: PASS; build skipped tests only after the earlier focused/affected lifecycle
  checks (34/259 PASS). The selector for new packaging paths requested the critical suite; fresh
  `mvn -o -B test`: 283 tests, zero failures/errors/skips.
- 55 packet file hashes validated; copied SQL bytes match repository originals. All twelve SQL
  entrypoints expanded and passed the existing offline quote/batch parser without a SQL connection.
- Frontend ZIP exactly matches emitted assets, contains the production API origin and zero acceptance
  endpoint references. Whole-file integrity validation and `git diff --check` PASS.
- Exact commands/results and test-impact scope are recorded in the private validation JSON. The
  source patch remains uncommitted and needs review; local tests do not establish native deployment.

Related pre-edit test review covered the existing deployment-binding packet tests, acceptance
packaging tests and OAuthConsent tests. The new tests protect this authoring/packaging boundary;
no existing acceptance test expectation or SQL module/receipt/hash was weakened to obtain a pass.

## Remaining approvals and inputs

Run the exact packet's read-only preflight in a fresh authorized owner session to resolve the registry
bridge state and current destination drift. Do not run both bridge paths or replay installed stages.
Production SQL changes and independent identity provisioning require separate explicit approval;
all approval bits remain zero and secret placeholders NULL. No live executor is included.

Before deployment: reconcile current effective OFF settings and ordinary compatibility, confirm the
browser route/CORS, arrange protected secret references and retain the actual current rollback server
and static artifacts/hashes. The existing main workflow rebuilds/publishes; it does not automatically
upload this exact local frontend ZIP. Do not trigger it or silently substitute its artifact.

Dormant deployment, readiness verification and eventual activation are separately approved phases.
No production fault injection, database reset/seed, receipt repair, broad permissions or destructive
SQL rollback belongs here. Retain committed additive schema/history on failure and keep controls OFF.
Packaging itself reads no business data or secrets and introduces no PHI/entity-action audit event.
The reviewed original SQL owners retain future transaction-owned audit behavior.

## Approved schema and identity completion — 2026-11-19

Operator-approved production schema phase completed all eight stages and read-only catalog postchecks:
`SCHEMA_INSTALLED_CONTROLS_OFF`. All original predecessor receipts and the original three identity
fingerprints were preserved. This supersedes the earlier missing-extension inventory at this scope.
Private evidence: `work/production-mcp-schema-16c126bf1d694afaa58ba2efd361f719/report.json`.

The separately approved identity phase completed `IDENTITIES_PROVISIONED_CONTROLS_OFF`: twelve new
contained capability users, twelve successful native login/SID/neutral-context/exact-role-token checks,
complete owner catalog postchecks and unchanged original metadata. SQL controls remain OFF. The
new passwords were generated privately, SQL-parameter-bound, and durably stored/roundtrip-verified
under Windows DPAPI CurrentUser before the atomic provisioning transaction. Owner credentials were
memory-only. The encrypted recovery file's hash was verified after completion; no secret values are
recorded in this documentation or reports. Private evidence:
`work/production-mcp-identities-3612d17733aa4081a4d9eb5917f66a7c/report.json`.

This is not app configuration, deployment, frontend publication, readiness serving or MCP activation.
No production Case/User business records have been read by these operator phases. Database security
provisioning is recorded in private operator evidence; it does not fabricate a tenant/domain audit
actor. Future consent and sensitive Case reads retain their established transaction-owned audits.
Platform SQL auditing configuration has not been asserted by these provisioning results.

Read-only rollout preparation captured both existing deployment-root JARs as verified Windows-encrypted
rollback copies. Remote checksums agreed with downloaded bytes and remained stable during capture;
protected copies were decrypted only in memory for hash/metadata checks. Production files were unchanged.
Current deployed-root JAR SHA256:
`F1146785DA3C8D38D2E7E83B4270773BF2377191BF9AF3C979BF53F12E1795C8`.
The existing startup configuration references that filename and the platform reports Java 21.
Private backup evidence: `work/production-mcp-rollback-ac5ffa6152a64cc590db258480bfba37/report.json`.

Class-hash comparison of the deployed-root and candidate server/core/data packages found no changed
ordinary server-controller or shared-core business classes outside the AI namespaces. Eight shared
configuration/audit class changes remain in the review inventory; their source history covers AI
configuration/acceptance budgets, the new lifecycle budget and AI approval audit vocabulary. This is
supporting release evidence, not a substitute for dormant ordinary smoke or actual runtime attestation.
The saved production catalog also includes CaseTeamRoleDefinitions and CaseTeamMemberRoles.

Specific input still required before enabled composition: how to supply the original three service
passwords (case runtime, catalog verifier and OAuth bootstrap). Their App Setting names/aliases are
absent; a boolean-only startup projection found no AI datasource/bootstrap command override. No
password values were retrieved to make those presence checks. The operator has been asked to choose
private entry of existing passwords or preparation of a separately approved three-password rotation.
Do not guess, use the owner as a fallback, reset passwords without its explicit gate, or recreate users.
The new twelve-account encrypted bundle must not be confused with those original three credentials.

## Three original service-password recovery preparation

The private existing-password attempt returned SQL 18456 before any of the three identities verified;
no password was changed and no credential store was created. The operator then requested preparation
of a controlled recovery for only these three contained users. ProductionOriginalPasswordRecovery.ps1
and its focused offline tests add this separate boundary; no Java/request/SQL-module contract changes.
The private runner requires fresh owner catalog/OFF checks, previous SID/sole-role matches and exact
ROTATE_SHALE_MCP_PRODUCTION_ORIGINAL_PASSWORDS_OFF approval before CSPRNG generation or ALTER USER.
Encrypted replacements are flushed and verified before SQL. The three fixed password-only commands
share one guarded transaction; uncertain commit outcomes are journaled and never automatically retried.
Native login and full catalog/preservation checks follow. Owner, twelve new service users, ordinary
runtime and application-user passwords are excluded. No app configuration, restart or activation.

Audit compatibility: database security-principal DDL is outside tenant PHI/entity-action actor semantics.
No fabricated tenant audit or audit schema change is introduced. Secret-free operator evidence records
approval, protected-copy verification, SQL attempt/commit acknowledgement and checks; platform SQL
auditing configuration is not asserted. This documentation records preparation, not a successful reset.
Nine focused offline safeguards and seven existing encrypted-store checks passed; prompt interception
and a mocked complete runner passed with zero SQL connections. Actual native recovery remains gated.

## Operator-approved original-three recovery completed

The separately approved password-only recovery completed ORIGINAL_THREE_PASSWORDS_RECOVERED_CONTROLS_OFF.
All three new native logins matched their original SIDs, contained authentication and sole role. Full
catalog/OFF checks passed and original receipt/identity metadata remained unchanged. The encrypted
recovery file hash matches its reported, roundtrip-verified copy. Owner and application-user passwords,
new twelve identities and permissions were unchanged. No app configuration/deployment/activation.
Evidence: work/production-mcp-original-recovery-ac381a9711cb492b88445597a64d2d04/report.json.

All fifteen dedicated credentials are now available in protected local bundles; none is configured in
the app by this phase. A separate redacted 63-key partial-merge review maps eighteen dormant settings
and fifteen JDBC/username/password triplets; password entries are placeholders and no secret decryption
was needed. It is review material, not an executable configuration payload. Frontend rollback,
source/ordinary compatibility, protected settings executor and explicit deployment/configuration gates
remain prerequisites. Readiness and activation remain separately governed.

## Dormant settings-only phase prepared — November 20

The actual frontend metadata confirms the existing shale-web-beta host, app.myshale.com custom domain,
main linkage and default build last updated October 12. The newer complete browser bundle is therefore
not treated as an incidental MCP-only upload. Frontend code, routing and hosting remain unchanged;
full static rollback/source review remains required before its future publication. The server JAR is
also unchanged in this phase, so it needs no frontend rollback to reverse these settings alone.

The next private runner is settings-only: CONFIGURE_SHALE_MCP_PRODUCTION_DORMANT_OFF. It does not
upload/restart code, call SQL, issue tokens, enable MCP or read Case/User records. Applying App Settings
can briefly restart the ordinary API; the exact approval explicitly covers that interruption. It merges
63 canonical uppercase keys: fifteen dedicated credential triplets plus eighteen dormant values.
All AI controls and acceptance override remain false. Ordinary credentials/signing/session-cutover,
CORS and unrelated settings retain exact values. Secret retrieval and service-bundle decryption occur
only after approval; Azure token and payload values stay memory-only. Original settings are retained
only as a flushed/roundtrip-verified DPAPI rollback copy. JSON date-like setting values are preserved
as strings so the existing session cutover cannot change through serialization.

The fixed target, existing running/HTTPS Java21 app, safe startup-override projection and retained
production-root JAR hash are checked. Exact secret-safe readback, health/database HTTP200 and disabled
MCP/discovery HTTP404 are mandatory; current JAR bytes must remain unchanged. Failed or lost-ACK writes
are reconciled by reading current settings: restore only an exact phase result, leave an exact baseline
alone, and stop on any third state without overwriting external changes. This is best-effort drift
detection rather than an atomic portal-edit lock. No automatic rerun or deployment follows. Operator
journal/protected backup record platform changes; no tenant actor, PHI event or new audit schema is
fabricated for App Service administration. Existing consent/read transaction audit rules remain.

Fifteen focused offline checks passed, including exact approval before API access, encrypted rollback,
ordinary-setting preservation, malformed/duplicate credentials, active/alias/override refusal, failed
health recovery, lost ACK, prewrite drift and concurrent-change preservation. Full mocked runner passed
without Azure/SQL connections or actual credential decryption; real approval interception stopped before
any token/secret retrieval. Existing Java runtime/package tests are retained; no runtime code changed.
Fresh native settings application and authenticated ordinary smoke remain unexecuted until approved.

## Dormant settings applied and verified — November 20

The operator entered CONFIGURE_SHALE_MCP_PRODUCTION_DORMANT_OFF. The phase completed
DORMANT_CONFIGURATION_APPLIED_CONTROLS_OFF after one settings write. Secret-safe exact readback
verified the full merge, including unchanged ordinary settings. Ordinary API/database health returned
HTTP200; MCP and both discovery routes returned HTTP404; deployed-root JAR hash remained unchanged.
The DPAPI original-settings rollback copy passed roundtrip verification and its current ciphertext
hash matches the report. No restoration was needed. All fifteen dedicated credential consumers are
now configured while serving controls remain OFF. No SQL changes, server binary upload, frontend
publication, Case/User record read or activation occurred.

Private evidence: work/production-mcp-dormant-configuration-092ff270de4248619218a695475f4f04/report.json.
This closes configuration only. Deployment of the reviewed server, authenticated ordinary smoke,
new-server readiness, frontend consent publication and activation remain separate next phases.

## Server-only deployment phase prepared — November 20

Prepared DEPLOY_SHALE_MCP_PRODUCTION_SERVER_OFF for the sealed 1.0.138 JAR, SHA256
9598A24657E48A383890B3E551F22D189C24EFF2947F72C61A2BD15E2D90C43E. It uploads a unique
phase-named JAR, preserves the original root file and changes only its pathname within the existing
startup command, then restarts. Original encrypted rollback was rechecked; a phase-bound encrypted
startup snapshot precedes upload. Existing credentials, all OFF settings and ordinary arguments/CORS
remain unchanged. No SQL changes, frontend publication, plan/worker scaling or MCP activation.

A fresh, filename-bound startup/Started/disabled-marker projection, API/database health, OFF routes,
remote hashes and exact settings/startup readback are required. Explicit approval covers a brief API
interruption and guarded original-pointer rollback/restart; unknown concurrent drift prevents automatic
overwrite. This phase never uses acceptance app-stop cleanup. Authenticated ordinary login and full
MCP installation readiness remain separately unexecuted requirements after dormant deployment.

Source review found all nine current Java diff sections and the new installation-budget source hash
unchanged from the tested sealed packet. Existing ordinary/OFF-boot tests in its successful critical
log were confirmed. Eleven new offline deployment safeguards, full mocked transport/runner and actual
approval interception passed without production writes. Remote startup-log projection was validated
using only closed counts. Detailed private review and later outcome are under
work/production-mcp-server-deployment-2e10fc68bcf74bc28aa4e09a611debd1. Platform deployment evidence
introduces no tenant/domain audit actor or schema; consent/read transaction auditing remains unchanged.

## Server-only deployment completed — November 20

The operator entered DEPLOY_SHALE_MCP_PRODUCTION_SERVER_OFF. The phase completed
SERVER_DEPLOYED_HEALTHY_CONTROLS_OFF. Filename-bound launch/Started/disabled-readiness markers,
API/database health, OFF ingress/discovery, remote artifact hashes and unchanged settings/startup
postchecks passed. The startup-pointer DPAPI rollback copy hash matches its roundtrip-verified report.
The unique candidate JAR is selected; the original root JAR remains unchanged. No rollback was needed.
No App Setting writes, SQL changes, frontend publication, Case/User record reads or MCP activation.
Evidence: work/production-mcp-server-deployment-2e10fc68bcf74bc28aa4e09a611debd1/report.json.

Authenticated ordinary sign-in/session behavior has not been exercised by this operator phase. Confirm
normal Shale sign-in and an already authorized ordinary page before enabling installation readiness or
any serving feature. The October browser build is unchanged; future consent-page publication and its
rollback/source review remain separate. Do not replay the successful deployment or acceptance tests.

## Normal-use confirmation and read-only installation phase prepared — November 20

The operator reported normal sign-in and Shale use working after the dormant server deployment.
Supplemental confirmation is retained alongside that deployment report; its original automated
AuthenticatedOrdinarySmoke=NOT_RUN record is preserved with its exact historical scope.

Full live CIMD wiring requires enabled OAuth/MCP flags, so the next phase uses a standalone native
read-only adapter to the exact deployed verifier classes. It does not change production composition
or pretend that a full live readiness-only switch exists. The proposed gate is
VERIFY_SHALE_MCP_PRODUCTION_INSTALLATION_READ_ONLY. It privately uses the fifteen configured dedicated
identities plus the existing auth/runtime identities via child stdin, with fixed production SQL target
and validated TLS. No owner/password entry, new account, app change/restart, SQL mutation, OAuth/tool
invocation, Case/User record read or replay is included. Source adapter classes cannot replace deployed
classes. Existing complete V2/DCR_V3 identity/catalog verifiers and lifecycle deadlines remain unchanged.

Standalone local UTC verification is not certification of the live API process timezone/resident
readiness or HTTP discovery; those remain future gated startup checks. The app stays dormant. Only
closed phase/result labels and numeric SQL codes are retained. Metadata inspection creates no tenant
PHI/entity-action actor or new audit schema; native platform auditing is outside the local report.

Eleven input-only Java tests passed, including rejection of owner, duplicate/missing/wrong identity,
duplicate/empty secret and extra/malformed input before any SQL connection. Compilation and parent
stdin/filtered-output transport passed against the exact extracted JAR; the transport test's child was
input-only and Azure was mocked. Real approval interception passed before credential/native access.
Preparation itself did not execute production installation verification. Detailed review and eventual
result: work/production-mcp-installation-check-2472217ae9bd450db85b28ed73069dd3.

## Read-only URL guard correction — November 20

The first standalone production attempt stopped in private-configured-identity-read with
FIXED_PRODUCTION_DATABASE_REQUIRED, before starting Java or connecting to SQL. Its FAILED report is
preserved unchanged. Secret-free target projections confirmed both ordinary configured URLs use the
expected server and Shale database; their valid property whitespace was rejected by the local regex.
No production URL, credential, SQL, setting or server configuration was changed to correct this.

ProductionInstallationInput.ps1 now validates a single explicit database/databaseName property after
trimming property whitespace, requires the exact expected host/default-or1433 port, and refuses other,
missing, duplicate/ambiguous, braced or malformed targets. Ordinary aliases now match Config.must's
first-nonblank precedence. It never echoes connection values. The Java child still independently fixes
every connection to Shale on the approved server with validated TLS; no target guard was removed.

Four valid formats, twelve unsafe/ambiguous rejections, five alias cases and eleven existing Java
input-only cases passed (32 total); a complete parent stdin transport fixture using whitespace and
blank aliases passed with dummy credentials and an input-only child. Real configured ordinary targets
passed corrected boolean-only diagnostics without SQL access. Approval interception passed. The new
report distinguishes an unrun postcheck (null) and records whether the native process started.

New manual read-only phase: work/production-mcp-installation-check-83a3383cb4c1422198ac89ff8cb4a684.
Previous failed report: work/production-mcp-installation-check-2472217ae9bd450db85b28ed73069dd3/report.json.
No automatic native retry, repair or mutation occurred. Existing production/case-read audit ownership
is unchanged; this local input-parser correction introduces no tenant audit event or schema change.
