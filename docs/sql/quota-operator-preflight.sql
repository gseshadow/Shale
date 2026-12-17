-- PR #2027 quota-operator remediation. SSMS standard query mode, fresh connection to
-- tcp:shale.database.windows.net,1433 / Shale with TLS certificate validation.
-- Run IDENTITY as the actual operator AND actual approver, each in a separate
-- connection. Run OWNER as the existing production dbo catalog operator.
-- Keep identity names and fingerprints private. No installation is authorized.
SET NOCOUNT ON;
SET ROWCOUNT 0;
SET LOCK_TIMEOUT 3000;
SET DEADLOCK_PRIORITY LOW;
SET TRANSACTION ISOLATION LEVEL READ COMMITTED;

DECLARE @Mode varchar(8) = 'IDENTITY'; -- change to OWNER for the dbo pass
DECLARE @ApprovedSyntheticTenantId int = NULL; -- OWNER only, private verified input
DECLARE @ApprovedSyntheticUserId int = NULL;   -- OWNER only, private verified input

IF DB_NAME() COLLATE Latin1_General_100_BIN2 <> N'Shale'
   OR ISNULL(CONVERT(int, SERVERPROPERTY('EngineEdition')), 0) <> 5
   OR @@TRANCOUNT <> 0 OR (2 & @@OPTIONS) <> 0
   OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL
   OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
    THROW 50000, 'FRESH_NEUTRAL_AZURE_SHALE_CONNECTION_REQUIRED', 1;

IF @Mode NOT IN ('IDENTITY', 'OWNER')
    THROW 50000, 'UNKNOWN_PREFLIGHT_MODE', 1;

-- Database facts always reflect the actual SSMS connection.
SELECT CONVERT(sysname, SERVERPROPERTY('ServerName')) AS LogicalServer,
       DB_NAME() AS DatabaseName,
       CONVERT(int, SERVERPROPERTY('EngineEdition')) AS EngineEdition,
       CASE WHEN LOWER(CONVERT(sysname,SERVERPROPERTY('ServerName'))) IN(N'shale',N'shale.database.windows.net')
            THEN 1 ELSE 0 END AS MatchesProductionLogicalServerPin,
       @@TRANCOUNT AS OpenTransactions,
       SYSDATETIMEOFFSET() AS ObservedSqlTime;

