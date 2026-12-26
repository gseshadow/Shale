SET XACT_ABORT ON;
BEGIN TRANSACTION;
DECLARE @prior nvarchar(max)=(SELECT definition FROM sys.check_constraints
 WHERE name=N'CK_EntityActionAuditLog_EntityType' AND parent_object_id=OBJECT_ID(N'dbo.EntityActionAuditLog'));
IF @prior IS NULL THROW 51000,'Review installed entity audit schema first',1;
IF CHARINDEX('''TASK''',@prior)=0
BEGIN
 ALTER TABLE dbo.EntityActionAuditLog DROP CONSTRAINT CK_EntityActionAuditLog_EntityType;
 DECLARE @stmt nvarchar(max)=N'ALTER TABLE dbo.EntityActionAuditLog WITH CHECK ADD CONSTRAINT CK_EntityActionAuditLog_EntityType CHECK (EntityType=''TASK'' OR ('+@prior+N'))';
 EXEC sys.sp_executesql @stmt;
END;
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.EntityActionAuditLog') AND name=N'UX_TaskRequest')
 CREATE UNIQUE INDEX UX_TaskRequest ON dbo.EntityActionAuditLog(ShaleClientId,ActorUserId,CorrelationId)
 WHERE EntityType='TASK' AND CorrelationId IS NOT NULL;
COMMIT;
