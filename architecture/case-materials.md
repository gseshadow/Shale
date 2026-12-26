# Case Materials Architecture

*Phase 0 status: architecture discovery and design only. Do not create production migrations or application code from this document without a later implementation phase.*

## Established architecture discovered

Case Materials must extend Shale's existing audit architecture rather than invent a second framework.

* PHI field auditing is field-oriented. `PhiFieldRegistry` is the source of truth for PHI-bearing table/field pairs, and `PhiAuditService` writes CREATE/UPDATE/DELETE field changes for registered fields into `dbo.AuditLog` through `AuditLogDao`.
* PHI read/view auditing already exists at screen/section intent level through `PhiReadAuditService`; it writes `action=READ;screen=...` rows to `dbo.AuditLog` with a short dedupe window. It is not field-render-level telemetry.
* Non-PHI entity-action auditing is append-only in `dbo.EntityActionAuditLog`. `EntityActionAuditDao.append(Connection, EntityActionAuditEvent)` inserts tenant, actor, entity, action, parent context, source, correlation id, and strictly allowlisted metadata on the caller's SQL connection.
* Entity-action audit entities/actions/metadata are compile-time allowlists in `EntityActionAuditEvent`. Current allowed entity types are `LINK_TYPE`, `CASE_LINK`, and `CASE_LINK_SHARE`; current actions include create/update/delete, activation/deactivation, primary/reorder, add/remove, and override/reset semantics.
* Entity-action metadata may contain only stable IDs and non-sensitive state markers. Existing guards reject or ignore URL, description, note, name, email, phone, credential/password/token, RowVer, SQL, exception, command, and DTO-like content.
* The audit table is strict tenant-owned: non-null `ShaleClientId`, `ActorUserId`, indexes by tenant/time, tenant/entity, tenant/actor, tenant/parent, and RLS through `sec.fn_FilterByTenant(ShaleClientId)`. It is not overlay/global data.
* Current Case Link and Link Type mutations audit through the DAO-owned transaction seam in `CaseDao`: the business row change and entity-action audit insert use the same `Connection` before commit. If the audit insert fails, the mutation must roll back.
* Audit viewer reads are tenant-scoped, admin-only, read-only, bounded, and keep PHI Audit rows separate from Entity Activity rows rather than projecting entity actions into fake field changes.
* Settings Link Type administration is audited through entity-action events for tenant custom/override creation, updates, activation/deactivation, override reset, and removal. Global defaults are not directly mutated by tenant Settings.
* Case Timeline and Task Timeline entries are operational chronology records. They are not substitutes for security/compliance audit entries.

### Audit gaps and ambiguities for later phases

* `EntityActionAuditEvent.EntityType`, SQL check constraints, migration contract tests, viewer metadata rendering, and live-update audit invalidations must all be extended before Case Materials entity-action writes can ship.
* `PhiAuditService.OBJECT_TYPE_IDS` and `PhiReadAuditService.OBJECT_TYPE_IDS` do not yet contain Material Request, Material Follow-up, Material Item, Material Type, or future custody event object types.
* Existing PHI write audit stores field values in `dbo.AuditLog.StringValue`. For Case Materials, later phases must decide which fields may be audited with raw values, which require redacted markers only, and whether any new PHI fields should avoid old/new raw value storage.
* Sensitive read coverage exists for PHI views, but entity-action audit currently focuses on mutations. Later phases need an explicit seam for sensitive opening/downloading of electronic materials that preserves actor, tenant, case, item, source, and non-sensitive metadata without recording URL, filename content if sensitive, tokens, or document text.
* Case Timeline activity creation and `Cases.UpdatedAt` touching are domain concerns and must be transactionally coordinated with Material mutations, but they must not be used to satisfy audit requirements.

## Domain boundaries

Case Materials is a case-owned operational area for tracking efforts to obtain materials and items the firm receives or holds. It is not a file-storage subsystem, not an external credential vault, not a replacement for Contacts/Organizations, not a replacement for Tasks/Calendar reminders, and not the immutable security/compliance audit log.

Primary concepts:

1. **Material Request**: an effort to obtain outside material for a case.
2. **Material Item**: material actually received or held by the firm; may be linked to a request or unsolicited.

Supporting concepts:

* **Material Type**: global-plus-tenant overlay lookup such as Medical records, Billing records, Police report, Photographs, Other.
* **Material Format**: separate format lookup or constrained value such as electronic file, paper, CD/DVD, email, portal access, physical object. Format must not be collapsed into Material Type.
* **Material Request Follow-up**: append-only operational history of follow-up attempts.
* **Future Material Custody Event**: append-only history of physical custody/location transfers, release, return, destruction, and chain-of-custody notes.

## Proposed schema-level design (no Phase 0 migration)

### dbo.MaterialTypes

Global-plus-tenant overlay lookup. Use `ShaleClientId NULL` for global defaults and tenant id for overrides/custom rows.

Recommended columns: `Id`, nullable `ShaleClientId`, `SystemKey`, `Name`, `Description`, `Color`, `SortOrder`, `IsActive`, `IsDeleted`, `CreatedAt`, `CreatedByUserId`, `UpdatedAt`, `UpdatedByUserId`, `RowVer`.

Indexes/policies: filtered unique `SystemKey` per scope, active list index by `(ShaleClientId, IsDeleted, IsActive, SortOrder, Name)`, and overlay RLS through the established global-or-current-tenant predicate if present. Effective service reads must prefer current-tenant rows over global rows with the same non-null `SystemKey` and include tenant custom rows.

### dbo.MaterialFormats

Deferred. Phase 1 may use a constrained application enum or create an overlay lookup only if Settings administration is in scope. Keep as a separate FK/value from Material Type.

### dbo.MaterialRequests

Strict tenant-owned aggregate root under Case.

Recommended columns: `Id`, `ShaleClientId`, `CaseId`, `MaterialTypeId`, optional `Title`, `Description`, `RequestedByUserId`, `AssignedToUserId`, `RequestedFromContactId`, `RequestedFromOrganizationId`, `RequestedFromText`, `RequestMethod`, `RequestedAt`, `RelevantStartDate`, `RelevantEndDate`, `Status`, `ExpectedResponseDate`, `NextFollowUpAt`, `FirstReceivedAt`, `FullyReceivedAt`, `ClosedAt`, `ClosedByUserId`, `ClosureReason`, `Notes`, `IsDeleted`, `DeletedAt`, `DeletedByUserId`, `CreatedAt`, `CreatedByUserId`, `UpdatedAt`, `UpdatedByUserId`, `RowVer`.

Rules: tenant must match Case and actor users. Requested-from should prefer Contacts/Organizations with same tenant and allow controlled free-text fallback only when neither entity exists. `NextFollowUpAt` is a current scheduling convenience; previous follow-ups live in append-only `MaterialRequestFollowUps`.

### dbo.MaterialRequestFollowUps

Append-only operational history under Material Request.

Recommended columns: `Id`, `ShaleClientId`, `MaterialRequestId`, `CaseId`, `AttemptedAt`, `AttemptedByUserId`, `Method`, `Outcome`, `NextFollowUpAt`, `Notes`, `CreatedAt`, `CreatedByUserId`, `RowVer`.

Rules: no ordinary update/delete path. Corrections should be additive. A follow-up may update the parent request's `NextFollowUpAt` and touch the Case in the same transaction.

### dbo.MaterialItems

Strict tenant-owned aggregate root under Case, optionally linked to a Material Request.

Recommended columns: `Id`, `ShaleClientId`, `CaseId`, nullable `MaterialRequestId`, `MaterialTypeId`, `Format`, `Name`, `Description`, `SourceContactId`, `SourceOrganizationId`, `SourceText`, `ReceivedByUserId`, `ReceivedAt`, `RelevantStartDate`, `RelevantEndDate`, `Completeness`, `QuantityCount`, `PageCount`, `FileCount`, `StorageLocation`, nullable `ExternalLinkId`, `PhysicalCondition`, `CustodyStatus`, `ReturnedOrReleasedAt`, `ReturnedOrReleasedToContactId`, `ReturnedOrReleasedToOrganizationId`, `ReturnedOrReleasedToText`, `ReturnReleaseMethod`, `ReturnReleaseNotes`, `IsDeleted`, `DeletedAt`, `DeletedByUserId`, `CreatedAt`, `CreatedByUserId`, `UpdatedAt`, `UpdatedByUserId`, `RowVer`.

