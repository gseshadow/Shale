-- Execute as the actual intended restricted API database principal. No impersonation.
SET NOCOUNT ON;
DECLARE @permissions TABLE (subentity_name sysname, permission_name sysname);
INSERT @permissions SELECT subentity_name,permission_name
FROM sys.fn_my_permissions('dbo.DirectoryReceipts','OBJECT');
IF NOT EXISTS (SELECT 1 FROM @permissions WHERE permission_name='SELECT' AND ISNULL(subentity_name,'')='')
 OR NOT EXISTS (SELECT 1 FROM @permissions WHERE permission_name='INSERT' AND ISNULL(subentity_name,'')='')
 OR EXISTS (SELECT 1 FROM @permissions WHERE permission_name NOT IN ('SELECT','INSERT'))
 OR ISNULL(IS_ROLEMEMBER('shale_runtime_role'),0)<>1
 OR ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','ALTER ANY SECURITY POLICY'),1)<>0
 THROW 51405,'Directory runtime permission contract failed.',1;
SELECT 1 AS VerifiedRestrictedReceiptAccess;
