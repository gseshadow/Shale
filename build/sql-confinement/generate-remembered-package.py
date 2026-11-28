# Additive installation and read-only manifest generator. No predecessor mutations.
import argparse,hashlib,re
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2];B=ROOT/'build/sql-confinement';RES=ROOT/'shale-data/src/main/resources/ai';SQL=ROOT/'docs/sql/ai-integration'
p=argparse.ArgumentParser();p.add_argument('--check',action='store_true');CHECK=p.parse_args().check
q=lambda s:"N'"+s.replace("'","''")+"'"
h=lambda s:hashlib.sha256(s.encode('utf-16le')).hexdigest()
def emit(p,s):
 if CHECK:
  if not p.exists() or p.read_text()!=s:raise SystemExit('Stale remembered artifact '+str(p))
 else:p.write_text(s)
policy=(B/'remembered-v1-lifetime.sql').read_text();split=policy.index('CREATE TABLE dbo.AiRememberedUseV1')
parts=[policy[:split],(B/'remembered-v1-access.sql').read_text(),policy[split:]]
parts += [(B/n).read_text() for n in ['remembered-v1-refresh.sql','remembered-v1-authority.sql','remembered-v1-data.sql','remembered-v1-oauth-generated.sql','remembered-v1-public.sql']]
schema=[];modules={}
for text in parts:
 for chunk in re.split(r'(?im)^\s*GO\s*$',text):
  chunk=chunk.strip()
  if not chunk:continue
  m=re.search(r'CREATE (PROCEDURE|VIEW|TRIGGER) dbo\.(\w+)',chunk)
  if m:modules[m[2]]=chunk[m.start():].strip()
  else:schema.append(chunk)
roles={
 'AiRememberedCaseRuntimeV1':['AiRememberedData'+n+'V1' for n in ['Authenticate','SearchCases','GetCaseOverview','FinishCaseQuota','AuthorizeCaseHandoff','RecordCaseFailure']],
 'AiRememberedOAuthIssuerV1':['AiRemembered'+n+'V1' for n in ['LoadClientProof','Redeem','RefreshTokens','RevokeCredential']],
 'AiRememberedOAuthResolverV1':['AiRememberedResolve'+n+'V1' for n in ['Code','Refresh','Revocation']],
 'AiRememberedConnectionUserV1':['AiRememberedListConnectionsV1','AiRememberedDisconnectV1']}
tables=['AiRememberedConnectionV1','AiRememberedLeafV1','AiRememberedUseV1','AiRememberedRefreshV1','AiRememberedAccessV1','AiRememberedInvocationV1']
immutable={
 'AiRememberedConnectionV1':"IF UPDATE(ShaleClientId) OR UPDATE(ConnectionId) OR UPDATE(UserId) OR UPDATE(IntegrationId) OR UPDATE(ScopeMask) OR UPDATE(OriginalSessionId) OR UPDATE(OriginalGrantId) OR UPDATE(SecuritySessionId) OR UPDATE(ConsentedAt) THROW 59801,'Remembered ownership is immutable.',1; IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON i.Id=d.Id WHERE i.RefreshGeneration<d.RefreshGeneration OR (d.LastUsedAt IS NOT NULL AND (i.LastUsedAt IS NULL OR i.LastUsedAt<d.LastUsedAt)) OR (d.RevokedAt IS NOT NULL AND (i.RevokedAt IS NULL OR i.RevokedAt<>d.RevokedAt))) THROW 59801,'Remembered lifecycle is permanent.',1;",
 'AiRememberedRefreshV1':"IF UPDATE(ShaleClientId) OR UPDATE(ConnectionId) OR UPDATE(CredentialHash) OR UPDATE(Generation) OR UPDATE(IssuedAt) THROW 59801,'Remembered ownership is immutable.',1; IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON i.Id=d.Id WHERE (d.ConsumedAt IS NOT NULL AND (i.ConsumedAt IS NULL OR i.ConsumedAt<>d.ConsumedAt)) OR (d.RevokedAt IS NOT NULL AND (i.RevokedAt IS NULL OR i.RevokedAt<>d.RevokedAt))) THROW 59801,'Remembered lifecycle is permanent.',1;",
 'AiRememberedAccessV1':"IF UPDATE(ShaleClientId) OR UPDATE(IntegrationId) OR UPDATE(UserId) OR UPDATE(GrantId) OR UPDATE(SessionId) OR UPDATE(CredentialHash) OR UPDATE(Kind) OR UPDATE(ScopeMask) OR UPDATE(Generation) OR UPDATE(IssuedAt) OR UPDATE(ExpiresAt) THROW 59801,'Remembered ownership is immutable.',1; IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON i.Id=d.Id WHERE (d.RevokedAt IS NOT NULL AND (i.RevokedAt IS NULL OR i.RevokedAt<>d.RevokedAt)) OR (d.ConsumedAt IS NOT NULL AND (i.ConsumedAt IS NULL OR i.ConsumedAt<>d.ConsumedAt))) THROW 59801,'Remembered lifecycle is permanent.',1;"}
