# Synthetic quota incident 195 operator diagnostic

**Draft. Production installation and execution require independent security review
and separate production authorization.** The packet changes only dedicated SQL
diagnostic objects. Live quota accounting, existing RLS definitions, product
controls and application code are outside its scope.

## Owner installation and review

Use the [migration](sql/quota-operator-install.sql),
[procedure definitions](sql/quota-operator-procedures.sql) and
[rollback](sql/quota-operator-rollback.sql) from the same commit. Both packets
include the same [target guard](sql/quota-operator-target.sql). Start with the
[read-only production preflight](sql/quota-operator-preflight.sql). Verify the exact
deployed V2 catalog and existing verifier receipts before and after installation.
Independently review the six evidence FILTER bindings and the full
sec.fn_FilterByTenant definition through the approved neutral catalog connection.
Pin the SHA-256 of the exact SQL Server nvarchar module definition, represented
as a 0x-prefixed 64-digit hex value. Do not derive a release pin from an
unreviewed database. Confirm an existing usable database master key and durable
commits before installation.

The reviewed predicate must contain its existing ShaleAdmins identity branch.
The diagnostic certificate user supplies that marker only inside the fixed
signed procedure. A second certificate signs the public entry and countersigns
the private reader. This entry-token check still refuses a direct call if
someone accidentally grants EXECUTE on the private reader. Both certificate
users are loginless, and neither caller role joins ShaleAdmins. The marker must
be a dbo-owned role with no direct grants, securable ownership or inherited role authority. If
the live catalog fails those checks, stop for security review. No existing role
permissions are removed to make installation pass. The certificate supplies
only the marker and narrow metadata permissions. Static dbo ownership chaining
supplies the fixed reads without adding grants on the attested V2 tables.
Both signing private keys are removed before commit. The signed code applies the
approved tenant and user to the ledger and enforces full reservation ownership
on evidence joins. It does not change session context or RLS.

The owner independently verifies the synthetic tenant and actor, the individual
operator database principal and original login, and the reviewed predicate
receipt. The operator can confirm the identity in an existing approved SSMS
connection. Keep the names in the restricted change record.

```sql
SELECT DB_NAME() AS DatabaseName, USER_NAME() AS OperatorDatabaseUser,
       ORIGINAL_LOGIN() AS OperatorOriginalLogin, @@TRANCOUNT AS OpenTransactions;
```

Use a certificate-validated connection to tcp:shale.database.windows.net,1433,
database Shale, and the existing authorized authentication mode. From the
reviewed checkout root use SQLCMD with error exit enabled, the owner identity,
and the following private SQLCMD variables. SQLCMD performs text substitution.
The owner must validate the inputs and escape any SQL string-literal characters
in names before supplying them. Do not pass credentials as SQLCMD variables.

| Variable | Reviewed input |
| --- | --- |
| QuotaDeploymentMode | PRODUCTION or explicitly authorized NONPRODUCTION |
| QuotaExpectedServer | Exact SERVERPROPERTY('ServerName') from the approved target's read-only preflight |
| QuotaExpectedDatabase | Exact DB_NAME() from that same target |
| QuotaExpectedEngineEdition | 5 for Azure SQL Database or 3 for qualifying SQL Server Developer |
| SyntheticTenantId, SyntheticUserId | Independently verified synthetic scope |
| OperatorDatabaseUser, OperatorOriginalLogin | Exact individual principal and original login |
| ReviewedRlsSha256 | Independently reviewed predicate-definition hash |

With an approved Entra owner identity, the command form is:

```powershell
sqlcmd -S tcp:shale.database.windows.net,1433 -d Shale -G -b `
  -v QuotaDeploymentMode=PRODUCTION QuotaExpectedServer="<reviewed exact logical server>" `
     QuotaExpectedDatabase=Shale QuotaExpectedEngineEdition=5 `
     SyntheticTenantId="<approved ID>" SyntheticUserId="<approved ID>" `
     OperatorDatabaseUser="<approved principal>" OperatorOriginalLogin="<approved login>" `
     ReviewedRlsSha256="<reviewed 0x-prefixed digest>" `
  -i docs/sql/quota-operator-install.sql
```

Production is pinned to Azure SQL logical server shale, database Shale. A
NONPRODUCTION packet requires its own explicitly approved server, database and
engine pins. The production logical server is refused in that mode. Installation
records the matched identity and rollback revalidates both its explicit pins and
that record. A diagnostic copy restored to a different database or logical server
cannot issue or consume an approval. Reauthorizing a restored copy requires a
separately reviewed packet, never editing the receipt just to make rollback pass.

