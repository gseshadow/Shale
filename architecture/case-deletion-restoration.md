# Case deletion and restoration audit contract

`Cases.IsDeleted` is a reversible lifecycle state, not a cascade operation. The desktop delete and
restore UI paths terminate at `CaseDetailService` and the authoritative `CaseDao` transaction. The
DAO obtains the actor exclusively from the authenticated `PrincipalUserId` database session context
and verifies both actor and case against the session tenant.

Every successful state transition atomically updates the case using its `RowVer`, appends one
`EntityActionAuditLog` row, and appends one `CaseTimelineEvents` row. The stable vocabulary is
`CASE / DELETED` with timeline type `CASE_DELETED`, and `CASE / RESTORED` with timeline type
`CASE_RESTORED`. Both records use the same UTC occurrence time and authoritative case, tenant, and
actor identifiers. Audit metadata is restricted to `CASE_ID`; names, descriptions, notes, and other
PHI are prohibited.

Timeline history is append-only during these operations. Reads join timeline rows to case identity
and tenant, not active/deleted state, so lifecycle events remain queryable while deleted and all
preserved events are visible when restored. A missing, cross-tenant, already-transitioned, or stale
case changes no rows and writes no audit or timeline record. Any audit/timeline failure rolls back the
case transition. No historical lifecycle records are synthesized.

## Authenticated workspace (P4I)

The [case management adapter](../docs/credential-review/p4i.md) uses the authenticated database principal and DirectoryController transaction. Delete takes the case update lock and compares the version captured before confirmation. Restore supplies the deleted search row version to the existing DAO. The server checks administrator or attorney flags independently of the desktop. Deleted search results retain their administrator-only visibility. Neither transition uses CASE_OVERVIEW_EDIT. The original entity-action and timeline events share the receipt transaction. No schema change.

The same boundary covers intake, mandatory date witnesses, contact merges, link shares and Details. Existing DAO PHI update and entity events remain authoritative. The API records sensitive Details and summary reads and export through the existing audit service. UI selection and paging do not create synthetic mutation events. The existing CASE action vocabulary has no CREATED action. Intake retains its existing child audits and receipt without fabricating a CASE update.
