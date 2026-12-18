-- PR #2028 coordinated daily quota migration. Separately authorize execution with application MCP and SQL OFF.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET LOCK_TIMEOUT 3000;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ROWCOUNT 0;
IF DB_NAME() COLLATE Latin1_General_100_BIN2<>N'Shale'
 OR COALESCE(LOWER(CONVERT(sysname,SERVERPROPERTY('ServerName'))),N'') NOT IN(N'shale',N'shale.database.windows.net')
 OR COALESCE(CONVERT(int,SERVERPROPERTY('EngineEdition')),0)<>5 OR USER_NAME()<>N'dbo'
 OR @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL
 OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 59809,'DAILY_QUOTA_TARGET_REFUSED',1;

BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @lock int;
 EXEC @lock=sys.sp_getapplock @Resource=N'AiSchemaV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;
 IF @lock<0 THROW 59809,'DAILY_QUOTA_LOCK_REFUSED',1;
 EXEC @lock=sys.sp_getapplock @Resource=N'AiCapabilityV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;
 IF @lock<0 THROW 59809,'DAILY_QUOTA_LOCK_REFUSED',1;
 IF NOT EXISTS(SELECT 1 FROM dbo.AiProductCapability WITH(UPDLOCK,HOLDLOCK) WHERE Id=1 AND Enabled=0)
 OR NOT EXISTS(SELECT 1 FROM dbo.AiCimdProofControlV1 WITH(UPDLOCK,HOLDLOCK) WHERE Id=1 AND Enabled=0)
 OR NOT EXISTS(SELECT 1 FROM dbo.AiCimdOAuthControlV1 WITH(UPDLOCK,HOLDLOCK) WHERE Id=1 AND Enabled=0)
 OR NOT EXISTS(SELECT 1 FROM dbo.AiExternalControlV2 WITH(UPDLOCK,HOLDLOCK) WHERE Id=1 AND Enabled=0)
 OR NOT EXISTS(SELECT 1 FROM dbo.AiDcrControlV3 WITH(UPDLOCK,HOLDLOCK) WHERE Id=1 AND Enabled=0)
 THROW 59809,'DAILY_QUOTA_SQL_OFF_REQUIRED',1;
 IF (SELECT COUNT(*) FROM sys.extended_properties
 WHERE class=1 AND minor_id=0 AND major_id=OBJECT_ID(N'dbo.AiPersistentCompatibilityV1',N'P')
 AND (name=N'PersistentV1.DisconnectV2Source'
      AND CONVERT(binary(32),value)=0x9065aeb272f07d7b48c1c32eb1522a42a537a258111f867724035ed41a87a788
      OR name=N'PersistentV1.DisconnectV2Catalog' AND DATALENGTH(CONVERT(varbinary(8000),value))=32))<>2 THROW 59809,'DAILY_QUOTA_V2_REQUIRED',1;
DECLARE @DailyQuotaReviewed table(
 Name sysname, LineEndings varchar(4), Baseline binary(32), UpdatedCreate binary(32), UpdatedAlter binary(32),
 PRIMARY KEY(Name,LineEndings));
INSERT @DailyQuotaReviewed VALUES
 (N'AiDataAdmitV1','LF',0x77e5fa1fcbff54fd752f272bfc3e151bdd17d7e5ad4f5e1045747396f3b7e872,0xb39cceffffcf31fe207cd313cb05141e47f7488803e7186989e1d4a3c9bcce6e,0x863032421004910734d11498e79b3656348c046ad9571647e9199b39bddd51ba),
 (N'AiCimdDataAdmitV1','LF',0x3a8f1f250bbfaf5981ab7373dbeef07fe8162f58cb65162737ab88fc0434872e,0x08050a8ce9f6d231849e07a5fda486d98fc8715bc44f865620d1f5788f59101d,0x368b5fc7f13ae9dde1658b2c461aba0425c9fc1d005a6509d4d7f2f2f2f5d415),
 (N'AiExternalDataAdmitV2','LF',0x26c5362b3d801b6741b8193a555aac989b708880328f5a022dc58a1912c7f3ed,0x1b34af3e57f0cc4013706d144eb9adea9fb634c0f41fadae83a58d1e7b596fd2,0x3e0325eefce5d7af1d5ae9a053d80fde688195d7328f04615c93d84d6cdb5c74),
 (N'AiRememberedDataAdmitV1','LF',0x2bc5a7e6be5e362ce10e891a91b56433f701e779aad1d567e41481522df7f8c7,0x5c8dafcccc2f57125a2685a0027df6afde282cc97758b46eb82e85c1e69c5759,0x4155e977c18e3a45d883244c4330645c2d5194d2210f947e0bd3437f53f1030f),
 (N'AiPersistentRememberedDataAdmitV1','LF',0x953e95f22aa0a359c831a8b2c47e55b753735e1b40764f29911dc024ce8d8169,0xbae3c5ee0367733a58320ac1918923419e5c490b234828b3d892cb5f4a6ae6c2,0xd68c9675e7b6cae433a37b80f0c50f2f1275441423432f1647bb212fec14a813),
 (N'AiReserveQuotaV1','LF',0x4c8aedf778949a926fdd9705a9e042a1ce583321c54a8f85b52273e357ea0508,0x86b88e5b5ac3844f58bd68995472eeaf6ed1949f0ed18109170596893f5c6cef,0xf68af48b173d25d89dac946aaf517980579b5f15def2ea95e3bc48eb3a6fd781),
 (N'AiReserveQuotaV1','CRLF',0xd73f52950fa61ac68eacda3ffae87e5148d50384fc2e8ddb1c301f7124a64d07,0x85e40ffe244df494fbc9f871f7e5fa855776f2ffd10381451b0a12aad9d72a5e,0x25488d7a13dc3feda9e34cefde6b5370a65086f9bf7ee027c4bf263725396833);

