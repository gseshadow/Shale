"""Private remembered live-authority native fixtures, reusing real actor/control procedures."""
import argparse
import importlib.util
import re
import subprocess
import sys
import unittest
from pathlib import Path
from test_remembered_lifetime import ROOT
from test_remembered_refresh import fixture as lifecycle_fixture
BUILD=ROOT/'build/sql-confinement'

class AuthoritySourceTest(unittest.TestCase):
    def test_generation_retains_frozen_authority(self):
        subprocess.run([sys.executable,str(BUILD/'generate-remembered-authority.py'),'--check'],check=True)
        old=(BUILD/'external-v2-modules.sql').read_text();a=old.index('CREATE PROCEDURE dbo.AiExternalOAuthAuthorityV2');old=old[a:old.index('\nGO\n',a)]
        actual=(BUILD/'remembered-v1-authority.sql').read_text()
        start=actual.index('CREATE PROCEDURE dbo.AiRememberedOAuthAuthorityV1');actual=actual[start:actual.index('\nGO\n',start)]
        restored=actual.replace('dbo.AiRememberedOAuthAuthorityV1','dbo.AiExternalOAuthAuthorityV2',1).replace('@Anchor','@Web').replace("w.ClientType='DESKTOP' AND w.ApplicationInstanceId IS NULL","w.ClientType='WEB'")
        self.assertEqual(old,restored,'All other frozen authority checks must be retained exactly')

    def test_successor_is_private_and_binding_is_database_owned(self):
        text=(BUILD/'remembered-v1-authority.sql').read_text()
        self.assertNotRegex(text,r'(?im)^\s*(GRANT|CREATE USER|CREATE LOGIN|ALTER ROLE)\b')
        self.assertIn('r.SecuritySessionId',text)
        self.assertNotIn('BEGIN CATCH',text)


