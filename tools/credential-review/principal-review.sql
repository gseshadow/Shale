-- Read-only batch. Bind @principal as sysname. Use one fresh non-pooled connection per user.
-- No dynamic SQL, passwords, statements, user names, remote addresses or environment reads.
SET NOCOUNT ON;
IF DATABASE_PRINCIPAL_ID(@principal) IS NULL
    THROW 51000, 'Unmapped principal', 1;
DECLARE @sid varbinary(85) = (SELECT sid FROM sys.database_principals WHERE name=@principal);
IF @sid IS NULL THROW 51000, 'Missing SID', 1;
SELECT COUNT_BIG(*) AS ActiveSessions,
       COUNT_BIG(DISTINCT program_name) AS ClientProgramGroups,
       COUNT_BIG(DISTINCT host_name) AS ClientHostGroups,
       COALESCE(SUM(CONVERT(bigint,open_transaction_count)),0) AS OpenTransactions
FROM sys.dm_exec_sessions WHERE is_user_process=1 AND security_id=@sid;

SELECT COUNT_BIG(*) AS DirectGrantsOrDenials
FROM sys.database_permissions WHERE grantee_principal_id=DATABASE_PRINCIPAL_ID(@principal);

EXECUTE AS USER = @principal;
BEGIN TRY
    SELECT IS_MEMBER('db_owner') AS OwnerRole, IS_MEMBER('ShaleAdmins') AS BypassRole,
           HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','CONTROL') AS DatabaseControl,
           HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','ALTER ANY SECURITY POLICY') AS PolicyAlter,
           HAS_PERMS_BY_NAME('dbo.LookupAuthenticationCredentialV1','OBJECT','EXECUTE') AS AuthLookup,
           HAS_PERMS_BY_NAME('dbo.ParticipantRelease','OBJECT','SELECT') AS ReadCheckpoint,
           HAS_PERMS_BY_NAME('dbo.ParticipantRelease','OBJECT','UPDATE') AS WriteCheckpoint;
    SELECT permission_name AS DatabasePermission
    FROM sys.fn_my_permissions(NULL,'DATABASE') ORDER BY permission_name;
    SELECT p.permission_name AS ObjectPermission, COUNT_BIG(*) AS VisibleObjectCount
    FROM sys.objects AS o
    CROSS APPLY sys.fn_my_permissions(QUOTENAME(OBJECT_SCHEMA_NAME(o.object_id))+'.'+QUOTENAME(o.name),'OBJECT') AS p
    WHERE o.is_ms_shipped=0 AND o.type IN ('U','V','P','FN','IF','TF')
      AND p.subentity_name=''
    GROUP BY p.permission_name ORDER BY p.permission_name;
    SELECT v.ObjectLabel,
           HAS_PERMS_BY_NAME(v.ObjectLabel,'OBJECT','SELECT') AS CanRead,
           HAS_PERMS_BY_NAME(v.ObjectLabel,'OBJECT','INSERT') AS CanInsert,
           HAS_PERMS_BY_NAME(v.ObjectLabel,'OBJECT','UPDATE') AS CanUpdate,
           HAS_PERMS_BY_NAME(v.ObjectLabel,'OBJECT','DELETE') AS CanDelete
    FROM (VALUES ('dbo.Users'),('dbo.Cases'),('dbo.CaseParties'),('dbo.Contacts'),
         ('dbo.Organizations'),('dbo.PartyRoles'),('dbo.PartySides'),('dbo.ParticipantMigrationMap'),
         ('dbo.ParticipantOriginals'),('dbo.ParticipantExceptions')) AS v(ObjectLabel);
    REVERT;
END TRY
BEGIN CATCH
    REVERT;
    THROW;
END CATCH;
