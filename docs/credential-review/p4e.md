# P4E — Case Parties and case team

Base ec7e159a includes PR #2051. The [tracker](p4a.md), [operator register](p4c.md) and [domain design](../../architecture/participant-migration.md) cover the cutover. Use only the matching revision-2 API/desktop pair. There is no new database migration.

## Functional contract

| Workflow | Existing authority and desktop path |
| --- | --- |
| Parties, current and removed | CaseDao history projection and PartyAssignmentDao entries feed ParticipantGroups with the existing filters, group keys, badges and removal/restoration controls. A refresh preserves valid filters, grouping and collapsed keys. |
| Employees and team | CaseTeamMembershipDao supplies active and removed membership. TeamEditorDialog retains its opening snapshot, row versions, roleless members, protected roles and restore behavior. |
| Primary assignments | Eligible attorney list still uses Users.is_attorney. Assistant choices use the tenant employee list. The dedicated responsibility writer checks expected holder and preserves the single-seat constraints. |
| External assignments | Existing editor uses the same five-match search and explicit contact or organization creation. Participation carries a default side and optional per-role overrides. Directory organization references are separate. |
| Settings | Current administrators manage case team definitions, party roles and affiliations. No change to firm-wide employee roles or CASE_OVERVIEW_EDIT. |
| Safety | The API supplies the authenticated actor and tenant to every DAO. Existing domain checks govern case participation. P4D receipts, enlisted audit and the final session fence cover writes. Replaying a request with a different payload conflicts. |

The participant projection is case-scoped. It includes the case history and tenant employee choices required by the existing editors. It does not download an entire external directory. Existing legacy DAO callers remain in source. The static inventory has 69 roots, 141 API mappings and 1,011 entries with nine unresolved compiler diagnostics. Those counts cannot prove driver-free execution.

## Local evidence

Disposable Windows SQL Express fixture ShaleDev_P4CDev, converted revision 2. The first read failed because the restricted role lacked assignment access. Applied only the documented assignment and history grants in that lab. Operator preflight should check those grants and the existing effective-role and active views before enabling the migrated desktop. Do not distribute credentials or extend desktop SQL privileges.

* JavaFX with the SQL driver removed and connections restricted to the loopback API. Search → case card → Parties → Add Party → choose a contact, affiliation and role → Save → Expand all showed the saved participant. Independent SQL confirmed a single parent and assignment. Team editor search, Enter and Save added a roleless user who appeared in the refreshed team. Both runs logged out with zero blocked connection attempts.
* [Integration script](p4e-test.ps1) exercises real HTTP and SQL, including cross-tenant denial, spoofed actor and tenant fields, admin-only lookup changes, stale writes, replay mismatch, external add/edit/remove/restore, multiple roles with inheritance and override, roleless membership removal and restoration, both primary reassignments and return, role configuration, audit and receipt failure rollback. Each run leaves synthetic records in a disposable copy. Never run on a shared database.
* For the optional interrupted-response check, generate the local launcher with `python -B docs/credential-review/p4d-barrier.py`. Use only its generated Barrier.ps1 with the isolated copy and loopback API. Stop other clients before starting the script. The test-only copy waits after commit. No barrier is packaged.

* Dark theme, driver-free JavaFX. The saved contact remained visible through a case refresh. Selecting an organization opened its role picker. An administrator opened populated Case Team Roles, Case Party Roles and Case Affiliations settings, closed them, returned to My Shale and opened the case and Parties. No blocked desktop connections.
* Separate baseline observation. Changing themes from Settings rebuilds the shell with global search disabled until My Shale is reopened. Reproduced on unchanged bb631664 desktop classes (same source tree as ec7e159a). Returning to My Shale re-enabled the control. Defer to shell work.

## Verification commands

* `mvn -o -B -pl shale-server,shale-desktop -am '-Dtest=ParticipantControllerTest,DirectoryControllerTest,CaseProfileControllerTest,CaseTeamRoleDefinitionContractTest,CaseTeamMemberRolesPhase2ContractTest,PartyAssignmentContractTest,PartyAssignmentsTest,CaseTeamEditorStateTest,ParticipantGroupsTest,SettingsCaseTeamRoleAdministrationTest,CaseTeamRoleManagementContractTest,PartyWindowPhase8FPresentationContractTest,RequestedFromWorkflowDialogTest,CaseDaoResponsibleAttorneyEligibilityTest,CaseTeamCardStylesTest,ParticipantReadinessTest,DesktopWriteFenceTest' '-Dsurefire.failIfNoSpecifiedTests=false' test` — 68 passed. Controller/replay, eligibility, membership, role administration, party rendering, readiness and session tests cover the changed adapters, participant projection, service delegation and UI callers.
* `python -B build/test-selection/select_tests.py --base ec7e159a --head HEAD --plan-output target/p4eplan.json --output target/sel.md` on implementation bf18d419, then `mvn -o -B @opts` using the selected Maven arguments — 267 passed. `mvn -o -B test` — 294 critical passed. Suite totals overlap. The optional historical all-tests profile was not run.
* `python -B -m unittest discover -s build/scripts -p test_credential_guard.py` — 15 passed. `python -B -m unittest discover -s build/sql-output -p test_output.py` — seven passed. `python -B build/sql-output/check.py` — zero findings at 74 sites.
* `./docs/credential-review/p4e-test.ps1 -Barrier` — passed, including cancellation after an independently visible commit and exactly one corresponding audit after replay. Requires disposable Cedar and Lumen fixture users, the LoadFixture organization batch, the existing case 3 and available synthetic case-team candidates. This also creates and removes a temporary receipt failure trigger in the guarded test database. Run exclusively.
* `git diff --check ec7e159a` — clean. Inventory generation excluded compiler-generated constructors that incorrectly matched adjacent endpoint annotations. No endpoint was removed.

## Staging recommendation

Proceed to integration staging after the register checks. No confirmed blocker remains in the tested migration. Review the existing employee-list and case-history projection on unusually large firms and cases during staging. The API query scope is the same as the legacy editor. No new employment model, role policy or primary-seat rules.

The Windows driver-free runs exercised adding an existing contact to the case, a team save, catalog browsing and organization selection. API tests exercised additional write paths. No claim of exhaustive JavaFX interaction with every control, independent macOS sign-off, production-scale testing or replay after process termination. The migration does not enable unrelated case editors.
