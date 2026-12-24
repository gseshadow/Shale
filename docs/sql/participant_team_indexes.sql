SET XACT_ABORT ON;
BEGIN TRANSACTION;
IF SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR ISNULL(IS_MEMBER('db_owner'),0)<>1
 OR NOT EXISTS(SELECT 1 FROM dbo.ParticipantRelease WHERE Revision=2 AND Phase='CONVERTING')
 OR EXISTS(SELECT 1 FROM dbo.CaseUsers m WHERE NOT EXISTS(SELECT 1 FROM dbo.ParticipantMigrationMap t
 WHERE t.ShaleClientId=m.ShaleClientId AND t.Kind='Team' AND t.OriginalId=m.Id))
 THROW 51904,'Complete all tenant membership conversions first.',1;
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID('dbo.CaseUsers') AND name='UX_CaseUsers_CurrentParticipant')
 CREATE UNIQUE INDEX UX_CaseUsers_CurrentParticipant ON dbo.CaseUsers(ShaleClientId,CaseId,UserId)
 WHERE TeamRemovedAt IS NULL AND TeamMergedIntoId IS NULL;
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID('dbo.CaseUsers') AND name='UX_CaseUsers_Attorney')
 CREATE UNIQUE INDEX UX_CaseUsers_Attorney ON dbo.CaseUsers(ShaleClientId,CaseId)
 WHERE TeamRemovedAt IS NULL AND TeamMergedIntoId IS NULL AND HoldsAttorney=1;
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID('dbo.CaseUsers') AND name='UX_CaseUsers_Assistant')
 CREATE UNIQUE INDEX UX_CaseUsers_Assistant ON dbo.CaseUsers(ShaleClientId,CaseId)
 WHERE TeamRemovedAt IS NULL AND TeamMergedIntoId IS NULL AND HoldsAssistant=1;
COMMIT;
