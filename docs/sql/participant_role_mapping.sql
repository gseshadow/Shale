-- Populate only from independently approved IDs, prior keys and owners. No label matching.
SET XACT_ABORT ON;
DECLARE @apply bit=0;
DECLARE @approved table(Id int PRIMARY KEY,OwnerId int,ActorTenant int NOT NULL,ActorId int NOT NULL,PriorKey nvarchar(256),NewKey nvarchar(64) NOT NULL);
-- In the private batch also pin any active unkeyed definition that must be retained.
DECLARE @keepCustom table(Id int PRIMARY KEY,OwnerId int NOT NULL,ExpectedReferences bigint NOT NULL);
-- approved rows here
BEGIN TRANSACTION;
IF ISNULL(IS_MEMBER('db_owner'),0)<>1 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR NOT EXISTS
 (SELECT 1 FROM dbo.ParticipantRelease WITH(UPDLOCK,HOLDLOCK) WHERE Revision=2 AND Phase='EXPANDING')
 THROW 51910,'Expansion owner required.',1;
IF EXISTS(SELECT 1 FROM @keepCustom k LEFT JOIN dbo.PartyRoles r WITH(UPDLOCK,HOLDLOCK)
 ON r.Id=k.Id AND r.ShaleClientId=k.OwnerId AND r.SystemKey IS NULL AND r.IsActive=1
 WHERE r.Id IS NULL OR EXISTS(SELECT 1 FROM @approved a WHERE a.Id=k.Id)
 OR k.ExpectedReferences<>(SELECT COUNT_BIG(*) FROM dbo.CaseParties p WITH(HOLDLOCK) WHERE p.PartyRoleId=k.Id))
 THROW 51912,'Custom definition, owner, status or original reference count changed.',1;
IF EXISTS(SELECT 1 FROM @approved GROUP BY OwnerId,NewKey HAVING COUNT(*)>1)
 THROW 51913,'Multiple definitions requested for one scoped key.',1;
IF EXISTS(SELECT 1 FROM @approved a LEFT JOIN dbo.PartyRoles p WITH(UPDLOCK,HOLDLOCK) ON p.Id=a.Id
 LEFT JOIN dbo.Users u ON u.Id=a.ActorId AND u.ShaleClientId=a.ActorTenant
 WHERE p.Id IS NULL OR u.Id IS NULL OR ISNULL(p.ShaleClientId,0)<>ISNULL(a.OwnerId,0)
 OR a.OwnerId<>a.ActorTenant OR a.NewKey NOT IN('judge','expert','employer','witness','court','other','insurance_carrier')
 OR (a.NewKey='insurance_carrier' AND
     (a.OwnerId IS NULL OR a.OwnerId<=0 OR ISNULL(p.IsActive,0)<>1 OR a.PriorKey IS NOT NULL
      OR (p.SystemKey IS NOT NULL AND p.SystemKey<>a.NewKey)
      OR EXISTS(SELECT 1 FROM dbo.CaseParties cp WITH(HOLDLOCK) WHERE cp.PartyRoleId=a.Id
       AND (cp.ContactId IS NOT NULL OR cp.OrganizationId IS NULL))))
 OR (ISNULL(p.SystemKey,'')<>ISNULL(a.PriorKey,'') AND ISNULL(p.SystemKey,'')<>a.NewKey)
 OR EXISTS(SELECT 1 FROM dbo.PartyRoles d WHERE d.Id<>a.Id AND d.SystemKey=a.NewKey AND ISNULL(d.ShaleClientId,0)=ISNULL(a.OwnerId,0)))
 THROW 51911,'Definition, owner, actor or key conflict.',1;
INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,OccurredAt,Source)
SELECT a.ActorTenant,a.ActorId,'CASE_PARTY_ROLE',a.Id,'UPDATED',SYSUTCDATETIME(),'ParticipantV2'
FROM @approved a JOIN dbo.PartyRoles p ON p.Id=a.Id WHERE ISNULL(p.SystemKey,'')<>a.NewKey;
UPDATE p SET SystemKey=a.NewKey FROM dbo.PartyRoles p JOIN @approved a ON p.Id=a.Id WHERE ISNULL(p.SystemKey,'')<>a.NewKey;
SELECT @@ROWCOUNT Mapped;
IF @apply=1 COMMIT;
ELSE ROLLBACK;
