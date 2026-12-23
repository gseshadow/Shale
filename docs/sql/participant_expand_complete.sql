SET NOCOUNT ON;
SET XACT_ABORT ON;
IF SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR ISNULL(IS_MEMBER('db_owner'),0)<>1
 THROW 51800,'Use an authorized migration session with full visibility and no tenant context.',1;
-- Execute after reviewing participant_release_verify.sql including runtime grants.
IF OBJECT_ID('dbo.ParticipantMigrationMap','U') IS NULL OR OBJECT_ID('dbo.ParticipantExceptions','V') IS NULL
 OR OBJECT_ID('dbo.CasePrimaryResponsibilities','V') IS NULL OR OBJECT_ID('dbo.CaseTeamRoleRows','V') IS NULL
 OR COL_LENGTH('dbo.CaseParties','MergedIntoPartyId') IS NULL OR OBJECT_ID('dbo.ActiveCaseUsers','V') IS NULL OR OBJECT_ID('dbo.ActiveCaseParties','V') IS NULL
 OR OBJECT_ID('dbo.EffectiveCasePartyRoles','V') IS NULL OR OBJECT_ID('dbo.CasePartyAssignments','U') IS NULL
 OR OBJECT_ID('dbo.CasePartyHistory','U') IS NULL OR COL_LENGTH('dbo.CaseUsers','TeamRemovedAt') IS NULL
 OR COL_LENGTH('dbo.CaseParties','ParticipationVersion') IS NULL OR COL_LENGTH('dbo.PartyRoles','ParticipantColor') IS NULL
 THROW 51802,'Incomplete participant expansion.',1;
UPDATE dbo.ParticipantRelease SET Phase='EXPANDED' WHERE Revision=2 AND Phase='EXPANDING';
IF @@ROWCOUNT<>1 THROW 51803,'Wrong expansion checkpoint.',1;
