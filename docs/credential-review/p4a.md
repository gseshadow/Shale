# P4A dashboard inventory

Pre-implementation trace from 40b94212. The P3 shell has no dashboard data. The legacy root is SceneManager.createMyShaleView → my-shale.fxml → MyShaleController. Inject dependencies before initialize, which installs controls, listeners and progressive refresh.

| Surface | Existing data and local behavior | Migration boundary |
|---|---|---|
| Overview and My Tasks | TaskDao assigned-to-me / created-by-me queries, due sort, completed toggle, active priorities and statuses, batch assignees, selected case dates | One scoped snapshot per requested source/sort/completion state. Retain local priority, case, status, text filters, counters, board/grid, clear filters and task buckets |
| My Cases | CaseDao statuses, CaseSummaryDao active assignment projection and selected card dates | Retain sort, search, status, summary drilldown, deadline windows, radar and cards |
| Recent activity | Ten recent assigned case updates plus local task activity, merged and capped in controller | Reuse original merge and tie ordering |
| Important dates | Local today through day 30 inclusive. Open tasks, SOL and tort notice. Calendar is a TODO, no existing dashboard event rows | Extend via CalendarFeedDao user schedule, local midnight to exclusive day 31. No timezone conversion |
| Notifications | NotificationCenterService local newest-first list, unread badge and center | P3 scoped count and page, route to existing API center |
| Preferences | UserPreferencesDao sort, completed, priority, case, lane order. UserBoardLanePreferencesDao CASE pin and collapse | Current employee only. Preserve key names |
| Refresh and actions | Section lazy load, live case invalidation, generation guards, task completion/edit/detail and PHI audit, case and employee navigation | Reconcile snapshots on API refresh. Block SQL-only destinations and edits visibly, never invoke legacy DAOs |
| Lifecycle | P3 unbound instance enrollment, heartbeat/end by owner, policy, manifest and session polling | Bind using validated durable session and current JTI. Isolate sessions, recover interrupted registration, end before logout/close and coordinate updater |

## Implemented path

The API verifies the desktop session and current bearer identifier before binding under a transaction. Repeating registration reuses the live binding. A lost or ended instance triggers registration on the next cycle. Shutdown ends the instance, while logout also revokes the session. Legacy enrollment remains available. A bound instance requires its session on heartbeat and end. An unbound legacy record has no proof of session ownership until enrollment. Do not use machine identity as authorization.

Workspace checks policy before loading data. The packaged path also checks the release manifest and uses the existing automatic preference, idle checks, execution lock and updater launch. Pending saves and renewals serialize before cooperative shutdown. Development acceptance never launches a real installer. Server-side runtime access to dbo.ActiveCaseUsers is a prerequisite for assigned summaries. The disposable database required an explicit SELECT grant on this view. Verify least privilege separately before rollout.

One GET /api/workspace/dashboard returns both boards, scoped lookups, case dates, activity and calendar projections for the requesting principal. The server uses the desktop local date for the display window only. The task and case queries and schedule read at most 1,001 rows each. Oversized boards fail with 413 rather than incorrect counts. Lookup size checks follow retrieval. Related assignees and lanes still depend on fan-out. Validate high-cardinality tenants before rollout. Lane writes affect the authenticated employee's preferences. Each refresh rechecks the profile after the board request and checks the workspace revision before rendering.

## Screen tracker

[P4D follow-up](p4d-followup.md) covers weighted search parity, contact and organization revision checks, paged link retrieval, transaction barriers, session switches and independent-window acceptance. The remaining holds apply to each directory row below.

The [P4B task evidence](p4b.md) supersedes the original task and notification rows. Other screen boundaries remain as below.

Read and write columns describe the connected desktop route. Existing server handlers alone do not imply screen coverage. Closed means an unavailable destination in this preview.

[P6](p6.md) supersedes the historical SQL column for every connected
screen. No desktop, UI, updater, core or contracts class links to the data
module or JDBC. Adapter-backed integration tests live outside the application.
Earlier workflow evidence remains phase-specific.

