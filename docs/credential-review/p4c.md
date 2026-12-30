# P4C case profile

[P4C independent verification](p4c-independent.md) supersedes earlier parity holds and test totals. See its remaining limits before staging.

[Current P4C policy and acceptance](p4c-role-acceptance.md) supersedes the initial relationship assumptions and acceptance notes below. Use the updated 1.1.140 register in this document.

[Current acceptance and authorization review](p4c-review.md) supersedes the initial measurements and acceptance gaps below. Keep in draft.

## Pre-implementation trace at 4365ef81

SceneManager opens case.fxml with CaseController and the original section bar, header, right pane, overview and task cards. FXML initialization installs listeners and placeholders before dependency injection. Legacy init wires CaseDao, CaseDetailService, CaseServicePort, contact and organization access, calendar, documents, PHI reads and runtime subscriptions. Section activation schedules independent worker loads with case ID and generation checks. The API path must keep these legacy objects out of the controller.

| Surface | Read and mutation dependencies | Authority and refresh boundary |
|---|---|---|
| Overview and header | getOverview, getDetail, primary responsibilities, party cards, team memberships, last updated, status timeline, primary link, overview configuration and selected date occurrences | Case.Overview.Read, case access before projection. RowVer for core fields. Status and practice include timeline writes. |
| Dates | effective types, selected occurrences, compatibility mappings, confirmations and role eligibility | Date editor, lifecycle and confirmation mutations are coupled to occurrence services. Never write retired columns. |
| Tasks | TaskDao case sort, completion toggle, assignees, CASE_CARD dates, detail actions and activity | shared TaskWorkflow and P4B editor. Recheck access independently on open and mutation. |
| Parties, Team | assignment roles, contact and organization presentations, team picker and membership replacement | summary only until party, directory and role contracts migrate |
| Updates, Timeline | newest 25, search, actor, paging, deleted visibility, restore, mentions, task history | separate author and moderator decisions |
| Calendar, Links | case feed, reminders, related profiles, primary link, sharing | full editors and external launches require separate integration |
| Requests, Materials | requester, contact, inventory, locations, custody, request and item history | P4G binds authenticated parent context and request operations, see the deployment register below |
| Details, administration | broad detail snapshot, field confirmation, layout, definition management, case deletion and documents | retain original editor and elevated checks off this path |

Existing ApiReadController exposes case detail, core, status, assignment and task operations. MinimizedCaseReadController offers v2 assigned/search and overview. Neither supplies the full desktop projection with an active case relationship guard. Reuse server CaseServiceAdapter, scoped DAOs and P4B task operations. Do not infer case membership from tenant or task alone. The known firm-wide exception is administrator. The legacy tenant-wide search is not an explicit role grant.

Test impact search found 100 references to CaseController, profile FXML, CaseOverview, ApiDesktop and TaskEditorController. Review CaseServiceAdapter, minimized reads, case date presentation and invalidation, task dialog, workspace and session contracts. Preserve SQL OUTPUT and replay guards.

## Legacy call index

Source references below are pinned to the base commit. See inventory.csv for transitive SQL entry paths.

