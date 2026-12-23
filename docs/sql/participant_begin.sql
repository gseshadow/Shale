SET NOCOUNT ON;
SET XACT_ABORT ON;
IF SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR ISNULL(IS_MEMBER('db_owner'),0)<>1
 THROW 51800,'Use an authorized migration session with full visibility and no tenant context.',1;
-- Run once after shutdown and backup. A failed expansion leaves the release closed.
IF OBJECT_ID('dbo.ParticipantRelease') IS NOT NULL
 THROW 51801,'Release already initialized. Investigate the checkpoint before resuming.',1;
BEGIN TRANSACTION;
CREATE TABLE dbo.ParticipantRelease(
 SingletonId tinyint NOT NULL PRIMARY KEY CHECK(SingletonId=1),
 Revision int NOT NULL,
 Phase varchar(20) NOT NULL CHECK(Phase IN ('EXPANDING','EXPANDED','CONVERTING','VERIFIED','MAINTENANCE')),
 VerifiedAt datetime2(7) NULL,
 CHECK (Phase<>'VERIFIED' OR VerifiedAt IS NOT NULL)
);
INSERT dbo.ParticipantRelease VALUES(1,1,'EXPANDING',NULL);
COMMIT;
