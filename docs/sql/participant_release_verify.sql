-- Read-only verification after all four expansion scripts. GO-aware client required.
-- First run under the complete-visibility migration principal. Repeat the permissions
-- portion under the actual runtime identity. An error is never a passing check.
SELECT DB_NAME() AS TargetDatabase,TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')) AS ContextTenant,
       USER_NAME() AS DatabasePrincipal;
SELECT n.ObjectName,n.ExpectedType,OBJECT_ID('dbo.'+n.ObjectName,n.ExpectedType) AS ObjectId
FROM (VALUES('CasePrimaryResponsibilities','V'),('CaseTeamRoleRows','V'),('ActiveCaseUsers','V'),('ActiveCaseParties','V'),('EffectiveCasePartyRoles','V'),
 ('CasePartyAssignments','U'),('CasePartyHistory','U')) n(ObjectName,ExpectedType);
SELECT o.name AS TableName,c.name AS ColumnName,TYPE_NAME(c.system_type_id) AS TypeName,
       c.max_length,c.scale,c.is_nullable,c.is_computed,dc.definition AS DefaultDefinition
FROM sys.objects o JOIN sys.columns c ON o.object_id=c.object_id
LEFT JOIN sys.default_constraints dc ON c.default_object_id=dc.object_id
WHERE o.schema_id=SCHEMA_ID('dbo') AND
 (o.name IN ('CasePartyAssignments','CasePartyHistory') OR
 (o.name IN ('PartyRoles','PartySides','CaseParties','CaseUsers') AND
 (c.name LIKE 'Participant%' OR c.name IN ('HoldsAttorney','HoldsAssistant','TeamMergedIntoId','MergedIntoPartyId','TeamRemovedAt','TeamRemovedByUserId','DefaultSideId','DefaultSideScope',
 'RemovedAtUtc','RemovedByUserId','ParticipationVersion','AllowsContact','AllowsOrganization','SuggestedSideKey','PartyRoleId'))))
ORDER BY o.name,c.column_id;
SELECT v.idx AS MissingOrDisabledUniqueIndex FROM (VALUES
 ('CaseUsers','UX_CaseUsers_CurrentParticipant'),('CaseParties','UX_Participation_Identity'),
 ('CaseParties','UX_Participation_Contact'),('CaseParties','UX_Participation_Organization'),
 ('PartyRoles','UX_PartyRoles_Scope'),('PartySides','UX_PartySides_Scope'),
 ('CasePartyAssignments','UX_PartyAssignment_Active')) v(tbl,idx)
WHERE NOT EXISTS(SELECT 1 FROM sys.indexes i WHERE i.object_id=OBJECT_ID('dbo.'+v.tbl)
 AND i.name=v.idx AND i.is_unique=1 AND i.is_disabled=0);
SELECT v.fk AS MissingForeignKey FROM (VALUES
 ('CaseParties','FK_Participation_Case'),('CaseParties','FK_Participation_Default'),
 ('CasePartyAssignments','FK_PartyAssignment_Parent'),('CasePartyAssignments','FK_PartyAssignment_Role'),
 ('CasePartyAssignments','FK_PartyAssignment_Override')) v(tbl,fk)
WHERE NOT EXISTS(SELECT 1 FROM sys.foreign_keys f WHERE f.parent_object_id=OBJECT_ID('dbo.'+v.tbl)
 AND f.name=v.fk);
SELECT name AS UntrustedOrDisabled FROM sys.foreign_keys WHERE is_not_trusted=1 OR is_disabled=1
UNION ALL SELECT name FROM sys.check_constraints WHERE is_not_trusted=1 OR is_disabled=1;
SELECT v.tbl,v.operation AS MissingPredicate FROM
 (VALUES('CasePartyAssignments'),('CasePartyHistory')) t(tbl)
 CROSS JOIN (VALUES('FILTER'),('AFTER INSERT'),('AFTER UPDATE')) k(operation)
 CROSS APPLY (VALUES(t.tbl,k.operation)) v(tbl,operation)
WHERE NOT EXISTS(SELECT 1 FROM sys.security_predicates p JOIN sys.security_policies s ON p.object_id=s.object_id
 WHERE p.target_object_id=OBJECT_ID('dbo.'+v.tbl) AND s.is_enabled=1 AND s.name='TenantFilter'
 AND p.predicate_definition LIKE '%fn_FilterByTenant%'
 AND CASE WHEN p.predicate_type_desc='FILTER' THEN 'FILTER' ELSE p.operation_desc END=v.operation);
SELECT e.EntityType AS MissingAuditType FROM (VALUES('CASE_PARTY'),('CASE_PARTY_ASSIGNMENT'),
 ('CASE_PARTY_ROLE'),('CASE_AFFILIATION')) e(EntityType)
