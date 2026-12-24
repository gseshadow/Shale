-- Read only. Run with an initialized tenant session. No directory names or notes.
DECLARE @tenant int = TRY_CONVERT(int, SESSION_CONTEXT(N'ShaleClientId'));
IF @tenant IS NULL OR @tenant <= 0 THROW 51000, 'Tenant context required.', 1;

WITH members AS (
 SELECT cu.Id, cu.CaseId, cu.UserId, cu.RoleId, cu.IsPrimary,
        COUNT(*) OVER(PARTITION BY cu.CaseId, cu.UserId) AS MembershipCount,
        SUM(CASE WHEN cu.IsPrimary=1 THEN 1 ELSE 0 END)
          OVER(PARTITION BY cu.CaseId, cu.RoleId) AS PrimaryCount
 FROM dbo.CaseUsers cu JOIN dbo.Cases c ON c.Id=cu.CaseId
 WHERE c.ShaleClientId=@tenant AND cu.ShaleClientId=@tenant
)
SELECT m.CaseId, m.Id AS MembershipId, m.MembershipCount, m.PrimaryCount, req.SystemKey AS MissingRole
FROM members m
OUTER APPLY (
 SELECT v.SystemKey FROM (VALUES (4,'attorney'),(11,'legal_assistant')) v(RoleId,SystemKey)
 WHERE m.RoleId=v.RoleId AND m.IsPrimary=1 AND NOT EXISTS (
   SELECT 1 FROM dbo.CaseTeamMemberRoles a
   JOIN dbo.CaseTeamRoleDefinitions d ON d.Id=a.CaseTeamRoleDefinitionId
   WHERE a.ShaleClientId=@tenant AND a.CaseId=m.CaseId AND a.CaseUserId=m.Id
     AND a.IsDeleted=0 AND d.SystemKey=v.SystemKey
     AND (d.ShaleClientId IS NULL OR d.ShaleClientId=@tenant)
 )
) req
WHERE m.MembershipCount>1 OR (m.RoleId IN (4,11) AND m.PrimaryCount>1) OR req.SystemKey IS NOT NULL;

WITH parties AS (
 SELECT p.CaseId,p.Id,p.ContactId,p.OrganizationId,p.Side,p.PartyRoleId,p.IsPrimary,
        COUNT(*) OVER(PARTITION BY p.CaseId,p.ContactId,p.OrganizationId) AS AssociationCount
 FROM dbo.CaseParties p JOIN dbo.Cases c ON c.Id=p.CaseId WHERE c.ShaleClientId=@tenant
)
SELECT CaseId,Id AS LegacyAssociationId,AssociationCount,Side,PartyRoleId,IsPrimary
FROM parties WHERE AssociationCount>1 OR Side IS NULL
 OR (ContactId IS NULL AND OrganizationId IS NULL)
 OR (ContactId IS NOT NULL AND OrganizationId IS NOT NULL);
