# Production MCP review packet

**PREPARED, NOT AUTHORIZED FOR INSTALLATION, DEPLOYMENT OR ACTIVATION.**

Targets: SQL `shale.database.windows.net / Shale`; App Service `Shale/shale-api`;
existing frontend `Shale-web-beta`, proposed browser origin `https://app.myshale.com`;
canonical API `https://api.myshale.com`. Multiple users and tenants are supported through
ordinary tenant-admin approvals, individual consent and the two existing minimized Case tools.
This package does not add tasks, dates, full-case reads or a user/tenant allowlist.

## What's included

- Byte-for-byte copies of the seven missing registry/proof/OAuth/reviewer/onboarding/external/DCR
  installers and their established verification sources. Source hashes are in `manifest.json`.
- SQLCMD wrappers with fixed production target, fresh-owner, existing-binding and SQL-OFF guards.
  `sql/approval.sql` defaults to zero, blocking all installation wrappers. No executor, credentials,
  Azure deployment command or activation script is included.
- Conditional bridge paths: inspect before selecting; never run both or replace a partial bridge.
- A separate disabled twelve-identity proposal. New role-specific users are proposed under
  `shale_prod_mcp_*`; their names require conflict checks. Existing three identities remain intact.
- OFF-only environment settings and credential-consumer proposals with no secret values.
- With `--build`: normal server JAR including the tested lifecycle-budget change and a separate
  production-origin frontend ZIP. No acceptance-browser assets are embedded in the server.
- Base Git revision, tracked source patch and added source snapshots for the still-uncommitted change.
  `sha256.json` covers all packet files except itself. This is provenance for review, not a signed release.

## Before approving any SQL changes

Review exact source patch, source hashes, inventory, target, change window and containment owner.
Require evidence that all effective production AI/OAuth/MCP app controls are OFF and workers with
old active MCP boundaries are drained. SQL-OFF guards alone cannot prove App Settings or JVM state.
Keep normal Shale service available; this is not the acceptance runner that stops the whole app.
Confirm backup/recovery access without resetting or copying any production database.

Run future SQLCMD entrypoints from this packet directory with SQLCMD mode, input substitution
**disabled** (`-x`), validated TLS, fail-fast (`-b -V 16`), bounded connection/query timeouts and an
existing owner password entered privately. Never use `-P`, trust bypass `-C`, echo `-e`, transcripts,
or command-line secret variables. A future reviewed operator runner should hold one owner credential
in memory across the approved phase; no repeated manual password collection or automatic retries.

The packet authoring step does not run SQLCMD. The wrappers are review copies, deliberately disabled.
Separate explicit SQL approval must precede any approval-bit change or secret generation/provisioning.

## Proposed SQL order

1. `sql/00-readonly-preflight.sql`: target, unchanged V2 checks, complete authority inventory and
   bridge disposition. No secret or business-record queries. Review drift/findings; never repair receipts.
2. If bridge absent and separately approved: `sql/01a-bridge-new-only.sql`. It refuses an existing or
   partial bridge. If already present: `sql/01b-bridge-existing-readonly.sql`, which pins the original
   module identity/source/permissions and invokes its read-only BEFORE phase. Stop on partial/drifted state.
3. `sql/02-registry.sql` through `sql/08-dcr.sql`, in numeric order, only after approval. Each original
   installer owns its transaction and source receipts. Every wrapper checks SQL controls OFF before
   and after. A failure stops the phase; do not replay committed stages. Reinventory before resuming.
4. `sql/09-identities.template.sql` is a distinct provisioning proposal, with `@ProvisionApproved=0`
   and twelve NULL secrets. It refuses an existing username or missing role, verifies distinct contained
   users and commits atomically. Do not adopt, regrant or rotate the original identities. Generate/store
   independent secrets only through the separately approved protected-secret step; no plaintext secret
   file belongs in this packet, Git, command arguments or logs.
5. `sql/10-readonly-postcheck.sql`: complete packaged V2/registry/authorization catalog checks, existing
   binding and OFF checks. Full restricted-login attestation still follows with the actual configured
   identities; owner checks do not prove effective login isolation or application readiness.

