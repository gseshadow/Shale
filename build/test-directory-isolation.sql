SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME()<>N'ShaleDev_Participants_Isolation2037' OR SERVERPROPERTY('EngineEdition')<>4
 OR @@TRANCOUNT<>0 OR USER_NAME()<>'dbo' OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL
 THROW 52500,'Isolated Express fixture and clean connection required.',1;
DECLARE @foreign int=(SELECT Id FROM dbo.PartyRoles WHERE ShaleClientId=2 AND SystemKey='two');
IF @foreign IS NULL THROW 52501,'Missing fixture.',1;
EXECUTE AS USER='DirectoryLab';
IF EXISTS(SELECT 1 FROM dbo.Contacts) OR EXISTS(SELECT 1 FROM dbo.Organizations)
 OR EXISTS(SELECT 1 FROM dbo.CaseParties) OR EXISTS(SELECT 1 FROM dbo.PartyRoles WHERE ShaleClientId IS NOT NULL)
 OR EXISTS(SELECT 1 FROM dbo.PartySides WHERE ShaleClientId IS NOT NULL)
 THROW 52502,'Unscoped visibility.',1;
DECLARE @t int=2;
WHILE @t>0
BEGIN
 EXEC sys.sp_set_session_context N'ShaleClientId',@t;
 IF (SELECT COUNT(*) FROM dbo.CaseParties WHERE CaseId=@t)<>@t OR EXISTS(SELECT 1 FROM dbo.CaseParties WHERE CaseId<>@t)
 OR NOT EXISTS(SELECT 1 FROM dbo.Contacts WHERE ShaleClientId=@t) OR EXISTS(SELECT 1 FROM dbo.Contacts WHERE ShaleClientId<>@t)
 OR NOT EXISTS(SELECT 1 FROM dbo.Organizations WHERE ShaleClientId=@t) OR EXISTS(SELECT 1 FROM dbo.Organizations WHERE ShaleClientId<>@t)
 OR NOT EXISTS(SELECT 1 FROM dbo.PartyRoles WHERE ShaleClientId=@t) OR EXISTS(SELECT 1 FROM dbo.PartyRoles WHERE ShaleClientId<>@t)
 OR NOT EXISTS(SELECT 1 FROM dbo.PartySides WHERE ShaleClientId=@t) OR EXISTS(SELECT 1 FROM dbo.PartySides WHERE ShaleClientId<>@t)
 OR NOT EXISTS(SELECT 1 FROM dbo.PartyRoles WHERE ShaleClientId IS NULL)
 OR NOT EXISTS(SELECT 1 FROM dbo.PartySides WHERE ShaleClientId IS NULL)
 THROW 52503,'Read scope mismatch.',1;
 SET @t-=1;
