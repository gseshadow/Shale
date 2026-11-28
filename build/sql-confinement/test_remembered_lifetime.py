"""Private lifetime core: source safeguards plus real SQL Server behavioral fixtures.
--emit-sql emits a disposable test database batch. The test-only clock replacement is never shipped.
This is NOT full OAuth/native installation acceptance.
"""
import argparse
import hashlib
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "build/sql-confinement/remembered-v1-lifetime.sql"
FROZEN = [ROOT / "docs/sql/ai-integration/phase3b8-confinement.sql",
          ROOT / "docs/sql/ai-integration/universal-pr4a-proof.sql",
          ROOT / "docs/sql/ai-integration/universal-pr4b-oauth.sql",
          ROOT / "docs/sql/ai-integration/universal-pr-c1-external-v2.sql"]

class LifetimeSourceTest(unittest.TestCase):
    def test_component_cannot_enable_or_grant_itself(self):
        sql = SOURCE.read_text()
        self.assertNotRegex(sql, r"(?im)^\s*(?:GRANT|CREATE USER|CREATE LOGIN|ALTER ROLE|ALTER PROCEDURE)\b")
        self.assertNotRegex(sql, r"(?i)(?:INSERT|UPDATE|DELETE).*dbo\.(?:AiProductCapability|TenantAiIntegrationPolicy|Ai.*Receipt)")
        self.assertEqual(2, sql.count("CREATE PROCEDURE dbo."))
        self.assertNotIn("@Now", sql)
        self.assertEqual(1, sql.count("SYSUTCDATETIME()"))

    def test_all_new_tables_are_strict_tenant_owned(self):
        sql = SOURCE.read_text()
        for name in ("AiRememberedConnectionV1", "AiRememberedLeafV1", "AiRememberedUseV1"):
            self.assertEqual(3, sql.count("ON dbo." + name), name + " needs FILTER plus two BLOCK predicates")
        self.assertNotIn("FilterByTenantOrGlobal", sql)

    def test_frozen_artifacts_are_not_generation_outputs(self):
        before = {p: hashlib.sha256(p.read_bytes()).hexdigest() for p in FROZEN}
        build_sql()
        self.assertEqual(before, {p: hashlib.sha256(p.read_bytes()).hexdigest() for p in FROZEN})


