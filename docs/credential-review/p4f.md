# P4F — Case Updates and Timeline

Base 591cf3fd includes PR #2052. [Architecture](../../architecture/case-updates.md) and [deployment prerequisites](p4c.md#p4f-case-updates-and-timeline) describe the authenticated path. No schema change or extra desktop privileges.

## Existing behavior

* The rail and full tab share legacy cards, Markdown handling and saving dialogs. The existing creator may edit. Creator or current tenant administrator may soft-delete. Only administrators can include deleted rows. There is no restore control or medical-records prompt.
* Active case access is tenant scoped. No task-membership or overview-edit grant was added to update authorization. The server reconstructs scope from the session and checks the case before running existing DAO operations. Queries use the display zone, author IDs and timestamp/ID cursor. The desktop data adapter carries the deletion state and version omitted from the legacy bean contract.
* Existing case activity excludes task timeline entries. The recent assigned-case dashboard feed and overview remain on their established projections. Reconnect invalidates stale updates. The server emits a PHI-free case change marker only after a new successful commit. Receipt replay and rollback do not publish another hint.

## Windows evidence

Only the local disposable revision-2 ShaleDev_P4CDev copy was used. JavaFX ran with the SQL driver removed and an outbound connection guard allowing the loopback API alone. No blocked SQL attempts in the acceptance runs.

1. Used global search, a case card, the rail composer, View All Updates, search, the expanded Edit dialog and Save. The audit and stored edit reflected the authenticated creator. The Timeline control rendered 21 case events. The integration check compared event IDs and order with a separate SQL query.
2. Two independent JavaFX processes signed in as the same synthetic employee. Both editors reported the same starting text before either submission. The first save won. The second displayed a conflict and retained its draft. SQL confirmed the winning text and a single additional mutation audit.
3. Stopped the isolated API with text in the composer. The shell displayed the reconnect gate. Restarting the API restored the same draft through multiple refreshes. Submission cleared the composer and produced exactly one stored update.
4. An isolated barrier paused response delivery after commit. After an independent SQL receipt observation, HTTP cancellation and replay yielded one audited update. A temporary receipt trigger forced failure in a separate transaction. No note, case version change, successful audit or receipt survived.
5. Independent API sessions verified cross-firm denial, spoofed actor fields, creator-only edit, stale edit/delete rejection, administrator deletion and deleted visibility. Compared all three sort orders over three keyset pages. Verified literal special characters, single and multiple authors, through-date exclusion and matching overview/dashboard projections after add, edit and delete.
6. With 51 tagged updates the JavaFX text filter rendered items 51 through 2, Next showed item 1 and Previous restored the original order. Confirming Delete Update on item 51 displayed items 50 through 1. SQL confirmed only the newest row was soft-deleted. Selected an author through Choose users and Apply and verified the active selection control.

## Checks

* `mvn -o -B -pl shale-server,shale-desktop -am '-Dtest=CaseActivityControllerTest,InvalidationEventPrivacyContractTest,CaseUpdateQueryTest,CaseDaoCaseUpdatesQueryTest,CaseUpdatesPagingJdbcTest,CaseDaoMedicalRecordsRequestedUpdateTest,CaseControllerMedicalRecordsSafeguardSourceTest,CaseUpdateDeletionTest,CaseTimelineDescriptionTest,CaseUpdatesNarrativeEditorTest,CaseUpdatesWorkspaceTest,CaseUpdateEditorTest,CaseTimelineCoverageContractTest,CaseTimelineWriterTest,CaseProfileControllerTest,DirectoryControllerTest,DesktopWriteFenceTest,MyShaleControllerBoardLayoutTest' '-Dsurefire.failIfNoSpecifiedTests=false' test` — 85 passed. Scope includes the case update service and JDBC queries, workspace, cards, medical prompt safeguard, timeline, privacy, write fence, receipt and dashboard contracts.
* `python -B build/test-selection/select_tests.py --base 591cf3fd --head HEAD --plan-output target/p4fplan.json --output target/sel.md` at implementation commit 0d02f44a, then `mvn -o -B @opts` with the selected arguments — 270 passed. `mvn -o -B test` — 294 critical passed. Suite counts overlap. The optional historical full profile was not run.
* `python -B -m unittest discover -s build/scripts -p test_credential_guard.py` — 15 passed. `python -B -m unittest discover -s build/sql-output -p test_output.py` — seven passed. `python -B build/sql-output/check.py` — zero findings at 74 sites.
* `git diff --check 591cf3fd`. Static inventory regenerated with 69 roots, 147 API mappings, 1,011 entries and nine existing compiler resolution diagnostics. Static totals include retained legacy code.
* `./docs/credential-review/p4f-test.ps1 -Barrier -BrowseFixture` on the loopback API after readiness. Requires the isolated Cedar and Lumen test users, assigned case 1, revision-2 data, P4D receipts and exclusive use of the disposable copy. Use the lab-only copy generated by `python -B docs/credential-review/p4d-barrier.py` with the P4E rehearsal launcher procedure. The script creates synthetic updates and a temporary receipt fault trigger. The optional browse fixture adds 51 uniquely tagged entries for the JavaFX check.

## Recommendation

Integration staging after the register checks. The loopback lab does not establish deployed LiveBus delivery. Validate the receiver and cross-platform window behavior in staging. Replay evidence covers a live document and reconnection, not process termination. The existing timeline reader returns the full non-task case history. Very large histories and macOS were not exercised. The previously documented Settings theme/search issue remains outside P4F.