END;
BEGIN TRANSACTION;
UPDATE dbo.Contacts SET Name=Name WHERE ShaleClientId=2;
IF @@ROWCOUNT<>0 THROW 52504,'Foreign update.',1;
DELETE dbo.Contacts WHERE ShaleClientId=2;
IF @@ROWCOUNT<>0 THROW 52505,'Foreign delete.',1;
UPDATE dbo.Organizations SET Name=Name WHERE ShaleClientId=2;
IF @@ROWCOUNT<>0 THROW 52504,'Foreign update.',1;
DELETE dbo.Organizations WHERE ShaleClientId=2;
IF @@ROWCOUNT<>0 THROW 52505,'Foreign delete.',1;
UPDATE dbo.PartyRoles SET Name=Name WHERE ShaleClientId=2;
IF @@ROWCOUNT<>0 THROW 52504,'Foreign update.',1;
DELETE dbo.PartyRoles WHERE ShaleClientId=2;
IF @@ROWCOUNT<>0 THROW 52505,'Foreign delete.',1;
UPDATE dbo.PartySides SET Name=Name WHERE ShaleClientId=2;
IF @@ROWCOUNT<>0 THROW 52504,'Foreign update.',1;
DELETE dbo.PartySides WHERE ShaleClientId=2;
IF @@ROWCOUNT<>0 THROW 52505,'Foreign delete.',1;
UPDATE dbo.CaseParties SET IsPrimary=IsPrimary WHERE CaseId=2;
IF @@ROWCOUNT<>0 THROW 52504,'Foreign update.',1;
DELETE dbo.CaseParties WHERE CaseId=2;
IF @@ROWCOUNT<>0 THROW 52505,'Foreign delete.',1;
INSERT dbo.Contacts(ShaleClientId,Name,CreatedAt,UpdatedAt) VALUES(1,'Synthetic',GETUTCDATE(),GETUTCDATE());
DECLARE @contact int=SCOPE_IDENTITY();
INSERT dbo.Organizations(ShaleClientId,Name,OrganizationTypeId) SELECT 1,'Synthetic',OrganizationTypeId FROM dbo.Organizations WHERE Id=1;
DECLARE @org int=SCOPE_IDENTITY();
INSERT dbo.PartyRoles(ShaleClientId,Name,SystemKey) VALUES(1,'Synthetic','synthetic');
DECLARE @role int=SCOPE_IDENTITY();
INSERT dbo.PartySides(ShaleClientId,Name,SystemKey) VALUES(1,'Synthetic','synthetic');
DECLARE @side bigint=SCOPE_IDENTITY();
INSERT dbo.CaseParties(CaseId,ContactId,OrganizationId,PartyRoleId,Side,IsPrimary,CreatedAt,UpdatedAt)
 VALUES(1,@contact,NULL,1,'represented',0,GETUTCDATE(),GETUTCDATE()),(1,NULL,@org,@role,'neutral',0,GETUTCDATE(),GETUTCDATE());
IF (SELECT COUNT(*) FROM dbo.CaseParties p JOIN dbo.PartyRoles r ON r.Id=p.PartyRoleId
 WHERE p.CaseId=1 AND (p.ContactId=@contact OR p.OrganizationId=@org))<>2 THROW 52506,'Intake link mismatch.',1;
