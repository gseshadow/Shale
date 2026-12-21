# Case Materials roadmap

## Phase 1 — foundation

- [x] Reconcile July foundation, request migrations, MaterialItemDao, MaterialItemServicePort, MaterialItemServiceAdapter and the existing CaseMaterialsTabController forms.
- [x] Extend item contracts, permanent identifiers, location administration, movement and disposition, search, history, server routes and desktop HTTP adapter.
- [x] Author incremental SQL and read-only checks. Keep legacy StorageLocation as detail text.
- [ ] Verify migration, tenant predicates, runtime grants and guarded inventory on an isolated SQL Server import.
- [ ] Verify PHI and entity audit rollback, concurrent clients, historical rows, inactive locations, and cross-case access against that import.
- [ ] Complete regression and acceptance verification before enabling clients.

## Phase 2 — desktop UI

- [ ] Add Materials beside Requests with standard mini-cards and type colors.
- [ ] Add receipt, edit and detail dialogs with conditional digital and physical fields.
- [ ] Implement search, filters, paging and linked request summaries.
- [ ] Add Settings storage location administration, ordering and activation.
- [ ] Present custody actions and chronological history. Test light and dark themes.

## Phase 2 prompt

> Implement only Phase 2 on a new branch from latest codex/latest after the Phase 1 migration and access checks pass. Read AGENTS.md, architecture/codex-prompt-rules.md, architecture/case-materials.md and architecture/design-system.md. Inspect CaseMaterialsTabController and CaseMaterialRequestsTabController. Add the Materials tab adjacent to Requests. Wire MaterialInventoryClient with the existing desktop API origin and DesktopServerSession. Use MaterialItemServicePort.search with offsets, getMaterialItem, identify, createMaterialItem, updateMaterialItem, changeMaterialItemLocation, transfer, releaseOrReturnMaterialItem, history with EventId cursors and softDeleteMaterialItem. Use selections for active choices and locations/saveLocation for administrator Settings. Preserve RowVer and reload on conflicts. Implement the Phase 2 checklist above with semantic controls and existing mini-cards. Keep Requests fulfillment for Phase 3. Add tests, run the repository selector and required suites, update this tracker and open a PR to codex/latest. Do not merge, deploy, publish or run live SQL.

## Phase 3 — integration and acceptance

- [ ] Receive Materials from Requests with prefilled receipt, explicit unchanged, partial or fulfilled choice, and bidirectional navigation.
- [ ] Run end-to-end regressions and deployment verification.
- [ ] Manually check independent receipt, multiple receipts per request, stale edits, custody corrections, deleted history, denied access and audited reads.

## Deferred

QR generation and scanning, labels, mobile scanning, firm-wide inventory, bulk verification, overdue reminders, printable custody reports, signed releases and AI chronology.
