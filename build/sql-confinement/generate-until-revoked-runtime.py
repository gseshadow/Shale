"""Generate additive until-revoked procedure copies. Never modify predecessor inputs."""
import argparse,json,re
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2];B=ROOT/'build/sql-confinement'
p=argparse.ArgumentParser();p.add_argument('--check',action='store_true');CHECK=p.parse_args().check
inputs=['external-v2-modules.sql','remembered-v1-lifetime.sql','remembered-v1-refresh.sql','remembered-v1-authority.sql','remembered-v1-data.sql','remembered-v1-oauth-generated.sql','remembered-v1-public.sql']
modules={}
for name in inputs:
 for chunk in re.split(r'(?im)^\s*GO\s*$',(B/name).read_text()):
  match=re.search(r'CREATE (?:PROCEDURE|VIEW) dbo\.(\w+)',chunk)
  if match:modules[match[1]]=chunk[match.start():].strip()

def rename(name):
 if name.startswith('AiRemembered') and name.endswith('V1'):return 'AiPersistentRemembered'+name[len('AiRemembered'):]
 if name.startswith('AiExternal') and name.endswith('V2'):return 'AiPersistent'+name[len('AiExternal'):-2]+'V1'
 raise AssertionError(name)
roots={
'AiPersistentCaseRuntimeV1':['AiRememberedData'+n+'V1' for n in ['Authenticate','SearchCases','GetCaseOverview','FinishCaseQuota','AuthorizeCaseHandoff','RecordCaseFailure']],
'AiPersistentOAuthIssuerV1':['AiRemembered'+n+'V1' for n in ['LoadClientProof','Redeem','RefreshTokens','RevokeCredential']],
'AiPersistentOAuthResolverV1':['AiRememberedResolve'+n+'V1' for n in ['Code','Refresh','Revocation']],
'AiPersistentConnectionUserV1':['AiRememberedListConnectionsV1','AiRememberedDisconnectV1'],
'AiPersistentOAuthBrowserV1':['AiExternal'+n+'V2' for n in ['LoadClient','BeginOAuth','FindOAuthIntent','ApproveOAuth','CompleteOAuth','DenyOAuth']],
'AiPersistentOnboardingV1':['AiExternalGetOnboardingV2']}
selected=set(n for values in roots.values() for n in values)
while True:
 prior=len(selected)
 for name in list(selected):
  if name not in modules:raise AssertionError('Missing module '+name)
  selected.update(n for n in re.findall(r'\bdbo\.(\w+)',modules[name]) if n in modules and n.startswith(('AiExternal','AiRemembered')) and n.endswith(('V1','V2')))
 if len(selected)==prior:break
output=[]
for name in sorted(selected,key=lambda n:('CREATE VIEW' not in modules[n],n)):
 text=modules[name]
 text=re.sub(r'\bdbo\.(\w+)',lambda m:'dbo.'+rename(m[1]) if m[1] in selected else m[0],text)
 if name=='AiExternalGetOnboardingV2':
  needle='p.RowVer AS ApprovalVersion';assert text.count(needle)==1
  text=text.replace(needle,needle+',CONVERT(bit,CASE WHEN trust.Id IS NULL THEN 0 ELSE 1 END) AS UntilRevoked')
  needle='  WHERE u.Id=@u';assert text.count(needle)==1
  text=text.replace(needle,'  LEFT JOIN dbo.AiUntilRevokedTrustV1 trust ON trust.ShaleClientId=p.ShaleClientId AND trust.ApprovalId=p.ApprovalId\n'+needle)
 else:
  # All replacements are read references: none of these procedures may mutate either predecessor table.
  assert not re.search(r'(?i)(?:INSERT(?:\s+INTO)?|UPDATE|DELETE(?:\s+FROM)?)\s+dbo\.(?:AiTenantApplicationApproval|AiIntegrationRegistration)\b',text),name
  text=text.replace('dbo.AiTenantApplicationApproval','dbo.AiUntilRevokedTenantApprovalV1').replace('dbo.AiIntegrationRegistration','dbo.AiUntilRevokedIntegrationV1')
 output.append(text+';\nGO\n' if not text.endswith(';') else text+'\nGO\n')
wrappers=r"""
/* Narrow ownership-chain wrappers preserve the frozen, audited request/decision contracts.
   The explicit persistent grant is a separate SQL call; missing trust denies successor authority. */
CREATE PROCEDURE dbo.AiPersistentRequestApplicationV1
 @ApplicationId uniqueidentifier,@ExpectedApplicationRowVer varbinary(max),@ScopeMask tinyint,@CorrelationId uniqueidentifier
AS BEGIN SET NOCOUNT ON;EXEC dbo.AiRequestApplicationV1 @ApplicationId,@ExpectedApplicationRowVer,@ScopeMask,@CorrelationId;END;
GO
CREATE PROCEDURE dbo.AiPersistentDecideApplicationV1
 @ApprovalId uniqueidentifier,@ExpectedRowVer varbinary(max),@Decision varchar(16),@ScopeMask tinyint,@Days int,@CorrelationId uniqueidentifier
AS BEGIN
 SET NOCOUNT ON;
 IF @Decision='APPROVE' AND (@Days IS NULL OR @Days<>90) THROW 59820,'Persistent approval staging contract required.',1;
 EXEC dbo.AiDecideApplicationV1 @ApprovalId,@ExpectedRowVer,@Decision,@ScopeMask,@Days,@CorrelationId;
END;
GO
"""
roles={role:[rename(n) for n in names] for role,names in roots.items()}
roles['AiPersistentApplicationTenantV1']=['AiPersistentRequestApplicationV1','AiPersistentDecideApplicationV1','AiGrantUntilRevokedApprovalV1']
result='/* Generated additive runtime; predecessor schema/modules/receipts remain unchanged. */\n'+''.join(output)+wrappers
for path,text in [(B/'until-revoked-v1-runtime.sql',result),(B/'until-revoked-v1-roles.json',json.dumps(roles,indent=2)+'\n')]:
 if CHECK:
  if not path.exists() or path.read_text()!=text:raise SystemExit('Stale until-revoked runtime: '+str(path))
 else:path.write_text(text)
print('Until-revoked runtime: '+str(len(selected))+' copied procedures/views; '+str(len(roles))+' isolated capability roles')
