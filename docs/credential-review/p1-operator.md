# P1 operator runbook · containment before migration

**Decision now — hold 1.1.140 and treat both reported 1.1.139 ZIPs as exposed.** A passing P0 scan cannot withdraw installed copies, establish that secrets were never used, or make a client that still needs SQL start safely. This document authorizes no production operation. Separate incident, read access and change approvals are required. Never retrieve credentials, test old passwords, copy production configuration or collect SQL text, URLs with queries, request bodies or raw logs into the worksheet.

## 1. Preserve and bound distribution

1. Incident lead appoints a DBA, release owner, network owner and support lead, sets a UTC incident start and evidence retention hold. Record earliest possible build and distribution, timezone, protected evidence locations, custodians and gaps. Engage privacy/security counsel if indicated. Keep originals restricted in place. Pause builds, promotion, update triggers and automated pruning. The publisher normally deletes older blobs.
2. Under approved read access, release owner inventories Windows and Mac ZIPs, MSI, DMG, installers, review builds, mirrors, CDN/origin, website endpoints, versioned/deleted blobs, CI artifacts, reports, backups and workstation caches. Include available versions before 1.1.139. Compare existing digest receipts, platform, version and release times. Review anonymous reachability, inherited reader roles, signed-link policies, lifecycle, soft delete and historical grants without opening a download URL or copying signed links.
3. For each artifact, use pre-existing aggregate access records over its full lifetime. At each origin and edge, distinguish successful GET/206 transfers, HEAD probes, denied attempts, retries and cache hits. Deduplicate by existing correlation data inside the protected system. Count successful requests as an exposure indicator only. Record missing dates, earliest available history, current delivery and retention for storage, CDN, distribution portal and endpoint management separately. No logs means unknown. Do not enable logging under read-only approval.
4. Under change approval restrict distribution, revoke affected download grants, purge public caches after preservation and notify managed-device owners. Contain unbounded SQL exposure or suspected misuse immediately, including service suspension where necessary. Do not wait for artifact attribution or API feature completion.

## 2. Establish the identity and dependency matrix

Use one row per deployment, platform, version, environment and pool. Include older Windows/Mac installs and offline users, API slots and previous versions, jobs, integrations, support clients, release catalog and independent live/AI services. Record owner, authorized replacement path, maintenance impact and evidence confidence separately. Review configuration **key names and binding references only** against [precedence and service map](README.md). Never inspect values of secrets, connection strings or launch dumps.

