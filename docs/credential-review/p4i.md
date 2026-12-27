# P4I — Cases, intake, Details and lifecycle

Base a37bade7 contains PR #2055. See the [screen tracker](p4a.md), [deployment register](p4c.md#p4i-cases-intake-details-and-lifecycle) and [lifecycle audit contract](../../architecture/case-deletion-restoration.md).

## Execution paths

The authenticated workspace loads the existing cases.fxml, new-intake.fxml and CaseController. CaseManagement and the DirectoryClient adapter call typed operations under /api/workspace/directory/management. They use the same authenticated session, tenant-bound connection and restricted runtime as the P4D directory. Legacy injection remains for legacy callers. No desktop SQL pool or database configuration was used by the tested workspace.

| Workflow | API boundary and checks |
| --- | --- |
| Directory | CaseSummaryDao drives status filters, sort, 100-row pages, counts, card dates and export. The context menu routes task creation to the task editor, and number copy and notes to case operations. |
| Intake | CaseDao supplies existing lookup rows, duplicate matching, generated case number, separate creation and locked merge. The server validates the actor, tenant, required fields and lookup IDs. A merge filling a blank description checks CASE_OVERVIEW_EDIT. Form layout changes require an administrator. Intake receives confirmation keys without granting access to policy administration. |
| Details | The editor retains its opening row version. The server checks it under lock and verifies the baseline status. Changes to name, number, description, practice area or status require CASE_OVERVIEW_EDIT. The existing status picker uses the overview operation. Other Details fields use the existing Details DAO. |
| Dates | The nine-slot aggregate carries unchanged, create, update and clear explicitly. The server supplies identity, validates the aggregate and calls the DAO with the receipt transaction connection. |
| Links and summary | Existing adapter operations handle types, ordering, primary link, contact associations, sharing, row versions and deletion. The server projects summary data. Local HTML and PDF renderers remain in place. |
| Lifecycle | Delete and restore enforce administrator or attorney eligibility. Deleted search results remain administrator-only. Both use the original audit and timeline operations. |

Each request receipt is scoped to tenant, actor and request ID with a payload digest. Desktop retry state is in memory. Keep the same document and submit the unchanged command to reconcile an interrupted save. Reopening after process loss requires checking server state before resubmission. Retained legacy projection counts do not measure UI readiness. Static trace yielded 69 roots, 248 mappings (39 in this controller) and 1,014 entries, including 771 desktop, 115 unresolved, 112 API and 16 HTTP bindings. Nine compiler-resolution diagnostics remain in the trace.

## Disposable acceptance

Windows, local loopback API and revision-2 ShaleDev_P4CDev only. JavaFX lab processes ran without the SQL driver, with a connection guard allowing the loopback API. The successful flows had zero blocked SQL attempts. These local probes are separate from the committed HTTP checks.

* The employee opened Cases in Light mode. The fixture had 1,638 active cases before test writes. The first page displayed 100 cards and a search reduced the result to one. The card opened the existing workspace.
* An employee filled New Intake, used the practice area picker and submitted a case. Repeating intake offered Merge Into Existing Case and returned to the original case. The employee opened Links and Details, edited Summary in the expanded rich-text control and applied it. Independent API reads matched the UI.
* The administrator deleted the synthetic case in Dark mode, returned to Cases, searched and confirmed Restore Case. The restored record retained the summary. The independent SQL check counted two lifecycle audit rows.
* A separate administrator session committed an edit while the employee's summary editor was open. The administrator's version survived the stale submission, both on screen and in a separate read. The HTTP suite independently requires a conflict on stale details.
* With the summary dialog open the test stopped the local API, observed the draft during interruption and again after restart, waited for the same workspace to recover and saved. The updated summary persisted on screen and through HTTP. A different probe that injected a JVM SecurityException instead of stopping the API retained the draft but did not persist the save. Do not count that fault mode as passed.
* The embedded Date of Injury picker saved February 29, 2028. The displayed field and the authoritative snapshot reflected the new occurrence. The first implementation tried to open a nested transaction and returned 409. The enlisted overload fixed this.
* Lumen's own case profile returned HTTP 200 with tenant 2. A Cedar case read from Lumen was denied. The P4G HTTP 500 did not recur with the P4H fixture defaults in place. No broader production inference follows.

Run `./docs/credential-review/p4i-test.ps1` only with the disposable revision-2 lab API on loopback port 8080, Cedar pilots 13 and 15, Lumen pilot, seeded defaults, lookup rows, existing intake configuration and SQL Express fixture described in [P4H](p4h.md). The test creates data. It checks grid and lookup reads, admin configuration access, tenant boundaries, creation and duplicate resolution, receipt replay and payload mismatch, shared primary link creation and deletion, embedded date create/update/clear and stale absence, summary and Details edits, stale writes and lifecycle audit counts. Discard the lab copy after testing.

## Regression commands

Selections overlap. Focused data, UI and server coverage ran 51 tests. After switching to the enlisted date overload, the 11 server tests and the database exercise were repeated. The selector covers core, data, UI, desktop and API dependencies. The critical reactor covers shared authentication and existing application contracts.

```powershell
mvn -o -B -fae -pl shale-desktop,shale-server -am '-Dtest=CaseManagementControllerTest,CaseProfileControllerTest,DirectoryControllerTest,CalendarWorkspaceControllerTest,CaseLinksPhase551PrimaryCreateTest,CaseLinkUrlNormalizationTest,NewIntakeAuthoritativeDateRegressionTest,NewIntakeControllerCaseNameTest,NewIntakeControllerConnectivityPreflightTest,NewIntakeControllerLocalFallbackSerializationTest,CaseDaoCaseDetailQueryTest,CaseDaoCaseOverviewPrimaryLegalAssistantQueryTest,CaseDaoCaseStatusMappingTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
mvn -o -B -pl shale-server -am '-Dtest=CaseManagementControllerTest,CalendarWorkspaceControllerTest,CaseProfileControllerTest,DirectoryControllerTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
python -B build/test-selection/select_tests.py --base a37bade7 --head HEAD >target/p4iplan.json
$opts=(Get-Content target/p4iplan.json -Raw | ConvertFrom-Json).selected_maven_args
mvn -o -B @opts
mvn -o -B test
python -B -m unittest discover -s build/scripts -p test_credential_guard.py
python -B -m unittest discover -s build/sql-output -p test_output.py
python -B build/sql-output/check.py
git diff --check a37bade7
```

Affected 268 passed. Critical 294 passed. P0 passed 15 tests and SQL OUTPUT passed seven tests with zero findings across 74 sites.

## Staging

Recommend integration staging after the register checks. No production access or deployment. Exercise macOS, larger exports and high-cardinality intake pickers, summary file rendering, concurrent paging, case-link ordering and editing, administrator layout changes and crash recovery before release. Export and selector responses still materialize full collections. Pagination inherits the legacy grid ordering and does not promise a snapshot across concurrent writes. No claim of exhaustive control parity or removal of all historical SQL source paths.