| Screen | API reads | API writes | SQL still required in legacy code | Navigation | Application evidence |
|---|---|---|---|---|---|
| Login and workspace | session, policy, context | register, heartbeat, end, renew, logout | SQL startup removed | open | [P5](p5.md) Windows |
| My Shale overview | counts, radar, dates, recent activity | preferences | underlying detail screens | open | populated and empty |
| My Tasks | assigned, created, filters, assignees, paged projections | display and lane preferences, completion and reopening | legacy board | open | Windows including 1,007 rows |
| Task editor | detail, history, notes, members, lookups, policy | create, edit, status, priority, due, assignment, notes, delete | legacy case controller and calendar paths | dashboard and task notifications | JavaFX and API, see P4B |
| Case Tasks tab | case projection, sort, filter, activity | P4B editor and commands | legacy workspace | case Tasks tab | [P4C controls](p4c-review.md), two-window propagation and paging |
| My Cases | assigned cards and summaries | none | intake and search tracked below | board and assigned profile | P4C dashboard card click |
| Notifications | page, badge | read and dismiss | non-task entity targets | open including task links | P3 center, P4A board, task link static only |
| My profile | self, organization and schedule | calendar events | team, full edits | self and schedule | P3 and [P4H](p4h.md) |
| Settings | appearance, task defaults, administrator role grants, participant definitions | theme, task defaults, Edit Case Overview, case team roles, party roles and affiliations | firm role definitions, employee assignments and unrelated dictionaries | partial | both themes and [two-workspace grant changes](p4c-independent.md) |
| Calendar | calendar feeds, types, employee and case schedules | manual events and layer preference | embedded Dates tracked in [P4I](p4i.md) | Calendar and case Calendar | [P4H Windows](p4h.md) |
| Cases list, intake and search | paged cards, grid, statuses, counts, export, duplicate lookup | create, merge, note, delete and restore | legacy router retained | Cases and New Intake, administrator restore from Search | [P4I verification](p4i.md) |
| Case view, team, dates and links | header, team, date selections, status timeline, primary link and recent updates | name, number, description, status and practice, role-specific confirmation, date management, presentation order, Details, links and sharing | legacy controller branches retained | Overview, Calendar, [Dates](p4h.md), [Details and Links](p4i.md) and paged summaries | [P4C independent verification](p4c-independent.md) |
| Case Updates and Timeline | rail, full search, author picker, eligible deleted history, case events, recent dashboard activity | create, versioned creator edit, creator/admin soft delete | legacy callers remain in source | View All Updates, case section tabs, existing case and dashboard navigation | [P4F verification](p4f.md) |
| Case Parties and case team | participants, history, inherited affiliations, role catalogs, eligible users and directory choices | membership, assignments, primaries, external parties, remove/restore, definitions and inline directory creation | legacy SQL entry points remain outside the API workspace | Overview, Parties, Settings and linked directory profiles | [P4E verification](p4e.md) |
| Case Materials and locations | inventory, custody, links, location choices | receive, edit, associate, custody, disposition and storage settings | legacy adapters retained | Materials and Settings | [P4G](p4g.md) |
| Material requests and custody | requests, history, definitions, source and employee choices | requests, notes, partial and full receipt, definition management | legacy adapters retained | Requests and linked inventory | [P4G](p4g.md) |
| Contacts | directory, details, options, related cases and shared links | aggregate create/edit, primary organization, admin removal | definition administration | cards, profile, organization and case routes | [P4D integration checks](p4d-closeout.md) |
| Organizations | directory, profile, related cases and contacts | aggregate create/edit, admin remove and restore | definition administration | cards, profile and contact routes | [P4D integration checks](p4d-closeout.md) |
| Universal search | suggestions, seven result groups, employee lookup | restore deleted case from administrator results | remaining destination editors | case, contact, organization, task, calendar event | [P4D integration checks](p4d-closeout.md) |
| Employees and firm roles | Team, profiles, assignments, schedules, users, roles and grants | profile, account lifecycle, roles, assignments and Edit Case Overview | legacy DAO constructors retained outside API navigation | Team, Profile, Settings and user links | [P4J verification](p4j.md) |
| Session administration | own and tenant sessions, team selector | self and administrator revocations | legacy selector adapter only | Settings > My Sessions / Sessions | [P4M](p4m.md) |
| Application instances | administrator list and distribution via existing HTTP API | existing workspace lifecycle | legacy lifecycle adapters | no standalone desktop manager | [P4M](p4m.md) |
| Reports, audit and history | statuses, summary, case details, export rows, PHI and entity history | export read audit | legacy constructors only | Reports and administrator Settings | [P4L](p4l.md) |
| Configuration and firm settings | classifications, organization types, practice areas, statuses, task policy, date mappings | create, edit and lifecycle actions through existing managers | legacy service constructors retained | Settings and contextual managers | [P4K](p4k.md) |
| Intake form and case presentation | P4I intake configuration, P4H date presentation | established form and presentation contracts | legacy router retained | New Intake and case controls | P4H/I, no new editor |
| Personal settings | dictionary and notification switches, appearance and dashboard choices | authenticated owner-scoped persistence | workstation update preference is local | Settings | [P4K](p4k.md) |
| Suggestions | separate workflows | separate workflows | outside configuration | follow-up | not exercised by P4K |
| Updates | policy, published metadata and announcement state | own acknowledgment via API, workstation setting local | API contracts only | workspace and Settings | [P5](p5.md) synthetic metadata |

## Evidence

