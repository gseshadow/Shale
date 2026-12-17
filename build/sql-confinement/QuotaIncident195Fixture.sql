-- Disposable synthetic fixture only. Run through the verified isolated-container test runner.
-- Evidence columns and constraints mirror the reviewed source without unrelated foreign keys.
CREATE DATABASE QuotaIncidentQual;
GO
USE QuotaIncidentQual;
GO
CREATE SCHEMA sec;
GO
CREATE ROLE ShaleAdmins;
GO
CREATE TABLE dbo.AiQuotaReservation(
 Id bigint IDENTITY CONSTRAINT PK_AiQuotaReservation PRIMARY KEY, ShaleClientId int NOT NULL, IntegrationId uniqueidentifier NOT NULL, UserId int NOT NULL,
 GrantId uniqueidentifier NOT NULL, SessionId uniqueidentifier NOT NULL, InvocationId uniqueidentifier NOT NULL CONSTRAINT UQ_AiQuotaReservation_01 UNIQUE,
 Operation varchar(16) NOT NULL CONSTRAINT CK_AiQuotaReservation_01 CHECK(Operation IN('SEARCH','OVERVIEW')), RowCost tinyint NOT NULL,
 Admitted bit NOT NULL, AdmittedAt datetime2(7) NOT NULL CONSTRAINT DF_AiQuotaReservation_01 DEFAULT(SYSUTCDATETIME()), LeaseExpiresAt datetime2(7) NOT NULL,
 ReleasedAt datetime2(7) NULL,
 CONSTRAINT CK_AiQuotaReservation_02 CHECK((Admitted=0 AND RowCost=0) OR (Admitted=1 AND ((Operation='SEARCH' AND RowCost=10) OR (Operation='OVERVIEW' AND RowCost=1)))),
 CONSTRAINT CK_AiQuotaReservation_03 CHECK(LeaseExpiresAt>=AdmittedAt AND LeaseExpiresAt<=DATEADD(second,15,AdmittedAt))
);
CREATE TABLE dbo.IntegrationAccessAuditLog (
 Id bigint IDENTITY NOT NULL CONSTRAINT PK_IntegrationAccessAudit PRIMARY KEY,
 ShaleClientId int NOT NULL, InvocationId uniqueidentifier NOT NULL, CorrelationId uniqueidentifier NOT NULL,
 UserId int NOT NULL, IntegrationId uniqueidentifier NOT NULL, GrantId uniqueidentifier NOT NULL, SessionId uniqueidentifier NOT NULL,
 ClientId varchar(64) COLLATE Latin1_General_100_BIN2 NOT NULL,
 OccurredAt datetime2(7) NOT NULL CONSTRAINT DF_IntegrationAccess_Time DEFAULT SYSUTCDATETIME(),
 Source varchar(3) COLLATE Latin1_General_100_BIN2 NOT NULL CONSTRAINT CK_IntegrationAccess_Source CHECK(Source='MCP'),
 Contract varchar(12) COLLATE Latin1_General_100_BIN2 NOT NULL CONSTRAINT CK_IntegrationAccess_Contract CHECK(Contract='case-read-v1'),
 Tool varchar(20) COLLATE Latin1_General_100_BIN2 NOT NULL,
 Operation varchar(28) COLLATE Latin1_General_100_BIN2 NOT NULL,
 Outcome varchar(14) COLLATE Latin1_General_100_BIN2 NOT NULL CONSTRAINT CK_IntegrationAccess_Outcome CHECK(Outcome IN('ALLOWED_READ','DENIED','INVALID_INPUT','UNAVAILABLE','THROTTLED','CANCELLED')),
 Reason varchar(20) COLLATE Latin1_General_100_BIN2 NOT NULL CONSTRAINT CK_IntegrationAccess_Reason CHECK(Reason IN('NONE','AUTHORITY','INPUT','READ','AUDIT','COMMIT','CLOSE','SERIALIZATION','OVERSIZED','DEADLINE','QUOTA','CANCELLED','CASE_UNAVAILABLE')),
 Stage varchar(8) COLLATE Latin1_General_100_BIN2 NOT NULL CONSTRAINT CK_IntegrationAccess_Stage CHECK(Stage IN('READ','TERMINAL')),
 ReturnedCount tinyint NOT NULL CONSTRAINT CK_IntegrationAccess_Count CHECK(ReturnedCount BETWEEN 0 AND 10),
 SearchPage tinyint NULL, SearchSize tinyint NULL,
 CONSTRAINT CK_IntegrationAccess_ExactEnums CHECK(DATALENGTH(Tool)=LEN(Tool) AND DATALENGTH(Operation)=LEN(Operation) AND DATALENGTH(Outcome)=LEN(Outcome) AND DATALENGTH(Reason)=LEN(Reason) AND DATALENGTH(Stage)=LEN(Stage)),
 CONSTRAINT UQ_IntegrationAccess_Stage UNIQUE(InvocationId,Stage),
 CONSTRAINT UQ_IntegrationAccess_Tenant UNIQUE(ShaleClientId,Id),
 CONSTRAINT CK_IntegrationAccess_Mapping CHECK((Tool='search_cases' AND Operation='SEARCH_MINIMIZED_CASES') OR (Tool='get_case_overview' AND Operation='READ_MINIMIZED_CASE_OVERVIEW') OR (Tool='UNSUPPORTED_TOOL' AND Operation='UNSUPPORTED')),
 CONSTRAINT CK_IntegrationAccess_Page CHECK((Tool='search_cases' AND SearchSize IS NOT NULL AND SearchSize=10 AND ((SearchPage IS NOT NULL AND SearchPage BETWEEN 0 AND 9) OR (SearchPage IS NULL AND Outcome<>'ALLOWED_READ'))) OR (Tool<>'search_cases' AND SearchPage IS NULL AND SearchSize IS NULL)),
 CONSTRAINT CK_IntegrationAccess_Success CHECK((Outcome='ALLOWED_READ' AND Reason='NONE' AND Stage='READ' AND Tool<>'UNSUPPORTED_TOOL' AND (Tool='search_cases' OR ReturnedCount=1)) OR (Outcome<>'ALLOWED_READ' AND Reason<>'NONE' AND ReturnedCount=0))
);
CREATE TABLE dbo.AiRememberedInvocationV1(
 InvocationId uniqueidentifier NOT NULL PRIMARY KEY, CorrelationId uniqueidentifier NOT NULL,
 ShaleClientId int NOT NULL,UserId int NOT NULL,IntegrationId uniqueidentifier NOT NULL,GrantId uniqueidentifier NOT NULL,SessionId uniqueidentifier NOT NULL,AccessCredentialId bigint NOT NULL,
 ClientId varchar(64) COLLATE Latin1_General_100_BIN2 NOT NULL,KeyId uniqueidentifier NULL,
 Issuer nvarchar(256) COLLATE Latin1_General_100_BIN2 NOT NULL,Resource nvarchar(256) COLLATE Latin1_General_100_BIN2 NOT NULL,
 ScopeMask tinyint NOT NULL CHECK(ScopeMask BETWEEN 1 AND 3),CapabilityRevision bigint NOT NULL,PolicyRevision bigint NOT NULL,IntegrationRevision bigint NOT NULL,GrantRevision bigint NOT NULL,
 AdmittedAt datetime2(7) NOT NULL,DeadlineUtc datetime2(7) NOT NULL,HistoricalOnly bit NOT NULL,
 Operation tinyint NULL CHECK(Operation IN(1,2)),SearchPage int NULL CHECK(SearchPage BETWEEN 0 AND 9),RequestedCaseId int NULL CHECK(RequestedCaseId>0),
 DispatchClaimed bit NOT NULL DEFAULT(0),ReadFailed bit NOT NULL DEFAULT(0),ReadEventId bigint NULL,HandoffConsumed bit NOT NULL DEFAULT(0)
);
CREATE TABLE dbo.AiCaseDataInvocation(
 InvocationId uniqueidentifier NOT NULL PRIMARY KEY, CorrelationId uniqueidentifier NOT NULL,
 ShaleClientId int NOT NULL,UserId int NOT NULL,IntegrationId uniqueidentifier NOT NULL,GrantId uniqueidentifier NOT NULL,SessionId uniqueidentifier NOT NULL,AccessCredentialId bigint NOT NULL,
 ClientId varchar(64) COLLATE Latin1_General_100_BIN2 NOT NULL,KeyId uniqueidentifier NULL,
 Issuer nvarchar(256) COLLATE Latin1_General_100_BIN2 NOT NULL,Resource nvarchar(256) COLLATE Latin1_General_100_BIN2 NOT NULL,
 ScopeMask tinyint NOT NULL CHECK(ScopeMask BETWEEN 1 AND 3),CapabilityRevision bigint NOT NULL,PolicyRevision bigint NOT NULL,IntegrationRevision bigint NOT NULL,GrantRevision bigint NOT NULL,
 AdmittedAt datetime2(7) NOT NULL,DeadlineUtc datetime2(7) NOT NULL,HistoricalOnly bit NOT NULL,
 Operation tinyint NULL CHECK(Operation IN(1,2)),SearchPage int NULL CHECK(SearchPage BETWEEN 0 AND 9),RequestedCaseId int NULL CHECK(RequestedCaseId>0),
 DispatchClaimed bit NOT NULL DEFAULT(0),ReadFailed bit NOT NULL DEFAULT(0),ReadEventId bigint NULL,HandoffConsumed bit NOT NULL DEFAULT(0)
);
CREATE TABLE dbo.AiCimdInvocationV1(
 InvocationId uniqueidentifier NOT NULL PRIMARY KEY, CorrelationId uniqueidentifier NOT NULL,
 ShaleClientId int NOT NULL,UserId int NOT NULL,IntegrationId uniqueidentifier NOT NULL,GrantId uniqueidentifier NOT NULL,SessionId uniqueidentifier NOT NULL,AccessCredentialId bigint NOT NULL,
 ClientId varchar(64) COLLATE Latin1_General_100_BIN2 NOT NULL,KeyId uniqueidentifier NULL,
 Issuer nvarchar(256) COLLATE Latin1_General_100_BIN2 NOT NULL,Resource nvarchar(256) COLLATE Latin1_General_100_BIN2 NOT NULL,
 ScopeMask tinyint NOT NULL CHECK(ScopeMask BETWEEN 1 AND 3),CapabilityRevision bigint NOT NULL,PolicyRevision bigint NOT NULL,IntegrationRevision bigint NOT NULL,GrantRevision bigint NOT NULL,
 AdmittedAt datetime2(7) NOT NULL,DeadlineUtc datetime2(7) NOT NULL,HistoricalOnly bit NOT NULL,
 Operation tinyint NULL CHECK(Operation IN(1,2)),SearchPage int NULL CHECK(SearchPage BETWEEN 0 AND 9),RequestedCaseId int NULL CHECK(RequestedCaseId>0),
 DispatchClaimed bit NOT NULL DEFAULT(0),ReadFailed bit NOT NULL DEFAULT(0),ReadEventId bigint NULL,HandoffConsumed bit NOT NULL DEFAULT(0)
);
CREATE TABLE dbo.AiRememberedUseV1(
 ShaleClientId int NOT NULL, InvocationId uniqueidentifier NOT NULL, ConnectionId uniqueidentifier NOT NULL,
 UsedAt datetime2(7) NOT NULL,
 CONSTRAINT PK_AiRememberedUseV1 PRIMARY KEY(InvocationId)
);
CREATE INDEX IX_AiQuotaReservation_TenantTime ON dbo.AiQuotaReservation(ShaleClientId,AdmittedAt)
 INCLUDE(UserId,IntegrationId,RowCost,Admitted,LeaseExpiresAt,ReleasedAt);
