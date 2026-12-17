-- Isolated SQL Server microbenchmark. Use the network-isolated Developer container
-- described in the review, and connect to tempdb. Never run this batch in production.
IF DB_NAME() <> N'tempdb' OR CONVERT(int, SERVERPROPERTY('EngineEdition')) <> 3
    THROW 50000, 'DISPOSABLE_DEVELOPER_SQL_REQUIRED', 1;

SET NOCOUNT ON;
SET ANSI_WARNINGS ON;
SET QUOTED_IDENTIFIER ON;

CREATE TABLE #Reservations (
    Id bigint IDENTITY PRIMARY KEY, ShaleClientId int NOT NULL, UserId int NOT NULL,
    IntegrationId uniqueidentifier NOT NULL, AdmittedAt datetime2(7) NOT NULL,
    RowCost tinyint NOT NULL, Admitted bit NOT NULL, LeaseExpiresAt datetime2(7) NOT NULL,
    ReleasedAt datetime2(7) NULL
);
CREATE INDEX IX_Reservations_TenantTime ON #Reservations(ShaleClientId, AdmittedAt)
    INCLUDE (UserId, IntegrationId, RowCost, Admitted, LeaseExpiresAt, ReleasedAt);

DECLARE @now datetime2(7) = '2026-12-17T18:00:00';
DECLARE @tenant int = 7, @user int = 1, @cost int = 10;
DECLARE @integration uniqueidentifier = '00000000-0000-0000-0000-000000000001';
DECLARE @runId char(36) = CONVERT(char(36), NEWID());
DECLARE @sizes table (Total bigint PRIMARY KEY);
INSERT @sizes VALUES (1000), (10000), (50000), (100000);
DECLARE @size bigint = 0;
DECLARE @results table (
    HistoryRows bigint, RepresentativeWindowRows bigint, Executions bigint,
    MeanWorkerUs decimal(12,1), MeanElapsedUs decimal(12,1),
    MeanLogicalReads decimal(12,1), MaxGrantKb bigint, MaxUsedGrantKb bigint, IndexAccess varchar(32)
);

WHILE EXISTS (SELECT 1 FROM @sizes WHERE Total > @size)
BEGIN
    SELECT @size = MIN(Total) FROM @sizes WHERE Total > @size;
    TRUNCATE TABLE #Reservations;

    WITH Numbers AS (
        SELECT TOP (@size * 2) ROW_NUMBER() OVER (ORDER BY (SELECT NULL)) AS n
        FROM sys.all_columns a CROSS JOIN sys.all_columns b
    )
    INSERT #Reservations (ShaleClientId, UserId, IntegrationId, AdmittedAt, RowCost, Admitted, LeaseExpiresAt, ReleasedAt)
    SELECT CASE WHEN n <= @size THEN @tenant ELSE @tenant + 1 END,
           CONVERT(int, 1 + (n - 1) % 20),
           CONVERT(uniqueidentifier, CONCAT('00000000-0000-0000-0000-00000000000', 1 + (n - 1) % 3)),
           t.AtUtc, CASE WHEN n % 4 = 0 THEN 0 WHEN n % 2 = 0 THEN 1 ELSE 10 END,
           CASE WHEN n % 4 = 0 THEN 0 ELSE 1 END,
           DATEADD(second, 15, t.AtUtc), DATEADD(second, 1, t.AtUtc)
    FROM Numbers
    CROSS APPLY (VALUES (DATEADD(millisecond, CONVERT(int, -((n - 1) % @size) * 86398000 / @size), DATEADD(second, -1, @now)))) t(AtUtc);
    UPDATE STATISTICS #Reservations WITH FULLSCAN;

    DECLARE @sql nvarchar(max) = N'
/* ShaleQuotaAggregate__SIZE__ */
SELECT @admit=CASE WHEN
 COALESCE(SUM(CONVERT(int,RowCost)),0)+@cost>1000 OR
 COALESCE(SUM(CASE WHEN UserId=@u THEN CONVERT(int,RowCost) ELSE 0 END),0)+@cost>200 OR
 COALESCE(SUM(CASE WHEN IntegrationId=@i THEN CONVERT(int,RowCost) ELSE 0 END),0)+@cost>500 OR
 COUNT(CASE WHEN AdmittedAt>DATEADD(second,-60,@now) THEN 1 END)>=60 OR
 COUNT(CASE WHEN AdmittedAt>DATEADD(second,-60,@now) AND UserId=@u THEN 1 END)>=10 OR
 COUNT(CASE WHEN AdmittedAt>DATEADD(second,-60,@now) AND IntegrationId=@i THEN 1 END)>=20 OR
 COUNT(CASE WHEN Admitted=1 AND ReleasedAt IS NULL AND LeaseExpiresAt>@now THEN 1 END)>=5 OR
 COUNT(CASE WHEN Admitted=1 AND ReleasedAt IS NULL AND LeaseExpiresAt>@now AND UserId=@u THEN 1 END)>=1 OR
 COUNT(CASE WHEN Admitted=1 AND ReleasedAt IS NULL AND LeaseExpiresAt>@now AND IntegrationId=@i THEN 1 END)>=2
 THEN 0 ELSE 1 END FROM #Reservations WHERE ShaleClientId=@t AND AdmittedAt>DATEADD(hour,-24,@now);
';
    DECLARE @tag nvarchar(80) = CONCAT(N'/* ShaleQuotaAggregate', @runId, N'_', @size, N' */');
    SET @sql = REPLACE(@sql, N'/* ShaleQuotaAggregate__SIZE__ */', @tag);
    DECLARE @iteration int = 0, @admit bit;
    WHILE @iteration < 101
    BEGIN
        EXEC sys.sp_executesql @sql,
            N'@t int,@u int,@i uniqueidentifier,@now datetime2(7),@cost int,@admit bit OUTPUT',
            @tenant, @user, @integration, @now, @cost, @admit OUTPUT;
        SET @iteration += 1;
    END;

    INSERT @results
    SELECT @size, (SELECT COUNT_BIG(*) FROM #Reservations WHERE ShaleClientId=@tenant AND AdmittedAt>DATEADD(hour,-24,@now)),
           SUM(q.execution_count),
           SUM(q.total_worker_time) * 1.0 / SUM(q.execution_count),
           SUM(q.total_elapsed_time) * 1.0 / SUM(q.execution_count),
           SUM(q.total_logical_reads) * 1.0 / SUM(q.execution_count),
           MAX(q.max_grant_kb), MAX(q.max_used_grant_kb),
           MAX(p.query_plan.value('declare default element namespace "http://schemas.microsoft.com/sqlserver/2004/07/showplan"; (//RelOp[@PhysicalOp="Index Seek" or @PhysicalOp="Index Scan"]/@PhysicalOp)[1]', 'varchar(32)'))
    FROM sys.dm_exec_query_stats q
    CROSS APPLY sys.dm_exec_sql_text(q.sql_handle) s
    OUTER APPLY sys.dm_exec_query_plan(q.plan_handle) p
    WHERE CHARINDEX(@tag, s.text) > 0;
END;

IF EXISTS (SELECT 1 FROM @results WHERE Executions IS NULL OR Executions <> 101)
    THROW 50001, 'BENCHMARK_STATEMENTS_NOT_FOUND', 1;

SELECT CONVERT(varchar(40), SERVERPROPERTY('ProductVersion')) AS SqlVersion;
SELECT * FROM @results ORDER BY HistoryRows;
