-- Only disposable revision-2 local fixtures. Use lpc:.\SQLEXPRESS.
-- Run once with 0 for setup, then with 1 after the acceptance run.
DECLARE @cleanup bit=0;
IF COALESCE(CONVERT(nvarchar(128), SERVERPROPERTY('InstanceName')), '') <> 'SQLEXPRESS'
 OR COALESCE(CONVERT(nvarchar(128), CONNECTIONPROPERTY('net_transport')), '') <> 'Shared memory'
 OR DB_NAME() <> N'ShaleDev_P4CDev'
 THROW 51000, 'Disposable local fixture required', 1;
IF @cleanup=0
BEGIN
SET XACT_ABORT ON;
IF NOT EXISTS(SELECT 1 FROM dbo.ShaleDevFixtures WHERE Code='cedar' AND TenantId=1) THROW 51000,'fixture',1;
BEGIN TRAN;
IF EXISTS(SELECT 1 FROM dbo.ApplicationReleases WHERE ReleaseChannel='PRODUCTION') THROW 51000,'fixture already exists',1;
INSERT dbo.ApplicationReleases(MajorVersion,MinorVersion,BuildVersion,ReleaseChannel,PublicationStatus,PublishedAt,PublishedByUserId,Summary)
VALUES(1,1,138,'PRODUCTION','PUBLISHED',SYSUTCDATETIME(),15,'P5 synthetic notes');
DECLARE @id bigint=SCOPE_IDENTITY();
INSERT dbo.ApplicationReleaseItems(ApplicationReleaseId,SortOrder,ItemType,Title,Body) VALUES(@id,1,'FIX','Synthetic P5 notice','Disposable fixture only');
COMMIT;select @id fixtureId;
END
ELSE
BEGIN
SET XACT_ABORT ON;
IF NOT EXISTS(SELECT 1 FROM dbo.ShaleDevFixtures WHERE Code='cedar' AND TenantId=1) THROW 51000,'fixture',1;
BEGIN TRAN;
DECLARE @cleanupId bigint=(SELECT Id FROM dbo.ApplicationReleases WHERE ReleaseChannel='PRODUCTION' AND Summary='P5 synthetic notes' AND ApplicationVersion='1.1.138');
IF @cleanupId IS NULL OR NOT EXISTS(SELECT 1 FROM dbo.ApplicationReleaseItems WHERE ApplicationReleaseId=@cleanupId AND Title='Synthetic P5 notice' AND Body='Disposable fixture only') THROW 51000,'unknown fixture',1;
DELETE FROM dbo.UserReleaseState WHERE ApplicationReleaseId=@cleanupId AND ShaleClientId=1 AND UserId IN (13,15) AND ClientType='DESKTOP';
DELETE FROM dbo.ApplicationReleaseItems WHERE ApplicationReleaseId=@cleanupId AND Title='Synthetic P5 notice' AND Body='Disposable fixture only';
DELETE FROM dbo.ApplicationReleases WHERE Id=@cleanupId AND Summary='P5 synthetic notes';
COMMIT;
SELECT COUNT(*) remaining FROM dbo.ApplicationReleases WHERE Summary='P5 synthetic notes';
END
