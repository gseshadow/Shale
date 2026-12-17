-- SQLCMD mode. See the operator runbook. Run only by a separately authorized
-- deployment owner. No application roles, RLS policies or controls are altered.
:On Error exit
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME()<>N'Shale' OR USER_NAME()<>N'dbo' OR @@TRANCOUNT<>0 OR (2 & @@OPTIONS)<>0
    THROW 50000,'QUOTA_DIAGNOSTIC_INSTALL_TARGET_REFUSED',1;
IF SCHEMA_ID(N'quota_observer') IS NOT NULL OR CERT_ID(N'QuotaIncident195Certificate') IS NOT NULL
    THROW 50000,'QUOTA_DIAGNOSTIC_ALREADY_INSTALLED',1;
IF NOT EXISTS(SELECT 1 FROM sys.symmetric_keys WHERE name=N'##MS_DatabaseMasterKey##')
    THROW 50000,'EXISTING_DATABASE_MASTER_KEY_REQUIRED',1;
IF NOT EXISTS(SELECT 1 FROM sys.databases WHERE database_id=DB_ID() AND delayed_durability_desc<>N'FORCED')
    THROW 50000,'DURABLE_AUDIT_REQUIRED',1;

BEGIN TRANSACTION;
DECLARE @tenant int=TRY_CONVERT(int,N'$(SyntheticTenantId)'), @actor int=TRY_CONVERT(int,N'$(SyntheticUserId)');
DECLARE @operator sysname=N'$(OperatorDatabaseUser)', @login sysname=N'$(OperatorOriginalLogin)';
DECLARE @reviewed binary(32)=TRY_CONVERT(binary(32),N'$(ReviewedRlsSha256)',1);
DECLARE @rls nvarchar(max)=OBJECT_DEFINITION(OBJECT_ID(N'sec.fn_FilterByTenant'));
DECLARE @role int=DATABASE_PRINCIPAL_ID(N'ShaleAdmins');
IF ISNULL(@tenant,0)<1 OR ISNULL(@actor,0)<1 OR @login=N'' OR @rls IS NULL
   OR LEN(N'$(ReviewedRlsSha256)')<>66 OR @reviewed IS NULL OR HASHBYTES('SHA2_256',@rls)<>@reviewed
   OR NOT EXISTS(SELECT 1 FROM dbo.Users WHERE ShaleClientId=@tenant AND Id=@actor)
    THROW 50000,'REVIEWED_SCOPE_OR_PREDICATE_REQUIRED',1;

-- This role may supply the already-reviewed RLS function's identity branch,
-- but must carry no object authority, ownership or inherited role authority.
IF @role IS NULL OR EXISTS(SELECT 1 FROM sys.database_permissions WHERE grantee_principal_id=@role)
   OR EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id=@role)
   OR EXISTS(SELECT 1 FROM sys.schemas WHERE principal_id=@role)
   OR EXISTS(SELECT 1 FROM sys.objects WHERE principal_id=@role)
   OR EXISTS(SELECT 1 FROM sys.database_principals WHERE owning_principal_id=@role)
    THROW 50000,'RLS_MARKER_ROLE_HAS_UNREVIEWED_AUTHORITY',1;

IF EXISTS(
    SELECT 1 FROM (VALUES(N'dbo.AiQuotaReservation'),(N'dbo.AiRememberedInvocationV1'),
       (N'dbo.AiCaseDataInvocation'),(N'dbo.AiCimdInvocationV1'),
       (N'dbo.IntegrationAccessAuditLog'),(N'dbo.AiRememberedUseV1')) t(ObjectName)
    WHERE NOT EXISTS(SELECT 1 FROM sys.objects o JOIN sys.schemas os ON os.schema_id=o.schema_id
                     WHERE o.object_id=OBJECT_ID(t.ObjectName,N'U') AND COALESCE(o.principal_id,os.principal_id)=USER_ID(N'dbo'))
       OR NOT EXISTS(SELECT 1 FROM sys.security_predicates p
       JOIN sys.security_policies s ON s.object_id=p.object_id
       WHERE p.target_object_id=OBJECT_ID(t.ObjectName,N'U') AND p.predicate_type=0
         AND s.object_id=OBJECT_ID(N'sec.TenantFilter') AND s.is_enabled=1 AND s.is_schema_bound=1
         AND p.predicate_definition COLLATE Latin1_General_100_BIN2=N'([sec].[fn_FilterByTenant]([ShaleClientId]))')
)
    THROW 50000,'REVIEWED_EVIDENCE_FILTERS_REQUIRED',1;

