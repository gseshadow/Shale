SET NOCOUNT ON;
SET XACT_ABORT ON;
IF SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR ISNULL(IS_MEMBER('db_owner'),0)<>1
 THROW 51800,'Use an authorized migration session with full visibility and no tenant context.',1;
UPDATE dbo.ParticipantRelease SET Phase='CONVERTING' WHERE Revision=2 AND Phase='EXPANDED';
IF @@ROWCOUNT<>1 THROW 51804,'Wrong conversion checkpoint.',1;
