# ShaleDev on Windows

ShaleDev is a disposable **data environment** with reusable tools. Use synthetic records only.
The launcher lives in a separate infrastructure checkout. It can compile a different trusted
worktree without checking out, merging or editing its tracked source. Generated Maven output
goes under the selected project's target directories. Never run this against a customer DB.

## This workstation

Use PowerShell 7. The examples assume the tools checkout is C:\ShaleDev\workspace.
The approved local SQLEXPRESS change enabled mixed authentication, turned Listen All off,
disabled every numbered binding except 127.0.0.1, set static TCP 51433, cleared the loopback
dynamic port and restarted the instance once. SQL Browser is stopped. There is no firewall
exception. Windows administrative access still uses shared memory. The application uses
two dedicated SQL logins over encrypted loopback TCP. Shared-memory success alone proves
nothing about the JDBC driver.

~~~powershell
$dev = 'C:\ShaleDev\workspace\tools\local-dev\Dev.ps1'
pwsh -NoProfile -File $dev Preflight
pwsh -NoProfile -File $dev Init
pwsh -NoProfile -File $dev Start
~~~

Init is already complete on this workstation. Start builds offline, probes both identities,
checks RLS, starts the API, checks database readiness and opens JavaFX. The normal lifetime
is 28,800 seconds. Use http://127.0.0.1:8080/api/health or http://localhost:8080/api/health
with IPv4. Port 8080 cannot be shared with another service. Close unsaved work deliberately
before Stop. Stop asks the managed desktop to close normally and stops only the tracked
API process after checking its executable, launch arguments and start time.

~~~powershell
pwsh -NoProfile -File $dev Health
pwsh -NoProfile -File $dev Stop
pwsh -NoProfile -File $dev Start -Source 'C:\path\to\another-trusted-worktree' -Firm lumen -Account attorney1
~~~

The window title ends with **[DEVELOPMENT | ShaleDev]**. Login fields are populated in
the development wrapper only. Select Sign in, or add -ExerciseLogin to submit the
ordinary password form once with Stay logged in. No password or token is passed as a
command-line argument. Each firm uses its own generated training password. Only use the
dedicated lab user on this PC. Accounts inside the same firm share a training password.
Select a profile with -Firm cedar or lumen and -Account admin, attorney1, attorney2,
assistant1, assistant2 or employee. The default is cedar admin. The employee has no
admin, attorney or seeded team assignment. Per-account LOCALAPPDATA keeps saved
profiles separate. Do not switch users by editing the prefilled email.

| Action | Scope |
|---|---|
| Preflight | Checks JDK, tools, SQL version/instance, schema protections and listener |
| Permissions | Provisions dedicated identities and supplemental tenant policies |
| Seed | Adds missing fixture roots and reference data after permissions |
| Init | Permissions, offline build, Seed, Java JDBC verification |
| Verify | Real driver, principal separation and two tenant contexts |
| Api / Desktop | Start one component. Desktop requires a matching managed API |
| Start / Stop | Start both or stop the managed pair |
| PauseApi | Simulate lost connectivity while leaving JavaFX and SQL running |
| Health | Managed listener, HTTP health, database health and desktop process status |
| Acceptance | Adds one synthetic case note, checks audit, rotation, tenant denial and admin revocation |
| Reset | Scoped in-place sample field reset described below |

Use -SkipBuild only after a successful build of the exact source revision. Do not share
classpaths between checkouts. Keep the infrastructure checkout on a reviewed revision.
Maven builds execute repository code. This is a development launcher for trusted source,
not a sandbox for untrusted plugins or native libraries.

## Accelerated API and desktop verification

Use a trusted worktree containing #2039 and #2040, such as d824f0a9. Older sources with
bare OUTPUT still fail on the enabled trigger. The launcher no longer repairs application
SQL. Stop the previous pair first. These commands also work outside the repository.

~~~powershell
$dev = 'C:\ShaleDev\workspace\tools\local-dev\Dev.ps1'
$src = 'C:\ShaleDev\local-baseline'
pwsh -NoProfile -File $dev Start -Source $src -Accelerated -ExerciseLogin
pwsh -NoProfile -File $dev Acceptance -Source $src
pwsh -NoProfile -File 'C:\ShaleDev\workspace\tools\local-dev\Test-Local.ps1' -Source $src
~~~

The accelerated flag applies only to the new API process. It leaves the absolute
30-day deadline unchanged. Acceptance exercises the real API, including two remembered-credential rotations, stale
bearer rejection, revocation, the tenant hint and refused restore. The baseline supports
remembered startup. Its desktop does not include #2036's proactive timer or offline recovery.
For that additional matrix use a reviewed checkout containing both the fixed server and
the desktop renewal changes. For a reproducible local composition without merging branches,
use a **new detached worktree** and copy only the changed desktop and UI sources. Do not run
restore in an active checkout. This leaves a modified disposable tree for inspection.

