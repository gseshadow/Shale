-- Additive schema only. Requires participant_catalog.sql and team tenant keys.
-- Run in a restored clone for review. Existing rows remain unmanaged until reconciliation.
SET XACT_ABORT ON;
SET NOCOUNT ON;
IF SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR ISNULL(IS_MEMBER('db_owner'),0)<>1
 THROW 51300,'Approved migration principal required.',1;
BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @policy nvarchar(517)=(SELECT QUOTENAME(SCHEMA_NAME(schema_id))+N'.'+QUOTENAME(name)
   FROM sys.security_policies WHERE name=N'TenantFilter' AND is_enabled=1);
 IF @policy IS NULL OR OBJECT_ID(N'sec.fn_FilterByTenant',N'IF') IS NULL
  THROW 51301,'Strict tenant policy unavailable.',1;
 DECLARE @partyType sysname=(SELECT TYPE_NAME(system_type_id) FROM sys.columns WHERE object_id=OBJECT_ID('dbo.CaseParties') AND name='Id'),
         @roleType sysname=(SELECT TYPE_NAME(system_type_id) FROM sys.columns WHERE object_id=OBJECT_ID('dbo.PartyRoles') AND name='Id'),
         @sideType sysname=(SELECT TYPE_NAME(system_type_id) FROM sys.columns WHERE object_id=OBJECT_ID('dbo.PartySides') AND name='Id');
 IF ISNULL(@partyType,'') NOT IN ('int','bigint') OR ISNULL(@roleType,'') NOT IN ('int','bigint') OR ISNULL(@sideType,'') NOT IN ('int','bigint')
  THROW 51302,'Review unexpected lookup or association identity type.',1;
 IF EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID('dbo.CaseParties') AND name='PartyRoleId' AND is_nullable=0)
  EXEC(N'ALTER TABLE dbo.CaseParties ALTER COLUMN PartyRoleId '+@roleType+N' NULL;');
 IF COL_LENGTH('dbo.CaseParties','MergedIntoPartyId') IS NULL ALTER TABLE dbo.CaseParties ADD MergedIntoPartyId int NULL;
 IF COL_LENGTH('dbo.CaseParties','ParticipantTenant') IS NULL
 BEGIN
  EXEC(N'ALTER TABLE dbo.CaseParties ADD ParticipantTenant int NULL,DefaultSideId '+@sideType+N' NULL,
    DefaultSideScope int NULL,RemovedAtUtc datetime2(7) NULL,RemovedByUserId int NULL,
    ParticipationVersion bigint NOT NULL DEFAULT(0);');
  EXEC(N'ALTER TABLE dbo.CaseParties WITH CHECK ADD
   CONSTRAINT FK_Participation_Case FOREIGN KEY(CaseId,ParticipantTenant) REFERENCES dbo.Cases(Id,ShaleClientId),
   CONSTRAINT FK_Participation_Default FOREIGN KEY(DefaultSideId,DefaultSideScope) REFERENCES dbo.PartySides(Id,ParticipantScope),
   CONSTRAINT CK_Participation_Default CHECK(ParticipantTenant IS NULL OR
    (DefaultSideId IS NOT NULL AND DefaultSideScope IS NOT NULL AND DefaultSideScope IN(0,ParticipantTenant)
     AND ((ContactId IS NULL AND OrganizationId IS NOT NULL) OR (ContactId IS NOT NULL AND OrganizationId IS NULL)))),
   CONSTRAINT CK_Participation_Removal CHECK((RemovedAtUtc IS NULL AND RemovedByUserId IS NULL)
      OR (RemovedAtUtc IS NOT NULL AND RemovedByUserId IS NOT NULL));
   CREATE UNIQUE INDEX UX_Participation_Identity ON dbo.CaseParties(Id,ParticipantTenant,CaseId);
   CREATE UNIQUE INDEX UX_Participation_Contact ON dbo.CaseParties(ParticipantTenant,CaseId,ContactId)
      WHERE ParticipantTenant IS NOT NULL AND ContactId IS NOT NULL AND RemovedAtUtc IS NULL;
   CREATE UNIQUE INDEX UX_Participation_Organization ON dbo.CaseParties(ParticipantTenant,CaseId,OrganizationId)
      WHERE ParticipantTenant IS NOT NULL AND OrganizationId IS NOT NULL AND RemovedAtUtc IS NULL;');
 END;
 IF OBJECT_ID('dbo.CasePartyAssignments','U') IS NULL
 BEGIN
  EXEC(N'CREATE TABLE dbo.CasePartyAssignments(
    Id bigint IDENTITY PRIMARY KEY, ShaleClientId int NOT NULL, CaseId int NOT NULL,
    CasePartyId '+@partyType+N' NOT NULL, PartyRoleId '+@roleType+N' NOT NULL, RoleScope int NOT NULL,
    OverrideSideId '+@sideType+N' NULL, OverrideScope int NULL, AssignedLabel nvarchar(512) NOT NULL,
    CreatedAtUtc datetime2(7) NOT NULL DEFAULT SYSUTCDATETIME(), CreatedByUserId int NULL REFERENCES dbo.Users(id),
    RemovedAtUtc datetime2(7) NULL, RemovedByUserId int NULL REFERENCES dbo.Users(id), RowVer rowversion,
    CONSTRAINT FK_PartyAssignment_Parent FOREIGN KEY(CasePartyId,ShaleClientId,CaseId)
      REFERENCES dbo.CaseParties(Id,ParticipantTenant,CaseId),
    CONSTRAINT FK_PartyAssignment_Role FOREIGN KEY(PartyRoleId,RoleScope) REFERENCES dbo.PartyRoles(Id,ParticipantScope),
    CONSTRAINT FK_PartyAssignment_Override FOREIGN KEY(OverrideSideId,OverrideScope) REFERENCES dbo.PartySides(Id,ParticipantScope),
    CONSTRAINT CK_PartyAssignment_Scope CHECK(RoleScope IN(0,ShaleClientId) AND
      ((OverrideSideId IS NULL AND OverrideScope IS NULL) OR
       (OverrideSideId IS NOT NULL AND OverrideScope IS NOT NULL AND OverrideScope IN(0,ShaleClientId)))),
    CONSTRAINT CK_PartyAssignment_Removed CHECK((RemovedAtUtc IS NULL AND RemovedByUserId IS NULL)
      OR (RemovedAtUtc IS NOT NULL AND RemovedByUserId IS NOT NULL)));
    CREATE UNIQUE INDEX UX_PartyAssignment_Active ON dbo.CasePartyAssignments(ShaleClientId,CasePartyId,PartyRoleId)
      WHERE RemovedAtUtc IS NULL;');
  EXEC(N'ALTER SECURITY POLICY '+@policy+N'
    ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.CasePartyAssignments,
    ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.CasePartyAssignments AFTER INSERT,
    ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.CasePartyAssignments AFTER UPDATE;');
 END;
 IF OBJECT_ID('dbo.CasePartyHistory','U') IS NULL
 BEGIN
  EXEC(N'CREATE TABLE dbo.CasePartyHistory(
    ShaleClientId int NOT NULL,CaseId int NOT NULL,CasePartyId '+@partyType+N' NOT NULL,
    ParticipationVersion bigint NOT NULL,DefaultSideId '+@sideType+N' NOT NULL,
    Notes nvarchar(max) NULL,RemovedAtUtc datetime2(7) NULL,RemovedByUserId int NULL,
    ArchivedAtUtc datetime2(7) NOT NULL DEFAULT SYSUTCDATETIME(),ArchivedByUserId int NOT NULL REFERENCES dbo.Users(id),
    PRIMARY KEY(ShaleClientId,CasePartyId,ParticipationVersion),
    FOREIGN KEY(CasePartyId,ShaleClientId,CaseId) REFERENCES dbo.CaseParties(Id,ParticipantTenant,CaseId));');
  EXEC(N'ALTER SECURITY POLICY '+@policy+N'
    ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.CasePartyHistory,
    ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.CasePartyHistory AFTER INSERT,
    ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.CasePartyHistory AFTER UPDATE;');
 END;
 IF (SELECT COUNT(*) FROM sys.security_predicates WHERE target_object_id=OBJECT_ID('dbo.CasePartyHistory')
    AND object_id=OBJECT_ID(@policy) AND predicate_definition LIKE '%fn_FilterByTenant%')<>3
  THROW 51304,'Check history tenant predicates.',1;
 IF (SELECT COUNT(*) FROM sys.security_predicates WHERE target_object_id=OBJECT_ID('dbo.CasePartyAssignments')
    AND object_id=OBJECT_ID(@policy) AND predicate_definition LIKE '%fn_FilterByTenant%')<>3
  THROW 51303,'Check role assignment tenant predicates.',1;
 EXEC(N'CREATE OR ALTER VIEW dbo.ActiveCaseParties AS
    SELECT Id,CaseId,ContactId,OrganizationId,PartyRoleId,Side,IsPrimary,Notes,CreatedAt,UpdatedAt,
        ParticipantTenant,DefaultSideId,DefaultSideScope,ParticipationVersion
    FROM dbo.CaseParties WHERE RemovedAtUtc IS NULL AND MergedIntoPartyId IS NULL;');
 -- Read-only projection for role-sensitive consumers. Only the original legacy role may carry its primary flag.
 EXEC(N'CREATE OR ALTER VIEW dbo.EffectiveCasePartyRoles AS
   SELECT p.Id,p.CaseId,p.ContactId,p.OrganizationId,
      CASE WHEN p.ParticipantTenant IS NULL THEN p.PartyRoleId ELSE a.PartyRoleId END AS PartyRoleId,
      CASE WHEN p.ParticipantTenant IS NULL THEN p.Side ELSE d.SystemKey END AS Side,
      CASE WHEN p.ParticipantTenant IS NULL OR a.PartyRoleId=p.PartyRoleId THEN p.IsPrimary ELSE CONVERT(bit,0) END AS IsPrimary,
      p.Notes,p.CreatedAt,p.UpdatedAt
   FROM dbo.ActiveCaseParties p
   LEFT JOIN dbo.CasePartyAssignments a ON a.ShaleClientId=p.ParticipantTenant AND a.CaseId=p.CaseId
       AND a.CasePartyId=p.Id AND a.RemovedAtUtc IS NULL
   LEFT JOIN dbo.PartySides d ON d.Id=COALESCE(a.OverrideSideId,p.DefaultSideId)
       AND d.ParticipantScope=COALESCE(a.OverrideScope,p.DefaultSideScope);');
 COMMIT TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