* Ask custodians for existing nonsecret identity binding attestations. Match a login to its database mapping inside the restricted operator console using SID, server and database scope. For contained identities check the database directly. Assign an opaque I-number to the actual authority. Same variable names are insufficient. Check common login authority across databases separately. If uncertain use question mark and plan as shared.
* DBA correlates existing active session metadata (original and effective identity, program and host group, connection times, open transactions), historical audit aggregates, server pool resets, service windows and managed-device check-ins. Client labels are hints. Never force an employee reconnect to prove identity. Reconcile dormant installations and accounts with no sessions separately.
* Review public access, server and database firewall rules, broad Azure services access, network paths and private endpoints against approved service egress. Check database and server audit settings, destinations, retention, observed successful/failed login coverage and permission events. Note intervals with incomplete visibility and test for pre-existing delivery gaps without causing events. See [Microsoft firewall guidance](https://learn.microsoft.com/en-us/azure/azure-sql/database/firewall-configure?view=azuresql) and [auditing](https://learn.microsoft.com/en-us/azure/azure-sql/database/auditing-overview?view=azuresql).

### Read-only tools

From repository root run `pwsh -NoProfile -File tools/credential-review/Test-ShaleDev.ps1` only on the isolated workstation. This fixed local shared-memory Windows connection refuses other databases or mappings. It checks existing synthetic ShaleDev_app and ShaleDev_runtime logins mapped to shale_app and shale_runtime. It uses no stored application password, opens one non-pooled connection per role and writes no report.

[principal-review.sql](../../tools/credential-review/principal-review.sql) is a parameterized review batch, not an installation. Only after separate authorization and DBA review, bind @principal as nvarchar(128) for one verified database user per fresh, non-pooled operator connection. Check rights and metadata visibility first. The batch reads session counts and direct permission counts, temporarily switches database execution context with EXECUTE AS USER, reads effective permissions, then REVERTs. Close the connection on all outcomes. If impersonation is disallowed, do not grant new rights for this procedure. Obtain equivalent approved DBA evidence. NULL, absent objects, invisible sessions and filtered catalogs are unknown. A database user context does not capture all server login rights.

Review nested roles, fixed and public grants, DENY, column exceptions, object/schema ownership, module signatures and execution context separately. Verify RLS filters and write blocks, tenant-context cleanup, release marker read-only access, auth lookup EXECUTE, denied hash reads, migration table isolation, control-plane rights and append-only audit. Escalate unexpected broad access, bypass roles, DDL, global writes and unowned dependencies. No permission changes are part of this review.

Feed only sanitized aliases and counts to [exposure.py](../../tools/credential-review/exposure.py) via stdin. Synthetic example for PowerShell 7 follows.

~~~powershell
@"
kind,label,identity,public,downloads,history_start,first_release
desktop,D1,I1,,,,
server,S1,I1,,,,
job,J1,I2,,,,
artifact,A1,,yes,14,2026-01-02,2026-01-01
"@ | python tools/credential-review/exposure.py
~~~

Use unique labels, repeat identity aliases for shared authority and use ? for unknown identity, public status, downloads or history start. Keep different evidence sources separate to avoid double counting. Exit 2 flags shared authority, public distribution, unknowns, missing categories or late history. Exit 1 means invalid input. Exit 0 never clears a release. Verify continuity and past public access manually.

**Rehearsal evidence** — both local mappings returned six result sets. The app user showed no direct effective CRUD on dbo.CaseParties. Runtime showed all four including DELETE. Reconcile that extra permission before grant design. These are synthetic observations only. No production access, audit history, distribution exposure or principal equivalence was verified.

## 3. Separately approved change sequence

1. Set containment deadline and outage decision. For suspected active use, security and DBA block exposed principals and unapproved paths immediately and drain active sessions. Otherwise pre-stage restricted server-only replacements, independent auth/runtime and isolated emergency operator access. Never send replacement SQL passwords to employees. Check independently managed application, live, storage and signing authorities for separate exposure evidence.
2. Rehearse the **currently deployed** API and each dependent job with synthetic equivalents on an isolated restore. Prove replacement grants, restricted network reachability, audit delivery, health, tenant denial and recovery. Do not deploy the newer Parties-dependent API against the older database. If containment cannot be maintained while supporting old clients, suspend those workflows.
3. Support notifies employees of save/close deadline, interruption, approved fallback, help channel and offline device quarantine. Inventory unsaved work, desktops left open, updater rollback copies and disconnected devices. Record check-ins. Managed application control must fence old executables. Prompts, remembered-session invalidation and minimum-version metadata alone do not stop direct SQL.
4. Switch compatible service bindings under change control, recycle pools, validate server health and authorized workflows, retire exposed authority and terminate residual sessions after transaction review. Confirm denied entitlement and absence of continuing use through approved metadata and telemetry. Never retry old credentials. Monitor denied connections, stale services, audit gaps and support incidents.
5. Recover employees only onto independently verified compatible workflows or approved API-only replacements. Require online check-in, managed cleanup after evidence release, fresh personal sign-in and verification of role refresh, revocation, remembered recovery and access scope on both platforms. Keep unsupported devices suspended.
6. If replacement fails, freeze traffic. Revert compatible code only with safe fresh bindings. Keep exposed credentials retired. Use time-limited, audited, independently approved emergency operator access with a second reviewer, record actions, remove access and review the incident. No shared emergency desktop credential. Follow [Parties recovery boundaries](operations.md) if conversion has started. No conversion belongs in P1.

Long-term client work remains in the [separate roadmap](roadmap.md). Coordinate planned writer retirement with #2037 and review #2043 independently. Emergency containment must not depend on either rollout.
