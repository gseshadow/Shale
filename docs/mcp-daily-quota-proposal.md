# MCP rolling daily quota increase

**Draft coordinated API verifier and SQL release.**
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

## Coordinated verifier and SQL compatibility

**Deployment hold.** Native catalog qualification passed on the isolated SQL Server fixture. Obtain the independent production baseline checks and review the release-specific operator binding before requesting a change window.

The candidate verifies the installed V2 catalog with all six reviewed
baseline definitions or all six reviewed quota definitions. It rejects
missing bodies, unknown hashes, altered execution settings, unexpected
signatures and mixed versions. For the updated catalog it requires the
Disconnect V2 prerequisites and verifies exact reviewed hashes before
projecting the original bytes into the immutable compatibility graphs and
direct checks. Every other module, object, grant, RLS predicate and receipt
is checked as before. The quota validator also explicitly checks the
predecessor admission module bytes even though production uses the
until-revoked contract. Earlier separately configured contract profiles
retain their existing behavior and are outside this release.

The six original definitions are pinned to their exact stored CREATE bytes.
The production and native forms of the legacy reserve definition contain the
same reviewed SQL with different line endings.

| Legacy reserve form | Stored baseline SHA-256 |
| --- | --- |
| Production CRLF | `D73F52950FA61AC68EACDA3FFAE87E5148D50384FC2E8DDB1C301F7124A64D07` |
| Native LF | `4C8AEDF778949A926FDD9705A9E042A1CE583321C54A8F85B52273E357EA0508` |

The other five definitions each have one approved baseline representation.
The updated catalog accepts only its exact reviewed hashes. Migration and
rollback verify the resulting bytes against the fingerprints for the
observed line endings, preserving the historical receipt inputs.

| Serving API | SQL baseline (V2) | SQL updated quotas (V2) |
| --- | --- | --- |
| Retained PR #2026 JAR | Existing supported combination | Fails existing definition checks |
| PR #2028 candidate | Passed on disposable SQL Server | Passed on disposable SQL Server |

The OFF-gated SQL scripts check the Azure SQL logical server and database,
fresh owner connection, V2 receipt prerequisites, module metadata, and all
five controls under the existing exclusive schema and capability locks.
They use one transaction for the six ALTERs and verify final bytes and
object IDs before commit. They do not change control state. Signing,
permissions, schema installation, Web publication and ledger changes are
outside the release. Keep the approved operator change record for the
module DDL, including commit, file hashes, approvals, times, and results.
Business and sensitive-access audit paths retain their existing checks and
data.

## Exact preflight and qualification commands

Use JDK 21 from a clean PR #2028 checkout. Keep both JARs outside Git.
Replace the two path arguments with the actual archived files.

~~~powershell
$ErrorActionPreference = 'Stop'
git status --porcelain
git rev-parse HEAD
$released = Read-Host 'Absolute path to retained PR #2026 JAR'
$candidate = Read-Host 'Absolute path to reviewed PR #2028 JAR'
py -3 -B build/sql-confinement/review_daily_quota.py --check --jar $released --candidate $candidate
if ($LASTEXITCODE) { throw 'JAR or generated SQL verification failed' }
py -3 -B -m unittest discover -s build/sql-confinement -p test_review_daily_quota.py -v
if ($LASTEXITCODE) { throw 'Quota regression failed' }
Get-FileHash -Algorithm SHA256 -LiteralPath @(
    $released, $candidate,
    '.\docs\sql\ai-integration\daily-quota-proposal-inspect.sql',
    '.\docs\sql\ai-integration\daily-quota-proposal-migration.sql',
    '.\docs\sql\ai-integration\daily-quota-proposal-rollback.sql'
)
~~~

Require all Python tests to pass. They exercise the exact predicates from
all six modules, including rolling history, minute and lease boundaries,
zero-cost denials, and serialized requests at the user boundary using an
offline SQLite model. Maven's catalog tests exercise the candidate's wiring.
These checks do not execute SQL Server DDL or qualify Azure SQL catalog bytes.

