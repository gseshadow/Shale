# P4B task management

## Pre-implementation inventory at fc946414

| Entry | Read and authority | Mutation and side effects | Navigation |
|---|---|---|---|
| MyShaleController | TaskDao assigned and created boards, completed flag, due sort, batched assignees, status, priority, dates. Local text, priority, case, status, overdue, lanes and counts | completion toggle, lane settings, existing task popup | overview, activity, dates, cards, grid |
| CaseController | active case tasks by sort, tenant users and policy | NewTaskDialog creates with assignment set. Detail dialog saves, completes, reopens or soft deletes | case profile is P4C |
| TaskDetailDialog | task and case summary, creator, status, priority, due policy, active and assignable people, timeline, notes. Legacy Task.Detail.Read and Task.Activity.Read | assignment add/remove, note add, owner edit, title, description, status, priority, due and completion. Separate callbacks before final Save | case, employee links and keyboard behavior |
| Calendar, global search, employee detail, notification targets | CalendarFeedDao task cards, SearchService suggestions, UserDetailService assigned list, task ID | open through shared editor after authorization | parent screens require their own migrations |
| Legacy HTTP | ApiReadController delegates to TaskServicePort for assigned/case lists, priority lookup, detail, create, patch, complete | primary assignment contract lacks full editor, replay and concurrency controls | retain installed clients |
| Background | TaskDueDateNotificationGenerator reads due candidates | durable reminders | outside editor scope |

CaseTaskService uses TaskDao, UserDao and NotificationDao. Legacy calls acquire separate connections. TaskDao enforces REQUIRED policy, synchronizes completion status, touches case timestamps and invokes PHI field audit on title, description, timeline and update body. WARN belongs to dialogs. Preserve timeline and notification generation. UI edit controls restrict notes to author. No employee task restore or bulk mutation entry point identified. TaskUpdates soft deletion is DAO-only. Ordinary filtering does not require another PHI read event.

The revision-2 Tasks table lacks RowVer. Serialize edits on the parent and compare an aggregate revision including child changes. Require tenant, current actor, active case and appropriate task relationship. Do not use client actor fields. Add transactional entity-action coverage and replay protection. The fixture EntityType constraint lacks TASK.

Test-impact search identified 61 candidates including TaskDao detail, status, completion, case touch and policy tests, TaskServiceAdapter, task dialog hydration, selector and presentation tests, MyShaleTaskRefreshRegressionTest, dashboard, session, audit and API tests. Check schema, SQL confinement and OUTPUT rules, P0 and selector suites.

## Implemented contracts

The original JavaFX TaskDetailDialog and NewTaskDialog accept an optional asynchronous commit handler. My Shale uses the authenticated handler and offers creation from an assigned case. Save closes on confirmation. The existing employee picker, history, keyboard controls, confirmation rules and due policy stay in the dialogs. Task notifications with an entity ID open through the same authorization check. Other employees and case profiles show availability messages.

GET and POST /api/workspace/task-editor/{id} open and mutate an existing task. GET and POST /api/workspace/task-editor/case/{id} provide creation options and create. There is no tenant or acting-user parameter. A case must be active and in tenant. Creation requires an active case membership or administrator. Existing editor access is restricted to creator, assignee, case member or administrator. This is an explicit server-side interpretation of the legacy entry paths. Review this matrix before rollout because the legacy DAO alone checks fewer conditions. Assignments validate tenant membership, removal state and picker eligibility. Only the note author can edit a note belonging to that task, including when the requester is an administrator.

TaskWorkflow contains the shared logic extracted from CaseTaskService. The legacy adapter still invokes the desktop runtime publisher. API mutations write durable notifications and the desktop reconciles on refresh. There is no direct API-side legacy live patch broadcast. View loads write both established read events. Mutations share a physical transaction across task, assignment, note, case touch, timeline, PHI audit, notification and entity action. A filtered unique key on tenant, actor and request ID rolls back replays. Reuse the same request ID after an uncertain response. An identical committed retry returns 200 with the original task ID. A 409 means a different request reused an ID, an old receipt lacks a digest, or the edit is stale. Reopen and reconcile. A fresh create after manually abandoning a pending form is a separate intent. Request IDs are retained in memory only.

The server locks the task and compares a digest of detail, members, notes and history. This detects changed editor contents without returning database versions. It is not a monotonic change counter. Legacy writers that bypass the parent lock and change content back to the same value remain a concurrency limitation. A stale editor must reopen after conflict. Background refresh does not overwrite an open form.