IF @Mode = 'IDENTITY'
BEGIN
    SELECT USER_NAME() AS DatabaseUser, ORIGINAL_LOGIN() AS OriginalLogin,
           SUSER_SNAME() AS EffectiveLogin, p.type AS PrincipalType,
           p.authentication_type_desc AS PrincipalAuthentication,
           CONVERT(varchar(66), HASHBYTES('SHA2_256', p.sid), 1) AS PrincipalSidFingerprint,
           CASE WHEN p.principal_id > 4 AND p.type IN ('S','U','E')
                          AND p.authentication_type <> 0 AND p.sid IS NOT NULL
                THEN 1 ELSE 0 END AS InstallerIdentityShapeMatches,
           CASE WHEN SUSER_SNAME() COLLATE Latin1_General_100_BIN2
                          = ORIGINAL_LOGIN() COLLATE Latin1_General_100_BIN2
                THEN 1 ELSE 0 END AS EffectiveAndOriginalLoginMatch,
           IS_ROLEMEMBER(N'db_owner') AS DbOwnerMembership,
           IS_ROLEMEMBER(N'ShaleAdmins') AS ShaleAdminsMembership,
           IS_ROLEMEMBER(N'QuotaIncidentOperator') AS IncidentOperatorMembership,
           IS_ROLEMEMBER(N'QuotaIncidentApprover') AS IncidentApproverMembership,
           HAS_PERMS_BY_NAME(DB_NAME(), 'DATABASE', 'CONTROL') AS DatabaseControl
    FROM (VALUES(1)) expected(Present)
    LEFT JOIN sys.database_principals p ON p.principal_id=USER_ID();

    -- Same object/column permission check as the unsigned Run entry point.
    -- Compare NULL object visibility with the OWNER inventory, not with a zero.
    SELECT t.ObjectName,
           CASE WHEN OBJECT_ID(t.ObjectName) IS NULL THEN 'NOT_VISIBLE' ELSE 'VISIBLE' END AS ObjectVisibility,
           HAS_PERMS_BY_NAME(t.ObjectName,'OBJECT','SELECT') AS ObjectSelect,
           (SELECT COUNT_BIG(*) FROM sys.columns c
            WHERE c.object_id=OBJECT_ID(t.ObjectName)
              AND HAS_PERMS_BY_NAME(t.ObjectName,'OBJECT','SELECT',c.name,'COLUMN')=1) AS VisibleSelectableColumns
    FROM (VALUES (N'dbo.AiQuotaReservation'),(N'dbo.AiRememberedInvocationV1'),
                 (N'dbo.AiCaseDataInvocation'),(N'dbo.AiCimdInvocationV1'),
                 (N'dbo.IntegrationAccessAuditLog'),(N'dbo.AiRememberedUseV1'),
                 (N'quota_observer.Incident'),(N'quota_observer.DeploymentTarget'),
                 (N'quota_observer.IncidentEvidenceTarget'),(N'quota_observer.Approval'),
                 (N'quota_observer.DiagnosticAudit')) t(ObjectName)
    ORDER BY t.ObjectName;

    SELECT permission_name AS ElevatedDatabasePermission
    FROM sys.fn_my_permissions(NULL, 'DATABASE')
    WHERE permission_name IN ('CONTROL','ALTER','ALTER ANY ROLE','ALTER ANY USER',
                              'ALTER ANY SCHEMA','ALTER ANY SECURITY POLICY','ALTER ANY CERTIFICATE',
                              'CREATE CERTIFICATE','CREATE PROCEDURE','EXECUTE','IMPERSONATE ANY USER',
                              'SELECT','SHOWPLAN','TAKE OWNERSHIP')
    ORDER BY permission_name;
    SELECT s.name AS SchemaName,
           HAS_PERMS_BY_NAME(s.name,'SCHEMA','ALTER') AS CanAlter,
           HAS_PERMS_BY_NAME(s.name,'SCHEMA','CONTROL') AS HasControl,
           HAS_PERMS_BY_NAME(s.name,'SCHEMA','EXECUTE') AS BroadExecute,
           HAS_PERMS_BY_NAME(s.name,'SCHEMA','SELECT') AS BroadSelect
    FROM sys.schemas s
    WHERE s.name IN (N'dbo',N'sec',N'quota_observer')
    ORDER BY s.name;
    -- Test only effective permissions. No impersonation is attempted.
    SELECT COUNT_BIG(*) AS OtherVisibleUsersWithEffectiveImpersonate
    FROM sys.database_principals p
    WHERE p.principal_id <> USER_ID() AND p.type IN ('S','U','E')
      AND HAS_PERMS_BY_NAME(p.name,'USER','IMPERSONATE')=1;
    RETURN;
END;

IF USER_NAME() <> N'dbo'
   OR ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','CONTROL'),0)<>1
   OR ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','VIEW DEFINITION'),0)<>1
    THROW 50000, 'EXISTING_OWNER_CATALOG_VISIBILITY_REQUIRED', 1;