~~~powershell
$repo = 'C:\Eclipse\Workspace\shale-parent'
$src = 'C:\ShaleDev\renewal-lab'
git -C $repo fetch origin fix/desktop-overnight
git -C $repo worktree add --detach $src d824f0a9
if ($LASTEXITCODE) { throw 'Choose a new worktree path' }
$files = @(git -C $repo diff --name-only 4e285892 e99bc17 -- 'shale-desktop/src/main/*' 'shale-ui/src/main/*')
if ($LASTEXITCODE -or !$files.Count) { throw 'Missing desktop comparison' }
git -C $src restore --source=e99bc17 --worktree -- $files
if ($LASTEXITCODE) { throw 'Unable to prepare desktop comparison' }
pwsh -NoProfile -File $dev Stop
pwsh -NoProfile -File $dev Start -Source $src -Accelerated -ExerciseLogin
~~~

For #2036, expect a one-minute poll and renewal roughly every two minutes. No need to
change the system clock. The following UI and suspension steps apply to that desktop.

1. Open the synthetic case and type a distinctive unsaved line. Minimize for seven minutes.
   Review the allowlisted events in C:\ShaleDev\private\Desktop.events. Expect at least
   two successful renewals with no navigation or duplicate saves. Verify the line still
   exists. Save once and reopen the case. Repeat in both themes.
2. Close normally and reopen with Desktop -Source $src -SkipBuild. Verify automatic restore.
   Check only existence, size and modification time of
   C:\ShaleDev\private\profiles\cedar-admin\LOCALAPPDATA\Shale\credentials\remember.dpapi.
   Do not dump the file. Sign out explicitly online and check the file disappears. Reopen
   without -ExerciseLogin, leave Stay logged in clear and confirm ordinary sign-in expiry.
3. Suspend Windows for five minutes immediately after a successful login. On resume the
   database may need to reconnect. Verify silent recovery after the next validation.
   To simulate a network outage without touching the network adapter, run the following
   in another shell while the editor remains open. Wait five minutes between commands.

~~~powershell
pwsh -NoProfile -File $dev PauseApi
# Wait until after bearer expiry
pwsh -NoProfile -File $dev Api -Source $src -SkipBuild -Accelerated
~~~

4. While interrupted, verify saves and new reads fail closed. Allow up to four minutes of
   backoff plus one poll after reconnection. Verify the editor text survives. In a local
   debugger suspend only a worker after preparing a statement. After interruption, verify
   that a new driver call is refused with SQLState 28000, rollback and disposal work, and
   a fresh connection is needed after recovery. Already executing SQL can finish.
5. Acceptance creates and revokes a separate synthetic employee session. For interactive
   desktop invalidation, start an employee profile and use a second isolated admin client
   or the managed acceptance tooling. Use a synthetic account only. Check disabled-user
   rejection, re-enable through the application and test a fresh password sign-in. A
   disabled or filtered row can give a neutral invalid sign-in message. Verify another
   tenant cannot list or change the case. Never edit a bearer or reuse a real session.
6. The PR's own docs/testing/desktop-session-renewal-windows.md contains the longer
   manual matrix. Its direct-launch settings are superseded here by the isolated launcher.

## Installation on another workstation

Use JDK 21 (Temurin 21.0.8 tested), Maven 3.9.11, PowerShell 7.2+, SQL Server 2022 Express
named SQLEXPRESS, Windows integrated local administration, SQLCMD 18, and SqlPackage 170.6.60.
Use a trusted prepopulated Maven cache with the reactor dependencies, Microsoft JDBC
12.6.1.jre11, JavaFX 21 Windows artifacts, jbcrypt 0.4 and dependency plugin 3.7.0.
Builds use Maven offline. Obtain missing dependencies separately via your approved artifact
mirror. Do not copy a production environment file, database backup, account, password or token.

~~~powershell
$repo = 'C:\Eclipse\Workspace\shale-parent'
git -C $repo fetch origin codex/local-development-environment codex/latest
git -C $repo worktree add --detach C:\ShaleDev\workspace origin/codex/local-development-environment
git -C $repo worktree add --detach C:\ShaleDev\local-baseline d824f0a9
~~~

### Schema transfer

Use a reviewed **schema-only DACPAC**, never a BACPAC. An authorized operator can extract
from an isolated nonproduction schema source with SqlPackage /Action:Extract,
 /p:ExtractAllTableData=False and /p:VerifyExtraction=True. Do not select TableData.
