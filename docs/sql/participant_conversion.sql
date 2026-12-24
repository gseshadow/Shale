SET XACT_ABORT ON;
SET NOCOUNT ON;
DECLARE @apply bit=0, @tenant int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),
 @actor int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId'));
-- Private input only. Bind each approved pair to its tenant, case, contact and
-- exact primary/secondary source IDs. Empty by default. Never infer from names.
DECLARE @callerPairs TABLE(TenantId int,CaseId int,ContactId bigint,
 PrimaryId bigint PRIMARY KEY,SecondaryId bigint UNIQUE);
-- approved Caller pairs here
BEGIN TRY
 BEGIN TRANSACTION;
 IF ISNULL(IS_MEMBER('db_owner'),0)<>1 OR NOT EXISTS
 (SELECT 1 FROM dbo.ParticipantRelease WITH(UPDLOCK,HOLDLOCK) WHERE Revision=2 AND Phase='CONVERTING')
 OR NOT EXISTS(SELECT 1 FROM dbo.Users WHERE id=@actor AND ShaleClientId=@tenant)
 THROW 51900,'Conversion checkpoint, migration owner and tenant actor required.',1;
 -- Never infer a role from a label. Retain the exact scoped role identity.
 IF EXISTS(SELECT 1 FROM dbo.CaseParties p JOIN dbo.Cases c ON c.Id=p.CaseId
  JOIN dbo.ParticipantMigrationMap t ON t.Kind='Party' AND t.OriginalId=p.Id AND t.ShaleClientId=c.ShaleClientId
  WHERE c.ShaleClientId=@tenant AND t.Disposition LIKE 'Review%' AND p.RowVer<>t.OriginalVersion)
 THROW 51906,'Reviewed source changed. Rebaseline from backup before proceeding.',1;
 DECLARE @unsafe bit=IIF(EXISTS(SELECT 1 FROM sys.foreign_keys WHERE referenced_object_id=OBJECT_ID('dbo.CaseParties')
  AND parent_object_id NOT IN(OBJECT_ID('dbo.CasePartyAssignments'),OBJECT_ID('dbo.CasePartyHistory'))),1,0);
 SELECT p.Id,p.CaseId,p.ContactId,p.OrganizationId,p.PartyRoleId,p.IsPrimary,r.SystemKey RoleKey,r.Name RoleLabel,r.ParticipantScope RoleScope,
  d.Id SideId,d.ParticipantScope SideScope,ISNULL(c.IsDeleted,0) Historical,
  COUNT(*) OVER(PARTITION BY p.CaseId,p.ContactId,p.OrganizationId,p.PartyRoleId) SameRole,
  FIRST_VALUE(p.Id) OVER(PARTITION BY p.CaseId,p.ContactId,p.OrganizationId
   ORDER BY IIF(NULLIF(LTRIM(RTRIM(p.Notes)),'') IS NULL,1,0),p.Id) ParentId,
  HASHBYTES('SHA2_256',CONVERT(varbinary(max),NULLIF(CASE WHEN NULLIF(LTRIM(RTRIM(p.Notes)),'') IS NOT NULL THEN p.Notes END,''))) NoteHash,
  CASE WHEN @unsafe=1 THEN 'Review dependencies'
   WHEN (p.ContactId IS NULL AND p.OrganizationId IS NULL) OR (p.ContactId IS NOT NULL AND p.OrganizationId IS NOT NULL)
    OR p.ContactId IS NOT NULL AND ct.Id IS NULL OR p.OrganizationId IS NOT NULL AND org.Id IS NULL THEN 'Review identity'
   WHEN r.Id IS NULL OR r.Name IS NULL OR DATALENGTH(r.Name)>1024 OR r.ParticipantActive=0
    OR p.ContactId IS NOT NULL AND r.AllowsContact=0 OR p.OrganizationId IS NOT NULL AND r.AllowsOrganization=0 THEN 'Review role'
   WHEN d.Id IS NULL OR d.ParticipantActive=0 THEN 'Review affiliation'
   WHEN p.RemovedAtUtc IS NOT NULL OR p.ParticipantTenant IS NOT NULL OR p.MergedIntoPartyId IS NOT NULL THEN 'Review state'
  END Problem
 INTO #src
 FROM dbo.CaseParties p WITH(UPDLOCK,HOLDLOCK) JOIN dbo.Cases c ON c.Id=p.CaseId AND c.ShaleClientId=@tenant
 LEFT JOIN dbo.Contacts ct ON ct.Id=p.ContactId AND ct.ShaleClientId=@tenant
 LEFT JOIN dbo.Organizations org ON org.Id=p.OrganizationId AND org.ShaleClientId=@tenant
 LEFT JOIN dbo.PartyRoles r ON r.Id=p.PartyRoleId AND (r.ShaleClientId=@tenant OR r.ShaleClientId IS NULL)
 OUTER APPLY(SELECT TOP(1) s.Id,s.ParticipantScope,s.ParticipantActive FROM dbo.PartySides s
   WHERE (s.ShaleClientId=@tenant OR s.ShaleClientId IS NULL)
   AND s.SystemKey=COALESCE(NULLIF(LOWER(LTRIM(RTRIM(p.Side))),''),'unspecified')
   ORDER BY s.ShaleClientId DESC,s.Id) d
 WHERE NOT EXISTS(SELECT 1 FROM dbo.ParticipantMigrationMap t WHERE t.ShaleClientId=@tenant AND t.Kind='Party' AND t.OriginalId=p.Id);
 CREATE UNIQUE CLUSTERED INDEX ix ON #src(Id);
 -- Only a verified contact pair can share a single effective assignment.
 -- Review any third row, unknown flag, conflicting resolved side or note.
 ;WITH eligible AS (
  SELECT a.ParentId
  FROM @callerPairs v
  JOIN #src a ON a.Id=v.PrimaryId AND a.CaseId=v.CaseId AND a.ContactId=v.ContactId
  JOIN #src b ON b.Id=v.SecondaryId AND b.ParentId=a.ParentId
  WHERE v.TenantId=@tenant AND a.IsPrimary=1 AND b.IsPrimary=0
   AND a.RoleKey='caller' AND a.PartyRoleId=b.PartyRoleId AND a.SideId=b.SideId
   AND a.Problem IS NULL AND b.Problem IS NULL
 ), groups AS (
  SELECT ParentId,CASE WHEN MAX(SameRole)>1 AND
    (COUNT(*)<>2 OR ParentId NOT IN (SELECT ParentId FROM eligible)) THEN 'Review repeated role'
    WHEN COUNT(DISTINCT NoteHash)>1 THEN 'Review notes' ELSE MAX(Problem) END Problem
  FROM #src GROUP BY ParentId)
 INSERT dbo.ParticipantMigrationMap
 SELECT o.*,s.ParentId,NULL,CASE WHEN s.Historical=1 THEN 'Historical' WHEN g.Problem IS NOT NULL THEN g.Problem
  WHEN s.ParentId=s.Id THEN 'Converted' ELSE 'Merged' END
 FROM #src s JOIN groups g ON g.ParentId=s.ParentId JOIN dbo.ParticipantOriginals o
  ON o.ShaleClientId=@tenant AND o.Kind='Party' AND o.OriginalId=s.Id;
 SELECT s.* INTO #ok FROM #src s JOIN dbo.ParticipantMigrationMap t
  ON t.ShaleClientId=@tenant AND t.Kind='Party' AND t.OriginalId=s.Id AND t.Disposition IN('Converted','Merged');
 UPDATE p SET ParticipantTenant=@tenant,DefaultSideId=s.SideId,DefaultSideScope=s.SideScope,ParticipationVersion=1
 FROM dbo.CaseParties p JOIN #ok s ON s.Id=p.Id WHERE s.ParentId=s.Id;
 UPDATE p SET MergedIntoPartyId=s.ParentId FROM dbo.CaseParties p JOIN #ok s ON s.Id=p.Id WHERE s.ParentId<>s.Id;
 INSERT dbo.CasePartyAssignments(ShaleClientId,CaseId,CasePartyId,PartyRoleId,RoleScope,AssignedLabel,OverrideSideId,OverrideScope,CreatedByUserId)
 SELECT @tenant,s.CaseId,s.ParentId,s.PartyRoleId,s.RoleScope,s.RoleLabel,
  IIF(s.SideId=p.SideId,NULL,s.SideId),IIF(s.SideId=p.SideId,NULL,s.SideScope),@actor
 FROM #ok s JOIN #ok p ON p.Id=s.ParentId
 WHERE s.SameRole=1 OR s.Id=s.ParentId;
 UPDATE t SET AssignmentId=a.Id FROM dbo.ParticipantMigrationMap t JOIN #ok s ON s.Id=t.OriginalId
 JOIN dbo.CasePartyAssignments a ON a.CasePartyId=s.ParentId AND a.PartyRoleId=s.PartyRoleId AND a.ShaleClientId=@tenant AND a.RemovedAtUtc IS NULL
 WHERE t.Kind='Party' AND t.ShaleClientId=@tenant;
 IF @@ROWCOUNT<>(SELECT COUNT(*) FROM #ok) THROW 51401,'Missing assignment after conversion.',1;
 INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,OccurredAt,ParentEntityType,ParentEntityId,Source)
 SELECT @tenant,@actor,v.Kind,v.Id,v.Action,SYSUTCDATETIME(),'CASE',s.CaseId,'ParticipantV2'
 FROM #ok s JOIN dbo.ParticipantMigrationMap t ON t.ShaleClientId=@tenant AND t.Kind='Party' AND t.OriginalId=s.Id
 CROSS APPLY(VALUES ('CASE_PARTY',t.OriginalId,'UPDATED'),('CASE_PARTY_ASSIGNMENT',t.AssignmentId,'ADDED')) v(Kind,Id,Action)
 WHERE v.Kind='CASE_PARTY' OR s.SameRole=1 OR s.Id=s.ParentId;
 SELECT Disposition,COUNT_BIG(*) Records FROM dbo.ParticipantMigrationMap WHERE Kind='Party' AND ShaleClientId=@tenant GROUP BY Disposition;
 SELECT OriginalId,CaseId,Disposition FROM dbo.ParticipantMigrationMap WHERE Kind='Party' AND ShaleClientId=@tenant AND Disposition LIKE 'Review%';
 DROP TABLE #ok,#src;
 IF @apply=1 COMMIT TRANSACTION;
 ELSE ROLLBACK TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
