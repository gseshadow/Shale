-- SSMS, after July 21 foundation. Stop older writers first. Restore backup for downgrade.
SET XACT_ABORT ON;
BEGIN TRY
 BEGIN TRAN;
 IF COL_LENGTH('dbo.MaterialItems','RowVer') IS NULL OR NOT EXISTS
 (SELECT 1 FROM sys.security_predicates p JOIN sys.security_policies s ON s.object_id=p.object_id
 WHERE p.target_object_id=OBJECT_ID('dbo.MaterialItems') AND p.predicate_type_desc='FILTER' AND s.is_enabled=1)
 THROW 51000,'Material foundation and enabled tenant policy required',1;
 IF NOT EXISTS (SELECT 1 FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID('dbo.MaterialItems')
 AND name='FK_MaterialItems_Request_Tenant_Case' AND is_disabled=0 AND is_not_trusted=0)
 OR NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID('dbo.MaterialItems') AND name='Id'
 AND is_identity=1 AND TYPE_NAME(user_type_id)='bigint')
 OR OBJECT_ID('dbo.MaterialStorageLocations') IS NOT NULL OR OBJECT_ID('dbo.MaterialCustodyEvents') IS NOT NULL
 THROW 51007,'Unexpected inventory schema or missing tenant request constraint',1;
 IF COL_LENGTH('dbo.MaterialItems','PublicId') IS NOT NULL
 THROW 51001,'Inventory schema already present or incompatible. Verify before proceeding.',1;

 DECLARE @allowed nvarchar(max)=(SELECT definition FROM sys.check_constraints
 WHERE parent_object_id=OBJECT_ID('dbo.EntityActionAuditLog') AND name='CK_EntityActionAuditLog_EntityType'
 AND is_disabled=0 AND is_not_trusted=0);
 IF @allowed IS NULL OR CHARINDEX('MATERIAL_ITEM',@allowed)=0 THROW 51005,'Expected entity audit constraint required',1;
 ALTER TABLE dbo.EntityActionAuditLog DROP CONSTRAINT CK_EntityActionAuditLog_EntityType;
 EXEC(N'ALTER TABLE dbo.EntityActionAuditLog WITH CHECK ADD CONSTRAINT CK_EntityActionAuditLog_EntityType CHECK (('+@allowed+N') OR EntityType=''MATERIAL_STORAGE_LOCATION'')');
 ALTER TABLE dbo.MaterialItems ADD PublicId uniqueidentifier NOT NULL DEFAULT NEWID() WITH VALUES,
 StorageLocationId int NULL, CopyKind varchar(10) NULL CHECK(CopyKind IN ('ORIGINAL','COPY','UNKNOWN')),
 HolderUserId int NULL, HolderContactId int NULL, HolderOrganizationId int NULL, HolderText nvarchar(255) NULL,
 ExpectedReturnDate date NULL, DispositionByUserId int NULL, TrackingNumber nvarchar(255) NULL,
 CorrectionReason nvarchar(500) NULL;
 EXEC(N'CREATE UNIQUE INDEX UX_Material_Public ON dbo.MaterialItems(PublicId)');
 ALTER TABLE dbo.MaterialItems DROP CONSTRAINT CK_MaterialItems_CustodyStatus;
 ALTER TABLE dbo.MaterialItems ADD CONSTRAINT CK_MaterialItems_CustodyStatus CHECK
 (CustodyStatus IN ('IN_FIRM_CUSTODY','WITH_REVIEWER','CHECKED_OUT','RETURNED','RELEASED','DESTROYED','UNKNOWN'));
 CREATE UNIQUE INDEX UX_Material_Context ON dbo.MaterialItems(ShaleClientId,CaseId,Id);
 CREATE TABLE dbo.MaterialStorageLocations(
 Id int IDENTITY PRIMARY KEY, ShaleClientId int NOT NULL, Name nvarchar(150) NOT NULL CHECK(LEN(TRIM(Name))>0),
 NormalizedName AS UPPER(TRIM(Name)) PERSISTED, Description nvarchar(500), Color varchar(9),
 Kind varchar(10) NOT NULL CHECK(Kind IN ('PHYSICAL','DIGITAL','BOTH')), DisplayOrder int NOT NULL DEFAULT 0,
 IsActive bit NOT NULL DEFAULT 1, CreatedAt datetime2 NOT NULL DEFAULT SYSUTCDATETIME(), CreatedByUserId int NOT NULL,
 UpdatedAt datetime2, UpdatedByUserId int, RowVer rowversion, UNIQUE(ShaleClientId,Id));
 CREATE UNIQUE INDEX UX_Location_Name ON dbo.MaterialStorageLocations(ShaleClientId,NormalizedName) WHERE IsActive=1;
 EXEC(N'ALTER TABLE dbo.MaterialItems ADD FOREIGN KEY(ShaleClientId,StorageLocationId) REFERENCES dbo.MaterialStorageLocations(ShaleClientId,Id)');
 EXEC(N'CREATE INDEX IX_Material_Storage ON dbo.MaterialItems(ShaleClientId,CaseId,StorageLocationId,ReceivedAt DESC) WHERE IsDeleted=0');
 CREATE TABLE dbo.MaterialCustodyEvents(
 EventId bigint IDENTITY PRIMARY KEY, ShaleClientId int NOT NULL, CaseId int NOT NULL, MaterialItemId bigint NOT NULL,
 EventType varchar(32) NOT NULL, EffectiveAt datetime2 NOT NULL, RecordedAt datetime2 NOT NULL DEFAULT SYSUTCDATETIME(),
 RecordedByUserId int NOT NULL, CorrectsEventId bigint NULL, PreviousState nvarchar(max), NewState nvarchar(max) NOT NULL,
 FOREIGN KEY(ShaleClientId,CaseId,MaterialItemId) REFERENCES dbo.MaterialItems(ShaleClientId,CaseId,Id));
 CREATE INDEX IX_Custody_Context ON dbo.MaterialCustodyEvents(ShaleClientId,CaseId,MaterialItemId,EventId);
 EXEC(N'CREATE SECURITY POLICY sec.MaterialStorageLocationsPolicy
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.MaterialStorageLocations,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.MaterialStorageLocations AFTER INSERT,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.MaterialStorageLocations AFTER UPDATE WITH (STATE=ON)');
 EXEC(N'CREATE SECURITY POLICY sec.MaterialCustodyEventsPolicy
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.MaterialCustodyEvents,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.MaterialCustodyEvents AFTER INSERT,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.MaterialCustodyEvents AFTER UPDATE WITH (STATE=ON)');
 IF DATABASE_PRINCIPAL_ID('shale_runtime') IS NULL THROW 51006,'Runtime principal missing',1;
 GRANT SELECT, INSERT, UPDATE ON dbo.MaterialStorageLocations TO shale_runtime;
 GRANT SELECT ON dbo.MaterialCustodyEvents TO shale_runtime;
 DENY INSERT,UPDATE,DELETE ON dbo.MaterialCustodyEvents TO shale_runtime;
 DENY DELETE ON dbo.MaterialStorageLocations TO shale_runtime;
 DENY UPDATE,DELETE ON dbo.MaterialCustodyEvents TO public;
 EXEC(N'CREATE TRIGGER dbo.MaterialInventoryHistory ON dbo.MaterialItems AFTER INSERT, UPDATE, DELETE AS
 BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.Id=d.Id WHERE i.Id IS NULL OR i.PublicId<>d.PublicId OR i.ShaleClientId<>d.ShaleClientId OR i.CaseId<>d.CaseId)
 THROW 51002,''Permanent material identity cannot change'',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.Id=i.Id
 WHERE i.StorageLocationId IS NOT NULL AND (d.StorageLocationId IS NULL OR d.StorageLocationId<>i.StorageLocationId)
 AND NOT EXISTS(SELECT 1 FROM dbo.MaterialStorageLocations l WITH (HOLDLOCK)
 WHERE l.ShaleClientId=i.ShaleClientId AND l.Id=i.StorageLocationId AND l.IsActive=1))
 THROW 51008,''Inactive or unavailable location'',1;
 IF NOT (UPDATE(CustodyStatus) OR UPDATE(StorageLocation) OR UPDATE(StorageLocationId) OR UPDATE(ExternalLinkId) OR UPDATE(HolderUserId) OR UPDATE(HolderText) OR UPDATE(HolderContactId) OR UPDATE(HolderOrganizationId) OR UPDATE(ExpectedReturnDate)) RETURN;
 DECLARE @correct bit=0; IF UPDATE(CorrectionReason) SET @correct=1;
 INSERT dbo.MaterialCustodyEvents(ShaleClientId,CaseId,MaterialItemId,EventType,EffectiveAt,RecordedByUserId,CorrectsEventId,PreviousState,NewState)
 SELECT i.ShaleClientId,i.CaseId,i.Id,CASE WHEN d.Id IS NULL THEN ''RECEIVED'' WHEN @correct=1 AND i.CorrectionReason IS NOT NULL THEN ''CORRECTION'' WHEN d.CustodyStatus=i.CustodyStatus THEN ''MOVE'' ELSE i.CustodyStatus END,
 CASE WHEN d.Id IS NULL THEN i.ReceivedAt ELSE COALESCE(i.ReturnedOrReleasedAt,SYSUTCDATETIME()) END,
 CASE WHEN d.Id IS NULL THEN i.CreatedByUserId ELSE i.UpdatedByUserId END,
 CASE WHEN @correct=1 AND i.CorrectionReason IS NOT NULL THEN
 (SELECT MAX(h.EventId) FROM dbo.MaterialCustodyEvents h WHERE h.ShaleClientId=i.ShaleClientId AND h.CaseId=i.CaseId AND h.MaterialItemId=i.Id) END,
 (SELECT d.CustodyStatus,d.StorageLocationId,d.StorageLocation,d.ExternalLinkId,d.HolderUserId,d.HolderContactId,d.HolderOrganizationId,d.HolderText,d.ExpectedReturnDate,d.ReturnedOrReleasedAt,d.ReturnedOrReleasedToContactId,d.ReturnedOrReleasedToOrganizationId,d.ReturnedOrReleasedToText,d.ReturnReleaseMethod,d.ReturnReleaseNotes,d.TrackingNumber,d.DispositionByUserId,d.CorrectionReason,dl.Name AS LocationName WHERE d.Id IS NOT NULL FOR JSON PATH, WITHOUT_ARRAY_WRAPPER),
 (SELECT i.CustodyStatus,i.StorageLocationId,i.StorageLocation,i.ExternalLinkId,i.HolderUserId,i.HolderContactId,i.HolderOrganizationId,i.HolderText,i.ExpectedReturnDate,i.ReturnedOrReleasedAt,i.ReturnedOrReleasedToContactId,i.ReturnedOrReleasedToOrganizationId,i.ReturnedOrReleasedToText,i.ReturnReleaseMethod,i.ReturnReleaseNotes,i.TrackingNumber,i.DispositionByUserId,i.CorrectionReason,il.Name AS LocationName WHERE i.Id IS NOT NULL FOR JSON PATH, WITHOUT_ARRAY_WRAPPER)
 FROM inserted i LEFT JOIN deleted d ON d.Id=i.Id
 LEFT JOIN dbo.MaterialStorageLocations il ON il.Id=i.StorageLocationId AND il.ShaleClientId=i.ShaleClientId
 LEFT JOIN dbo.MaterialStorageLocations dl ON dl.Id=d.StorageLocationId AND dl.ShaleClientId=d.ShaleClientId;
 END');
 COMMIT;
END TRY
BEGIN CATCH
 IF @@TRANCOUNT>0 ROLLBACK;
 THROW;
END CATCH;
