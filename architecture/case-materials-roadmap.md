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

Stacked on [#2031](https://github.com/gseshadow/Shale/pull/2031), which depends on [#2030](https://github.com/gseshadow/Shale/pull/2030). Keep both dependencies until their changes are present on codex/latest. Review each PR independently. Retarget #2031 after #2030 merges, then retarget the integration PR after #2031 merges. Check ancestry and rerun tests after each retarget.

- [x] Add / Link to material from non-deleted request cards and details, including title, type, source and relevant date prefill.
- [x] Optional explicit fulfillment, version checks, retry token, transactional request history, timeline and audits.
- [x] Save & Add Another retains request context. Full fulfillment requires a final Save.
- [x] Grouped counts and request-owned Linked Materials with nested details.
- [x] Synthetic JavaFX renders and automated regression coverage.
- [ ] Isolated SQL Server verification including application-level access, RLS inventory and rollback evidence.
- [ ] Manual acceptance with enrolled desktops and synthetic fixtures.
- [ ] Production deployment and smoke verification.

| Gate | Evidence |
|---|---|
| Implementation | Three stacked branches, no merge implied |
| Automated checks | See integration PR for commands, counts and tested revision |
| Isolated SQL | Pending. LocalDB unavailable and Docker engine offline on development host |
| Manual acceptance | Pending [consolidated checklist](../docs/case-materials-acceptance.md) |
| Production | Not deployed. [Deployment and recovery runbook](../docs/case-materials-deployment.md) |

## Independent associations

- [x] Searchable Add, Edit and Details request choices across types and statuses.
- [x] Single-save metadata and association update, optimistic locking and transactional audit.
- [x] Request-side creation and linking, including confirmation on replacement.
- [x] Immediate modal shell with background lookups, cancel, retry and stale callback protection.
- [ ] Verify deployed API compatibility, SQL rollback, concurrent clients and manual slow-network behavior using the [acceptance checklist](../docs/case-materials-acceptance.md).

## Integrated JavaFX previews

Off-screen renders with synthetic data. These show the JavaFX components without an authenticated server session.

| Surface | Light | Dark |
|---|---|---|
| Full cards | [Light](../docs/previews/materials-integrated-LIGHT.png) | [Dark](../docs/previews/materials-integrated-DARK.png) |
| Linked Materials and compact cards | [Light](../docs/previews/materials-linked-LIGHT.png) | [Dark](../docs/previews/materials-linked-DARK.png) |
| Nested material details | [Light](../docs/previews/materials-linked-detail-LIGHT.png) | [Dark](../docs/previews/materials-linked-detail-DARK.png) |
| Existing picker with selected and already-linked cards | [Light](../docs/previews/materials-picker-LIGHT.png) | [Dark](../docs/previews/materials-picker-DARK.png) |
| Edit with no request | [Light](../docs/previews/materials-edit-unlinked-LIGHT.png) | [Dark](../docs/previews/materials-edit-unlinked-DARK.png) |
| Edit with linked request and organization | [Light](../docs/previews/materials-edit-linked-LIGHT.png) | [Dark](../docs/previews/materials-edit-linked-DARK.png) |
| Search and select a request | [Light](../docs/previews/materials-edit-selector-LIGHT.png) | [Dark](../docs/previews/materials-edit-selector-DARK.png) |
| Edit after changing request | [Light](../docs/previews/materials-edit-changed-LIGHT.png) | [Dark](../docs/previews/materials-edit-changed-DARK.png) |
| Add Material | [Light](../docs/previews/materials-receipt-LIGHT.png) | [Dark](../docs/previews/materials-receipt-DARK.png) |
| Request actions | [Light](../docs/previews/materials-requests-LIGHT.png) | [Dark](../docs/previews/materials-requests-DARK.png) |
| Loading | [Light](../docs/previews/materials-loading-LIGHT.png) | [Dark](../docs/previews/materials-loading-DARK.png) |

## Deferred

QR generation and scanning, labels, mobile scanning, firm-wide inventory, bulk verification, overdue reminders, printable custody reports, signed releases and AI chronology.

File uploads, binary storage, automated reminders and unrelated browser changes are also deferred.

## Responsive cards and Case View gallery

Synthetic JavaFX scenes from MaterialInventoryUiTest, MaterialItemWindowsTest and CaseSectionNavigationSelectionTest with -Dmaterials.previews=true. Widths describe scene content, including the Updates panel in Case View.

Scene | Light | Dark
---|---|---
Four material types | [light](../docs/previews/materials-inventory-LIGHT.png) | [dark](../docs/previews/materials-inventory-DARK.png)
Full card | [light](../docs/previews/materials-full-LIGHT.png) | [dark](../docs/previews/materials-full-DARK.png)
Minimal card | [light](../docs/previews/materials-minimal-LIGHT.png) | [dark](../docs/previews/materials-minimal-DARK.png)
Long text expanded | [light](../docs/previews/materials-expanded-LIGHT.png) | [dark](../docs/previews/materials-expanded-DARK.png)
Narrow card | [light](../docs/previews/materials-narrow-LIGHT.png) | [dark](../docs/previews/materials-narrow-DARK.png)
Selected material | [light](../docs/previews/materials-picker-LIGHT.png) | [dark](../docs/previews/materials-picker-DARK.png)
Linked Materials | [light](../docs/previews/materials-linked-LIGHT.png) | [dark](../docs/previews/materials-linked-DARK.png)
Tabs and history at 1600 x 900 | [light](../docs/previews/materials-case-1600-LIGHT.png) | [dark](../docs/previews/materials-case-1600-DARK.png)
Case View at 1366 x 768 | [light](../docs/previews/materials-case-1366-LIGHT.png) | [dark](../docs/previews/materials-case-1366-DARK.png)
Case View at 1024 x 768 | [light](../docs/previews/materials-case-1024-LIGHT.png) | [dark](../docs/previews/materials-case-1024-DARK.png)
Both strips overflowing at 850 x 768 | [light](../docs/previews/materials-case-850-LIGHT.png) | [dark](../docs/previews/materials-case-850-DARK.png)
