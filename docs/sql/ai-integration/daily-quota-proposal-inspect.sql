-- Read-only module identity evidence. Returns no definitions, data, or credentials.
SET NOCOUNT ON;
IF DB_NAME() COLLATE Latin1_General_100_BIN2<>N'Shale'
 OR LOWER(CONVERT(sysname,SERVERPROPERTY('ServerName'))) NOT IN(N'shale',N'shale.database.windows.net')
 OR CONVERT(int,SERVERPROPERTY('EngineEdition'))<>5 OR USER_NAME()<>N'dbo' OR @@TRANCOUNT<>0
 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 59809,'DAILY_QUOTA_READ_TARGET_REFUSED',1;
SELECT r.Name, CASE WHEN m.definition IS NULL THEN 'MISSING_OR_HIDDEN'
 WHEN HASHBYTES('SHA2_256',m.definition)=r.Expected THEN 'BASELINE' ELSE 'DRIFT' END AS ModuleState
FROM (VALUES
 (N'AiDataAdmitV1',0x77e5fa1fcbff54fd752f272bfc3e151bdd17d7e5ad4f5e1045747396f3b7e872),
 (N'AiCimdDataAdmitV1',0x3a8f1f250bbfaf5981ab7373dbeef07fe8162f58cb65162737ab88fc0434872e),
 (N'AiExternalDataAdmitV2',0x26c5362b3d801b6741b8193a555aac989b708880328f5a022dc58a1912c7f3ed),
 (N'AiRememberedDataAdmitV1',0x2bc5a7e6be5e362ce10e891a91b56433f701e779aad1d567e41481522df7f8c7),
 (N'AiPersistentRememberedDataAdmitV1',0x953e95f22aa0a359c831a8b2c47e55b753735e1b40764f29911dc024ce8d8169),
 (N'AiReserveQuotaV1',0xdb0a8dbf8be0f9d52ec35b9af4f6b818684dab55896722a8eaa57459a5be300e)
) r(Name,Expected)
LEFT JOIN sys.sql_modules m ON m.object_id=OBJECT_ID(N'dbo.'+r.Name,N'P')
ORDER BY r.Name;