## Deployment review

1. Keep release on hold. The isolated revision-2 copy inherited P4A's SELECT on dbo.ActiveCaseUsers. The view is required for assigned case cards and editor membership checks. No additional runtime grants were made in P4B.
2. Review [schema prerequisite](p4b-audit.sql) with the database owner. This is a change script, separate from verification. It expands the existing entity type constraint and adds UX_TaskRequest. Apply only through an authorized migration process. Only the disposable isolated database was changed. Follow the final review below for the exact schema contract. The migration and every mutation now call the same validator. Preserve audit history and this key on rollback. Reverting the constraint with existing TASK rows would invalidate historical data.
3. Run [read-only checks](p4b-permissions.sql) under the intended API identity and separately verify metadata as a schema reviewer. The restricted fixture passed each listed object and column check, including ActiveCaseUsers. Users table-wide SELECT is restricted. Keep column restrictions, including credential protections. Review the deployed optional directory phone projection separately. Cases needs UpdatedAt for the case touch. Never grant a broad database role to resolve a projection failure. Metadata visibility hid the constraint definition from the runtime. The reviewed module now performs validation in a narrow owner context without exposing the definition.
4. Validate tenant RLS, read audit, case visibility, policy, transactional rollback and notification delivery before considering release. The script is a dependency checklist and cannot prove RLS or permit a rollout by itself.

## Windows acceptance

Disposable copy of revision-2 ShaleDev, restricted API runtime and local loopback listener. JavaFX MainApp ran with the SQL driver excluded, missing properties asserted, and a process guard permitting only the development API. The validation JVM had separate access to the same fixture for reference reads. All successful UI runs reported zero prohibited connections.

[Before, P4A](../previews/p4a-loginBoard8.png) · [Task Details](../previews/p4b-editor.png) · [New Task](../previews/p4b-create.png) · [Dark](../previews/p4b-dark.png) · [Light, large board](../previews/p4b-large-light.png)

| Exercise | Observed evidence |
|---|---|
| Interactive JavaFX | Opened the existing editor through the card callback, saved an edited title and date, created via the dashboard case picker, added a note and changed assignees from one to two and back to one. Complete reduced active count from four to three. Including completed showed six with three complete. Mark Incomplete reduced completed count to two. |
| Two processes | Independent profiles for the same pilot. Both initially lacked the edit. Writer saw it by second 12 and reader by second 24. Polling provides eventual consistency. |
| Recovery | Blocked the API past the accelerated bearer expiration. Draft text remained at seconds 30 and 52. Workspace recovered at second 49. Administrative revocation during editing returned to login at second 59 with only one window left. The other tenant opened a Light shell at second 80. Explicit logout also returned the separate test instances to login. |
| Authorization | Restricted employee and administrator loaded scoped boards. Other tenant task GET and DELETE both returned 404. Foreign assignee and foreign-assignee creation returned 404. Administrator editing another employee's note returned 404. |
| HTTP workflow | Create, edit including priority and date, complete, reopen, assignment add/remove, note add/edit and soft deletion returned 200. Stale edit returned 409. Two concurrent notes using one revision returned 200 and 409 with one note persisted. |
| Replay and rollback | Discarded a successful create response and resent the request ID. The second insert reached the audit uniqueness guard and returned 409, leaving one task. Across the investigation 32 TASK actions had 32 distinct request IDs and 32 case parents. This exercised late transactional rollback. No physical connection loss during SQL commit was injected. |
| Parity | 24 comparisons against legacy DAO ordering and projections passed across three identities, both scopes, both directions and completed visibility. Compared detail, assignments and note counts for the first populated row. Corrected cross-page assignee ordering after the first large comparison. |

The local probes are external acceptance harnesses. They are not part of Maven. The original assignment probe attempted to inspect a dashboard after logout. The corrected rerun exited cleanly. An overlapping Maven rebuild briefly invalidated a running API classpath. Restarting the API and compiling tests in an independent source copy restored the editor. Final HTTP mutation checks used the replay guard and bounded editor reads. The GUI runs included earlier builds, so they do not attest every final code path. No macOS, native installer, separate account-disable, notification activation or exhaustive keyboard test was performed.

## Capacity and remaining scope

The paged dashboard returns an independent count and up to 500 ordered tasks. Continuations fetch tasks, batched assignees and associated dates only. The client rejects mismatched tenant, employee, offset, count and duplicate IDs. It assembles at most 5,000 tasks to preserve legacy local filtering, lane and indicator semantics. Board lanes and grid render 32 cards per page for API data. The final review added a revision fence across pages. Counts and pages do not share a transaction. Separate case, lookup and event limits remain at 1,000. The editor rejects over 5,000 tenant users, notes or activity rows. This is bounded materialization, not arbitrary-size streaming.

