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
 IF EXISTS(SELECT 1 FROM sys.foreign_keys WHERE referenced_object_id=OBJECT_ID('dbo.CaseUsers')
 AND parent_object_id<>OBJECT_ID('dbo.CaseTeamMemberRoles'))
 THROW 51901,'Review additional membership dependencies.',1;
 IF EXISTS(SELECT 1 FROM dbo.CaseUsers WHERE ShaleClientId=@tenant GROUP BY CaseId,UserId
 HAVING COUNT(*)>1 AND (COUNT(*)<>2 OR COUNT(DISTINCT CASE WHEN IsPrimary=1 AND RoleId IN(4,11) THEN RoleId END)<>2))
 OR EXISTS(SELECT 1 FROM dbo.CaseUsers WHERE ShaleClientId=@tenant AND IsPrimary=1 AND RoleId IN(4,11)
 GROUP BY CaseId,RoleId HAVING COUNT(*)>1)
 THROW 51902,'Unexpected membership or responsibility conflict.',1;
 IF NOT EXISTS(SELECT 1 FROM dbo.ParticipantMigrationMap WHERE ShaleClientId=@tenant AND Kind='Team')
 BEGIN
  INSERT dbo.ParticipantMigrationMap
  SELECT o.*,MIN(o.OriginalId) OVER(PARTITION BY o.CaseId,o.OriginalParent),NULL,'Retained'
  FROM dbo.ParticipantOriginals o WHERE o.ShaleClientId=@tenant AND Kind='Team';
  UPDATE dbo.ParticipantMigrationMap SET Disposition='Merged'
  WHERE ShaleClientId=@tenant AND Kind='Team' AND OriginalId<>CanonicalId;
  INSERT dbo.ParticipantMigrationMap
  SELECT o.*,IIF(o.OriginalFlag=1,o.OriginalParent,t.CanonicalId),NULL,
   CASE WHEN o.OriginalFlag=1 THEN 'Historical' WHEN t.CanonicalId=o.OriginalParent THEN 'Retained' ELSE 'Moved' END
  FROM dbo.ParticipantOriginals o JOIN dbo.ParticipantMigrationMap t ON t.Kind='Team' AND t.OriginalId=o.OriginalParent
   AND t.ShaleClientId=o.ShaleClientId AND t.CaseId=o.CaseId WHERE o.ShaleClientId=@tenant AND o.Kind='Link';
  IF EXISTS(SELECT 1 FROM dbo.ParticipantMigrationMap WHERE ShaleClientId=@tenant AND Kind='Link' AND OriginalFlag=0
   GROUP BY CanonicalId,OriginalRole HAVING COUNT(*)>1) THROW 51903,'Conflicting ordinary links.',1;
  ;WITH flags AS (
   SELECT CanonicalId,MAX(IIF(OriginalRole=4 AND OriginalFlag=1,1,0)) Attorney,
    MAX(IIF(OriginalRole=11 AND OriginalFlag=1,1,0)) Assistant
   FROM dbo.ParticipantMigrationMap WHERE Kind='Team' AND ShaleClientId=@tenant GROUP BY CanonicalId)
  UPDATE m SET TeamMergedIntoId=NULLIF(t.CanonicalId,m.Id),HoldsAttorney=ISNULL(f.Attorney,0),HoldsAssistant=ISNULL(f.Assistant,0)
  FROM dbo.CaseUsers m JOIN dbo.ParticipantMigrationMap t ON t.Kind='Team' AND t.OriginalId=m.Id AND t.ShaleClientId=m.ShaleClientId
   LEFT JOIN flags f ON f.CanonicalId=m.Id WHERE m.ShaleClientId=@tenant;
  UPDATE a SET CaseUserId=t.CanonicalId FROM dbo.CaseTeamMemberRoles a JOIN dbo.ParticipantMigrationMap t
   ON t.Kind='Link' AND t.OriginalId=a.Id AND t.ShaleClientId=a.ShaleClientId WHERE a.ShaleClientId=@tenant AND t.Disposition='Moved';
  INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,OccurredAt,ParentEntityType,ParentEntityId,Source)
  SELECT @tenant,@actor,IIF(Kind='Team','CASE_TEAM_MEMBER','CASE_TEAM_MEMBER_ROLE'),OriginalId,'UPDATED',SYSUTCDATETIME(),'CASE',CaseId,'ParticipantV2'
  FROM dbo.ParticipantMigrationMap WHERE ShaleClientId=@tenant AND (Kind='Team' OR Kind='Link' AND Disposition='Moved');
 END;
 SELECT Kind,Disposition,COUNT_BIG(*) Records FROM dbo.ParticipantMigrationMap WHERE ShaleClientId=@tenant GROUP BY Kind,Disposition;
 IF @apply=1 COMMIT TRANSACTION;
 ELSE ROLLBACK TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
