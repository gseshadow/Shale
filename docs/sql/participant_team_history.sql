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
 IF OBJECT_ID('dbo.CK_CaseUsers_Removal','C') IS NULL
  EXEC(N'ALTER TABLE dbo.CaseUsers WITH CHECK ADD CONSTRAINT CK_CaseUsers_Removal CHECK(
   (TeamRemovedAt IS NULL AND TeamRemovedByUserId IS NULL) OR
   (TeamRemovedAt IS NOT NULL AND TeamRemovedByUserId IS NOT NULL AND ISNULL(IsPrimary,0)=0))');
 IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID('dbo.CaseUsers') AND name='UX_CaseUsers_CurrentParticipant')
  EXEC(N'CREATE UNIQUE INDEX UX_CaseUsers_CurrentParticipant ON dbo.CaseUsers(ShaleClientId,CaseId,UserId) WHERE TeamRemovedAt IS NULL');
 EXEC(N'CREATE OR ALTER VIEW dbo.ActiveCaseUsers AS
   SELECT Id,ShaleClientId,CaseId,UserId,RoleId,IsPrimary,Notes,CreatedAt,UpdatedAt,RowVer
   FROM dbo.CaseUsers WHERE TeamRemovedAt IS NULL;');
 COMMIT TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
