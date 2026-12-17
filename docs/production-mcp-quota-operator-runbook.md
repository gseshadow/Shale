# Synthetic quota incident 195 operator diagnostic

**Draft. Production installation and execution require independent security review
and separate production authorization.** The packet changes only dedicated SQL
diagnostic objects. Live quota accounting, existing RLS definitions, product
controls and application code are outside its scope.

## Owner installation and review

Use the [migration](sql/quota-operator-install.sql),
[procedure definitions](sql/quota-operator-procedures.sql) and
[rollback](sql/quota-operator-rollback.sql) from the same commit. Verify the exact
deployed V2 catalog and existing verifier receipts before and after installation.
Independently review the six evidence FILTER bindings and the full
sec.fn_FilterByTenant definition through the approved neutral catalog connection.
Pin the SHA-256 of the exact SQL Server nvarchar module definition, represented
as a 0x-prefixed 64-digit hex value. Do not derive a release pin from an
unreviewed database. Confirm an existing usable database master key and durable
commits before installation.

The reviewed predicate must contain its existing ShaleAdmins identity branch.
The certificate user has no login and gains the marker only to supply it inside
the fixed signed procedure. Neither caller role joins ShaleAdmins. The marker
role must carry no direct grants, ownership or inherited role authority. If
the live catalog fails those checks, stop for security review. No existing role
permissions are removed to make installation pass. The certificate supplies
only the marker and narrow metadata permissions. Static dbo ownership chaining
supplies the fixed reads without adding grants on the attested V2 tables.
The signing private key is removed before commit. The signed code applies the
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
| SyntheticTenantId, SyntheticUserId | Independently verified synthetic scope |
| OperatorDatabaseUser, OperatorOriginalLogin | Exact individual principal and original login |
| ReviewedRlsSha256 | Independently reviewed predicate-definition hash |

With an approved Entra owner identity, the command form is:

```powershell
sqlcmd -S tcp:shale.database.windows.net,1433 -d Shale -G -b `
  -v SyntheticTenantId="<approved ID>" SyntheticUserId="<approved ID>" `
     OperatorDatabaseUser="<approved principal>" OperatorOriginalLogin="<approved login>" `
     ReviewedRlsSha256="<reviewed 0x-prefixed digest>" `
  -i docs/sql/quota-operator-install.sql
```

The script installs no role members. Under separately authorized role assignment,
give the bound individual operator membership in QuotaIncidentOperator and a
different individual approver membership in QuotaIncidentApprover. Verify each
has only the intended entry-point EXECUTE, no direct ledger or audit reads,
and no impersonation, DDL, owner, signing or role-admin authority. Record the
certificate signature, removed private key, exact signer metadata grants and unchanged
V2 catalog. Changing signed code requires a new reviewed signing packet.

The owner can confirm signature, key removal and neutral execution identity
using metadata only:

```sql
SELECT CASE WHEN EXISTS (
           SELECT 1 FROM sys.crypt_properties p JOIN sys.certificates c ON c.thumbprint=p.thumbprint
           WHERE p.major_id=OBJECT_ID(N'quota_observer.ReadApprovedIncident195')
             AND c.name=N'QuotaIncident195Certificate'
             AND c.pvt_key_encryption_type_desc=N'NO_PRIVATE_KEY'
       ) AND EXISTS (
           SELECT 1 FROM sys.sql_modules
           WHERE object_id=OBJECT_ID(N'quota_observer.ReadApprovedIncident195')
             AND execute_as_principal_id IS NULL
       ) THEN 'SIGNED_NO_PRIVATE_KEY_CALLER_CONTEXT' ELSE 'STOP' END AS DiagnosticModuleState;
```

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
channel. The ID alone does not authorize execution.

## Execute in SSMS and preserve evidence

Open a fresh window in Shale on the same certificate-validated connection
as the individual operator. Use standard query mode with autocommit, no open
transaction and no tenant or principal context. Replace the NULL privately
with the issued authorization ID and run once.

```sql
DECLARE @AuthorizationId uniqueidentifier = NULL;
EXEC quota_observer.RunIncident195 @AuthorizationId=@AuthorizationId;
```

The procedure locks and consumes the approval and rechecks expiry after lock
acquisition. Approval consumption and audit commit together before either result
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

| Check | Native result |
| --- | --- |
| Correct operator, valid approval | Two aggregate result sets after one consumed approval and one durable audit. The fixture returned 195 units, 26 prior reservations, one audited handoff and one zero-cost failed search at the exact upper boundary. |
| Tenant, actor and time scoping | Different tenant/user, wrong window/purpose, expired and operator self-approval attempts denied. Adjacent UTC boundary rows and other tenant/user rows did not affect the result. |
| Source attribution | Remembered, predecessor, external, unmatched, handoff-unverified, audited handoff, invalid-input and quota-denial groups exercised. |
| Least privilege | Wrong SQL operator, unsigned caller access to private entry, ledger SELECT and audit SELECT refused. Caller marker and session context unchanged. One signed module, no private key, no new grants on evidence objects and no impersonating module. |
| Concurrency and replay | Concurrent duplicate approval reference and concurrent consumption each had one winner. Consumed and expired approvals released no results. |
| Dependencies | Broken source ownership chain, disabled RLS and substituted FILTER returned no result and left approval unused. Refused audit insert returned no result and rolled back both writes. |
| Empty and boundary evidence | An empty interval produced one audited zero total. A separate fixture write of an exact ownership-matched quota audit produced one audited quota denial at the boundary. |
| Rollback | Native rollback removed all three entry points and the signer, and retained the five committed fixture audit records. |

This fixture establishes the module behavior on native SQL Server. Live Azure
SQL identity behavior, live predicate/marker authority and the full deployed V2
attestation remain independent release gates. The production 195-unit breakdown
has not been run or established.

## Rollback

Under separate production authorization, run docs/sql/quota-operator-rollback.sql
as the approved owner against Shale. It removes the three entry points and signer
and retains incident, approval and audit tables, plus the inert caller roles.
Verify DISABLED_HISTORY_RETAINED, absence of the signer and entry points,
unchanged controls and V2, and preserved audit counts. Reconcile any ambiguous
outcome independently. Reinstallation needs a reviewed forward migration
preserving the approval and audit history.
