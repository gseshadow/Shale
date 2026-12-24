-- Synthetic fixture input ONLY. Insert at the approved Caller pairs marker
-- in a private copy of participant_conversion.sql for each replay pass.
-- This resolves synthetic IDs only. Never infer operator approval in real data.
IF DB_NAME()<>N'ShaleDev_Participants_Replay2037'
 OR ISNULL(CONVERT(int,SERVERPROPERTY('EngineEdition')),0)<>4
 OR NOT EXISTS(SELECT 1 FROM sys.databases WHERE database_id=DB_ID() AND compatibility_level=150)
 THROW 51996,'Requires the isolated compatibility 150 SQL Express fixture.',1;
INSERT @callerPairs(TenantId,CaseId,ContactId,PrimaryId,SecondaryId)
SELECT c.ShaleClientId,p.CaseId,p.ContactId,
 MAX(CASE WHEN p.IsPrimary=1 THEN p.Id END),MAX(CASE WHEN p.IsPrimary=0 THEN p.Id END)
FROM dbo.CaseParties p JOIN dbo.Cases c ON c.Id=p.CaseId
JOIN dbo.PartyRoles r ON r.Id=p.PartyRoleId AND r.SystemKey='caller'
WHERE c.ShaleClientId=@tenant AND ISNULL(c.IsDeleted,0)=0 AND p.ContactId IS NOT NULL
GROUP BY c.ShaleClientId,p.CaseId,p.ContactId,p.PartyRoleId
HAVING COUNT(*)=2 AND SUM(CONVERT(int,p.IsPrimary))=1 AND COUNT(p.IsPrimary)=2;
