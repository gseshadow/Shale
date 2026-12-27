# P4M Remaining administration

Base 53cba72f incorporates #2059. Inventory preceded editing. No administrative
permission, server endpoint, release capability or schema was added.

## Existing controls and boundaries

| Surface | API-only path and acceptance |
|---|---|
| Settings > My Sessions | Existing DevicesSessionsPane and /api/sessions for personal list and individual, current or other revocations. JavaFX current sign-out returned to login. |
| Settings > Sessions | AdminSessionsPane with existing 50-row navigation, employee, client, activity and time filters. P4J employees/team replaces UserServiceAdapter for the employee selector. The first list request now establishes its generation before the selector loads. |
| Application instances | Existing registration, heartbeat and shutdown remain. Administrator recent list and version distribution were tested by HTTP. No separate desktop instance manager or remote kill action found. |
| Releases and policy | Existing authenticated global published-release and current-policy reads. No desktop publication, import or policy editor found. The control-plane import stays isolated. |
| Automatic updates | Existing Settings row uses the local workstation provider used by the scheduler. No changes to value storage, mandatory gating, updater, signing or timestamps. |
| Other administration | Reuse migrated employee, firm roles, configuration and audit surfaces. Connected apps is a browser handoff outside SQL administration. |

ApiSession checks the bound owner under its session lock before invoking the
original bearer clients. Disposal invalidates pending pane loads and closes
the child window. Current-session sign-out uses normal desktop cleanup.
The service remains authoritative for identity, administrator access, tenant
scope, target validation and session invalidation. Existing security and
administrative read audits stay server-side. No new persisted data or logs
of bearer values. The role check in Settings only controls presentation.

## Residual SQL inventory

[Method inventory](inventory.csv), [call sites](calls.csv), [HTTP mappings](api.csv)
and [tracked file signals](p4m-files.csv) are complementary. Run Trace.java
and inventory.py as before and `python -B docs/credential-review/p4m-files.py`.
The file scan includes first matching lines, DTO imports, tests and comments.
It deliberately overcounts possible coupling. It does not inspect local
configuration values. The trace includes legacy FXML callbacks and alternative
implementations of service interfaces. It has nine unresolved server MCP/OAuth
compiler diagnostics. Neither analysis proves reachability for every callback.

* **Reachable employee functions.** No confirmed direct SQL requirement on
  the default API path. Existing UI still shares server DTOs, ports, alternative
  DAO constructors and SQL exception handling (NewIntakeController and
  CasePickerDialog). Suggestions use the directory endpoint. The legacy
  employee What's New presentation and per-user acknowledgment in SceneManager
  have no equivalent API-only startup wiring. Published release reads exist,
  but findCurrent and acknowledge still depend on UserReleaseStateServicePort
  there. Preserve that employee behavior before deleting its only implementation.
* **Reachable administration.** No direct SQL identified for attached Settings
  rows. The API session selector uses team data, audit uses reporting/history
  and workstation policy preferences are local. The legacy Settings handler
  still constructs UserServiceAdapter only with its original database context.
* **Startup and background.** Packaged MainApp and default unpackaged startup
  select ApiDesktop. Server session renewal, instance lifecycle, dashboard,
  notifications and release policy use HTTP. Local protected storage,
  identity and updater preferences do not need SQL. This pass exercised
  session flows, not every timer or employee screen.
* **Legacy path.** Only unpackaged startup with shale.desktop.legacySql=true
  enters DesktopConfig, loading desktop-production.properties and optional
  application.properties, constructing DataSources, AuthService and runtime
  services. SceneRouter, DesktopUiRuntimeBridge, DefaultRuntimeSessionProvider,
  RuntimeSessionProvider, DesktopRuntimeSessionProvider.requireConnection,
  JdbcLease and SceneManager retain direct wiring. The UI runtime marker
  interface alone opens no connection. Legacy controllers and their adapters
  remain for login, board, notifications, tasks, cases and intake, participants,
  dates, updates, materials, directory, employees, settings, reports and release
  state. See each method and source in inventory.csv. No tracked desktop
  application.properties was found.