for table,body in immutable.items():
 name='AiRememberedImmutable'+table.removeprefix('AiRemembered')
 modules[name]='CREATE TRIGGER dbo.'+name+' ON dbo.'+table+" AFTER UPDATE,DELETE AS BEGIN SET NOCOUNT ON;IF NOT EXISTS(SELECT 1 FROM deleted) RETURN;IF NOT EXISTS(SELECT 1 FROM inserted) THROW 59801,'Remembered history is immutable.',1;"+body+' END;'
for table in ['AiRememberedLeafV1','AiRememberedUseV1']:
 name='AiRememberedAppendOnly'+table.removeprefix('AiRemembered');modules[name]='CREATE TRIGGER dbo.'+name+' ON dbo.'+table+" AFTER UPDATE,DELETE AS THROW 59801,'Remembered history is immutable.',1;"
modules['AiRememberedCompatibilityV1']="CREATE PROCEDURE dbo.AiRememberedCompatibilityV1 AS THROW 59800,'Private remembered compatibility metadata.',1;"
# Persisted source pins include the view and every private/public module and trigger.
objects=sorted(set(modules)|set(tables))
perms=[];expect=[]
for role,roots in roles.items():
 perms.append('CREATE ROLE '+role+' AUTHORIZATION dbo;')
 for name in roots:
  assert name in modules,name
  perms.append('GRANT EXECUTE ON dbo.'+name+' TO '+role+';');expect.append((role,name,'EXECUTE','G'))
for table in tables+['AiRememberedFamilyV1']:
 perms.append('DENY SELECT,INSERT,UPDATE,DELETE ON dbo.'+table+' TO public;')
 expect += [('public',table,permission,'D') for permission in ['SELECT','INSERT','UPDATE','DELETE']]
source=h('\n'.join(schema)+'\n'.join(modules.values())+'\n'.join(perms)+Path(__file__).read_text())
role_ids=','.join('DATABASE_PRINCIPAL_ID('+q(r)+')' for r in roles)
head='SET NOCOUNT ON;\n'
head+="IF NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=1 AND major_id=OBJECT_ID(N'dbo.AiRememberedCompatibilityV1') AND name=N'RememberedV1.Source' AND CONVERT(binary(32),value)=0x"+source+") THROW 59800,'Explicit remembered installation required; no fallback.',1;\n"
head+='DECLARE @RememberedObjects table(Name sysname PRIMARY KEY);INSERT @RememberedObjects VALUES '+','.join('('+q(n)+')' for n in objects)+';\n'
head+="IF EXISTS(SELECT 1 FROM sys.objects WHERE schema_id=SCHEMA_ID(N'dbo') AND name LIKE N'AiRemembered%' AND name NOT IN(SELECT Name FROM @RememberedObjects)) THROW 59800,'Unknown remembered object.',1;\n"
head+="IF (SELECT COUNT(*) FROM sys.objects WHERE schema_id=SCHEMA_ID(N'dbo') AND name IN(SELECT Name FROM @RememberedObjects))<>(SELECT COUNT(*) FROM @RememberedObjects) THROW 59800,'Incomplete remembered graph.',1;\n"
for name,body in modules.items():
 execute='-2' if 'WITH EXECUTE AS OWNER' in body else None
 head+="IF NOT EXISTS(SELECT 1 FROM sys.sql_modules m JOIN sys.objects o ON o.object_id=m.object_id JOIN sys.schemas s ON s.schema_id=o.schema_id WHERE o.object_id=OBJECT_ID("+q('dbo.'+name)+") AND COALESCE(o.principal_id,s.principal_id)=1 AND m.uses_ansi_nulls=1 AND m.uses_quoted_identifier=1 AND "+('m.execute_as_principal_id=-2' if execute else 'm.execute_as_principal_id IS NULL')+" AND HASHBYTES('SHA2_256',m.definition)=0x"+h(body)+") OR EXISTS(SELECT 1 FROM sys.crypt_properties WHERE major_id=OBJECT_ID("+q('dbo.'+name)+")) THROW 59800,'Remembered module drift: "+name+".',1;\n"
