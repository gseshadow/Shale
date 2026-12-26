-- Run once per database with all-tenant visibility. Never drop and recreate for a retry.
SET NOCOUNT ON;
SET XACT_ABORT ON;
BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @lock int;
 EXEC @lock=sys.sp_getapplock @Resource=N'Shale.RolePermissions.v1',@LockMode='Exclusive',@LockOwner='Transaction';
 IF @lock<0 THROW 51200,'Role permission migration lock unavailable.',1;
 IF USER_NAME()<>N'dbo' AND ISNULL(IS_MEMBER(N'ShaleAdmins'),0)<>1
    THROW 51201,'Verified all-tenant deployment principal required.',1;
 -- A role name alone does not establish all-tenant visibility. Reject scoped sessions,
 -- unexpected filters and discrepancies with the independent heap/clustered row counts.
 IF SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL
    OR NOT EXISTS (SELECT 1 FROM sec.fn_FilterByTenant(-1))
    OR NOT EXISTS (SELECT 1 FROM sec.fn_FilterByTenant(-2))
    OR EXISTS (SELECT 1 FROM sys.security_predicates p
       JOIN sys.security_policies s ON s.object_id=p.object_id
       WHERE s.is_enabled=1 AND p.predicate_type_desc='FILTER'
         AND p.target_object_id IN (OBJECT_ID('dbo.ShaleClients'),OBJECT_ID('dbo.FirmWideRoleDefinitions'))
         AND p.predicate_definition<>CASE WHEN p.target_object_id=OBJECT_ID('dbo.ShaleClients')
              THEN N'([sec].[fn_FilterByTenant]([Id]))' ELSE N'([sec].[fn_FilterByTenant]([ShaleClientId]))' END)
    OR (SELECT COUNT_BIG(*) FROM dbo.ShaleClients WITH (TABLOCK,HOLDLOCK)) <>
       ISNULL((SELECT SUM(rows) FROM sys.partitions WHERE object_id=OBJECT_ID('dbo.ShaleClients') AND index_id<2),-1)
    OR (SELECT COUNT_BIG(*) FROM dbo.FirmWideRoleDefinitions WITH (TABLOCK,HOLDLOCK)) <>
       ISNULL((SELECT SUM(rows) FROM sys.partitions WHERE object_id=OBJECT_ID('dbo.FirmWideRoleDefinitions') AND index_id<2),-1)
    THROW 51205,'Cannot demonstrate unfiltered tenant and role visibility. Stop and reconcile.',1;
 IF NOT EXISTS (SELECT 1 FROM sys.security_predicates p JOIN sys.security_policies s ON s.object_id=p.object_id
     WHERE s.is_enabled=1 AND p.target_object_id=OBJECT_ID('dbo.FirmWideRoleDefinitions')
       AND p.predicate_type_desc='FILTER' AND p.predicate_definition LIKE '%fn_FilterByTenant%')
    THROW 51202,'Check firm role foundation and tenant policy first.',1;
 IF EXISTS (SELECT 1 FROM dbo.ShaleClients c WHERE
     (SELECT COUNT(*) FROM dbo.FirmWideRoleDefinitions d WHERE d.ShaleClientId=c.Id
      AND d.SystemKey IN ('ADMIN','ATTORNEY') AND d.IsDeleted=0)<>2)
    THROW 51203,'Missing built-in definitions. Reconcile foundation before rollout.',1;

 IF OBJECT_ID(N'dbo.FirmRolePermissions',N'U') IS NULL
 BEGIN
    CREATE TABLE dbo.FirmRolePermissions(
      ShaleClientId int NOT NULL,
      RoleId int NOT NULL,
      PermissionKey varchar(64) COLLATE Latin1_General_100_BIN2 NOT NULL,
      Enabled bit NOT NULL,
      RowVer rowversion NOT NULL,
      CONSTRAINT PK_FirmRolePermissions PRIMARY KEY (ShaleClientId,RoleId,PermissionKey),
      CONSTRAINT FK_FirmRolePermissions_Definition FOREIGN KEY(RoleId,ShaleClientId)
        REFERENCES dbo.FirmWideRoleDefinitions(Id,ShaleClientId),
      CONSTRAINT CK_FirmRolePermissions_Key CHECK(PermissionKey='CASE_OVERVIEW_EDIT')
    );
    EXEC(N'CREATE SECURITY POLICY sec.FirmRolePermissionsPolicy
        ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.FirmRolePermissions,
        ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.FirmRolePermissions AFTER INSERT,
        ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.FirmRolePermissions AFTER UPDATE
        WITH (STATE=ON, SCHEMABINDING=ON);');
    -- Creation is the migration boundary. Absence of a grant after this point means disabled.
    INSERT dbo.FirmRolePermissions(ShaleClientId,RoleId,PermissionKey,Enabled)
    SELECT ShaleClientId,Id,'CASE_OVERVIEW_EDIT',1
    FROM dbo.FirmWideRoleDefinitions WITH(HOLDLOCK)
    WHERE IsActive=1 AND IsDeleted=0 AND SystemKey<>'ADMIN';
    EXEC sys.sp_addextendedproperty @name=N'CaseOverviewSeedVersion',@value=1,
      @level0type=N'SCHEMA',@level0name=N'dbo',@level1type=N'TABLE',@level1name=N'FirmRolePermissions';
 END;
 DECLARE @tableId int=OBJECT_ID(N'dbo.FirmRolePermissions');
 IF NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=1 AND major_id=@tableId AND minor_id=0
    AND name=N'CaseOverviewSeedVersion' AND TRY_CONVERT(int,value)=1)
 OR NOT EXISTS(SELECT 1 FROM sys.foreign_keys WHERE parent_object_id=@tableId AND referenced_object_id=OBJECT_ID('dbo.FirmWideRoleDefinitions')
    AND name='FK_FirmRolePermissions_Definition' AND is_disabled=0 AND is_not_trusted=0)
 OR NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=@tableId AND is_primary_key=1 AND is_disabled=0
    AND INDEX_COL('dbo.FirmRolePermissions',index_id,1)='ShaleClientId' AND INDEX_COL('dbo.FirmRolePermissions',index_id,2)='RoleId'
    AND INDEX_COL('dbo.FirmRolePermissions',index_id,3)='PermissionKey' AND INDEX_COL('dbo.FirmRolePermissions',index_id,4) IS NULL)
 OR (SELECT COUNT(*) FROM sys.security_predicates p JOIN sys.security_policies s ON s.object_id=p.object_id
     WHERE s.is_enabled=1 AND p.target_object_id=@tableId AND p.predicate_definition LIKE '%fn_FilterByTenant%'
     AND (p.predicate_type_desc='FILTER' OR p.operation_desc IN ('AFTER INSERT','AFTER UPDATE')))<>3
    THROW 51204,'Role permission schema or RLS mismatch. No reseeding permitted.',1;
 COMMIT;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK;
 THROW;
END CATCH;