The script installs no role members. Under separately authorized role assignment,
give the bound individual operator membership in QuotaIncidentOperator and a
different individual approver membership in QuotaIncidentApprover. Verify each
has only the intended entry-point EXECUTE, no direct ledger or audit reads,
and no impersonation, DDL, owner, signing or role-admin authority. Record the
certificate signatures, removed private keys, exact signer metadata grants and unchanged
V2 catalog. Changing signed code requires a new reviewed signing packet.

The owner can confirm signature, key removal and neutral execution identity
using metadata only:

```sql
SELECT OBJECT_NAME(p.major_id) AS ModuleName,c.name AS SigningCertificate,
       p.crypt_type_desc AS SignatureType,c.pvt_key_encryption_type_desc AS KeyState,
       m.execute_as_principal_id AS ExecutionIdentityOverride
FROM sys.crypt_properties p JOIN sys.certificates c ON c.thumbprint=p.thumbprint
JOIN sys.sql_modules m ON m.object_id=p.major_id
WHERE OBJECT_SCHEMA_NAME(p.major_id)=N'quota_observer'
  AND c.name IN(N'QuotaIncident195Certificate',N'QuotaIncident195EntryCertificate')
ORDER BY ModuleName,SigningCertificate;
```

Require the public signature plus the private signature and countersignature, all
with NO_PRIVATE_KEY and no execution identity override.

```sql
ALTER ROLE QuotaIncidentOperator ADD MEMBER [approved individual operator];
ALTER ROLE QuotaIncidentApprover ADD MEMBER [different approved approver];
```

## Issue a single approval in SSMS

Open a fresh, neutral, certificate-validated window in Shale as the individual
approver. Replace the private NULL placeholders with the two approved IDs and
the GUID of the independently approved change record. Use one change record
reference per approval. The procedure rejects any scope, window or purpose
different from the installed incident. It records the authorizer and limits the
approval lifetime to 30 minutes.

```sql
DECLARE @TenantId int = NULL;
DECLARE @UserId int = NULL;
DECLARE @ApprovalReference uniqueidentifier = NULL;
DECLARE @ExpiresAtUtc datetime2(7) = DATEADD(minute, 15, SYSUTCDATETIME());
DECLARE @AuthorizationId uniqueidentifier;
EXEC quota_observer.IssueIncident195Approval
    @SyntheticTenantId=@TenantId, @SyntheticUserId=@UserId,
    @WindowStartUtc='2026-12-16T19:02:36.1833530',
    @WindowEndUtc='2026-12-17T19:02:36.1833530',
    @Purpose='SYNTHETIC_QUOTA_INCIDENT_195', @ExpiresAtUtc=@ExpiresAtUtc,
    @ApprovalReference=@ApprovalReference, @AuthorizationId=@AuthorizationId OUTPUT;
SELECT @AuthorizationId AS AuthorizationId;
```

Convey the single-use ID only to the bound operator via the approved private
channel. The ID alone does not authorize execution. Issuance durably records the
deployment and complete incident row versions plus a fingerprint of all six
evidence-target identities and versions. Any configuration write, including one
that restores identical values, invalidates outstanding approvals for that
configuration. Verify and independently reauthorize the new configuration
before issuing a replacement.

## Execute in SSMS and preserve evidence

Open a fresh window in Shale on the same certificate-validated connection
as the individual operator. Use standard query mode with autocommit, no open
transaction and no tenant or principal context. Replace the NULL privately
with the issued authorization ID and run once.

```sql
DECLARE @AuthorizationId uniqueidentifier = NULL;
EXEC quota_observer.RunIncident195 @AuthorizationId=@AuthorizationId;
```

The procedure resets a caller's ROWCOUNT limit before processing. It acquires the
same configuration locks as issuance, rejects stale approvals, and rechecks
expiry after acquiring the consumption lock. Configuration remains locked
through the audit commit. Approval consumption and audit commit together before either result
set is emitted. The audit holds the operator SID and original login, authorization
reference, fixed scope, purpose, timestamp and safe totals. Business data is
read-only. A failed query or audit rolls back both writes. If a connection drops
after commit, the authorization stays consumed. Preserve the closed error code and
have the separately authorized owner reconcile the private receipt and audit
before considering another execution.

### Output contract

1. TOTAL, UTC_HOUR and ATTRIBUTION groups include the relevant operation,
   admission status, cost, hour, closed proof route or audit outcome category,
   and counts. Counts cover reservations, charged units, distinct registrations
   overall and charged, terminal failures and audited handoffs. Only TOTAL
   contains DeltaFrom195. It is present even for an empty window. Hourly and
   attribution rows each separately sum to that total. Registration counts across
   separate groups can overlap.
