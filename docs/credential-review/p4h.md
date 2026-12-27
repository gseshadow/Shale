# P4H — Calendar and deadlines

Base e7e59af9 incorporates #2054. See [case-date architecture](../../architecture/case-date-calendar-unification.md), [screen tracker](p4a.md) and [deployment register](p4c.md#p4h-calendar-and-deadlines).

## What changed

Calendar, the employee schedule, the case Calendar and Dates sections and their existing dialogs use the authenticated workspace. Search and notification actions can open calendar events. The profile schedule is the original user.fxml section. Other employee-profile operations remain separate. Existing dashboard task, SOL, notice and employee-feed projections continue through the dashboard API.

The desktop sends the same local date/time fields and half-open feed boundaries. The same DAOs own overlap, date-only values, case-date selection, task deadlines and employee schedule filtering. No new timezone conversion, recurrence calculation, reminder worker, or assignment rule. The feed includes projected tasks and case dates. Manual event writes cannot mutate those sources. Date confirmations reuse the case-profile endpoint. The server rechecks the actor, tenant, assignment and row versions. Assignment notifications use the existing durable event key. The calendar layer preference is allowlisted as a boolean.

## Disposable Windows evidence

Testing used the local revision-2 ShaleDev_P4CDev copy, isolated loopback API and synthetic Cedar and Lumen logins. No production or employee environment was used. The first fixture lacked CASE_CARD in Cedar and both presentation defaults in Lumen. The Lumen case-profile 500 observed in P4G cleared after seeding the missing fixture defaults. Do not infer a deployed data defect. Verify the original presentation migration for every firm.

* Actual JavaFX ran with no packaged SQL configuration, no JDBC driver and a loopback-only connection guard. Zero blocked connection attempts in the successful runs. The Calendar week changed from Dec 20–26 to Dec 27–Jan 2 and back. New Event, type selection, Save, card activation, editing and confirmed Delete were exercised. The final card disappeared. SQL showed one creation, two changes and one deletion audit.
* Two separately authenticated desktop processes opened the same event before either saved. Each editor had to observe the original title before the save barrier opened. The first edit persisted with one change audit. The second showed a save error and kept its draft. The API test separately required a 409 on stale edit and deletion.
* With a third draft open, the isolated API stopped. The draft persisted until the same authenticated shell recovered. Save after restart persisted the exact draft. This covers connection loss within a live document. Process loss and manual resubmission after restart are separate risks.
* The case Dates dialog saved a custom deadline on February 29, 2028. The administrator confirmed a pending date through its actual button. A stale confirmation action seen in the first run was fixed by reloading the open section. Repetition reduced the pending control count from three to two. Lumen showed its own date, no Cedar test labels and no administrator confirmation action. The employee profile schedule rendered 27 agenda nodes before and after Refresh.
* `./docs/credential-review/p4h-test.ps1 -Barrier` exercised signed-in HTTP against the restricted runtime and independent SQL checks. It verified creation, exact replay, changed-payload refusal, assignment notice, leap-day lower and upper bounds, edit and delete, cross-tenant denial, deadline creation, role requirement and confirmation, stale dates, removal, restore, presentation order and administrator-only replacement. Cancellation after a separately observed commit replayed with exactly one creation audit. The test uses the lab-only P4D barrier launcher and exclusive use of the disposable copy. It creates synthetic data. It needs Cedar case 1, manual type 1, pilot users 13 and 15, the Lumen pilot, ADMIN definition and seeded CASE_CARD/CASE_OVERVIEW configurations.
* Rehearsed p4h.sql twice, checked both EXECUTE grants and repeated the integration test. No runtime table DELETE grant was added. The JavaFX probes are local lab tooling. The repeatable HTTP and database checks are committed.

* Final parallel JavaFX checks exercised day, month, five-day and week ranges and Search → Case → Calendar. Hiding the case date layer changed the agenda node count from 1,693 to 1,688. Dates then displayed 12 cards. Both processes logged out with zero connection blocks.

## Regression

Focused 31, affected 286 and critical 294 passed (overlapping selections). P0 passed 15 tests. SQL OUTPUT passed seven tests and checked 74 sites with zero findings.

The broader Calendar, CaseDate, CaseDeadline and Confirmation selection passed 314 of 320 with six failures also present on e7e59af9. Keep these separate follow-ups for the owners of the original UI and source contracts. No assertions were relaxed.

| Contract | Follow-up |
| --- | --- |
| CaseDeadlineIdentityCutoverContractTest | Legacy summary query identity assertions |
| CalendarEventCardVisualPolishTest | Shared card CSS cue |
| CalendarSemanticControlMigrationTest | New Event button markup |
| CaseDateAssociatedCaseDataPathContractTest | Associated-case dialog construction |
| CaseDateTypeManagementContractTest | Administrator visibility source assertion |
| CaseDatesPhase2CArchitectureTest | Case section pane list |

The initial migration also broke CaseCalendarSynchronizationRetirementContractTest. Restored the original audited transaction boundary and removed the retired pairing reference before repeating verification.

## Remaining desktop SQL by workflow

Regenerated inventory covers 69 roots and 209 mappings including Materials requests. Its 1,013 entries include 771 desktop, 125 unresolved, 101 API and 16 HTTP bindings. Nine compiler resolution diagnostics remain. Retained legacy paths inflate desktop counts. Use the [functional tracker](p4a.md) for migration planning.

* Cases — full directory, intake and duplicate resolution, coupled Details editor including embedded dates, lifecycle and link editing/sharing, remaining summary and deletion commands.
* People — complete employee profiles, directory administration, assignments and firm role definitions. The schedule and Edit Case Overview grant are already API-backed.
* Configuration — contact and organization definitions, task defaults and policy, forms, dictionaries, review and other firm lookups.
* Reporting — audit history and specialist drill-downs outside the migrated case timeline.
* Administration — review remaining legacy session and release tools separately from existing API session endpoints and update enforcement. Closed destinations still need wiring and verification.

## Recommendation

Proceed to integration staging after [deployment prerequisites](p4c.md#p4h-calendar-and-deadlines). Retest macOS, production-sized selectors and case date lists, wider time zones and DST, unattended reminder delivery and crash recovery before release. No change to legacy recurrence or reminder behavior was intended. The local runs establish only the scenarios listed above.
