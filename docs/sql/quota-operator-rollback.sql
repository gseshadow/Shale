-- Run only under a separately authorized rollback on Shale as the existing dbo.
-- Keep the incident, authorization history and committed audit. Disable the
-- entry points and remove the module-only RLS marker membership and permissions.
:On Error exit
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET LOCK_TIMEOUT 5000;
:r docs/sql/quota-operator-target.sql
IF OBJECT_ID(N'quota_observer.DeploymentTarget',N'U') IS NULL
   OR OBJECT_ID(N'quota_observer.DiagnosticAudit',N'U') IS NULL
   OR NOT EXISTS(SELECT 1 FROM sys.databases WHERE database_id=DB_ID() AND delayed_durability_desc<>N'FORCED')
    THROW 50000,'QUOTA_DIAGNOSTIC_ROLLBACK_TARGET_REFUSED',1;
BEGIN TRY
    BEGIN TRANSACTION;
    IF NOT EXISTS(SELECT 1 FROM quota_observer.DeploymentTarget WITH(HOLDLOCK)
                  WHERE Id=1 AND Mode=@QuotaMode COLLATE Latin1_General_100_BIN2
                    AND LogicalServer=@QuotaActualServer COLLATE Latin1_General_100_BIN2
                    AND DatabaseName=@QuotaActualDatabase COLLATE Latin1_General_100_BIN2
                    AND EngineEdition=@QuotaActualEngine)
        THROW 50000,'QUOTA_DIAGNOSTIC_ROLLBACK_TARGET_REFUSED',1;
    DROP PROCEDURE IF EXISTS quota_observer.RunIncident195;
    DROP PROCEDURE IF EXISTS quota_observer.IssueIncident195Approval;
    DROP PROCEDURE IF EXISTS quota_observer.ReadApprovedIncident195;
    IF USER_ID(N'QuotaIncident195Signer') IS NOT NULL
    BEGIN
        IF EXISTS(SELECT 1 FROM sys.database_role_members
                  WHERE role_principal_id=DATABASE_PRINCIPAL_ID(N'ShaleAdmins')
                    AND member_principal_id=USER_ID(N'QuotaIncident195Signer'))
            ALTER ROLE ShaleAdmins DROP MEMBER QuotaIncident195Signer;
        DROP USER QuotaIncident195Signer;
    END;
    IF CERT_ID(N'QuotaIncident195Certificate') IS NOT NULL DROP CERTIFICATE QuotaIncident195Certificate;
    IF USER_ID(N'QuotaIncident195EntrySigner') IS NOT NULL DROP USER QuotaIncident195EntrySigner;
    IF CERT_ID(N'QuotaIncident195EntryCertificate') IS NOT NULL DROP CERTIFICATE QuotaIncident195EntryCertificate;
    COMMIT TRANSACTION WITH (DELAYED_DURABILITY=OFF);
END TRY
BEGIN CATCH
    IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
SELECT CASE WHEN OBJECT_ID(N'quota_observer.RunIncident195',N'P') IS NULL
                 AND OBJECT_ID(N'quota_observer.IssueIncident195Approval',N'P') IS NULL
                 AND OBJECT_ID(N'quota_observer.ReadApprovedIncident195',N'P') IS NULL
                 AND USER_ID(N'QuotaIncident195Signer') IS NULL
                 AND CERT_ID(N'QuotaIncident195Certificate') IS NULL
                 AND USER_ID(N'QuotaIncident195EntrySigner') IS NULL
                 AND CERT_ID(N'QuotaIncident195EntryCertificate') IS NULL
            THEN 'DISABLED_HISTORY_RETAINED' ELSE 'INCOMPLETE' END AS QuotaDiagnosticState;