def build_sql(extra_source="", extra_schema="", extra_reset=""):
    # Minimum verified dependency columns/keys only; full frozen migrations are a separate gate.
    prefix = r"""CREATE DATABASE RememberedLifetimeFixture;
GO
USE RememberedLifetimeFixture;
GO
CREATE SCHEMA sec;
GO
CREATE FUNCTION sec.fn_FilterByTenant(@t int) RETURNS TABLE WITH SCHEMABINDING AS
RETURN SELECT 1 AllowRow WHERE @t=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId'));
GO
CREATE TABLE dbo.Users(ShaleClientId int NOT NULL,Id int NOT NULL,PRIMARY KEY(ShaleClientId,Id));
GO
CREATE SECURITY POLICY sec.TenantFilter ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.Users WITH(STATE=ON);
CREATE TABLE dbo.AiCimdFamilyV1(ShaleClientId int NOT NULL,SessionId uniqueidentifier NOT NULL,GrantId uniqueidentifier NOT NULL,IntegrationId uniqueidentifier NOT NULL,UserId int NOT NULL,PRIMARY KEY(ShaleClientId,SessionId),UNIQUE(ShaleClientId,SessionId,GrantId,IntegrationId,UserId),ExternalClientId nvarchar(2048),Issuer nvarchar(256),Resource nvarchar(256),WebSessionId uniqueidentifier,ConsumedAt datetime2(7),DeniedAt datetime2(7) NULL);
CREATE TABLE dbo.AiDelegatedSession(ShaleClientId int NOT NULL,SessionId uniqueidentifier NOT NULL,GrantId uniqueidentifier NOT NULL,IntegrationId uniqueidentifier NOT NULL,UserId int NOT NULL,RevokedAt datetime2(7) NULL,RevocationReason varchar(16) NULL,ScopeMask tinyint,ExpiresAt datetime2(7),CapabilityRevision bigint DEFAULT(1),PRIMARY KEY(ShaleClientId,SessionId,GrantId,IntegrationId,UserId));
CREATE TABLE dbo.UserSessions(Id bigint IDENTITY,ShaleClientId int,UserId int,SessionId uniqueidentifier UNIQUE,ClientType varchar(16),ApplicationInstanceId bigint NULL,RevokedAt datetime2(7) NULL,ExpiresAt datetime2(7),UpdatedAt datetime2(7),RevocationReason varchar(32),CurrentAccessJti uniqueidentifier,IssuedAt datetime2(7),CreatedAt datetime2(7));
CREATE TABLE dbo.AiRememberedInvocationV1(InvocationId uniqueidentifier PRIMARY KEY,CorrelationId uniqueidentifier,ShaleClientId int,UserId int,IntegrationId uniqueidentifier,GrantId uniqueidentifier,SessionId uniqueidentifier,HistoricalOnly bit,DispatchClaimed bit,ReadFailed bit,HandoffConsumed bit,Operation tinyint,ScopeMask tinyint,ReadEventId bigint,DeadlineUtc datetime2(7));
CREATE TABLE dbo.IntegrationAccessAuditLog(Id bigint,InvocationId uniqueidentifier,CorrelationId uniqueidentifier,ShaleClientId int,UserId int,IntegrationId uniqueidentifier,GrantId uniqueidentifier,SessionId uniqueidentifier,Stage varchar(20),Outcome varchar(20),Tool varchar(20));
CREATE TABLE dbo.AiQuotaReservation(InvocationId uniqueidentifier,ShaleClientId int,UserId int,IntegrationId uniqueidentifier,GrantId uniqueidentifier,SessionId uniqueidentifier,Admitted bit,ReleasedAt datetime2(7),RowCost int);
CREATE TABLE dbo.AiDelegationGrant(Id bigint NOT NULL PRIMARY KEY,ShaleClientId int,UserId int,IntegrationId uniqueidentifier,GrantId uniqueidentifier,RevokedAt datetime2(7) NULL,RevokedByUserId int NULL,RevocationReason varchar(16) NULL,ScopeMask tinyint,ConsentedAt datetime2(7),ExpiresAt datetime2(7));
CREATE TABLE dbo.AiCimdCredentialV1(ShaleClientId int,SessionId uniqueidentifier,GrantId uniqueidentifier,IntegrationId uniqueidentifier,UserId int,RevokedAt datetime2(7) NULL);
CREATE TABLE dbo.EntityActionAuditLog(Id bigint IDENTITY,ShaleClientId int,ActorUserId int,EntityType varchar(64),EntityId bigint,Action varchar(64),CorrelationId uniqueidentifier,Source varchar(64),Metadata nvarchar(1000));
CREATE TABLE dbo.AiRememberedAccessV1(ShaleClientId int,SessionId uniqueidentifier,GrantId uniqueidentifier,IntegrationId uniqueidentifier,UserId int,RevokedAt datetime2(7) NULL);
CREATE TABLE dbo.TestAuditState(FailWrites bit);INSERT dbo.TestAuditState VALUES(0);
CREATE TABLE dbo.TestClock(UtcNow datetime2(7));
INSERT dbo.TestClock VALUES('2026-11-23T12:00:00');
GO
CREATE FUNCTION dbo.TestUtc() RETURNS datetime2(7) AS BEGIN RETURN(SELECT UtcNow FROM dbo.TestClock); END;
GO
"""
    candidate = SOURCE.read_text().replace("SYSUTCDATETIME()", "dbo.TestUtc()")
    suffix = r"""
GO
CREATE PROCEDURE dbo.ResetFixture AS BEGIN
 EXEC sys.sp_set_session_context N'ShaleClientId',7;
 EXEC sys.sp_set_session_context N'PrincipalUserId',71;
 IF OBJECT_ID(N'dbo.AiRememberedRefreshV1') IS NOT NULL EXEC(N'DELETE dbo.AiRememberedRefreshV1;');
 DELETE dbo.EntityActionAuditLog;UPDATE dbo.TestAuditState SET FailWrites=0;
 DELETE dbo.AiRememberedAccessV1;DELETE dbo.AiCimdCredentialV1;DELETE dbo.AiDelegationGrant;
 DELETE dbo.AiRememberedUseV1;DELETE dbo.AiRememberedLeafV1;DELETE dbo.AiRememberedConnectionV1;
 DELETE dbo.AiRememberedInvocationV1;DELETE dbo.IntegrationAccessAuditLog;DELETE dbo.AiQuotaReservation;
 DELETE dbo.UserSessions;DELETE dbo.AiCimdFamilyV1;DELETE dbo.AiDelegatedSession;DELETE dbo.Users;
 UPDATE dbo.TestClock SET UtcNow='2026-11-23T12:00:00';
 DECLARE @now datetime2(7)=dbo.TestUtc(),@origin uniqueidentifier='00000000-0000-0000-0000-000000000001',
 @anchor uniqueidentifier='00000000-0000-0000-0000-000000000002',@leaf uniqueidentifier='00000000-0000-0000-0000-000000000003',
 @root uniqueidentifier='00000000-0000-0000-0000-000000000004',@integration uniqueidentifier='00000000-0000-0000-0000-000000000005',
 @grant uniqueidentifier='00000000-0000-0000-0000-000000000006',@inv uniqueidentifier='00000000-0000-0000-0000-000000000007',
 @cor uniqueidentifier='00000000-0000-0000-0000-000000000008';
 INSERT dbo.Users(ShaleClientId,Id) VALUES(7,71);
 INSERT dbo.AiCimdFamilyV1(ShaleClientId,SessionId,GrantId,IntegrationId,UserId,ExternalClientId,Issuer,Resource,WebSessionId,ConsumedAt,DeniedAt) VALUES(7,@origin,@grant,@integration,71,N'https://client.test/mcp',N'https://api.fixture.test',N'https://api.fixture.test/mcp',@origin,@now,NULL);
 INSERT dbo.AiDelegationGrant(Id,ShaleClientId,UserId,IntegrationId,GrantId,ScopeMask,ConsentedAt,ExpiresAt) VALUES(9,7,71,@integration,@grant,3,DATEADD(day,-29,@now),DATEADD(hour,1,DATEADD(day,-29,@now)));
 INSERT dbo.UserSessions(ShaleClientId,UserId,SessionId,ClientType,RevokedAt,ExpiresAt) VALUES
 (7,71,@origin,'WEB',NULL,DATEADD(day,1,@now)),(7,71,@anchor,'DESKTOP',NULL,DATEADD(day,1,@now));
 INSERT dbo.AiDelegatedSession(ShaleClientId,SessionId,GrantId,IntegrationId,UserId,ScopeMask,ExpiresAt) VALUES(7,@leaf,@grant,@integration,71,3,DATEADD(hour,1,@now));
 INSERT dbo.AiDelegatedSession(ShaleClientId,SessionId,GrantId,IntegrationId,UserId,ScopeMask,ExpiresAt) VALUES(7,@origin,@grant,@integration,71,3,DATEADD(hour,1,DATEADD(day,-29,@now)));
 INSERT dbo.AiCimdCredentialV1(ShaleClientId,SessionId,GrantId,IntegrationId,UserId) VALUES(7,@leaf,@grant,@integration,71);
 INSERT dbo.AiRememberedConnectionV1(ShaleClientId,ConnectionId,UserId,IntegrationId,ScopeMask,OriginalSessionId,OriginalGrantId,SecuritySessionId,ConsentedAt,LastUsedAt,IdleExpiresAt)
 VALUES(7,@root,71,@integration,3,@origin,@grant,@anchor,DATEADD(day,-29,@now),NULL,DATEADD(day,1,@now));
 INSERT dbo.AiRememberedLeafV1 VALUES(7,@leaf,@grant,@integration,71,@root);
 INSERT dbo.AiRememberedLeafV1 VALUES(7,@origin,@grant,@integration,71,@root);
 INSERT dbo.AiRememberedInvocationV1 VALUES(@inv,@cor,7,71,@integration,@grant,@leaf,0,1,0,1,1,3,1,DATEADD(day,100,@now));
 INSERT dbo.IntegrationAccessAuditLog VALUES(1,@inv,@cor,7,71,@integration,@grant,@leaf,'READ','ALLOWED_READ','search_cases');
 INSERT dbo.AiQuotaReservation VALUES(@inv,7,71,@integration,@grant,@leaf,1,@now,10);
END;
GO
CREATE PROCEDURE dbo.ExpectUse @ShouldPass bit,@Label varchar(80),@Rollback bit=0,@InvocationId uniqueidentifier='00000000-0000-0000-0000-000000000007' AS BEGIN
 DECLARE @before datetime2(7)=(SELECT IdleExpiresAt FROM dbo.AiRememberedConnectionV1),@error int=NULL;
 BEGIN TRY
 BEGIN TRANSACTION;
 EXEC dbo.AiRememberedRecordHandoffV1 @InvocationId,'00000000-0000-0000-0000-000000000008';
 IF @Rollback=1 ROLLBACK; ELSE COMMIT;
 END TRY BEGIN CATCH
 SET @error=ERROR_NUMBER();IF XACT_STATE()<>0 ROLLBACK;
 END CATCH;
 IF (@ShouldPass=1 AND @error IS NOT NULL) OR (@ShouldPass=0 AND COALESCE(@error,0)<>59101)
 BEGIN PRINT @Label;THROW 51000,'Unexpected lifetime decision.',1;END;
 IF @ShouldPass=1 AND @Rollback=0 AND NOT EXISTS(SELECT 1 FROM dbo.AiRememberedConnectionV1 WHERE LastUsedAt=dbo.TestUtc() AND IdleExpiresAt=DATEADD(day,30,dbo.TestUtc()))
 THROW 51000,'Qualified handoff did not renew exactly thirty days.',1;
 IF (@ShouldPass=0 OR @Rollback=1) AND EXISTS(SELECT 1 FROM dbo.AiRememberedConnectionV1 WHERE IdleExpiresAt<>@before)
 THROW 51000,'Rejected or rolled back use extended idle expiry.',1;
 PRINT CONCAT('PASS: ',@Label);
END;
GO

EXEC dbo.ResetFixture;
DECLARE @before datetime2(7)=(SELECT IdleExpiresAt FROM dbo.AiRememberedConnectionV1),@sample datetime2(7),@deadline datetime2(7);
BEGIN TRANSACTION;
EXEC dbo.AiRememberedRequireLifetimeV1 '00000000-0000-0000-0000-000000000004',@sample OUTPUT,@deadline OUTPUT;
COMMIT;
IF @deadline<>@before OR EXISTS(SELECT 1 FROM dbo.AiRememberedConnectionV1 WHERE LastUsedAt IS NOT NULL OR IdleExpiresAt<>@before)
 OR EXISTS(SELECT 1 FROM dbo.AiRememberedUseV1) THROW 51000,'Refresh lifetime check renewed inactivity.',1;
PRINT 'PASS: lifetime-check-does-not-count-as-use';
-- A real refresh adapter must call this check before renewal; this core test does not issue tokens.
UPDATE dbo.TestClock SET UtcNow=@before;
DECLARE @error int=NULL;
BEGIN TRY
 BEGIN TRANSACTION;
 EXEC dbo.AiRememberedRequireLifetimeV1 '00000000-0000-0000-0000-000000000004',@sample OUTPUT,@deadline OUTPUT;
 COMMIT;
END TRY BEGIN CATCH
 SET @error=ERROR_NUMBER();IF XACT_STATE()<>0 ROLLBACK;
END CATCH;
IF COALESCE(@error,0)<>59101 THROW 51000,'Lifetime check accepted expiry boundary.',1;
PRINT 'PASS: refresh-lifetime-check-denies-expiry';
EXEC dbo.ResetFixture;EXEC dbo.ExpectUse 1,'qualified-search';

EXEC dbo.ResetFixture;EXEC dbo.ExpectUse 1,'rolling-initial-use';
UPDATE dbo.TestClock SET UtcNow=DATEADD(day,29,UtcNow);
INSERT dbo.AiRememberedInvocationV1 SELECT '00000000-0000-0000-0000-000000000009',CorrelationId,ShaleClientId,UserId,IntegrationId,GrantId,SessionId,HistoricalOnly,DispatchClaimed,ReadFailed,HandoffConsumed,Operation,ScopeMask,2,DeadlineUtc FROM dbo.AiRememberedInvocationV1 WHERE ReadEventId=1;
INSERT dbo.IntegrationAccessAuditLog SELECT 2,'00000000-0000-0000-0000-000000000009',CorrelationId,ShaleClientId,UserId,IntegrationId,GrantId,SessionId,Stage,Outcome,Tool FROM dbo.IntegrationAccessAuditLog WHERE Id=1;
INSERT dbo.AiQuotaReservation SELECT '00000000-0000-0000-0000-000000000009',ShaleClientId,UserId,IntegrationId,GrantId,SessionId,Admitted,ReleasedAt,RowCost FROM dbo.AiQuotaReservation;
EXEC dbo.ExpectUse 1,'active-use-beyond-thirty-calendar-days',0,'00000000-0000-0000-0000-000000000009';
IF (SELECT COUNT(*) FROM dbo.AiRememberedUseV1)<>2 OR NOT EXISTS(SELECT 1 FROM dbo.AiRememberedConnectionV1 WHERE DATEDIFF(day,ConsentedAt,LastUsedAt)>30)
 THROW 51000,'Continuous use was treated as an absolute thirty-day cap.',1;
EXEC dbo.ResetFixture;UPDATE dbo.AiRememberedConnectionV1 SET ConsentedAt=DATEADD(day,1,dbo.TestUtc()),IdleExpiresAt=DATEADD(day,31,dbo.TestUtc());EXEC dbo.ExpectUse 0,'future-consent-clock';
EXEC dbo.ResetFixture;UPDATE dbo.UserSessions SET RevokedAt=dbo.TestUtc() WHERE ClientType='WEB';EXEC dbo.ExpectUse 1,'website-logout-independent';
EXEC dbo.ResetFixture;UPDATE dbo.UserSessions SET RevokedAt=dbo.TestUtc() WHERE ClientType='DESKTOP';EXEC dbo.ExpectUse 0,'security-revocation';
EXEC dbo.ResetFixture;UPDATE dbo.UserSessions SET ExpiresAt=dbo.TestUtc() WHERE ClientType='DESKTOP';EXEC dbo.ExpectUse 0,'anchor-expiry';
EXEC dbo.ResetFixture;UPDATE dbo.AiRememberedConnectionV1 SET RevokedAt=dbo.TestUtc();EXEC dbo.ExpectUse 0,'explicit-root-revocation';
EXEC dbo.ResetFixture;UPDATE dbo.TestClock SET UtcNow=DATEADD(nanosecond,-100,DATEADD(day,1,UtcNow));EXEC dbo.ExpectUse 1,'one-tick-before-expiry';
EXEC dbo.ResetFixture;UPDATE dbo.TestClock SET UtcNow=DATEADD(day,1,UtcNow);UPDATE dbo.UserSessions SET ExpiresAt=DATEADD(day,100,dbo.TestUtc());EXEC dbo.ExpectUse 0,'exact-thirty-day-boundary';
EXEC dbo.ResetFixture;UPDATE dbo.TestClock SET UtcNow=DATEADD(day,2,UtcNow);UPDATE dbo.UserSessions SET ExpiresAt=DATEADD(day,100,dbo.TestUtc());EXEC dbo.ExpectUse 0,'expired-root-cannot-resurrect';
EXEC dbo.ResetFixture;EXEC dbo.ExpectUse 1,'first-use-for-replay';EXEC dbo.ExpectUse 0,'replayed-handoff';
EXEC dbo.ResetFixture;UPDATE dbo.AiRememberedInvocationV1 SET ReadFailed=1;EXEC dbo.ExpectUse 0,'failed-read';
EXEC dbo.ResetFixture;UPDATE dbo.AiRememberedInvocationV1 SET HandoffConsumed=0;EXEC dbo.ExpectUse 0,'unconsumed-handoff';
EXEC dbo.ResetFixture;UPDATE dbo.AiQuotaReservation SET ReleasedAt=NULL;EXEC dbo.ExpectUse 0,'unreleased-quota';
EXEC dbo.ResetFixture;UPDATE dbo.IntegrationAccessAuditLog SET Outcome='UNAVAILABLE';EXEC dbo.ExpectUse 0,'non-success-audit';
EXEC dbo.ResetFixture;UPDATE dbo.AiRememberedInvocationV1 SET CorrelationId=NEWID();EXEC dbo.ExpectUse 0,'wrong-correlation';
EXEC dbo.ResetFixture;UPDATE dbo.AiRememberedInvocationV1 SET UserId=72;EXEC dbo.ExpectUse 0,'wrong-user';
EXEC dbo.ResetFixture;UPDATE dbo.AiRememberedInvocationV1 SET IntegrationId=NEWID();EXEC dbo.ExpectUse 0,'wrong-integration';
EXEC dbo.ResetFixture;UPDATE dbo.AiRememberedInvocationV1 SET Operation=2;UPDATE dbo.IntegrationAccessAuditLog SET Tool='get_case_overview';UPDATE dbo.AiQuotaReservation SET RowCost=1;EXEC dbo.ExpectUse 1,'qualified-overview';
EXEC dbo.ResetFixture;EXEC dbo.ExpectUse 1,'outer-rollback',1;
IF EXISTS(SELECT 1 FROM dbo.AiRememberedUseV1) THROW 51000,'Outer rollback leaked activity.',1;
EXEC dbo.ResetFixture;EXEC sys.sp_set_session_context N'PrincipalUserId',72;EXEC dbo.ExpectUse 0,'wrong-context-user';
EXEC dbo.ResetFixture;EXEC sys.sp_set_session_context N'ShaleClientId',8;
IF EXISTS(SELECT 1 FROM dbo.AiRememberedConnectionV1) OR EXISTS(SELECT 1 FROM dbo.AiRememberedLeafV1) OR EXISTS(SELECT 1 FROM dbo.AiRememberedUseV1)
 THROW 51000,'Tenant filter leaked remembered rows.',1;
PRINT 'PASS: cross-tenant-filter';
EXEC sys.sp_set_session_context N'ShaleClientId',7;
IF (SELECT COUNT(*) FROM sys.security_predicates WHERE target_object_id IN(OBJECT_ID('dbo.AiRememberedConnectionV1'),OBJECT_ID('dbo.AiRememberedLeafV1'),OBJECT_ID('dbo.AiRememberedUseV1')))<>9
 THROW 51000,'Missing strict security predicates.',1;
PRINT 'PASS: nine-strict-predicates';
"""
    suffix=suffix.replace("END;\nGO\nCREATE PROCEDURE dbo.ExpectUse", extra_reset+"\nEND;\nGO\nCREATE PROCEDURE dbo.ExpectUse",1)
    return prefix + extra_schema + candidate + extra_source + suffix

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--emit-sql", type=Path)
    args, rest = parser.parse_known_args()
    if args.emit_sql:
        args.emit_sql.write_text(build_sql())
    else:
        unittest.main(argv=[__file__] + rest)