SELECT d.delayed_durability_desc AS DelayedDurability,
       d.is_trustworthy_on AS TrustworthyOn, d.is_db_chaining_on AS CrossDatabaseChainingOn,
       d.is_read_committed_snapshot_on AS ReadCommittedSnapshotOn,
       CASE WHEN EXISTS(SELECT 1 FROM sys.symmetric_keys WHERE name=N'##MS_DatabaseMasterKey##')
            THEN 1 ELSE 0 END AS DatabaseMasterKeyExists,
       HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','CREATE CERTIFICATE') AS OwnerCanCreateCertificate,
       CASE WHEN SCHEMA_ID(N'quota_observer') IS NULL THEN 0 ELSE 1 END AS DiagnosticSchemaExists,
       CASE WHEN CERT_ID(N'QuotaIncident195Certificate') IS NULL THEN 0 ELSE 1 END AS DiagnosticCertificateExists,
       CASE WHEN USER_ID(N'QuotaIncident195Signer') IS NULL THEN 0 ELSE 1 END AS DiagnosticSignerExists,
       CASE WHEN CERT_ID(N'QuotaIncident195EntryCertificate') IS NULL THEN 0 ELSE 1 END AS EntryCertificateExists,
       CASE WHEN USER_ID(N'QuotaIncident195EntrySigner') IS NULL THEN 0 ELSE 1 END AS EntrySignerExists,
       CASE WHEN DATABASE_PRINCIPAL_ID(N'QuotaIncidentOperator') IS NULL THEN 0 ELSE 1 END AS DiagnosticOperatorRoleExists,
       CASE WHEN DATABASE_PRINCIPAL_ID(N'QuotaIncidentApprover') IS NULL THEN 0 ELSE 1 END AS DiagnosticApproverRoleExists
FROM sys.databases d WHERE d.database_id=DB_ID();

DECLARE @Marker int=DATABASE_PRINCIPAL_ID(N'ShaleAdmins');
SELECT @Marker AS MarkerPrincipalId, m.type_desc AS MarkerPrincipalType,
       USER_NAME(m.owning_principal_id) AS MarkerOwner,
       (SELECT COUNT_BIG(*) FROM sys.database_permissions WHERE grantee_principal_id=@Marker) AS DirectPermissionRows,
       (SELECT COUNT_BIG(*) FROM sys.database_role_members WHERE member_principal_id=@Marker) AS ParentRoleMemberships,
       (SELECT COUNT_BIG(*) FROM sys.database_role_members WHERE role_principal_id=@Marker) AS ExistingMemberCount,
       (SELECT COUNT_BIG(*) FROM sys.schemas WHERE principal_id=@Marker) AS OwnedSchemas,
       (SELECT COUNT_BIG(*) FROM sys.objects WHERE principal_id=@Marker) AS OwnedObjects,
       (SELECT COUNT_BIG(*) FROM sys.database_principals WHERE owning_principal_id=@Marker) AS OwnedPrincipals,
       (SELECT COUNT_BIG(*) FROM sys.types WHERE principal_id=@Marker) AS OwnedTypes,
       (SELECT COUNT_BIG(*) FROM sys.xml_schema_collections WHERE principal_id=@Marker) AS OwnedXmlCollections,
       (SELECT COUNT_BIG(*) FROM sys.certificates WHERE principal_id=@Marker) AS OwnedCertificates,
       (SELECT COUNT_BIG(*) FROM sys.asymmetric_keys WHERE principal_id=@Marker) AS OwnedAsymmetricKeys,
       (SELECT COUNT_BIG(*) FROM sys.symmetric_keys WHERE principal_id=@Marker) AS OwnedSymmetricKeys,
       (SELECT COUNT_BIG(*) FROM sys.fulltext_catalogs WHERE principal_id=@Marker) AS OwnedFullTextCatalogs
FROM (VALUES(1)) expected(Present)
LEFT JOIN sys.database_principals m ON m.principal_id=@Marker;

-- Marker grants already installed by someone else are evidence, not remediation.
SELECT class_desc AS SecurableClass, permission_name AS PermissionName, state_desc AS PermissionState
FROM sys.database_permissions WHERE grantee_principal_id=@Marker
ORDER BY class_desc,permission_name,state_desc;

DECLARE @RlsFunctionId int=OBJECT_ID(N'sec.fn_FilterByTenant');
DECLARE @RlsDefinition nvarchar(max)=OBJECT_DEFINITION(@RlsFunctionId);
SELECT @RlsFunctionId AS FilterFunctionObjectId,
       CONVERT(varchar(66), HASHBYTES('SHA2_256',@RlsDefinition),1) AS ObservedPredicateSha256,
       @RlsDefinition AS PredicateModuleDefinition;