- appState.isAdmin - 2063, 2073, 2141, 2155, 2484, 4522, 4541, 6472, 6831
- calendarService.createEvent - 3226
- calendarService.deleteCalendarEvent - 3258
- calendarService.getEventById - 3244
- calendarService.listCalendarFeedForCase - 1904
- calendarService.listEffectiveEventTypes - 3216, 3246
- calendarService.updateEvent - 3254
- caseDao.addCaseTimelineEvent - 9575, 9623, 9673, 9713, 9777, 9806, 9829, 9860, 9902
- caseDao.findLifecycleKeyForStatus - 9555
- caseDao.findRelatedContacts - 9746
- caseDao.getDetail - 4578, 4860, 4986, 5672, 5929, 6150, 6175, 6217, 7962, 9319, 9529
- caseDao.getOverview - 4574, 4859, 6176, 9317
- caseDao.listAttorneyUserIdsForTenant - 8248
- caseDao.listAttorneysForTenant - 5756, 8247
- caseDao.listCaseParties - 3567, 3911, 4585
- caseDao.listCaseStatusHistory - 1754
- caseDao.listCaseTimelineEvents - 3467
- caseDao.listContactsForTenant - 8325, 8566
- caseDao.listPartySides - 3762
- caseDao.listPracticeAreasForTenant - 3810
- caseDao.listStatusesForTenant - 3799
- caseDao.listUsersForTenant - 4542, 5775, 6455, 9640
- caseDao.populateLifecycleDateIfNull - 9528
- caseDao.setPracticeArea - 5958, 8057
- caseDao.setPrimaryCasePartyCaller - 8037
- caseDao.setPrimaryCasePartyOpposingCounsel - 8067
- caseDao.setPrimaryStatus - 5928, 8033, 9302
- caseDao.syncRepresentedPartyContacts - 8050
- caseDao.updateCaseDetailsNonMigrated - 9267
- caseDao.updateCaseNonDate - 5679, 8020
- caseDetailService.softDeleteCase - 5300
- caseService.addCaseNote - 6688
- caseService.changeParticipant - 3894
- caseService.changePrimary - 5984, 6010, 6036, 8061
- caseService.confirmCaseDate - 2263
- caseService.createCaseDate - 2291
- caseService.createCaseLinkWithShares - 2675
- caseService.currentActorHasConfirmationRole - 2204, 4533
- caseService.deleteCaseDate - 2307, 2320
- caseService.deleteCaseLink - 2703
- caseService.deleteCaseUpdate - 6865
- caseService.getCaseOverviewAdministration - 4542
- caseService.getCaseOverviewDateConfiguration - 4533
- caseService.getPrimaryCaseLink - 2381
- caseService.listAssignableTeamRoles - 3568, 6291, 6458
- caseService.listCaseDateConfirmationsForCase - 2200, 4533
- caseService.listCaseDatesForCase - 2199, 4533
- caseService.listCaseLinkShareCaseContacts - 3030
- caseService.listCaseLinkShareContacts - 3031
- caseService.listCaseLinks - 2598, 2768, 2790
- caseService.listCaseTeamMemberships - 3567, 6290, 6457
- caseService.listConfirmationRoles - 2201, 4533
- caseService.listDeletedCaseDatesForCase - 2205
- caseService.listEffectiveCaseDateTypes - 2198, 4533
- caseService.listLinkTypes - 2827
- caseService.loadMigratedCompatibilityDateSnapshot - 4643
- caseService.mutateMigratedCompatibilityDates - 4831
- caseService.participants - 3566
- caseService.partyCatalog - 3566
- caseService.removedTeamMembers - 3568
- caseService.reorderCaseLinks - 2715
- caseService.resolveCaseDatePresentation - 3957, 4533
- caseService.restoreCaseDate - 2332
- caseService.restoreTeamMember - 3589
- caseService.searchCaseUpdates - 6551
- caseService.setPrimaryCaseLink - 2694
- caseService.updateCaseDate - 2292
- caseService.updateCaseLinkWithShares - 2686
- caseService.updateCaseNote - 6691
- caseService.updateCaseOverview - 4545
- caseTaskService.addTaskAssignment - 4290
- caseTaskService.addTaskNote - 4313
- caseTaskService.completeTask - 4194
- caseTaskService.createTask - 4165
- caseTaskService.deleteTask - 4405
- caseTaskService.loadActivePriorities - 4125, 4257
- caseTaskService.loadActiveTaskStatuses - 4256
- caseTaskService.loadAssignableUsers - 4134
- caseTaskService.loadAssignableUsersForTask - 4263
- caseTaskService.loadAssignedUsersForTask - 4264, 4291, 4302
- caseTaskService.loadCaseTaskActivity - 4904
- caseTaskService.loadTaskActivity - 4270
- caseTaskService.loadTaskDetail - 4255
- caseTaskService.loadTaskNotes - 4277, 4314, 4329
- caseTaskService.loadTasksForCase - 3953
- caseTaskService.removeTaskAssignment - 4301
- caseTaskService.resolveTaskDueDatePolicy - 4147, 4343
- caseTaskService.uncompleteTask - 4192
- caseTaskService.updateTask - 4392
- caseTaskService.updateTaskNote - 4328
- contactDao.createContact - 8653
- organizationDao.findCardPresentations - 3730
- phiReadAuditService.auditRead - 2546, 3441, 4369, 4370
- runtimeBridge.getClientInstanceId - 8745, 8758, 8809
- runtimeBridge.materials - 2459, 2496
- runtimeBridge.openPath - 1327
- runtimeBridge.publishCaseDateTypeChanged - 958
- runtimeBridge.publishCaseDatesChanged - 955, 4681
- runtimeBridge.publishCaseLinkChanged - 2731
- runtimeBridge.publishCaseLinkShareChanged - 2742, 2745, 2748
- runtimeBridge.publishEntityAuditActivityAdded - 960, 2733
- runtimeBridge.publishEntityFieldUpdated - 6112
- runtimeBridge.publishLinkTypeChanged - 960
- runtimeBridge.subscribeCaseUpdated - 8703
- runtimeBridge.subscribeConnectivity - 8705
- runtimeBridge.subscribeEntityUpdated - 8704
- runtimeBridge.unsubscribeCaseUpdated - 8713
- runtimeBridge.unsubscribeConnectivity - 8715
- runtimeBridge.unsubscribeEntityUpdated - 8714

