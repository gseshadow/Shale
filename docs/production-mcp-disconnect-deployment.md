# PR #2025 production qualification and operator plan

The approved change scope is two stored procedure definitions, the Shale API JAR, and the Shale Web bundle. The change window, candidate hashes, operator authorizations, hosted artifact readbacks, and acceptance results belong in the private production change record. This plan is prepared for review. The [investigation](production-mcp-disconnect-scale-followup.md) records the production Query Store evidence and the tested local performance defect.

## Security review

| Invariant | Review and qualification |
| --- | --- |
| Owner and tenant isolation | `AiPersistentRememberedDisconnectV1` begins its transaction, takes the existing capability and actor locks, and requires the caller's current bound WEB session. The private helper locks the root by tenant, user and connection. Every leaf join qualifies the owner, integration and tenant. The read path also scopes the list to that tenant and owner. Existing FILTER/BLOCK predicates and exact procedure permissions remain in force. |
| Access and refresh denial | The helper closes the locked root, original grant and original delegated session, security anchor and live credentials in one transaction. Existing issuance and resource checks continue to require live root and binding, applicable expiry, capability and policy. Non-current or consumed refresh generations cannot rotate. The immutable ownership and expiry bindings remain in force. |
| Replay and concurrency | The live refresh and disconnect paths acquire the same root update/hold lock. If refresh commits first, disconnect closes the replacement generation and any live leaf. If disconnect commits first, refresh sees revoked authority. Reuse of a consumed or non-current refresh while the bound root is still live follows the existing audited denial path. A previously disconnected root keeps its existing audit and credential state. Credential digests and history remain available to the bounded resolver and replay path. |
| Atomic audit and retries | `DISCONNECTED` and `REFRESH_REUSE` write the existing tenant-qualified `AI_DELEGATION_GRANT` event with the owning actor, original grant, fixed metadata, and operation correlation. A required audit failure rolls back the root, original authority, and all credential updates. Repeating owner disconnect produces one committed event. A lost HTTP or SQL acknowledgement requires readback of the root and its committed audit before another attempt. |
| OAuth policy and validation | Status is a snapshot for the known owner. Capability revision invalidation, metadata freshness checks where required, exact client/issuer/resource binding, tenant policy and approvals remain enforced by the existing authority modules. Disconnect accepts an owner-visible root independently of refresh eligibility. |
| SQL upgrade and rollback | The generated batches require a fresh dbo lease, the existing exclusive schema and capability locks, and all five SQL controls OFF. Both compare the predecessor and input catalogs. Restore uses `ALTER` for the exact V1 bytes and leaves procedure object IDs and permissions attached. The original verifier runs inside the restore transaction before commit. Existing V1 receipts are never rewritten. Both variants preserve audit rows, policies, grants, identities and credential data. |