GO
CREATE FUNCTION sec.fn_FilterByTenant(@tenant int) RETURNS TABLE WITH SCHEMABINDING AS RETURN
 SELECT 1 AS allowed WHERE USER_NAME()=N'dbo' OR IS_MEMBER(N'ShaleAdmins')=1 OR @tenant=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId'));
GO
CREATE SECURITY POLICY sec.TenantFilter
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiQuotaReservation,
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.IntegrationAccessAuditLog,
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedInvocationV1,
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiCaseDataInvocation,
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiCimdInvocationV1,
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedUseV1
 WITH (STATE=ON);
GO
CREATE USER quotaReader WITHOUT LOGIN;
CREATE USER quotaDenied WITHOUT LOGIN;
GRANT VIEW DEFINITION TO quotaReader;
GRANT VIEW DEFINITION TO quotaDenied;
GRANT SELECT ON dbo.AiQuotaReservation TO quotaReader;
GRANT SELECT ON dbo.AiQuotaReservation TO quotaDenied;
GRANT SELECT ON dbo.IntegrationAccessAuditLog TO quotaReader;
GRANT SELECT ON dbo.IntegrationAccessAuditLog TO quotaDenied;
GRANT SELECT ON dbo.AiRememberedInvocationV1 TO quotaReader;
GRANT SELECT ON dbo.AiRememberedInvocationV1 TO quotaDenied;
GRANT SELECT ON dbo.AiCaseDataInvocation TO quotaReader;
GRANT SELECT ON dbo.AiCaseDataInvocation TO quotaDenied;
GRANT SELECT ON dbo.AiCimdInvocationV1 TO quotaReader;
GRANT SELECT ON dbo.AiCimdInvocationV1 TO quotaDenied;
GRANT SELECT ON dbo.AiRememberedUseV1 TO quotaReader;
GRANT SELECT ON dbo.AiRememberedUseV1 TO quotaDenied;
DENY SELECT ON dbo.AiQuotaReservation TO quotaDenied;
DECLARE @end datetime2(7)='2026-12-17T19:02:36.1833530', @tenant int=71, @actor int=72;
DECLARE @integration uniqueidentifier='a0000000-0000-4000-8000-000000000001';
DECLARE @other uniqueidentifier='a0000000-0000-4000-8000-000000000002';
DECLARE @grant uniqueidentifier=NEWID(), @session uniqueidentifier=NEWID();
DECLARE @r uniqueidentifier=NEWID(), @p uniqueidentifier=NEWID(), @c uniqueidentifier=NEWID(), @rd uniqueidentifier=NEWID(),
 @bad uniqueidentifier=NEWID(), @term uniqueidentifier=NEWID(), @corr uniqueidentifier=NEWID(), @auditId bigint, @noUseId bigint;

