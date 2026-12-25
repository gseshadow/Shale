# P3 workspace dependency matrix

Pre-implementation trace at c493d4d8 (PR #2046). Order follows MainApp, LoginController.completeAuthentication, DesktopUiRuntimeBridge, SceneManager.showMain / showMainShell and MainController. Parallel workers can overlap.

| Step | Blocking dependency before P3 | P3 boundary |
|---|---|---|
| 1 Launch | Local attempt reconciliation and machine ID. Legacy DesktopConfig builds auth and lazy runtime pools before login. | Keep P2 API origin and protected store. Never enter legacy configuration from this path. |
| 2 Sign in | P2 desktop-session or restore, journal and GET auth/me. Legacy AuthService uses JDBC before enrollment. | Reuse P2. Check tenant and user on every profile read. |
| 3 Runtime | Legacy bridge establishes JDBC context and registers machine. Live negotiation, heartbeat and session checks use separate workers. | Authenticated instance POST, heartbeat and end. No client tenant or employee selectors. |
| 4 Appearance | Login worker reads UserPreferencesDao before showing main. | Own settings through request-scoped provider. Apply theme on FX before revealing shell. |
| 5 Compatibility | Manifest check in login worker. SceneManager.showMain waits for policy coordinator and safe drain. Release policy and release references use SQL. | Authenticated current policy with server clock and channel, existing resolver, packaged manifest check. No workspace if mandatory or unverifiable. |
| 6 Shell | showMainShell starts personal dictionary load then inflates main.fxml and binds search, notifications, update controls and user state. | Keep MainController and existing shell. Fence search and dictionary until their domain contracts exist. |
| 7 Workers | Session polling, due scans, role refresh, live invalidations, activity observer, scheduler, instance heartbeat and policy refresh. | Serialized API work with FX generation checks. Defer business scans, automatic installation and push. |
| 8 Initial route | MY_SHALE loads task, calendar and case data. Navigation factories construct DAOs. | Keep nav and outlet. Explicit unavailable state for business data. No empty success or SQL bridge. |
| 9 After first frame | WhatsNewCoordinator reads release history and per-user release state. | Defer release history acknowledgement. Keep compatibility enforcement independent. |
| 10 Exit | Stop subscriptions and activity, end instance, clear runtime. Logout revokes while ordinary close retains remember state. | Drain queued work, best-effort authenticated end before token teardown. |

## Delivered boundary

Keep this draft off the release path. The original main.fxml, MainController, navigation styling, section header, content outlet, theme registry, profile, bell, back and logout controls are used. The API branch binds navigation actions without building the SQL-backed SceneRouter factories. My Shale shows the authenticated role, organization when assigned, unread count and an explicit dashboard limitation. The settings outlet supports theme and task sort. The notification outlet shows up to 25 personal titles with read and dismiss actions. Existing Case Parties, Materials and firm management code remains in the legacy source. Business routes identify unavailable services. Search and intake stay disabled. No fake task rows, successful empty business queries or JDBC fallback.

### Request and session contracts

* Reuse desktop enrollment, installation-bound restore, rotating bearer, profile, logout, policy/current, application-instances, heartbeat, end and notification cursor, count and page APIs. End runs before logout or normal shutdown. A lost connection can leave a stale instance for server timeout. The instance belongs to the authenticated tenant and employee. Registration does not retroactively attach its ID to the original session row.
* GET /api/workspace/context resolves both identifiers from the principal and reads active organization membership and role flags through a request-scoped runtime connection. Capabilities advertise personal preferences and notifications only. The client checks identity continuity. Role display never grants service authority.
* POST /api/workspace/preferences accepts only appearance.theme and my_shale_tasks.task_sort with explicit values. Existing UserPreferencesDao supplies the write, including current employee as updater. POST /api/workspace/notifications/{id}/read and /dismiss call the existing owner-scoped service. No submitted tenant, employee or arbitrary query. Existing session and notification business rules remain server-side. No production schema change or new audit event family.
* A single worker serializes writes, policy, profile, renewal and instance operations. Bound callbacks to the active session and refresh generation. A feature 403 or unconfirmed feature 401 does not revoke credentials. Denied or unavailable bootstrap hides the shell and retries. Confirmed security revocation returns to login. Ordinary close retains protected remembered sign-in. Logout removes the local credential and attempts server logout. Interrupted remote cleanup cannot be guaranteed.
* Policy uses DEVELOPMENT only on the explicit loopback origin and PRODUCTION otherwise. Use the existing resolver, database UTC and semantic version. Missing or malformed policy prevents entry. Unknown and non-normal access modes block conservatively. The pre-deadline state displays a notice. At or after the deadline no shell is shown. Packaged launch also runs the existing manifest check before entry and rechecks at five-minute intervals. Manual updater launch is retained for packages. Unpackaged rehearsal never calls the public manifest. No unattended installation, business mutation safe-drain, full release history, session administration screen, live push or human-activity reporting is claimed in the preview.

## Functional evidence

Windows, JDK 21, actual MainApp.start on a JavaFX Stage. A harness drove the existing login form and shell buttons. The permanent local ShaleDev Express instance hosted a fresh disposable copy of the synthetic revision-2 fixture. Only the copy received a missing read grant on the CasePrimaryResponsibilities projection for the lab runtime role. Without it, notification hydration failed. This is an environment prerequisite to verify, not a shipping grant.

The API had its own isolated database configuration. The desktop JVM had a private Windows profile, loopback origin, no database environment, no SQL Server driver and no application.properties. The harness rejected non-API Java socket connections and counted attempts. Successful runs recorded zero. This demonstrates process-level isolation, not a Windows Firewall or packet-capture test. The API was stopped for the outage scenario and subsequently restarted. The lab used a 25-second access lifetime.

| Scenario | Observed result |
|---|---|
| Interactive login and ordinary exit | Light shell, instance registration, heartbeat advanced 21 seconds, instance ended |
| Settings and restart | Task order and Dark persisted to the synthetic user's preferences. New JVM restored via DPAPI and opened Dark |
| Role refresh | Attorney flag added and removed during a session. Label changed on refresh |
| Notifications | Other-tenant title absent. Own read and dismissal persisted. Cross-tenant POSTs returned idempotent 204 and left the other user's record unread and visible to its owner |
| Compatibility | Optional 1.1.140 notice. With overdue minimum, login stopped at the update gate. Corrected lab policy restored the shell |
| Session | Multiple consecutive rotations. Outage hid shell around second 11. Shell returned around second 42 after bearer expiry. Admin API revocation and separate synthetic account disabling returned to login. Account re-enabled |
| Explicit logout | Ordinary bearer login, heartbeat, closed server session and ended instance |

[Light](../previews/p3-workspace-LIGHT.png) · [Dark](../previews/p3-workspace-DARK.png) · [Notifications](../previews/p3-notifications.png)

Mac Keychain and packaged updater behavior were not exercised. The test covered a role flag change, not every firm permission or a full organization-switch workflow. Existing SQL-backed controllers, real production traffic and a 30-day wall-clock expiry were outside this rehearsal.

## Static inventory and P4

Rebuilt Trace.java and inventory.py at JDK 21. 69 desktop roots, 93 HTTP mappings, 955 rows, nine MCP/OAuth resolution diagnostics. [The inventory](inventory.csv) still includes both startup branches and all FXML roots. Original **293** SQL-dependent entry signatures, remaining **293**. Shared server signatures rose from 42 to 46 through notification and preference bindings. No legacy DAO was retired. These counts measure code reachability, not runtime SQL attempts.

| Legacy feature | SQL entries |
|---|---:|
| Authentication and runtime | 2 |
| Instances, release reads and user release state | 8 |
| Cases, Parties, summaries, exports | 129 |
| Contacts and organizations | 41 |
| Tasks and policy | 28 |
| Calendar | 10 |
| Material requests | 29 |
| Notification operations and background work | 13 |
| Users and firm roles | 22 |
| Audit | 3 |
| Forms, preferences, board lanes, dictionary and suggestions | 8 |

1. Complete per-session instance binding, safe drain, automatic update, release history, capability discovery and real activity evidence before admitting business workflows.
2. Move My Shale task, case and calendar projections first. Restore the existing dashboard controller with typed HTTP ports and verify audit, ordering and tenant bounds.
3. Migrate directory and search reads, case profiles and Parties, then material request reads. Reuse the 16 existing MaterialItem HTTP bindings. Verify each route with desktop SQL blocked.
4. Complete notification paging, activation and due processing, then report and export reads. Keep mutations behind separately reviewed transactions. Remove each legacy binding only after equivalent acceptance.

## Local regression evidence

All 128 focused, 277 selector-affected and 294 critical Maven tests passed. The selected Python suites passed 18 checks including SQL output validation. All 15 P0 credential guard tests passed. Counts overlap. Two policy coordinator fixtures had inconsistent inputs. The corrected recommendation drops along with the allowed floor, and the overdue scenario supplies a database UTC after the deadline instead of moving a monotonic clock before the anchor was captured. No coordinator assertions were removed.

The informational all-tests run failed in shale-data with nine failures and 23 skips. The nine failing class and method pairs matched the earlier clean 51ab5041 baseline reports and shale-data was unchanged between that baseline and c493d4d8. Dependent modules did not complete under that profile. The requested suites completed separately.

The final JavaFX rerun after tightening 401 handling covered login, restored Dark preference, optional policy notice, repeated renewal and explicit logout with zero attempted non-API connections. The longer restart, outage, role and revocation runs preceded that refinement. No production API, Azure service or employee installation was used.
