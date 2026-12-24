-- Private read-only lookup. Use only in the verified, encrypted Shale session.
SET NOCOUNT ON;
SET LOCK_TIMEOUT 5000;
IF ISNULL(CONVERT(int,SERVERPROPERTY('EngineEdition')),0)<>5
 OR ISNULL(LOWER(CONVERT(nvarchar(128),SERVERPROPERTY('ServerName'))),'') NOT IN ('shale','shale.database.windows.net')
 OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL OR DB_NAME()<>N'Shale' OR USER_NAME()<>N'dbo' OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL
 THROW 51995,'Verify database, owner and inventory context.',1;
SELECT r.Id,r.Name,r.Description,r.SystemKey,r.IsActive,r.ShaleClientId,
 (SELECT COUNT_BIG(*) FROM dbo.CaseParties p WHERE p.PartyRoleId=r.Id) AS ReferenceCount
FROM dbo.PartyRoles r WHERE r.Id BETWEEN 4 AND 11 ORDER BY r.Id;