def fixture():
    schema=r"""
GO
ALTER TABLE dbo.Users ADD is_deleted bit NULL,IsRemoved bit NULL,is_admin bit NULL;
ALTER TABLE dbo.AiCimdFamilyV1 ADD ApplicationId uniqueidentifier,ApplicationRevision bigint,ApprovalId uniqueidentifier,
 ApprovalVersion binary(8),MetadataDigest binary(32),AuthMethod varchar(16),CredentialId uniqueidentifier NULL;
CREATE TABLE dbo.ShaleClients(Id int PRIMARY KEY,IsActive bit);
CREATE TABLE dbo.AiProductCapability(Id int,Enabled bit,Revision bigint DEFAULT(1));
CREATE TABLE dbo.TenantAiIntegrationPolicy(ShaleClientId int,Enabled bit);
CREATE TABLE dbo.AiExternalApplication(ApplicationId uniqueidentifier PRIMARY KEY,Revision bigint,MetadataDigest binary(32),Source varchar(8),Disabled bit,ExternalClientId nvarchar(2048),Issuer nvarchar(256),Resource nvarchar(256),MethodMask tinyint);
CREATE TABLE dbo.AiTenantApplicationApproval(Id bigint,ShaleClientId int,ApprovalId uniqueidentifier,ApplicationId uniqueidentifier,ApplicationRevision bigint,IntegrationId uniqueidentifier,RowVer binary(8),ScopeMask tinyint,State varchar(16),ClosedAt datetime2(7) NULL,ExpiresAt datetime2(7));
CREATE TABLE dbo.AiIntegrationRegistration(Id bigint,ShaleClientId int,IntegrationId uniqueidentifier,Status varchar(16),Revision bigint,RevokedAt datetime2(7) NULL,ScopeMask tinyint,Issuer nvarchar(256),Resource nvarchar(256),ClientType varchar(16),ExpiresAt datetime2(7));
CREATE TABLE dbo.AiCimdPublicationV1(ApplicationId uniqueidentifier,ApplicationRevision bigint,FreshUntil datetime2(7));
CREATE TABLE dbo.AiIntegrationClientKey(ShaleClientId int,IntegrationId uniqueidentifier,CredentialId uniqueidentifier,ExpiresAt datetime2(7),RevokedAt datetime2(7),Algorithm varchar(16),ValidFrom datetime2(7));
CREATE TABLE dbo.AiDcrMetadataV2(ApplicationId uniqueidentifier,ApplicationRevision bigint,MetadataDigest binary(32),ScopeMask tinyint);
CREATE TABLE dbo.AiCimdKeyBindingV1(ShaleClientId int,IntegrationId uniqueidentifier,ApplicationId uniqueidentifier,ApplicationRevision bigint,CredentialId uniqueidentifier);
CREATE TABLE dbo.AiExternalControlV2(Id int,Enabled bit);
CREATE TABLE dbo.AiCimdProofControlV1(Id int,Enabled bit);
CREATE TABLE dbo.AiCimdOAuthControlV1(Id int,Enabled bit);
GO
"""
    foundation=(ROOT/'docs/sql/ai-integration/phase3b1.sql').read_text()
    gates=[]
    for name in ('AiActorV1','AiEnabledV1'):
        match=re.search(r"EXEC\(N'(CREATE PROCEDURE dbo\."+name+r"\b(?:[^']|'')*)'\);",foundation,re.S)
        if not match:raise AssertionError('Missing frozen '+name)
        gates.append(match[1].replace("''","'")+"\nGO\n")
    authority=(BUILD/'remembered-v1-authority.sql').read_text().replace('SYSUTCDATETIME()','dbo.TestUtc()')
    tests=r"""
GO
CREATE PROCEDURE dbo.ResetAuthorityFixture AS BEGIN
 EXEC dbo.ResetRefreshFixture;
 DELETE dbo.AiExternalApplication;DELETE dbo.AiTenantApplicationApproval;DELETE dbo.AiIntegrationRegistration;
 DELETE dbo.AiCimdPublicationV1;DELETE dbo.AiDcrMetadataV2;DELETE dbo.AiIntegrationClientKey;DELETE dbo.AiCimdKeyBindingV1;
 DELETE dbo.ShaleClients;DELETE dbo.AiProductCapability;DELETE dbo.TenantAiIntegrationPolicy;
 DELETE dbo.AiExternalControlV2;DELETE dbo.AiCimdProofControlV1;DELETE dbo.AiCimdOAuthControlV1;
 DECLARE @app uniqueidentifier='00000000-0000-0000-0000-000000000011',@approval uniqueidentifier='00000000-0000-0000-0000-000000000012',
 @integration uniqueidentifier='00000000-0000-0000-0000-000000000005',@digest binary(32)=HASHBYTES('SHA2_256','synthetic-metadata');
 UPDATE dbo.AiCimdFamilyV1 SET ApplicationId=@app,ApplicationRevision=1,ApprovalId=@approval,ApprovalVersion=0x0102030405060708,MetadataDigest=@digest,AuthMethod='none',CredentialId=NULL;
 INSERT dbo.ShaleClients VALUES(7,1);INSERT dbo.AiProductCapability(Id,Enabled) VALUES(1,1);INSERT dbo.TenantAiIntegrationPolicy VALUES(7,1);
 INSERT dbo.AiExternalApplication VALUES(@app,1,@digest,'CIMD',0,N'https://client.test/mcp',N'https://api.fixture.test',N'https://api.fixture.test/mcp',1);
 INSERT dbo.AiTenantApplicationApproval VALUES(1,7,@approval,@app,1,@integration,0x0102030405060708,3,'APPROVED',NULL,DATEADD(day,60,dbo.TestUtc()));
 INSERT dbo.AiIntegrationRegistration VALUES(1,7,@integration,'SUSPENDED',1,NULL,3,N'https://api.fixture.test',N'https://api.fixture.test/mcp','PUBLIC',DATEADD(day,60,dbo.TestUtc()));
 INSERT dbo.AiCimdPublicationV1 VALUES(@app,1,DATEADD(minute,5,dbo.TestUtc()));
 INSERT dbo.AiExternalControlV2 VALUES(1,1);INSERT dbo.AiCimdProofControlV1 VALUES(1,1);INSERT dbo.AiCimdOAuthControlV1 VALUES(1,1);
END;
GO
CREATE PROCEDURE dbo.ExpectAuthority @Allow bit,@Label varchar(80),@Fresh bit=1 AS BEGIN
 DECLARE @error int=NULL,@scope tinyint,@deadline datetime2(7);
 BEGIN TRY
 BEGIN TRANSACTION;
 EXEC dbo.AiRememberedRequireAuthorityV1 '00000000-0000-0000-0000-000000000004',@Fresh,@scope OUTPUT,@deadline OUTPUT;
 COMMIT;
 END TRY BEGIN CATCH SET @error=ERROR_NUMBER();IF XACT_STATE()<>0 ROLLBACK;END CATCH;
 IF (@Allow=1 AND @error IS NOT NULL) OR (@Allow=0 AND @error IS NULL)
 BEGIN PRINT @Label;THROW 51000,'Unexpected full remembered-authority result.',1;END;
 IF @Allow=1 AND (@scope<>3 OR @deadline<=dbo.TestUtc() OR @deadline>(SELECT IdleExpiresAt FROM dbo.AiRememberedConnectionV1))
 THROW 51000,'Authority widened scope or root lifetime.',1;
 IF EXISTS(SELECT 1 FROM dbo.AiRememberedConnectionV1 WHERE LastUsedAt IS NOT NULL)
 THROW 51000,'Authority check counted as activity.',1;
 PRINT CONCAT('PASS: ',@Label);
END;
GO
EXEC dbo.ResetAuthorityFixture;EXEC dbo.ExpectAuthority 1,'full-authority-with-expired-original-short-grant';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.UserSessions SET RevokedAt=dbo.TestUtc() WHERE ClientType='WEB';EXEC dbo.ExpectAuthority 1,'full-authority-independent-of-web-logout';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.Users SET is_deleted=1;EXEC dbo.ExpectAuthority 0,'full-authority-disabled-user';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.Users SET IsRemoved=1;EXEC dbo.ExpectAuthority 0,'full-authority-removed-user';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.ShaleClients SET IsActive=0;EXEC dbo.ExpectAuthority 0,'full-authority-inactive-tenant';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.TenantAiIntegrationPolicy SET Enabled=0;EXEC dbo.ExpectAuthority 0,'full-authority-tenant-opt-out';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiProductCapability SET Enabled=0;EXEC dbo.ExpectAuthority 0,'full-authority-product-off';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiCimdOAuthControlV1 SET Enabled=0;EXEC dbo.ExpectAuthority 0,'full-authority-oauth-off';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiCimdProofControlV1 SET Enabled=0;EXEC dbo.ExpectAuthority 0,'full-authority-proof-off';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiTenantApplicationApproval SET State='REVOKED';EXEC dbo.ExpectAuthority 0,'full-authority-approval-revoked';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiTenantApplicationApproval SET RowVer=0x0202030405060708;EXEC dbo.ExpectAuthority 0,'full-authority-approval-version-drift';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiExternalApplication SET Disabled=1;EXEC dbo.ExpectAuthority 0,'full-authority-application-disabled';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiExternalApplication SET MetadataDigest=HASHBYTES('SHA2_256','changed-metadata');EXEC dbo.ExpectAuthority 0,'full-authority-metadata-drift';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiCimdPublicationV1 SET FreshUntil=dbo.TestUtc();EXEC dbo.ExpectAuthority 0,'full-authority-refresh-needs-fresh-metadata';
EXEC dbo.ExpectAuthority 1,'full-authority-case-gate-retains-existing-freshness-policy',0;
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiDelegationGrant SET ScopeMask=1;EXEC dbo.ExpectAuthority 0,'full-authority-consent-scope-reduction';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiIntegrationRegistration SET ScopeMask=1;EXEC dbo.ExpectAuthority 0,'full-authority-registration-scope-reduction';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiIntegrationRegistration SET ExpiresAt=dbo.TestUtc();EXEC dbo.ExpectAuthority 0,'full-authority-expired-registration';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiIntegrationRegistration SET Resource=N'https://other.test/mcp';EXEC dbo.ExpectAuthority 0,'full-authority-resource-binding';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiExternalApplication SET Source='DCR';
INSERT dbo.AiDcrMetadataV2 SELECT ApplicationId,Revision,MetadataDigest,3 FROM dbo.AiExternalApplication;EXEC dbo.ExpectAuthority 1,'full-authority-valid-dcr';
UPDATE dbo.AiDcrMetadataV2 SET ScopeMask=1;EXEC dbo.ExpectAuthority 0,'full-authority-dcr-scope-ceiling';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiExternalApplication SET Source='DCR';
INSERT dbo.AiDcrMetadataV2 SELECT ApplicationId,Revision,MetadataDigest,3 FROM dbo.AiExternalApplication;
UPDATE dbo.AiExternalControlV2 SET Enabled=0;EXEC dbo.ExpectAuthority 0,'full-authority-dcr-off';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.UserSessions SET RevokedAt=dbo.TestUtc() WHERE ClientType='DESKTOP';EXEC dbo.ExpectAuthority 0,'full-authority-connector-revocation';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiDelegationGrant SET RevokedAt=dbo.TestUtc();EXEC dbo.ExpectAuthority 0,'full-authority-original-consent-revoked';
"""
    start=tests.index('CREATE PROCEDURE dbo.ResetAuthorityFixture')
    end=tests.index('\nGO\nCREATE PROCEDURE dbo.ExpectAuthority',start)
    seed=tests[start:end].replace('dbo.ResetAuthorityFixture','dbo.SeedAuthorityFixture',1).replace(' EXEC dbo.ResetRefreshFixture;\n','',1)
    tests=tests[:start]+"CREATE PROCEDURE dbo.ResetAuthorityFixture AS BEGIN EXEC dbo.ResetRefreshFixture; END;"+tests[end:]
    tests+=r"""
EXEC dbo.ResetAuthorityFixture;
DECLARE @shortDeadline datetime2(7)=DATEADD(second,60,dbo.TestUtc());
UPDATE dbo.AiIntegrationRegistration SET ExpiresAt=@shortDeadline;
EXEC dbo.ExpectRotation 0,'integrated-refresh-preserves-shorter-live-deadline',@MaximumDeadline=@shortDeadline;
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.TenantAiIntegrationPolicy SET Enabled=0;EXEC dbo.ExpectRotation 2,'integrated-refresh-denies-tenant-opt-out';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.Users SET is_deleted=1;EXEC dbo.ExpectRotation 2,'integrated-refresh-denies-disabled-user';
EXEC dbo.ResetAuthorityFixture;UPDATE dbo.AiCimdPublicationV1 SET FreshUntil=dbo.TestUtc();EXEC dbo.ExpectRotation 2,'integrated-refresh-denies-stale-metadata';
EXEC dbo.PrepareCreationFixture;UPDATE dbo.TenantAiIntegrationPolicy SET Enabled=0;EXEC dbo.ExpectCreation 0,'integrated-creation-denies-tenant-opt-out';
EXEC dbo.PrepareCreationFixture;UPDATE dbo.Users SET IsRemoved=1;EXEC dbo.ExpectCreation 0,'integrated-creation-denies-removed-user';
"""
    return lifecycle_fixture(''.join(gates)+authority,schema+seed+'\nGO\n',' EXEC dbo.SeedAuthorityFixture;')+tests

if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--emit-sql',type=Path);args,rest=p.parse_known_args()
    if args.emit_sql:args.emit_sql.write_text(fixture())
    else:unittest.main(argv=[__file__]+rest)
