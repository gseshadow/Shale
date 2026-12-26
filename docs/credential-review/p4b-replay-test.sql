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
 (@drop+N'CREATE TABLE dbo.P4BDecoy(Id int NOT NULL); CREATE UNIQUE INDEX UX_TaskRequest ON dbo.P4BDecoy(Id);',51001),
 (@drop+@index+N'(Id) WITH (IGNORE_DUP_KEY=ON)',51001),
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
-- Current database guard above is mandatory. Run on a fresh shared-memory connection.
DECLARE @tenant int,@actor int,@task bigint,@caseId bigint,@receipt uniqueidentifier=NEWID();
SELECT @tenant=f.TenantId,@actor=u.Id,@task=f.TaskId,@caseId=f.CaseId
FROM dbo.ShaleDevFixtures f JOIN dbo.Users u ON u.ShaleClientId=f.TenantId
WHERE f.Code='cedar' AND u.email='pilot@cedar.example.test';
IF @actor IS NULL OR @task IS NULL THROW 51102,'Missing synthetic fixture',1;
EXEC sys.sp_set_session_context N'ShaleClientId',@tenant;
EXEC sys.sp_set_session_context N'PrincipalUserId',@actor;
DECLARE @results TABLE(PriorTask bigint);
BEGIN TRY
 BEGIN TRANSACTION;
 INSERT @results EXEC dbo.CheckTaskReplay @receipt,0x01;
 IF (SELECT COUNT(*) FROM @results WHERE PriorTask=0)<>1 THROW 51103,'Fresh request rejected',1;
 INSERT dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,EntityType,EntityId,Action,OccurredAt,
     ParentEntityType,ParentEntityId,CorrelationId,Source,Metadata,TaskRequestDigest)
 VALUES(@tenant,@actor,'TASK',@task,'UPDATED',SYSUTCDATETIME(),'CASE',@caseId,@receipt,'TASK_EDITOR','{}',0x01);
 INSERT @results EXEC dbo.CheckTaskReplay @receipt,0x01;
 INSERT @results EXEC dbo.CheckTaskReplay @receipt,0x02;
 IF (SELECT COUNT(*) FROM @results WHERE PriorTask=@task)<>1
   OR (SELECT COUNT(*) FROM @results WHERE PriorTask=-1)<>1 THROW 51104,'Receipt mismatch',1;
 ROLLBACK;
 SELECT 3 AS PassedReceiptChecks;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK;
 THROW;
END CATCH;
