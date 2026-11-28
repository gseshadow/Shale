# Additive remembered namespace generator. Historical inputs are read-only.
import argparse,re
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]; B=ROOT/'build/sql-confinement'; SQL=ROOT/'docs/sql/ai-integration'
p=argparse.ArgumentParser();p.add_argument('--check',action='store_true');CHECK=p.parse_args().check
old=(B/'external-v2-modules.sql').read_text()
def module(name):
 a=old.index('CREATE PROCEDURE dbo.'+name);return old[a:old.index('\nGO\n',a)]
def emit(name,s):
 p=B/name
 if CHECK:
  if not p.exists() or p.read_text()!=s:raise SystemExit('Stale remembered source: '+name)
 else:p.write_text(s)
def change(s,a,b,n=1):
 if s.count(a)!=n:raise AssertionError('Unexpected seam: '+a[:90])
 return s.replace(a,b)
proof=(SQL/'universal-pr4a-proof.sql').read_text()
def table(name):return re.search(r'CREATE TABLE dbo\.'+name+r'\(.*?\n\);',proof,re.S)[0]
access=table('AiCimdCredentialV1').replace('AiCimdCredentialV1','AiRememberedAccessV1').replace('REFERENCES dbo.AiCimdFamilyV1','REFERENCES dbo.AiRememberedLeafV1')
access=re.sub(r'\bCONSTRAINT (\w+)',lambda m:'CONSTRAINT Remembered_'+m[1],access).replace("Kind IN('ACCESS','REFRESH')","Kind='ACCESS'")
inv=table('AiCimdInvocationV1').replace('AiCimdInvocationV1','AiRememberedInvocationV1').replace('AiCimdCredentialV1','AiRememberedAccessV1')
inv=re.sub(r'\bCONSTRAINT (\w+)',lambda m:'CONSTRAINT Remembered_'+m[1],inv)
schema=access+'\nCREATE UNIQUE INDEX Remembered_AccessOwner ON dbo.AiRememberedAccessV1(ShaleClientId,Id,SessionId,GrantId,IntegrationId,UserId);\n'+inv+'\nGO\n'
for name in ['AiRememberedAccessV1','AiRememberedInvocationV1']:
 schema+='ALTER SECURITY POLICY sec.TenantFilter ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.'+name+', ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.'+name+' AFTER INSERT, ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.'+name+' AFTER UPDATE;\nGO\n'
emit('remembered-v1-access.sql',schema)
cols='ApplicationId ApplicationRevision ApprovalId ApprovalVersion MetadataDigest ExternalClientId ClientId Issuer Resource CredentialId AuthMethod ConsumedAt DeniedAt'.split()
view='CREATE VIEW dbo.AiRememberedFamilyV1 AS\nSELECT l.ShaleClientId,l.SessionId,l.GrantId,l.IntegrationId,l.UserId,r.SecuritySessionId AS WebSessionId,'+','.join('f.'+x for x in cols)+'''
FROM dbo.AiRememberedLeafV1 l JOIN dbo.AiRememberedConnectionV1 r ON r.ShaleClientId=l.ShaleClientId AND r.ConnectionId=l.ConnectionId AND r.UserId=l.UserId AND r.IntegrationId=l.IntegrationId
JOIN dbo.AiCimdFamilyV1 f ON f.ShaleClientId=r.ShaleClientId AND f.SessionId=r.OriginalSessionId AND f.GrantId=r.OriginalGrantId AND f.IntegrationId=r.IntegrationId AND f.UserId=r.UserId;
GO
'''
section=old[:old.index('CREATE PROCEDURE dbo.AiExternalRevokeFamilyV2')]
section=re.sub(r'\bdbo\.AiExternalData(\w+)V2\b',r'dbo.AiRememberedData\1V1',section)
section=section.replace('dbo.AiCimdCredentialV1','dbo.AiRememberedAccessV1').replace('dbo.AiCimdInvocationV1','dbo.AiRememberedInvocationV1').replace('dbo.AiCimdFamilyV1','dbo.AiRememberedFamilyV1')
section=section.replace("w.ClientType='WEB'","w.ClientType='DESKTOP' AND w.ApplicationInstanceId IS NULL")
marker=' IF @approvalDeadline<@deadline SET @deadline=@approvalDeadline;'
section=change(section,marker,marker+'''
 DECLARE @root uniqueidentifier,@rootScopes tinyint,@rootDeadline datetime2(7);
 SELECT @root=ConnectionId FROM dbo.AiRememberedLeafV1 WHERE ShaleClientId=@t AND SessionId=@SessionId AND UserId=@u AND IntegrationId=@IntegrationId AND GrantId=@GrantId;
 EXEC dbo.AiRememberedRequireAuthorityV1 @root,0,@rootScopes OUTPUT,@rootDeadline OUTPUT;
 SET @mask=(@mask & @rootScopes);
 IF @rootDeadline<@deadline SET @deadline=@rootDeadline;''')
