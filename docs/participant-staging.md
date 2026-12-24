# Case Parties staging checklist

## Conversion procedure

Use the [revision 2 sequence](participant-revision-2.md). During step 5 put only independently verified pairs in the private conversion batch at the Caller marker. Supply TenantId, CaseId, ContactId, PrimaryId and SecondaryId in that order. Leave the list empty for tenants without approved pairs. Keep the same inputs for preview, apply and rehearsal. Never commit filled batches. Review all dispositions **before** applying. A committed review disposition is frozen by the migration map, so adding approvals later requires a clean restore and replay.

Two rows may share an assignment only for the same tenant, case, contact, scoped Caller role ID and resolved affiliation with one explicit true and one explicit false primary flag. The existing note, dependency, scope and identity checks still apply. A missing side resolves to Unspecified. A mismatch requires review. The canonical row retains the sole nonblank note, breaking ties by ID. Both source flags and payloads remain on their original rows and in the ledger. Neither flag becomes a user-editable control. Each source gets one CASE_PARTY update and the assignment gets one CASE_PARTY_ASSIGNMENT addition in the existing transaction and audit schema. No new audit fields or sensitive payloads.

Use [the narrow role lookup](sql/participant_role_inventory.sql) only on the verified encrypted inventory connection. Keep results private. The mapping allowlist in participant_role_mapping.sql covers judge, expert, employer, witness, court, other and insurance_carrier. Verify meaning, owner, prior key and actor before supplying mappings. Retain unmapped custom IDs including existing references. Do not infer keys from display text.

### Final catalog decisions

In the private owner batch at the mapping marker, supply the six existing approved records unchanged. Add the approved tenant Carrier ID to @approved with its actual owner, verified same-tenant actor, NULL prior key and insurance_carrier. Put the approved active unkeyed Provider ID, owner and frozen count of all original references in @keepCustom. Keep these inputs outside version control. Do not select by label, remap Provider, or substitute Treating Provider. Require seven mapping events on a clean rehearsal and zero additional events on repeat. A changed owner, prior key, disabled definition, contact-linked Carrier, conflicting key or changed custom reference total requires review.

An insurance carrier is the underwriting organization. Select it for an organization, with its representatives linked under appropriate contact roles. The tenant definition shadows the global definition for the same key. Retain both underlying IDs for historical resolution. Provider remains selectable as a separate active custom definition. Compare every frozen link by original ID and role ID against the ledger, including deleted cases, before authorizing traffic.

### Seven-mapping replay

The earlier six-mapping rehearsal below is historical. The expanded synthetic fixture uses the same two-tenant restore and Caller pairs. In a fresh Catalog2037 copy, use unkeyed Test B (description Insurer, zero references) as the tenant carrier and Test A (description Custom service) as the retained role. Seed 177 Test A links including 15 deleted-case links and 52 primary flags. Retarget only disposable database guards in private fixture copies. Repeat mapping, catalog seeding and conversion. The expected total increases by one mapping event to 10,632. The remaining reconciliation counts are unchanged.

Run build/participant-replay-check.sql after certification and before application writes. With the isolated SQL Express runtime login and test classpath described below, run ParticipantAcceptance with JVM option -Dparticipant.fixture=catalog. This mode is read-only and checks tenant overrides, global fallback, typed choices, legacy picker visibility and unkeyed custom identity. The native run passed with 162 current assignments and 15 untouched historical references for the custom definition. Repeat passes wrote no additional mapping events.

## Requirements and test impact

Use these checkpoints for future runs. The isolated results below record the completed pass.

| Behavior | Implementation and verification |
| --- | --- |
| Internal catalog, roleless membership, multiple team roles, protected independent responsibilities, retained ordinary roles, unchanged firm permissions | CaseTeamMembershipDao, CaseTeamEditorState, participant_team_conversion.sql. Repeat reassignment, independent clearing and restricted-account checks. |
| External catalog, search, roleless associations, contact and organization scope, multiple roles | PartyCatalogEditor, ParticipantEditor, PartyAssignmentDao, participant_catalog.sql. Verify inactive and tenant-specific definitions and all role pickers. |
| Affiliation administration, required defaults, optional suggestions and inherited or explicit overrides | ParticipantEditor and PartyAssignments. Test equal overrides and changes to the default. |
| Unified search, type filters, quick creation, duplicate prevention, Save & Add Another, notes, no external primary control | ParticipantEditor, PartyAssignmentDao. Repeat both quick-create paths, cancel, retry and reload. |
| Collapsible groups, counts, empty sections, contextual Add, search, combined filters, role, affiliation and entity grouping | ParticipantsPane, ParticipantGroups and ParticipantGroupsTest. Verify one identity across several groups. |
| Profile navigation, edit separation, Overview refresh, removal, restoration, themes | ParticipantAcceptance, ParticipantVisualTest and packaged desktop. Repeat reopen, narrow and wide windows and both themes. |
| Archived identity preservation and exclusion from new assignments | CaseDao directory joins retain identity, PartyAssignmentDao.requireEntity checks availability, participant_conversion.sql preserves typed source IDs. Verify archived cards and blocked new assignments for both entity types. |
| Migration history, rollback, repeated Caller and audit cardinality | participant_conversion.sql, participant_map.sql, participant_reconcile.sql, build/test_participant_pairs.py and build/participant-replay-check.sql. Repeat forced audit failure, restart and repeat execution before certification. |

Run python -m unittest discover -s build -p "test_participant*.py". The portable test executes only the grouping CTE and row selection predicates with resolved synthetic inputs. It cannot test SQL Server transactions, collation, permission enforcement or triggers.

