-- REVIEW ONLY. The deployed PR #2026 JAR rejects changed admission definitions.
-- This block deliberately refuses execution, even when run by a database owner.
THROW 59809,'DAILY_QUOTA_PROPOSAL_REQUIRES_COORDINATED_ATTESTATION_RELEASE',1;

SET NOCOUNT ON;
SET XACT_ABORT ON;
SET LOCK_TIMEOUT 3000;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
IF DB_NAME() COLLATE Latin1_General_100_BIN2<>N'Shale'
 OR LOWER(CONVERT(sysname,SERVERPROPERTY('ServerName'))) NOT IN(N'shale',N'shale.database.windows.net')
 OR CONVERT(int,SERVERPROPERTY('EngineEdition'))<>5 OR USER_NAME()<>N'dbo'
 OR @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL
 OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 59809,'DAILY_QUOTA_TARGET_REFUSED',1;

BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @lock int;
 EXEC @lock=sys.sp_getapplock @Resource=N'AiCapabilityV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;
 IF @lock<0 THROW 59809,'DAILY_QUOTA_CAPABILITY_LOCK_REFUSED',1;

 DECLARE @reviewed table(Name sysname PRIMARY KEY, BeforeHash binary(32), AfterHash binary(32));
 INSERT @reviewed VALUES
 (N'AiDataAdmitV1',0xb39cceffffcf31fe207cd313cb05141e47f7488803e7186989e1d4a3c9bcce6e,0x77e5fa1fcbff54fd752f272bfc3e151bdd17d7e5ad4f5e1045747396f3b7e872),
 (N'AiCimdDataAdmitV1',0x08050a8ce9f6d231849e07a5fda486d98fc8715bc44f865620d1f5788f59101d,0x3a8f1f250bbfaf5981ab7373dbeef07fe8162f58cb65162737ab88fc0434872e),
 (N'AiExternalDataAdmitV2',0x1b34af3e57f0cc4013706d144eb9adea9fb634c0f41fadae83a58d1e7b596fd2,0x26c5362b3d801b6741b8193a555aac989b708880328f5a022dc58a1912c7f3ed),
 (N'AiRememberedDataAdmitV1',0x5c8dafcccc2f57125a2685a0027df6afde282cc97758b46eb82e85c1e69c5759,0x2bc5a7e6be5e362ce10e891a91b56433f701e779aad1d567e41481522df7f8c7),
 (N'AiPersistentRememberedDataAdmitV1',0xbae3c5ee0367733a58320ac1918923419e5c490b234828b3d892cb5f4a6ae6c2,0x953e95f22aa0a359c831a8b2c47e55b753735e1b40764f29911dc024ce8d8169),
 (N'AiReserveQuotaV1',0xf68af48b173d25d89dac946aaf517980579b5f15def2ea95e3bc48eb3a6fd781,0xdb0a8dbf8be0f9d52ec35b9af4f6b818684dab55896722a8eaa57459a5be300e);
 -- Validate the whole set before performing any DDL.
 IF EXISTS(SELECT 1 FROM @reviewed r
 LEFT JOIN sys.sql_modules m ON m.object_id=OBJECT_ID(N'dbo.'+r.Name,N'P')
 WHERE m.definition IS NULL OR HASHBYTES('SHA2_256',m.definition)<>r.BeforeHash
    OR m.execute_as_principal_id IS NOT NULL OR m.uses_ansi_nulls<>1 OR m.uses_quoted_identifier<>1
    OR EXISTS(SELECT 1 FROM sys.crypt_properties cp WHERE cp.major_id=m.object_id))
 THROW 59809,'DAILY_QUOTA_SOURCE_DEFINITION_REFUSED',1;
 DECLARE @name sysname,@body nvarchar(max),@integration nvarchar(20);
 DECLARE modules CURSOR LOCAL FAST_FORWARD FOR SELECT Name FROM @reviewed ORDER BY Name;
 OPEN modules;
 FETCH NEXT FROM modules INTO @name;
 WHILE @@FETCH_STATUS=0
 BEGIN
  SET @body=OBJECT_DEFINITION(OBJECT_ID(N'dbo.'+@name,N'P'));
  SET @integration=CASE WHEN @name=N'AiReserveQuotaV1' THEN N'@integration' ELSE N'@IntegrationId' END;
  SET @body=REPLACE(@body COLLATE Latin1_General_100_BIN2,N'COALESCE(SUM(CONVERT(int,RowCost)),0)+@cost>6000 OR',N'COALESCE(SUM(CONVERT(int,RowCost)),0)+@cost>1000 OR');
  SET @body=REPLACE(@body COLLATE Latin1_General_100_BIN2,N'COALESCE(SUM(CASE WHEN UserId=@u THEN CONVERT(int,RowCost) ELSE 0 END),0)+@cost>500 OR',N'COALESCE(SUM(CASE WHEN UserId=@u THEN CONVERT(int,RowCost) ELSE 0 END),0)+@cost>200 OR');
  SET @body=REPLACE(@body COLLATE Latin1_General_100_BIN2,N'COALESCE(SUM(CASE WHEN IntegrationId='+@integration+N' THEN CONVERT(int,RowCost) ELSE 0 END),0)+@cost>6000 OR',N'COALESCE(SUM(CASE WHEN IntegrationId='+@integration+N' THEN CONVERT(int,RowCost) ELSE 0 END),0)+@cost>500 OR');
  IF LEFT(@body,17) COLLATE Latin1_General_100_BIN2=N'CREATE PROCEDURE '
   SET @body=STUFF(@body,1,6,N'ALTER');
  EXEC sys.sp_executesql @body;
  FETCH NEXT FROM modules INTO @name;
 END;
 CLOSE modules;
 DEALLOCATE modules;
 IF EXISTS(SELECT 1 FROM @reviewed r
 LEFT JOIN sys.sql_modules m ON m.object_id=OBJECT_ID(N'dbo.'+r.Name,N'P')
 WHERE m.definition IS NULL OR HASHBYTES('SHA2_256',m.definition)<>r.AfterHash)
 THROW 59809,'DAILY_QUOTA_RESULT_DEFINITION_REFUSED',1;
 COMMIT TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