No fixture, reset, seed, normalization, Stage B, Phase 1R, prior V2 installer, binding INSERT or old
foundation installer is included. Do not repoint acceptance scripts at production. Existing case data,
passwords, tenant policies, old receipts and original identity credentials must be preserved.

## Dormant server and frontend deployment — separate approval

Review `server.jar`, `frontend.zip`, exact hashes, version and source provenance. Existing ordinary
API/desktop/web compatibility records and the current deployed binary must be reconciled against this
candidate. The current deployment's rollback JAR and frontend bundle/hashes must be captured before
any write; they are not available from this offline build. Missing rollback artifacts block deployment.

`config/dormant-settings.proposal.json` is a **partial merge proposal**, not a full settings replacement.
It keeps all ten AI/OAuth/MCP controls OFF and acceptance overrides false; V2/DCR_V3 selection is explicit.
Preserve existing JWT/signing/session-cutover, ordinary datasource and other application settings.
Retain/reuse the existing three restricted consumers. Add only reviewed new capability secret references.
The proposal intentionally contains no username/password values for those existing consumers.

Browser-origin `https://app.myshale.com` uses the documented existing host; confirm its current routing
and environment before deployment. Preserve existing CORS origins and add/confirm this exact origin in
the ordinary API's approved list; never replace the complete list with one origin. OAuth CORS is also
bound to the configured browser origin. Confirm deep-link handling, no-store/referrer behavior and that
missing API/asset paths do not fall back to HTML. The normal browser request limit remains eight seconds;
production timing still requires verification. Do not copy the acceptance timeout flag.

The existing main-branch SWA workflow rebuilds and deploys; it does not publish this prebuilt ZIP or
necessarily retain its hash. Do not merge/push to main or trigger it during preparation. A future
approved deployment must either upload this exact ZIP or review the independently rebuilt artifact
and its origin/version/hash before publication. Server upload/start/restart is likewise separate.

After a dormant deployment verify ordinary health/authentication and all-OFF behavior. Enabling only
installation readiness is another governed step; complete verification must pass under actual identities
with the existing immutable binding and timezone. No OAuth issuance or case disclosure is authorized.

## Activation — separate approval

Later approval must explicitly cover product/tenant policies, DCR's public registration exposure,
OAuth issuance, the two read tools, audit/quota bookkeeping, selected model endpoint/data handling,
multiple users/tenants, monitoring, containment and duration. Each tenant still approves the application
and each user consents. A client must not reuse one user's token profile as another user's connection.
Known own-tenant results and foreign-tenant non-disclosure, refresh/revocation and durable audit checks
are required. Do not use production for fault injection, synthetic seeding or destructive experiments.

## Rollback and stop conditions

- Before changes: missing approval, drift, non-OFF control, unknown partial install, identity conflict,
  missing backup/rollback artifact or a binding mismatch means STOP, without repair or automatic retry.
- SQL steps commit individually. On failure retain already committed additive objects and immutable
  history, keep controls OFF, preserve safe numeric error diagnostics and reconcile before resuming.
  Do not drop tables/modules/users, remove predicates, reseal receipts or restore the acceptance database.
- During a later approved pilot, containment must first disable the relevant tenant/global serving
  authority through its reviewed audited operator boundary and app controls, then drain MCP and verify
  OFF. This containment authorization must be agreed before activation; this packet does not execute it.
- Code/static rollback uses the retained compatible JAR/frontend with controls OFF. Preserve newly
  installed SQL and audit/approval/revocation history. Never infer that redeploying old code reverses SQL.
- Ordinary Shale regression, authorization failure, cross-tenant disclosure, missing audit/handoff,
  unsafe logging or failed readiness withdraws the pilot. Keep the normal Shale service available where
  possible; do not apply acceptance's unconditional app-stop cleanup to production.

## Validation boundary

The lifecycle code passed 34 focused, 259 affected and 283 critical tests before packaging.
The builder's offline guards, production frontend consent tests/typecheck/build and server package are
validated separately. No native production SQL installation, new-identity login, actual deployment,
production browser timing or real-data pilot is certified by a successful local package build.
No business mutation or sensitive-data read occurs during authoring, so no PHI/entity-action audit
row or schema change is created by packaging. Future SQL/consent/read actions retain their existing
transaction-owned audit semantics; no new audit vocabulary is introduced by these wrappers.