WITH n AS (SELECT 1 AS i UNION ALL SELECT i+1 FROM n WHERE i<24)
INSERT dbo.AiQuotaReservation (ShaleClientId,UserId,IntegrationId,GrantId,SessionId,InvocationId,Operation,Admitted,RowCost,AdmittedAt,LeaseExpiresAt)
SELECT @tenant,@actor,@integration,@grant,@session,CASE i WHEN 1 THEN @r WHEN 2 THEN @p WHEN 3 THEN @rd WHEN 20 THEN @c ELSE NEWID() END,
 CASE WHEN i<=19 THEN 'SEARCH' ELSE 'OVERVIEW' END,1,CASE WHEN i<=19 THEN 10 ELSE 1 END,
 DATEADD(minute,-i*20,@end),DATEADD(minute,-i*20,@end) FROM n;

INSERT dbo.AiQuotaReservation (ShaleClientId,UserId,IntegrationId,GrantId,SessionId,InvocationId,Operation,Admitted,RowCost,AdmittedAt,LeaseExpiresAt)
VALUES (@tenant,@actor,@other,@grant,@session,@bad,'SEARCH',0,0,DATEADD(minute,-5,@end),DATEADD(minute,-5,@end)),
 (@tenant,@actor,@other,@grant,@session,@term,'SEARCH',0,0,DATEADD(minute,-6,@end),DATEADD(minute,-6,@end)),
 (@tenant,@actor,@integration,@grant,@session,NEWID(),'SEARCH',0,0,@end,@end),
 (@tenant,@actor,@integration,@grant,@session,NEWID(),'SEARCH',1,10,DATEADD(hour,-24,@end),DATEADD(hour,-24,@end)),
 (@tenant,@actor,@integration,@grant,@session,NEWID(),'SEARCH',1,10,DATEADD(second,1,@end),DATEADD(second,1,@end)),
 (@tenant,@actor+1,@integration,@grant,@session,NEWID(),'SEARCH',1,10,DATEADD(minute,-1,@end),DATEADD(minute,-1,@end)),
 (@tenant+1,@actor,@integration,@grant,@session,NEWID(),'SEARCH',1,10,DATEADD(minute,-1,@end),DATEADD(minute,-1,@end));

