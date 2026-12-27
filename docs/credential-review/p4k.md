# P4K — Configuration and firm settings

The independent branch starts at 0ad47aec, which merged #2057. The pre-edit
test search returned 102 files. The source audit compared settings.fxml,
SettingsController, the contextual management launchers, ApiDesktop,
DirectoryClient, the route inventory and the implementing DAOs.

## Functional inventory and three-layer changes

| Existing workflow | Database and enforcement | API and client |
|---|---|---|
| Contact types, specialties and credential definitions | Contact mutation service, global overlays, versions and entity audit | Admin configuration handlers. Existing tabs, editors and profile launcher |
| Organization types | Organization mutation service with versioned lifecycle and audit | Admin handlers, original manager and contextual launcher |
| Practice areas, case status and ordering | Existing CaseDao and adapters, effective plus tenant snapshots, locked compare before write, ID-only audits | Separate admin catalogs and commands, Settings and case field managers |
| Required date meanings | Existing versioned semantic mappings and audit | Reuse P4H date types and editor. Add protected mapping list, save and reset |
| Due date policy | TaskPolicyConfigurationDao, versioned update and audit | Existing Optional, Warn and Required controls. Missing policy fails closed |
| Personal dictionary | UserDictionaryWordDao, owner and tenant scope, locked row ID check on removal | Session spelling checker and existing management window |
| Notification switches | UserPreferencesDao, fixed key map, compare owner snapshot and apply a batch in the request transaction | Original notification controls. Never accept a user ID or an arbitrary key |
| Already migrated | Reuse the existing persistence and API contracts | P4A appearance and dashboard settings, P4C/J grants and roles, P4E participant catalogs, P4G request fields and locations, P4H date configuration, P4I intake form and link types |

New operations use the authenticated directory boundary and the existing
receipt table. The server validates administrator access and rejects actor
or firm mismatches. A changed lookup catalog requires refresh. Personal
preference values and spelling words do not enter audit metadata. Audit
coverage and the storage prerequisite are documented in the
[architecture](../../architecture/system-overview.md) and
[deployment register](p4c.md). The generated inventory includes legacy
constructors and offline tooling. Its 304 routes include 32 new mappings.
The tracer still has nine unresolved references. Static counts cannot
establish desktop SQL isolation.

Workstation automatic update storage is machine-local. Connected apps
uses the web flow. Session administration, suggestion review and audit
browsing are separate workflows. No changes to those screens or to release
and signing behavior.

## Disposable acceptance

Only revision-2 ShaleDev_P4CDev was used, with the local API on loopback.
The fixture lacked policy rows, and the restricted runtime lacked DELETE
on UserDictionaryWords. Two synthetic firms were provisioned with the
existing database default. The prerequisite script was rehearsed in this
fixture. No production access or deployment.

* Windows JavaFX used the real API-only application with the SQL driver
  excluded and sockets restricted to loopback 8080. The guard counted zero
  forbidden connection attempts across the probes.
* An administrator opened dictionary, practice area, case status, contact
  classification, organization type and link type windows. The date mappings
  panel opened. Task policy and notification switches saved. A new process
  reloaded Optional. A second authenticated session then committed Warn while
  the editor had Required selected. The first save reported failure. An
  independent query confirmed Warn. A practice area and a contact type were
  each created, rendered and independently counted once.
* Non-admin Settings showed personal controls and no administrator rows.
  Cedar and Lumen each added a distinct dictionary word in JavaFX. Independent
  counts showed one owned and zero foreign fixture words per tenant.
* The committed PowerShell checks cover admin denials, configuration readback,
  changed payload rejection, exact replay, cross-tenant denial, stale edits,
  dictionary isolation and audit rows. They create disposable definitions.
  Run only in the guarded throwaway lab with its three pilot accounts.
* ApiSessionTest drops a POST response using an isolated HTTP server,
  rejects a changed retry, then checks that the retry URI and body match.
  Pending requests are held in memory. After process loss verify persisted
  state before resubmitting. Local UI probes are separate from automated
  HTTP tests. Contextual shortcut wiring, every overlay lifecycle and every
  date mapping mutation were not separately exercised in JavaFX.

