# Case Materials deployment and recovery

Scope covers foundation #2030, desktop #2031 and the integration branch. This document does not authorize a deployment. SQL Server acceptance and manual acceptance are pending.

## Rehearse on Windows

Use Windows PowerShell 5.1, SQL Server Express LocalDB 2022 or later and the repository checkout. Install the LocalDB feature if needed. Confirm `Get-Command SqlLocalDB.exe` succeeds. From the checkout root run

```powershell
powershell.exe -NoProfile -File .\docs\sql\verification\Test-MaterialInventory.ps1 -IsolatedLocalDB
```

No connection string, database name or login is accepted. The switch is mandatory. The script creates a private GUID-named instance and database, checks LocalDB identity and version, uses Windows integrated authentication with pooling disabled, and cleans up only the resources it created. A nonzero exit or missing final PASS blocks acceptance. If interrupted, inspect LocalDB instance names and verify ownership before cleaning up any leftover test instance. Do not substitute an existing instance, a backup, credentials or a real destination.

The harness extracts the original MaterialItems definition and supplies minimal synthetic dependencies, strict session predicates, two tenants, distinct cases, users, request and role fixtures. It runs both inventory migrations, expects a second foundation application to refuse the existing schema, reruns the retry migration, runs read-only verification and the rollback fixture, checks denial of cross-tenant access, wrong-case references, historical snapshots, corrections, disposition, token and identifier uniqueness, abort on audit failure, and races a second connection against a changed RowVer. Verify that the tests report PASS through cleanup.

This is a schema and database-behavior test. It cannot certify the full application, deployed permission manifest, server login pooling, production predicate fingerprint, or live desktop workflows. The audit failure uses a deliberately invalid entity in the synthetic transaction. Run the application-level [acceptance checklist](case-materials-acceptance.md) separately using isolated synthetic records.

## Preflight and existing prerequisites

1. Record the reviewed commit, current schema manifest, backup/restore point, runtime grants and tested rollback artifacts for the database, API and desktop. Inventory every writer. Stop old inventory writers for the migration window. Verify an isolated restore or recreation and DBA approval first.
2. Verify the historical chain under `docs/sql/` against actual catalog state. Do not blindly replay old scripts or assume their presence proves application. Required foundation objects include Cases, Users, Contacts, Organizations, CaseLinks, ExternalLinks, MaterialTypes, MaterialRequests, MaterialItems, RequestStatuses, MaterialRequestUpdates, AuditLog, EntityActionAuditLog and CaseTimelineEvents. Confirm bigint item identity, RowVer, trusted FK_MaterialItems_Request_Tenant_Case, tenant context and PrincipalUserId initialization, enabled item RLS, sec.fn_FilterByTenant, the shale_runtime principal and trusted entity allowlist.
3. Reconcile these earlier migrations in dependency order if provisioning a fresh environment using the established database process.

```text
2026-07-21_case_materials_foundation_phase1.sql
2026-07-21_request_lookup_overlay.sql
2026-07-22_request_lookup_rls_phase2.sql
2026-07-22_request_lookup_systemkey_unique_indexes_phase2.sql
2026-07-24_request_methods_color.sql
2026-07-27_material_request_recurring_follow_up_interval.sql
2026-07-28_material_request_custom_statuses.sql
2026-07-28_material_request_dates_and_creator_display.sql
2026-07-29_material_request_updates.sql
2026-07-29_material_request_updates_status_history.sql
```

4. Check effective statuses for the canonical keys `partially_received` and `fully_received`. A tenant override takes precedence over the global definition even if inactive. An unavailable target must reject explicit fulfillment. Check current audit constraints admit MATERIAL_ITEM, MATERIAL_REQUEST and the associated actions.
5. Follow [the guarded RLS review](sql/phase1r/README.md). Compare the actual inventory and offline dependency manifest. The foundation adds FILTER and AFTER INSERT/UPDATE BLOCK predicates to each of two new tables. Review the six additions, both policies, role grants and audit allowlist change. Fingerprints include database-specific object IDs. Never copy or regenerate an accepted fingerprint to make a drift failure disappear. Preserve unrelated security evidence. Resolve discrepancies through the existing security review before proceeding.

## Change window

1. Keep inventory writes stopped. In SSMS confirm the approved database, execute the complete [Phase 1 script](sql/2026-12-21_material_inventory.sql) once. It backfills UUIDs, retains free-text location and creates location, history and audit structures. It fails closed on reapplication. If already installed, verify schema and skip this step. Phase 2 has no migration.
2. Run [Phase 3 receipt retry migration](sql/2026-12-22_material_receipt_retry.sql) in the same database. The nullable ReceiptToken and filtered unique index scope retry identity to the tenant and creator, including soft-deleted rows. Existing rows retain NULL. A compatible rerun verifies the index. No new RLS targets are introduced by this step.
3. Run [read-only verification](sql/verification/material_inventory.sql) with approved tenant contexts. Expect zero missing identifiers, duplicate retries, cross-case findings, invalid snapshots and receipt index findings. Verify an enabled trigger, trusted checks, the unique UUID, active-name and retry indexes, the history/context and location indexes, enabled policies and least-privilege grants. Confirm the runtime role can read history and cannot directly write it. Validate permitted and denied contexts in isolation. The disposable test SQL must never be used on a deployed database.
4. Deploy the compatible API first. Confirm session enrollment, tenant and actor identity, authorized case reads, counts, search, receipt and Settings routes. Older API builds cannot serve the integrated desktop. Older clients using direct OUTPUT on MaterialItems are incompatible with the trigger. Block those writers or upgrade them before reopening writes. Retain the existing Requests lifecycle.
5. Deploy the compatible desktop, check API origin, bearer enrollment, version gating and administrator visibility, then perform approved smoke checks. Use only approved synthetic cases for write checks. Smoke-test list, count, linked navigation, default unchanged receipt, explicit partial and final receipt, location administration, custody history and a stale client conflict. Monitor sanitized error counts. Never capture credentials, receipt bodies or patient data in logs.

## Recovery

Stop writers and isolate the failure. Record which transactions committed and check catalog state before retrying. Each migration is transactional. A later failure does not undo the earlier script. After a lost response, retry the same receipt token or reconcile the inventory first. Never generate a fresh token merely to retry an uncertain save.

For an application rollback keep the compatible API while rolling back clients, and keep incompatible direct writers disabled. If schema rollback is necessary, recover the coordinated database and application versions from the approved restore point, preserving subsequent audit and custody evidence through the recovery process. Do not drop the history trigger, disable RLS or erase received inventory as a shortcut. Repeat preflight, role checks, read-only verification and smoke tests before resuming.