INSERT dbo.IntegrationAccessAuditLog
(ShaleClientId,InvocationId,CorrelationId,UserId,IntegrationId,GrantId,SessionId,ClientId,Source,Contract,Tool,Operation,Outcome,Reason,Stage,ReturnedCount,SearchPage,SearchSize)
VALUES
(@tenant,@r,@corr,@actor,@integration,@grant,@session,'fixture','MCP','case-read-v1','search_cases','SEARCH_MINIMIZED_CASES','ALLOWED_READ','NONE','READ',0,0,10);
SET @auditId=SCOPE_IDENTITY();
INSERT dbo.IntegrationAccessAuditLog
(ShaleClientId,InvocationId,CorrelationId,UserId,IntegrationId,GrantId,SessionId,ClientId,Source,Contract,Tool,Operation,Outcome,Reason,Stage,ReturnedCount,SearchPage,SearchSize)
VALUES
(@tenant,@rd,@corr,@actor,@integration,@grant,@session,'fixture','MCP','case-read-v1','search_cases','SEARCH_MINIMIZED_CASES','ALLOWED_READ','NONE','READ',1,0,10);
SET @noUseId=SCOPE_IDENTITY();
INSERT dbo.IntegrationAccessAuditLog
(ShaleClientId,InvocationId,CorrelationId,UserId,IntegrationId,GrantId,SessionId,ClientId,Source,Contract,Tool,Operation,Outcome,Reason,Stage,ReturnedCount,SearchPage,SearchSize)
VALUES
(@tenant,@r,@corr,@actor,@integration,@grant,@session,'fixture','MCP','case-read-v1','search_cases','SEARCH_MINIMIZED_CASES','UNAVAILABLE','DEADLINE','TERMINAL',0,0,10),
(@tenant,@bad,@corr,@actor,@other,@grant,@session,'fixture','MCP','case-read-v1','search_cases','SEARCH_MINIMIZED_CASES','INVALID_INPUT','INPUT','READ',0,NULL,10),
(@tenant,@term,@corr,@actor,@other,@grant,@session,'fixture','MCP','case-read-v1','search_cases','SEARCH_MINIMIZED_CASES','THROTTLED','QUOTA','READ',0,0,10);