## Verification

Run from the repository root. The Maven suites used an isolated source
archive. The focused commands cover the transport, mutation audits, policy,
directory, Settings and editor contracts. Counts overlap across runs.

```powershell
mvn -o -B -pl shale-desktop -am '-Dtest=ApiSessionTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
mvn -o -B -fae -pl shale-desktop,shale-server -am '-Dtest=ConfigurationControllerTest,EntityActionAuditEventTest,TaskPolicyConfigurationContractTest,SettingsTaskPolicyAdministrationTest,UserDictionarySessionTest,OrganizationTypeMutationContractTest,SettingsCaseDateSemanticRoleAdministrationTest,SettingsControllerLifecycleTest,SettingsDirectoryContractTest,SettingsFxmlLoadTest,SettingsNotificationAuditSemanticControlTest,PracticeAreaManagementMigrationTest,CaseStatusManagementContractTest,ContactClassificationManagementContractTest,OrganizationTypeManagementContractTest,UserDictionaryMigrationContractTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
python -B build/test-selection/select_tests.py --base 0ad47aec --head HEAD > target/p4kplan.json
$opts=(Get-Content target/p4kplan.json -Raw | ConvertFrom-Json).selected_maven_args
mvn -o -B @opts
mvn -o -B test
./docs/credential-review/p4k-test.ps1
python -B -m unittest discover -s build/scripts -p test_credential_guard.py
python -B -m unittest discover -s build/sql-output -p test_output.py
python -B build/sql-output/check.py
git diff --check 0ad47aec
```

Transport passed 5/5. The other focused run passed 67/71. Four unrelated
source assertions failed. In a clean archive of 0ad47aec the original test
classes were recompiled and their seven methods invoked, reproducing the
same four failures and three passes. No tests were weakened.

* OrganizationTypeManagementContractTest line 23 expects an explicit
  Manage actionText attribute. The shared control supplies its default.
* SettingsNotificationAuditSemanticControlTest lines 23, 31 and 56 expect
  a specific primary-button count, a standalone audit button in FXML and
  the old user management styling. Track these under legacy Settings
  presentation maintenance.

P0 passed 15/15. SQL OUTPUT passed 7/7, with zero findings at 74 sites.
Affected passed 294/294. Critical passed 294/294. Git diff checks passed.

Recommend integration staging once the SQL prerequisites have been reviewed
and verified. Include macOS, contextual managers and the remaining lifecycle
and mapping interactions in staging. No production rollout is implied.

## P4B compatibility correction

The original P4K prerequisite changed the exact catalog text fingerprint.
The installed P4B procedure rejected it with 51002. An authenticated create
returned HTTP 503. Follow the [mandatory order](p4c.md) even when P4B is
already installed. The new procedure checks the two reviewed exact definitions
and retains the original index, trust, replication, digest and request checks.

Disposable revision-2 SQL Express verification used shared memory only.
The original P4B SQL regression rejected 15 incompatible contracts and passed
three receipt checks. The same checks passed against the combined fixture
with only the lab database guard retargeted. Applying corrected P4K first with
the old procedure rolled back. The updated P4B script also repaired validation
on an already extended fixture without recreating the constraint.

* Run `./docs/credential-review/p4k-replay-test.ps1` on the original local
  ShaleDev_P4BDev shape. It applies both migrations twice inside an outer
  transaction, checks restricted execution and rejects an extra allowed
  entity before verifying restoration of the original schema.
* Run `./docs/credential-review/p4k-task-test.ps1` against the combined
  ShaleDev_P4CDev loopback fixture. It creates synthetic data. Creation,
  edit, completion and note each replayed with one receipt. Changed creation
  and note payloads returned 409. Readback verified the edit, completion
  and one note. Practice area creation recorded one CREATED audit.
* The focused Maven command in [P4B](p4b.md) with `-fae` and
  `ConfigurationControllerTest` added passed 135 tests.
  `mvn -o -B test` passed 294. No runtime application changes.