The three installed-schema scenarios passed on the hash-gated, TLS-validated disposable SQL Server fixture. They covered the exact V1 → V2 → V1 catalog round trip and stable object IDs and V1 receipts, owner and cross-tenant isolation, replay, and concurrent refresh/disconnect. A committed disconnect and its audit survived the catalog rollback. The scale case also covered expiry, live credential closure, idempotence, and an injected audit failure with transaction rollback. The ordinary 10,000-generation call completed in 419 ms on this qualification run. Use [the disposable fixture procedure](production-mcp-resource-authentication.md#recreate-the-pr-2018-fixture) and select `AiRememberedDisconnectScaleLocalSqlServerTest`.

The retained PR #2023 JAR matched the reported production SHA-256, and its embedded V1 registry, authorization and remembered-predecessor catalog verifiers matched the reviewed files byte for byte. The local SQL fixture restored a catalog that passed the original verifier. At **19:27:06 UTC on December 15, 2026**, the operator ran the exact read-only catalog batch in a fresh production SSMS session. At reviewed commit `fb5de0c87697991c21972678a73e2d2d4824a947`, SQL SHA-256 `9E70E4A006F70BBBDD049560BD2AB98FEC1A5F8AB77C492C9370960A7DAAF724`, it returned `RegistryConfinementFindingCount=0` and `DisconnectCatalogVersion=V1`. This verifies the installed definitions and original receipts at that time. The PowerShell wrapper rejected the expected first result set before reaching the version. The corrected parser requires the zero integer finding count followed by one recognized variant, and rejects malformed, extra or missing results. The SQL batch bytes are unchanged. The fixed parser was exercised offline with a multi-result `DbDataReader`; the release capture repeats the live check.

The legacy schema-controller test previously lacked an ignored November packet directory. A fresh offline packet generated from the reviewed sources passed the controller, manifest-tamper, uncertain-result and credential-construction checks. It was removed. This qualifies the historical-format tooling against current reviewed source. The regenerated fixture is not a substitute for an archived original packet or a historical production receipt.

## Prepared artifacts

| Local package file | SHA-256 |
| --- | --- |
| `shale-api-pr2025.jar` | `AB95D7843CEC75E9299B1BB5E6DA551F6C984D71F31526845DEE176AB50003F3` |
| `shale-web-pr2025.zip` | `E4A7984E10CBFB5D638387D9404B10600CB09828E67AD46BB89187E3B3AD0E58` |

Both packages were built from the application sources at `fb5de0c87697991c21972678a73e2d2d4824a947`. The later parser, PowerShell, docs and offline-test changes do not alter those sources. The Maven Spring Boot bundle includes the Shale data library and build metadata. The Web archive contains the production API origin, routing config, root pages and built assets. The release runner is pinned to those exact hashes. A new release build needs refreshed artifact review and a corresponding pin update.

### December 15 Capture correction

The Capture attempt at reviewed checkout `88923de4ec6dbea8b9ca4da4f80433d8c606a228` stopped before SQL credential acquisition. Replaying its read-only prerequisites reproduced `SCM_PROJECTION_FAILED` during the original API JAR hash readback. The Kudu command API tried to launch the bare leading `if` as an executable and returned exit code 127. The previous catch reduced it to `RELEASE_STAGE_FAILED_CHECK_READ_ONLY_STATE`. ARM token acquisition, both reviewed release hashes and the rollback ZIP, Static Web Apps resource/domain discovery, hosted byte comparison, startup pointer validation, and the fixed app settings and OFF projection passed read-only checks.

The corrected probe explicitly starts `/bin/sh -c` with the same fixed filename guard, regular-file and symlink checks, and SHA-256 readback. A read-only production comparison matched the original API hash and verified that the candidate path returned the expected absent result. The corrected Capture prerequisites were replayed up to the SQL credential boundary without connecting to SQL or writing capture evidence. This correction changes only operator tooling, tests and documentation. The candidate JAR, candidate Web ZIP, previous Web rollback ZIP and SQL batches retain their existing hashes.

The runner reports a fixed `stage`, `check`, `code` and PowerShell error category, plus available numeric HTTP status, Kudu exit status or SQL number. For the reproduced Kudu failure, the diagnostic identifies `check=ApiArtifactReadback`, `code=SCM_PROJECTION_FAILED` and `scmExit=127`. It keeps exception text and response content private. An ambiguous mutation still requires independent readback, with the failed prerequisite and sanitized reason in the reported error. Preserve failed Capture directories and initialize a new protected child for the next reviewed attempt.

### December 15 StageApi correction and recovery

The operator authorized StageApi on checkout `0f3477d4107bbcd19512ae15337ab1a28ad3e61c`. The intent recorded at 22:20:15.1694220 UTC has no completion receipt. An offline invocation of the exact old wrapper reproduced the reported error and exposed `ScriptCallDepthException` inside the exception chain. PowerShell resolves the wrapper's `$Write` reference to the callee's parameter, which is the wrapper itself. The resulting recursion stops before `Publish-ReleaseJar`. The operator independently verified the candidate absent, original API and Web still serving, API and database health 200, MCP challenge 401, and SQL V1 ON with matching policy digest and unchanged product version `000000000007FE55`. A bounded read of the existing Kudu traces found no candidate PUT around the attempt.

The runner now passes the mutation callback directly. StageApi follows the proven PR #2023 transfer and promotion sequence. It verifies the exact local byte stream, sends a conditional PUT to a capture-specific absent transfer name, and independently checks the remote transfer hash. The operator must then separately authorize `SHALE_PR2025_PublishApiArtifact`. The runner records that intent, promotes the file with the no-overwrite Linux `renameat2` operation, and verifies the final SHA-256 and absence of the transfer before recording completion. An uncertain acknowledgement can advance only when the independent readback proves the expected result. A rejected or unresolved write stops the stage without an automatic PUT or promotion retry. `SwitchApi` requires the completed StageApi receipt from the same reviewed release state.

Preserve the failed state directory and its original `StageApi-intent.dpapi.json`. Keep using the historical checkout only for read-only inspection of that state. After the operator confirms the independent readbacks still match, run Capture and all three inspections below with the corrected reviewed commit and a fresh protected child directory. Check that both the final candidate and the new transfer are absent. Require a new, separately approved StageApi before transferring any bytes. If evidence conflicts or there is an unresolved earlier transfer or candidate, pause for reconciliation and preserve the artifacts and receipts. Capture itself leaves the release unstaged. Artifact and SQL hashes are unchanged.

## Read-only preflight and release inputs

1. Use the reviewed clean checkout. Record the qualification commit and the intended coordinated release commit. Build the server and Web candidates from the approved release source with the existing JDK 21 and hosted Web build process. Record the server JAR SHA-256 and a private archive plus sorted per-file manifest for Web. Check the Web build uses `https://api.myshale.com`. The production Web workflow publishes on pushes to `main`. Coordinate that automatic publisher before setting the window and control concurrent pushes and manual releases. [API production deployment](azure-app-service-deployment.md) · [Hosted Web deployment](shale-web-deployment.md)
2. Capture the currently served API JAR independently from the production worker and compare its SHA-256 with the reported PR #2023 artifact `D88FF3D5A52312CAE51BD63C55081CC51297AB31A55038E93D22017585E55D97`. Capture the exact live startup command, App Service target and worker count, configuration fingerprint and an encrypted settings/pointer recovery snapshot. Capture the exact served Web archive and current index and asset manifest from the existing Web recovery store. Verify the actual Static Web Apps resource owns `app.myshale.com`. The PR #2023 private evidence includes older rollback artifacts. Preserve it and put the fresh capture in a new private change directory under the existing evidence root. A prior rollback object alone does not establish the current baseline.
3. From the approved production workstation run the read-only command below. It opens a fresh nonpooled TLS lease against `shale.database.windows.net/Shale` and emits the verified variant only. Expect `V1` before this change. Independently capture the complete, uniform five-control state, product rowversion and tenant-policy digest using [the reviewed read-only control batch](../build/production-mcp/tenant-settings/controls.sql) with `@ToEnabled=NULL`. Confirm the SQL owner and Azure API and Web deployment authority. Privately check point-in-time recovery retention for incident escalation. Record sanitized version and result receipts. Preserve passwords, account data and configuration snapshots in the private operator process.
4. Agree the maintenance scope and obtain approval for the normal global audited OFF/ON transitions. The product capability revision advances on each transition. Existing grants bound to an earlier revision can require fresh consent after the window. Treat that as a scheduled operator decision. Existing tenant approvals and policies stay in place. Confirm recovery material, functional smoke owners, and the affected owner's consent to the later disconnect step before starting.

```powershell
pwsh -NoProfile -File .\build\production-mcp\Start-DisconnectCatalog.ps1 -Stage Inspect -CatalogSHA256 9E70E4A006F70BBBDD049560BD2AB98FEC1A5F8AB77C492C9370960A7DAAF724
```

## Coordinated change window

Each numbered mutation requires separate explicit authorization. Hold the production change lock across the window and record stage intent, timestamps, expected baseline, and independent readback. Keep readback output to status, digests and fixed labels. The historical tenant Settings runner has stage-specific prerequisites for its original rollout. Use its reviewed primitives and a fresh current-state operator procedure. Do not synthesize its checkpoints or run historical standing OFF commands that can disable tenant policy.

1. **Quiesce app and SQL.** Apply only the reviewed application serving/Settings OFF projection with readback against the captured settings. Independently establish SQL OFF through the audited global control batch, using the fresh product rowversion, tenant-policy digest and operator correlation. Verify all five SQL controls OFF, ordinary API and database health, fresh resident application OFF, and MCP plus OAuth discovery OFF. Under partial failure, independently reconcile each OFF branch and stop the rollout. Preserve production workers, identities, policy and ordinary SQL/HTTP service.
2. **Stage candidate API.** Conditionally create the unique transfer alongside the retained original JAR, verify its remote hash independently, and separately authorize no-overwrite promotion to the final SHA-256 name. Require the final hash and consumption of the transfer. Staging does not edit the pointer. Reconfirm the exact previous startup and expected OFF settings before the separately authorized pointer change. Observe the actual new worker and JAR hash, fresh Started/OFF markers, healthy ordinary API/DB, and a native read-only candidate catalog check on V1. Wait for previous serving workers to drain before upgrading SQL.
3. **Publish Web while OFF.** Deploy the reviewed build to the verified existing hosted resource via the [reviewed private-token Web publication process](production-mcp-tenant-settings-rollout.md#publish-the-web-candidate). Compare served index and referenced asset hashes and standard routes with the reviewed candidate. The new Web understands the V1 API enum during this window. Keep the Settings feature OFF until the compatible Web release is confirmed. Have users involved in acceptance reload existing tabs so cached older Web code cannot mistake the new response for a malformed list.
4. **Upgrade SQL while independently OFF.** Run `Start-DisconnectCatalog.ps1 -Stage Upgrade` using the reviewed `-CatalogSHA256` and `-MutationSHA256` from offline `-Stage Review`. The runner checks the API OFF/health status and the exact V1 catalog before and after the explicit approval prompt. The SQL batch is a single OFF-gated transaction. Read back `V2` independently using `-Stage Inspect`, recheck SQL OFF and policy digest, and attest with the candidate's configured identities before activation. Ambiguous outcomes require the read-only catalog and control checks. A verification failure stops the change. Do not run another mutation based on the client error alone.
5. **Reactivate in order.** Under separate authorizations, enable the approved five global controls through the same audited transition and then restore only the captured app serving feature values, using independent OFF readback and the expected product rowversion and policy digest. Verify all worker versions, fresh readiness, normal API/Web/DB health, discovery, and no unexpected changes to policies, role membership or artifacts. Reconcile serving flags and SQL independently if one branch fails. Use the existing [synthetic acceptance boundary](production-mcp-tenant-settings-rollout.md#5-synthetic-only-live-client-acceptance).

### Exact PowerShell operator sequence

Run from the reviewed clean checkout on the approved Windows operator workstation with PowerShell 7.5, JDK 21, the signed-in Azure CLI and reviewed `swa.cmd`. Confirm the production change lock, publishing freeze and recovery authority first. Extract no secrets from the older change. For Web rollback, obtain the exact retained production site ZIP from the approved recovery store and its independently recorded SHA-256. A ZIP with a wrapper directory or a hosted-content mismatch will fail Capture. The hosted readback verifies the root page and public files. The routing configuration is verified from the pinned ZIP and ordinary route smoke because the host does not ordinarily serve that file.

Run only the following read-only capture block until the deployment window is authorized. The operator must open the live worker separately to compare the running JAR with the previously reviewed hash using the [restricted serving-worker readback](production-mcp-resource-authentication.md#read-only-production-jar-provenance). If Capture stops partway, preserve that directory and start a fresh one after reconciling the failure. The existing PR #2023 evidence and encrypted backups stay in place.

```powershell
$ErrorActionPreference = 'Stop'
$commit = Read-Host 'Exact approved PR 2025 operator HEAD'
if ((git rev-parse HEAD).Trim() -cne $commit) { throw 'Reviewed checkout required' }
$artifactDir = Read-Host 'Folder containing the two prepared PR 2025 artifacts'
$priorWeb = Read-Host 'Absolute path to the retained production Web ZIP'
$priorWebHash = (Read-Host 'Independently recorded SHA-256 of the retained Web ZIP').ToUpperInvariant()
$evidenceRoot = 'C:\ShalePrivateEvidence\PR2023-production-20261215-094315'
$state = (New-Item -ItemType Directory -Path (Join-Path $evidenceRoot ('pr2025-' + [guid]::NewGuid().ToString('N')))).FullName
$null = New-Item -ItemType Directory -Path .\work -Force
$run = '.\build\production-mcp\Start-DisconnectRelease.ps1'
$cfg = @{ StateDirectory = $state; ReviewedCommit = $commit }
$apiHash = 'AB95D7843CEC75E9299B1BB5E6DA551F6C984D71F31526845DEE176AB50003F3'
$webHash = 'E4A7984E10CBFB5D638387D9404B10600CB09828E67AD46BB89187E3B3AD0E58'
& $run @cfg -Stage Capture -ApiJar (Join-Path $artifactDir 'shale-api-pr2025.jar') -ApiSHA256 $apiHash -WebZip (Join-Path $artifactDir 'shale-web-pr2025.zip') -WebSHA256 $webHash -PreviousWebZip $priorWeb -PreviousWebSHA256 $priorWebHash
& $run @cfg -Stage InspectApi
& $run @cfg -Stage InspectSql
& $run @cfg -Stage InspectWeb
```

Expect original API and Web, SQL `V1` with all five controls ON and matching policy digest, API and database health 200, and MCP challenge 401. The runner downloads and independently hashes the prior API JAR into the protected directory and verifies the exact hosted Web contents against the retained ZIP before recording a fresh baseline.

During the authorized window, run one line at a time. Inspect each result before advancing. A mutation requires its own case-sensitive `SHALE_PR2025_<Stage>` prompt. The SQL control batches additionally require a locked matching rowversion and policy digest, while procedure upgrade and restore require all five SQL controls OFF under the schema and capability locks.

```powershell
& $run @cfg -Stage StageApi
& $run @cfg -Stage InspectApi
& $run @cfg -Stage AppOff
& $run @cfg -Stage InspectApi
& $run @cfg -Stage SqlOff
& $run @cfg -Stage InspectSql
& $run @cfg -Stage SwitchApi
& $run @cfg -Stage InspectApi
& $run @cfg -Stage PublishWeb
& $run @cfg -Stage InspectWeb
# Check every serving worker with the restricted SSH readback. Enter its observed SHA-256.
$workerHash = (Read-Host 'SHA-256 independently observed on the serving API worker').ToUpperInvariant()
& $run @cfg -Stage UpgradeSql -ObservedWorkerSHA256 $workerHash
& $run @cfg -Stage InspectSql
& $run @cfg -Stage Attest
& $run @cfg -Stage SqlOn
& $run @cfg -Stage InspectSql
& $run @cfg -Stage AppOn
& $run @cfg -Stage InspectApi
& $run @cfg -Stage InspectSql
& $run @cfg -Stage InspectWeb
```

After `StageApi`, expect `StagedSHA256` to equal the candidate, `TransferSHA256` to be `ABSENT`, and the active pointer to remain original. After each OFF boundary, verify the associated application or SQL state. After publication expect candidate Web. After `UpgradeSql` expect V2 with SQL still OFF. `Attest` qualifies the candidate with the 19 existing configured SQL inputs while OFF. `SqlOn` requires its receipt and the unchanged OFF rowversion. After `AppOn`, verify active candidate API and Web, SQL V2 ON, MCP challenge 401 and ordinary health 200. Verify the running JAR separately on the worker and complete the acceptance below. The runner uses the existing Azure CLI operation to read the deployment token into memory from the verified Web resource. It passes the token only in the child environment. [Azure SWA CLI deployment documentation](https://learn.microsoft.com/en-us/azure/static-web-apps/static-web-apps-cli-deploy)

## Acceptance after reactivation

- Verify an ordinary browser login, current user identity, synthetic Case open, settings, and Web/API/DB health. Record resident MCP readiness and discovery plus at least two subsequent scheduled verifier passes. Compare normal authorized synthetic foreground operations and relevant timing/abort counts during verification. Observe Query Store using the [sanitized statement diagnostic](sql/mcp-disconnect-query-store-statements.sql). Independent ordinary workload remains within the agreed service baseline.
- With an approved synthetic owner WEB session, confirm fresh consent and resource binding and exercise approved Case-only calls against the synthetic canary. Confirm a synthetic stale root remains visible with Disconnect available. With separate approval, disconnect the synthetic root through Settings. Require HTTP 204, a refreshed `Disconnected` row, exactly one committed `DISCONNECTED` audit, and denied subsequent use of its synthetic credentials. If you repeat the synthetic disconnect to verify idempotence, verify one audit. Replay, owner-denial, DDL faults and cross-tenant probes belong in the disposable fixture.
- For the affected stale connection, have the actual authenticated owner verify the exact entry privately. Read back the one scoped root as unrevoked and the `Unavailable` state in the current Web bundle. With separate owner and change authorization for this irreversible action, have the owner click Disconnect once through ordinary Shale Settings. Require HTTP 204 from the normal controller, `Disconnected` after reload, and independently read one committed `DISCONNECTED` entity-action row for that original grant and matching tenant/actor. Verify the root, original grant/session and security anchor are revoked and there is no remaining current refresh authority. Verify the rowversion and policy evidence around the window and preserve any prior audit. Keep the record to UTC, numeric HTTP status, pass/fail indicators and the private change reference. Never paste connection identifiers, secrets, hashes of credentials or Case data. A 503 or ambiguous result triggers read-only reconciliation before retry. Disconnect is a user action, not part of upgrading the schema.
  In the [scoped readback](sql/mcp-oauth-connection-triage.sql), set the incident bounds to the approved acceptance attempt and supply the root and owner locally. The fixed projection verifies the root, original grant/session and disconnect audit count. Use the approved private security readback to verify the exact security-anchor and current generation revocation markers. Retain only the checks' outcomes.
- Track Hermes refresh and remote callback separately. Successful Shale acceptance does not close either investigation.

## Rollback with MCP OFF

1. Independently re-establish SQL and application OFF using freshly observed controls and settings. Observe and reconcile the actual running API artifact, Web release, and exact SQL catalog variant. Preserve previous receipts. Unknown drift, mixed controls, a lock timeout or lost acknowledgement keeps the change paused for reconciliation. Run the read-only SQL check first. Operators can retain the V2 SQL and candidate API with MCP OFF while investigating.
2. If V2 committed and the prior API must return, separately authorize `-Stage RestoreV1` with the reviewed restore hash. It reverses the two definitions and removes only the two V2 receipts in one OFF-gated SQL transaction. Its old-catalog verification must pass against the original V1 receipt before commit. Independently run `-Stage Inspect` and require `V1`. Keep the compatible candidate API in place on any verification failure. No direct DDL, re-sealing, database-wide restore, credential restoration or audit deletion is part of this rollback. Completed disconnects remain committed.
3. After `V1` is verified, separately restore the exact pre-window API pointer and its captured configuration projected OFF, conditional on the observed pointer and configuration. Verify the previous JAR on the worker, fresh Started/OFF evidence, and normal health. Then, if authorized, republish the exact retained previous Web release and confirm served asset hashes. The newer Web can continue to read a restored V1 API while that republish is pending. Keep SQL and app OFF and verify both after the last component change. Any reactivation requires a fresh assessment and separate authorization.

Attempt the app and SQL containment branches independently. If one fails, continue the other through its independent readback and stop before restore. Use the same workstation, Windows account, reviewed checkout and state directory.

```powershell
& $run @cfg -Stage RecoverAppOff
& $run @cfg -Stage InspectApi
$observed = & $run @cfg -Stage InspectSql
$observed
& $run @cfg -Stage RecoverSqlOff -ObservedProductVersion $observed.ProductVersion
& $run @cfg -Stage InspectSql
# Both surfaces must now be OFF. Run RestoreSql only when the catalog still reads V2.
& $run @cfg -Stage RestoreSql
& $run @cfg -Stage InspectSql
# Require V1. Run RestoreApi only when the candidate is still selected.
& $run @cfg -Stage RestoreApi
& $run @cfg -Stage InspectApi
# Run RestoreWeb only when candidate assets are still hosted.
& $run @cfg -Stage RestoreWeb
& $run @cfg -Stage InspectWeb
& $run @cfg -Stage InspectApi
& $run @cfg -Stage InspectSql
```

If a mutation fails after its intent is recorded, the forward stage refuses replay. Use independent inspection and reconcile the observed state with the product audit and hosted artifacts before authorizing recovery. Leave MCP OFF if a previous startup or Web release cannot be identified. Retain the candidate upload for evidence and safe reconciliation.