## Initial implementation at f4a3d378 (historical)

GET /api/workspace/cases/{id} returns a no-store document. The API locks the tenant case and checks active membership or administrator access under the session identity. Task assignment alone does not grant a profile. The access rule is deliberately narrower than legacy tenant search. Confirm any other firm-wide policy before widening it. The projection and PHI read audit share a connection. POST /api/workspace/cases/{id}/overview takes the version displayed when editing began. The server rechecks access, compares the case row version and uses the existing DAO and transactional audit. Refresh after uncertain commits before retrying. There is no overview request receipt.

The original case.fxml and CaseController host the document. My Shale and the task dialog target the same route. Up to six documents can be retained within one session. Navigation rechecks access before redisplay. Tickets reject obsolete loads. Only the foreground case polls with workspace refresh. Polling repeats the read audit. The case task list uses tasks=true and the existing sort enum, batch assignees and 32-card display pages. The updates rail remains on Overview to leave room for task controls. P4B owns task mutations and independently checks task rights. An employee retaining separate task rights may still use that task after losing profile access.

Limits apply to the collection sizes checked by the controller. More than 1,500 tasks fails closed. Rendering pages do not reduce transfer size. Some DAO lists are materialized before checking size, assignees are batched but lack a separate size cap, and large documents refresh in full. Implement cursor paging and a cheap scoped change check before rollout. Confirm the read audit volume under realistic use.

## Outstanding 1.1.140 database deployment register

### Controlling identity and migration order

**Use only this checkout’s [identity runbook](identity/README.md) and the canonical scripts linked below.** Earlier scripts targeting the shared runtime role, earlier standalone packs and historical grant examples are superseded. Do not mix revisions. Run the offline contract test before approval. Reconcile previously installed objects and grants before any rerun. Never blindly migrate legacy permissions.

1. Separate the current API first using the 139 stage. Preserve existing installed clients on the unconverted database. Prove API independence before scheduling the employee transition.
2. At authorized maintenance only, freeze legacy writers, deny legacy access, drain sessions and run [06](identity/06-FrozenRole.sql). Require the new empty, owner-controlled role. Complete the approved Case Parties revision-2 conversion and certification and the other foundation checks below. Reuse approved role mappings. Recheck date mappings, firm coverage, edit permissions and assignments without reseeding disabled grants. Preserve administrator and attorney behavior. No automatic bulk assignments.
3. Apply [P4B](p4b-audit.sql), verify replay as deployment reviewer, run the P4C migration and verification, then [P4D receipts](p4d-receipts.sql), approved change tracking and [P4D consistency](p4d-consistency.sql). Apply [P4H](p4h.sql), [P4J](p4j-credential.sql) and [P4K](p4k-configuration.sql). All seven role-bound files including [P4D runtime verification](p4d-runtime-verify.sql) require ShaleApiRuntime140. Stop on an obsolete target or receipt ACL conflict. Do not bypass contract checks.
4. Apply stage 140 only after certification and the preceding prerequisites. Use the corrected identity scripts together. Require DB-F column SELECT on `dbo.Users(organization_id)` for `WorkspaceIdentityDao.current()`. Run `04-Verify.sql` separately as E and F, then confirm authenticated `GET /api/workspace/context` returns 200 for each test firm before admitting traffic. A successful login alone misses this failure. Now repeat replay, directory version and receipt verification as the restricted API runtime. Earlier phase-specific runtime checks below are final acceptance gates after these grants. Confirm the intended release channel has a valid policy before employee traffic. Preserve existing database audit constraints, actor checks and transaction rollback. Identity DDL belongs in the restricted DBA change record. No new application audit type or schema is introduced.

