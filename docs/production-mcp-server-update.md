# Guarded production server update

This procedure changes the Shale API JAR through its existing App Service startup pointer. It uses the current production configuration and one serving Linux Java 21 worker. PR #2023 pins source merge `96d8d1b05a0c7c7174f00d2a89bffeddc2700f11`, the accepted 1.1.139 candidate and the retained 1.1.139 original in [the release manifest](../build/production-mcp/server-update-pr2023.json). The version alone cannot distinguish the two builds. The candidate already passed eight native SQL scenarios and 47 supplemental tests. Use the accepted bytes.

## Operator preparation

Use PowerShell 7.5 or later on the approved Windows operator account. Use its existing Azure CLI user session for the Shale subscription and its existing Shale SQL owner credential. Have a second terminal for the authorized [serving-container SSH session](production-mcp-resource-authentication.md#read-only-production-jar-provenance). Use the application container named by the runner and paste its single hash witness line. The runner matches the fresh challenge and instance, and hashes the Java process's open file descriptor. The SCM container is used for stored file readback. Where the installed CLI supports it, the interactive `az webapp exec` command or the Azure Portal SSH session can also open the serving container. [Azure App Service SSH documentation](https://learn.microsoft.com/en-us/azure/app-service/configure-linux-open-ssh-session)

Use an exact, clean checkout of the reviewed runner commit descended from the release merge. Copy the runner SHA reported by Review into `$reviewed` only after confirming it against the approved GitHub revision. During mutation stages hold the exclusive production change window, including other App Service publishers, portal operators, automation and global control writers. The private directory lock serializes this runner on the operator machine. ARM web configuration receives its strong ETag when available. The App Service API does not document a cross-resource compare-and-swap for startup plus settings. The runner reads full configuration immediately before and after writes and refuses drift. The operator change window prevents out-of-band writers in that interval. App Settings writes replace the map with the exact captured settings plus the reviewed OFF flags. [App Service configuration API](https://learn.microsoft.com/en-us/rest/api/appservice/web-apps/update-configuration)

Keep `C:\ShalePrivateEvidence\PR2023-production-20261215-094315` in place. A protected, CurrentUser DPAPI journal is created in its `server-update-v1-PR2023` child. Retain the existing encrypted backups, original JAR and evidence. The runner uses the verified retained local and remote original and its own fresh live capture. It leaves the historical evidence in its original format. Use the account that created the fresh capture for the remainder of the change. Share only the sanitized stage, status, approved artifact hashes, times and change ID. Keep raw settings, credentials, SQL metadata, runtime logs and client responses private. Disable debugging and transcripts for the operator session.

## Offline review and read-only production capture

From the root of the reviewed runner checkout, set the path to the accepted copy and run Review.

```powershell
$runner = '.\build\production-mcp\Start-ServerUpdate.ps1'
$jar = 'C:\Users\Curtis and Lucero\.codex\.chatgpt-projects\g-p-68eed51871b08191b108967b42cc2f38\shale-server-1.1.139-pr2023-96d8d1b.jar'
& $runner -Stage Review -ServerJar $jar
```

Review checks the release commit/tree, clean runner checkout, both local SHA-256 values, and embedded build version and time. Capture reads App Service configuration and permissions, independent artifact hashes, the serving worker, ordinary API health, and the existing SQL control batch with `@ToEnabled = NULL`. The batch checks the production owner and all five control rows under lock, records their uniform state and returns product rowversion and a tenant-policy digest. The only write during Capture is the local encrypted journal.

```powershell
$reviewed = '<approved runner commit SHA printed by Review>'
$common = @{ ReviewedRunnerCommit = $reviewed }
& $runner -Stage Capture -ServerJar $jar @common
```

Capture refuses an unknown startup format, missing backup, mixed global controls, inconsistent application/SQL state, drift, or worker/artifact mismatch. Resolve any discrepancy using live read-only evidence before requesting staging authorization.

## Staging, deployment and verification

Only enter a requested confirmation phrase when the production change record authorizes that exact write.

| Stage | Confirmation | Effect |
| --- | --- | --- |
| Stage | `SHALE_PR2023_UPLOAD` | Upload the locally rehashed candidate to a unique transfer name. |
| Stage | `SHALE_PR2023_PUBLISH` | Promote the hash-verified transfer to the digest-addressed JAR with an atomic no-replace rename. |
| Deploy | `SHALE_PR2023_DEPLOY_POINTER` | Patch only the startup JAR path. App Service handles warm-up from that change. |
| Verify | `SYNTHETIC_ACCEPTANCE_PASSED` when MCP is ON | Record operator-attested synthetic acceptance after worker, readiness and health checks. |

```powershell
& $runner -Stage Stage -ServerJar $jar @common
& $runner -Stage Deploy @common
& $runner -Stage Verify @common
```

Stage verifies the final path through a separate SCM read. If the mounted filesystem cannot perform `RENAME_NOREPLACE`, stop and retain the transfer for review. Verify compares the running file descriptor and immutable file, reads fresh resident readiness from the pre-deploy log offsets, checks API and database health and checks the approved issuer/resource and anonymous MCP challenge. With a captured OFF baseline it verifies OFF routes and records that live synthetic acceptance was deferred.

For an ON baseline, smoke-test ordinary authenticated Shale navigation with the approved synthetic account. Use a private test-only Hermes profile and existing approved synthetic authority. Confirm the exact tenant, actor, Case-only scopes, client and one pre-reviewed synthetic Case before any tool call. Check discovery and tool listing, then the exact canary search and overview for the preverified synthetic ID. Compare results only to the approved synthetic envelope. Confirm existing read and handoff audit linkage, restart the synthetic client, check refresh and observe successful calls across the scheduled readiness checks. Stop on any unexpected disclosure, 401 after exchange, 503/504, unconfirmed withdrawal, sustained SQL saturation or unhealthy ordinary traffic. This server update leaves production tenant policies, approvals and grants in place. Run any client registration, newly issued consent, disconnect or other client-side production write only with its own explicit authorization outside the runner. Existing synthetic authority and the detailed evidence contract are described in the [rollout acceptance steps](production-mcp-tenant-settings-rollout.md#5-synthetic-only-live-client-acceptance) and [PR #2023 deployment and acceptance](production-mcp-resource-authentication.md#deployment-and-acceptance).

## Incident containment and rollback

Obtain separate incident authorization before running these commands. RecoverOff tries both branches independently. SQL uses the existing locked and audited transition with fresh rowversion and policy digest. This writes the five global controls and appends its global product audit in the same transaction. Application containment projects the existing reviewed serving flags OFF over the captured settings, reads the map independently and checks the public OFF routes. The Azure Activity Log records App Service mutation. Neither branch rewrites tenant policy or tenant audit history.

```powershell
& $runner -Stage RecoverOff @common
& $runner -Stage RestoreServer @common
```

Authorize each needed write at its own prompt using `SHALE_PR2023_SQL_OFF`, `SHALE_PR2023_APPLICATION_OFF` or `SHALE_PR2023_RESTORE_POINTER`. Checks of an already-confirmed target state require no write authorization. Use the fresh journal from this change. Keep the historical OFF packets and checkpoints out of this process.

RestoreServer requires a completed current-change RecoverOff and fresh independent SQL and application OFF readback. It accepts the captured pointer or the exact candidate pointer associated with this change. It verifies both copies of the original JAR and restores the exact startup command, retaining the captured settings with only the reviewed OFF flags. Supply the original worker's fresh file-descriptor witness after warm-up. Confirm ordinary API/DB and synthetic ordinary-user health with MCP OFF. The incident release stays OFF pending independent review.

If either OFF branch fails, preserve the evidence and read both live boundaries again. An authorized repeat of RecoverOff can complete the outstanding branch. A mixed SQL control set, unknown app settings or pointer, corrupt artifact, or unverifiable access requires operator reconciliation. A lost acknowledgement is reconciled by independent readback. An unresolved transfer or pointer intent blocks replay. Ask the Azure operator to reconcile the request in the Activity Log and live configuration, document the actual terminal state and use a separately reviewed continuation if the runner cannot establish it. Retain partial transfers and journal entries. Do not edit, delete or fabricate a checkpoint to advance a stage. This procedure leaves schema installation, identity provisioning, tenant activation, the website and desktop releases outside its scope.

## Offline regression tests

```powershell
pwsh -NoProfile -File .\build\production-mcp\Test-ServerUpdate.ps1
pwsh -NoProfile -File .\build\production-mcp\Test-TenantSettingsRollout.ps1
pwsh -NoProfile -File .\build\production-mcp\Test-ProductionDormantServer.ps1
```
