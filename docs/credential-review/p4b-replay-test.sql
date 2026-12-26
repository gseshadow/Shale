-- Run only on the disposable revision-2 database after p4b-audit.sql.
IF DB_NAME() <> 'ShaleDev_P4BDev' OR SERVERPROPERTY('InstanceName') <> 'SQLEXPRESS'
 OR CONNECTIONPROPERTY('net_transport') <> 'Shared memory' OR @@TRANCOUNT <> 0
 THROW 51100,'Local disposable database required',1;
EXEC dbo.CheckTaskReplay;
DECLARE @cases TABLE (Id int IDENTITY, Mutation nvarchar(max), Expected int);
DECLARE @drop nvarchar(max)=N'DROP INDEX UX_TaskRequest ON dbo.EntityActionAuditLog; ',
 @index nvarchar(max)=N'CREATE UNIQUE INDEX UX_TaskRequest ON dbo.EntityActionAuditLog',
 @keys nvarchar(max)=N'(ShaleClientId,ActorUserId,CorrelationId)',
 @filter nvarchar(max)=N' WHERE EntityType=''TASK'' AND CorrelationId IS NOT NULL';
INSERT @cases VALUES
 (@drop,51001),
 (@drop+@index+N'(Id)'+@filter,51001),
 (@drop+@index+N'(ActorUserId,ShaleClientId,CorrelationId)'+@filter,51001),
 (@drop+@index+N'(ShaleClientId,ActorUserId,CorrelationId DESC)'+@filter,51001),
 (@drop+@index+N'(ShaleClientId,ActorUserId,CorrelationId,Id)'+@filter,51001),
 (@drop+@index+@keys+N' INCLUDE(Action)'+@filter,51001),
 (@drop+@index+@keys+N' WHERE EntityType=''OTHER'' AND CorrelationId IS NOT NULL',51001),
 (@drop+@index+@keys+N' WHERE EntityType=''TASK'' AND CorrelationId IS NOT NULL AND ActorUserId>1000000',51001),
 (@drop+REPLACE(@index,'UNIQUE ','')+@keys+@filter,51001),
 (N'ALTER INDEX UX_TaskRequest ON dbo.EntityActionAuditLog DISABLE',51001),
 (N'ALTER TABLE dbo.EntityActionAuditLog NOCHECK CONSTRAINT CK_EntityActionAuditLog_EntityType',51002),
 (N'ALTER TABLE dbo.EntityActionAuditLog NOCHECK CONSTRAINT CK_EntityActionAuditLog_EntityType;
    ALTER TABLE dbo.EntityActionAuditLog CHECK CONSTRAINT CK_EntityActionAuditLog_EntityType',51002),
 (N'ALTER TABLE dbo.EntityActionAuditLog DROP CONSTRAINT CK_EntityActionAuditLog_EntityType;
    ALTER TABLE dbo.EntityActionAuditLog ADD CONSTRAINT CK_EntityActionAuditLog_EntityType CHECK (EntityType=''TASK'' OR 1=1)',51002);
DECLARE @n int=1,@sql nvarchar(max),@expected int;
WHILE @n<=(SELECT COUNT(*) FROM @cases)
BEGIN
 SELECT @sql=Mutation,@expected=Expected FROM @cases WHERE Id=@n;
 BEGIN TRY
  BEGIN TRANSACTION;
  EXEC sys.sp_executesql @sql;
  EXEC dbo.CheckTaskReplay;
  THROW 51101,'Incompatible replay contract accepted',1;
 END TRY
 BEGIN CATCH
  IF XACT_STATE()<>0 ROLLBACK;
  IF ERROR_NUMBER()<>@expected THROW;
 END CATCH;
 SET @n+=1;
END;
EXEC dbo.CheckTaskReplay;
SELECT @n-1 AS RejectedContracts;