For 1,007 synthetic tasks, three requests returned 500, 500 and 7 with 1,007 distinct IDs. The complete loopback retrieval took 241–318 ms in eight comparisons, versus 43–135 ms on the small employee board and 29–36 ms empty. Instrumented initial interactive requests numbered 16 on small data and 18 on large data. Accelerated recurring cycles used 10 and 12 respectively. An editor open used one projection GET plus owner checks and accelerated renewal. A save used one command POST plus session checks and a scheduled refresh. No row-by-row HTTP. The initial large login took 17,057 ms. A later remembered run with card paging took 10,159 ms, with different startup conditions. Large-board rendering and repeated full refresh still warrant work.

Static inventory changed from 293 to 290 desktop SQL entry signatures, with 59 sharing traced HTTP paths, 16 separate HTTP port entries, 69 roots and 101 routes. The service extraction moved the trace boundary. These are not three demonstrated workflow migrations. Nine unresolved compiler diagnostics remain. See the [screen tracker](p4a.md).

P4C should authorize the case-profile shell, case header and case task tab first. Route dashboard and notification case links into it, then restore profile-based creation and case task activity. Calendar, employee details, global search, admin policy editing and background due scans retain legacy SQL paths. Keep Parties and Materials gated until their complete parent projections and writes are migrated. Validate sibling-window update latency, very large tenants and replay across process restart separately.

## Original P4B verification

The final production sources passed 131 focused, 283 affected and 294 critical tests. Suites overlap. The CSS contract now compares numerically equivalent zero-decimal radii. Commands were run locally from the worktree or an archived source copy at fb7bfddb.

~~~powershell
mvn -o -B -pl shale-desktop,shale-server -am '-Dtest=TaskEditorControllerTest,TaskServiceAdapterTest,TaskDao*Test,TaskPolicyConfigurationContractTest,TaskDetailDialogStatusResolutionTest,TaskDetailUserSelectorMigrationTest,TaskDialogSemanticControlMigrationTest,TaskWorkflowWindowPresentationContractTest,TaskDetailCaseCardHydrationTest,MyShaleTaskRefreshRegressionTest,MyShaleControllerBoardLayoutTest,DashboardControllerTest,ApiSessionTest,ApiReadControllerTest,EntityActionAudit*Test' '-Dsurefire.failIfNoSpecifiedTests=false' test
$sel = python -B build/test-selection/select_tests.py --base fc946414 --head HEAD | ConvertFrom-Json
$batch = @($sel.selected_maven_batches[0])
mvn -o -B @batch
mvn -o -B test
python -B -m unittest discover -s build/deployment-binding -p test_packet.py
python -B -m unittest discover -s build/sql-confinement -p test_external_v2.py
python -B -m unittest discover -s build/sql-output -p test_output.py
python -B -m unittest discover -s build/scripts -p test_credential_guard.py
git diff fc946414 --check
~~~

Python selections passed 5, 6, 7 and 15 tests respectively. SQL OUTPUT checked 74 sites with zero findings.

## Final mutation safety review for #2049

### Deployment gate

1. Inspect the target schema under a schema reviewer. Keep the API runtime restricted. The migration accepts only the reviewed revision-2 audit entity allowlist, in its original, TASK-expanded or TASK plus PRACTICE_AREA definition. The original is an upgrade input only. The installed procedure accepts exactly the latter two. Reapply this revision before [P4K](p4k-configuration.sql). The SHA-256 constants fingerprint SQL Server's exact UTF-16 catalog text. Reordered, extended or differently serialized constraints require a fresh schema review and a deliberate migration update. Never copy a target fingerprint into the validator without reviewing the full allowed set.
2. The [migration](p4b-audit.sql) runs in a transaction with XACT_ABORT. It adds nullable binary(32) TaskRequestDigest to the existing audit log, creates the missing index, installs dbo.CheckTaskReplay, checks the contract and grants the restricted role EXECUTE on that procedure alone. It never replaces an incompatible index. Roll back incompatible DDL and investigate before enabling writes. Do not drop historical audit events or the uniqueness guard.
3. Require a unique, enabled, physical nonclustered UX_TaskRequest on dbo.EntityActionAuditLog, ascending ShaleClientId, ActorUserId and CorrelationId in that order. No additional key or included column is permitted. IGNORE_DUP_KEY must be off. The exact reviewed catalog filter is ([EntityType]='TASK' AND [CorrelationId] IS NOT NULL). The named entity check must be trusted, enabled, enforced during replication and match the complete TASK-enabled definition. A functionally equivalent alternate spelling may fail closed.
4. Verify the deployed procedure matches the reviewed script. Its static SQL runs as owner to inspect otherwise hidden catalogs. It has no dynamic SQL, caller-supplied tenant or actor, audit export or write capability. Verify the runtime cannot alter it. Run [the read-only check](p4b-permissions.sql) as the API runtime. Require all listed permissions plus VerifiedContract=1. An exception, a missing result or a missing procedure blocks deployment. No VIEW DEFINITION or broad audit read grant is needed.
5. Rehearse [negative contract and receipt checks](p4b-replay-test.sql) only on the named local disposable database over shared memory with a fresh schema-review connection. The script temporarily changes indexes and constraints under rollback and sets synthetic session context. Never run this test as a deployment check.

