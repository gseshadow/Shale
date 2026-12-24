SET NOCOUNT ON;
SET XACT_ABORT ON;
IF SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR ISNULL(IS_MEMBER('db_owner'),0)<>1
 THROW 51800,'Use an authorized migration session with full visibility and no tenant context.',1;
-- Final sign-off, after independent all-tenant count, mapping, trigger and grant checks.
-- No application traffic or other writers may be present during certification.
BEGIN TRY
 BEGIN TRANSACTION;
 IF NOT EXISTS(SELECT 1 FROM dbo.ParticipantRelease WITH(UPDLOCK,HOLDLOCK)
   WHERE Revision=2 AND Phase='CONVERTING')
  THROW 51805,'Wrong verification checkpoint.',1;
 IF EXISTS(SELECT 1 FROM (VALUES
 ('CaseUsers','UX_CaseUsers_Attorney'),('CaseUsers','UX_CaseUsers_Assistant'),('CaseUsers','UX_CaseUsers_CurrentParticipant'),('CaseParties','UX_Participation_Identity'),
 ('CaseParties','UX_Participation_Contact'),('CaseParties','UX_Participation_Organization'),
 ('PartyRoles','UX_PartyRoles_Scope'),('PartySides','UX_PartySides_Scope'),
 ('CasePartyAssignments','UX_PartyAssignment_Active')) v(tbl,idx)
WHERE NOT EXISTS(SELECT 1 FROM sys.indexes i WHERE i.object_id=OBJECT_ID('dbo.'+v.tbl)
 AND i.name=v.idx AND i.is_unique=1 AND i.is_disabled=0))
  THROW 51810,'Missing unique index.',1;
 IF EXISTS(SELECT 1 FROM (VALUES
 ('CaseParties','FK_Participation_Case'),('CaseParties','FK_Participation_Default'),
 ('CasePartyAssignments','FK_PartyAssignment_Parent'),('CasePartyAssignments','FK_PartyAssignment_Role'),
 ('CasePartyAssignments','FK_PartyAssignment_Override')) v(tbl,fk)
WHERE NOT EXISTS(SELECT 1 FROM sys.foreign_keys f WHERE f.parent_object_id=OBJECT_ID('dbo.'+v.tbl)
 AND f.name=v.fk))
  THROW 51811,'Missing foreign key.',1;
 IF EXISTS(SELECT 1 FROM
 (VALUES('CasePartyAssignments'),('CasePartyHistory')) t(tbl)
 CROSS JOIN (VALUES('FILTER'),('AFTER INSERT'),('AFTER UPDATE')) k(operation)
 CROSS APPLY (VALUES(t.tbl,k.operation)) v(tbl,operation)
WHERE NOT EXISTS(SELECT 1 FROM sys.security_predicates p JOIN sys.security_policies s ON p.object_id=s.object_id
 WHERE p.target_object_id=OBJECT_ID('dbo.'+v.tbl) AND s.is_enabled=1 AND s.name='TenantFilter'
 AND p.predicate_definition LIKE '%fn_FilterByTenant%'
 AND CASE WHEN p.predicate_type_desc='FILTER' THEN 'FILTER' ELSE p.operation_desc END=v.operation))
  THROW 51812,'Missing tenant predicate.',1;
 IF EXISTS(SELECT 1 FROM (VALUES('CASE_PARTY'),('CASE_PARTY_ASSIGNMENT'),
 ('CASE_PARTY_ROLE'),('CASE_AFFILIATION')) e(EntityType)
WHERE NOT EXISTS(SELECT 1 FROM sys.check_constraints c WHERE c.parent_object_id=OBJECT_ID('dbo.EntityActionAuditLog')
 AND c.name='CK_EntityActionAuditLog_EntityType' AND CHARINDEX(QUOTENAME(e.EntityType,''''),c.definition)>0))
  THROW 51813,'Missing audit type.',1;
 IF EXISTS(SELECT 1 FROM dbo.ActiveCaseParties p
JOIN dbo.Cases c ON c.Id=p.CaseId WHERE ISNULL(c.IsDeleted,0)=0 AND p.ParticipantTenant IS NULL)
  THROW 51814,'Unconverted active association.',1;
 IF EXISTS(SELECT 1 FROM dbo.CaseParties p JOIN dbo.Cases c ON c.Id=p.CaseId
WHERE p.ParticipantTenant IS NOT NULL AND (p.ParticipantTenant<>c.ShaleClientId OR p.DefaultSideId IS NULL
 OR p.ParticipationVersion<1 OR (p.ParticipationVersion=1 AND p.PartyRoleId IS NOT NULL AND NOT EXISTS
  (SELECT 1 FROM dbo.CasePartyAssignments a WHERE a.CasePartyId=p.Id AND a.ShaleClientId=p.ParticipantTenant
   AND a.CaseId=p.CaseId AND a.PartyRoleId=p.PartyRoleId AND a.RemovedAtUtc IS NULL))))
  THROW 51815,'Invalid conversion.',1;
 IF EXISTS(SELECT 1 FROM dbo.CasePartyAssignments a LEFT JOIN dbo.CaseParties p ON p.Id=a.CasePartyId
 AND p.ParticipantTenant=a.ShaleClientId AND p.CaseId=a.CaseId WHERE p.Id IS NULL)
  THROW 51816,'Invalid assignment.',1;
 IF EXISTS(SELECT 1 FROM dbo.CasePrimaryResponsibilities m JOIN dbo.Cases c ON c.Id=m.CaseId AND c.ShaleClientId=m.ShaleClientId
JOIN (VALUES(4,'attorney'),(4,'responsible_attorney'),(11,'legal_assistant')) k(RoleId,SystemKey) ON m.RoleId=k.RoleId
WHERE m.IsPrimary=1 AND ISNULL(c.IsDeleted,0)=0 AND NOT EXISTS
 (SELECT 1 FROM dbo.CaseTeamMemberRoles a JOIN dbo.CaseTeamRoleDefinitions d ON d.Id=a.CaseTeamRoleDefinitionId
 WHERE a.CaseUserId=m.Id AND a.CaseId=m.CaseId AND a.ShaleClientId=m.ShaleClientId
 AND a.IsDeleted=0 AND d.IsDeleted=0 AND d.IsActive=1 AND d.SystemKey=k.SystemKey))
  THROW 51817,'Missing inherited role.',1;
 IF EXISTS(SELECT 1 FROM sys.foreign_keys WHERE parent_object_id IN
   (OBJECT_ID('dbo.CaseParties'),OBJECT_ID('dbo.CasePartyAssignments')) AND (is_disabled=1 OR is_not_trusted=1))
 OR EXISTS(SELECT 1 FROM sys.check_constraints WHERE parent_object_id IN
   (OBJECT_ID('dbo.CaseParties'),OBJECT_ID('dbo.CasePartyAssignments'),OBJECT_ID('dbo.EntityActionAuditLog'))
   AND (is_disabled=1 OR is_not_trusted=1))
  THROW 51818,'Untrusted participant constraints.',1;
 IF EXISTS(SELECT 1 FROM dbo.CasePrimaryResponsibilities WHERE IsPrimary=1 AND RoleId IN (4,11)
    GROUP BY ShaleClientId,CaseId,RoleId HAVING COUNT_BIG(*)>1)
  THROW 51819,'Conflicting primary assignments.',1;
 -- New parties can be roleless. Only require an assignment for a migrated legacy role.
 IF EXISTS(SELECT 1 FROM dbo.ActiveCaseParties p WHERE p.ParticipantTenant IS NOT NULL AND p.PartyRoleId IS NOT NULL AND p.ParticipationVersion=1
   AND NOT EXISTS(SELECT 1 FROM dbo.CasePartyAssignments a WHERE a.CasePartyId=p.Id AND a.RemovedAtUtc IS NULL))
  THROW 51820,'Missing active assignment.',1;
 -- A parent filter cannot protect a direct query against an unfiltered child.
 IF EXISTS(SELECT 1 FROM (VALUES('CaseParties'),('Contacts'),('Organizations'),('PartyRoles'),('PartySides'),('ParticipantMigrationMap')) v(tbl)
 CROSS JOIN (VALUES('FILTER'),('AFTER INSERT'),('AFTER UPDATE')) k(op)
 WHERE NOT EXISTS(SELECT 1 FROM sys.security_predicates p JOIN sys.security_policies s ON s.object_id=p.object_id
 WHERE p.target_object_id=OBJECT_ID('dbo.'+v.tbl) AND s.is_enabled=1 AND s.is_schema_bound=1
 AND CASE WHEN p.predicate_type_desc='FILTER' THEN 'FILTER' ELSE p.operation_desc END=k.op))
 THROW 51931,'Missing direct tenant policy. Independently test predicate semantics and runtime grants.',1;
 IF EXISTS(SELECT 1 FROM dbo.ParticipantExceptions)
 OR EXISTS(SELECT 1 FROM dbo.CaseParties p WHERE NOT EXISTS(SELECT 1 FROM dbo.ParticipantMigrationMap t WHERE t.Kind='Party' AND t.OriginalId=p.Id))
 THROW 51930,'Review source, assignment and audit exceptions before certification.',1;
 SELECT TOP(0) Id,PartyRoleId,Side FROM dbo.EffectiveCasePartyRoles;
 UPDATE dbo.ParticipantRelease SET Phase='VERIFIED',VerifiedAt=SYSUTCDATETIME() WHERE SingletonId=1;
 COMMIT;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK;
 THROW;
END CATCH;