INSERT dbo.AiRememberedInvocationV1(InvocationId,CorrelationId,ShaleClientId,UserId,IntegrationId,GrantId,SessionId,AccessCredentialId,ClientId,Issuer,Resource,ScopeMask,CapabilityRevision,PolicyRevision,IntegrationRevision,GrantRevision,AdmittedAt,DeadlineUtc,HistoricalOnly,Operation,ReadEventId,HandoffConsumed)
VALUES (@r,@corr,@tenant,@actor,@integration,@grant,@session,1,'fixture',N'https://fixture.invalid',N'https://fixture.invalid/mcp',3,1,1,1,1,DATEADD(minute,-60,@end),@end,0,1,@auditId,1);
INSERT dbo.AiRememberedInvocationV1(InvocationId,CorrelationId,ShaleClientId,UserId,IntegrationId,GrantId,SessionId,AccessCredentialId,ClientId,Issuer,Resource,ScopeMask,CapabilityRevision,PolicyRevision,IntegrationRevision,GrantRevision,AdmittedAt,DeadlineUtc,HistoricalOnly,Operation,ReadEventId,HandoffConsumed)
VALUES (@rd,@corr,@tenant,@actor,@integration,@grant,@session,1,'fixture',N'https://fixture.invalid',N'https://fixture.invalid/mcp',3,1,1,1,1,DATEADD(minute,-60,@end),@end,0,1,@noUseId,1);
INSERT dbo.AiCaseDataInvocation(InvocationId,CorrelationId,ShaleClientId,UserId,IntegrationId,GrantId,SessionId,AccessCredentialId,ClientId,Issuer,Resource,ScopeMask,CapabilityRevision,PolicyRevision,IntegrationRevision,GrantRevision,AdmittedAt,DeadlineUtc,HistoricalOnly,Operation,ReadEventId,HandoffConsumed)
VALUES (@p,@corr,@tenant,@actor,@integration,@grant,@session,1,'fixture',N'https://fixture.invalid',N'https://fixture.invalid/mcp',3,1,1,1,1,DATEADD(minute,-60,@end),@end,0,1,NULL,0);
INSERT dbo.AiCimdInvocationV1(InvocationId,CorrelationId,ShaleClientId,UserId,IntegrationId,GrantId,SessionId,AccessCredentialId,ClientId,Issuer,Resource,ScopeMask,CapabilityRevision,PolicyRevision,IntegrationRevision,GrantRevision,AdmittedAt,DeadlineUtc,HistoricalOnly,Operation,ReadEventId,HandoffConsumed)
VALUES (@c,@corr,@tenant,@actor,@integration,@grant,@session,1,'fixture',N'https://fixture.invalid',N'https://fixture.invalid/mcp',3,1,1,1,1,DATEADD(minute,-60,@end),@end,0,2,NULL,0);
INSERT dbo.AiRememberedUseV1 (ShaleClientId,InvocationId,ConnectionId,UsedAt) VALUES(@tenant,@r,NEWID(),@end);
GO

