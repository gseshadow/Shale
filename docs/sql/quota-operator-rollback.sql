-- Run only under a separately authorized rollback on Shale as the existing dbo.
-- Keep the incident, authorization history and committed audit. Disable the
-- entry points and remove the module-only RLS marker membership and permissions.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET LOCK_TIMEOUT 5000;
IF DB_NAME()<>N'Shale' OR USER_NAME()<>N'dbo' OR @@TRANCOUNT<>0 OR (2 & @@OPTIONS)<>0
    THROW 50000,'QUOTA_DIAGNOSTIC_ROLLBACK_TARGET_REFUSED',1;
IF SCHEMA_ID(N'quota_observer') IS NULL OR OBJECT_ID(N'quota_observer.DiagnosticAudit',N'U') IS NULL
    THROW 50000,'QUOTA_DIAGNOSTIC_ROLLBACK_TARGET_REFUSED',1;
BEGIN TRY
    BEGIN TRANSACTION;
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
    COMMIT TRANSACTION;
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
            THEN 'DISABLED_HISTORY_RETAINED' ELSE 'INCOMPLETE' END AS QuotaDiagnosticState;
