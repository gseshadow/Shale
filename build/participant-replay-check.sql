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
 OR (SELECT COUNT(*) FROM dbo.ActiveCaseParties WHERE ParticipantTenant IS NOT NULL)<>2540
 OR (SELECT COUNT(*) FROM dbo.ParticipantMigrationMap WHERE Kind='Party' AND Disposition='Merged')<>780
 OR (SELECT COUNT(*) FROM dbo.CasePartyAssignments)<>3318
 OR (SELECT COUNT(*) FROM dbo.CasePartyAssignments WHERE OverrideSideId IS NOT NULL)<>778
 OR (SELECT COUNT(*) FROM dbo.ParticipantMigrationMap WHERE Kind='Party' AND Disposition='Historical')<>235
 OR (SELECT COUNT(*) FROM dbo.ParticipantMigrationMap WHERE Kind='Link' AND Disposition='Moved')<>55
 OR (SELECT COUNT(*) FROM dbo.ParticipantMigrationMap WHERE Kind='Link' AND Disposition='Inherited')<>1800
 OR (SELECT COUNT(*) FROM dbo.EntityActionAuditLog WHERE Source='ParticipantV2')<>10631
 THROW 51992,'Synthetic replay counts differ.',1;
IF (SELECT COUNT(*) FROM (
 SELECT m.ShaleClientId,m.CaseId,m.CanonicalId,m.AssignmentId
 FROM dbo.ParticipantMigrationMap m JOIN dbo.PartyRoles r ON r.Id=m.OriginalRole
 WHERE m.Kind='Party' AND r.SystemKey='caller' AND m.AssignmentId IS NOT NULL
 GROUP BY m.ShaleClientId,m.CaseId,m.CanonicalId,m.AssignmentId
 HAVING COUNT(*)=2 AND SUM(CONVERT(int,m.OriginalFlag))=1 AND COUNT(m.OriginalFlag)=2
 ) pairs)<>2 THROW 51994,'Expected two consolidated Caller pairs with preserved flags.',1;
-- Count what role-sensitive consumers see, excluding deferred cases and roleless rows.
IF (SELECT COUNT_BIG(*) FROM dbo.EffectiveCasePartyRoles e JOIN dbo.Cases c ON c.Id=e.CaseId
 WHERE ISNULL(c.IsDeleted,0)=0 AND e.PartyRoleId IS NOT NULL)<>3318
 OR EXISTS(SELECT a.CasePartyId,a.PartyRoleId FROM dbo.CasePartyAssignments a
  WHERE a.RemovedAtUtc IS NULL
  EXCEPT SELECT e.Id,e.PartyRoleId FROM dbo.EffectiveCasePartyRoles e JOIN dbo.Cases c ON c.Id=e.CaseId
  WHERE ISNULL(c.IsDeleted,0)=0)
 THROW 51997,'Effective role projection differs from active assignments.',1;
IF (SELECT COUNT(*) FROM dbo.EntityActionAuditLog WHERE Source='ParticipantV2'
 AND EntityType='CASE_PARTY_ASSIGNMENT' AND Action='ADDED')<>3318
 OR (SELECT COUNT(*) FROM dbo.EntityActionAuditLog WHERE Source='ParticipantV2'
 AND EntityType='CASE_PARTY' AND Action='UPDATED')<>3320
 THROW 51998,'Source or assignment audit cardinality changed.',1;
IF (SELECT COUNT(*) FROM dbo.CaseParties p JOIN dbo.Cases c ON c.Id=p.CaseId
 LEFT JOIN dbo.Contacts x ON x.Id=p.ContactId LEFT JOIN dbo.Organizations o ON o.Id=p.OrganizationId
 WHERE ISNULL(c.IsDeleted,0)=0 AND (x.IsDeleted=1 OR o.IsDeleted=1))<>16
 THROW 51999,'Archived identity count changed.',1;

IF EXISTS(SELECT 1 FROM dbo.ParticipantExceptions) THROW 51993,'Unresolved source or audit difference.',1;
SELECT 'Synthetic reconciliation passed' Result;
