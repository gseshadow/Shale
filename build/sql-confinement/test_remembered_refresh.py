"""Real local SQL refresh/revocation core fixtures. No production installer or public RPC."""
import argparse
from pathlib import Path
import unittest
from test_remembered_lifetime import build_sql, ROOT

SOURCE=ROOT/"build/sql-confinement/remembered-v1-refresh.sql"

class RefreshSourceTest(unittest.TestCase):
    def test_no_public_grants_or_idle_renewal(self):
        text=SOURCE.read_text()
        self.assertNotRegex(text,r"(?im)^\s*(GRANT|CREATE USER|CREATE LOGIN|ALTER ROLE)\b")
        self.assertNotRegex(text,r"(?i)SET\s+(?:LastUsedAt|IdleExpiresAt)\s*=")
        self.assertNotIn("sp_updateextendedproperty",text)
        self.assertNotIn("COMMIT TRANSACTION",text)

    def test_refresh_ledger_is_strict_tenant_owned(self):
        text=SOURCE.read_text()
        self.assertEqual(3,text.count("ON dbo.AiRememberedRefreshV1"))
        self.assertIn("UNIQUE(ShaleClientId,ConnectionId,Generation)",text)
        self.assertIn("UNIQUE",text)


def fixture(extra_source="", extra_schema="", extra_reset=""):
    source=SOURCE.read_text().replace("SYSUTCDATETIME()","dbo.TestUtc()")
    return build_sql(source+extra_source,extra_schema,extra_reset)+r"""
GO
CREATE TRIGGER dbo.TestAuditFailure ON dbo.EntityActionAuditLog AFTER INSERT AS BEGIN
 IF EXISTS(SELECT 1 FROM dbo.TestAuditState WHERE FailWrites=1) THROW 58703,'Synthetic required audit failure.',1;
END;
GO
CREATE PROCEDURE dbo.ResetRefreshFixture AS BEGIN
 EXEC dbo.ResetFixture;
 INSERT dbo.AiRememberedRefreshV1(ShaleClientId,ConnectionId,CredentialHash,Generation,IssuedAt)
 SELECT ShaleClientId,ConnectionId,HASHBYTES('SHA2_256','synthetic-refresh-0'),0,dbo.TestUtc() FROM dbo.AiRememberedConnectionV1;
END;
GO
CREATE PROCEDURE dbo.ExpectRotation @Expected int,@Label varchar(80),@OldLabel varchar(64)='synthetic-refresh-0',
 @NewLabel varchar(64)='synthetic-refresh-1',@Client nvarchar(2048)=N'https://client.test/mcp',@Rollback bit=0,@MaximumDeadline datetime2(7)=NULL AS BEGIN
 DECLARE @old binary(32)=HASHBYTES('SHA2_256',@OldLabel),@new binary(32)=HASHBYTES('SHA2_256',@NewLabel),
 @cor uniqueidentifier=NEWID(),@error int=NULL,@beforeIdle datetime2(7),@beforeUse datetime2(7),@generation int,
 @beforeRevoked datetime2(7),@tokenCount int=(SELECT COUNT(*) FROM dbo.AiRememberedRefreshV1),@auditCount int=(SELECT COUNT(*) FROM dbo.EntityActionAuditLog);
 SELECT @beforeIdle=IdleExpiresAt,@beforeUse=LastUsedAt,@generation=RefreshGeneration,@beforeRevoked=RevokedAt FROM dbo.AiRememberedConnectionV1;
 DECLARE @result table(Denied bit,ConnectionId uniqueidentifier,IssuedAt datetime2(7),AuthorityDeadline datetime2(7));
 BEGIN TRY
 BEGIN TRANSACTION;
 INSERT @result EXEC dbo.AiRememberedRotateRefreshV1 @old,@new,@Client,N'https://api.fixture.test',N'https://api.fixture.test/mcp',@cor;
 IF @Rollback=1 ROLLBACK; ELSE COMMIT;
 END TRY BEGIN CATCH SET @error=ERROR_NUMBER();IF XACT_STATE()<>0 ROLLBACK;END CATCH;
 IF (@Expected<2 AND @error IS NOT NULL) OR (@Expected=2 AND @error IS NULL)
 OR (@Expected<2 AND NOT EXISTS(SELECT 1 FROM @result WHERE Denied=CONVERT(bit,@Expected)))
 BEGIN PRINT @Label;THROW 51000,'Unexpected refresh decision.',1;END;
 IF EXISTS(SELECT 1 FROM dbo.AiRememberedConnectionV1 WHERE IdleExpiresAt<>@beforeIdle OR ISNULL(LastUsedAt,'20000101')<>ISNULL(@beforeUse,'20000101'))
 THROW 51000,'Refresh extended root inactivity.',1;
 IF @MaximumDeadline IS NOT NULL AND EXISTS(SELECT 1 FROM @result WHERE AuthorityDeadline>@MaximumDeadline)
 THROW 51000,'Refresh widened live authorization deadline.',1;
 IF @Expected=2 OR @Rollback=1 BEGIN
  IF (SELECT COUNT(*) FROM dbo.AiRememberedRefreshV1)<>@tokenCount OR (SELECT COUNT(*) FROM dbo.EntityActionAuditLog)<>@auditCount
  OR EXISTS(SELECT 1 FROM dbo.AiRememberedConnectionV1 WHERE RefreshGeneration<>@generation OR ISNULL(RevokedAt,'20000101')<>ISNULL(@beforeRevoked,'20000101'))
  THROW 51000,'Failed refresh leaked mutation.',1;
 END ELSE IF @Expected=0 BEGIN
  IF NOT EXISTS(SELECT 1 FROM dbo.AiRememberedRefreshV1 WHERE CredentialHash=@old AND ConsumedAt IS NOT NULL)
  OR NOT EXISTS(SELECT 1 FROM dbo.AiRememberedRefreshV1 WHERE CredentialHash=@new AND ConsumedAt IS NULL AND RevokedAt IS NULL AND Generation=@generation+1)
  OR NOT EXISTS(SELECT 1 FROM dbo.EntityActionAuditLog WHERE EntityType='AI_DELEGATION_GRANT' AND EntityId=9 AND Action='UPDATED'
  AND JSON_VALUE(Metadata,'$.AI_CONNECTION_EVENT')='REFRESHED' AND CorrelationId=@cor)
  THROW 51000,'Rotation or its real-grant audit was missing.',1;
 END ELSE BEGIN
  IF EXISTS(SELECT 1 FROM dbo.AiRememberedConnectionV1 WHERE RevokedAt IS NULL)
  OR EXISTS(SELECT 1 FROM dbo.AiRememberedRefreshV1 WHERE RevokedAt IS NULL)
  OR EXISTS(SELECT 1 FROM dbo.UserSessions WHERE ClientType='DESKTOP' AND RevokedAt IS NULL)
  OR EXISTS(SELECT 1 FROM dbo.AiDelegatedSession WHERE RevokedAt IS NULL)
  OR EXISTS(SELECT 1 FROM dbo.AiCimdCredentialV1 WHERE RevokedAt IS NULL)
  OR NOT EXISTS(SELECT 1 FROM dbo.EntityActionAuditLog WHERE EntityId=9 AND Action='DEACTIVATED'
  AND JSON_VALUE(Metadata,'$.AI_CONNECTION_EVENT')='REFRESH_REUSE' AND CorrelationId=@cor)
  THROW 51000,'Replay denial did not commit complete root revocation.',1;
 END;
 PRINT CONCAT('PASS: ',@Label);
END;
GO
EXEC dbo.ResetRefreshFixture;EXEC dbo.ExpectRotation 0,'rotate-once-no-idle-renewal';
EXEC dbo.ExpectRotation 0,'rotate-current-generation','synthetic-refresh-1','synthetic-refresh-2';
EXEC dbo.ExpectRotation 1,'old-generation-replay-commits-revocation','synthetic-refresh-0','synthetic-refresh-3';
EXEC dbo.ExpectRotation 2,'revoked-current-token-denied','synthetic-refresh-2','synthetic-refresh-4';
EXEC dbo.ResetRefreshFixture;EXEC dbo.ExpectRotation 2,'wrong-client-does-not-revoke',@Client=N'https://other.test/mcp';
EXEC dbo.ResetRefreshFixture;EXEC dbo.ExpectRotation 2,'unknown-proof-does-not-revoke','unknown-proof','synthetic-refresh-1';
EXEC dbo.ResetRefreshFixture;EXEC dbo.ExpectRotation 2,'same-refresh-proof-rejected','synthetic-refresh-0','synthetic-refresh-0';
EXEC dbo.ResetRefreshFixture;EXEC sys.sp_set_session_context N'PrincipalUserId',72;EXEC dbo.ExpectRotation 2,'wrong-user-refresh';
EXEC dbo.ResetRefreshFixture;UPDATE dbo.TestClock SET UtcNow=DATEADD(day,1,UtcNow);EXEC dbo.ExpectRotation 2,'expired-refresh-cannot-renew-root';
EXEC dbo.ResetRefreshFixture;UPDATE dbo.UserSessions SET RevokedAt=dbo.TestUtc() WHERE ClientType='WEB';EXEC dbo.ExpectRotation 0,'refresh-survives-website-logout';
EXEC dbo.ResetRefreshFixture;UPDATE dbo.UserSessions SET RevokedAt=dbo.TestUtc() WHERE ClientType='DESKTOP';EXEC dbo.ExpectRotation 2,'refresh-security-anchor-revoked';
EXEC dbo.ResetRefreshFixture;EXEC dbo.ExpectRotation 0,'rotation-outer-rollback',@Rollback=1;
EXEC dbo.ResetRefreshFixture;UPDATE dbo.TestAuditState SET FailWrites=1;EXEC dbo.ExpectRotation 2,'rotation-audit-failure-rolls-back';
EXEC dbo.ResetRefreshFixture;EXEC dbo.ExpectRotation 0,'initial-for-replay-audit-failure';
UPDATE dbo.TestAuditState SET FailWrites=1;EXEC dbo.ExpectRotation 2,'replay-audit-failure-rolls-back';
EXEC dbo.ResetRefreshFixture;
DECLARE @root uniqueidentifier='00000000-0000-0000-0000-000000000004',@cor uniqueidentifier=NEWID();
BEGIN TRANSACTION;EXEC dbo.AiRememberedRevokeRootV1 @root,@cor,'SELF';COMMIT;
IF NOT EXISTS(SELECT 1 FROM dbo.EntityActionAuditLog WHERE EntityId=9 AND Action='DEACTIVATED' AND JSON_VALUE(Metadata,'$.AI_CONNECTION_EVENT')='DISCONNECTED')
 OR EXISTS(SELECT 1 FROM dbo.UserSessions WHERE ClientType='DESKTOP' AND RevokedAt IS NULL)
 OR NOT EXISTS(SELECT 1 FROM dbo.UserSessions WHERE ClientType='WEB' AND RevokedAt IS NULL)
 THROW 51000,'Disconnect audit/anchor scope failed.',1;
PRINT 'PASS: disconnect-revokes-server-authority-not-website';
DECLARE @count int=(SELECT COUNT(*) FROM dbo.EntityActionAuditLog);
BEGIN TRANSACTION;EXEC dbo.AiRememberedRevokeRootV1 @root,@cor,'SELF';COMMIT;
IF (SELECT COUNT(*) FROM dbo.EntityActionAuditLog)<>@count THROW 51000,'Idempotent disconnect duplicated audit.',1;
PRINT 'PASS: repeated-disconnect-idempotent';
EXEC dbo.ExpectRotation 2,'disconnect-denies-refresh';
"""