Use integrated or interactive authentication outside the command history. Review the
archive for data payloads, embedded connection strings, external data sources and
pre/post-deployment scripts. Do not use a production source. Prefer an already reviewed
offline package. Existing artifacts under C:\ShaleDev are deliberately outside Git.

For a fresh workstation create an empty ShaleDev database through SSMS on the local
instance with compatibility 160 and containment NONE. Never recreate an existing one.
Review the deployment report and generated script before local execution. The following
generates review artifacts only. Use fresh filenames and a new empty target.

~~~powershell
$target = 'Server=lpc:.\SQLEXPRESS;Database=ShaleDev;Integrated Security=True;Encrypt=True;TrustServerCertificate=True'
$options = @('/SourceFile:C:\ShaleDev\ShaleMaterialsAcceptance.dacpac',
    "/TargetConnectionString:$target",
    '/p:AllowIncompatiblePlatform=True','/p:ScriptDatabaseOptions=False',
    '/p:DropObjectsNotInSource=False','/p:BlockOnPossibleDataLoss=True',
    '/p:ExcludeObjectTypes=Logins;Users;RoleMembership;ServerRoleMembership;Permissions')
sqlpackage /Action:DeployReport @options /OutputPath:C:\ShaleDev\review.xml
sqlpackage /Action:Script @options /OutputPath:C:\ShaleDev\review.sql
~~~

Remove or reject any plan introducing contained authentication, cloud-specific database
options, server logins, external access, unsupported platform syntax or destructive changes.
Never disable verification to force an incompatible plan through. After review, on the
new target only, execute the approved SQLCMD script and inspect the result.

~~~powershell
$sql = 'C:\Program Files\Microsoft SQL Server\Client SDK\ODBC\180\Tools\Binn\SQLCMD.EXE'
& $sql -S 'lpc:.\SQLEXPRESS' -E -C -d ShaleDev -b -i C:\ShaleDev\review.sql
~~~

The original schema snapshot had 143 tables, 219 procedures, 50 triggers, 369 foreign
keys, 280 check constraints, 313 defaults, 143 primary keys, 56 unique constraints,
five inline TVFs, two scalar functions and six views. Check TenantFilter,
MaterialCustodyEventsPolicy and MaterialStorageLocationsPolicy. Verify trusted constraints,
enabled triggers, the V1 authentication and V2 remember procedures, and the database roles
before Init. A schema-only deployment does not include reference rows.

### Instance change requires explicit approval

If Windows-only with TCP disabled, review all SQL clients and obtain approval for mixed
authentication and a service restart. Run once from elevated PowerShell only on a dedicated
SQL 2022 Express instance matching the initial settings. The script changes instance-wide
configuration and disconnects clients. Do not rerun on the configured workstation.

~~~powershell
pwsh -NoProfile -File C:\ShaleDev\workspace\tools\local-dev\Configure-Express.ps1 -ApproveInstanceChangeAndRestart
~~~

No SQL Browser or firewall opening is needed. For different instance layouts use SQL Server
Configuration Manager under separate approval. Listen All must be No. Disable every
numbered address except 127.0.0.1, clear its dynamic ports and use TCP 51433. Check the
SQL process has only that listener. To revert, stop development clients, review dependent
logins, restore the original authentication and TCP settings recorded before the change
and obtain approval for a separate restart. No automated rollback touches other databases.

## Boundaries and troubleshooting

- SQL logins ShaleDev_app and ShaleDev_runtime map to shale_app and shale_runtime.
  Permissions.sql uses the V1/V2 ownership boundary, runtime role and password hash fence.
  Neither identity needs db_owner or sysadmin. Application accounts are not SQL logins.
  SQL administrative scripts use shared memory and reject other targets. Only the dedicated
  login creation and approved TCP configuration have instance scope.
- The original schema left several tenant-bearing tables without filter predicates. Init
  adds 26 supplemental policies on this snapshot, including case-child predicates, without
  disabling the three original policies. ShaleDevFixtures is a local admin-only manifest,
  bringing this snapshot to 144 tables. Changes are additive and local only. Use a fresh
  reviewed environment for a new incompatible schema. Do not publish these objects.
- Each tenant has synthetic accounts, contacts, organization, medical case, assignments,
  updates, task, calendar event, material request, item and custody history. Seed uses a
  transaction, an application lock, per-firm markers, reserved example.test email domains,
  actual BCrypt and the real inventory trigger. Initialization never wipes existing rows.
  Acceptance deliberately appends a synthetic case update and corresponding audit entries.
  Setup and reset are offline fixture maintenance, not user actions. Business saves and
  session revocation use real DAO/API audit contracts. Retain their audit and custody history.