* **Shared server implementations.** Both desktop and UI Maven modules still
  reference shale-data, which brings SQL Server JDBC and HikariCP. DAO-nested
  types and remote adapters must be separated from SQL implementations.
  Of 1,022 traced rows, 293 desktop entries and 480 internal rows include
  legacy paths. 112 entries and 471 internal rows also have server paths.
  Another 121 are API-only, 16 HTTP bindings and 112 unresolved. These are
  static rows, not counts of screens awaiting migration. Keep the server
  implementations and authorization transactions.
* **Test and development.** p4m-files.csv lists 65 client, 82 shared, 43
  server and 158 test/development Java files with matching signals. Examples
  include JdbcLeaseTest, DesktopRuntimeSessionLifecycleTest and
  RoleAssignmentSqlServerIT. Local bootstrap, fixture SQL and validation
  scripts remain separate from packaged client startup.

## Shortest removal path

1. Restore employee release acknowledgment through an owner-bound operation
   and reuse the release projection. Exercise the remaining unresolved
   callbacks without a driver, especially legacy constructors shared by FXML.
2. Remove the unpackaged switch, DesktopConfig database loading, legacy
   SceneRouter/SceneManager wiring, leases and DAO-backed overloads after parity.
3. Move client payloads and interfaces out of shale-data. Drop both client
   module dependencies on it. Retain SQL adapters and pools on the server.
4. Fail packaging on client JDBC/pool artifacts or database configuration,
   retain P0 scanning and test both packaged platforms without SQL connectivity.
   No broad removal was performed here.

## Verification

Use only disposable revision-2 ShaleDev_P4CDev with the isolated loopback API.
`./docs/credential-review/p4m-test.ps1` verified both non-admin firms receive
403 for tenant lists, recent instances and version distribution. The second
firm session survived an attempted cross-tenant revoke. The authorized target
received 401 and the audit tables recorded revocation and both instance reads.
One synthetic DEVELOPMENT release was returned. Policy read allowed an absent
policy (204). No import, publication or real workstation change.

Windows JavaFX with mssql-jdbc excluded and loopback guard enabled showed
100 personal cards and 50 administrator cards. Selecting a synthetic employee,
clicking Revoke session and confirming produced one additional ADMIN_REVOKE
audit record for the selected employee and reloaded the list. The Light
employee lacked the admin action and signed out the current session. Both
runs recorded zero blocked connections. HTTP tests covered tenant isolation
and denial directly. No macOS run, native preference write, package handoff,
or exhaustive combination of filter and paging controls was performed.

### Regression commands and disposition

Implementation 0f0bbaf0. The focused run passed 67 of 68 including the
separate desktop rerun after Maven skipped that module on UI failure.
AdminSessionsPaneContractTest.boundedServerFiltersAndPagingAreExplicit
expects literal userId() in the pane. This also failed on unchanged 53cba72f.
The pane constructs the filter positionally and the HTTP client serializes
it. No test was weakened. SettingsControllerLifecycleTest passed after
separating the legacy and workspace handlers.

```
mvn -o -B -fae -pl shale-desktop,shale-server -am '-Dtest=ApiSessionTest,AdminSessionsPaneContractTest,DevicesSessionsPaneContractTest,AdminSessionManagementClientContractTest,UserSessionManagementClientContractTest,AdminSessionControllerTest,SessionControllerTest,UserSessionServiceAdapterTest,ApplicationInstanceAdminControllerTest,ApplicationInstanceAdminReadDaoContractTest,ApplicationInstanceAdminReadServiceAdapterTest,ApplicationInstanceControllerTest,ApplicationReleaseControllerTest,AutomaticUpdatePreferenceServiceTest,InSessionAutomaticUpdateSchedulerTest,SettingsControllerLifecycleTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
mvn -o -B -pl shale-desktop -am -Dtest=ApiSessionTest,AdminSessionManagementClientContractTest,UserSessionManagementClientContractTest,AutomaticUpdatePreferenceServiceTest -Dsurefire.failIfNoSpecifiedTests=false test
python -B build/test-selection/select_tests.py --base 53cba72f --head HEAD
mvn -o -B test
python -B -m unittest discover -s build/scripts -p test_credential_guard.py
python -B -m unittest discover -s build/sql-output -p test_output.py
python -B build/sql-output/check.py
```

Offline selected Maven arguments passed 192 affected tests. Critical passed
294. Credential guard passed 15. SQL OUTPUT passed seven tests and 74 sites
with no findings. Recommend integration staging for the existing administration
workflows. Follow the [deployment register](p4c.md) before rollout.
