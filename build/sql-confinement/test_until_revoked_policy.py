"""Private until-revoked foundation tests; emit only for isolated disposable SQL fixtures."""
import argparse,re,unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
POLICY=ROOT/'build/sql-confinement/until-revoked-v1-policy.sql'

class PolicySourceTest(unittest.TestCase):
    def test_additive_policy_never_changes_legacy_dates_modules_or_receipts(self):
        sql=POLICY.read_text()
        self.assertNotRegex(sql,r'(?i)\b(?:ALTER|DROP)\s+(?:TABLE|PROCEDURE|TRIGGER)')
        self.assertNotIn('sp_updateextendedproperty',sql)
        self.assertNotRegex(sql,r'(?i)UPDATE\s+dbo\.(AiTenantApplicationApproval|AiIntegrationRegistration)')
        self.assertNotRegex(sql,r'(?im)^\s*(CREATE USER|CREATE LOGIN|GRANT)\b')
        self.assertIn('p.RowVer=t.ApprovalVersion',sql)
        self.assertIn('p.ExpiresAt>@now',sql)
        self.assertIn('AI_APPROVAL_LIFETIME',sql)
        self.assertIn('EXEC dbo.AiActorV1 @Admin=1',sql)
        self.assertIn('ROLLBACK TRANSACTION',sql)
    def test_projection_is_bound_to_live_trust_not_merely_a_long_expiry(self):
        sql=POLICY.read_text()
        trust=sql.split('CREATE VIEW dbo.AiUntilRevokedTrustV1 AS',1)[1].split('GO',1)[0]
        for required in ['p.RowVer=t.ApprovalVersion','e.Revision=t.ApplicationRevision','e.MetadataDigest=t.MetadataDigest',"e.Disabled=0","i.RevokedAt IS NULL","p.State='APPROVED'","p.ClosedAt IS NULL"]:
            self.assertIn(required,trust)
        self.assertNotIn('ExpiresAt',trust,'Persistent admin trust cannot have a hidden calendar renewal')
        self.assertIn("p.State='APPROVED' AND t.Id IS NULL",sql,'Missing explicit trust must not be treated as successor approval')