### P6 Desktop dependency removal

Build the complete reactor from clean outputs including shale-contracts.
Ship the matching server libraries together. Keep SQL Server JDBC and HikariCP
on the server. No DDL, permission, credential, endpoint or mandatory policy
changes. Preserve 1.1.139 access until separately retired. Run the [P6 checks](p6.md)
before signing and repeat release inspection before publishing. Confirm
native startup, updater and exports on both release platforms.

### P5 API-only startup and release acknowledgment

No DDL, identity, grants, policy or release catalog changes. Verify the existing
UserReleaseState schema and runtime access under tenant isolation. Stage the
API with GET and POST /api/workspace/release-state before the new client.
Check the [coexistence and rollback requirements](p5.md) before any rollout.
Keep the preexisting SQL path available to installed 1.1.139, including its
database permissions and network access. Do not raise the minimum allowed
version or retire old credentials during coexistence. A desktop rollback
requires an already approved compatible binary. Retain acknowledgment rows.

### P4M Remaining administration

Desktop wiring only. No DDL, new permissions, policy changes or release import.
Retain the bound session APIs, employee team lookup, tenant isolation, instance
and session read auditing, and existing revocation transactions. Verify on
a disposable firm with [P4M checks](p4m.md) before staging. Check the second
firm and current-session protection. Keep the existing platform preference
provider and signing and mandatory policy gates. Rolling back this desktop
does not restore revoked sessions. Users must authenticate again.

### P4L Reporting and audit history

No new DDL or grants. Preserve combined P4B/P4K audit prerequisites, tenant
policies and existing runtime access to cases, dates, employees, statuses,
AuditLog (read and export audit insert) and EntityActionAuditLog (read).
Verify dbo.CheckTaskReplay returns 1. Stage API before desktop. Repeat the
[report and administrator checks](p4l.md) on disposable data. Roll desktop
back first and retain export audit records. Never restore client SQL access.

### P4K Configuration and firm settings

**Mandatory order for replay compatibility**

1. Apply the current [P4B migration](p4b-audit.sql) even if P4B was installed previously. Run `EXEC dbo.CheckTaskReplay;` as deployment reviewer and again under the restricted API principal after 140 grants and require VerifiedContract = 1. The validator recognizes only the two reviewed TASK-capable catalog definitions. The original pre-TASK shape is only an input to the upgrade.
2. Apply [P4K](p4k-configuration.sql). The script validates the exact incoming definition and checks the expected combined definition and replay procedure before commit. An older procedure raises 51002 and rolls the extension back. Reapply step 1 before retrying. If the earlier P4K extension was already committed with the old procedure, task writes can return 503. Reinstall the updated P4B migration on that reviewed combined schema, then rerun P4K. Both are repeatable.
3. Require VerifiedContract = 1 again under the restricted API identity. Stop on any mismatch. Review the complete constraint and index instead of accepting a new fingerprint. Retain the compatible procedure when rolling back binaries. Never remove task receipts, audit rows or the uniqueness guard. Rehearse the [combined schema test](p4k-replay-test.ps1) and [authenticated operations](p4k-task-test.ps1) only in disposable revision-2 fixtures.

Review [p4k-configuration.sql](p4k-configuration.sql) against the target schema before rollout. It extends the enabled, trusted entity allowlist with PRACTICE_AREA and grants the existing API role dictionary removal on the tenant-filtered table. Confirm the runtime principal and predicate first. Provision existing task policies for every firm using the established [task policy migration](../sql/2026-10-05_task_due_date_policy.sql). Verify under deployment-wide visibility. A missing row is an error, never a client default. Keep DirectoryReceipts, versioned classifications and organization types, confirmation mappings, UserPreferences, dictionary ownership, audit log and tenant policies in place. Verify the existing audit action constraint permits CREATED, UPDATED, REORDERED and DEACTIVATED. Rehearse [P4K acceptance](p4k.md). Roll out prerequisite SQL, API, then desktop. Roll back desktop first and drain requests before retiring the API. Retain the expanded audit check, history, receipts and saved settings. Revoke DELETE only if it was added here and no remaining caller needs it.

### P4J Employee management and firm-wide roles

