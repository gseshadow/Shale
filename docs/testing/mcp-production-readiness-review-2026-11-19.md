# MCP production-readiness review — 2026-11-19

Decision: **NOT READY FOR PRODUCTION ACTIVATION.** The two existing tools are sufficient for the
requested real-data pilot. Remaining work concerns production configuration, packaging, installation
verification and operations; building more tools is not a prerequisite.

This review used local repository sources and preserved reports only. No production connection,
Azure request, SQL execution, secret retrieval, deployment, activation or business-data read occurred.
No application code, SQL module, permission, migration or acceptance report was changed.


Local follow-up: the lifecycle-only verification budget is now implemented in the working tree;
focused (34), affected (259) and critical (283) tests passed with zero failures/errors/skips. Normal
request and failure-cleanup limits remain unchanged. This addresses finding 1 at source/test scope;
production timing/deployment remain unverified. A pinned read-only catalog/role/binding inventory
launcher is prepared separately under private `work/`; it performs no setup or activation and
requires the existing production owner's private credential entry.

## Requested pilot

- Support multiple Shale users and multiple tenants, including the operator's test tenant. Do not
  hard-code Brian, a user ID, a tenant ID or a one-user allowlist.
- Retain tenant policy, tenant-administrator application approval, each user's independent consent,
  scope ceilings, live session/credential authorization and tenant isolation. Multiple-tenant support
  does not authorize a single connection to read other tenants. Separate authenticated connections
  are needed to test different users/tenants; avoid reusing one user's cached client tokens as another.
- Expose only `search_cases` and `get_case_overview`, with their existing minimized projections.
  Search requires a literal name substring, at least three letters/digits, at most ten results per
  page and pages 0–9. Overview exposes the existing eight-field summary. Neither tool lists tasks,
  Case Dates, notes, documents, full case detail or case-team membership. There is no implicit
  assigned-to-me filter. The current contract searches active cases in the authorized tenant.
- Preserve transaction-owned disclosure/denial/PHI audits, quotas and final handoffs. The tools are
  read-only with respect to case/business content; normal consent, credential, audit and quota
  bookkeeping still writes SQL and must be included in the activation authorization.

## Evidence that is already accepted

| Evidence | What it establishes | Limit |
| --- | --- | --- |
| `work/clean-slate-06a67de3fd7340378f9e0db9d6934d89/report.json` | Complete 51/51 acceptance SQL installation/verification | Synthetic acceptance destination, not current production inventory |
| `work/live-mcp-c329cd66ca214380842544cb70d33220/http-report.json` and `work/audit-completion-e9b888117f50416da6ce5985a4242f9c/report.json` | Historical client 8/8 and separate final audit PASS | Historical D131… artifact; do not relabel it as an eight-test run of the new worker |
| `work/hermes-mcp-7a947ccd250c460a9bfb64b7cbc114d6/report.json` | New worker completed a real, unmodified Hermes/Qwen trial | Window completion alone is not functional or audit certification |
| `work/hermes-audit-completion-cb51b67938eb40bf8577e3e52e500dd0/report.json` | PASS: four observed request correlations; two searches, one allowed overview, one unavailable overview; successful reads have consumed handoffs/released quotas; one added overview PHI row; zero wrong-tenant returned resources | Manual tenant-A trial, not all production users, concurrency or fault scenarios |
| Trial cleanup and `profile-cleanup-completion.json` | Recorded SQL controls OFF, app controls OFF, app stopped; orphaned private chat process stopped, temporary profile removed; original report hash unchanged | Saved end-of-run evidence, not a fresh remote-state query |

Trial artifact SHA256: `FFFBD55B883EFD14937500CA8FF00923DABC32E729AC3641BB8E700EEEEF8474`.
Its `artifact.json` identifies source `63c2c65aecb53286b341564800c6d47869cd3ef8`, merged by #2007
at `e92c792d9c1e053bfb22be62102e069813ea91b0`, build version 1.0.138. The artifact file hash,
original trial-report hash and audit preservation flag were checked again during this review.

Observed manual tool durations were 2.6–7.1 seconds. Those are bounded observations from acceptance,
not predictions about production capacity or an SLA. The operator has already rejected using the
small synthetic database's capacity comparisons to predict production performance.

## Production history reconciled; do not repeat completed work

The dated [production assessment](../production-mcp-integration-readiness.md) records operator-confirmed
Stage B, Phase 1R, ordinary-client smoke and three original dedicated contained identities. Preserve
those accepted results; do not rerun foundation installers, retirement, filters or identity provisioning.

Newer saved November 9 files under `work/production-mcp-preflight/` establish more than that older
assessment records:

- `install.log`: zero `ConfinementCatalogDriftFindingCount`; `INSTALLED_ONE_BINDING`.
- `postcheck.log`: zero drift findings; binding ID 1 with issuer
  `https://api.myshale.com/oauth/mcp`, resource `https://api.myshale.com/mcp`, contract
  `case-read-v1`, Java zone `UTC`, SQL zone `UTC`; final marker
  `BINDING_INSTALLED_ONLY_ACTIVATION_NOT_AUTHORIZED`.
- `cumulative-verify.log`: zero confinement drift findings.
- The saved install/postcheck entrypoints include the existing V2 verifier and binding validation.

These are saved operator-run records, not fresh agent observations. They establish historical
V2-verification/binding completion at that scope; current production state and the newer DCR_V3
extension chain remain unconfirmed. Do not reinstall or update the immutable binding, refresh a
receipt, repeat V2 installation, or copy acceptance's binding/identities to production on the basis
of stale “pending” prose. Reconcile installed source receipts against the current candidate first.

## Findings that prevent immediate activation

### 1. Full installation verification still has a production ten-second budget

`McpAiCaseData` and `AiCimdCaseData` constructors call complete verification with
`AcceptanceVerificationBudget.operationNanos(10_000_000_000L)`. The scheduled callback in
`McpTransportConfiguration.mcpInstallationMonitor` does the same. Outside the exact acceptance
app/database/origin, that method returns ten seconds. Acceptance instead uses 600 seconds, with
180-second catalog/network reads and 30-second login.

Moving full checks to startup/background removed them from normal MCP admission, but did not
provide a separate production lifecycle verification budget. A startup timeout prevents readiness;
a background timeout permanently withdraws this worker until restart. Existing acceptance timing
shows why this budget needs attention, but does not measure production verification time.

Before production activation, introduce and test a bounded startup/background verification budget
independent of ordinary requests. Keep complete installation verification, the five-minute serialized
refresh cadence, fifteen-minute maximum proof age and permanent withdrawal semantics. Keep normal
request/SQL tool deadlines and live authorization intact. Do not copy the acceptance override or
weaken/skip checks. Browser/issuance full-verifier paths need the same deadline review.

### 2. The successful JAR is acceptance-bound, not a production deployment artifact

`prepare-hermes-browser.py` compiles the frontend for the acceptance API origin and embeds it under
`acceptance-browser/`. `AcceptanceBrowserConfiguration` explicitly refuses another public/browser
origin when those assets are present. Uploading the successful trial JAR unchanged would fail under
the production origin. Merely changing environment settings cannot correct its compiled frontend.

Build/review a production server artifact and production-origin login/consent delivery, using the
existing hosting arrangement once its current routing is confirmed. Retain rollback server/frontend
artifacts and exact hashes. Do not broaden the acceptance-only asset guard as a deployment shortcut.
The normal OAuth frontend deadline is eight seconds; acceptance alone gets 600 seconds. Test the
normal path after lifecycle work; do not assume acceptance browser timings apply to production.

### 3. The latest production DCR_V3 SQL/identity inventory is unknown

The original three identities do not establish the later publisher, approval, onboarding, browser,
issuer, resolver, neutral, metadata, external Case/reviewer and DCR capability identities. Enabled
production composition explicitly requires V2 + DCR_V3 with independent, correctly confined
identities and exact source/catalog receipts. It does not fall back to an older contract.

A narrowly scoped read-only production inventory should determine installed extension objects,
versioned receipts, role/identity metadata, binding and effective OFF controls. It must not retrieve
credential hashes/values, application records or case data. Only after that inventory can a minimal
missing-only SQL/configuration packet be reviewed. Do not assume every extension is absent.

The 51-stage clean-slate acceptance runner is NOT a production installation plan: it contains empty
DB checks, synthetic fixtures/seeding, normalization, historical installers and acceptance-only
credential/configuration handling. Never repoint it, the Hermes acceptance launcher, or their targets.

### 4. Production ingress, cookies and effective settings remain unverified

Stock Hermes succeeded after affinity cookies were disabled on the single-worker acceptance app.
`McpGate` deliberately rejects cookies. Current production affinity, replica/slot topology, proxy
behavior and cookie headers have not been checked. Review the ordinary application's routing needs
before proposing any affinity change; do not automatically disable it on production.

Confirm canonical `api.myshale.com` routing against the saved immutable binding, approved public and
browser origins, matching compiled frontend, validated SQL TLS, secret-reference consumers, actual
JVM zone and all effective controls. App Service settings must use the corrected uppercase environment
keys (dots -> underscores, hyphens removed), not rejected dotted Spring property names. Do not dump
settings, environment, process arguments or secret values to collect this evidence.

### 5. Final pilot and operational evidence have narrower scope than general rollout