Use an isolated SQL Express compatibility 150 restore with synthetic users and restricted runtime identities for the full sequence. Keep the original two same-side Caller pairs. Insert [synthetic pair inputs](../build/participant-replay-pairs.sql) at the marker only in that replay. Preserve 778 distinct-role pairs with one override each. Include eight archived singles, six archived source rows in multi-role groups and two archived unkeyed singles. Keep 235 deleted-case rows. Expect 3,555 source rows, 3,320 current source rows, 2,540 current parents, 3,318 effective assignments, 778 overrides and 10,631 conversion audit events with the prior mapping fixture. Run the replay assertions after certification. Repeat separately with unapproved pairs and incompatible notes and verify certification refuses them.

## Isolated acceptance record

The native SQL Express rehearsal used engine edition 4, compatibility 150, two synthetic tenants, separate worktrees, private local profiles and restricted runtime logins. The application source included the Caller implementation at 320f0caa. Only the database-name guard in private copies of the replay helpers was retargeted to fresh disposable restores. No production records were loaded.

| Check | Observed before application writes |
| --- | ---: |
| Original CaseParties rows | 3,555 |
| Deleted-case history | 235 |
| Current source rows | 3,320 |
| Consolidated current parents | 2,540 |
| Effective roles and active child assignments | 3,318 |
| Affiliation overrides | 778 |
| Source updates audited | 3,320 |
| Assignment additions audited | 3,318 |
| Total migration events including fixture mapping | 10,631 |

Both same-side Caller pairs retained their two original IDs and opposite flags, with one child per pair. No distinct-role substitution was used. A second pass returned the same counts. A clean repeat on a second restore also passed the application-facing projection, original-ID and audit checks. Team consolidation retained 2,077 current members including 55 dual holders, moved 55 links and added 1,800 inherited links. The archive fixture had eight ordinary singles, two unkeyed singles and six source rows in multi-role groups.

Unapproved pairs and incompatible nonblank notes each stopped certification with 51814 in separate rollback transactions. An injected assignment audit error rolled back the party batch with zero changed parents, assignments or party map rows. The already committed team checkpoint survived. Preview and apply then succeeded with the same synthetic pair list. Run the replay checks before any application writes. These figures are fixture assertions, not production observations.

### Application evidence

- The pre-expansion API rejected desktop login with 503 and the JDBC readiness probe reported ORIGINAL. The certified fixture reported revision 2 VERIFIED. The API accepted desktop login and returned 200 for case search, assignments, details, case tasks, assigned tasks, task detail, updates, contact detail and unread notifications.
- Restricted JDBC exercised roleless team membership, both directions of independent primary clearing, reassignment, stale saves, restoration, restricted administration, catalog scope, inactive-role retention, explicit equal overrides across default changes, concurrent edits, duplicate additions and failure of the audit insert. Linked directory deletion, archive rollback, competing association creation and selection passed. Archived contacts and organizations kept their labels and could not be newly assigned.
- The extended JDBC command is `java -Dparticipant.stage320=true -cp <test-classpath> ParticipantAcceptance replay` on the dedicated Stage320 synthetic profile. Compile build/ParticipantAcceptance.java with shale-data, shale-core and the SQL Server JDBC runtime. Use only an isolated test secret. The fixture expects synthetic archived contact and organization ID 3 in cases 4 and 3, a dual member in case 3 and a consolidated global Caller in tenant 2 case 2. No arbitrary target URL is accepted.
- Two packaged JavaFX clients ran with independent profiles and a loopback-only test adapter. Checked type filters, contextual Add, existing-entry edit routing, quick creation of both entity types, cancel and retry, Save & Add Another, roleless organization, two-role contact, neutral suggestion, notes, role and affiliation administration search, internal required badges, grouping and combined filters. The contact appeared in two groups and counted once. Removal, restoration, profile navigation, reopening, Overview refresh, archived cards, restricted account visibility, narrow and wide windows and both themes were exercised. Saved notes, two roles and one override were confirmed in SQL.
- The restored fixture initially lacked Case Date presentation defaults. Seeding only the existing configuration and selection defaults from the dated configuration migration on the disposable copy resolved the Overview diagnostic. Include those defaults when preparing future synthetic fixtures.
- The application refused attorney clearing even on a dual member. The corrected command requires an expected holder when clearing the attorney. Overview offers Remove only for an existing assignment. The same case transaction checks the expected holder and retains the other responsibility and ordinary roles.

### Corrected build and decision

On ba910938, 15 focused tests, 478 affected tests, 294 critical tests and the JavaFX participant visual test passed. The seven portable pair tests, selector Python checks, UI resource validation and 73-site SQL OUTPUT inventory passed. Repeated restricted JDBC lifecycle and concurrency checks, all nine API reads and two-session packaged login succeeded. On the corrected app image the attorney Remove action left the same membership ID, assistant bit and both ordinary roles. Reassigning through the eligible picker restored all four badges. Both logouts returned 200. The local adapter restricts traffic to loopback and uses isolated app data. This was an unsigned test image.

**Recommend source merge into codex/latest.** The new builds require a verified revision 2 database. Keep them isolated from shared legacy databases. No release, installation or database change follows from the source recommendation. The prior advisory and style baseline failures remain documented separately.

## Staging boundary

Use a separate worktree and per-branch private launch profile pointed only at the migrated and certified disposable database. Keep shared ShaleDev and pre-conversion builds paired. Confirm login refusal on the old schema before switching development builds. Repeat the Maven selector, critical suite, SQL OUTPUT inventory, restricted JDBC, API and packaged desktop checks on the integrated head. Keep staging pending until these pass and development profiles are isolated.

Production separately requires private role and pair verification, independent counts, tenant isolation and writer controls, representative timed recovery, signed client acceptance and an approved cutover. The replay helper is never part of production deployment.