Keep P4C permissions, P4D DirectoryReceipts, authentication/session fencing, user and assignment row versions, tenant policies and transactional USER, FIRM_WIDE_ROLE and USER_FIRM_WIDE_ROLE audit support. Before enabling the API, review and apply [p4j-credential.sql](p4j-credential.sql) using a GO-aware operator tool. Verify same-owner chaining for the procedure and Users, execute for the restricted API role and continued denial of hash reads. Never grant password hash SELECT. Verify the deployed runtime role name first. See [verification and rollback](p4j.md). Stage API before desktop. No client SQL configuration.

### P4I Cases, intake, Details and lifecycle

Requires P4C through P4H, the existing DirectoryReceipts schema, restricted runtime role, tenant policies, current case row versions, configured intake dates and duplicate reconciliation, case party roles, links and shares, case timeline and entity/PHI audit contracts. Check each tenant's presentation defaults, intake semantic mapping, practice areas and active statuses. Rehearse [the disposable checks](p4i.md) with the restricted API role. No P4I DDL, new service secret or additional table grants. Stage the API before enabling the desktop. Withdraw the desktop first for rollback, drain writes and preserve receipts, audits, cases and timelines. A binary rollback does not undo committed writes.

### P4H Calendar and deadlines

Verify the existing case date and confirmation migrations, per-firm CASE_CARD and CASE_OVERVIEW defaults and mappings, event rowversion, tenant policies, audits and P4D DirectoryReceipts first. A deployment owner applies [p4h.sql](p4h.sql) before the API, followed by the desktop. Verify both procedure EXECUTE grants for ShaleApiRuntime140 under restricted access. Do not grant table DELETE or runtime DDL. Rehearse [P4H checks](p4h.md) on disposable data only. For rollback drain writes, restore a compatible desktop and API pair and withdraw procedure access only after the last caller retires. Preserve receipts, notifications and audits.

### P4G Materials and Material Requests

Verify the [Materials deployment prerequisites](../case-materials-deployment.md), including request migrations, inventory trigger, trusted constraints, location and custody policies, tenant/creator receipt-token uniqueness and runtime grants. Check the configured request methods, active types and fulfillment statuses per tenant. Require P4D DirectoryReceipts, write fencing and audit permissions. No new migration, direct custody-event writes, desktop grants or credentials. Deploy compatible API before desktop. Rehearse [P4G](p4g.md) on isolated fixtures. Drain writes before restoring a compatible pair and preserve receipt tokens, request receipts, history and audit.

### P4F Case Updates and Timeline

Require the existing CaseUpdates soft-delete fields, eight-byte RowVersion, tenant-scoped access to Cases, Users, CaseUpdates and CaseTimelineEvents, PHI audit append, the session fence and the validated P4D DirectoryReceipts contract. Retain P4E revision-2 compatibility. No new DDL, role assignments, physical delete grants, desktop SQL access or service keys. Verify the existing configured LiveBus receiver accepts the Case EntityUpdated hint before relying on push. Polling remains authoritative. Rehearse [P4F](p4f.md) on isolated disposable fixtures. Upgrade API first, then desktop. To roll back, drain writes and restore a compatible pair, preserving receipts, row versions, history and audit.

### P4E Case Parties and case team

Keep both existing single-primary limits. Require [converted participant revision 2](../participant-revision-2.md), its readiness checks, matching desktop/API and all P4D prerequisites. Verify the existing runtime role can read the active membership and participant views and effective roles, select/insert/update CasePartyAssignments and insert CasePartyHistory. Rehearse [P4E](p4e.md) before enabling the client. Retain established scoped domain, audit, timeline and receipt permissions. No new tables, policy edits, primary changes or desktop grants. Do not grant DELETE for this migration. If rollback is needed, drain writes, preserve receipts and history, and restore a compatible revision-2 API and client together. Do not roll back conversion or reintroduce legacy writers.

### P4D directory prerequisites

For the [revision-aware build](p4d-closeout.md), obtain DBA approval for SQL Server Change Tracking and size retention and cleanup before enabling it on the target database. Do not change existing tracking settings blindly. In operator scope inventory existing tracked tables and any existing dbo.DirectoryCommitVersion, review and apply [the table and procedure migration](p4d-consistency.sql) before the API upgrade. Test rerun and execute dbo.DirectoryCommitVersion as the restricted runtime user. Expect one non-null bigint and a changed value after a committed synthetic tracked edit in staging. Stop on missing coverage or permissions. Do not grant table change-history access. Deploy the API before the matching desktop, preserve X-Shale-Directory-Revision through the proxy and route a browsing session to one instance. Test a first page, rename and continuation. Recheck write rates, restart rates and cleanup under representative load.