head+='DECLARE @RememberedPermissions table(PrincipalName sysname,ObjectName sysname,PermissionName sysname,PermissionState char(1));INSERT @RememberedPermissions VALUES '+','.join('('+','.join(q(x) for x in row)+')' for row in expect)+';\n'
head+="""IF EXISTS(SELECT 1 FROM @RememberedPermissions e WHERE NOT EXISTS(SELECT 1 FROM sys.database_permissions p WHERE p.class=1 AND p.major_id=OBJECT_ID(N'dbo.'+e.ObjectName) AND p.minor_id=0 AND p.grantee_principal_id=DATABASE_PRINCIPAL_ID(e.PrincipalName) AND p.permission_name COLLATE Latin1_General_100_BIN2=e.PermissionName COLLATE Latin1_General_100_BIN2 AND p.state COLLATE Latin1_General_100_BIN2=e.PermissionState COLLATE Latin1_General_100_BIN2 AND p.grantor_principal_id=1))
 OR EXISTS(SELECT 1 FROM sys.database_permissions p WHERE (p.class=1 AND OBJECT_NAME(p.major_id) IN(SELECT Name FROM @RememberedObjects) OR p.grantee_principal_id IN("""+role_ids+""")) AND NOT EXISTS(SELECT 1 FROM @RememberedPermissions e WHERE p.class=1 AND p.major_id=OBJECT_ID(N'dbo.'+e.ObjectName) AND p.minor_id=0 AND p.grantee_principal_id=DATABASE_PRINCIPAL_ID(e.PrincipalName) AND p.permission_name COLLATE Latin1_General_100_BIN2=e.PermissionName COLLATE Latin1_General_100_BIN2 AND p.state COLLATE Latin1_General_100_BIN2=e.PermissionState COLLATE Latin1_General_100_BIN2 AND p.grantor_principal_id=1)) THROW 59800,'Remembered capability drift.',1;
"""
for role in roles:
 head+="IF NOT EXISTS(SELECT 1 FROM sys.database_principals WHERE name="+q(role)+" AND type='R' AND owning_principal_id=1) THROW 59800,'Remembered role drift.',1;\n"
head+="IF EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id IN("+role_ids+")) THROW 59800,'Remembered nested role.',1;\n"
members=(B/'registry-v1-graph.sql').read_text();members=members[members.index(' DECLARE @RegistryMembers'):members.index(' /* Exact permissions:')]
members=members.replace("DATABASE_PRINCIPAL_ID(N'AiApplicationPublisher'),DATABASE_PRINCIPAL_ID(N'AiApplicationTenant')",role_ids)
members=members.replace(" INSERT @RegistryTokens VALUES(DATABASE_PRINCIPAL_ID(N'AiApplicationPublisher')),(DATABASE_PRINCIPAL_ID(N'AiApplicationTenant'));",' INSERT @RegistryTokens VALUES'+','.join('(DATABASE_PRINCIPAL_ID('+q(r)+'))' for r in roles)+';')
head+=members.replace('@Registry','@Remembered')
platform=(B/'registry-v1-graph.sql').read_text();platform=platform[platform.index(' DECLARE @RegistryEdition'):].rsplit('END;',1)[0]
platform=platform.replace("N'AiApplicationPublisher',N'AiApplicationTenant'",','.join(q(r) for r in roles))
platform=platform.replace("N''AiApplicationPublisher'',N''AiApplicationTenant''",','.join("N''"+r+"''" for r in roles))
platform=platform.replace("DATABASE_PRINCIPAL_ID(N''AiApplicationPublisher''),DATABASE_PRINCIPAL_ID(N''AiApplicationTenant'')",','.join("DATABASE_PRINCIPAL_ID(N''"+r+"'')" for r in roles))
head+=platform.replace('@Registry','@Remembered')