Rules: if linked to a request, the request and item must share tenant and case. External electronic storage should reuse `dbo.ExternalLinks`/`dbo.CaseLinks` for URLs or provider links; do not duplicate URL storage or store credentials/tokens. Storage location is a descriptive internal locator, not a file blob or credential.

### Future dbo.MaterialCustodyEvents

Append-only strict tenant-owned events under Material Item. They should record custody/location status transitions, transfer actor, transfer recipient, event time, safe notes, and parent Case/Item IDs. Ordinary item deletion must not delete custody history.

## Relationships and ownership

* Case owns Material Requests and Material Items.
* One Material Request may produce many Material Items.
* Material Items may be unsolicited (`MaterialRequestId NULL`).
* Follow-ups belong to a Material Request and are append-only.
* Future custody events belong to a Material Item and are append-only.
* Contacts and Organizations are reused for requested-from, source, and release/return recipients. Free-text fallback is controlled and sanitized.
* External Links/Case Links are reused for electronic storage references when a provider URL or externally hosted material is involved.

## Lifecycle and statuses

Request statuses should be a constrained set in Phase 1/2 until administration requirements are clear: Draft, Requested, Follow-up Due, Partially Received, Fully Received, Closed, Cancelled. Status transitions that materially change the request must be audited and may create Case Timeline activity.

Item statuses/completeness should distinguish possession from completeness: Complete, Partial, Unknown, Duplicate, Unusable, Superseded. Custody status should be separate: In firm custody, With reviewer, Returned, Released, Destroyed, Unknown.

Soft deletion means removed from ordinary operational views, not destruction of audit, follow-up, or custody history. Audit and custody history must never be destroyed by ordinary feature deletion.

## Tenant behavior, RLS, and overlay

* `MaterialRequests`, `MaterialRequestFollowUps`, `MaterialItems`, and future custody events are strict tenant-owned and use `sec.fn_FilterByTenant(ShaleClientId)` plus explicit tenant predicates in DAO queries.
* `MaterialTypes` follows the established overlay model: current tenant sees global defaults and current-tenant rows, never other tenants' rows; same `SystemKey` tenant row overrides the global default.
* Runtime connections must have `SESSION_CONTEXT(N'ShaleClientId')` initialized before tenant-protected reads/writes.
* Services must validate tenant compatibility for Case, Contact, Organization, Users, ExternalLink/CaseLink, Material Request, Material Item, and Material Type references before mutation.

## PHI and sensitive-data treatment

Likely PHI/sensitive fields include request title/description/notes, requested-from free text, relevant date range, follow-up notes/outcomes, item name/description/source text, storage location, physical condition, release notes, and future custody notes. Phase 1/2 must register appropriate fields in `PhiFieldRegistry`, extend object type mappings, and add focused tests. Audit metadata must use IDs, state codes, counts, and booleans only; it must not contain raw PHI, notes, URLs, credentials, RowVer bytes, file contents, raw DTOs, SQL, or exception text.

Sensitive views/reads include opening Case Materials tab, viewing request/item detail, viewing follow-up history, viewing custody history, opening/downloading electronic material, opening an associated External Link from an item, viewing storage location details, and viewing release/return details. These should use the established PHI read audit model or a documented scoped extension when entity-action read semantics are required.

## Audit and Case Timeline action matrix

