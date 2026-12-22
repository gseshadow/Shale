# Participant migration review at 4e285892

See participant-impact.txt for candidate consumers and test impact by path. This is a lexical inventory, including migration scripts, not proof of runtime use.

CaseDao intake writes CaseUsers directly. Overview uses a single selected row (role 4 or primary role 11). Its assistant update matches on role as well as user, so a roleless member may get another row. CaseTeamMembershipDao reads a separate assignment collection. Its full replacement checks membership versions but can miss role-only edits and physically deletes absent members and their role history. TeamEditorDialog can move protected responsibility separately. Preserve single assignments and ordinary attorney (7) and legal_assistant (11) by stable definition keys. One RoleId cannot project both responsibilities for the same user. Inventory conflicts before enforcing uniqueness. Never change application Roles.

CaseDao intake orders contacts by IsPrimary and falls back to role name for missing keys. Search uses party and opposing semantics. Related cases retain relationship IDs. Keep original CaseParties rows, primary flags, notes and IDs through cutover. Resolve one canonical association per tenant, case and typed entity only after review of duplicates. Add role children with nullable Side overrides. Preserve explicit equal overrides. Do not classify generic party, provider or counsel by label. Keep compatibility readers until intake, related cases, search, exports, summary, minimized API and MCP fixtures agree.

## Deployment gates

1. Run read-only inventory per tenant. Resolve ambiguous groups manually. Test synthetic duplicate, roleless, missing side, renamed and inactive cases.
2. Before enabling writers add tenant composite references, strict RLS, lifecycle and version columns, filtered uniqueness and effective tenant lookup overrides. Reconcile under case locks with actor-aware audit. Repeat and verify zero new rows. No reconciliation on read.
3. Upgrade service and desktop together before enabling multiple roles. Validate actor, access, versions and effective definitions inside each transaction. Use entity-action audit before commit for membership, responsibility, assignment, override, notes and catalog changes. Extend allowlists before new events. Preserve PHI read audit on directory and case views. Never log notes. Local filtering of already loaded options adds no sensitive read or mutation.
4. Verify both themes, keyboard, small windows, stale saves, cancel, restoration, and cross-view refresh. Disable new writes on rollback and retain additive history. Do not resume legacy destructive writes after conversion.

These are deployment prerequisites, not an approved write migration.

## Internal cutover

Deploy only after the existing CaseUsers tenant and RowVer migration, CaseTeamMemberRoles, and team audit allowlists. Stop all old desktop writers before reconciliation. Inventory duplicate groups, including inactive cases. Resolve manually using the original rows and references. The single RoleId compatibility projection cannot express two responsibilities on one membership. The service rejects this conflict and does not demote the other responsibility.

Review docs/sql/participant_primary_reconciliation.sql in a restored tenant clone. The default transaction rolls back. Compare planned counts against missing keys, verify tenant overrides, include a removed assignment, then test an approved commit in the clone and repeat expecting zero. No actor is inferred for deployment backfill. Capture the operator and counts in deployment history. For recovery retain a restorable snapshot and a record of newly inserted IDs before committing. Never blindly delete a role created or edited after cutover.

Runtime primary changes use CASE UPDATED and member and role events in the existing transaction. A case-level update does not encode prior and next primary IDs. Detailed responsibility metadata remains an audit gap. Ordinary team removal still needs a historical storage migration before rollout. Validate assistant reassignment, clearance, attorney replacement, ordinary role retention, changed RowVer rejection, and rollback on failed audit in SQL Server before deployment.
