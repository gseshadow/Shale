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
 GRANT SELECT,INSERT ON dbo.DirectoryReceipts TO shale_runtime_role;
END;
DECLARE @r int=OBJECT_ID(N'dbo.DirectoryReceipts',N'U'),
        @role int=DATABASE_PRINCIPAL_ID(N'shale_runtime_role');
IF @r IS NULL OR @role IS NULL OR OBJECT_ID(N'dbo.Users',N'U') IS NULL
 OR NOT EXISTS(SELECT 1 FROM sys.database_principals WHERE principal_id=@role AND type='R')
 OR (SELECT COUNT(*) FROM sys.columns WHERE object_id=@r)<>6
 OR EXISTS(
   SELECT 1 FROM (VALUES
    (1,'ShaleClientId','int',4,0),(2,'ActorId','int',4,0),
    (3,'RequestId','uniqueidentifier',16,0),(4,'PayloadHash','binary',32,0),
    (5,'EntityId','int',4,0),(6,'RecordedAt','datetime2',8,7)
   ) v(pos,n,t,len,scale)
   LEFT JOIN sys.columns c ON c.object_id=@r AND c.column_id=v.pos
   LEFT JOIN sys.default_constraints d ON d.object_id=c.default_object_id
   WHERE c.name IS NULL OR c.name<>v.n OR c.user_type_id<>TYPE_ID(v.t)
    OR c.max_length<>v.len OR c.scale<>v.scale OR c.is_nullable=1 OR c.is_identity=1
    OR c.is_computed=1 OR c.is_sparse=1 OR c.is_hidden=1 OR c.generated_always_type<>0
    OR c.encryption_type IS NOT NULL OR c.is_masked=1 OR c.rule_object_id<>0
    OR (v.pos<6 AND c.default_object_id<>0)
    OR (v.pos=6 AND ISNULL(LOWER(d.definition),'')<>'(sysutcdatetime())'))
 OR (SELECT COUNT(*) FROM sys.check_constraints WHERE parent_object_id=@r)<>1
 OR NOT EXISTS(SELECT 1 FROM sys.check_constraints WHERE parent_object_id=@r
    AND definition='([EntityId]>(0))' AND is_disabled=0 AND is_not_trusted=0 AND is_not_for_replication=0)
 OR EXISTS(SELECT 1 FROM sys.triggers WHERE parent_id=@r AND is_disabled=0)
 THROW 51401,'Unexpected directory receipt schema.',1;

IF (SELECT COUNT(*) FROM sys.indexes WHERE object_id=@r AND is_unique=1)<>1
 OR NOT EXISTS(SELECT 1 FROM sys.indexes i WHERE i.object_id=@r AND i.is_primary_key=1
    AND i.type=1 AND i.is_unique=1 AND i.is_disabled=0 AND i.ignore_dup_key=0
    AND i.has_filter=0 AND i.is_hypothetical=0
    AND (SELECT COUNT(*) FROM sys.index_columns k WHERE k.object_id=@r AND k.index_id=i.index_id)=3
    AND (SELECT COUNT(*) FROM sys.index_columns k WHERE k.object_id=@r AND k.index_id=i.index_id
         AND k.key_ordinal BETWEEN 1 AND 3 AND k.column_id=k.key_ordinal AND k.is_descending_key=0)=3)
 OR (SELECT COUNT(*) FROM sys.foreign_keys WHERE parent_object_id=@r)<>1
 OR NOT EXISTS(SELECT 1 FROM sys.foreign_keys f WHERE f.parent_object_id=@r
    AND f.referenced_object_id=OBJECT_ID(N'dbo.Users',N'U')
    AND f.is_disabled=0 AND f.is_not_trusted=0 AND f.is_not_for_replication=0
    AND f.delete_referential_action=0 AND f.update_referential_action=0
    AND (SELECT COUNT(*) FROM sys.foreign_key_columns WHERE constraint_object_id=f.object_id)=2
    AND (SELECT COUNT(*) FROM sys.foreign_key_columns k WHERE k.constraint_object_id=f.object_id
        AND k.constraint_column_id=k.parent_column_id
        AND COL_NAME(k.referenced_object_id,k.referenced_column_id)=
           CASE k.parent_column_id WHEN 1 THEN 'ShaleClientId' WHEN 2 THEN 'Id' END)=2)
 THROW 51402,'Unexpected directory receipt key or actor relationship.',1;

IF (SELECT COUNT(*) FROM sys.security_predicates WHERE target_object_id=@r)<>2
 OR (SELECT COUNT(DISTINCT p.predicate_type) FROM sys.security_predicates p
     JOIN sys.security_policies s ON s.object_id=p.object_id
     WHERE s.is_enabled=1 AND s.is_schema_bound=1 AND p.target_object_id=@r
       AND s.schema_id=SCHEMA_ID('sec') AND s.name='DirectoryReceiptsPolicy'
       AND p.predicate_definition=N'([sec].[fn_FilterByTenant]([ShaleClientId]))'
       AND ((p.predicate_type_desc='FILTER' AND p.operation_desc IS NULL)
        OR (p.predicate_type_desc='BLOCK' AND p.operation_desc='AFTER INSERT')))<>2
 THROW 51403,'Unexpected directory receipt tenant policy.',1;


IF (SELECT COUNT(*) FROM sys.database_permissions WHERE class=1 AND major_id=@r
    AND grantee_principal_id=@role AND state='G' AND minor_id=0 AND permission_name IN ('SELECT','INSERT'))<>2
 OR EXISTS(SELECT 1 FROM sys.database_permissions WHERE class=1 AND major_id=@r
    AND grantee_principal_id IN (@role,DATABASE_PRINCIPAL_ID('public'))
    AND (grantee_principal_id<>@role OR state<>'G' OR minor_id<>0 OR permission_name NOT IN ('SELECT','INSERT')))
 OR EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id=@role)
 OR EXISTS(SELECT 1 FROM sys.database_permissions WHERE grantee_principal_id IN (@role,DATABASE_PRINCIPAL_ID('public'))
    AND ((class=3 AND major_id=SCHEMA_ID('dbo')) OR class=0)
    AND state IN ('G','W') AND permission_name IN ('CONTROL','ALTER','UPDATE','DELETE','TAKE OWNERSHIP','ALTER ANY SECURITY POLICY'))
 THROW 51404,'Unexpected directory receipt privileges.',1;
COMMIT;