marker=' -- Reauthenticate after every housekeeping/authority lock; no stale pre-wait clock can authorize.'
section=change(section,marker,' EXEC dbo.AiRememberedRecordHandoffV1 @InvocationId,@CorrelationId;\n'+marker)
emit('remembered-v1-data.sql',view+section)
issue=module('AiExternalIssueV2').replace('dbo.AiExternalIssueV2','dbo.AiRememberedIssueV1',1)
a=issue.index(' INSERT dbo.AiCimdCredentialV1(');b=issue.index(' INSERT dbo.EntityActionAuditLog',a)
issue=issue[:a]+''' DECLARE @root uniqueidentifier;
 EXEC dbo.AiRememberedCreateRootV1 @s,@RefreshHash,@CorrelationId,@root OUTPUT;
 INSERT dbo.AiRememberedAccessV1(ShaleClientId,IntegrationId,UserId,GrantId,SessionId,CredentialHash,Kind,ScopeMask,Generation,IssuedAt,ExpiresAt)
 VALUES(@t,@i,@u,@GrantId,@s,@AccessHash,'ACCESS',@Scopes,0,@now,@accessExpiry);
'''+issue[b:]
redeem=module('AiExternalRedeemV2').replace('dbo.AiExternalRedeemV2','dbo.AiRememberedRedeemV1',1).replace('dbo.AiExternalIssueV2','dbo.AiRememberedIssueV1')
load=module('AiExternalLoadClientProofV2').replace('dbo.AiExternalLoadClientProofV2','dbo.AiRememberedLoadClientProofV1',1)
load=change(load,'@deadline datetime2(7);','@deadline datetime2(7),@root uniqueidentifier;')
a=load.index(" END ELSE IF @Kind='REFRESH' BEGIN");b=load.index('\n END;',a)
load=load[:a]+''' END ELSE IF @Kind='REFRESH' BEGIN
 SELECT @a=f.ApplicationId,@r=f.ApplicationRevision,@p=f.ApprovalId,@v=f.ApprovalVersion,@d=f.MetadataDigest,@e=f.ExternalClientId,@i=r.IntegrationId,@w=r.SecuritySessionId,@sc=r.ScopeMask,@m=f.AuthMethod,@k=f.CredentialId,@root=r.ConnectionId
 FROM dbo.AiRememberedRefreshV1 c JOIN dbo.AiRememberedConnectionV1 r ON r.ShaleClientId=c.ShaleClientId AND r.ConnectionId=c.ConnectionId
 JOIN dbo.AiCimdFamilyV1 f ON f.ShaleClientId=r.ShaleClientId AND f.SessionId=r.OriginalSessionId AND f.UserId=r.UserId AND f.IntegrationId=r.IntegrationId AND f.GrantId=r.OriginalGrantId
 WHERE r.ShaleClientId=@t AND r.UserId=@u AND c.CredentialHash=@Hash
 AND f.Issuer=@Issuer COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Issuer)=DATALENGTH(@Issuer)
 AND f.Resource=@Resource COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Resource)=DATALENGTH(@Resource);'''+load[b:]
needle=' EXEC dbo.AiExternalOAuthAuthorityV2 @a,@r,@p,@v,@d,@e,@Issuer,@Resource,@i,@w,@sc,@m,@k,1,@deadline OUTPUT;'
load=change(load,needle," IF @Kind='CODE' BEGIN"+needle+" END ELSE BEGIN\n IF @root IS NULL THROW 59501,'Credential unavailable.',1;\n EXEC dbo.AiRememberedRequireAuthorityV1 @root,1,@sc OUTPUT,@deadline OUTPUT;\n END;")
resolve=[]
for kind in ['Code','Refresh','Revocation']:
 name='AiRememberedResolve'+kind+'V1'
 if kind=='Code':
  resolve.append('CREATE PROCEDURE dbo.'+name+' @Hash varbinary(max),@External nvarchar(max),@Issuer nvarchar(max),@Resource nvarchar(max) AS BEGIN SET NOCOUNT ON; EXEC dbo.AiExternalResolveCodeV2 @Hash,@External,@Issuer,@Resource; END;');continue
 hashes='SELECT ShaleClientId,ConnectionId FROM dbo.AiRememberedRefreshV1 WHERE CredentialHash=@Hash'
 if kind=='Revocation':hashes+=' UNION SELECT a.ShaleClientId,l.ConnectionId FROM dbo.AiRememberedAccessV1 a JOIN dbo.AiRememberedLeafV1 l ON l.ShaleClientId=a.ShaleClientId AND l.SessionId=a.SessionId AND l.GrantId=a.GrantId AND l.IntegrationId=a.IntegrationId AND l.UserId=a.UserId WHERE a.CredentialHash=@Hash'
 resolve.append('CREATE PROCEDURE dbo.'+name+''' @Hash varbinary(max),@External nvarchar(max),@Issuer nvarchar(max),@Resource nvarchar(max)
 WITH EXECUTE AS OWNER AS BEGIN SET NOCOUNT ON;
 IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL OR @Hash IS NULL OR DATALENGTH(@Hash)<>32 THROW 59501,'Neutral resolver required.',1;
 SELECT DISTINCT r.ShaleClientId,r.UserId FROM ('''+hashes+''')c JOIN dbo.AiRememberedConnectionV1 r ON r.ShaleClientId=c.ShaleClientId AND r.ConnectionId=c.ConnectionId
 JOIN dbo.AiCimdFamilyV1 f ON f.ShaleClientId=r.ShaleClientId AND f.SessionId=r.OriginalSessionId AND f.GrantId=r.OriginalGrantId AND f.IntegrationId=r.IntegrationId AND f.UserId=r.UserId
 WHERE f.ExternalClientId=@External COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.ExternalClientId)=DATALENGTH(@External)
 AND f.Issuer=@Issuer COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Issuer)=DATALENGTH(@Issuer)
 AND f.Resource=@Resource COLLATE Latin1_General_100_BIN2 AND DATALENGTH(f.Resource)=DATALENGTH(@Resource);
 END;''')
emit('remembered-v1-oauth-generated.sql','\nGO\n'.join([issue,redeem,load]+resolve)+'\nGO\n')