| Action | Audit | Case Timeline | Notes |
| --- | --- | --- | --- |
| View Case Materials list/detail | PHI read audit | No | Sensitive access, not domain chronology. |
| Create Material Request | Entity-action audit and PHI field audit for registered fields | Yes | Operational event visible on Case. |
| Update material request fields | Entity-action audit and PHI field audit as applicable | Usually yes for meaningful changes | Minor typo edits may be audit-only if no timeline value. |
| Change request status/close/reopen/cancel | Entity-action audit | Yes | Include case parent context, no raw notes. |
| Add follow-up attempt | Entity-action audit and PHI field audit for notes/outcome if registered | Yes | Append-only operational history. |
| Change next follow-up date without attempt | Entity-action audit | Optional | Calendar/task reminder changes may create task activity instead. |
| Create Material Item | Entity-action audit and PHI field audit for registered fields | Yes | Link to request if applicable. |
| View/open/download electronic item | Sensitive read/open audit | No | Do not log URLs/tokens/file contents. |
| Link/unlink request and item | Entity-action audit | Yes when meaningful | Preserve request/item/case IDs. |
| Update item location/condition/completeness/custody status | Entity-action audit and PHI field audit as applicable | Yes for material custody/completeness changes | Future custody event is operational history, not audit substitute. |
| Release/return/destroy item | Entity-action audit and PHI field audit as applicable | Yes | Future custody event also required. |
| Soft-delete request/item | Entity-action audit | Yes | Do not delete follow-up/custody/audit rows. |
| Material Type create/customize/activate/deactivate/reset/remove | Entity-action audit | No | Settings/admin action, no Case Timeline. |
| View Material Type Settings | No by default | No | Admin lookup read only; audit only if future policy marks it sensitive. |

## Service boundaries and integrations

Case Materials should follow the existing service-port pattern: UI/API -> service port/adapter -> DAO/service boundary -> SQL. DAO-owned aggregate save methods should own tenant validation, row-version predicates, `Cases.UpdatedAt` touches, Case Timeline creation, PHI audit calls, entity-action audit calls, and commit/rollback.

Task/calendar integration should reuse Shale's task and calendar infrastructure. Follow-up reminders should create or relate Tasks and appear in Calendar through task due-date projection rather than introducing a separate reminder engine or duplicating due dates into `CalendarEvents`.

Case Timeline entries should be concise operational summaries with links/IDs and no unnecessary raw PHI. They are user-facing chronology and not immutable compliance evidence.

## Concurrency and deletion

Material Request and Material Item updates should use `RowVer` optimistic concurrency. Soft-delete rows with `IsDeleted`, `DeletedAt`, and `DeletedByUserId`; exclude deleted rows from ordinary lists. Follow-up and future custody rows are append-only and should not expose ordinary edit/delete paths. Meaningful mutations should touch `Cases.UpdatedAt` in the same transaction, following existing Case/task/link conventions.

## Phase 1 recommended boundary

Phase 1 should implement only database foundation and audit registration work needed to safely support later application code:

1. Add proposed SQL migration for `dbo.MaterialTypes` as global-plus-tenant overlay, with `SystemKey`, active/deleted fields, actor fields, `UpdatedAt`, `RowVer`, filtered unique indexes per tenant/global scope, effective-list indexes, and existing overlay RLS/policy integration.
2. Add proposed SQL migration for strict tenant-owned `dbo.MaterialRequests`, `dbo.MaterialRequestFollowUps`, and `dbo.MaterialItems` with keys, tenant columns, Case FKs, actor FKs, soft-delete fields where mutable, `UpdatedAt`, `RowVer`, and strict `sec.fn_FilterByTenant` RLS.
3. Add declarative FKs where verified: Cases, Users, MaterialTypes, MaterialRequests, ExternalLinks, Contacts, Organizations. Where global MaterialTypes prevent composite tenant FKs, add service-layer tenant/global validation and document it in migration comments.
4. Add indexes: request list by `(ShaleClientId, CaseId, IsDeleted, Status, NextFollowUpAt)`, request assignment by `(ShaleClientId, AssignedToUserId, Status, NextFollowUpAt)`, follow-up history by `(ShaleClientId, MaterialRequestId, AttemptedAt DESC, Id DESC)`, item list by `(ShaleClientId, CaseId, IsDeleted, ReceivedAt DESC)`, item request lookup by `(ShaleClientId, MaterialRequestId, IsDeleted)`, item external-link lookup by `(ShaleClientId, ExternalLinkId)`, and material-type effective list indexes.
5. Extend `EntityActionAuditEvent` allowlists, SQL check constraints, viewer metadata allowlist, and tests for `MATERIAL_TYPE`, `MATERIAL_REQUEST`, `MATERIAL_REQUEST_FOLLOW_UP`, and `MATERIAL_ITEM` actions/metadata before enabling writes.
6. Register PHI fields and object type mappings for Case Materials and add focused PHI write/read audit tests.
7. Add RLS verification SQL for tenant 7/tenant 8 visibility and global Material Type overlay visibility.

