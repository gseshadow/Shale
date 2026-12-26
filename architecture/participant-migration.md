# Case participants review and cutover

> Release hold. The [compatibility assessment and cutover runbook](../docs/participant-release.md) supersedes earlier sequencing and readiness guidance.

[Dependency inventory](../docs/participant-impact.txt) · [Baseline](../docs/participant-baseline.md) · [SQL package](../docs/sql)

See [SQL Express and desktop acceptance](../docs/participant-acceptance.md) for executed checks, the required runtime grants and the remaining review gates. The checklist below is for deployment rehearsal.

## Release boundary and audit review

The database owner controls revision 1 certification. Auth and runtime pool checkouts require the verified checkpoint. Ordinary background work uses these same pools. Deployment changes belong in the restricted operator change log and require no tenant audit event. Session revocation retains the existing session security audit. The new deletion boundary reads only directory and association keys under tenant policy and returns only currently visible navigation targets to the initiating administrator. It introduces no additional clinical fields or audit payloads. Case opening follows existing navigation and read-audit paths. A blocked deletion mutates nothing. A successful archive writes one CONTACT or ORGANIZATION DELETED event with tenant, SQL actor and stable entity identifier on the mutation connection. No association is removed. Existing audit storage supports both combinations.

## Findings at 4e285892

Overview selected a single legacy CaseUsers row while the team editor used separate role links. Matching by role as well as user could miss an existing roleless membership. Full team replacement checked member versions but could miss concurrent role edits and physically delete members and their links. The legacy assistant identifier also represents an ordinary role. Only the dedicated case assignment may confer primary responsibility. Application permissions and firm roles stay separate.

CaseParties mixed identity, role, side, notes and primary flags on one row. Intake could create two rows when the caller was the client. Related cases use original association IDs. Caller, represented contact and counsel lookups sort using legacy flags. Side labels were cached across tenants and grouped into a fixed list. The inventory covers candidate references by path. It does not prove every external consumer works with multiple roles.

## Review order for draft #2037

1. Review the inventory, preflight and baseline in e1e0ea4d, 4b5f7059 and c434167d. Review selector changes in 3ee22633.
2. Review internal responsibility locking, inherited roles and stale edits in 227096db and 541d8da1, then team removal and restoration in f38a0367. Changes retain former primary users as members with their ordinary roles. The database still supports one legacy RoleId per membership. Conflicting dedicated responsibilities require operator review.
3. Review typed identity, catalog and assignment validation, schema and audit together in 340a6657, d1a00485 and 5e1dbe63. An explicit override equal to a default remains an override. An omitted override follows default changes. Managed edits check the association version. Parent history and assignment intervals preserve prior data.
4. Review Settings in 40c52bb5, the adaptive editor in bcd2a85e, grouping in 36d81643 and the visual harness in b840491d.
5. Review downstream compatibility and history in be641997, 88c9ed34, a4666f05 and 00df472b. Merge the whole reviewed branch into codex/latest only after the gates below. Intermediate commits are not standalone deployments.

## Compatibility

ActiveCaseUsers and ActiveCaseParties omit removed rows. EffectiveCasePartyRoles projects managed assignments and effective affiliations for role-aware readers, preserving roleless associations and unmigrated legacy rows. Party lists that need one card per association read parent identities separately. Contact and organization IDs occupy different namespaces.

Legacy IsPrimary is visible only for the original projected role. No new per-role primary flag exists. Older Overview caller and counsel pickers still use the compatibility field. A conflicting legacy primary selection rolls back. New intake shares one association for caller and client and retains the first parent projection. Secondary roles remain available to ordered role lookups. Confirm caller selection with several contacts before cutover. Conflicting notes or affiliations require explicit editing. Never infer a role from a similar name or merge ambiguous identities automatically. Legacy duplicate groups remain for review and cannot be edited as migrated records.

## Deployment gates

