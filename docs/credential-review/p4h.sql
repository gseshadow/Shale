-- P4H. Run as deployment owner in the explicitly selected database.
-- Procedures use the dbo ownership chain, never EXECUTE AS OWNER.
SET XACT_ABORT ON;
BEGIN TRANSACTION;
IF DATABASE_PRINCIPAL_ID('shale_runtime_role') IS NULL
    THROW 51100,'Restricted API role required',1;
IF ISNULL(COL_LENGTH('dbo.CalendarEvents','RowVer'),0)<>8 OR COL_LENGTH('dbo.CalendarEvents','CaseDateId') IS NULL
    OR ISNULL(COL_LENGTH('dbo.CaseDatePresentationConfigurations','RowVer'),0)<>8
    OR OBJECT_ID('dbo.CaseDatePresentationSelections','U') IS NULL
    THROW 51101,'Calendar and presentation prerequisites missing',1;

EXEC(N'CREATE OR ALTER PROCEDURE dbo.ShaleRemoveManualEvent
    @event int, @tenant int, @version binary(8)
AS
BEGIN
    SET NOCOUNT OFF;
    IF @@TRANCOUNT=0 OR NOT EXISTS (
        SELECT 1 FROM dbo.Users WITH(HOLDLOCK)
        WHERE ShaleClientId=@tenant AND ShaleClientId=TRY_CONVERT(int,SESSION_CONTEXT(N''ShaleClientId''))
          AND Id=TRY_CONVERT(int,SESSION_CONTEXT(N''PrincipalUserId''))
          AND ISNULL(is_deleted,0)=0 AND ISNULL(IsRemoved,0)=0)
        THROW 51102,''Authenticated transaction required'',1;
    DELETE FROM dbo.CalendarEvents
        WHERE CalendarEventId=@event AND ShaleClientId=@tenant AND RowVer=@version
          AND CaseDateId IS NULL AND SourceType IN (''MANUAL'',''CALENDAR_EVENT'');
    IF @@ROWCOUNT<>1 THROW 51103,''Event unavailable or stale'',1;
END');

EXEC(N'CREATE OR ALTER PROCEDURE dbo.ShaleClearDateSelections
    @tenant int, @configuration bigint, @version binary(8)
AS
BEGIN
    IF @@TRANCOUNT=0 OR NOT EXISTS (
        SELECT 1 FROM dbo.Users WITH(HOLDLOCK)
        WHERE ShaleClientId=@tenant AND ShaleClientId=TRY_CONVERT(int,SESSION_CONTEXT(N''ShaleClientId''))
          AND Id=TRY_CONVERT(int,SESSION_CONTEXT(N''PrincipalUserId''))
          AND ISNULL(is_deleted,0)=0 AND ISNULL(IsRemoved,0)=0 AND is_admin=1)
        THROW 51104,''Administrator transaction required'',1;
    IF NOT EXISTS (SELECT 1 FROM dbo.CaseDatePresentationConfigurations WITH(UPDLOCK,HOLDLOCK)
        WHERE Id=@configuration AND ShaleClientId=@tenant AND RowVer=@version)
        THROW 51105,''Configuration unavailable or stale'',1;
    DELETE FROM dbo.CaseDatePresentationSelections
        WHERE ShaleClientId=@tenant AND CaseDatePresentationConfigurationId=@configuration;
END');

GRANT EXECUTE ON OBJECT::dbo.ShaleRemoveManualEvent TO shale_runtime_role;
GRANT EXECUTE ON OBJECT::dbo.ShaleClearDateSelections TO shale_runtime_role;
COMMIT TRANSACTION;