Before release, run the installed-schema regression on an independently
approved disposable fixture using the [existing TLS and private schema
procedure](production-mcp-resource-authentication.md#recreate-the-pr-2018-fixture).
For this data-module scenario create the local PKCS#12 truststore with the
fixture's synthetic store password `synthetic-trust` and keep certificate
and hostname validation enabled. In that authorized shell execute:

~~~powershell
$released = Read-Host 'Absolute path to retained PR #2026 JAR'
$scenario = '-Dtest=AiRememberedDisconnectScaleLocalSqlServerTest#coordinatedQuotaRoundTripAcceptsBothCatalogsAndRefusesDrift'
foreach ($reserveCrLf in 'true','false') {
    mvn -o -B -ntp -pl shale-data -am '-Duser.timezone=Etc/UTC' "-Dshale.quota.baselineJar=$released" "-Dshale.quota.reserveCrLf=$reserveCrLf" $scenario '-Dsurefire.failIfNoSpecifiedTests=false' test
    if ($LASTEXITCODE) { throw 'Native quota round trip failed' }
}
~~~

Require one executed test in each run with zero failures, errors or skips.
The CRLF run seeds the historical reserve statement in that format before
catalog sealing and verifies the exact production SHA-256 before migration.
Both runs check the six stored definitions and object IDs after rollback,
the four original and Disconnect V2 receipt values, and rejection of
mixed and unrecognized definitions. The SHA-pinned PR #2026 JAR's embedded
Case and external attestation classes run in an isolated loader against
each fixture. They must accept the original and restored catalog and
reject the updated one, which the candidate must accept. Also use the
candidate and retained JARs with the existing 19-input read-only attestation
on the approved target. A discrepancy in definitions, catalog graphs or
verifier permissions is a hold.

The December 18, 2026 native qualification passed both runs with zero
failures, errors or skips. The production CRLF run verified the reported
baseline digest before migration and after rollback. The candidate accepted
both updated forms, the retained JAR accepted both restored forms, and both
runs rejected mixed and unknown catalogs. The disposable fixtures were removed.

For a separately authorized production read-only preflight, open a fresh
SSMS connection to the approved production logical server
`shale.database.windows.net`, database `Shale`, using the approved owner
identity, encryption and certificate validation. Open and execute the whole
[daily-quota-proposal-inspect.sql](sql/ai-integration/daily-quota-proposal-inspect.sql)
batch. Require exactly six `BASELINE` rows and `V2_MARKERS`. The five
previously verified admission procedures must show `DefinitionLineEndings = LF`
and their pinned digests. Require `dbo.AiReserveQuotaV1` to show
`DefinitionLineEndings = CRLF` and
`DefinitionSHA256 = D73F52950FA61AC68EACDA3FFAE87E5148D50384FC2E8DDB1C301F7124A64D07`.
The script displays the procedure name as `AiReserveQuotaV1`.
Any other reserve result, including the approved disposable LF fingerprint,
is a discrepancy against the observed production baseline. Marker presence
establishes a prerequisite. Run the existing full V2 catalog check with the
retained JAR and the configured 19-input attestation as independent
verifications. Preserve the six raw digests and line-ending classifications
in the protected release journal.

## Deployment and rollback order

Separate approval is required for transfer upload, promotion, app OFF,
SQL OFF, pointer changes, procedure changes, SQL ON and app ON. Establish
the release lock, publishing freeze, rollback authority and a fresh
protected journal before the first write. Preserve the PR #2026 evidence
and capture each serving instance, nonce-bound JVM JAR, exact startup
pointer and original configuration, Web provenance, ordinary health and
discovery, V2, all five controls, tenant-policy digest and product rowversion.
Require the retained PR #2026 SHA above and independent protection of its
artifact and settings. Bind the reviewed candidate and SQL SHA-256 values
in the private change record. Historical release runner entry points are
pinned to other artifacts and cannot authorize this release. Before any
mutation, qualify a new release-specific binding of the reviewed immutable
upload, pointer, audited containment, and native attestation primitives.
The [PR #2025 coordinated release runbook](production-mcp-disconnect-deployment.md)
documents those primitives and the dual OFF/ON transitions.

1. Stage only the candidate API JAR using conditional transfer creation and
   independent remote hash verification. Separately promote to the immutable
   digest-derived name, verify the destination digest and transfer absence,
   and confirm the original remains active. Keep Web untouched.
2. Obtain independent approval and set application MCP OFF first, then SQL
   OFF through the existing audited five-control transition. Read both back
   independently. Require matching policy digest and only expected control
   rowversion changes. Application and database health remain HTTP 200.
3. Authorize and switch only the API startup pointer while both layers are
   OFF. Verify nonce-bound candidate bytes in every serving JVM, no prior
   workers still serving, and ordinary health. Use the configured 19-input
   verifier against the candidate and the still-baseline SQL catalog.
4. Separately authorize the SQL change. On a fresh, validated production
   SSMS owner connection as above, open and execute the exact reviewed
   [migration batch](sql/ai-integration/daily-quota-proposal-migration.sql)
   once. Require `DailyQuotaCatalogState = UPDATED`. In a different fresh
   session execute the read-only inspection and require six `UPDATED`
   records and `V2_MARKERS`. Require the reserve definition to retain
   its captured CRLF format and match its reviewed updated fingerprint
   in the inspection batch. Verify the whole graph with the candidate's
   configured 19-input attestation while OFF. Compare policy and controls
   again. After an ambiguous acknowledgement inspect once and reconcile
   before any subsequent mutation. Mixed, drift, lock failure or missing
   evidence keeps the release stopped.
5. Separately authorize SQL ON, verify all five controls and policy, then
   separately authorize application MCP ON. Reverify running JAR bytes
   after the restart boundary and continue to acceptance.

For rollback, re-establish and independently verify application and SQL
OFF through the audited controls. Reconcile all worker, control, and
catalog states. If SQL is UPDATED, first compare its approved line-ending
classification with the captured baseline. A representation change requires
reconciliation. Then separately authorize and execute the
[rollback batch](sql/ai-integration/daily-quota-proposal-rollback.sql)
once from a fresh SSMS owner session. Inspect using a new read-only
session and require all six BASELINE results with the exact captured
hashes and formats, including the original CRLF hash. Run the original V2 catalog
check and retained JAR attestation before switching. If SQL is already
BASELINE, verify the same evidence and skip SQL DDL. Only then authorize
restoring the captured exact PR #2026 startup pointer and settings with
MCP still OFF. Verify the retained JAR digest on every live JVM and all
ordinary health checks. Any restoration or reactivation of SQL and app
MCP requires separate approval and a fresh readback. If the exact rollback
hash checks fail, retain the compatible candidate and keep MCP OFF.
All incurred reservations stay charged even when the previous limit is
restored.

## Production acceptance after authorized activation

1. Record the current worker digest, unchanged Web provenance, API and
   database health at HTTP 200, anonymous MCP POST challenge at HTTP 401,
   and unchanged tenant-policy digest. Confirm SQL V2, five controls ON and
   the exact six UPDATED fingerprints. Record the completed 19-input
   verification and two distinct scheduled CASE_AND_EXTERNAL READY passes
   strictly after activation.
2. Use only the previously approved synthetic user, integration and synthetic
   Case. Complete or resume the approved OAuth flow. Verify discovery finds
   the existing read-only Case search and overview tools. Send one overview
   for the known synthetic Case and one bounded search using a known three
   or more character synthetic term. Require an authorized overview and a
   synthetic-only search result. Record UTC, status, allowed operation
   category, and opaque operation ID if provided. Keep Case data and secrets
   out of the evidence summary.
3. For those two calls use approved tenant-scoped aggregate/audit evidence
   to verify the overview charged 1, search charged 10, and their expected
   audit and handoff completed. Do not burn production quota to prove
   boundaries or induce denials. Exercise boundaries, concurrency, and
   negative authorization in the isolated qualification. Stop and reconcile
   any unexpected outcome before retrying.

The unexplained 195 units remain a separate investigation. Earlier
deployment and functional acceptance records retain their existing status.
