-- After 2026-12-21_material_inventory.sql. Existing rows retain NULL.
SET XACT_ABORT ON;
BEGIN TRY
 BEGIN TRAN;
 IF COL_LENGTH('dbo.MaterialItems','PublicId') IS NULL OR NOT EXISTS
 (SELECT 1 FROM sys.triggers WHERE object_id=OBJECT_ID('dbo.MaterialInventoryHistory') AND is_disabled=0)
 THROW 51200,'Inventory prerequisites missing',1;
 IF COL_LENGTH('dbo.MaterialItems','ReceiptToken') IS NULL
 BEGIN
   ALTER TABLE dbo.MaterialItems ADD ReceiptToken uniqueidentifier NULL;
   EXEC(N'CREATE UNIQUE INDEX UX_Material_ReceiptToken ON dbo.MaterialItems
       (ShaleClientId,CreatedByUserId,ReceiptToken) WHERE ReceiptToken IS NOT NULL');
 END;
 IF NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID('dbo.MaterialItems') AND name='ReceiptToken'
   AND TYPE_NAME(user_type_id)='uniqueidentifier' AND is_nullable=1)
 OR NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID('dbo.MaterialItems')
   AND name='UX_Material_ReceiptToken' AND is_unique=1 AND is_disabled=0 AND has_filter=1
   AND REPLACE(REPLACE(filter_definition,'(',''),')','')='[ReceiptToken] IS NOT NULL'
   AND INDEX_COL('dbo.MaterialItems',index_id,1)='ShaleClientId'
   AND INDEX_COL('dbo.MaterialItems',index_id,2)='CreatedByUserId'
   AND INDEX_COL('dbo.MaterialItems',index_id,3)='ReceiptToken'
   AND INDEX_COL('dbo.MaterialItems',index_id,4) IS NULL)
 THROW 51201,'Receipt retry schema incompatible',1;
 COMMIT;
END TRY
BEGIN CATCH
 IF @@TRANCOUNT>0 ROLLBACK;
 THROW;
END CATCH;
