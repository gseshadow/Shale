-- Called only by the fixed-production approval runner. No business data or module changes.
SET NOCOUNT ON; SET XACT_ABORT ON; SET LOCK_TIMEOUT 5000;
IF @Approved<>1 OR @Approved IS NULL THROW 59960,'Explicit index approval required.',1;
IF OBJECT_ID(N'dbo.AuditLog',N'U') IS NULL THROW 59960,'Existing audit table required.',1;
IF EXISTS(SELECT 1 FROM (VALUES(N'ShaleClientId'),(N'UserId'),(N'ObjectTypeId'),(N'FieldCode')) expected(Name)
 LEFT JOIN sys.columns c ON c.object_id=OBJECT_ID(N'dbo.AuditLog') AND c.name=expected.Name
 WHERE c.column_id IS NULL OR c.system_type_id<>56 OR c.is_computed=1)
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AuditLog') AND name=N'ObjectId' AND system_type_id IN(56,127) AND is_computed=0)
 THROW 59960,'Reviewed integer audit keys required.',1;
IF EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.AuditLog') AND name=N'IX_AuditLog_McpOverviewLookup')
 THROW 59960,'Index already exists; reconcile without retry.',1;
CREATE NONCLUSTERED INDEX IX_AuditLog_McpOverviewLookup
 ON dbo.AuditLog(ShaleClientId,UserId,ObjectTypeId,ObjectId,FieldCode)
 WITH(ONLINE=ON (WAIT_AT_LOW_PRIORITY(MAX_DURATION=1 MINUTES,ABORT_AFTER_WAIT=SELF)),MAXDOP=1);
SELECT COUNT_BIG(*) AS IndexKeyCount FROM sys.indexes i JOIN sys.index_columns ic ON ic.object_id=i.object_id AND ic.index_id=i.index_id
 WHERE i.object_id=OBJECT_ID(N'dbo.AuditLog') AND i.name=N'IX_AuditLog_McpOverviewLookup' AND ic.key_ordinal>0;
