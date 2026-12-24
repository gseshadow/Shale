-- Review only. Catalog package for the approved all-tenant migration principal.
-- Do not run before reviewing ambiguous labels and legacy key equivalences.
SET XACT_ABORT ON;
SET NOCOUNT ON;
IF SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR ISNULL(IS_MEMBER('db_owner'),0)<>1
 THROW 51200,'Use the approved migration context.',1;
BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @lock int;
 EXEC @lock=sys.sp_getapplock @Resource='Shale.ParticipantCatalog',@LockMode='Exclusive',@LockOwner='Transaction';
 IF @lock<0 THROW 51201,'Catalog migration busy.',1;
 IF COL_LENGTH('dbo.PartyRoles','SystemKey') IS NULL OR COL_LENGTH('dbo.PartySides','SystemKey') IS NULL
  THROW 51202,'Apply lookup key migrations first.',1;
 IF EXISTS(SELECT 1 FROM dbo.PartyRoles WHERE SystemKey IS NOT NULL GROUP BY ShaleClientId,SystemKey HAVING COUNT_BIG(*)>1)
 OR EXISTS(SELECT 1 FROM dbo.PartySides WHERE SystemKey IS NOT NULL GROUP BY ShaleClientId,SystemKey HAVING COUNT_BIG(*)>1)
  THROW 51203,'Review duplicate lookup keys.',1;

 CREATE TABLE #RolesToSeed(SemanticKey nvarchar(64) COLLATE DATABASE_DEFAULT PRIMARY KEY,Label nvarchar(128) COLLATE DATABASE_DEFAULT,Contacts bit,Organizations bit,
                          DisplayOrder int,Color varchar(7),Suggestion nvarchar(64));
 INSERT #RolesToSeed VALUES
 (N'client',N'Client',1,1,10,'#2563EB',N'represented'),
 (N'caller',N'Caller',1,0,20,'#0F766E',NULL),
 (N'plaintiff',N'Plaintiff',1,1,30,'#7C3AED',N'represented'),
 (N'defendant',N'Defendant',1,1,40,'#B45309',N'opposing'),
 (N'potential_defendant',N'Potential Defendant',1,1,50,'#BE123C',N'opposing'),
 (N'decedent',N'Decedent',1,0,60,'#0369A1',NULL),
 (N'personal_representative',N'Personal Representative',1,0,70,'#2563EB',NULL),
 (N'guardian',N'Guardian',1,0,80,'#0F766E',NULL),
 (N'power_of_attorney',N'Power of Attorney',1,0,90,'#7C3AED',NULL),
 (N'family_member',N'Family Member',1,0,100,'#B45309',NULL),
 (N'beneficiary',N'Beneficiary',1,0,110,'#BE123C',NULL),
 (N'witness',N'Witness',1,0,120,'#0369A1',NULL),
 (N'expert',N'Expert',1,1,130,'#2563EB',NULL),
 (N'treating_provider',N'Treating Provider',1,1,140,'#0F766E',NULL),
 (N'medical_facility',N'Medical Facility',0,1,150,'#7C3AED',NULL),
 (N'records_custodian',N'Records Custodian',1,1,160,'#B45309',NULL),
 (N'attorney',N'Attorney',1,0,170,'#BE123C',NULL),
 (N'law_firm',N'Law Firm',0,1,180,'#0369A1',NULL),
 (N'referring_attorney',N'Referring Attorney',1,0,190,'#2563EB',NULL),
 (N'referring_firm',N'Referring Firm',0,1,200,'#0F766E',NULL),
 (N'co_counsel',N'Co-Counsel',1,1,210,'#7C3AED',NULL),
 (N'insurance_carrier',N'Insurance Carrier',0,1,220,'#B45309',NULL),
 (N'insurance_adjuster',N'Insurance Adjuster',1,0,230,'#BE123C',NULL),
 (N'employer',N'Employer',1,1,240,'#0369A1',NULL),
 (N'judge',N'Judge',1,0,250,'#2563EB',N'neutral'),
 (N'court',N'Court',0,1,260,'#0F766E',N'neutral'),
 (N'mediator',N'Mediator',1,0,270,'#7C3AED',NULL),
 (N'arbitrator',N'Arbitrator',1,0,280,'#B45309',NULL),
 (N'lienholder',N'Lienholder',1,1,290,'#BE123C',NULL),
 (N'investigator',N'Investigator',1,1,300,'#0369A1',NULL),
 (N'other',N'Other',1,1,310,'#2563EB',NULL);
 CREATE TABLE #SidesToSeed(SemanticKey nvarchar(64) COLLATE DATABASE_DEFAULT PRIMARY KEY,Label nvarchar(128) COLLATE DATABASE_DEFAULT,DisplayOrder int,Color varchar(7));
 INSERT #SidesToSeed VALUES (N'represented',N'Represented',10,'#0F766E'),(N'opposing',N'Opposing',20,'#BE123C'),
 (N'neutral',N'Neutral',30,'#2563EB'),(N'unspecified',N'Unspecified',40,'#64748B');

 -- A matching label alone does not prove that a custom definition has system semantics.
 IF EXISTS(SELECT 1 FROM dbo.PartyRoles r JOIN #RolesToSeed s ON s.Label=r.Name WHERE ISNULL(r.SystemKey,'')<>s.SemanticKey)
 OR EXISTS(SELECT 1 FROM dbo.PartySides d JOIN #SidesToSeed s ON s.Label=d.Name WHERE ISNULL(d.SystemKey,'')<>s.SemanticKey)
 BEGIN
    SELECT r.ShaleClientId,r.Id,r.SystemKey,s.SemanticKey AS ReviewKey FROM dbo.PartyRoles r JOIN #RolesToSeed s
      ON s.Label=r.Name WHERE ISNULL(r.SystemKey,'')<>s.SemanticKey;
    SELECT d.ShaleClientId,d.Id,d.SystemKey,s.SemanticKey AS ReviewKey FROM dbo.PartySides d JOIN #SidesToSeed s
      ON s.Label=d.Name WHERE ISNULL(d.SystemKey,'')<>s.SemanticKey;
    THROW 51204,'Review conflicting catalog labels before seeding.',1;
 END;

 IF COL_LENGTH('dbo.PartySides','ParticipantOrder') IS NULL
  ALTER TABLE dbo.PartySides ADD ParticipantOrder int NULL,ParticipantColor varchar(7) NULL,
    ParticipantDescription nvarchar(1000) NULL,ParticipantActive bit NOT NULL DEFAULT(1),
    ParticipantScope AS ISNULL(ShaleClientId,0) PERSISTED;
 IF COL_LENGTH('dbo.PartyRoles','ParticipantOrder') IS NULL
  ALTER TABLE dbo.PartyRoles ADD ParticipantOrder int NULL,ParticipantColor varchar(7) NULL,
    ParticipantDescription nvarchar(1000) NULL,ParticipantActive bit NOT NULL DEFAULT(1),
    AllowsContact bit NOT NULL DEFAULT(1),AllowsOrganization bit NOT NULL DEFAULT(1),
    SuggestedSideKey nvarchar(64) NULL,ParticipantScope AS ISNULL(ShaleClientId,0) PERSISTED;

 -- Preserve existing lookup customizations before inserting any new defaults.
 IF COL_LENGTH('dbo.PartyRoles','IsActive') IS NOT NULL
  EXEC(N'UPDATE dbo.PartyRoles SET ParticipantActive=ISNULL(IsActive,0) WHERE ParticipantOrder IS NULL;');
 IF COL_LENGTH('dbo.PartyRoles','Description') IS NOT NULL
  EXEC(N'IF EXISTS(SELECT 1 FROM dbo.PartyRoles WHERE ParticipantOrder IS NULL AND DATALENGTH(CONVERT(nvarchar(max),Description))>2000)
   THROW 51205,''Review long custom descriptions before conversion.'',1;
   UPDATE dbo.PartyRoles SET ParticipantDescription=Description WHERE ParticipantOrder IS NULL AND ParticipantDescription IS NULL;');
 INSERT dbo.PartySides(ShaleClientId,Name,SystemKey)
 SELECT NULL,s.Label,s.SemanticKey FROM #SidesToSeed s
 WHERE NOT EXISTS(SELECT 1 FROM dbo.PartySides d WHERE d.ShaleClientId IS NULL AND d.SystemKey=s.SemanticKey);
 INSERT dbo.PartyRoles(ShaleClientId,Name,SystemKey)
 SELECT NULL,s.Label,s.SemanticKey FROM #RolesToSeed s
 WHERE NOT EXISTS(SELECT 1 FROM dbo.PartyRoles d WHERE d.ShaleClientId IS NULL AND d.SystemKey=s.SemanticKey);

 EXEC(N'
 UPDATE r SET ParticipantOrder=COALESCE(s.DisplayOrder,1000), ParticipantColor=COALESCE(s.Color,''#64748B''),
  AllowsContact=COALESCE(s.Contacts,1),AllowsOrganization=COALESCE(s.Organizations,1),SuggestedSideKey=s.Suggestion
 FROM dbo.PartyRoles r LEFT JOIN #RolesToSeed s ON s.SemanticKey=r.SystemKey WHERE r.ParticipantOrder IS NULL;
 UPDATE d SET ParticipantOrder=COALESCE(s.DisplayOrder,1000),ParticipantColor=COALESCE(s.Color,''#64748B'')
 FROM dbo.PartySides d LEFT JOIN #SidesToSeed s ON s.SemanticKey=d.SystemKey WHERE d.ParticipantOrder IS NULL;
 IF EXISTS(SELECT 1 FROM dbo.PartyRoles WHERE SystemKey=''insurance_carrier''
    AND (AllowsContact<>0 OR AllowsOrganization<>1))
  THROW 51206,''Review incompatible carrier applicability.'',1;
 IF OBJECT_ID(N''dbo.CK_PartyRoles_Applicable'',N''C'') IS NULL
  ALTER TABLE dbo.PartyRoles WITH CHECK ADD CONSTRAINT CK_PartyRoles_Applicable
    CHECK(ParticipantActive=0 OR AllowsContact=1 OR AllowsOrganization=1);
 IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N''dbo.PartyRoles'') AND name=N''UX_PartyRoles_Scope'')
  CREATE UNIQUE INDEX UX_PartyRoles_Scope ON dbo.PartyRoles(Id,ParticipantScope);
 IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N''dbo.PartySides'') AND name=N''UX_PartySides_Scope'')
  CREATE UNIQUE INDEX UX_PartySides_Scope ON dbo.PartySides(Id,ParticipantScope);');
 DROP TABLE #RolesToSeed,#SidesToSeed;
 COMMIT TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
