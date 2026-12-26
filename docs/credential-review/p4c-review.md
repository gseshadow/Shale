# P4C follow-up review

**Historical test record before role permissions.** [Current P4C policy and acceptance](p4c-role-acceptance.md) supersedes the membership-based edit matrix, policy hold and outstanding checklist below.

**Hold staging.** This review supersedes the initial P4C measurements. See the [dependency map and 1.1.140 register](p4c.md) and [screen tracker](p4a.md). All evidence is local Windows testing with a disposable revision-2 copy. No production comparison was made.

## Read and write policy

The [architecture](../architecture/ai-integration-and-mcp.md#L1613) explicitly includes unassigned cases in same-tenant reads. CaseSummaryDao.readMinimizedCaseOverview verifies the actor, calls selectMinimized with assignedOnly false, and audits before commit. CaseDao.getOverview and getDetail do not require a case assignment. The isolated Cases table had the tenant predicate sec.fn_FilterByTenant(ShaleClientId). This does not establish mutation rights. My Cases remains an assigned dashboard.

The five original CaseController field dialogs use saveCoreOverviewField, saveStatusField and savePracticeAreaField. Their DAO operations are scoped through the database session and tenant, with no membership, attorney or custom-role test identified. The administrator check for Overview configuration covers configuration, a different operation. The full legacy UI being able to write does not settle whether unassigned writes are intended. The draft keeps its existing conservative member/admin write rule pending an explicit owner decision. This **can deny legacy edits**. Do not treat it as a verified business rule.

| Active employee in case tenant | Overview read | Five field edits in draft | Evidence |
|---|---|---|---|
| Administrator, assigned or unassigned | yes | yes | unassigned read exercised, edit branch inspected |
| Assigned attorney or legal assistant | yes | yes | no professional-title branch |
| Restricted employee with active membership | yes | yes | synthetic field changes and conflict checks |
| Unassigned or former member | yes | no | unassigned read and membership removal between read and save. HTTP 403 on edit and full task list |
| Firm-wide and custom role holders | yes | membership or admin still required | no specific grant located for these five fields. Verify firm policy |
| Inactive, removed, deleted or foreign tenant | no | no | active user predicates and authenticated session. Cross-tenant rejection tested separately |

Task creation and the case-wide task list require active membership or admin. P4B retains independent creator and assignee rights for individual tasks. Losing a case assignment must not be interpreted as revoking independent task rights. The list read currently takes an update lock on the case, a possible source of contention.

| Operation | Server check after authorization and version comparison |
|---|---|
| Name | nonblank trimmed value and changed stored name |
| Number | non-null trimmed value and changed stored number |
| Description | exact changed value, existing PHI audit and timeline |
| Status | active non-deleted tenant status, changed primary, timeline |
| Practice area | tenant list plus DAO active and non-deleted validation, changed selection and timeline |

All five synthetic mutations returned 204, their stale retries returned 409 and repeating the stored value with a fresh version returned 409. The server rereads the value and version before committing CASE audit. Separate disposable AFTER INSERT failures on CaseTimelineEvents and EntityActionAuditLog produced 500 and left the case version unchanged. Both fault triggers were dropped. In a separate request the caller discarded the response after observing commit. Retrying the original version returned 409, the description matched, and the audit count increased once. This is conflict-based reconciliation, without a replay receipt for Overview. Verify ambiguous save UX with a real transport break.

## Application tests

The JavaFX probes removed the SQL driver and application.properties and denied connections outside the loopback API. No prohibited attempts were observed. They dispatched primary mouse events to visible CaseCard and TaskCard nodes and activated JavaFX controls. They did not call navigation callbacks directly. This is in-process JavaFX automation, without native mouse hit-testing.

* My Cases card opened Overview. Tasks, Next, Previous, task detail, its related case card and Back ran through real controls. The related card referred to the already-open case.
* Two independent desktop processes opened the same case. The reader observed the writer's title edit and incomplete count change from 1,638 to 1,637. The fixture timeline confirmed title, assignment, removal, status and completion. Show Completed and repeated Next reached the edited task on the last page. Mark Incomplete and Save reopened it, verified in SQL. The first P4C run verified creation.
* With the HTTP idle timeout shortened, connections were denied across the accelerated bearer expiry. The workspace gated, the original case returned, and saving the retained number after recovery changed the SQL row. The previous administrative revoke test closed a live editor. A request deliberately held across revocation or employee switch was not exercised.

| Current synthetic API render | Overview | Tasks |
|---|---|---|
| Light | [Overview](../previews/p4c-paged-light-overview.png) | [Tasks](../previews/p4c-paged-light-tasks.png) |
| Dark | [Overview](../previews/p4c-paged-dark-overview.png) | [Tasks](../previews/p4c-paged-dark-tasks.png) |

These are API renders. The legacy SQL desktop was not connected. A paired legacy reference and field-by-field visual and data parity remain open. Check header, summary and description, role and multiple-primary presentation, team and party labels, links, indicators, counts, dates, confirmations, recent updates and task activity. The fixture has intake, injury and limitations occurrences with three selected values. It does not cover every deadline or a pending role confirmation.

## Size and timing

The Overview GET no longer loads task activity or rows. GET /api/workspace/cases/{id}/tasks runs scoped counts and SQL OFFSET/FETCH with a stable ID tie-breaker and 32 rows. It includes up to 50 recent activity events, batch assignments and card dates. Page offsets clamp after deletions. Count and rows share a transaction. Separate page requests can move under concurrent changes. An unaligned offset returned 400. With 1,640 active tasks the first page contained 32 rows in 38,697 bytes, the final page eight in 19,307. The old transfer was about 822 KB for 1,018 tasks.

Overview preflights team, parties, dates, status history and two lookup lists. Oversized sections are withheld with a warning. A case containing 1,510 dates returned HTTP 200 with dates marked oversized. This preserves access to the case but does not provide a way to browse those omitted rows. Preflight counts may race subsequent queries. Final collection checks remain. Individual assignee fan-out, card date selection and activity history browsing still need work. HTTP 403, 404, 413 and invalid requests stop automatic document retry. Network interruptions retry. Reselect via navigation to try a stopped document again.

Loopback measurements with a fresh HttpClient and an already-running API follow. Headers include server work, database time and connection overhead. Body timings include client buffering.

| Request | Bytes | To headers ms | Remaining body ms |
|---|---:|---:|---:|
| Overview first | 11511 | 58.24 | 4.50 |
| Task page first | 38474 | 20.37 | 1.59 |
| Overview repeated | 11511 | 29.79 | 0.10 |
| Task page repeated | 38474 | 18.40 | 0.26 |

Each foreground refresh requests one projection plus session checks and workspace traffic. These measurements do not isolate server versus DB or explain the entire earlier 1,159 ms JavaFX opening. Re-measure FXML construction, CSS/layout and owner verification before optimizing. Static inventory has 290 desktop entries, 104 API routes, 69 roots and nine compiler resolution diagnostics.

## Tests and residual risks

Focused 148, affected 313 and critical 294 passed. Credential guard 15, SQL OUTPUT 7, SQL confinement 6 and deployment binding 5 passed. SQL replay rejected 15 invalid definitions and passed three receipt checks.

All six previously failing data contracts now pass. Two inspected the delegating overload instead of the bounded board query. Report assertions assumed different spacing. Paging expected a no-argument boundary-date helper. Overview selection now checks explicit global key families. The lifecycle contract now distinguishes type administration from editing a single occurrence. These were source assertions. No date business rules were changed. The expanded data run reported 386 tests with one skipped.

The expanded UI run reported 14 failures in 321 tests. Comparing test names with an independent archive of 4365ef81 yielded identical failures, including the toolbar CSS timeout. They cover tort notice presentation, team card styling, associated-case and date cards, date management and sections, intake header, link sharing and case styling. They matter for appearance parity and remain unresolved.

Before staging, resolve the write policy, validate all role combinations, run the outstanding parity matrix and compare independent conflicting editors and pending-request invalidation. Follow with role-aware date confirmation and bounded secondary collection browsing.
