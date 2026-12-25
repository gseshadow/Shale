# P2 desktop authentication and notification boundary

**Draft only. Keep 1.1.140 on hold.** This client opens a limited authenticated JavaFX view. It does not open the working case workspace. A deployment would strand staff at the unread count and skip the workspace's release-policy checks.

## Startup and trust

ShaleLauncher → MainApp → ApiDesktop → login.fxml → ApiSession. Update-attempt reconciliation and the installation ID are local. The API path never constructs DesktopConfig, SceneRouter, a pool, the old live function client or desktop runtime context. Missing release origin fails startup. Packaged launches ignore environment and JVM origin overrides and use the HTTPS origin in desktop-production.properties reviewed by P0. For unpackaged local rehearsal set APP_ENV=dev and SHALE_SERVER_API_BASE_URL=http://127.0.0.1:8080. Missing or non-loopback development configuration fails. An unpackaged run without a development mode uses the release endpoint. Never run that configuration in the lab.

The separate unpackaged JVM option `-Dshale.desktop.legacySql=true` selects the original whole application before authentication. Only use it with the approved isolated legacy configuration. It cannot be selected by a request failure or a packaged launch. Old installed binaries retain their API contracts. The old application still authenticates against SQL, so do not treat this option as a release strategy.

## Authority and recovery

* POST /api/auth/desktop-session once, without a database or application-instance credential. GET /api/auth/me establishes the current profile. Check the server's user and tenant again on refresh. Role flags are display data. No tenant/user request parameter, local role grant or database configuration crosses this boundary.
* Ordinary bearer renewal uses POST /api/auth/refresh while the bearer is valid. The client reads sid, jti and expiry only for continuity and scheduling. The API verifies each request. An expired ordinary session requires interactive sign-in.
* Remembered sign-in uses the existing installation-bound restore endpoint, journal-before-exchange protocol, protected successor and two-minute renewal window. The server retains its absolute 30-day limit. Windows uses current-user DPAPI. macOS uses a generic password through Security.framework. The loopback store is separated from the release store by scheme and port. Ordinary close preserves saved sign-in. Explicit logout clears it locally and attempts POST /api/auth/logout. Offline logout cannot promise immediate remote invalidation.
* GET /api/notifications/high-water advertises a pull subscription through Shale-Notification-Poll-Seconds. The default is ten seconds, bounded to 5–30. Older clients still get the original cursor body. GET /api/notifications/unread-count reconciles even if the cursor has not moved. Both use authenticated runtime tenant and user. No shared function key, publish permission, topic choice or message body goes to the desktop. Cursor change is an invalidation, not a delivery guarantee for every event. This is polling, not a SignalR connection.
* A failed cycle clears the visible profile and count. Retry on the worker with the existing rotation backoff. Confirmed revocation or rejected recovery returns to login. Old callbacks cannot repopulate a different view. There is no offline data grant. Revocation visibility depends on polling and network recovery.
* No case data, clinical payload, business write, audit schema or SQL permission change ships here. Durable session issuance, rotation and revocation remain server operations. Existing audit and tenant policies still apply. No signing, timestamping, publishing or release guard changes.

## What blocks the full workspace

DesktopConfig.load requires database and negotiation settings. SceneRouter wires DesktopRuntimeSessionProvider, DesktopUiAuthService and DesktopUiRuntimeBridge. The legacy login establishes a runtime database session, registers an application instance, loads appearance and release policy, then enters SceneManager and its SQL-backed controllers. Heartbeat, due notifications, role and policy updates, global search and initial lists remain coupled to those services. The limited path does not run those initializers. It cannot be substituted for the full workspace.

[Regenerated method inventory](inventory.csv) includes both startup branches and every FXML root. Filter scope=desktop and layer=entry. Counts are distinct signatures, not screen counts.

| Feature | Remaining SQL entries |
|---|---:|
| Legacy authentication and runtime context | 2 |
| Instance, release reads and user release state | 8 |
| Cases, Parties, summaries, document and report inputs | 129 |
| Contacts and organizations | 41 |
| Tasks and policy | 28 |
| Calendar, types and feeds | 10 |
| Material requests | 29 |
| Legacy notification reads, changes and background work | 13 |
| Directory, user administration and firm roles | 22 |
| Audit | 3 |
| Forms, preferences, board lanes, dictionary and suggestions | 8 |
| **Total** | **293** |