UPDATE dbo.CaseParties SET Side='opposing' WHERE ContactId=@contact;
IF @@ROWCOUNT<>1 THROW 52507,'Own update failed.',1;
DELETE dbo.CaseParties WHERE ContactId=@contact OR OrganizationId=@org;
IF @@ROWCOUNT<>2 THROW 52508,'Own cleanup failed.',1;
UPDATE dbo.PartySides SET Name=Name WHERE Id=@side;
IF @@ROWCOUNT<>1 THROW 52507,'Own update failed.',1;
DELETE dbo.PartySides WHERE Id=@side;
IF @@ROWCOUNT<>1 THROW 52508,'Own cleanup failed.',1;
UPDATE dbo.PartyRoles SET Name=Name WHERE Id=@role;
IF @@ROWCOUNT<>1 THROW 52507,'Own update failed.',1;
DELETE dbo.PartyRoles WHERE Id=@role;
IF @@ROWCOUNT<>1 THROW 52508,'Own cleanup failed.',1;
UPDATE dbo.Organizations SET IsDeleted=1 WHERE Id=@org;
IF @@ROWCOUNT<>1 THROW 52507,'Own update failed.',1;
DELETE dbo.Organizations WHERE Id=@org;
IF @@ROWCOUNT<>1 THROW 52508,'Own cleanup failed.',1;
UPDATE dbo.Contacts SET IsDeleted=1 WHERE Id=@contact;
IF @@ROWCOUNT<>1 THROW 52507,'Own update failed.',1;
DELETE dbo.Contacts WHERE Id=@contact;
IF @@ROWCOUNT<>1 THROW 52508,'Own cleanup failed.',1;
ROLLBACK;
DECLARE @tests table(id int IDENTITY,stmt nvarchar(1000));
INSERT @tests VALUES
 (N'UPDATE dbo.PartyRoles SET Name=Name WHERE Id=1'),
 (N'UPDATE dbo.PartyRoles SET ShaleClientId=1 WHERE Id=1'),
 (N'DELETE dbo.PartyRoles WHERE Id=3'),
 (N'INSERT dbo.PartyRoles(ShaleClientId,Name,SystemKey) VALUES(2,''Bad'',''bad'')'),
 (N'INSERT dbo.PartyRoles(ShaleClientId,Name,SystemKey) VALUES(NULL,''Bad'',''bad'')'),
 (N'UPDATE dbo.PartySides SET Name=Name WHERE Id=1'),
 (N'UPDATE dbo.PartySides SET ShaleClientId=1 WHERE Id=1'),
 (N'DELETE dbo.PartySides WHERE Id=3'),
 (N'INSERT dbo.PartySides(ShaleClientId,Name,SystemKey) VALUES(2,''Bad'',''bad'')'),
 (N'INSERT dbo.PartySides(ShaleClientId,Name,SystemKey) VALUES(NULL,''Bad'',''bad'')'),
 (N'INSERT dbo.Contacts(ShaleClientId,Name,CreatedAt,UpdatedAt) VALUES(1,''Move'',GETUTCDATE(),GETUTCDATE()); UPDATE dbo.Contacts SET ShaleClientId=2 WHERE Id=SCOPE_IDENTITY()'),
 (N'INSERT dbo.Organizations(ShaleClientId,Name,OrganizationTypeId) SELECT 1,''Move'',OrganizationTypeId FROM dbo.Organizations WHERE Id=1; UPDATE dbo.Organizations SET ShaleClientId=2 WHERE Id=SCOPE_IDENTITY()'),
 (N'UPDATE dbo.PartyRoles SET ShaleClientId=2 WHERE ShaleClientId=1'),
 (N'UPDATE dbo.PartySides SET ShaleClientId=2 WHERE ShaleClientId=1'),
 (N'INSERT dbo.Contacts(ShaleClientId,Name,CreatedAt,UpdatedAt) VALUES(2,''Bad'',GETUTCDATE(),GETUTCDATE())'),
 (N'INSERT dbo.Organizations(ShaleClientId,Name,OrganizationTypeId) SELECT 2,''Bad'',OrganizationTypeId FROM dbo.Organizations WHERE Id=1'),
 (N'UPDATE dbo.CaseParties SET CaseId=2 WHERE CaseId=1'),
 (N'UPDATE dbo.CaseParties SET ContactId=2 WHERE CaseId=1'),
 (N'UPDATE dbo.CaseParties SET ContactId=NULL,OrganizationId=2 WHERE CaseId=1'),
 (N'UPDATE dbo.CaseParties SET PartyRoleId=@foreign WHERE CaseId=1'),
 (N'INSERT dbo.CaseParties(CaseId,ContactId,PartyRoleId,IsPrimary,CreatedAt,UpdatedAt) VALUES(1,2,1,0,GETUTCDATE(),GETUTCDATE())'),
 (N'INSERT dbo.CaseParties(CaseId,ContactId,PartyRoleId,IsPrimary,CreatedAt,UpdatedAt) VALUES(2,2,1,0,GETUTCDATE(),GETUTCDATE())');
DECLARE @i int=1,@sql nvarchar(1000);
WHILE @i<=(SELECT COUNT(*) FROM @tests)
BEGIN
 SELECT @sql=stmt FROM @tests WHERE id=@i;
 BEGIN TRY
  BEGIN TRANSACTION;
  EXEC sys.sp_executesql @sql,N'@foreign int',@foreign;
  ROLLBACK;
  THROW 52509,'Forbidden write succeeded.',1;
 END TRY
 BEGIN CATCH
  IF XACT_STATE()<>0 ROLLBACK;
  IF ERROR_NUMBER()<>33504 BEGIN SELECT @i AS FailedTest; THROW; END;
 END CATCH;
 SET @i+=1;
END;
REVERT;
SELECT @i-1 AS BlockedWrites;
