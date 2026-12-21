# Case Materials roadmap

## Phase 1 — foundation

- [x] Reconcile July foundation, request migrations, MaterialItemDao, MaterialItemServicePort, MaterialItemServiceAdapter and the existing CaseMaterialsTabController forms.
- [x] Extend item contracts, permanent identifiers, location administration, movement and disposition, search, history, server routes and desktop HTTP adapter.
- [x] Author incremental SQL and read-only checks. Keep legacy StorageLocation as detail text.
- [ ] Verify migration, tenant predicates, runtime grants and guarded inventory on an isolated SQL Server import.
- [ ] Verify PHI and entity audit rollback, concurrent clients, historical rows, inactive locations, and cross-case access against that import.
- [ ] Complete regression and acceptance verification before enabling clients.

## Phase 2 — desktop UI

Stacked on [draft #2030](https://github.com/gseshadow/Shale/pull/2030). Retarget the UI PR from codex/materials-foundation to codex/latest after #2030 merges. Phase 1 SQL verification and deployment review remain pending.

- [x] Materials immediately after Requests with independent cancellation and authenticated desktop access.
- [x] Colored cards, entity mini-cards, search, filters, count and pagination.
- [x] Receipt defaults, conditional fields, Save & Add Another, detail, copy number and metadata editing.
- [x] Move, checkout, reviewer transfer, check-in, disposition, corrections, request association and paged read-only history.
- [x] Storage Locations in Settings with colors, classification, activation, ordering and version checks.
- [x] Render [light](../docs/previews/materials-LIGHT.png) and [dark](../docs/previews/materials-DARK.png) JavaFX list scenes with synthetic data.
- [ ] Verify authenticated interactions, keyboard flow, permissions and two-client conflicts on an isolated installation.
- [ ] Manually exercise both themes at reduced window sizes with digital, CD, paper, long-title, overdue, reviewer, returned, empty and large case examples.

### Integration and audit review

DesktopUiRuntimeBridge exposes MaterialInventoryClient while enrolled using the existing API origin and DesktopServerSession. MaterialItemSummaryDto.Card supplies the projection missing from Phase 1. MaterialItemDao joins locations and holders by tenant and bounds description previews. MaterialItemServicePort.selections exposes the active-location operation. No schema changes.

CaseMaterialItemsTabController reads the paged HTTP list into a case-local collection, then filters locally and renders 12 cards per page. History advances by last EventId. Leaving the case cancels reads and closes sheets. The UI restricts record removal to administrators. Server-side permission verification remains part of Phase 1 acceptance.

The search read audit covers sensitive card previews, source and holder text. Detail and history retain authenticated PHI read paths. Custody, location, request association, deletion and metadata operations use versioned server commands. Settings uses the location entity-action audit. The desktop emits no duplicate audit rows. Filters operate on already audited results. Never log credentials, party names, payloads or history.

## Phase 3 — integration and acceptance

- [ ] Receive Materials from Requests with prefilled receipt, explicit unchanged, partial or fulfilled choice, and bidirectional navigation.
- [ ] Run end-to-end regressions and deployment verification.
- [ ] Manually check independent receipt, multiple receipts per request, stale edits, custody corrections, deleted history, denied access and audited reads.

## Deferred

QR generation and scanning, labels, mobile scanning, firm-wide inventory, bulk verification, overdue reminders, printable custody reports, signed releases and AI chronology.

## Phase 3 prompt

> Implement Phase 3 of Case Materials in gseshadow/Shale. Confirm the Phase 1 and Phase 2 commits are present on latest remote codex/latest. Create codex/materials-integration from it and target codex/latest with a draft PR. Read AGENTS.md, architecture/codex-prompt-rules.md, architecture/case-materials.md, this roadmap, architecture/design-system.md, the database and tenancy rules and relevant API guidance. Inspect existing tests and map affected contracts first. Do not merge, deploy, publish, run production SQL or modify main.
>
> In CaseMaterialRequestsTabController add Receive Materials on eligible requests and linked material navigation. Reuse CaseMaterialItemsTabController.receipt, MaterialWindows, the existing chooser and DesktopUiRuntimeBridge.materials(). Prefill the authorized case, request, type and source. Preserve independent receipt and support multiple items, Save & Add Another and navigation back to the originating request. Show all linked records through MaterialItemServicePort.search with the request filter. Do not add desktop SQL access.
>
> Default to FulfillmentChoice.UNCHANGED. Support explicit PARTIAL and FULFILLED using the existing MaterialRequestServicePort lifecycle and tenant-specific effective statuses. Verify canonical status mapping before writing. Implement required server transactions in the established DAO and audit seams. Reject stale request and item versions, invalid case or tenant combinations and unauthorized access. Prevent duplicate receipts when retrying or when a status change fails. Refresh both views and preserve history and PHI read coverage.
>
> Test physical and digital receipt, multiple items, inactive locations, correction, release, deletion, concurrent edits, cancellation, stale responses and denied access in both themes. Run the selector, affected tests, critical tests and resource validation with inherited credentials removed. Only use disposable local SQL Server fixtures for migration rehearsal, RLS and audit rollback checks. Keep SQL acceptance pending if unavailable. Record commands, results, limitations, screenshots with synthetic data and the manual checklist here. Commit, push and open the PR. Keep QR, uploads, reminders, AI and releases deferred.