WHERE NOT EXISTS(SELECT 1 FROM sys.check_constraints c WHERE c.parent_object_id=OBJECT_ID('dbo.EntityActionAuditLog')
 AND c.name='CK_EntityActionAuditLog_EntityType' AND CHARINDEX(QUOTENAME(e.EntityType,''''),c.definition)>0);
GO
SELECT Revision, Phase, VerifiedAt,
 HAS_PERMS_BY_NAME('dbo.ParticipantRelease','OBJECT','UPDATE') AS CanChangeRelease
FROM dbo.ParticipantRelease WHERE SingletonId=1;
-- Force the projections to compile. Assess these grantee checks as the runtime user.
SELECT TOP(0) Id,UserId,RowVer FROM dbo.ActiveCaseUsers;
SELECT TOP(0) Id,ParticipantTenant,ParticipationVersion FROM dbo.ActiveCaseParties;
SELECT TOP(0) Id,PartyRoleId,Side FROM dbo.EffectiveCasePartyRoles;
SELECT v.obj,v.privilege,HAS_PERMS_BY_NAME('dbo.'+v.obj,'OBJECT',v.privilege) AS EffectivePermission
FROM (VALUES('CasePrimaryResponsibilities','SELECT'),('CaseTeamRoleRows','SELECT'),('ActiveCaseUsers','SELECT'),('ActiveCaseParties','SELECT'),('EffectiveCasePartyRoles','SELECT'),
 ('CasePartyAssignments','SELECT'),('CasePartyAssignments','INSERT'),('CasePartyAssignments','UPDATE'),
 ('CasePartyHistory','INSERT'),('CaseUsers','UPDATE'),('CaseUsers','INSERT'),('CaseUsers','SELECT'),
 ('CaseTeamMemberRoles','SELECT'),('CaseTeamMemberRoles','INSERT'),('CaseTeamMemberRoles','UPDATE'),
 ('CaseParties','SELECT'),('CaseParties','INSERT'),('CaseParties','UPDATE'),
 ('PartyRoles','SELECT'),('PartyRoles','UPDATE'),('PartyRoles','INSERT'),
 ('PartySides','SELECT'),('PartySides','UPDATE'),('PartySides','INSERT'),
 ('Cases','SELECT'),('Cases','UPDATE'),('CaseTimelineEvents','INSERT'),('EntityActionAuditLog','INSERT')) v(obj,privilege);
GO
-- Complete-visibility verification. Compare with the signed original baseline and exception register.
SELECT c.ShaleClientId,ISNULL(c.IsDeleted,0) AS CaseDeleted,COUNT_BIG(*) AS Parents,
 COUNT_BIG(p.ParticipantTenant) AS Managed,COUNT_BIG(*)-COUNT_BIG(p.ParticipantTenant) AS Unmanaged,
 COUNT_BIG(p.RemovedAtUtc) AS Removed,SUM(CONVERT(bigint,p.IsPrimary)) AS LegacyFlags
FROM dbo.CaseParties p JOIN dbo.Cases c ON c.Id=p.CaseId GROUP BY c.ShaleClientId,ISNULL(c.IsDeleted,0);
SELECT c.ShaleClientId,p.CaseId,p.Id AS UnmanagedActiveParent FROM dbo.ActiveCaseParties p
JOIN dbo.Cases c ON c.Id=p.CaseId WHERE ISNULL(c.IsDeleted,0)=0 AND p.ParticipantTenant IS NULL;
SELECT p.Id AS InvalidConvertedParent FROM dbo.CaseParties p JOIN dbo.Cases c ON c.Id=p.CaseId
WHERE p.ParticipantTenant IS NOT NULL AND (p.ParticipantTenant<>c.ShaleClientId OR p.DefaultSideId IS NULL
 OR p.ParticipationVersion<1 OR (p.ParticipationVersion=1 AND p.PartyRoleId IS NOT NULL AND NOT EXISTS
  (SELECT 1 FROM dbo.CasePartyAssignments a WHERE a.CasePartyId=p.Id AND a.ShaleClientId=p.ParticipantTenant
   AND a.CaseId=p.CaseId AND a.PartyRoleId=p.PartyRoleId AND a.RemovedAtUtc IS NULL)));
SELECT a.Id AS InvalidChild FROM dbo.CasePartyAssignments a LEFT JOIN dbo.CaseParties p ON p.Id=a.CasePartyId
 AND p.ParticipantTenant=a.ShaleClientId AND p.CaseId=a.CaseId WHERE p.Id IS NULL;
SELECT m.ShaleClientId,m.CaseId,m.Id AS MembershipId,k.SystemKey AS MissingRequiredRole
FROM dbo.CasePrimaryResponsibilities m JOIN dbo.Cases c ON c.Id=m.CaseId AND c.ShaleClientId=m.ShaleClientId
JOIN (VALUES(4,'attorney'),(4,'responsible_attorney'),(11,'legal_assistant')) k(RoleId,SystemKey) ON m.RoleId=k.RoleId
WHERE m.IsPrimary=1 AND ISNULL(c.IsDeleted,0)=0 AND NOT EXISTS
 (SELECT 1 FROM dbo.CaseTeamMemberRoles a JOIN dbo.CaseTeamRoleDefinitions d ON d.Id=a.CaseTeamRoleDefinitionId
 WHERE a.CaseUserId=m.Id AND a.CaseId=m.CaseId AND a.ShaleClientId=m.ShaleClientId
 AND a.IsDeleted=0 AND d.IsDeleted=0 AND d.IsActive=1 AND d.SystemKey=k.SystemKey);
SELECT N'roles' AS Catalog,COUNT_BIG(*) AS GlobalDefinitions FROM dbo.PartyRoles WHERE ShaleClientId IS NULL
UNION ALL SELECT N'affiliations',COUNT_BIG(*) FROM dbo.PartySides WHERE ShaleClientId IS NULL;

-- Before opening traffic, under the all-tenant migration principal only
SELECT ShaleClientId,Kind,Disposition,COUNT_BIG(*) Records FROM dbo.ParticipantMigrationMap GROUP BY ShaleClientId,Kind,Disposition;
SELECT ShaleClientId,Kind,Reason,COUNT_BIG(*) Exceptions FROM dbo.ParticipantExceptions GROUP BY ShaleClientId,Kind,Reason;
