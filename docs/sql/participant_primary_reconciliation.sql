-- Review only. Run per tenant while participant writers are quiesced.
-- Defaults to rollback. Retain operator output with the migration record.
SET NOCOUNT ON;
SET XACT_ABORT ON;
DECLARE @apply bit=0, @tenant int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId'));
IF @tenant IS NULL OR @tenant<1 THROW 51100,'Tenant session required.',1;
BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @required table(MembershipId bigint,CaseId bigint,SemanticKey nvarchar(100),
                         DefinitionId int,OwnerKey int,Active bit);
 IF EXISTS (
   SELECT 1 FROM dbo.ActiveCaseUsers WITH(UPDLOCK,HOLDLOCK)
   WHERE ShaleClientId=@tenant GROUP BY CaseId,UserId HAVING COUNT_BIG(*)>1
 ) OR EXISTS (
   SELECT 1 FROM dbo.ActiveCaseUsers WHERE ShaleClientId=@tenant AND IsPrimary=1 AND RoleId IN (4,11)
   GROUP BY CaseId,RoleId HAVING COUNT_BIG(*)>1
 ) THROW 51101,'Review duplicate memberships or responsibilities before reconciliation.',1;

 INSERT @required
 SELECT m.Id,m.CaseId,k.SemanticKey,d.Id,ISNULL(d.ShaleClientId,0),d.IsActive
 FROM dbo.ActiveCaseUsers m
 JOIN dbo.Cases c ON c.Id=m.CaseId AND c.ShaleClientId=m.ShaleClientId
 JOIN (VALUES(4,N'attorney'),(4,N'responsible_attorney'),(11,N'legal_assistant')) k(RoleId,SemanticKey)
   ON k.RoleId=m.RoleId
 OUTER APPLY (
    SELECT TOP(1) r.Id,r.ShaleClientId,r.IsActive FROM dbo.CaseTeamRoleDefinitions r
    WHERE r.SystemKey=k.SemanticKey AND r.IsDeleted=0 AND (r.ShaleClientId=@tenant OR r.ShaleClientId IS NULL)
    ORDER BY r.ShaleClientId DESC,r.Id
 ) d
 WHERE m.ShaleClientId=@tenant AND m.IsPrimary=1 AND ISNULL(c.IsDeleted,0)=0
 AND NOT EXISTS (
    SELECT 1 FROM dbo.CaseTeamMemberRoles a WITH(UPDLOCK,HOLDLOCK)
    JOIN dbo.CaseTeamRoleDefinitions r ON r.Id=a.CaseTeamRoleDefinitionId
    WHERE a.ShaleClientId=@tenant AND a.CaseId=m.CaseId AND a.CaseUserId=m.Id
      AND a.IsDeleted=0 AND r.SystemKey=k.SemanticKey
 );
 IF EXISTS(SELECT 1 FROM @required WHERE DefinitionId IS NULL OR ISNULL(Active,0)=0)
    THROW 51102,'A required definition is missing or disabled.',1;

 SELECT SemanticKey,COUNT_BIG(*) AS PlannedAssignmentCount FROM @required GROUP BY SemanticKey;
 INSERT dbo.CaseTeamMemberRoles(ShaleClientId,CaseId,CaseUserId,CaseTeamRoleDefinitionId,RoleDefinitionTenantKey)
 SELECT @tenant,CaseId,MembershipId,DefinitionId,OwnerKey FROM @required;
 IF EXISTS (
    SELECT 1 FROM @required q WHERE NOT EXISTS (
       SELECT 1 FROM dbo.CaseTeamMemberRoles a WHERE a.ShaleClientId=@tenant AND a.CaseId=q.CaseId
       AND a.CaseUserId=q.MembershipId AND a.CaseTeamRoleDefinitionId=q.DefinitionId AND a.IsDeleted=0
    )
 ) THROW 51103,'Postcondition failed.',1;
 IF @apply=1 COMMIT TRANSACTION;
 ELSE ROLLBACK TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