Drain clients before rollback. Restore the previous compatible API and desktop together. Preserve receipts and shared tracking. Only after dependency review may a DBA reverse newly added tracking and procedure grants using the preflight inventory. Restart API processes after restores or tracking resets to invalidate old generations.

The [follow-up](p4d-followup.md) adds a stricter deployment gate. Review the existing table before rerunning the migration. The migration grants SELECT and INSERT on first creation only and rejects unexpected existing definitions or grants. Do not drop existing receipts to resolve verification errors. Reconcile differences under operator change control. Run [effective permission verification](p4d-runtime-verify.sql) with the intended restricted API database identity. Stop if either check fails. Test-only scripts and the generated lab launcher are excluded from deployment. No new desktop permissions or role assignments are required.

After the session fence and audit prerequisites, review [receipt DDL](p4d-receipts.sql) in operator scope before enabling directory writes. Confirm the composite user key, tenant predicate, enabled filter and insert block, unique tenant/actor/request key and SELECT/INSERT only on receipts for ShaleApiRuntime140. Verify existing scoped directory and search reads, contact and organization aggregate writes including Contacts.OrganizationId, and audit append using disposable identities. No new desktop grants. Rehearse rollback by stopping new writes, draining requests and rolling back the API and UI together. Retain receipts and audit history for reconciliation. Do not drop protection or restore a previous contact snapshot over concurrent changes. See [acceptance holds](p4d.md).

The owner directed P4E to retain both single-primary-attorney and single-primary-legal-assistant database constraints. Both remain intact in P4D.


For the paged revision, verify SELECT for the six collection count sources, the Tasks aggregate and bounded assignee queries, and successful Case.Tasks.Read audit appends under the restricted API account. Verify the tenant predicate on Cases and the active membership projection. No new DDL is required for this revision. All entries require operator verification. This is neither a migration nor authorization to change a deployment.

| Area | Required evidence before release |
|---|---|
| Session, workspace and updates | Verify [P2](p2-desktop.md), [P3](p3-workspace.md) and [P4A](p4a.md) prerequisites under the API role including session rotation and revocation, instance ownership, preferences, policy and notifications. Verify SELECT on CasePrimaryResponsibilities and ActiveCaseUsers. |
| Parties, team and isolation | Verify the revision-2 conversion, tenant policies, foreign references and [Parties controls](operations.md). Check SELECT on dbo.ActiveCaseParties, dbo.EffectiveCasePartyRoles and dbo.CaseTeamRoleRows. Only the disposable copy received these three view grants. Do not expand CaseParties DELETE. |
| Dates | Check the [presentation migration](../sql/2026-09-24_case_date_presentation_configuration_phase1.sql), visible types and role mappings. Check each tenant has CASE_CARD and CASE_OVERVIEW configuration and intake resolves. The lab added only the missing synthetic Overview/intake selection. Verify populated dates separately. |
| Tasks | Follow [P4B deployment review](p4b.md), including TASK constraint, UX_TaskRequest, payload receipt contract, [permission verification](p4b-permissions.sql) and [replay tests](p4b-replay-test.sql). Preserve receipts and audit rows on rollback. |
| P4C writes | Verify restricted API reads of Users and UserSessions including SessionId, CurrentAccessJti, ExpiresAt and RevokedAt in the business transaction. Require bound sessions for overview, date confirmations and permission changes. Rehearse revoke, rotation and audit rollback. |
| P4C scale | Deploy the matching API first. Measure serializable section scans and lock times with representative volumes. The dashboard accepts up to 5,000 effective case statuses. |
| Firm permissions | Use a clean connection without ShaleClientId context. Reconcile counts against the independently approved firm inventory. Stop on 51205 or any discrepancy. Before enabling P4C, count roleless employees, verify the firm role foundation, run the [transactional migration](p4c-permissions.sql) under all-tenant review and apply only [reviewed runtime rights](p4c-role-acceptance.md). Run [verification](p4c-permissions-verify.sql), confirm tenant predicates and audit rollback. Never recreate the mapping to retry. |
| Overview | Require CASE_OVERVIEW_EDIT or active administrator for all five writes. Verify independent confirmation role policies and revision checks, including restricted runtime rights to read policy and append confirmations. Verify restricted reads of team, status, dates, updates, party, primary link and task projections. Verify versioned case edits, status and practice history, timeline, PHI read and CASE entity audit writes inside disposable rollback tests. Fail release on missing rights. |
| Remaining tabs | Keep Materials, custody, requests, Parties, calendar, updates and date confirmation schema changes in their own reviewed migration order. Check dependencies against the actual target schema before scheduling. These flows have no P4C deployment sign-off. |

