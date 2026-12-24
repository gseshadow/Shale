-- Before traffic only. Reconcile each original, not just aggregate totals.
CREATE OR ALTER VIEW dbo.ParticipantExceptions AS
 SELECT COALESCE(o.ShaleClientId,t.ShaleClientId) ShaleClientId,COALESCE(o.Kind,t.Kind) Kind,
 COALESCE(o.OriginalId,t.OriginalId) OriginalId,'Missing or altered source' Reason
 FROM dbo.ParticipantOriginals o FULL JOIN dbo.ParticipantMigrationMap t
 ON t.Kind=o.Kind AND t.OriginalId=o.OriginalId AND t.ShaleClientId=o.ShaleClientId
 WHERE o.OriginalId IS NULL OR t.OriginalId IS NULL OR t.Disposition LIKE 'Review%'
 OR EXISTS(SELECT o.CaseId,o.OriginalParent,o.OriginalRole,o.OriginalFlag,o.Payload
 EXCEPT SELECT t.CaseId,IIF(t.Kind='Link',t.CanonicalId,t.OriginalParent),t.OriginalRole,t.OriginalFlag,t.Payload)
 UNION ALL
 SELECT t.ShaleClientId,t.Kind,t.OriginalId,'Membership projection'
 FROM dbo.ParticipantMigrationMap t JOIN dbo.CaseUsers m ON m.Id=t.OriginalId
 LEFT JOIN dbo.ActiveCaseUsers a ON a.Id=t.CanonicalId AND a.UserId=m.UserId AND a.CaseId=m.CaseId AND a.ShaleClientId=t.ShaleClientId
 WHERE t.Kind='Team' AND (a.Id IS NULL OR ISNULL(m.TeamMergedIntoId,m.Id)<>t.CanonicalId OR
  t.OriginalFlag=1 AND t.OriginalRole IN(4,11) AND NOT EXISTS(SELECT 1 FROM dbo.CasePrimaryResponsibilities r
   WHERE r.Id=t.CanonicalId AND r.RoleId=t.OriginalRole))
 UNION ALL
 SELECT r.ShaleClientId,'Team',r.Id,'Unexpected designation' FROM dbo.CasePrimaryResponsibilities r
 WHERE NOT EXISTS(SELECT 1 FROM dbo.ParticipantMigrationMap t WHERE t.Kind='Team' AND t.CanonicalId=r.Id AND t.OriginalRole=r.RoleId AND t.OriginalFlag=1)
 UNION ALL
 SELECT t.ShaleClientId,t.Kind,t.OriginalId,'Association or affiliation'
 FROM dbo.ParticipantMigrationMap t JOIN dbo.CaseParties p ON p.Id=t.OriginalId
 LEFT JOIN dbo.ActiveCaseParties c ON c.Id=t.CanonicalId AND c.ParticipantTenant=t.ShaleClientId AND c.CaseId=t.CaseId
 LEFT JOIN dbo.CasePartyAssignments a ON a.Id=t.AssignmentId AND a.CasePartyId=t.CanonicalId AND a.PartyRoleId=t.OriginalRole
 AND a.ShaleClientId=t.ShaleClientId AND a.RemovedAtUtc IS NULL
 LEFT JOIN dbo.PartySides s ON s.Id=COALESCE(a.OverrideSideId,c.DefaultSideId)
 WHERE t.Kind='Party' AND ((t.Disposition='Historical' AND p.RowVer<>t.OriginalVersion)
 OR (t.Disposition<>'Historical' AND (c.Id IS NULL OR a.Id IS NULL OR ISNULL(p.MergedIntoPartyId,p.Id)<>c.Id
 OR COALESCE(c.ContactId,-c.OrganizationId)<>t.OriginalParent
 OR ISNULL(s.SystemKey,'')<>COALESCE(NULLIF(LOWER(LTRIM(RTRIM(p.Side))),''),'unspecified')
 OR NULLIF(LTRIM(RTRIM(p.Notes)),'') IS NOT NULL AND (c.Notes IS NULL OR CONVERT(varbinary(max),c.Notes)<>CONVERT(varbinary(max),p.Notes)))))
 UNION ALL
 SELECT a.ShaleClientId,'Assignment',a.Id,'Unexpected assignment' FROM dbo.CasePartyAssignments a
 WHERE NOT EXISTS(SELECT 1 FROM dbo.ParticipantMigrationMap t WHERE t.Kind='Party' AND t.AssignmentId=a.Id)
 UNION ALL
 SELECT t.ShaleClientId,t.Kind,t.OriginalId,'Audit mismatch'
 FROM dbo.ParticipantMigrationMap t CROSS APPLY(VALUES
 (CASE WHEN Kind='Team' THEN 'CASE_TEAM_MEMBER' WHEN Kind='Party' AND Disposition IN('Converted','Merged') THEN 'CASE_PARTY'
 WHEN Kind='Link' AND Disposition IN('Moved','Inherited') THEN 'CASE_TEAM_MEMBER_ROLE' END,t.OriginalId),
 (CASE WHEN AssignmentId IS NOT NULL THEN 'CASE_PARTY_ASSIGNMENT' END,t.AssignmentId)) v(EntityType,EntityId)
 WHERE v.EntityType IS NOT NULL AND 1<>(SELECT COUNT(*) FROM dbo.EntityActionAuditLog e WHERE e.ShaleClientId=t.ShaleClientId
 AND e.Source='ParticipantV2' AND e.EntityType=v.EntityType AND e.EntityId=v.EntityId AND e.ParentEntityId=t.CaseId);
GO