The separate 16 MaterialItemServicePort HTTP entries remain unchanged. There are 69 roots, 89 mappings, 954 inventory rows and nine existing MCP/OAuth resolution diagnostics. The graph is conservative and cannot prove absence of dynamic SQL. See [inventory method and limitations](README.md). Regeneration changed two handler locations in api.csv. No legacy DAO was retired.

## Next phase

P3 should bind the desktop application instance to its server session, move heartbeat, appearance, mandatory update checks and release state behind authenticated contracts, and supply a server-authorized workspace bootstrap. Move notification list, mark-read, activation and due processing to the API. If push is needed, mint short-lived, receive-only, server-scoped subscriptions, then reconcile by cursor on reconnect. Test role changes, cross-tenant denial, audit events and load before enabling workspace navigation. Keep Case Parties, Materials and firm-role editing in the original workflow until their own contracts are ready.


## Local acceptance on Windows

JDK 21 on Windows, real JavaFX Stage, MainApp.start and login.fxml. The local harness drove the form controls, sampled the unread label and sign-out action, called MainApp.stop and restarted a fresh JVM with the same private profile. It used no alternate UI router. These were source builds, not signed packages.

The permanent ShaleDev catalog lacks the participant gate. A revision-1 copy correctly failed readiness. We used an isolated copy of a VERIFIED revision-2 ShaleDev synthetic fixture on the same local Express instance. Remapped local service accounts and granted them SELECT on ParticipantRelease in that copy only. Existing fixture sign-in returned 401. Fresh synthetic pilot identities were inserted in the disposable copy, with no credential changes to any existing identity. The local API ran through the development loopback guard with external publishing disabled and a 25-second access lifetime. Database health returned 200. The permanent catalog was unchanged.

* Start a separate client JVM with only the Windows runtime environment, private profile directories, APP_ENV=dev and the loopback API origin. Remove mssql-jdbc from the classpath. Assert that SQLServerDriver and application.properties cannot load. A JDK 21 SecurityManager rejected and counted outbound Java connections except loopback port 8080. The client received a synthetic sign-in password through redirected input, no database settings or signing secret. This was process-level enforcement, not an OS firewall or packet capture. No rejected non-API connections were counted on successful runs.
* Interactive sign-in, DPAPI persistence, restart and multiple successful consecutive rotations reached the authenticated view. Closing the local API across bearer expiry cleared the count. Recovery restored it around 71 seconds into that run. A connection guard toggle alone did not reliably break pooled HTTP connections, so the API process was stopped and restarted.
* With a second-tenant notification present the first user's count stayed zero. Adding their own notification changed it to one. Marking it read returned it to zero. The synthetic admin's scoped revoke returned HTTP 204. The next rotation returned 401 and JavaFX returned to login. Setting is_deleted for the disposable user also returned the client to login. Restored that synthetic account. Ordinary login and refresh followed by explicit logout left a revoked server session.
* Final rerun after the poll header change covered login, consecutive rotations, restart, count and explicit logout. A concurrent Maven rebuild disrupted class loading on an earlier attempt. The successful rerun used rebuilt classes. The longer outage, disable, cross-tenant and admin checks ran before the scheduling refinement, with the same server session endpoints.
* No live macOS Keychain, signing, packaging, deployment, external push, real 30-day wait, production access, load test or full workspace acceptance. Verify Keychain permissions and installation identity on a clean Mac, OS-level egress rules, invalidation latency and server load before expanding the pilot.

### Regression evidence

104 focused tests, 330 selected Maven tests and 294 critical tests passed. The three selected Python suites passed 18 tests and the P0 guard passed 15. Counts overlap. LoginViewContractTest previously treated a CSS class containing 'support' as a help link. It now checks relevant UI attributes, including action handlers, without changing the FXML.

The selector escalated for new desktop files. The informational all-tests reactor failed in shale-data with nine failures and 23 skips. Downstream modules were blocked in that run. Rerunning the nine classes on a clean archive of 51ab5041 reproduced the identical nine class and test method pairs. The affected and critical runs above completed separately.
