-- SQLCMD include for the install and rollback batches. Perform before any DDL.
-- PRODUCTION is restricted to Shale on the named Azure SQL logical server.
-- NONPRODUCTION requires an exact separate server, database and engine pin.
SET ROWCOUNT 0;
DECLARE @QuotaMode nvarchar(32)=N'$(QuotaDeploymentMode)',
        @QuotaExpectedServer nvarchar(256)=N'$(QuotaExpectedServer)',
        @QuotaExpectedDatabase nvarchar(256)=N'$(QuotaExpectedDatabase)',
        @QuotaExpectedEngine int=TRY_CONVERT(int,N'$(QuotaExpectedEngineEdition)'),
        @QuotaActualServer sysname=CONVERT(sysname,SERVERPROPERTY('ServerName')),
        @QuotaActualDatabase sysname=DB_NAME(),
        @QuotaActualEngine int=CONVERT(int,SERVERPROPERTY('EngineEdition'));

IF USER_NAME()<>N'dbo' OR @@TRANCOUNT<>0 OR (2 & @@OPTIONS)<>0
   OR @QuotaActualServer IS NULL OR @QuotaActualDatabase IS NULL OR @QuotaActualEngine IS NULL
   OR @QuotaExpectedEngine IS NULL OR @QuotaExpectedEngine<>@QuotaActualEngine
   OR DATALENGTH(@QuotaExpectedServer)<>DATALENGTH(@QuotaActualServer)
   OR DATALENGTH(@QuotaExpectedDatabase)<>DATALENGTH(@QuotaActualDatabase)
   OR @QuotaExpectedServer COLLATE Latin1_General_100_BIN2<>@QuotaActualServer COLLATE Latin1_General_100_BIN2
   OR @QuotaExpectedDatabase COLLATE Latin1_General_100_BIN2<>@QuotaActualDatabase COLLATE Latin1_General_100_BIN2
   OR NOT (
       (DATALENGTH(@QuotaMode)=20 AND @QuotaMode COLLATE Latin1_General_100_BIN2=N'PRODUCTION'
        AND @QuotaActualEngine=5 AND DATALENGTH(@QuotaActualDatabase)=10
        AND @QuotaActualDatabase COLLATE Latin1_General_100_BIN2=N'Shale'
        AND LOWER(@QuotaActualServer) IN(N'shale',N'shale.database.windows.net'))
       OR
       (DATALENGTH(@QuotaMode)=26 AND @QuotaMode COLLATE Latin1_General_100_BIN2=N'NONPRODUCTION'
        AND @QuotaActualEngine IN(3,5)
        AND LOWER(@QuotaActualServer) NOT IN(N'shale',N'shale.database.windows.net'))
   )
    THROW 50000,'QUOTA_DIAGNOSTIC_DEPLOYMENT_TARGET_REFUSED',1;
