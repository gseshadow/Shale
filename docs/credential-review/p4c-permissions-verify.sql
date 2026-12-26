-- Read only. Run with all-tenant review access for a complete count.
SET NOCOUNT ON;
SELECT CASE WHEN USER_NAME()='dbo' OR IS_MEMBER('ShaleAdmins')=1
            THEN 'ALL_TENANT_DATA' ELSE 'VISIBLE_ROWS_ONLY' END AS ReviewScope;
SELECT COUNT_BIG(*) AS ActiveEmployeesWithoutOverviewEdit
FROM dbo.Users u
WHERE ISNULL(u.is_deleted,0)=0 AND ISNULL(u.IsRemoved,0)=0 AND ISNULL(u.is_admin,0)=0
 AND NOT EXISTS (
   SELECT 1 FROM dbo.FirmWideRoleDefinitions d
   JOIN dbo.FirmRolePermissions p ON p.ShaleClientId=d.ShaleClientId AND p.RoleId=d.Id
      AND p.PermissionKey='CASE_OVERVIEW_EDIT' AND p.Enabled=1
   WHERE d.ShaleClientId=u.ShaleClientId AND d.IsActive=1 AND d.IsDeleted=0
     AND ((d.SystemKey='ATTORNEY' AND u.is_attorney=1)
       OR (d.SystemKey NOT IN ('ADMIN','ATTORNEY') AND EXISTS(
           SELECT 1 FROM dbo.UserFirmWideRoleAssignments a WHERE a.ShaleClientId=u.ShaleClientId
             AND a.UserId=u.Id AND a.FirmWideRoleDefinitionId=d.Id AND a.IsDeleted=0)))
 );
SELECT COUNT_BIG(*) AS ActiveEmployeesWithoutQualifyingRole
FROM dbo.Users u
WHERE ISNULL(u.is_deleted,0)=0 AND ISNULL(u.IsRemoved,0)=0 AND ISNULL(u.is_admin,0)=0
 AND NOT EXISTS (
   SELECT 1 FROM dbo.FirmWideRoleDefinitions d
   WHERE d.ShaleClientId=u.ShaleClientId AND d.IsActive=1 AND d.IsDeleted=0
     AND ((d.SystemKey='ATTORNEY' AND u.is_attorney=1)
       OR (d.SystemKey NOT IN ('ADMIN','ATTORNEY') AND EXISTS(
           SELECT 1 FROM dbo.UserFirmWideRoleAssignments a WHERE a.ShaleClientId=u.ShaleClientId
             AND a.UserId=u.Id AND a.FirmWideRoleDefinitionId=d.Id AND a.IsDeleted=0)))
 );
SELECT Enabled,COUNT_BIG(*) AS ConfiguredRoles FROM dbo.FirmRolePermissions
WHERE PermissionKey='CASE_OVERVIEW_EDIT' GROUP BY Enabled;
SELECT p.predicate_type_desc,p.operation_desc,p.predicate_definition,s.is_enabled
FROM sys.security_predicates p JOIN sys.security_policies s ON s.object_id=p.object_id
WHERE p.target_object_id=OBJECT_ID(N'dbo.FirmRolePermissions');
SELECT HAS_PERMS_BY_NAME('dbo.FirmRolePermissions','OBJECT','SELECT') CanRead,
       HAS_PERMS_BY_NAME('dbo.FirmRolePermissions','OBJECT','INSERT') CanInsert,
       HAS_PERMS_BY_NAME('dbo.FirmRolePermissions','OBJECT','UPDATE','Enabled','COLUMN') CanToggle;