## Initial evidence and next phase (historical)

The regenerated trace retains 290 legacy desktop entry signatures, 69 roots, 16 HTTP bindings and now 103 server routes. Nine unresolved compiler diagnostics remain. No legacy DAO was removed. See the [functional tracker](p4a.md).

Windows JavaFX ran against a disposable revision-2 ShaleDev copy with no SQL driver or application.properties. A connection guard allowed only the loopback API. The harness invoked the dashboard case callback, then fired the original Tasks and New Task controls. Light and Dark rendered, accelerated bearer renewals succeeded, logout returned to sign-in, and the guard recorded zero forbidden attempts. The initial Light open took 1,159 ms from callback to root detection. Three warm HTTP reads including PowerShell decoding took 50, 49 and 48 ms. Each load or refresh used one case GET plus independent session checks and workspace traffic. The initial 1,018-task projection was about 822 KB versus 18 KB for Overview.

Restricted API tests returned 200 for assigned, 404 for unassigned and 404 across tenants. Administrator access to the unassigned case returned 200. Description and status writes returned 204. A stale repeat returned 409. Only one practice area was available. P4B create and note retries retained IDs, changed payloads returned 409 and the created task appeared in the profile. SQL checks rejected 15 invalid contracts and passed three receipt checks.

Next migrate Case Dates and the coupled Details editor with typed occurrences, effective definitions, role-specific confirmation and draft recovery. Then tackle Parties and Team, followed by Updates, calendar, links, Materials and requests. The legacy implementations remain intact.

## Initial JavaFX evidence and regression notes (historical)

The administrator switched between two case routes, returned to the cached Tasks tab in 212 ms, then issued back-to-back navigation requests. The first case remained selected with Tasks visible. This was reuse in one window. The restricted employee created a dated synthetic task through New Task. SQL confirmed exactly one matching row on the active case. A subsequent sign-in as a different tenant showed the dashboard without the previous case.

| Before P4C | Overview | Tasks |
|---|---|---|
| [P4B dashboard](../previews/p4b-dark.png) | [Dark](../previews/p4c-overview-dark.png) | [Dark](../previews/p4c-tasks-dark.png) |
| [P4B editor](../previews/p4b-editor.png) | [Light](../previews/p4c-overview-light.png) | [Light](../previews/p4c-tasks-light.png) |

P4B did not expose an API-only profile. These are existing entry-point references. No paired legacy SQL screenshots or field-by-field parity evidence were obtained. The Light capture follows a synthetic status change. All new screenshots are synthetic.

Offline Maven runs on archived HEAD passed 147 focused, 270 affected and 294 critical tests. Counts overlap. The separate Case*Test expansion stopped in shale-data with six failures reproduced against 4365ef81 in CaseDateTypeLifecycleCutoverContractTest, CaseDatesFinalRuntimeCleanupContractTest, CaseDeadlineIdentityCutoverContractTest, CaseOverviewConfigurationContractTest, CaseSummaryDaoContractTest and CaseSummaryReportsContractTest. Python suites passed 15 credential guard, seven SQL OUTPUT, six SQL confinement and five deployment-binding checks.

With a one-second HTTP idle lifetime the harness denied new loopback connections for 34 seconds against a 25-second bearer. Renewal was interrupted, the reconnect gate appeared and automatic recovery returned to the case with the unsaved case-name text intact. This validates retention only. In a separate run the fixture administrator revoked the synthetic employee session while that edit dialog was open. The next renewal returned 401, sign-in returned and both the case and child dialog were absent. Neither test attempted to commit the draft.

Keep this draft on hold. Still require end-to-end task-detail navigation, actual card click versus callback invocation, assignment and completion propagation across two independent windows, profile role policy review, and a full data and appearance comparison including populated dates. Recheck edits while disconnected and after conflicting updates. Existing task editor tests are supporting evidence only.