Windows JavaFX MainApp with an isolated profile and synthetic revision-2 ShaleDev copy. Removed the Microsoft SQL driver from the desktop classpath, asserted driver and application.properties absent, and rejected connections except the local API on port 8080. Zero prohibited desktop connection attempts observed. A separate validation process queried the same synthetic data using legacy DAOs.

[Before, P3 capture](../previews/p3-workspace-DARK.png) · [After, Dark](../previews/p4a-loginSwitchOnce2.png) · [Tasks](../previews/p4a-loginBoard8.png) · [Cases](../previews/p4a-loginBoard22.png) · [Administrator](../previews/p4a-loginAdminOnce2.png) · [Second tenant, Light](../previews/p4a-loginSwitchOnce22.png)

* All 24 ordered comparisons passed across three principals, assigned vs created, ascending vs descending and completed visibility. Restricted employee had three open tasks, four total, one assigned case and two events. Day zero and day 30 appeared, day 31 was excluded. Administrator had one case and no tasks. Other tenant had neither. Search narrowed three rows to one, clearing restored three, showing completed returned four. Repeated refresh and consecutive accelerated renewals preserved the board.
* Remembered restart restored the workspace. Logout and sign-in to the empty tenant changed Dark to Light in the same process. Holding the second dashboard HTTP response, revoking the synthetic employee sessions via the admin API and then releasing the response returned the app to login.
* Registration retry returned the same ID. Another session for the same employee, another employee and another tenant received 404 for both heartbeat and end. Owner heartbeat and end returned 200, stale heartbeat returned 409 and registration replaced the ended instance. Ordinary stop recorded an end.
* One dashboard GET per refresh. HTTP client instrumentation counted 16 requests through the first interactive render including enrollment, accelerated renewal and initialization. The next refresh added 10 including renewal. First display took 4,488 ms in that instrumented run and 3,209 ms in an earlier run. Remembered display took 1,914 ms. Across 24 loopback dashboard GETs the restricted board took 51–87 ms, administrator 35–41 ms and empty 28–40 ms. These tiny fixtures do not establish production latency.
* Static trace remains 293 desktop SQL entry signatures before and after, plus 16 HTTP port signatures. 51 now share a traced HTTP path, up from 46. There are 69 roots and 96 routes. Nine unresolved compiler references remain. Legacy code retention makes these figures unsuitable as a completion percentage.

P4B should restore audited task detail, assignment, status and notes first, then authorized case detail and dashboard deep links. Add bounded paging with independent aggregate counts, verify large assignment sets, and test package handoff in an isolated native installation before release.

## Regression and reproduction notes

Focused selection passed 150, affected passed 301 and critical passed 294. These suites overlap. Deployment binding, SQL confinement and OUTPUT checks passed 5, 6 and 7 tests respectively. P0 credential guard passed 15. The broader MyShale wildcard also encountered two failures reproduced on pristine 40b94212. MyShaleAndCasesSemanticControlMigrationTest expects cardsViewToggle and MyShaleSectionNavigationSelectionTest dereferences a null button background. Both remain open. The obsolete calendar TODO assertion now checks the loaded event date.

1. Use a disposable revision-2 database copy with the local development launcher. Ensure only the API runtime can resolve its SQL configuration. Check view access before testing. Never point the fixture at shared or production data.
2. Seed a restricted employee with assigned open and completed tasks, an active assigned case, local day 0, 30 and 31 events, an administrator with one assigned case, and a separate tenant without assignments. Include an easily searchable title on exactly one active task.
3. Compare ordered task IDs, case cards, assignees, status and priority lookups, activity and schedule against the original DAOs under each matching session. Test both sort directions, both scopes and both completed states. Calendar events extend the original widget, so their reference is the employee schedule feed.
4. Start MainApp with a fresh profile, no SQL driver or properties resource and a process connection guard allowing only loopback API traffic. Exercise controls, switch accounts and compare the visible cards with the API. Use accelerated development bearer lifetimes only. Count requests without logging headers or bodies.
5. Hold the second dashboard response during synthetic administrator revocation. Confirm the workspace returns to login. Exercise a separate session with an expired minimum version deadline on the disposable development channel. The app displayed “Update required to continue.” and made no dashboard request. Reset the fixture policy afterwards. The optional policy displayed “Update available” and allowed work.
6. Native updater execution, macOS, large tenants, active-write installer contention and long-term stale process cleanup remain unverified. The screenshots and timings came from a local JavaFX harness, outside the committed unit suite.

The offline test used a 25-second bearer, one-second HTTP keepalive and a blocked API from seconds 6 through 32. JavaFX gated the workspace at second 9. Renewal succeeded and My Shale returned at second 39 in the same process, followed by another successful renewal and board load. An earlier run blocking through second 42 ended before the longer retry completed.
