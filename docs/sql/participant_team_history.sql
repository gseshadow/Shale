-- Requires the strict CaseUsers RLS and row-version migration. Review before any writer upgrade.
SET XACT_ABORT ON;
BEGIN TRY
 BEGIN TRANSACTION;
 IF NOT EXISTS(SELECT 1 FROM sys.security_predicates p JOIN sys.security_policies s ON s.object_id=p.object_id
     WHERE p.target_object_id=OBJECT_ID('dbo.CaseUsers') AND p.predicate_type_desc='FILTER'
       AND p.predicate_definition LIKE '%fn_FilterByTenant%' AND s.is_enabled=1)
   THROW 51700,'CaseUsers tenant filter required.',1;
 IF COL_LENGTH('dbo.CaseUsers','TeamRemovedAt') IS NULL
  ALTER TABLE dbo.CaseUsers ADD TeamRemovedAt datetime2(7) NULL,TeamRemovedByUserId int NULL REFERENCES dbo.Users(id);
 IF COL_LENGTH('dbo.CaseUsers','TeamMergedIntoId') IS NULL
  ALTER TABLE dbo.CaseUsers ADD TeamMergedIntoId int NULL,HoldsAttorney bit NOT NULL DEFAULT(0),HoldsAssistant bit NOT NULL DEFAULT(0);
 IF OBJECT_ID('dbo.CK_CaseUsers_Removal','C') IS NULL
  EXEC(N'ALTER TABLE dbo.CaseUsers WITH CHECK ADD CONSTRAINT CK_CaseUsers_Removal CHECK(
   (TeamRemovedAt IS NULL AND TeamRemovedByUserId IS NULL AND TeamMergedIntoId IS NULL) OR
   (HoldsAttorney=0 AND HoldsAssistant=0 AND
    ((TeamRemovedAt IS NOT NULL AND TeamRemovedByUserId IS NOT NULL AND TeamMergedIntoId IS NULL)
     OR (TeamMergedIntoId IS NOT NULL AND TeamRemovedAt IS NULL AND TeamRemovedByUserId IS NULL))))');
 EXEC(N'CREATE OR ALTER VIEW dbo.ActiveCaseUsers AS
   SELECT Id,ShaleClientId,CaseId,UserId,RoleId,HoldsAttorney,HoldsAssistant,Notes,CreatedAt,UpdatedAt,RowVer
   FROM dbo.CaseUsers WHERE TeamRemovedAt IS NULL AND TeamMergedIntoId IS NULL;');
 EXEC(N'CREATE OR ALTER VIEW dbo.CasePrimaryResponsibilities AS
   SELECT m.Id,m.ShaleClientId,m.CaseId,m.UserId,k.RoleId,CONVERT(bit,1) IsPrimary,m.Notes,m.CreatedAt,m.UpdatedAt,m.RowVer
   FROM dbo.ActiveCaseUsers m CROSS APPLY(VALUES(4,m.HoldsAttorney),(11,m.HoldsAssistant)) k(RoleId,Held) WHERE k.Held=1;');
 EXEC(N'CREATE OR ALTER VIEW dbo.CaseTeamRoleRows AS
   SELECT m.Id,m.ShaleClientId,m.CaseId,m.UserId,r.RoleId,r.IsPrimary,m.Notes,m.CreatedAt,m.UpdatedAt,m.RowVer
   FROM dbo.ActiveCaseUsers m OUTER APPLY(
    SELECT p.RoleId,p.IsPrimary FROM dbo.CasePrimaryResponsibilities p WHERE p.Id=m.Id
    UNION SELECT d.LegacyRoleId,CONVERT(bit,0) FROM dbo.CaseTeamMemberRoles a JOIN dbo.CaseTeamRoleDefinitions d ON d.Id=a.CaseTeamRoleDefinitionId
    WHERE a.CaseUserId=m.Id AND a.IsDeleted=0 AND d.LegacyRoleId IS NOT NULL AND d.LegacyRoleId<>4 AND (d.LegacyRoleId<>11 OR m.HoldsAssistant=0)
   ) r;');
 COMMIT TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
