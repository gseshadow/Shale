SET XACT_ABORT ON;
BEGIN TRANSACTION;
IF OBJECT_ID('dbo.DirectoryReceipts','U') IS NULL
BEGIN
 CREATE TABLE dbo.DirectoryReceipts(
    ShaleClientId int NOT NULL,
    ActorId int NOT NULL,
    RequestId uniqueidentifier NOT NULL,
    PayloadHash binary(32) NOT NULL,
    EntityId int NOT NULL CHECK(EntityId>0),
    RecordedAt datetime2 NOT NULL DEFAULT SYSUTCDATETIME(),
    CONSTRAINT PK_DirectoryReceipts PRIMARY KEY(ShaleClientId,ActorId,RequestId),
    CONSTRAINT FK_DirectoryActor FOREIGN KEY(ShaleClientId,ActorId) REFERENCES dbo.Users(ShaleClientId,Id)
 );
 EXEC(N'CREATE SECURITY POLICY sec.DirectoryReceiptsPolicy
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.DirectoryReceipts,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.DirectoryReceipts AFTER INSERT
 WITH (STATE=ON,SCHEMABINDING=ON)');
END;
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID('dbo.DirectoryReceipts')
    AND is_primary_key=1 AND is_disabled=0 AND ignore_dup_key=0
    AND INDEX_COL('dbo.DirectoryReceipts',index_id,1)='ShaleClientId'
    AND INDEX_COL('dbo.DirectoryReceipts',index_id,2)='ActorId'
    AND INDEX_COL('dbo.DirectoryReceipts',index_id,3)='RequestId'
    AND INDEX_COL('dbo.DirectoryReceipts',index_id,4) IS NULL)
 OR (SELECT COUNT(*) FROM sys.security_predicates p JOIN sys.security_policies s ON s.object_id=p.object_id
     WHERE s.is_enabled=1 AND p.target_object_id=OBJECT_ID('dbo.DirectoryReceipts')
       AND p.predicate_definition=N'([sec].[fn_FilterByTenant]([ShaleClientId]))'
       AND (p.predicate_type_desc='FILTER' OR p.operation_desc='AFTER INSERT'))<>2
 THROW 51401,'Directory receipt verification failed.',1;
GRANT SELECT,INSERT ON dbo.DirectoryReceipts TO shale_runtime_role;
COMMIT;