CREATE TABLE dbo.Users(ShaleClientId int NOT NULL, Id int NOT NULL, PRIMARY KEY(ShaleClientId,Id));
INSERT dbo.Users VALUES(71,72),(71,73),(72,72);
CREATE MASTER KEY ENCRYPTION BY PASSWORD='Fixture-Master-Q71!';
CREATE LOGIN fixtureOp WITH PASSWORD='Fixture-Operator-Q71!';
CREATE LOGIN fixtureWrong WITH PASSWORD='Fixture-Wrong-Q71!';
CREATE LOGIN fixtureApprover WITH PASSWORD='Fixture-Approver-Q71!';
CREATE USER fixtureOp FOR LOGIN fixtureOp;
CREATE USER fixtureWrong FOR LOGIN fixtureWrong;
CREATE USER fixtureApprover FOR LOGIN fixtureApprover;
GO
INSERT dbo.IntegrationAccessAuditLog
    (ShaleClientId,InvocationId,CorrelationId,UserId,IntegrationId,GrantId,SessionId,ClientId,Source,Contract,Tool,Operation,Outcome,Reason,Stage,ReturnedCount,SearchPage,SearchSize)
SELECT ShaleClientId,InvocationId,NEWID(),UserId,IntegrationId,GrantId,SessionId,'fixture','MCP','case-read-v1',
       'search_cases','SEARCH_MINIMIZED_CASES','THROTTLED','QUOTA','READ',0,0,10
FROM dbo.AiQuotaReservation
WHERE ShaleClientId=71 AND UserId=72 AND AdmittedAt='2026-12-17T19:02:36.1833530'
  AND Operation='SEARCH' AND Admitted=0 AND RowCost=0;