CREATE ROLE QuotaIncidentOperator AUTHORIZATION dbo;
CREATE ROLE QuotaIncidentApprover AUTHORIZATION dbo;
GO
CREATE SCHEMA quota_observer AUTHORIZATION dbo;
GO
CREATE TABLE quota_observer.Incident (
    Id tinyint NOT NULL PRIMARY KEY CHECK(Id=1),
    TenantId int NOT NULL, ActorId int NOT NULL,
    WindowStartUtc datetime2(7) NOT NULL, WindowEndUtc datetime2(7) NOT NULL,
    Purpose varchar(32) NOT NULL CHECK(Purpose='SYNTHETIC_QUOTA_INCIDENT_195'),
    ExpectedUnits bigint NOT NULL CHECK(ExpectedUnits=195),
    OperatorPrincipalId int NOT NULL, OperatorSid varbinary(85) NOT NULL,
    OperatorName sysname COLLATE Latin1_General_100_BIN2 NOT NULL,
    OperatorLogin sysname COLLATE Latin1_General_100_BIN2 NOT NULL,
    RlsHash binary(32) NOT NULL
);
INSERT quota_observer.Incident
SELECT 1,TRY_CONVERT(int,N'$(SyntheticTenantId)'),TRY_CONVERT(int,N'$(SyntheticUserId)'),
       '2026-12-16T19:02:36.1833530','2026-12-17T19:02:36.1833530','SYNTHETIC_QUOTA_INCIDENT_195',195,
       p.principal_id,p.sid,p.name,N'$(OperatorOriginalLogin)',CONVERT(binary(32),N'$(ReviewedRlsSha256)',1)
FROM sys.database_principals p
WHERE p.name=N'$(OperatorDatabaseUser)' AND p.principal_id>4
  AND p.type IN ('S','U','E') AND p.authentication_type<>0;
IF @@ROWCOUNT<>1 THROW 50000,'INDIVIDUAL_DATABASE_OPERATOR_REQUIRED',1;

CREATE TABLE quota_observer.IncidentEvidenceTarget (ObjectId int NOT NULL PRIMARY KEY);
INSERT quota_observer.IncidentEvidenceTarget
SELECT OBJECT_ID(t.ObjectName,N'U')
FROM (VALUES(N'dbo.AiQuotaReservation'),(N'dbo.AiRememberedInvocationV1'),
      (N'dbo.AiCaseDataInvocation'),(N'dbo.AiCimdInvocationV1'),
      (N'dbo.IntegrationAccessAuditLog'),(N'dbo.AiRememberedUseV1')) t(ObjectName);

CREATE TABLE quota_observer.Approval (
    AuthorizationId uniqueidentifier NOT NULL PRIMARY KEY,
    IncidentId tinyint NOT NULL REFERENCES quota_observer.Incident(Id),
    IssuedAtUtc datetime2(7) NOT NULL, ExpiresAtUtc datetime2(7) NOT NULL,
    ApproverSid varbinary(85) NOT NULL, ApproverLogin sysname NOT NULL,
    ApprovalReference uniqueidentifier NOT NULL UNIQUE,
    ConsumedAtUtc datetime2(7) NULL,
    CHECK(ExpiresAtUtc>IssuedAtUtc AND ExpiresAtUtc<=DATEADD(minute,30,IssuedAtUtc))
);
CREATE TABLE quota_observer.DiagnosticAudit (
    AuthorizationId uniqueidentifier NOT NULL PRIMARY KEY REFERENCES quota_observer.Approval(AuthorizationId),
    OperatorSid varbinary(85) NOT NULL, OperatorLogin sysname NOT NULL,
    TenantId int NOT NULL, ActorId int NOT NULL, WindowStartUtc datetime2(7) NOT NULL, WindowEndUtc datetime2(7) NOT NULL,
    Purpose varchar(32) NOT NULL, RecordedAtUtc datetime2(7) NOT NULL,
    Reservations bigint NOT NULL, ChargedUnits bigint NOT NULL, ZeroCostBoundarySearches bigint NOT NULL
);

CREATE CERTIFICATE QuotaIncident195Certificate WITH SUBJECT='Shale aggregate-only synthetic quota incident 195';
CREATE USER QuotaIncident195Signer FOR CERTIFICATE QuotaIncident195Certificate;
ALTER ROLE ShaleAdmins ADD MEMBER QuotaIncident195Signer;
GRANT VIEW DEFINITION ON ROLE::ShaleAdmins TO QuotaIncident195Signer;
GRANT VIEW DEFINITION ON OBJECT::sec.fn_FilterByTenant TO QuotaIncident195Signer;
GRANT VIEW DEFINITION ON OBJECT::sec.TenantFilter TO QuotaIncident195Signer;
-- Static dbo ownership chaining supplies access only along this module's fixed
-- references. Adding SELECT grants to a V2 evidence object changes its attestation.
GO
:r docs/sql/quota-operator-procedures.sql
GO
ADD SIGNATURE TO OBJECT::quota_observer.ReadApprovedIncident195 BY CERTIFICATE QuotaIncident195Certificate;
ALTER CERTIFICATE QuotaIncident195Certificate REMOVE PRIVATE KEY;
GRANT EXECUTE ON OBJECT::quota_observer.IssueIncident195Approval TO QuotaIncidentApprover;
GRANT EXECUTE ON OBJECT::quota_observer.RunIncident195 TO QuotaIncidentOperator;
-- No members are added to either operator role during installation.
COMMIT TRANSACTION WITH (DELAYED_DURABILITY=OFF);