### Mutation and authorization findings

The original presence check accepted a unique index on Id filtered to CASE. The revised migration rejected this shape with 51001 and restored the prior index. Fifteen incompatible shapes failed validation in the fixture. The restricted runtime then passed contract verification. The procedure executes inside every write transaction after locking the active user. It uses session context and serializes receipt lookup before any write. Unknown, matched and mismatched receipts passed three SQL assertions. This requires the existing trusted API session-context provider.

The receipt covers the typed command, request UUID, actor, tenant, operation and route target. The binary digest stays in the database. No raw editor contents enter entity-action metadata. The desktop retries a transport failure once with identical bytes and retains the pending request in memory. A successful create replay returns the original ID. A note replay reloads authorized state. Lost access or deletion can return an acknowledgement without editor data. A changed payload returns 409. An older receipt without a digest cannot be positively reconciled. Process termination or abandoning an uncertain form still requires manual verification before starting a fresh request.

| Operation | Verified authority and remaining boundary |
|---|---|
| Edit, delete, complete and reopen | The legacy CaseController, MyShaleController and TaskDetailDialog expose these actions to task viewers without distinct role tests. The API requires active tenant actor, active case and task plus creator, assignee, case membership or administrator relationship. No separate administrator-only delete rule was found. |
| Assignment changes | Same task access plus eligible current-tenant target for addition and existing member for removal. The transaction locks relationship reads. Removing the only assignment while an editor was open caused both pending save and subsequent read to return 404. An independent remaining relationship still requires revision validation. |
| Notes | Any authorized task viewer can add. Edit requires matching task, tenant and author. The DAO checks author again. No administrator override. |
| Creation | Assigned case or administrator, with validated members. Case-profile navigation still belongs to P4C. |

These findings describe source behavior. The legacy DAO has broader tenant-only entry points, so authorization equivalence outside these flows is not established. Installed-client endpoints were left unchanged.

### Integration evidence

* Restricted HTTP create and note retries each returned 200 with the same task or note ID. Changed payloads using each key returned 409. The desktop HTTP regression drops the first response and checks the second request byte for byte.
* An isolated synthetic audit trigger forced a late failure. The HTTP response was 500. Task, assignment, timeline, notification, PHI audit and entity-action counts remained unchanged. After removing the trigger, the same request plus a replay produced one task, two assignments, three timeline entries, one notification, five field audit entries and one entity action.
* Task counts alone accepted same-size reorderings. Paged reads now compare a bounded task revision before and after each projection and require a matching revision when appending. An intervening due-date edit changed the revision at 1,007 rows. Creation and deletion produced 1,007 → 1,008 → 1,007 with revision changes. The normal workspace retry reloads from the beginning. This protects task projections without retaining a database transaction across HTTP requests. Independent case, lookup and calendar changes still reconcile on refresh.
* The review used only the disposable local fixture. No JavaFX visual rerun was performed during this review. See the original acceptance above. The original deployment and replay limitations are superseded where discussed here.

The review reran the commands listed above against the full PR diff through a90059d3 in an isolated source copy. Focused 132, affected 287 and critical 294 passed. The four Python selections passed 5, 6, 7 and 15 tests, including zero OUTPUT findings across 74 sites. Static inventory regeneration retained nine unrelated resolution diagnostics. The final SQL-only adjustment removed an optimizer hint so malformed filters report the explicit contract error even during procedure compilation. The migration, malformed-index rollback, receipt SQL and HTTP retries were repeated with that change.