Deferred decisions: file/blob storage, external provider credentials, Material Format administration, detailed custody event schema, OCR/document indexing, web/API endpoints, live updates, timeline wording, task reminder UX, bulk import, retention/destruction legal holds, and whether some PHI fields require redacted-only audit values instead of raw old/new values.

Blocking conflict before Phase 1: Case Materials cannot ship audited entity-action writes until the current entity-action audit allowlists and SQL check constraints are expanded. Sensitive electronic open/download audit also needs either a documented use of PHI read audit or a scoped entity read/open audit extension.

## Inventory implementation — December 2026

The Phase 0 notes above are historical. July SQL already defines MaterialItems, MaterialRequests and MaterialTypes. The DAO already supported metadata, links, final disposition and soft deletion, and the desktop contains forms. The proposal predates material audit object 11 and the MATERIAL_ITEM allowlist. No production schema state is asserted. See the [implementation tracker](case-materials-roadmap.md).

MaterialInventoryController resolves actor and tenant from the session, checks authoritative case detail and delegates to MaterialItemServiceAdapter. MaterialLocationController uses active tenant administrator checks. MaterialInventoryClient uses bearer HTTP. The internal bigint supplies MAT- numbers with at least six digits. UUIDs remain case-scoped for access. Search pages contain up to 100 rows. Ordinary receipt leaves request status unchanged. The integrated workflow below adds an explicit choice.

Receive into firm custody or unknown. Move without changing nonfinal status. From firm custody check out to one employee or transfer to one external reviewer. Receive back before another loan. Return, release or destroy from a nonfinal state. Correct to a nonfinal state with a reason, including reversal of disposition. Soft deletion is independent. No baseline receipts are inferred. MaterialInventoryHistory captures snapshots in the item transaction. History remains available by case and internal id after deletion.

### Audit compatibility

The DAO holds an update lock through version check, mutation, case touch and entity audit. The trigger participates in that transaction. PHI writes redact material values. Detail, identifier, search and history API reads use AuditLog screen markers. Storage administration records entity actions without names or descriptions. Lookup selections are configuration reads and do not emit item views. Preserve the existing item case touch without synthesizing timeline events. Operational snapshots contain sensitive information and must never be logged.

### Deployment review

On an isolated restored database first verify the July 21 foundation and subsequent request migrations, enabled tenant policy, trusted entity allowlist and shale_runtime. Stop old writers because OUTPUT without INTO is incompatible with the trigger. Back up, run docs/sql/2026-12-21_material_inventory.sql once in SSMS, then docs/sql/verification/material_inventory.sql. Expect zero missing identifiers, enabled policies with FILTER and AFTER INSERT/UPDATE blocks on both new tables and an enabled trigger. The migration refuses a second application. Restore the coordinated backup for downgrade. Review the six added predicates against the phase1r offline dependency inventory and generate environment-specific fingerprints only after review as described in docs/sql/phase1r/README.md. Never refresh accepted hashes to suppress drift. Deploy the compatible API and desktop together after verification.

## Integrated receipt and navigation

This section supersedes the Phase 0 design and the standalone receipt description where they differ. See the [roadmap](case-materials-roadmap.md), [runbook](../docs/case-materials-deployment.md) and [acceptance checklist](../docs/case-materials-acceptance.md).

