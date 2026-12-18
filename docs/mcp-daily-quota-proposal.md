# MCP rolling daily quota increase

**HOLD. The currently deployed PR #2026 JAR rejects this SQL change.**
This draft starts at deployed source `c49de3edba478acf9770ed03a88bb9d81e5a5dae`.
The retained API JAR SHA-256 is
`1E1F4CE4DC1D27A62D9DE6B19E38C7BD4E59192E28579DBAED1A963B189AA626`.
Qualification infrastructure and the existing analytical incident investigation
stay on their original branch and evidence paths.

| Rolling 24-hour limit | Current | Proposed |
| --- | ---: | ---: |
| Tenant | 1,000 | 6,000 |
| User | 200 | 500 |
| Integration | 500 | 6,000 |

An integration's charged reservations are a subset of the tenant's.
At 6,000 on both scopes, its daily cap cannot bind independently of the
tenant cap. The integration attempt and lease caps still bind independently.

## Enforcement and compatibility trace

All routes share `dbo.AiQuotaReservation`. The source baseline has six
implementations of the same daily calculation. The proposed byte changes
cover all six.

| Procedure | Entry path and catalog |
| --- | --- |
| `AiPersistentRememberedDataAdmitV1` | Current persistent Case search/overview, reached via the persistent wrappers in the until-revoked SQL. Both packaged Disconnect V2 registry and authorization verifiers pin its definition. |
| `AiRememberedDataAdmitV1` | Remembered predecessor, sealed by the remembered verifier. |
| `AiExternalDataAdmitV2` | External V2 predecessor, sealed by the DCR V3 authorization compatibility verifier. |
| `AiCimdDataAdmitV1` | CIMD predecessor, sealed in the DCR V3 authorization compatibility verifier. |
| `AiDataAdmitV1` | Case V2 predecessor, pinned in the deployed `confinement-v2-modules.properties`. |
| `AiReserveQuotaV1` | Legacy integration runtime, last altered in Phase 3b2c2. Case-data confinement denies its use from the restricted Case runtime. It is included in the Case V2 catalog object graph. |

Admission authenticates the relevant authority, acquires the tenant authority
lock (`AiTenantV1:<tenant>`), checks the invocation's unique reservation and
computes admission, then appends the admitted or denied row. Inspect the
namespace-specific `*DataLoadAuthority*` and `*DataAdmit*` modules, and
`AiLockV1` for the legacy path. The modern paths bind dispatch and the
invocation proof. The read and handoff paths require a matching, admitted
reservation at exact operation cost. The finish path releases the lease.
Release leaves the cost and admission time intact. The quota aggregate
uses only the current tenant, strictly newer than UTC now minus 24 hours,
and counts attempts strictly newer than UTC now minus 60 seconds. Denied
reservations contribute zero charged units and still count as attempts.
The reservation constraints retain the operation/cost pairing, lease
bounds and invocation uniqueness. The immutable-history trigger and
quota release logic preserve the accounting history. RLS, tenant
identity, tools, disclosure limits, audit and proof/hash formats are
outside the proposed changes.

The modern procedure families use the same prefix as their admission
module, with `Admit` replaced by `LoadAuthority`,
`AuthorizeCaseHandoff`, or `FinishCaseQuota`. The persistent and
remembered families also run their respective `RecordHandoffV1`
procedures to validate the completed dispatch, released charged
reservation and matching audit before recording use. The legacy Java
caller uses `AiGateCaseReadV1` before reading and
`AiFinishCaseQuotaV1` to release. Those paths read the ledger and
enforce proof, operation and lease rules independently of the daily
thresholds.

The preserved search/overview costs are 10 and 1, the tenant/user/integration
minute limits are 60/10/20, and the corresponding concurrent lease limits
are 5/1/2. No ledger rewrite or credit is proposed. Returning to the old
thresholds would immediately count existing charges against those thresholds.
The separate 195-unit incident remains unexplained by this work.

### Why this is blocked

The live verifier reads immutable resource content from the accepted JAR.
It performs predecessor and additive catalog checks at startup and during
background refresh. The quota procedure hashes are part of that trust
boundary. On the persistent path, the exact checked definition changes from
`953e95f22aa0a359c831a8b2c47e55b753735e1b40764f29911dc024ce8d8169`
to `bae3c5ee0367733a58320ac1918923419e5c490b234828b3d892cb5f4a6ae6c2`.
The packaged registry and authorization checks expect the former, and
the latter is absent from the accepted JAR. Changing module hashes or
refreshing database-only seals cannot update those packaged checks. Existing
catalog compatibility graphs also cover the predecessor routes. A SQL-only
change would fail closed on verification, jeopardizing the functional MCP
service.

The generated migration and exact inverse rollback are review proposals.
Each starts with an unconditional refusal for the deployed release.
The proposed SQL retains objects and grants by using ALTER and checks the
complete original and final definition hashes. The rollback verifies exact
original catalog bytes before commit. Native SQL behavior and final
catalog receipts would require separately approved validation with the
coordinated verifier release. The proposals contain no permission, control,
history, table, constraint, or application changes.

## Operator instructions

1. In the reviewed checkout run the offline compatibility and predicate tests.

   ~~~powershell
   py -3 -B build/sql-confinement/review_daily_quota.py --check --jar <retained-PR2026-JAR>
   py -3 -B -m unittest discover -s build/sql-confinement -p test_review_daily_quota.py -v
   ~~~

2. If separately authorized for a future read-only production check, use a
   fresh TLS-validated Azure SQL owner session to the production Shale
   database and execute only
   [daily-quota-proposal-inspect.sql](sql/ai-integration/daily-quota-proposal-inspect.sql).
   Require six BASELINE results, and retain only procedure names and states.
   The inspection reads catalog metadata and emits no definitions or ledger
   data. A missing/hidden or drift result needs investigation.
3. Stop before any mutation. There is no deployable SQL-only sequence for
   this JAR. A future authorized coordinated release must version and qualify
   the exact new module hashes and dependent receipts, retain the unchanged
   admission/security proofs, independently prove unchanged history with a
   new release artifact, and qualify the paired rollback against both approved
   catalog and application states. This draft does not change the application
   or the currently deployed verifier.

The offline tests execute SQLite translations of the actual predicates.
They cover exact boundaries, shared history, concurrent serialized attempts,
zero-cost denials and tenant scoping. They do not qualify SQL Server locking,
catalog metadata transitions, or Azure cutover.