DECLARE @DailyQuotaState table(
 Name sysname PRIMARY KEY, ObjectId int, ActualHash binary(32), LineEndings varchar(4),
 ModuleState varchar(20));
INSERT @DailyQuotaState
 SELECT n.Name,m.object_id,h.ActualHash,r.LineEndings,CASE
  WHEN m.definition IS NULL THEN 'MISSING_OR_HIDDEN'
  WHEN COALESCE(o.principal_id,s.principal_id)<>1 OR m.uses_ansi_nulls<>1 OR m.uses_quoted_identifier<>1
    OR m.execute_as_principal_id IS NOT NULL
    OR EXISTS(SELECT 1 FROM sys.crypt_properties cp WHERE cp.major_id=m.object_id) THEN 'DRIFT'
  WHEN h.ActualHash=r.Baseline THEN 'BASELINE'
  WHEN h.ActualHash IN (r.UpdatedCreate,r.UpdatedAlter) THEN 'UPDATED'
  ELSE 'DRIFT' END
 FROM (SELECT DISTINCT Name FROM @DailyQuotaReviewed) n
 LEFT JOIN sys.sql_modules m ON m.object_id=OBJECT_ID(N'dbo.'+n.Name,N'P')
 LEFT JOIN sys.objects o ON o.object_id=m.object_id LEFT JOIN sys.schemas s ON s.schema_id=o.schema_id
 CROSS APPLY(SELECT HASHBYTES('SHA2_256',m.definition) AS ActualHash) h
 LEFT JOIN @DailyQuotaReviewed r ON r.Name=n.Name AND h.ActualHash IN(r.Baseline,r.UpdatedCreate,r.UpdatedAlter);

 IF EXISTS(SELECT 1 FROM @DailyQuotaState WHERE ModuleState<>'BASELINE')
 THROW 59809,'DAILY_QUOTA_SOURCE_DEFINITION_REFUSED',1;
 DECLARE @name sysname,@id int,@sourceHash binary(32),@body nvarchar(max),@integration nvarchar(20);
 DECLARE modules CURSOR LOCAL FAST_FORWARD FOR SELECT Name,ObjectId,ActualHash FROM @DailyQuotaState ORDER BY Name;
 OPEN modules;
 FETCH NEXT FROM modules INTO @name,@id,@sourceHash;
 WHILE @@FETCH_STATUS=0
 BEGIN
  SET @body=OBJECT_DEFINITION(@id);
  IF @body IS NULL OR HASHBYTES('SHA2_256',@body)<>@sourceHash
   THROW 59809,'DAILY_QUOTA_SOURCE_DEFINITION_REFUSED',1;
  SET @integration=CASE WHEN @name=N'AiReserveQuotaV1' THEN N'@integration' ELSE N'@IntegrationId' END;
  SET @body=REPLACE(@body COLLATE Latin1_General_100_BIN2,N'COALESCE(SUM(CONVERT(int,RowCost)),0)+@cost>1000 OR',N'COALESCE(SUM(CONVERT(int,RowCost)),0)+@cost>6000 OR');
  SET @body=REPLACE(@body COLLATE Latin1_General_100_BIN2,N'COALESCE(SUM(CASE WHEN UserId=@u THEN CONVERT(int,RowCost) ELSE 0 END),0)+@cost>200 OR',N'COALESCE(SUM(CASE WHEN UserId=@u THEN CONVERT(int,RowCost) ELSE 0 END),0)+@cost>500 OR');
  SET @body=REPLACE(@body COLLATE Latin1_General_100_BIN2,N'COALESCE(SUM(CASE WHEN IntegrationId='+@integration+N' THEN CONVERT(int,RowCost) ELSE 0 END),0)+@cost>500 OR',N'COALESCE(SUM(CASE WHEN IntegrationId='+@integration+N' THEN CONVERT(int,RowCost) ELSE 0 END),0)+@cost>6000 OR');
  IF LEFT(@body,17) COLLATE Latin1_General_100_BIN2=N'CREATE PROCEDURE '
   SET @body=STUFF(@body,1,6,N'ALTER');
  EXEC sys.sp_executesql @body;
  FETCH NEXT FROM modules INTO @name,@id,@sourceHash;
 END;
 CLOSE modules;
 DEALLOCATE modules;
 IF EXISTS(SELECT 1 FROM @DailyQuotaState q JOIN @DailyQuotaReviewed r
 ON q.Name=r.Name AND q.LineEndings=r.LineEndings
 LEFT JOIN sys.sql_modules m ON m.object_id=q.ObjectId AND q.ObjectId=OBJECT_ID(N'dbo.'+q.Name,N'P')
 WHERE m.definition IS NULL OR
 HASHBYTES('SHA2_256',m.definition) NOT IN(r.UpdatedCreate,r.UpdatedAlter))
 THROW 59809,'DAILY_QUOTA_RESULT_DEFINITION_REFUSED',1;
 COMMIT TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;

SELECT 'UPDATED' AS DailyQuotaCatalogState;
