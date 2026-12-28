-- Operator prerequisite. Run in the intended Shale application database.
-- Apply the current p4b-audit.sql first, including on existing P4B installations.
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
BEGIN TRY
BEGIN TRANSACTION;
EXEC dbo.CheckTaskReplay;
DECLARE @existing nvarchar(max);
SELECT @existing=definition FROM sys.check_constraints
WHERE parent_object_id=OBJECT_ID(N'dbo.EntityActionAuditLog')
  AND name=N'CK_EntityActionAuditLog_EntityType' AND is_disabled=0 AND is_not_trusted=0 AND is_not_for_replication=0;
DECLARE @before binary(32)=HASHBYTES('SHA2_256',@existing);
DECLARE @combined binary(32)=0x21F6A71580D98BEC46B98DE6259F9C9C82C7E6C2C7A18D70CC4A412F4D4546D5;
IF @before IS NULL OR @before NOT IN (0xD376B115659E508F2B74169CE3402DBE6993E2A8ACA5D7F3BC2FC948EFBB4C34,@combined)
    THROW 51002,'Review the existing entity audit contract.',1;
IF @before<>@combined
BEGIN
    ALTER TABLE dbo.EntityActionAuditLog DROP CONSTRAINT CK_EntityActionAuditLog_EntityType;
    DECLARE @extend nvarchar(max)=N'ALTER TABLE dbo.EntityActionAuditLog WITH CHECK ADD CONSTRAINT CK_EntityActionAuditLog_EntityType CHECK ('
        + @existing + N' OR [EntityType]=''PRACTICE_AREA'');';
    EXEC sys.sp_executesql @extend;
END;
IF NOT EXISTS(SELECT 1 FROM sys.security_predicates p JOIN sys.security_policies s ON p.object_id=s.object_id
    WHERE target_object_id=OBJECT_ID(N'dbo.UserDictionaryWords') AND predicate_type_desc='FILTER' AND s.is_enabled=1)
    THROW 51000,'Verify dictionary isolation first.',1;
GRANT DELETE ON dbo.UserDictionaryWords TO ShaleApiRuntime140;
IF NOT EXISTS (SELECT 1 FROM sys.check_constraints
    WHERE parent_object_id=OBJECT_ID(N'dbo.EntityActionAuditLog')
      AND name=N'CK_EntityActionAuditLog_EntityType'
      AND HASHBYTES('SHA2_256',definition)=@combined)
    THROW 51002,'Unexpected combined entity audit contract.',1;
-- A legacy procedure must fail here and roll back the extension.
EXEC dbo.CheckTaskReplay;
COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE()<>0 ROLLBACK;
    THROW;
END CATCH;