The latest worker has the real manual trial plus audit PASS, supported by local tests. It has not
replayed the historical eight-check campaign, production-normal budgets, or all installation-refresh,
audit-fault, revocation/concurrency and multi-replica scenarios. Preserve the existing passes and select
only changed/uncovered behavior; no blanket replay or fault injection against production is proposed.

For the production pilot, test more than one user and the test tenant through separate logins,
tenant-admin approvals and individual consents. Include a known permitted read in each tenant,
foreign-tenant denial, audit reconciliation and revocation/sign-out behavior. Tenant policy defaults
and consent remain enforced; no fixed Brian/tenant allowlist and no cross-tenant model-selected IDs.

DCR registration is publicly reachable when enabled, before a tenant is known. Tenant approvals do
not limit anonymous registration traffic. Review its existing quotas, proxy/NAT fairness, metadata
retention, shutdown and abuse handling as part of the selected deployment. Confirm the actual model
endpoint/client transcript handling is acceptable for real case data; acceptance authorization was for
synthetic data. These items do not require adding tools or changing model reasoning.

## Smallest next sequence

1. Prepare the bounded lifecycle-verification change and production frontend/deployment package
   locally; run the affected tests. This review does not implement or authorize their deployment.
2. Separately authorize a read-only production configuration/catalog inventory, using existing
   credentials privately and recording only allowlisted metadata. Do not run old setup/repair scripts.
3. Reconcile that inventory with saved receipts. Prepare an exact missing-only SQL/identity/configuration
   packet, with all controls OFF. Any required production SQL or provisioning requires its own approval.
4. Review exact artifact, frontend route, rollback and effective settings, then obtain explicit dormant
   deployment approval. Verify ordinary compatibility and complete MCP installation readiness before
   authorizing serving. Do not use production business data as a fault-test fixture.
5. Obtain separate activation approval for multiple users/tenants and the two existing tools. Use the
   existing tenant approval/user-consent boundaries; verify the scoped pilot and durable audits.

No production approval is inferred from this review or from the historical acceptance approval phrases.

## Review validation and audit compatibility

This is a documentation/evidence review, not an application behavior change. Existing #2007 logs
record 50 focused Maven tests passing, an affected-area suite with zero failures/errors (one recorded
skip), and a successful build. Those saved results were inspected, not rerun or reclassified as live
production tests. No new Maven/native SQL tests were required or executed for this documentation-only
change. Validation checked source references, relative document links, evidence hashes and `git diff
--check`; private evidence remains outside tracked documentation.

The report itself performs no sensitive business read or domain mutation, so it creates no PHI or
entity-action audit event and requires no audit migration. A future pilot retains the existing atomic
consent, credential, integration-access, PHI, quota and final-handoff transaction owners.

## Completed read-only production inventory — 2026-11-19

The separately authorized inventory completed as `READ_ONLY_INVENTORY_COMPLETE`. Its private report
is `work/production-mcp-inventory-df02c61ca3794dd98ce6241f85301688/report.json`; candidate source hashes
and reconciliation are stored alongside it. Production principal names/fingerprints remain private.
No production business-data read, SQL mutation, secret retrieval, deployment, restart or activation
occurred. SQL's observation was 2026-11-20T00:14Z, which is November 19 in the operator's timezone.

Confirmed: production V2 source receipt matches the packaged source manifest; the existing immutable
binding remains api.myshale.com with UTC/UTC; the original three contained identities have distinct
SID fingerprints. Product capability is OFF and no tenant policy rows exist. The production app is
running with HTTPS-only and client affinity already disabled. No affinity change is indicated.

Missing: AiExternalApplication, AiCimdInvocationV1, AiCimdFamilyV1, AiCimdOAuthReceiptV1,
AiDcrMetadataV2 and all newer proof/OAuth/external/DCR control tables queried. None of the queried
external/CIMD/DCR modules or twelve successor capability roles are present. These results identify
the registry/proof/OAuth/reviewer/onboarding/external/DCR extension chain as the missing area, rather
than the existing V2 foundation. Installation still requires a reviewed destination-specific packet.

The registry-confinement preparation bridge was not included in the initial object/receipt filter;
its presence is UNKNOWN. Reconcile it using the existing read-only authority inventory before
proposing its conditional preparation. The preparation file changes schema/permissions/receipts and
must not be run as a diagnostic. Do not replay V2, binding, Phase 1R, earlier foundations, credential
provisioning or any acceptance seed/reset/normalization. The inventory does not substitute for full
native attestation, effective App Settings validation, production browser routing or pilot approval.

Next preparation: exact missing-only SQL/identity/configuration proposal with controls OFF, matched
production browser/server build and rollback. The local lifecycle-budget fix passed focused (34),
affected (259) and critical (283) tests; it is not deployed. Multiple users/tenants remain in scope,
with tenant approvals, each user's consent and the two current minimized read tools unchanged.