SELECT t.ObjectName, o.object_id AS ObjectId,
       USER_NAME(COALESCE(o.principal_id,os.principal_id)) AS EffectiveObjectOwner,
       s.name AS FilterPolicy, SCHEMA_NAME(s.schema_id) AS FilterPolicySchema,
       s.is_enabled AS FilterPolicyEnabled, s.is_schema_bound AS FilterPolicySchemaBound,
       p.predicate_definition AS FilterBinding,
       CASE WHEN COALESCE(o.principal_id,os.principal_id)=USER_ID(N'dbo')
                      AND s.object_id=OBJECT_ID(N'sec.TenantFilter')
                      AND s.is_enabled=1 AND s.is_schema_bound=1
                      AND p.predicate_definition COLLATE Latin1_General_100_BIN2
                          = N'([sec].[fn_FilterByTenant]([ShaleClientId]))'
            THEN 1 ELSE 0 END AS MatchesInstallerRequirements
FROM (VALUES (N'dbo.AiQuotaReservation'),(N'dbo.AiRememberedInvocationV1'),
             (N'dbo.AiCaseDataInvocation'),(N'dbo.AiCimdInvocationV1'),
             (N'dbo.IntegrationAccessAuditLog'),(N'dbo.AiRememberedUseV1')) t(ObjectName)
LEFT JOIN sys.objects o ON o.object_id=OBJECT_ID(t.ObjectName,N'U')
LEFT JOIN sys.schemas os ON os.schema_id=o.schema_id
LEFT JOIN sys.security_predicates p ON p.target_object_id=o.object_id AND p.predicate_type=0
LEFT JOIN sys.security_policies s ON s.object_id=p.object_id
ORDER BY t.ObjectName;

-- Receipt inventory only; run the exact deployed verifiers separately.
SELECT t.ReceiptPurpose, t.ObjectName,t.ReceiptName,
       CASE WHEN OBJECT_ID(t.ObjectName) IS NULL THEN 'OBJECT_MISSING'
            WHEN ep.name IS NULL THEN 'RECEIPT_MISSING' ELSE 'PRESENT' END AS ReceiptStatus,
       CASE WHEN DATALENGTH(TRY_CONVERT(varbinary(32),ep.value))=32
            THEN CONVERT(varchar(66),TRY_CONVERT(varbinary(32),ep.value),1) END AS ReceiptDigest
FROM (VALUES
     ('CASE_V2_GRAPH',N'dbo.AiCaseDataInvocation',N'Shale.AiCaseDataV2'),
     ('CASE_V2_SOURCE',N'dbo.AiCaseDataInvocation',N'Shale.AiCaseDataV2.Source'),
     ('DISCONNECT_V2_GRAPH',N'dbo.AiPersistentCompatibilityV1',N'PersistentV1.DisconnectV2Catalog'),
     ('DISCONNECT_V2_SOURCE',N'dbo.AiPersistentCompatibilityV1',N'PersistentV1.DisconnectV2Source')
) t(ReceiptPurpose,ObjectName,ReceiptName)
LEFT JOIN sys.extended_properties ep ON ep.class=1 AND ep.minor_id=0
   AND ep.major_id=OBJECT_ID(t.ObjectName) AND ep.name=t.ReceiptName
ORDER BY t.ReceiptPurpose;

IF @ApprovedSyntheticTenantId IS NOT NULL OR @ApprovedSyntheticUserId IS NOT NULL
BEGIN
    IF ISNULL(@ApprovedSyntheticTenantId,0)<1 OR ISNULL(@ApprovedSyntheticUserId,0)<1
        THROW 50000,'BOTH_INDEPENDENTLY_APPROVED_SYNTHETIC_IDS_REQUIRED',1;
    SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.Users
                            WHERE ShaleClientId=@ApprovedSyntheticTenantId AND Id=@ApprovedSyntheticUserId)
                THEN 1 ELSE 0 END AS ApprovedPairExists;
END;
