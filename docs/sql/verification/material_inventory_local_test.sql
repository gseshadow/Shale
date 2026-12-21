-- Disposable local SQL Server only. Use a synthetic tenant session with one active request.
-- Never run on a live system. Identity counters can advance even after rollback.
SET XACT_ABORT ON;
IF DB_NAME() NOT LIKE N'ShaleMaterialTest[_]%' OR @@TRANCOUNT<>0
 THROW 51100,'Requires a disposable ShaleMaterialTest_ database and no ambient transaction',1;
DECLARE @tenant int=TRY_CAST(SESSION_CONTEXT(N'ShaleClientId') AS int),
 @actor int=TRY_CAST(SESSION_CONTEXT(N'PrincipalUserId') AS int),
 @case int,@request bigint,@type int,@status varchar(100);
SELECT TOP(1) @case=CaseId,@request=Id,@type=MaterialTypeId,@status=Status
 FROM dbo.MaterialRequests WHERE ShaleClientId=@tenant AND IsDeleted=0 ORDER BY Id;
IF @request IS NULL OR @actor IS NULL THROW 51101,'Missing synthetic tenant fixture',1;
BEGIN TRY
 BEGIN TRAN;
 INSERT dbo.MaterialStorageLocations(ShaleClientId,Name,Kind,CreatedByUserId)
 VALUES(@tenant,CONVERT(nvarchar(36),NEWID()),'BOTH',@actor);
 DECLARE @location int=SCOPE_IDENTITY();
 DECLARE @items TABLE(Id bigint,PublicId uniqueidentifier,VersionAtReceipt binary(8));
 INSERT dbo.MaterialItems(ShaleClientId,CaseId,MaterialTypeId,Format,Name,SourceText,ReceivedByUserId,
 ReceivedAt,StorageLocation,StorageLocationId,CustodyStatus,CreatedByUserId)
 OUTPUT inserted.Id,inserted.PublicId,inserted.RowVer INTO @items
 SELECT @tenant,@case,@type,f,'Synthetic','Unknown',@actor,SYSUTCDATETIME(),'Shelf',@location,'IN_FIRM_CUSTODY',@actor
 FROM (VALUES ('PAPER'),('ELECTRONIC_FILE')) formats(f);
 IF (SELECT COUNT(DISTINCT PublicId) FROM @items)<>2 THROW 51102,'Identifiers missing or duplicated',1;
 IF (SELECT COUNT(*) FROM dbo.MaterialCustodyEvents e JOIN @items i ON i.Id=e.MaterialItemId
 WHERE e.ShaleClientId=@tenant AND e.EventType='RECEIVED')<>2 THROW 51103,'Missing receipt',1;
 UPDATE dbo.MaterialItems SET MaterialRequestId=@request,UpdatedByUserId=@actor
 WHERE ShaleClientId=@tenant AND Id IN (SELECT Id FROM @items);
 IF @@ROWCOUNT<>2 THROW 51104,'Multiple request associations failed',1;
 IF EXISTS(SELECT 1 FROM dbo.MaterialRequests WHERE Id=@request AND ShaleClientId=@tenant AND Status<>@status)
 THROW 51105,'Receipt changed fulfillment',1;
 DECLARE @id bigint=(SELECT MIN(Id) FROM @items);
 UPDATE dbo.MaterialItems SET StorageLocation='Drawer',UpdatedByUserId=@actor WHERE Id=@id AND ShaleClientId=@tenant;
 UPDATE dbo.MaterialItems SET Name='Stale' WHERE Id=@id AND ShaleClientId=@tenant
 AND RowVer=(SELECT VersionAtReceipt FROM @items WHERE Id=@id);
 IF @@ROWCOUNT<>0 THROW 51106,'Stale update accepted',1;
 UPDATE dbo.MaterialItems SET CustodyStatus='CHECKED_OUT',HolderUserId=@actor,UpdatedByUserId=@actor
 WHERE Id=@id AND ShaleClientId=@tenant;
 UPDATE dbo.MaterialItems SET CustodyStatus='IN_FIRM_CUSTODY',HolderUserId=NULL,UpdatedByUserId=@actor
 WHERE Id=@id AND ShaleClientId=@tenant;
 UPDATE dbo.MaterialStorageLocations SET IsActive=0 WHERE Id=@location AND ShaleClientId=@tenant;
 UPDATE dbo.MaterialItems SET IsDeleted=1,DeletedByUserId=@actor,DeletedAt=SYSUTCDATETIME()
 WHERE Id=@id AND ShaleClientId=@tenant;
 IF (SELECT COUNT(*) FROM dbo.MaterialCustodyEvents WHERE MaterialItemId=@id AND ShaleClientId=@tenant)<>4
 THROW 51107,'Unexpected custody history after soft deletion',1;
 IF NOT EXISTS(SELECT 1 FROM dbo.MaterialCustodyEvents WHERE MaterialItemId=@id AND ShaleClientId=@tenant
 AND EventType='MOVE' AND JSON_VALUE(PreviousState,'$.StorageLocation')='Shelf'
 AND JSON_VALUE(NewState,'$.StorageLocation')='Drawer') THROW 51108,'Location snapshot missing',1;
 ROLLBACK;
 IF EXISTS(SELECT 1 FROM dbo.MaterialCustodyEvents WHERE MaterialItemId=@id AND ShaleClientId=@tenant)
 THROW 51109,'Event survived rollback',1;
END TRY
BEGIN CATCH
 IF @@TRANCOUNT>0 ROLLBACK;
 THROW;
END CATCH;