1. Use a restored, isolated tenant clone. Verify existing CaseUsers tenant security, RowVer, team role migrations, and canonical entity-action audit constraints. Take a restorable snapshot. Stop legacy writers. Run participant_preflight.sql per tenant before changing the schema. Inventory inactive cases too. Resolve duplicate memberships, conflicting primaries and referenced party IDs with the data owner.
2. Review and apply participant_team_history.sql, participant_catalog.sql, participant_associations.sql and participant_audit.sql in that order in the clone. The catalog step requires the approved migration principal outside tenant context. Apply the reviewed [participant object grants](../docs/participant-acceptance.md#migration-observations) to the restricted runtime role. Check existing column types, grants, security policies and user-defined lookup collisions. Verify tenant isolation using restricted app identities.
3. Set tenant context for participant_primary_reconciliation.sql and participant_conversion.sql. Both default to rollback. Review exceptions and counts before testing apply mode in the clone. Preserve operator identity, counts, original IDs and exception decisions in the migration record. Repeat expecting no further changes. Confirm no history was reactivated.
4. Test the upgraded service and desktop together. Verify search, summaries, timeline, related cases, directory cards, exports and minimized API projections. Keep old writers disabled. Roll back by quiescing writes and restoring a verified consistent snapshot with a plan to replay later changes. Retain audit history. Do not resume destructive legacy writes over converted data.

## Manual acceptance checklist

- [ ] Use two tenants and restricted users. Confirm settings authorization, active definitions, overridden labels and colors, historical assignments, and no cross-tenant reads or writes.
- [ ] Add a roleless team member. Assign attorney and assistant through their dedicated controls. Reassign and clear where supported. Verify prior ordinary roles, distinct badges and protected controls in Overview, Practice & Team, Parties and the editor.
- [ ] In two sessions edit roles and responsibilities. Reject stale changes. Force an audit failure and verify rollback of every related write. Inspect actor, case and entity IDs without note text in audit metadata.
- [ ] Create a caller who is also a client. Add a second role, an explicit equal override and a different override. Change defaults and verify inherited affiliations, preserved notes, directory identity and correct counts. Exercise legacy collision review.
- [ ] Create a contact and an organization from search. Test no matches, delayed responses, Change, Cancel, Save and Add Another. Verify no duplicate association after retry. Open profiles separately from assignment editing.
- [ ] Filter, regroup, expand, collapse and add from empty sections. Remove and restore both internal and external participants. Verify retained identity, active projections, prior roles and history after reopening.
- [ ] Check both themes at narrow and wide sizes, keyboard navigation, scrolling, popups, focus, long labels, button visibility and contrast on a native desktop. Synthetic screenshots do not establish interactive acceptance.

## P4E authenticated desktop

[Acceptance and deployment](../docs/credential-review/p4e.md) extend the converted revision-2 contract. The existing CaseController, ParticipantsPane, team and participant editors consume ParticipantView through a per-document DirectoryClient. Fixed case and catalog endpoints reuse CaseServiceAdapter. Explicit commands reconstruct tenant and actor from the authenticated directory transaction. Case visibility follows the existing active-user and tenant checks in the participant DAOs. Settings mutations and team-role administration require current administrator status. Attorney eligibility and both single-seat limits remain in the responsibility writer. Contact and organization choices use the same five-match DAO queries as the original dialog.

### Audit compatibility

A case participant projection writes Case.Parties.Read through AuditLogDao in the same transaction. PartyAssignmentDao owns parent, role and affiliation changes and history. CaseTeamMembershipDao owns team, role, primary and timeline changes. Role definition writers, inline contact creation and the P4D organization aggregate retain their entity-action audits. The existing receipt is scoped by tenant, actor, request ID and operation/payload digest. It commits with these events only after the final session fence. No schema change. Existing searchable suggestions, lookup labels, filters and opening/closing dialogs do not generate individual audit rows. Do not copy search text, contact data, notes, row versions or service exceptions into audit metadata.