- Reset is optional and deliberately narrow. After Stop, only an explicit Reset with
  -ConfirmReset RESET-SHALEDEV-SAMPLE-FIELDS restores the two registered case descriptions
  and task titles. It does not delete accounts, cases, notes, audit, custody or other data.
  It refuses missing or inconsistent fixture roots. Do not run it on non-fixture work.
- C:\ShaleDev\private is scoped to the creating Windows account. DPAPI protects the
  generated SQL, signing and fixture secrets. The launcher passes them only to the child
  that needs them. Do not export, display or commit the directory. If DPAPI state is lost,
  recover under the original Windows account or explicitly reprovision a new lab. The
  initializer does not silently reset existing server passwords.
## Development adapters

These changes apply only on the private launcher classpath. The selected checkout supplies
its Maven target classes and dependency list. Always rebuild after changing checkouts or
source. Avoid running Maven in the same checkout while an application is running.

| Component | Local behavior |
|---|---|
| Launch.ps1 | Starts Java with an environment allowlist, private user home and profile paths, private update paths, synthetic login fields, local DPAPI-backed database and signing secrets, a fixed test cutover, loopback URLs, port 8080 and the prod Spring profile. The prod profile exercises normal bearer enforcement. The accelerated option changes only this API process. |
| DataSources | Compiles a private copy replacing the Azure certificate hostname pin with an exact encrypted ShaleDev URL check and loopback-only self-signed trust. No other connection URL passes. |
| LocalBoot | Requires JDK 21, rejects external Java connections, unexpected listener ports and child process execution. Checks the session service code source against the selected server target directory. Filters logs to event codes and diagnostics. Probe verifies both SQL identities and RLS. |
| DevWorkers and loopback.policy | Supply common-pool workers and loopback permissions for Java HTTP and SQL under the JDK 21 guard. Its deprecation warning is expected. This is not a native-code sandbox. |
| LocalInvalidations | An API-only Spring initializer registered through private META-INF/spring.factories substitutes the outbound InvalidationPublisher bean. Session hints contain only the public session UUID and tenant ID. Policy notifications are ignored. No session service, SQL or audit code is copied or rewritten. |
| SceneRouter and LocalHints | A private router copy starts the listener beside the real dispatcher and passes null instead of the live negotiation endpoint to the desktop bridge. Every 500 ms the listener checks for a matching hint and dispatches SESSION_INVALIDATED. The API remains authoritative. Hints grant no access. |
| DesktopUiUpdateLauncher | The existing local-recovery substitute reports no update, rejects installer launch and uses private attempt/lock paths. |
| DevDesktop | Delegates to MainApp, adds a DEVELOPMENT suffix, prefills synthetic credentials and optionally submits the real form once with Stay logged in. |
| FixtureHash and DevSmoke | Use the repository BCrypt dependency for seeding and the real CaseDao for the acceptance note and audit check. |

Production APIs, Azure SQL, cloud LiveBus, live MCP, external email, storage and updates are
outside this lab. The local guard is for trusted code only. Never enable integrations by
injecting real keys. The launcher ignores older private overlay directories.

## Regression and credential isolation

From the tools checkout in a dedicated PowerShell 7 process run the following after Init.
Stop services that use this checkout before compiling tests. Sign out Cedar assistant2 first.

~~~powershell
pwsh -NoProfile -File tools/local-dev/Test-AuthIsolation.ps1
pwsh -NoProfile -File build/test-role-output.ps1
pwsh -NoProfile -File build/test-session-revocation.ps1
~~~

The role suite exercises actual UserDetailService, adapter and DAO assignment, soft removal,
restoration, row versions and audit using rollback-only fixtures. The session suite retains
synthetic audit history. Neither suite needs production credentials or trigger changes.

Surefire and Failsafe forks exclude workstation signing, database and related configuration
variables. Boot tests supply synthetic properties and assert only presence or absence of
inherited settings. XML system-property listings are disabled. The isolation script supplies
a random parent-only marker and checks Maven output and reports without printing values.
Direct IDE launches, nonforked tests, other worktrees with older POMs, Python scripts and
the parent Maven process do not inherit these fork protections. Use a clean environment.
Never pass credentials through -D, JVM options, debug logs or command-line arguments.

- If the API is unavailable, inspect the sanitized Api.events and Desktop.events files.
  Never enable HTTP body logging or dump process environments. A managed process can be
  stopped after a failed start with Stop. Resolve port conflicts without killing unrelated
  processes. App and server must be launched from the same selected checkout.
