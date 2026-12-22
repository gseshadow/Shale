-- Run under tenant RLS after participant_associations.sql with legacy writers stopped.
-- Leave collisions, missing references and unknown side text unchanged for review.
SET XACT_ABORT ON;
SET NOCOUNT ON;
DECLARE @tenant int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')), @apply bit=0;
IF @tenant IS NULL OR @tenant<1 THROW 51400,'Tenant context required.',1;
BEGIN TRY
 BEGIN TRANSACTION;
 ;WITH candidates AS (
   SELECT p.Id,p.CaseId,p.PartyRoleId,p.ContactId,p.OrganizationId,p.Side,p.ParticipantTenant,
    COUNT_BIG(*) OVER(PARTITION BY p.CaseId,p.ContactId,p.OrganizationId) AS RowsPerEntity
   FROM dbo.CaseParties p WITH(UPDLOCK,HOLDLOCK) JOIN dbo.Cases c ON c.Id=p.CaseId
   WHERE c.ShaleClientId=@tenant AND ISNULL(c.IsDeleted,0)=0 AND p.RemovedAtUtc IS NULL
 )
 SELECT q.Id,q.CaseId,q.PartyRoleId,r.Name AS RoleLabel,r.ParticipantScope AS RoleScope,
        s.Id AS SideId,s.ParticipantScope AS SideScope,
        CASE WHEN q.RowsPerEntity<>1 THEN 'multiple rows'
             WHEN (q.ContactId IS NULL AND q.OrganizationId IS NULL) OR (q.ContactId IS NOT NULL AND q.OrganizationId IS NOT NULL)
                THEN 'invalid identity'
             WHEN q.ContactId IS NOT NULL AND ct.Id IS NULL THEN 'contact unavailable'
             WHEN q.OrganizationId IS NOT NULL AND org.Id IS NULL THEN 'organization unavailable'
             WHEN r.Id IS NULL OR r.Name IS NULL THEN 'role unavailable'
             WHEN s.Id IS NULL THEN 'unknown side'
             ELSE NULL END AS ReviewReason
 INTO #ParticipantReview
 FROM candidates q
 LEFT JOIN dbo.Contacts ct ON ct.Id=q.ContactId AND ct.ShaleClientId=@tenant
 LEFT JOIN dbo.Organizations org ON org.Id=q.OrganizationId AND org.ShaleClientId=@tenant
 LEFT JOIN dbo.PartyRoles r ON r.Id=q.PartyRoleId AND (r.ShaleClientId=@tenant OR r.ShaleClientId IS NULL)
 OUTER APPLY (SELECT TOP(1) d.Id,d.ParticipantScope FROM dbo.PartySides d
   WHERE (d.ShaleClientId=@tenant OR d.ShaleClientId IS NULL)
    AND d.SystemKey=COALESCE(NULLIF(LOWER(LTRIM(RTRIM(q.Side))),''),'unspecified')
   ORDER BY d.ShaleClientId DESC,d.Id) s
 WHERE q.ParticipantTenant IS NULL;
 SELECT Id,CaseId,ReviewReason FROM #ParticipantReview WHERE ReviewReason IS NOT NULL;
 UPDATE p SET ParticipantTenant=@tenant,DefaultSideId=m.SideId,DefaultSideScope=m.SideScope,ParticipationVersion=1
 FROM dbo.CaseParties p JOIN #ParticipantReview m ON m.Id=p.Id AND m.CaseId=p.CaseId
 WHERE m.ReviewReason IS NULL AND p.ParticipantTenant IS NULL;
 INSERT dbo.CasePartyAssignments(ShaleClientId,CaseId,CasePartyId,PartyRoleId,RoleScope,AssignedLabel)
 SELECT @tenant,CaseId,Id,PartyRoleId,RoleScope,RoleLabel FROM #ParticipantReview WHERE ReviewReason IS NULL;
 SELECT @@ROWCOUNT AS MigratedAssignmentCount;
 IF EXISTS(SELECT 1 FROM #ParticipantReview m WHERE m.ReviewReason IS NULL AND NOT EXISTS(
    SELECT 1 FROM dbo.CasePartyAssignments a WHERE a.CasePartyId=m.Id AND a.CaseId=m.CaseId
    AND a.ShaleClientId=@tenant AND a.PartyRoleId=m.PartyRoleId AND a.RemovedAtUtc IS NULL))
 THROW 51401,'Missing assignment after conversion.',1;
 DROP TABLE #ParticipantReview;
 IF @apply=1 COMMIT TRANSACTION;
 ELSE ROLLBACK TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
