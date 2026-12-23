-- Isolated synthetic positive fixture only. Never point this at business data.
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME()<>N'ShaleDev_Participants_Replay2037' OR ISNULL(CONVERT(int,SERVERPROPERTY('EngineEdition')),0)<>4
 THROW 51990,'SQL Express replay only.',1;
IF NOT EXISTS(SELECT 1 FROM dbo.ParticipantRelease WHERE Revision=2 AND Phase='VERIFIED')
 OR (SELECT COUNT(*) FROM dbo.Cases)<>1822
 OR (SELECT COUNT(*) FROM dbo.CaseUsers)<>2132
 OR (SELECT COUNT(*) FROM dbo.ActiveCaseUsers)<>2077
 OR (SELECT COUNT(*) FROM dbo.ActiveCaseUsers WHERE HoldsAttorney=1 AND HoldsAssistant=1)<>55
 OR (SELECT COUNT(*) FROM dbo.CaseParties)<>3555
 OR (SELECT COUNT(*) FROM dbo.CasePartyAssignments)<>3320
 OR (SELECT COUNT(*) FROM dbo.CasePartyAssignments WHERE OverrideSideId IS NOT NULL)<>780
 OR (SELECT COUNT(*) FROM dbo.ParticipantMigrationMap WHERE Kind='Party' AND Disposition='Historical')<>235
 OR (SELECT COUNT(*) FROM dbo.ParticipantMigrationMap WHERE Kind='Link' AND Disposition='Moved')<>55
 OR (SELECT COUNT(*) FROM dbo.ParticipantMigrationMap WHERE Kind='Link' AND Disposition='Inherited')<>1800
 OR (SELECT COUNT(*) FROM dbo.EntityActionAuditLog WHERE Source='ParticipantV2')<>10633
 THROW 51992,'Synthetic replay counts differ.',1;
IF EXISTS(SELECT 1 FROM dbo.ParticipantExceptions) THROW 51993,'Unresolved source or audit difference.',1;
SELECT 'Synthetic reconciliation passed' Result;