_BASE_FIXTURE=fixture

def fixture(extra_source="", extra_schema="", extra_reset=""):
    return _BASE_FIXTURE(extra_source,extra_schema,extra_reset)+r"""
GO
CREATE PROCEDURE dbo.PrepareCreationFixture AS BEGIN
 EXEC dbo.ResetRefreshFixture;
 DELETE dbo.AiRememberedRefreshV1;DELETE dbo.AiRememberedUseV1;DELETE dbo.AiRememberedLeafV1;DELETE dbo.AiRememberedConnectionV1;
 DELETE dbo.UserSessions WHERE ClientType='DESKTOP';
 UPDATE dbo.AiCimdFamilyV1 SET SessionId='00000000-0000-0000-0000-000000000003';
 UPDATE dbo.AiDelegationGrant SET ConsentedAt=DATEADD(minute,-1,dbo.TestUtc()),ExpiresAt=DATEADD(hour,1,dbo.TestUtc());
END;
GO
CREATE PROCEDURE dbo.ExpectCreation @Allow bit,@Label varchar(80) AS BEGIN
 DECLARE @root uniqueidentifier,@hash binary(32)=HASHBYTES('SHA2_256','synthetic-created-refresh'),@cor uniqueidentifier=NEWID(),@error int=NULL,
 @beforeAnchors int=(SELECT COUNT(*) FROM dbo.UserSessions),@beforeRoots int=(SELECT COUNT(*) FROM dbo.AiRememberedConnectionV1),
 @beforeAudits int=(SELECT COUNT(*) FROM dbo.EntityActionAuditLog),@beforeTokens int=(SELECT COUNT(*) FROM dbo.AiRememberedRefreshV1);
 BEGIN TRY
 BEGIN TRANSACTION;
 EXEC dbo.AiRememberedCreateRootV1 '00000000-0000-0000-0000-000000000003',@hash,@cor,@root OUTPUT;
 COMMIT;
 END TRY BEGIN CATCH SET @error=ERROR_NUMBER();IF XACT_STATE()<>0 ROLLBACK;END CATCH;
 IF (@Allow=1 AND @error IS NOT NULL) OR (@Allow=0 AND @error IS NULL)
 BEGIN PRINT @Label;THROW 51000,'Unexpected connection creation result.',1;END;
 IF @Allow=0 BEGIN
  IF (SELECT COUNT(*) FROM dbo.UserSessions)<>@beforeAnchors OR (SELECT COUNT(*) FROM dbo.AiRememberedConnectionV1)<>@beforeRoots
  OR (SELECT COUNT(*) FROM dbo.EntityActionAuditLog)<>@beforeAudits OR (SELECT COUNT(*) FROM dbo.AiRememberedRefreshV1)<>@beforeTokens
  THROW 51000,'Failed connection creation leaked authority.',1;
 END ELSE BEGIN
  IF @root IS NULL OR NOT EXISTS(SELECT 1 FROM dbo.AiRememberedConnectionV1 r JOIN dbo.UserSessions a
  ON a.SessionId=r.SecuritySessionId AND a.ShaleClientId=r.ShaleClientId AND a.UserId=r.UserId
  WHERE r.ConnectionId=@root AND r.IdleExpiresAt=DATEADD(day,30,r.ConsentedAt) AND r.LastUsedAt IS NULL
  AND r.ScopeMask=3 AND a.ClientType='DESKTOP' AND a.CurrentAccessJti IS NOT NULL AND a.ApplicationInstanceId IS NULL
  AND a.SessionId<>r.OriginalSessionId AND a.ExpiresAt=r.IdleExpiresAt)
  OR NOT EXISTS(SELECT 1 FROM dbo.EntityActionAuditLog WHERE EntityId=9 AND EntityType='AI_DELEGATION_GRANT' AND Action='UPDATED'
  AND JSON_VALUE(Metadata,'$.AI_CONNECTION_EVENT')='CONNECTED' AND JSON_VALUE(Metadata,'$.AI_IDLE_DAYS')='30' AND CorrelationId=@cor)
  THROW 51000,'Connection creation did not preserve owner, policy or required audit.',1;
 END;
 PRINT CONCAT('PASS: ',@Label);
END;
GO
EXEC dbo.PrepareCreationFixture;EXEC dbo.ExpectCreation 1,'create-from-real-consent-family';
EXEC dbo.ExpectCreation 0,'consent-family-cannot-create-second-root';
EXEC dbo.PrepareCreationFixture;UPDATE dbo.TestAuditState SET FailWrites=1;EXEC dbo.ExpectCreation 0,'creation-audit-failure-rolls-back-anchor-and-root';
EXEC dbo.PrepareCreationFixture;UPDATE dbo.UserSessions SET RevokedAt=dbo.TestUtc() WHERE ClientType='WEB';EXEC dbo.ExpectCreation 0,'creation-needs-live-original-browser';
EXEC dbo.PrepareCreationFixture;UPDATE dbo.AiCimdFamilyV1 SET ConsumedAt=NULL;EXEC dbo.ExpectCreation 0,'creation-needs-consumed-original-code';
EXEC dbo.PrepareCreationFixture;UPDATE dbo.AiDelegationGrant SET RevokedAt=dbo.TestUtc();EXEC dbo.ExpectCreation 0,'creation-denies-revoked-consent';
EXEC dbo.PrepareCreationFixture;UPDATE dbo.AiDelegationGrant SET ExpiresAt=dbo.TestUtc();EXEC dbo.ExpectCreation 0,'creation-denies-expired-original-consent';
EXEC dbo.PrepareCreationFixture;UPDATE dbo.AiDelegatedSession SET ScopeMask=3;UPDATE dbo.AiDelegationGrant SET ScopeMask=1;EXEC dbo.ExpectCreation 0,'creation-cannot-widen-scope';
EXEC dbo.PrepareCreationFixture;EXEC sys.sp_set_session_context N'PrincipalUserId',72;EXEC dbo.ExpectCreation 0,'creation-cannot-change-user';
EXEC dbo.PrepareCreationFixture;EXEC dbo.ExpectCreation 1,'create-for-browser-independence';
UPDATE dbo.UserSessions SET RevokedAt=dbo.TestUtc() WHERE ClientType='WEB';
EXEC dbo.ExpectRotation 0,'created-root-refreshes-after-browser-logout','synthetic-created-refresh','synthetic-created-refresh-1';
"""

if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--emit-sql',type=Path)
    args,rest=parser.parse_known_args()
    if args.emit_sql:
        from test_remembered_authority import fixture as integrated_fixture
        args.emit_sql.write_text(integrated_fixture())
    else:unittest.main(argv=[__file__]+rest)
