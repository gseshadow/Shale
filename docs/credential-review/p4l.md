# P4L Reporting and audit history

Base 8797604a includes #2058. The desktop inventory identified one Reports
surface (active case status), its pie-slice case list, workbook actions on
both surfaces, and Settings > Audit Log. Existing case status, timeline,
custody and request history already have feature-specific API paths.
No additional specialist report or independent audit export was found.

## Contract and audit review

* POST workspace/directory/report/cases uses the session employee and firm.
  Existing employee access, status lookup including inactive definitions,
  intake-date boundaries, DAO ordering, selected status order and full export
  remain. Only tenant-visible statuses are accepted. Drill-down takes one.
  The original JavaFX table, chart, dialogs, sorting and workbook writer remain.
* The server appends Case.Report.Export (READ, Reports.Export) in the same
  transaction before returning an export. This records retrieval even if local
  file creation fails. No new event type for aggregate browsing, case drill-down
  or viewing the audit log was introduced. The legacy routes did not record
  those reads separately. The administrative read constraint is a closed set.
* POST workspace/directory/report/history checks current administrator access
  before employee lookup or audit queries. PHI old/new values never cross the
  boundary. Entity activity uses the existing safe metadata projection. Keep
  the legacy limit of 500 per source and newest 500 combined, local display
  zone, actor and date filters, PHI-only filters and mode switching. There was
  no next-page action. Activity refresh follows workspace polling using applied
  filters. Session and view guards discard obsolete responses.
* No schema change. See the [deployment register](p4c.md). The static inventory
  includes legacy constructors for compatibility. Its 306 API bindings and
  nine existing trace resolution errors are separate from runtime acceptance.

## Disposable revision-2 ShaleDev checks

On local SQLEXPRESS ShaleDev_P4CDev with the loopback test API, run
`./docs/credential-review/p4l-test.ps1`. The script uses the two fixture firms,
checks invalid statuses, filtered results, disjoint case IDs, audit filters,
export read attribution, and 403 for both ordinary employees in every mode.
A local test-only comparison repeated the original CaseSummaryDao calls
against the same fixture and compared ordered Java records before serialization.
Eight statuses, 11 first-slice details, 13 total export rows, second-firm
details and the empty 2200-01-01 lower bound matched their respective queries.

Windows JavaFX acceptance used a loopback-only process without mssql-jdbc.
Light employee opened Reports and had no audit action. Dark administrator
opened Reports, applied the future filter (two slices to zero), restored both
with Show All, clicked a slice (11 rows), and used Export. The local probe
supplied only the save destination instead of opening the OS picker. Workbook
ZIP integrity passed and sheet one had 14 rows including the header. The
probe emitted an ERROR marker during export. A standalone run of the
unchanged writer on the same test classpath reproduced a missing Log4j
provider diagnostic and exited successfully. Native chooser, cell-level workbook comparison, individual slice export,
macOS and production-scale memory usage remain unverified. Complete export
materializes all matching details as in the existing workflow.

Settings opened Audit Log. All, Entity Activity and PHI Audit each displayed
500 rows. Applying the Case.Report.Export field filter displayed three after
repeated runs. Logout returned to login. Zero blocked SQL attempts.
Test instrumentation and synthetic workbooks are excluded from Git.

## Regression evidence

* `python -B build/test-selection/select_tests.py --base 8797604a --head HEAD`
  on implementation c3402cbd and offline Maven selected arguments passed 272.
  `mvn -o -B test` passed 294 critical tests.
* `python -B -m unittest discover -s build/scripts -p test_credential_guard.py`
  passed 15. `python -B -m unittest discover -s build/sql-output -p test_output.py`
  passed seven. `python -B build/sql-output/check.py` found zero issues at 74 sites.
* Run p4b-replay-test.sql scoped to the disposable database (15 incompatible
  contracts rejected and three receipt checks passed), then
  `./docs/credential-review/p4k-task-test.ps1`. Create, save, complete and note
  replay, receipts and practice area auditing passed.
* Focused command (run the data migration contract separately to allow
  downstream tests to execute after its failure)

```
mvn -o -B -fae -pl shale-desktop,shale-server -am '-Dtest=ReportingControllerTest,CompleteExportContractTest,AuditLogViewerEntityTypeTest,ReportsSemanticControlMigrationTest,ReportsControllerLifecycleTest,FunctionalSurfaceContractTest,LiveUpdatePhase63SourceContractTest,AdministrativeReadAuditEventTest,SettingsNotificationAuditSemanticControlTest,EntityActionAuditEventTest,ApplicationInstanceAdminReadDaoContractTest,UserSessionMigrationContractTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
mvn -o -B -pl shale-data -am -Dtest=AdministrativeReadAuditMigrationContractTest -Dsurefire.failIfNoSpecifiedTests=false test
```

50 of 58 distinct focused tests passed, including both new server tests,
report lifecycle, report controls, complete export and audit entity labels.
All eight failures reproduced on unchanged 8797604a using the same Maven
selectors. No tests or unrelated workflows changed.

| Existing contract | Failures | Follow-up |
|---|---:|---|
| AdministrativeReadAuditMigrationContractTest | 1 | SQL verifier comment differs from literal expected 33504 |
| FunctionalSurfaceContractTest | 3 | Shared header, case and team FXML styling |
| LiveUpdatePhase63SourceContractTest | 1 | Settings source assertion at line 48 |
| SettingsNotificationAuditSemanticControlTest | 3 | Legacy static button markup, notification styling and user management controls |

Recommend integration staging. Confirm native workbook handoff and real-world
volume in staging before considering release.
