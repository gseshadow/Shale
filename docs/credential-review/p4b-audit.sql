-- Reviewed revision-2 catalog shapes. Unexpected definitions require explicit review.
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @target int=OBJECT_ID(N'dbo.EntityActionAuditLog',N'U');
 DECLARE @prior nvarchar(max)=(SELECT definition FROM sys.check_constraints
   WHERE name=N'CK_EntityActionAuditLog_EntityType' AND parent_object_id=@target
     AND is_disabled=0 AND is_not_trusted=0 AND is_not_for_replication=0);
 IF @prior IS NULL THROW 51000,'Review installed entity audit schema first',1;
 IF HASHBYTES('SHA2_256',@prior)=0xB4C3AC0B885608F25F67EEE0D9ADC3E0C817D818DA254199A41EFFC4E546BB84
 BEGIN
   ALTER TABLE dbo.EntityActionAuditLog DROP CONSTRAINT CK_EntityActionAuditLog_EntityType;
   DECLARE @stmt nvarchar(max)=N'ALTER TABLE dbo.EntityActionAuditLog WITH CHECK ADD CONSTRAINT CK_EntityActionAuditLog_EntityType CHECK (EntityType=''TASK'' OR ('+@prior+N'))';
   EXEC sys.sp_executesql @stmt;
 END;
 IF COL_LENGTH(N'dbo.EntityActionAuditLog', N'TaskRequestDigest') IS NULL
    ALTER TABLE dbo.EntityActionAuditLog ADD TaskRequestDigest binary(32) NULL;
 IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=@target AND name=N'UX_TaskRequest')
    CREATE UNIQUE INDEX UX_TaskRequest ON dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,CorrelationId)
    WHERE EntityType='TASK' AND CorrelationId IS NOT NULL;
 EXEC sys.sp_executesql N'CREATE OR ALTER PROCEDURE dbo.CheckTaskReplay
 @RequestId uniqueidentifier=NULL, @Digest binary(32)=NULL
WITH EXECUTE AS OWNER
AS
BEGIN
 SET NOCOUNT ON;
 DECLARE @target int=OBJECT_ID(N''dbo.EntityActionAuditLog'',N''U'');
 IF NOT EXISTS (
  SELECT 1 FROM sys.indexes i
  WHERE i.object_id=@target AND i.name=N''UX_TaskRequest''
    AND i.type=2 AND i.is_unique=1 AND i.is_disabled=0 AND i.is_hypothetical=0
    AND i.ignore_dup_key=0 AND i.has_filter=1
    AND i.filter_definition COLLATE Latin1_General_100_BIN2=N''([EntityType]=''''TASK'''' AND [CorrelationId] IS NOT NULL)''
    AND (SELECT COUNT(*) FROM sys.index_columns ic
         WHERE ic.object_id=i.object_id AND ic.index_id=i.index_id)=3
    AND (SELECT COUNT(*) FROM sys.index_columns ic
         JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id
         WHERE ic.object_id=i.object_id AND ic.index_id=i.index_id
           AND ic.is_included_column=0 AND ic.is_descending_key=0
           AND c.name=CASE ic.key_ordinal WHEN 1 THEN ''ShaleClientId'' WHEN 2 THEN ''ActorUserId''
                                         WHEN 3 THEN ''CorrelationId'' END)=3)
  THROW 51001,''Task replay index is missing or incompatible'',1;
 IF NOT EXISTS (SELECT 1 FROM sys.check_constraints WHERE parent_object_id=@target
      AND name=N''CK_EntityActionAuditLog_EntityType'' AND is_disabled=0 AND is_not_trusted=0
      AND is_not_for_replication=0 AND HASHBYTES(''SHA2_256'',definition) IN (
          0xD376B115659E508F2B74169CE3402DBE6993E2A8ACA5D7F3BC2FC948EFBB4C34, -- P4B
          0x21F6A71580D98BEC46B98DE6259F9C9C82C7E6C2C7A18D70CC4A412F4D4546D5  -- P4K, adds PRACTICE_AREA only
      ))
  THROW 51002,''Review TASK audit constraint'',1;
 IF NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=@target AND name=N''TaskRequestDigest''
      AND system_type_id=173 AND max_length=32 AND is_nullable=1 AND is_computed=0)
  THROW 51003,''Invalid task receipt column'',1;
 IF @RequestId IS NULL
 BEGIN
    SELECT 1 AS VerifiedContract;
    RETURN;
 END;
 DECLARE @tenant int=TRY_CONVERT(int,SESSION_CONTEXT(N''ShaleClientId'')),
         @actor int=TRY_CONVERT(int,SESSION_CONTEXT(N''PrincipalUserId''));
 IF @tenant IS NULL OR @actor IS NULL OR @Digest IS NULL OR @@TRANCOUNT=0
    THROW 51004,''Authenticated transaction required'',1;
 -- Serialize retries before any workflow effects. Do not return the stored digest or audit payload.
 DECLARE @task bigint=NULL;
 SELECT @task=CASE WHEN TaskRequestDigest=@Digest THEN EntityId ELSE -1 END
 FROM dbo.EntityActionAuditLog WITH (UPDLOCK,HOLDLOCK)
 WHERE EntityType=''TASK'' AND CorrelationId IS NOT NULL AND ShaleClientId=@tenant
 AND ActorUserId=@actor AND CorrelationId=@RequestId;
 SELECT ISNULL(@task,0) AS PriorTask;
END';
 EXEC dbo.CheckTaskReplay;
 GRANT EXECUTE ON OBJECT::dbo.CheckTaskReplay TO shale_runtime_role;
 COMMIT;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK;
 THROW;
END CATCH;