# Catalog inventory follows existing explicit-parent fingerprints; no old object or receipt is projected away.
graph=(RES/'registry-external-v2-catalog.sql').read_text();graph=graph[graph.index('DECLARE @C1Graph'):graph.index('IF @C1Graph IS NULL OR HASHBYTES')]
graph=graph.replace('@C1Graph','@RememberedGraph').replace('@C1Objects','@RememberedObjects')
graph=re.sub(r'p.grantee_principal_id IN\(DATABASE_PRINCIPAL_ID\(.*?\)\) ORDER BY', 'p.grantee_principal_id IN('+role_ids+') ORDER BY',graph)
# Empty module graphs are refused by the explicit count/pins. Nullable FK concatenation is still empty-safe.
graph='\n'.join(line.replace('@RememberedGraph+(SELECT','@RememberedGraph+COALESCE((SELECT').replace(".value('.','nvarchar(max)');",".value('.','nvarchar(max)'),N'');") if 'FROM sys.foreign_key_columns' in line else line for line in graph.splitlines())+'\n'
verify=head+graph+"DECLARE @RememberedSeal binary(32);SELECT @RememberedSeal=CONVERT(binary(32),value) FROM sys.extended_properties WHERE major_id=OBJECT_ID(N'dbo.AiRememberedCompatibilityV1') AND name=N'RememberedV1.Catalog';\nIF @RememberedSeal IS NULL OR @RememberedGraph IS NULL OR HASHBYTES('SHA2_256',@RememberedGraph)<>@RememberedSeal THROW 59800,'Remembered catalog drift; never refresh receipts.',1;\n"
# Native strict graph is checked before unchanged predecessor resources.
for out,oldname in [('registry-remembered-v1-catalog.sql','registry-dcr-v3-catalog.sql'),('authorization-remembered-v1-catalog.sql','authorization-dcr-v3-catalog.sql')]:
 body=(RES/oldname).read_text();emit(RES/out,verify+"\nDECLARE @RememberedPredecessor nvarchar(max)=CONVERT(nvarchar(max),0x"+body.encode('utf-16le').hex()+");EXEC sys.sp_executesql @RememberedPredecessor;\n")
batch_index=0
def batch(s):
 global batch_index
 batch_index+=1
 return 'DECLARE @RememberedBatch'+str(batch_index)+' nvarchar(max)=CONVERT(nvarchar(max),0x'+s.encode('utf-16le').hex()+');EXEC sys.sp_executesql @RememberedBatch'+str(batch_index)+';\n'

pre=(RES/'registry-dcr-v3-catalog.sql').read_text()
install="SET NOCOUNT ON;SET XACT_ABORT ON;SET ANSI_NULLS ON;SET QUOTED_IDENTIFIER ON;\nIF @@TRANCOUNT<>0 THROW 59800,'Fresh owner installation lease required.',1;\nBEGIN TRY BEGIN TRANSACTION;\n"
install+="IF EXISTS(SELECT 1 FROM dbo.AiProductCapability WHERE Enabled<>0) OR EXISTS(SELECT 1 FROM dbo.AiCimdProofControlV1 WHERE Enabled<>0) OR EXISTS(SELECT 1 FROM dbo.AiCimdOAuthControlV1 WHERE Enabled<>0) OR EXISTS(SELECT 1 FROM dbo.AiExternalControlV2 WHERE Enabled<>0) OR EXISTS(SELECT 1 FROM dbo.AiDcrControlV3 WHERE Enabled<>0) THROW 59800,'Serving controls must remain OFF.',1;\n"
install+=batch(pre)
install+="IF EXISTS(SELECT 1 FROM sys.objects WHERE schema_id=SCHEMA_ID(N'dbo') AND name LIKE N'AiRemembered%') THROW 59800,'Reconcile existing remembered installation; no automatic retry.',1;\n"
install+=''.join(batch(s) for s in schema)+''.join(batch(s) for s in modules.values())+'\n'.join(perms)+'\n'
install+="EXEC sys.sp_addextendedproperty @name=N'RememberedV1.Source',@value=0x"+source+",@level0type=N'SCHEMA',@level0name=N'dbo',@level1type=N'PROCEDURE',@level1name=N'AiRememberedCompatibilityV1';\n"
install+=head+graph+"DECLARE @InitialRememberedSeal binary(32)=HASHBYTES('SHA2_256',@RememberedGraph);IF @InitialRememberedSeal IS NULL THROW 59800,'Missing remembered graph.',1;\n"
install+="EXEC sys.sp_addextendedproperty @name=N'RememberedV1.Catalog',@value=@InitialRememberedSeal,@level0type=N'SCHEMA',@level0name=N'dbo',@level1type=N'PROCEDURE',@level1name=N'AiRememberedCompatibilityV1';\n"
install+=batch(verify)+batch(pre)+"COMMIT;END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK;THROW;END CATCH;\n"
emit(SQL/'remembered-mcp-v1.sql',install)
emit(SQL/'remembered-mcp-v1-verify.sql',verify)
emit(B/'remembered-v1-manifest.json',__import__('json').dumps({'Source':source,'Roles':roles,'Objects':objects,'Modules':{n:h(b) for n,b in modules.items()}},indent=2)+'\n')
print('Remembered public graph: '+str(len(modules))+' modules; '+str(len(roles))+' additive roles')