2. Window bounds, expected units and exact upper-boundary counts. The boundary
   check counts all reservations, zero-cost search denials, and zero-cost denials
   with a matching QUOTA audit. The charge interval excludes both endpoints.
   An audited handoff establishes the server handoff record and cannot establish
   remote receipt.

No result includes tenant, user, Case, registration or invocation IDs, names,
credentials or raw reservation rows. Keep approval IDs separate from any
aggregate evidence retained for the investigation.

## Offline qualification record

Native SQL Server 2022 Developer ran in a network-isolated disposable container.
The fixture used the repo definitions of the six evidence tables without
unrelated foreign-key dependencies, the documented strict tenant predicate
with its role marker, and separate actual operator, second operator and approver
SQL logins. It did not contain production data. The SQLCMD install ran with a
fixture-specific independently read predicate hash.

The [native test runner](../build/sql-confinement/Test-QuotaIncident195.ps1)
uses [this fixture](../build/sql-confinement/QuotaIncident195Fixture.sql).
Run it from the reviewed checkout against a fresh Docker SQL Server 2022
Developer container with no network and no published port. The runner
requires a task-owned name of the form shale-quota-remediation- followed by
ten lowercase hexadecimal digits and a shale.task=quota-remediation-local
label, and checks both the label and network mode before connecting. Pass
the container name with -Container. Use a disposable SA password set with
MSSQL_SA_PASSWORD when creating the container. Remove only that test container
after the suite, including on failure.

| Check | Native result |
| --- | --- |
| Correct operator, valid approval | Two aggregate result sets after one consumed approval and one durable audit. The fixture returned 195 units, 26 prior reservations, one audited handoff and one zero-cost failed search at the exact upper boundary. |
| Tenant, actor and time scoping | Different tenant/user, wrong window/purpose, expired and operator self-approval attempts denied. Adjacent UTC boundary rows and other tenant/user rows did not affect the result. |
| Source attribution | Remembered, predecessor, external, unmatched, handoff-unverified, audited handoff, invalid-input and quota-denial groups exercised. |
| Least privilege | Wrong SQL operator, private entry even with an injected EXECUTE grant, ledger SELECT and audit SELECT refused. Caller marker and session context unchanged. Two signatures and one countersignature, no private keys, no new grants on evidence objects and no impersonating module. |
| Concurrency and replay | Concurrent duplicate approval reference and concurrent consumption each had one winner. Consumed and expired approvals released no results. |
| Scope seal | Each incident field mutation and its subsequent revert refused without output or consumption. Deployment and evidence target revisions also refused. A concurrent configuration writer invalidated the older approval. The successful reader held configuration locks through the audit commit. |
| ROWCOUNT and targets | A caller limit of one still returned complete hourly and attribution sets and the matching audit. Wrong logical server, database, engine and deployment mode failed for install and rollback. Rollback also refused a mismatch with the installed target record. |
| Dependencies | Broken source ownership chain, disabled RLS and substituted FILTER returned no result and left approval unused. Refused audit insert returned no result and rolled back both writes. |
| Empty and boundary evidence | An empty interval produced one audited zero total. A separate fixture write of an exact ownership-matched quota audit produced one audited quota denial at the boundary. |
| Rollback | Native rollback removed all three entry points and both signers. Repeated rollback kept the diagnostic disabled and retained all fixture approvals and committed audit records. |

This fixture establishes the module behavior on native SQL Server. Repeat
the signed and countersigned flow using actual distinct Entra identities on an
explicitly authorized nonproduction Azure SQL target. Verify the database
master key is usable, the live predicate fingerprint independently reviewed,
and the live marker role's owner, permissions, memberships and securables
match the guard. Compare the full deployed V2 attestation before and after
installation and rollback there. Identity and catalog preflight then need
to pass on production under separate authorization. The production 195-unit
breakdown has not been run or established.

## Rollback

Under separate production authorization, run docs/sql/quota-operator-rollback.sql
in SQLCMD mode as the approved owner with the same four validated target pins
used for installation. It removes the three entry points and both signers
and retains incident, approval and audit tables, plus the inert caller roles.
Verify DISABLED_HISTORY_RETAINED, absence of the signer and entry points,
unchanged controls and V2, and preserved audit counts. Reconcile any ambiguous
outcome independently. Reinstallation needs a reviewed forward migration
preserving the approval and audit history.
