# Tenant approval until revoked — candidate

For maintenance after PR #2015, use the [Settings successor rollout](../production-mcp-tenant-settings-rollout.md). The historical standing packet enrolled a tenant. The successor uses only global MCP controls for deployment and recovery.

This ledger includes candidate history followed by the November 27 installation and standing activation. The [canonical operating guide](ai-integration-and-mcp.md#mcp-operating-guide-and-implementation-map) owns current setup and administrator instructions. The [Phase 1 verification record](../testing/mcp-phase1-acceptance.md) records what was checked after the rollout.

Operator decision 2026-11-27: tenant application trust has no calendar renewal. Individual remembered connections still expire after thirty days without a committed successful authorized tool handoff. Discovery and refresh never extend inactivity; website logout is independent; Disconnect and security/account/tenant revocation remain authoritative.

Use an additive, explicit versioned tenant approval grant bound to the exact current application revision/digest, approval row version, integration and approved scopes. A current same-tenant administrator grants it through an audited SQL transaction. Missing, stale or revoked trust denies successor OAuth and case reads. An approved legacy row or a 90-day expiry alone is insufficient. Preserve frozen predecessor schema, module definitions, receipts and time-limited behavior. Read projections supply successor authority without rewriting the stored legacy dates or marking existing rows persistent automatically.

Grant history is immutable. Existing explicit approval revoke/reduce, metadata revision, disabled application or integration invalidates the exact binding. New user authorization and short token/grant/session leaves remain separate. Existing expired approvals require explicit audited closure, a new approval and fresh individual consent; old roots cannot be resurrected. Installation/configuration changes require MCP containment and distinct operator gates; this document authorizes no production operation.

Audit compatibility: use AI_APPLICATION_APPROVAL with its actual existing approval entity ID and current authenticated admin actor. The new trust insert and required UPDATED audit share one transaction; audit failure rolls the trust insert back. Closed metadata records UNTIL_REVOKED and the scope mask, never tokens, names, SQL or approval version bytes. Existing revoke/reduce and user consent/disclosure/PHI/audit/quota transactions retain their authority. No audit is added for ordinary projection reads.

Local implementation is verified. Four actual installed-schema JDBC scenarios cover CIMD and DCR OAuth, tool reads, refresh, logout, revocation, Disconnect, missing trust and audit rollback; HTTP/stock-client production verification remains a later separately approved rollout phase. No production persistent approval is claimed from this candidate.

## Approval and recovery semantics

The original timed approval procedure remains frozen. A new capability wrapper creates its ordinary audited staging approval; Java then requests the separately audited immutable until-revoked grant using the returned approval version. A failure in the second transaction leaves a staging approval, but all successor public authority paths deny it until a current administrator explicitly reviews the exact approved scopes and grants trust. There is no automatic retry or silent grant on read. Revoke/reduce still use their established audited decision procedure. Existing expired approvals require explicit replacement; selecting the new contract does not migrate them.

All browser, code exchange, refresh, token resolution and case entry points are selected together by the operator-only `UNTIL_REVOKED_V1` contract. Seven separate capability identities replace case, issuer, resolver, connection management, browser, onboarding and tenant approval consumers. Neutral metadata and registration capabilities retain their existing independent roles. The server cannot select the contract from a request. Stock Hermes and its token cache format are unchanged.

The strict installation verifier requires both the unchanged remembered predecessor catalog and the additive catalog. They execute as separate bounded statements to avoid repeatedly encoding a large predecessor body inside another SQL batch. Failure of either withdraws readiness; this is neither a skipped predecessor nor a deadline increase.

## Proposed production rollout — separately gated, not authorized

1. Prepare exact current standing OFF containment from recorded recovery state. The operator approves temporarily disabling MCP and the recorded participating tenant policies; ordinary Shale remains running, with a brief settings restart.
2. Confirm OFF, then install the single additive schema transaction and seven empty capability roles. Preserve the full predecessor graph, historical receipts, identities and legacy dates. Reconcile any uncertain commit; never retry or remove schema automatically.
3. Provision seven new contained service identities with separate generated passwords and a verified DPAPI recovery copy before SQL. Preserve all existing identities and permissions.
4. Deploy the exact tested server and consent disclosure while OFF, using separately hashed server/website packets and retained rollback assets. Configure only the new contract and seven consumer credentials under a separate settings gate.
5. Run the exact deployed verifier with the configured native identities and confirm normal Shale login/case access. Prepare updated OFF recovery before separately approving standing activation.
6. In the normal browser, the tenant administrator explicitly replaces the old expired approval and approves until revoked. Each user separately consents. Verify stock-client discovery and one operator-selected tool request, then a new-process reconnect without new approval. Never automatically replay production case reads.

The 30-day per-user inactivity policy, live tenant/user authority, token rotation, audits, quotas, Disconnect and security revocation remain enforced. No periodic 90-day tenant approval renewal is introduced. Installing the policy does not itself approve an application or user connection.

## Local verification � 2026-11-27

106 focused Java tests, 295 selector affected tests and 294 critical tests passed with zero failures/errors/skips. The four native installed-schema scenarios passed; three passed in the combined run and the corrected missing-grant/audit scenario passed in an independent rerun. The initial failed fixture assertion and its original report remain preserved. Eighteen private native policy checks include the simulated day-100 boundary without extending predecessor dates; this is distinct from the current-clock full OAuth scenarios. Two Python policy checks, 682 browser component/API tests, four Node routing checks, production-origin browser typecheck/build and server packaging passed.

The local server candidate is `4D06DB4C8C14F496ADFC97EE9CC01D1464C5A617D47A43BD8F75608CB4A2D604`; the browser candidate is `F07A5E54D495ECA7904A4388C1AB72F1C5B9B3341C674B63EB31C0468E26A220`. Comparison with the last reconciled deployed server `8D755E950D3862E0D93D18206DDE56A09C571785148CA865A9C7ADB406B1882A` found only intended changed classes/new catalog resources and build timestamp. No deployment or production control change occurred. Commands and detailed evidence are in `work/production-mcp-remembered-connection/approval-lifetime-correction/validation.md` and `verification-report.json`.

## Production schema complete; identity packet prepared — 2026-11-27

The operator approved exact schema manifest `1A8E6FDAB1BC05A770C3A071F9B0F95D9F004688E0E3084C0CFABE79696A24E0`. The report records `schema-start`, `schema-committed`, `postcheck-complete`, `UNTIL_REVOKED_SCHEMA_INSTALLED_CONTROLS_OFF`, all controls OFF, no SQL errors and no user/password/application changes. Do not replay the schema phase.

The separately prepared seven-identity packet is `work/production-mcp-remembered-connection/approval-lifetime-correction/identities-review-20261127`, manifest SHA256 `D9EF542963F92C594AA8E4F0765244B27C6FF39528BA3BB772A73407EBE4B230`. New contained users use the fixed `shale_prod_ai_persistent_*_v1` names for case, issuer, resolver, connections, browser, onboarding and approval; each receives only its already-installed corresponding `AiPersistent*V1` capability role. All existing users/passwords/roles/grants are preserved. This is independent of the number of Shale users or tenants.

The new operator gate is `PROVISION_SHALE_MCP_UNTIL_REVOKED_IDENTITIES_OFF`. Only after exact, timely approval are independent passwords generated and a DPAPI CurrentUser recovery copy durably saved and round-tripped. One locked transaction creates the seven new contained users and memberships, rechecking global and tenant OFF controls and empty capability roles. Existing names are never adopted or rotated. Native logins must prove distinct SIDs and precisely user/public/sole-role membership; owner catalog postchecks and before/after security fingerprints remain mandatory. An uncertain result preserves credentials/journal and stops without retry or drop. No business data, application settings, deployment, restart, tenant enablement or activation is included.

Ten offline credential/approval/storage checks and six malformed-packet/schema/role/count/hash rejection checks passed without production connections or credentials. Disposable SQL Server tests passed rollback after partial creation, successful seven-user commit, preservation of existing security metadata, refusal to adopt existing names and all seven native contained logins. The packet directory is restricted to this Windows account and SYSTEM. The visible production window remains unopened pending user readiness.

Audit compatibility: contained SQL service principals are not tenant application Users and have no corresponding Shale business entity ID. This infrastructure phase retains the established owner provisioning journal, exact manifest, encrypted recovery receipt, native identity reports and catalog preservation evidence. It does not invent application-user/entity-action events. A unified SQL security-principal audit UI would require a separately scoped audit design. Existing product/tenant controls and application approval/domain audits retain their established transactions.

## Identity public preflight correction — 2026-11-27

The first identity packet stopped before the owner prompt. Its report is `identities-review-20261127/operator-report.json`: NOT_PROVISIONED, Approved=false, ProvisioningAttempted=false, empty journal, zero native identities, no SQL errors and no protected production credential store. Preserve that failed packet/report; do not retry it. Anonymous read-only checks during diagnosis returned API/database health 200 and MCP/discovery OFF 404. No SQL, credential change or activation occurred.

Cause: the identity-count adaptation accidentally changed the expected HTTP status from 404 to 704. The corrected operator restores 404 and records only the observed numeric health/MCP status in its safe report. Security checks, SQL/controller/template/preservation payloads, authorization, deadlines and manual approval gates are unchanged. A numeric comparison with the original operator confirms that only the intended four-to-seven identity counts differ; HTTP 200/404 and timeout constants are preserved.

A new regression executes the actual operator preflight-to-password-prompt source block with mocked HTTP/Read-Host, without invoking the production entry point or constructing credentials. It first failed against the bad guard, then passed all eight scenarios: healthy API plus MCP 404 reaches the private prompt; bad health, redirects, ON/unavailable MCP and 704 do not. No real input, SQL or network is used by that regression.

Fresh corrected packet: `identities-preflight-correction-20261127`; manifest SHA256 `A011C58E9EBB43CD44C5E8AE7EE1970C9A9FDCDE1AC076A701AE8854BE2D45BF`. Only operator.ps1 differs from the failed packet. The corrected launcher is prepared but must not be opened without readiness; the existing manual `PROVISION_SHALE_MCP_UNTIL_REVOKED_IDENTITIES_OFF` gate remains required. Existing seven-identity scope and all OFF requirements are retained.

## Seven identities complete; dormant server packet ready — 2026-11-27

The operator-approved corrected identity packet completed `UNTIL_REVOKED_IDENTITIES_PROVISIONED_CONTROLS_OFF`: all seven native logins and the complete catalog postcheck passed, existing security metadata stayed unchanged, global/tenant serving controls remained OFF, and the durable DPAPI recovery copy was verified before the single identity transaction. Owner credentials were released. Preserve that report and encrypted store; do not replay provisioning or rotate/adopt the accounts.

The server packet is recorded in `approval-lifetime-correction/server-deployment-packet.json`. Candidate JAR `4D06DB4C8C14F496ADFC97EE9CC01D1464C5A617D47A43BD8F75608CB4A2D604` replaces the selected startup pathname for retained current JAR `8D755E950D3862E0D93D18206DDE56A09C571785148CA865A9C7ADB406B1882A`. Fresh read-only App Service metadata confirms the expected current pathname/startup fingerprint, Java 21 and one worker without reading App Settings or credentials. The recorded OFF settings baseline is restored by the confirmed containment report; exact private live settings/file readback remains inside the deployment approval gate.

The packet reuses the established distinct-file/path-only controller and guarded rollback, preserves every setting and both JARs, and requires healthy ordinary API/database endpoints plus OFF MCP/discovery routes. It uses the existing offset/prefix/filename projection to require fresh Started/OFF evidence for both candidate and rollback, capturing offsets immediately before each pointer switch. Prior log success cannot certify a new boot. No SQL, service-password change, website publication, tenant opt-in or activation is included. The server approval briefly restarts ordinary Shale and needs no password entry. Normal authenticated Shale sign-in/open-case smoke remains a user check afterward.

Controller ordering/backup/hash/drift/lost-ACK/rollback tests, nine actual operator settings guards, the actual local-proof/approval cancellation block, eight synthetic-log projection tests and five actual OFF verifier cases all passed without Azure mutations, SQL or credentials. Existing shipping artifact and its 106 focused/295 affected/294 critical verification remain unchanged. The packet and recovery directory are private to the Windows account and SYSTEM. No production deployment or restart has occurred; await readiness before opening the visible `DEPLOY_SHALE_MCP_PRODUCTION_SERVER_OFF` gate.

## Server deployment reconciled healthy/OFF after Azure 503 — 2026-11-27

The operator approved the exact server deployment. The runner uploaded one distinct candidate, requested one startup-path switch and one explicit restart, then reported FAILED/AZURE_HTTP_503 while reading verification/current-state metadata. Its original report and journal are retained unchanged; no deployment retry or second restart was issued.

A subsequent read-only reconciliation confirmed the selected candidate JAR SHA256 `4D06DB4C8C14F496ADFC97EE9CC01D1464C5A617D47A43BD8F75608CB4A2D604`, retained original JAR SHA256 `8D755E950D3862E0D93D18206DDE56A09C571785148CA865A9C7ADB406B1882A`, exact path-only startup change (fingerprint `1E9DAFB110608B2E290CEAFB4EAD8175F409DC027A8C3870929FB5A7889E7897`), unchanged OFF settings fingerprint `458D1879910D2A23B36E57562EEBAB4B0C8EAD021C40E057AE5DD62BB2CF63AB`, and one worker. Candidate filename-bound logs contain Started/OFF markers and no fatal startup. Anonymous API and database health are 200; all MCP/discovery routes are 404 without cookies.

Reconciliation result: `DEPLOYMENT_RECONCILED_HEALTHY_CONTROLS_OFF`. It performed no upload, startup change, restart, SQL or settings write. The first read-only attempt's local transport allowlist rejected an intended GET because of array-expression grouping; it made no mutation. The grouping was corrected and nine local allowlist tests confirmed permitted reads and refusal of PATCH/upload/restart requests before the successful read-only observation. Neither diagnostic attempt repeated deployment.

Evidence: `rollout-until-revoked-server-d7e04475daf14585ad876a85885d954a/reconciliation-report.json` and `approval-lifetime-correction/server-reconciliation-progress.json`. Normal authenticated Shale sign-in/open-case smoke is still a user check. MCP stays OFF; website publication, new identity configuration, configured native verification and activation remain separate phases.


## Normal Shale smoke confirmed; website package prepared � 2026-11-27

The user confirmed ordinary sign-in and opening a case after the reconciled exact 4D06DB4C server deployment. That separate confirmation is recorded beside the immutable failed upload report and successful read-only reconciliation. No deployment retry occurred.

Prepared `rollout-until-revoked-browser-a4fe2530d05646f3a0071a7fb86f3720` for consent wording only. Fresh read-only metadata/public checks confirmed the exact current website bytes, normal API/database health, CORS and MCP OFF. All shared shell/foundation/CSS/security/routing files remain byte-identical; the reviewed candidate overlays index.html and its newly hashed application bundle, preserving all old hashed assets. Publication ZIP SHA256 `CCF1A468CA066FFC5DEF6FA2F72B47B8FED3CF79D3DBE1BB510DBF7B45DAC45E`; exact current-site rollback ZIP SHA256 `A99E1C071BF9EF21331F9DA2CA19E85AF282F9E41E0C0A95131D19857D9226CC`.

22 existing publisher safeguards and five scope/provenance checks pass locally. No deployment token was retrieved, upload attempted, website published, API restarted, SQL changed or MCP activated. The packet is private to the Windows account and SYSTEM. Await user readiness before opening the separately gated website-only publication window; configuration/native verification/activation remain later phases.


## Website completed; dormant configuration prepared — 2026-11-27

The operator approved website-only publication; its preserved report confirms BROWSER_PUBLISHED_VERIFIED_MCP_OFF, one successful native upload, no SQL/settings/server changes and no MCP activation. ZIP CCF1A468CA066FFC5DEF6FA2F72B47B8FED3CF79D3DBE1BB510DBF7B45DAC45E is published; retain exact prior A99E1C rollback and all hashed assets.

Prepared dormant configuration packet `rollout-until-revoked-configuration-c2df6b435f3d4d92953d80b3233e5549`. Separate gate CONFIGURE_SHALE_MCP_UNTIL_REVOKED_PRODUCTION_OFF selects UNTIL_REVOKED_V1 and changes exactly seven consumer triples plus the contract selector (22 settings). It uses the already-provisioned encrypted seven-account bundle only after approval, keeps all serving flags OFF, preserves the other nine MCP consumers, ordinary auth/runtime, signing/session/CORS, and takes a verified DPAPI settings backup before any write. Settings save briefly restarts the API; no SQL, password rotation, JAR/website publication, tenant enablement or activation is included.

Offline checks passed: ten controller/recovery/drift categories; six actual startup/OFF scenarios plus actual approval cancellation; fixed seven-identity map, six credential/settings negative cases, five allowed/four refused Azure request shapes; all PowerShell parsing. Actual local prerequisite header validates all pinned schema/identity/cipher/server/browser/smoke evidence without invoking the production entry point, network or decryption. Reused filename-bound projection rejects unrelated/stale startup markers, requires healthy API/database and all three OFF routes, and propagates fatal startup. Exact resource/method transport guard excludes deployment, restart commands, other apps and startup/settings-path changes outside this phase. No exception text or credentials are returned. Await user readiness before launching the manual gate. Configured native verification, normal Shale smoke and standing activation remain later phases.


## UNTIL_REVOKED_V1 configured OFF; native read-only phase prepared — 2026-11-27

Operator-approved dormant configuration completed UNTIL_REVOKED_CONFIGURATION_APPLIED_CONTROLS_OFF with one settings write, 22 permitted entries, verified DPAPI rollback, fresh filename-bound Started/OFF evidence, no SQL/credential rotation/code/website changes or activation. The original report is preserved. User separately confirmed normal sign-in/open-case after this restart.

Prepared read-only packet `rollout-until-revoked-native-97d288c36f3b4737b8d6244eea792c2b`, gate VERIFY_SHALE_MCP_UNTIL_REVOKED_INSTALLATION_READ_ONLY. The two small standalone adapters call the exact deployed isolation/catalog verifier classes with UNTIL_REVOKED_V1 and the seven new fixed users/roles. Compilation against the exact extracted 4D06 JAR passed. Seven input-only JVM cases, seven actual settings-guard cases, mutation-method refusals, and actual local prerequisite/approval cancellation passed without production credential reads or SQL/network calls. Full runtime/compiled classpath bytes are pinned and extra files refused.

The gated run privately reads 18 configured service identities in memory, sends credentials only to the private child stdin, preserves UTC, closed safe-result output and all verification deadlines, checks exact JAR/startup/OFF settings before and unchanged configuration after. It does not install, repair, mutate SQL/settings, restart, issue OAuth, read Case/User business records or enable serving. No native production result exists yet. Await readiness before opening its approval window; retain encrypted settings and identity recovery stores.


## Configured production native PASS; standing activation prepared — 2026-11-27

Approved native run completed UNTIL_REVOKED_CONFIGURED_NATIVE_READ_ONLY_PASS: all 18 isolated identities and full catalog checks passed in 122908ms, SQL code0, exact server4D06, UTC and unchanged application configuration. No Case/User business reads or app/SQL changes occurred. MCP remains OFF.

Prepared `rollout-standing-until-revoked-af7ddfbda0064f8388543f8bd7261fa4`, gate ACTIVATE_SHALE_MCP_STANDING_PRODUCTION. This updates only contract baseline/mapping, current artifact/startup and native/configuration/smoke evidence in the previously approved persistent activation flow. Seven SQL control/policy files, OFF recovery and setup watchdog are byte-identical to the proven predecessor. Controller success/independent failure containment/receipt binding tests and actual local prerequisites/approval-cancellation tests pass without credentials, network, SQL, watcher or activation.

After separate approval, the runner requests memory-only owner and normal tenant-admin credentials, opts in only login-derived tenants, changes five audited SQL controls and eleven app flags, briefly restarts the API, and requires resident readiness/cookie-free discovery. Success leaves service ON with no timer. Failure independently attempts global/tenant/app OFF; setup watchdog holds no owner credential and is disarmed only by bound success receipt plus report. No schema/permissions/passwords/JAR/website/Hermes changes or Case tool replay. Tenant application approval until revoked still requires fresh explicit browser admin approval and separate personal consent. User readiness is required before opening the prepared gate.


## Empty owner input stopped before standing activation — 2026-11-27

The approved standing attempt af7ddfbda0064f8388543f8bd7261fa4 returned NOT_ACTIVATED / OWNER_CREDENTIAL_REQUIRED at owner-and-admin-input, with null Flow, zero participants, no SQL diagnostics, no journal/completion/watchdog plan and no watcher process. The initial OFF baseline settings were privately read and encrypted, but the code stopped constructing the empty owner credential before any SQL connection or tenant/global/app enablement. Original report and encrypted baseline remain unchanged.

Fresh separate packet f104d58517f6453597aa1525d1242c75 retains the same code/SQL and successful current installation evidence, with a new phase binding and pinned prior stopped report/backup. Controller tests and actual approval cancellation passed offline. It has not launched; ask readiness again and require the fresh activation phrase and privately entered owner/admin credentials.


## Standing activation completed; normal Hermes connection prepared — 2026-11-27

Fresh phase f104d58517f6453597aa1525d1242c75 completed STANDING_ACTIVE for one opted-in tenant, exact server4D06, resident readiness and discovery verified, no SQL diagnostics, no stored owner password and temporary setup web sessions revoked. Bound receipt/report agree; watchdog reports STANDING_SUCCESS_WATCHDOG_EXITED_WITHOUT_CHANGES. Persistent service remains ON, with no post-success timer. Preserved baseline/ON fingerprints and all encrypted recovery remain available.

Prepared a pinned copy of the existing normal Hermes saved-connection launcher. Its five offline tool-discovery cases pass. It preserves Qwen/private model and other MCP server entries, uses cached OAuth where available, does not reset tokens or invoke forced reauthentication, and starts chat only after the stock client discovers search_cases and get_case_overview. It sends no Case prompt or data itself. Fresh explicit browser admin approval and personal consent may be needed under the new contract. Await readiness before opening this client window; no client verification after the new activation has yet run.


## Normal stock test reached tenant approval but timed out — 2026-11-27

The stock `hermes mcp test shale-production` opened the new UNTIL_REVOKED approval UI, but its 30-second connection-test limit expired before browser approval/consent. The screenshot shows APPROVAL_REVIEW_REQUIRED and the intended until-revoked/30-day wording; it is not proof of token issuance or a functional tool result. No automatic retry, case read or server change followed.

Prepared a separate stock interactive `hermes mcp login shale-production --flow browser` launcher. Local installed source confirms this path uses oauth.timeout plus exchange headroom; sanitized timing-only inspection confirms callback300s and connect315s, with no configuration changes or token-file reads. The operator-facing window discloses that stock login replaces only this server cached OAuth sign-in, preserves model/other-server configuration, runs no automatic retry, and opens chat only after authenticated2-tools success plus a separate expected tool-list test. Five login-result cases and tool-list validation pass offline. Await user readiness before running it; close the old expired browser request.
