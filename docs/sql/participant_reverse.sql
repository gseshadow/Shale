SET XACT_ABORT ON;
SET NOCOUNT ON;
DECLARE @apply bit=0, @tenant int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),
 @actor int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId'));
BEGIN TRY
 BEGIN TRANSACTION;
 IF ISNULL(IS_MEMBER('db_owner'),0)<>1 OR NOT EXISTS
 (SELECT 1 FROM dbo.ParticipantRelease WITH(UPDLOCK,HOLDLOCK) WHERE Revision=2 AND Phase='CONVERTING')
 OR NOT EXISTS(SELECT 1 FROM dbo.Users WHERE id=@actor AND ShaleClientId=@tenant)
 THROW 51900,'Conversion checkpoint, migration owner and tenant actor required.',1;
 -- Before traffic only. Uniqueness must be retired under the same maintenance outage.
 IF EXISTS(SELECT 1 FROM dbo.ParticipantExceptions WHERE ShaleClientId=@tenant AND Kind IN('Team','Link'))
 OR NOT EXISTS(SELECT 1 FROM dbo.ParticipantMigrationMap WHERE ShaleClientId=@tenant AND Kind='Team' AND Disposition='Retained')
 THROW 51920,'Team ledger mismatch or already reversed.',1;
 DROP INDEX IF EXISTS UX_CaseUsers_CurrentParticipant ON dbo.CaseUsers;
 DROP INDEX IF EXISTS UX_CaseUsers_Attorney ON dbo.CaseUsers;
 DROP INDEX IF EXISTS UX_CaseUsers_Assistant ON dbo.CaseUsers;
 UPDATE a SET IsDeleted=1,DeletedAt=SYSUTCDATETIME(),DeletedByUserId=@actor
 FROM dbo.CaseTeamMemberRoles a JOIN dbo.ParticipantMigrationMap t ON t.Kind='Link' AND t.OriginalId=a.Id
 WHERE t.ShaleClientId=@tenant AND t.Disposition='Inherited';
 UPDATE a SET CaseUserId=t.OriginalParent FROM dbo.CaseTeamMemberRoles a JOIN dbo.ParticipantMigrationMap t
 ON t.Kind='Link' AND t.OriginalId=a.Id WHERE t.ShaleClientId=@tenant AND t.Disposition='Moved';
 UPDATE dbo.CaseUsers SET HoldsAttorney=0,HoldsAssistant=0,TeamMergedIntoId=NULL WHERE ShaleClientId=@tenant;
 INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,OccurredAt,ParentEntityType,ParentEntityId,Source)
 SELECT @tenant,@actor,IIF(Kind='Team','CASE_TEAM_MEMBER','CASE_TEAM_MEMBER_ROLE'),OriginalId,
 IIF(Disposition='Inherited','REMOVED','UPDATED'),SYSUTCDATETIME(),'CASE',CaseId,'ParticipantV2Reverse'
 FROM dbo.ParticipantMigrationMap WHERE ShaleClientId=@tenant AND (Kind='Team' OR Kind='Link' AND Disposition IN('Moved','Inherited'));
 IF EXISTS(SELECT 1 FROM dbo.ParticipantMigrationMap t JOIN dbo.ParticipantOriginals o ON o.Kind=t.Kind AND o.OriginalId=t.OriginalId
 WHERE t.ShaleClientId=@tenant AND t.Kind IN('Team','Link') AND t.Disposition<>'Inherited'
 AND (o.OriginalParent<>t.OriginalParent OR o.Payload<>t.Payload)) THROW 51921,'Reverse check failed.',1;
 UPDATE dbo.ParticipantMigrationMap SET Disposition='Reversed' WHERE ShaleClientId=@tenant AND Kind IN('Team','Link');
 IF @apply=1 COMMIT TRANSACTION;
 ELSE ROLLBACK TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
