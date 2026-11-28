-- Optional physical-index extension V1. All original V2 schema/permission/module/receipt checks remain below.
-- Validate before excluding only this exact index from the original Case catalog serialization.
SET NOCOUNT ON;
IF ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','VIEW DEFINITION'),0)<>1
 THROW 59200,'Complete audit lookup catalog visibility required.',1;
DECLARE @ShaleAuditLookupObject int=OBJECT_ID(N'dbo.auditLog',N'U');
DECLARE @ShaleAuditLookupIndex int=INDEXPROPERTY(@ShaleAuditLookupObject,N'IX_AuditLog_McpOverviewLookup','IndexID');
IF @ShaleAuditLookupIndex IS NOT NULL
BEGIN
 IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=@ShaleAuditLookupObject AND index_id=@ShaleAuditLookupIndex
  AND name COLLATE Latin1_General_100_BIN2=N'IX_AuditLog_McpOverviewLookup' AND type=2 AND is_unique=0 AND is_disabled=0
  AND is_hypothetical=0 AND is_primary_key=0 AND is_unique_constraint=0 AND has_filter=0 AND filter_definition IS NULL AND ignore_dup_key=0)
  THROW 59200,'Reviewed audit lookup index definition required.',1;
 IF (SELECT COUNT(*) FROM sys.index_columns WHERE object_id=@ShaleAuditLookupObject AND index_id=@ShaleAuditLookupIndex)<>5
  OR (SELECT COUNT(*) FROM sys.index_columns ic JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id
   JOIN (VALUES(1,N'ShaleClientId'),(2,N'UserId'),(3,N'ObjectTypeId'),(4,N'ObjectId'),(5,N'FieldCode')) expected(Ordinal,Name)
   ON expected.Ordinal=ic.key_ordinal AND ic.column_id=COLUMNPROPERTY(@ShaleAuditLookupObject,expected.Name,'ColumnId')
   WHERE ic.object_id=@ShaleAuditLookupObject AND ic.index_id=@ShaleAuditLookupIndex AND ic.is_included_column=0 AND ic.is_descending_key=0)<>5
  THROW 59200,'Reviewed audit lookup index keys required.',1;
END;

