# Case Parties staging checklist

## Conversion changes awaiting SQL Express acceptance

Use the [revision 2 sequence](participant-revision-2.md). During step 5 put only independently verified pairs in the private conversion batch at the Caller marker. Supply TenantId, CaseId, ContactId, PrimaryId and SecondaryId in that order. Leave the list empty for tenants without approved pairs. Keep the same inputs for preview, apply and rehearsal. Never commit filled batches. Review all dispositions **before** applying. A committed review disposition is frozen by the migration map, so adding approvals later requires a clean restore and replay.

Two rows may share an assignment only for the same tenant, case, contact, scoped Caller role ID and resolved affiliation with one explicit true and one explicit false primary flag. The existing note, dependency, scope and identity checks still apply. A missing side resolves to Unspecified. A mismatch requires review. The canonical row retains the sole nonblank note, breaking ties by ID. Both source flags and payloads remain on their original rows and in the ledger. Neither flag becomes a user-editable control. Each source gets one CASE_PARTY update and the assignment gets one CASE_PARTY_ASSIGNMENT addition in the existing transaction and audit schema. No new audit fields or sensitive payloads.

Use [the narrow role lookup](sql/participant_role_inventory.sql) only on the verified encrypted inventory connection. Keep results private. The mapping allowlist in participant_role_mapping.sql covers judge, expert, employer, witness, court and other. Verify meaning, owner, prior key and actor before supplying mappings. Retain unmapped custom IDs including existing references. Do not infer keys from display text.

## Requirements and test impact

These are source inspection checkpoints, not a new desktop pass.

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

## Staging boundary

Use a separate worktree and per-branch private launch profile pointed only at the migrated and certified disposable database. Keep shared ShaleDev and pre-conversion builds paired. Confirm login refusal on the old schema before switching development builds. Repeat the Maven selector, critical suite, SQL OUTPUT inventory, restricted JDBC, API and packaged desktop checks on the integrated head. Keep staging pending until these pass and development profiles are isolated.

Production separately requires private role and pair verification, independent counts, tenant isolation and writer controls, representative timed recovery, signed client acceptance and an approved cutover. The replay helper is never part of production deployment.