def fixture():
    prerequisite=(ROOT/'shale-data/src/test/resources/ai/synthetic-prerequisites.sql').read_text()
    foundation=(ROOT/'docs/sql/ai-integration/phase3b1.sql').read_text()
    approval=(ROOT/'docs/sql/ai-integration/universal-pr3.sql').read_text()
    policy=POLICY.read_text().replace('SYSUTCDATETIME()','dbo.TestUtc()')
    setup=r"""
UPDATE dbo.AiProductCapability SET Enabled=1;
INSERT dbo.TenantAiIntegrationPolicy(ShaleClientId,Enabled,UpdatedByUserId) VALUES(7,1,71),(8,1,81);
CREATE USER FixturePublisher WITHOUT LOGIN;ALTER ROLE AiApplicationPublisher ADD MEMBER FixturePublisher;
CREATE USER FixturePersistentAdmin WITHOUT LOGIN;
CREATE TABLE dbo.TestClock(OffsetDays int NOT NULL);INSERT dbo.TestClock VALUES(0);
GO
CREATE FUNCTION dbo.TestUtc() RETURNS datetime2(7) AS BEGIN RETURN DATEADD(day,(SELECT OffsetDays FROM dbo.TestClock),SYSUTCDATETIME());END;
GO
"""
    helpers=r"""
GRANT EXECUTE ON dbo.AiGrantUntilRevokedApprovalV1 TO FixturePersistentAdmin;
GO
CREATE PROCEDURE dbo.FixtureApproved @Approval uniqueidentifier OUTPUT,@Integration uniqueidentifier OUTPUT,@Application uniqueidentifier OUTPUT,@Version binary(8) OUTPUT AS BEGIN
 UPDATE dbo.TestClock SET OffsetDays=0;
 DECLARE @external nvarchar(max)=CONCAT(N'https://fixture.test/client/',NEWID(),N'.json'),@corr uniqueidentifier=NEWID();
 DECLARE @a table(ApplicationId uniqueidentifier,Revision bigint,Disabled bit,RowVer binary(8));
 EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=NULL;EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=NULL;
 EXECUTE AS USER='FixturePublisher';
 EXEC dbo.AiPublishApplicationV1 N'https://shale.test/oauth/mcp',N'https://shale.test/mcp',@external,0x0000000000000000000000000000000000000000000000000000000000000000,1,0,NULL,@corr;
 REVERT;
 SELECT @Application=ApplicationId,@Version=RowVer FROM dbo.AiExternalApplication WHERE ExternalClientId=@external;
 EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=7;EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=71;
 DECLARE @p table(ApprovalId uniqueidentifier,ApplicationId uniqueidentifier,ApplicationRevision bigint,IntegrationId uniqueidentifier,State varchar(8),ScopeMask tinyint,ExpiresAt datetime2(7),RowVer binary(8));
 EXEC dbo.AiRequestApplicationV1 @Application,@Version,3,@corr;
 SELECT @Approval=ApprovalId,@Version=RowVer FROM dbo.AiTenantApplicationApproval WHERE ShaleClientId=7 AND ApplicationId=@Application AND ClosedAt IS NULL;
 EXEC dbo.AiDecideApplicationV1 @Approval,@Version,'APPROVE',3,90,@corr;
 SELECT @Integration=IntegrationId,@Version=RowVer FROM dbo.AiTenantApplicationApproval WHERE ShaleClientId=7 AND ApprovalId=@Approval;
END;
GO
CREATE PROCEDURE dbo.FixtureGrant @Approval uniqueidentifier,@Version varbinary(max),@Allowed bit,@Label varchar(80) AS BEGIN
 DECLARE @caught int=NULL,@corr uniqueidentifier=NEWID();
 EXECUTE AS USER='FixturePersistentAdmin';
 BEGIN TRY EXEC dbo.AiGrantUntilRevokedApprovalV1 @Approval,@Version,@corr;END TRY BEGIN CATCH SET @caught=ERROR_NUMBER();END CATCH;
 REVERT;
 IF (@Allowed=1 AND @caught IS NOT NULL) OR (@Allowed=0 AND @caught IS NULL) BEGIN PRINT @Label;THROW 51000,'Unexpected persistent grant result.',1;END;
 PRINT CONCAT('PASS: ',@Label);
END;
GO
"""
    tests=r"""
DECLARE @p uniqueidentifier,@i uniqueidentifier,@a uniqueidentifier,@v binary(8),@corr uniqueidentifier=NEWID(),@error int,@before int;
EXEC dbo.FixtureApproved @p OUTPUT,@i OUTPUT,@a OUTPUT,@v OUTPUT;
IF EXISTS(SELECT 1 FROM dbo.AiUntilRevokedTenantApprovalV1 WHERE ApprovalId=@p AND State='APPROVED') THROW 51000,'Missing explicit trust passed.',1;
EXEC dbo.FixtureGrant @p,@v,1,'fresh current administrator grants explicit trust';
SET @before=(SELECT COUNT(*) FROM dbo.EntityActionAuditLog WHERE Metadata LIKE '%AI_APPROVAL_LIFETIME%');
EXEC dbo.FixtureGrant @p,@v,1,'same exact grant is idempotent';
IF (SELECT COUNT(*) FROM dbo.EntityActionAuditLog WHERE Metadata LIKE '%AI_APPROVAL_LIFETIME%')<>@before THROW 51000,'Duplicate grant audit.',1;
UPDATE dbo.TestClock SET OffsetDays=100;
IF NOT EXISTS(SELECT 1 FROM dbo.AiUntilRevokedTenantApprovalV1 WHERE ApprovalId=@p AND State='APPROVED' AND ExpiresAt>dbo.TestUtc()) OR NOT EXISTS(SELECT 1 FROM dbo.AiUntilRevokedIntegrationV1 WHERE IntegrationId=@i AND ExpiresAt>dbo.TestUtc()) THROW 51000,'Hidden 90 day renewal.',1;
IF EXISTS(SELECT 1 FROM dbo.AiTenantApplicationApproval WHERE ApprovalId=@p AND ExpiresAt>dbo.TestUtc()) OR EXISTS(SELECT 1 FROM dbo.AiIntegrationRegistration WHERE IntegrationId=@i AND ExpiresAt>dbo.TestUtc()) THROW 51000,'Legacy dates were extended.',1;
PRINT 'PASS: until-revoked trust survives day 100 without altering predecessor dates';
EXEC dbo.AiDecideApplicationV1 @p,@v,'REVOKE',0,0,@corr;
IF EXISTS(SELECT 1 FROM dbo.AiUntilRevokedTrustV1 WHERE ApprovalId=@p) THROW 51000,'Admin revocation did not remove trust.',1;
PRINT 'PASS: normal audited administrator revocation remains authoritative';
EXEC dbo.FixtureApproved @p OUTPUT,@i OUTPUT,@a OUTPUT,@v OUTPUT;
EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=72;
EXEC dbo.FixtureGrant @p,@v,0,'non-admin cannot grant trust';
EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=8;EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=81;
EXEC dbo.FixtureGrant @p,@v,0,'foreign tenant cannot grant trust';
EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=7;EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=71;
EXEC dbo.FixtureGrant @p,0x01,0,'malformed approval version rejected';
EXEC dbo.FixtureGrant @p,0x0000000000000000,0,'stale approval version rejected';
UPDATE dbo.TestClock SET OffsetDays=100;EXEC dbo.FixtureGrant @p,@v,0,'expired approval cannot be silently made persistent';
EXEC dbo.FixtureApproved @p OUTPUT,@i OUTPUT,@a OUTPUT,@v OUTPUT;
EXEC dbo.FixtureGrant @p,@v,1,'fresh approval before scope reduction';
EXEC dbo.AiDecideApplicationV1 @p,@v,'REDUCE',1,0,@corr;
IF EXISTS(SELECT 1 FROM dbo.AiUntilRevokedTrustV1 WHERE ApprovalId=@p) THROW 51000,'Scope reduction retained stale trust.',1;
PRINT 'PASS: scope reduction invalidates old approval binding';
EXEC dbo.FixtureApproved @p OUTPUT,@i OUTPUT,@a OUTPUT,@v OUTPUT;
EXEC dbo.FixtureGrant @p,@v,1,'fresh approval before publication change';
DECLARE @ev binary(8)=(SELECT RowVer FROM dbo.AiExternalApplication WHERE ApplicationId=@a),@external nvarchar(max)=(SELECT ExternalClientId FROM dbo.AiExternalApplication WHERE ApplicationId=@a);
EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=NULL;EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=NULL;
EXECUTE AS USER='FixturePublisher';EXEC dbo.AiPublishApplicationV1 N'https://shale.test/oauth/mcp',N'https://shale.test/mcp',@external,0x0000000000000000000000000000000000000000000000000000000000000001,1,0,@ev,@corr;REVERT;
EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=7;EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=71;
IF EXISTS(SELECT 1 FROM dbo.AiUntilRevokedTrustV1 WHERE ApprovalId=@p) THROW 51000,'Changed publication retained trust.',1;
PRINT 'PASS: changed metadata publication requires new approval';
GO
CREATE TRIGGER dbo.FixtureFailLifetimeAudit ON dbo.EntityActionAuditLog AFTER INSERT AS BEGIN IF EXISTS(SELECT 1 FROM inserted WHERE Metadata LIKE '%AI_APPROVAL_LIFETIME%') THROW 59999,'Synthetic lifetime audit fault.',1;END;
GO
DECLARE @p uniqueidentifier,@i uniqueidentifier,@a uniqueidentifier,@v binary(8),@error int;
EXEC dbo.FixtureApproved @p OUTPUT,@i OUTPUT,@a OUTPUT,@v OUTPUT;
EXEC dbo.FixtureGrant @p,@v,0,'required audit failure rejects persistent grant';
IF EXISTS(SELECT 1 FROM dbo.AiUntilRevokedApprovalV1 WHERE ApprovalId=@p) THROW 51000,'Audit failure left persistent trust.',1;
IF NOT EXISTS(SELECT 1 FROM dbo.AiTenantApplicationApproval WHERE ApprovalId=@p AND State='APPROVED') THROW 51000,'Grant failure corrupted legacy approval.',1;
PRINT 'PASS: audit failure rolls back only the new trust transaction';
DROP TRIGGER dbo.FixtureFailLifetimeAudit;
EXEC dbo.FixtureGrant @p,@v,1,'explicit admin retry after review grants trust';
SET @error=NULL;BEGIN TRY UPDATE dbo.AiUntilRevokedApprovalV1 SET ScopeMask=1 WHERE ApprovalId=@p;END TRY BEGIN CATCH SET @error=ERROR_NUMBER();END CATCH;
IF @error<>59820 THROW 51000,'Persistent history update was allowed.',1;
SET @error=NULL;BEGIN TRY DELETE dbo.AiUntilRevokedApprovalV1 WHERE ApprovalId=@p;END TRY BEGIN CATCH SET @error=ERROR_NUMBER();END CATCH;
IF @error<>59820 THROW 51000,'Persistent history deletion was allowed.',1;
PRINT 'PASS: persistent grant history is immutable';
EXECUTE AS USER='FixturePersistentAdmin';
SET @error=NULL;BEGIN TRY SELECT COUNT(*) FROM dbo.AiUntilRevokedApprovalV1;END TRY BEGIN CATCH SET @error=ERROR_NUMBER();END CATCH;
REVERT;IF @error IS NULL THROW 51000,'Grant capability has direct table reads.',1;
PRINT 'PASS: grant capability cannot directly read approval history';
"""
    return 'CREATE DATABASE UntilRevokedFixture;\nGO\nUSE UntilRevokedFixture;\nGO\n'+prerequisite+'\nGO\n'+foundation+'\nGO\n'+approval+'\nGO\n'+setup+policy+helpers+tests

if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--emit-sql',type=Path);args=p.parse_args()
    if args.emit_sql:args.emit_sql.write_text(fixture(),encoding='utf-8')
    else:unittest.main(argv=[__file__])