CaseMaterialRequestsTabController obtains grouped counts independently from the original request list. View Materials opens a request-owned Linked Materials sheet using request-scoped search. The standalone Materials tab retains its filtering capability and View request navigation. Case changes invalidate pending loads, clear the prior request cache and dispose the material windows. Existing request editing continues through MaterialRequestServicePort.

The desktop receipt form uses MaterialItemServicePort.Receive. It snapshots a UUID per intended save, item fields, request RowVer and FulfillmentChoice. The server reconstructs actor, tenant and case from the session and authorized route. The authenticated API passes one transaction to MaterialItemDao and MaterialRequestDao.applyReceipt. The request must exist, be non-deleted and match the tenant, case and expected version. Its type and status do not limit association. Only explicit fulfillment checks terminal status.

UNCHANGED is the default, including after Save & Add Another. PARTIAL and FULFILLED resolve partially_received and fully_received by system key. A tenant override masks the global row even when disabled. Full receipt clears the next follow-up. The request history and timeline use the existing status change writers. The operation does not reassign users. Selecting full fulfillment requires a final Save. A previously fulfilled request still accepts additional materials with fulfillment unchanged. A committed partial receipt returns the new request version for the next entry.

The Phase 3 migration adds nullable ReceiptToken and a filtered unique tenant/creator/token index. A locked replay check precedes mutation. A replay for the same association returns the existing ID without a second update. A mismatched or removed association is a conflict. The token is distinct from permanent PublicId. A retry of an uncertain submission must reuse its original token. Tokens are held by the open editor and are not persisted across desktop restart. Reconcile after restart before initiating another receipt. Legacy create remains available for compatibility and does not provide this retry contract.

### Audit and security compatibility

Search previews and request-count reads use the case read audit sink. The read-only count endpoint uses one grouped tenant/case query. Material creation, PHI markers, entity actions, request mutation, status history, timeline, case touch and custody trigger share the same connection. Failures abort the transaction. Replay returns only an already authorized ID and writes no duplicate mutation audit. Local search/filter gestures do not create additional read events. Sensitive values and tokens must stay out of diagnostics. Inventory removal now requires an active session-bound administrator on the server as well as desktop visibility. Standard receipt follows ordinary case access and active actor rules. No permission is inferred from an identifier. The synthetic database runner does not replace the existing RLS acceptance process.

## Independent request links and asynchronous windows

A material has zero or one associated request. Any number of materials can reference one non-deleted request in the same authorized tenant and case. The material needs its own valid material type. Creating from a request suggests its type once. Selecting another request leaves the type, source, dates and title alone. An unavailable suggestion leaves type selection open.

Association never writes to the request. All statuses are selectable, including tenant-defined statuses. Only an explicit partial or full receipt on an eligible request can change status, receipt stamps or follow-up. The server checks request version even on unchanged receipts. Closed, completed, cancelled and fully received states block transitions. Existing material selection includes returned items and requires confirmation before replacement.

Deploy the updated Materials API before the desktop client. The existing update endpoint accepts an optional association object. Omitting it preserves the link, supplying a requestId replaces it, and sending an empty association object clears it. Legacy clients retain their existing command constructors. An older server may ignore these fields or reject a cross-type association. Both deployed inventory migrations remain prerequisites. No new migration or RLS change is needed.

### Transaction and audit review

The authorized route reconstructs the case, tenant and actor. MaterialItemDao locks the scoped material, checks expected RowVer, validates the scoped target under HOLDLOCK and writes metadata and MaterialRequestId once. It reads back the new version before commit. Existing PHI field auditing, case touch and UPDATED share that transaction. A changed link emits UNLINKED for the old ID and LINKED for the new ID as applicable. Unchanged links emit neither. Standalone link operations use the same audit vocabulary. Creation records the request ID in CREATED. The custody trigger ignores these association fields. Audit failure rolls back the transaction. The existing audit schema suffices.

The picker reuses case-scoped request summaries, audited inventory search and existing detail and history reads. Local search, cancellation, selection and confirmation have no durable effect and create no additional audit rows. No labels or search text are added to entity metadata.

### Loading and recovery

