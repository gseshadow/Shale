-- Operator prerequisite. Run in the intended Shale application database.
SET XACT_ABORT ON;
BEGIN TRANSACTION;
DECLARE @existing nvarchar(max);
SELECT @existing=definition FROM sys.check_constraints
WHERE parent_object_id=OBJECT_ID(N'dbo.EntityActionAuditLog')
  AND name=N'CK_EntityActionAuditLog_EntityType' AND is_disabled=0 AND is_not_trusted=0;
IF @existing IS NULL OR CHARINDEX(N'''CASE_STATUS''',@existing)=0
    THROW 51000,'Review the existing entity audit contract.',1;
IF CHARINDEX(N'''PRACTICE_AREA''',@existing)=0
BEGIN
    ALTER TABLE dbo.EntityActionAuditLog DROP CONSTRAINT CK_EntityActionAuditLog_EntityType;
    DECLARE @extend nvarchar(max)=N'ALTER TABLE dbo.EntityActionAuditLog WITH CHECK ADD CONSTRAINT CK_EntityActionAuditLog_EntityType CHECK ('
        + @existing + N' OR [EntityType]=''PRACTICE_AREA'');';
    EXEC sys.sp_executesql @extend;
END;
IF NOT EXISTS(SELECT 1 FROM sys.security_predicates p JOIN sys.security_policies s ON p.object_id=s.object_id
    WHERE target_object_id=OBJECT_ID(N'dbo.UserDictionaryWords') AND predicate_type_desc='FILTER' AND s.is_enabled=1)
    THROW 51000,'Verify dictionary isolation first.',1;
GRANT DELETE ON dbo.UserDictionaryWords TO shale_runtime_role;
COMMIT TRANSACTION;