Previously the editor waited for detail and a series of independent service reads before constructing a stage. The modal shell now opens first. A four-thread executor runs independent reads through existing services. Only JavaFX callbacks populate controls. Edit skips receipt-only lookups. Details render before the history directory and history finish. The picker uses paged case summaries including request labels and RowVer, with no per-item detail fetch. Closing or disposing cancels reads. Generation, stage and session checks discard late results. Retry restarts initial reads in the same stage. Writes are never retried automatically. Reconcile uncertain saves against inventory before opening a new editor.

## Desktop material cards and request context

MaterialItemCardFactory renders summary DTOs in three variants. FULL accepts the controller's permission-aware footer. COMPACT invokes the supplied detail callback. SELECTABLE is a passive graphic inside a virtualized list whose selection and keyboard model own the interaction. Request headers and choices use MaterialRequestCardFactory.COMPACT. Embedded mini cards use the supplied ID and label. Manual names and historical snapshot text remain text. Inventory summaries only include holder display text, so typed holder mini cards are limited to details with an ID. No card performs a lookup.

Add and Edit show Associated Request directly below Title. The initial request list loads as part of the existing cancellable sheet. Link and Change reveal a searchable, in-memory picker. Use request commits the choice locally, Cancel selection leaves it untouched and Unlink marks an explicit clear. Saving is disabled during selection. An unavailable existing ID is retained unless explicitly changed. The metadata and association command and RowVer behavior are unchanged.

A request card or unmodified request editor can own Linked Materials. Each owner gets at most one active material child. Details opens over that list and closing it returns focus to the parent. Association-only changes replace grouped counts in place and refresh an open linked list. Explicit fulfillment also refreshes request metadata. Case and identity changes cancel reads and dispose sheets. The existing authenticated search, details and history reads and transactional mutation audits remain authoritative. Presenting cards, moving focus and filtering local results create no additional audit events. No backend, SQL, deployment configuration or new audit schema is involved.

## Responsive desktop inventory

MaterialItemCardFactory shares type accents, contrast-aware badges and custody labels across FULL, SELECTABLE and COMPACT. The full layout changes grid constraints in place at 590 logical pixels of available information width. Request references use summary data and open the existing owned Request Details window while Materials stays selected. Missing titles yield inert references. Rendering and resizing issue no reads. Show more can fetch a potentially truncated 180-character summary through the existing detail worker on explicit activation.

Inventory progress belongs to the item read. Previously the subsequent filter lookup immediately reinstated generic loading text above populated cards. Filter options now load quietly with separate failure feedback. Disposal cancels pending work and clears progress.

### Compact associations

FULL cards cap contact and organization mini cards at preferred width while letting long names wrap. The inventory request reference shows the summary number and title immediately. For inventories with links, one background case request list and one effective status list per successful refresh supply a shared status map. The existing request resolver provides the display name and configured color. Pagination, filtering and resizing reuse this map. A newer refresh supersedes the prior lookup. Missing, deleted or unavailable status data leaves the reference without a badge. Request activation still uses the owned details window.

Linked Materials passes its parent request ID to the shared COMPACT renderer. Only a matching association is implicit. Standalone and other-request cards retain their association, and SELECTABLE keeps the existing duplicate marker.

## P4G authenticated desktop

The case document binds MaterialWorkspace and MaterialInventoryClient to the current API session. Inventory and storage settings retain the existing case and administrator APIs. Requests use typed routes under /api/workspace/directory/requests. The server authorizes the case before resolving employees, links or sources. Definition administration requires an administrator. Case navigation and session disposal invalidate the client and close inventory sheets.

Request reads use the adapter's list, detail, update and follow-up PHI audit hooks. Existing item and history read hooks remain in the inventory API. Request, definition and source writes use the existing DAO transactions enlisted with DirectoryReceipts. The server supplies the tenant and actor. Existing DAO auditing, timeline, notification and receipt logic stays authoritative. No new audit type or sensitive payload logging. Selection lists, definition lists, status history and local card filtering do not add individual read events. See [P4G evidence](../docs/credential-review/p4g.md).
