# Additive installation and read-only manifest generator. No predecessor mutations.
import argparse,hashlib,re
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2];B=ROOT/'build/sql-confinement';RES=ROOT/'shale-data/src/main/resources/ai';SQL=ROOT/'docs/sql/ai-integration'
p=argparse.ArgumentParser();p.add_argument('--check',action='store_true');CHECK=p.parse_args().check
q=lambda s:"N'"+s.replace("'","''")+"'"
h=lambda s:hashlib.sha256(s.encode('utf-16le')).hexdigest()
def emit(p,s):
 if CHECK:
  if not p.exists() or p.read_text()!=s:raise SystemExit('Stale until-revoked artifact '+str(p))
 else:p.write_text(s)
parts=[(B/n).read_text() for n in ['until-revoked-v1-policy.sql','until-revoked-v1-runtime.sql']]
schema=[];modules={}
for text in parts:
 for chunk in re.split(r'(?im)^\s*GO\s*$',text):
  chunk=chunk.strip()
  if not chunk:continue
  m=re.search(r'CREATE (PROCEDURE|VIEW|TRIGGER) dbo\.(\w+)',chunk)
  if m:modules[m[2]]=chunk[m.start():].strip()
  else:schema.append(chunk)
roles=__import__('json').loads((B/'until-revoked-v1-roles.json').read_text())
tables=['AiUntilRevokedApprovalV1']
modules['AiPersistentCompatibilityV1']="CREATE PROCEDURE dbo.AiPersistentCompatibilityV1 AS THROW 59800,'Private until-revoked compatibility metadata.',1;"
# Persisted source pins include the view and every private/public module and trigger.
objects=sorted(set(modules)|set(tables))
perms=[];expect=[]
for role,roots in roles.items():
 perms.append('CREATE ROLE '+role+' AUTHORIZATION dbo;')
 for name in roots:
  assert name in modules,name
  perms.append('GRANT EXECUTE ON dbo.'+name+' TO '+role+';');expect.append((role,name,'EXECUTE','G'))
for table in tables+[n for n,body in modules.items() if body.startswith('CREATE VIEW')]:
 perms.append('DENY SELECT,INSERT,UPDATE,DELETE ON dbo.'+table+' TO public;')
 expect += [('public',table,permission,'D') for permission in ['SELECT','INSERT','UPDATE','DELETE']]
source=h('\n'.join(schema)+'\n'.join(modules.values())+'\n'.join(perms)+Path(__file__).read_text())
role_ids=','.join('DATABASE_PRINCIPAL_ID('+q(r)+')' for r in roles)
head='SET NOCOUNT ON;\n'
head+="IF NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=1 AND major_id=OBJECT_ID(N'dbo.AiPersistentCompatibilityV1') AND name=N'PersistentV1.Source' AND CONVERT(binary(32),value)=0x"+source+") THROW 59800,'Explicit until-revoked installation required; no fallback.',1;\n"
head+='DECLARE @PersistentObjects table(Name sysname PRIMARY KEY);INSERT @PersistentObjects VALUES '+','.join('('+q(n)+')' for n in objects)+';\n'
head+="IF EXISTS(SELECT 1 FROM sys.objects WHERE schema_id=SCHEMA_ID(N'dbo') AND (name LIKE N'AiPersistent%' OR name LIKE N'AiUntilRevoked%') AND name NOT IN(SELECT Name FROM @PersistentObjects)) THROW 59800,'Unknown until-revoked object.',1;\n"
head+="IF (SELECT COUNT(*) FROM sys.objects WHERE schema_id=SCHEMA_ID(N'dbo') AND name IN(SELECT Name FROM @PersistentObjects))<>(SELECT COUNT(*) FROM @PersistentObjects) THROW 59800,'Incomplete until-revoked graph.',1;\n"
for name,body in modules.items():
 execute='-2' if 'WITH EXECUTE AS OWNER' in body else None
 head+="IF NOT EXISTS(SELECT 1 FROM sys.sql_modules m JOIN sys.objects o ON o.object_id=m.object_id JOIN sys.schemas s ON s.schema_id=o.schema_id WHERE o.object_id=OBJECT_ID("+q('dbo.'+name)+") AND COALESCE(o.principal_id,s.principal_id)=1 AND m.uses_ansi_nulls=1 AND m.uses_quoted_identifier=1 AND "+('m.execute_as_principal_id=-2' if execute else 'm.execute_as_principal_id IS NULL')+" AND HASHBYTES('SHA2_256',m.definition)=0x"+h(body)+") OR EXISTS(SELECT 1 FROM sys.crypt_properties WHERE major_id=OBJECT_ID("+q('dbo.'+name)+")) THROW 59800,'Persistent module drift: "+name+".',1;\n"
head+='DECLARE @PersistentPermissions table(PrincipalName sysname,ObjectName sysname,PermissionName sysname,PermissionState char(1));INSERT @PersistentPermissions VALUES '+','.join('('+','.join(q(x) for x in row)+')' for row in expect)+';\n'
head+="""IF EXISTS(SELECT 1 FROM @PersistentPermissions e WHERE NOT EXISTS(SELECT 1 FROM sys.database_permissions p WHERE p.class=1 AND p.major_id=OBJECT_ID(N'dbo.'+e.ObjectName) AND p.minor_id=0 AND p.grantee_principal_id=DATABASE_PRINCIPAL_ID(e.PrincipalName) AND p.permission_name COLLATE Latin1_General_100_BIN2=e.PermissionName COLLATE Latin1_General_100_BIN2 AND p.state COLLATE Latin1_General_100_BIN2=e.PermissionState COLLATE Latin1_General_100_BIN2 AND p.grantor_principal_id=1))
 OR EXISTS(SELECT 1 FROM sys.database_permissions p WHERE (p.class=1 AND OBJECT_NAME(p.major_id) IN(SELECT Name FROM @PersistentObjects) OR p.grantee_principal_id IN("""+role_ids+""")) AND NOT EXISTS(SELECT 1 FROM @PersistentPermissions e WHERE p.class=1 AND p.major_id=OBJECT_ID(N'dbo.'+e.ObjectName) AND p.minor_id=0 AND p.grantee_principal_id=DATABASE_PRINCIPAL_ID(e.PrincipalName) AND p.permission_name COLLATE Latin1_General_100_BIN2=e.PermissionName COLLATE Latin1_General_100_BIN2 AND p.state COLLATE Latin1_General_100_BIN2=e.PermissionState COLLATE Latin1_General_100_BIN2 AND p.grantor_principal_id=1)) THROW 59800,'Persistent capability drift.',1;
"""
for role in roles:
 head+="IF NOT EXISTS(SELECT 1 FROM sys.database_principals WHERE name="+q(role)+" AND type='R' AND owning_principal_id=1) THROW 59800,'Persistent role drift.',1;\n"
head+="IF EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id IN("+role_ids+")) THROW 59800,'Persistent nested role.',1;\n"
members=(B/'registry-v1-graph.sql').read_text();members=members[members.index(' DECLARE @RegistryMembers'):members.index(' /* Exact permissions:')]
members=members.replace("DATABASE_PRINCIPAL_ID(N'AiApplicationPublisher'),DATABASE_PRINCIPAL_ID(N'AiApplicationTenant')",role_ids)
members=members.replace(" INSERT @RegistryTokens VALUES(DATABASE_PRINCIPAL_ID(N'AiApplicationPublisher')),(DATABASE_PRINCIPAL_ID(N'AiApplicationTenant'));",' INSERT @RegistryTokens VALUES'+','.join('(DATABASE_PRINCIPAL_ID('+q(r)+'))' for r in roles)+';')
head+=members.replace('@Registry','@Persistent')
platform=(B/'registry-v1-graph.sql').read_text();platform=platform[platform.index(' DECLARE @RegistryEdition'):].rsplit('END;',1)[0]
platform=platform.replace("N'AiApplicationPublisher',N'AiApplicationTenant'",','.join(q(r) for r in roles))
platform=platform.replace("N''AiApplicationPublisher'',N''AiApplicationTenant''",','.join("N''"+r+"''" for r in roles))
platform=platform.replace("DATABASE_PRINCIPAL_ID(N''AiApplicationPublisher''),DATABASE_PRINCIPAL_ID(N''AiApplicationTenant'')",','.join("DATABASE_PRINCIPAL_ID(N''"+r+"'')" for r in roles))
head+=platform.replace('@Registry','@Persistent')

# Catalog inventory follows existing explicit-parent fingerprints; no old object or receipt is projected away.
graph=(RES/'registry-external-v2-catalog.sql').read_text();graph=graph[graph.index('DECLARE @C1Graph'):graph.index('IF @C1Graph IS NULL OR HASHBYTES')]
graph=graph.replace('@C1Graph','@PersistentGraph').replace('@C1Objects','@PersistentObjects')
graph=re.sub(r'p.grantee_principal_id IN\(DATABASE_PRINCIPAL_ID\(.*?\)\) ORDER BY', 'p.grantee_principal_id IN('+role_ids+') ORDER BY',graph)
# Empty module graphs are refused by the explicit count/pins. Nullable FK concatenation is still empty-safe.
graph='\n'.join(line.replace('@PersistentGraph+(SELECT','@PersistentGraph+COALESCE((SELECT').replace(".value('.','nvarchar(max)');",".value('.','nvarchar(max)'),N'');") if 'FROM sys.foreign_key_columns' in line else line for line in graph.splitlines())+'\n'
verify=head+graph+"DECLARE @PersistentSeal binary(32);SELECT @PersistentSeal=CONVERT(binary(32),value) FROM sys.extended_properties WHERE major_id=OBJECT_ID(N'dbo.AiPersistentCompatibilityV1') AND name=N'PersistentV1.Catalog';\nIF @PersistentSeal IS NULL OR @PersistentGraph IS NULL OR HASHBYTES('SHA2_256',@PersistentGraph)<>@PersistentSeal THROW 59800,'Persistent catalog drift; never refresh receipts.',1;\n"
# Native strict graph is checked before unchanged predecessor resources.
for out,oldname in [('registry-until-revoked-v1-catalog.sql','registry-remembered-v1-catalog.sql'),('authorization-until-revoked-v1-catalog.sql','authorization-remembered-v1-catalog.sql')]:
 body=(RES/oldname).read_text();emit(RES/out,verify)
batch_index=0
def batch(s):
 global batch_index
 batch_index+=1
 return 'DECLARE @PersistentBatch'+str(batch_index)+' nvarchar(max)=CONVERT(nvarchar(max),0x'+s.encode('utf-16le').hex()+');EXEC sys.sp_executesql @PersistentBatch'+str(batch_index)+';\n'

pre=(RES/'registry-remembered-v1-catalog.sql').read_text()
install="SET NOCOUNT ON;SET XACT_ABORT ON;SET ANSI_NULLS ON;SET QUOTED_IDENTIFIER ON;\nIF @@TRANCOUNT<>0 THROW 59800,'Fresh owner installation lease required.',1;\nBEGIN TRY BEGIN TRANSACTION;\n"
install+="IF EXISTS(SELECT 1 FROM dbo.AiProductCapability WHERE Enabled<>0) OR EXISTS(SELECT 1 FROM dbo.AiCimdProofControlV1 WHERE Enabled<>0) OR EXISTS(SELECT 1 FROM dbo.AiCimdOAuthControlV1 WHERE Enabled<>0) OR EXISTS(SELECT 1 FROM dbo.AiExternalControlV2 WHERE Enabled<>0) OR EXISTS(SELECT 1 FROM dbo.AiDcrControlV3 WHERE Enabled<>0) THROW 59800,'Serving controls must remain OFF.',1;\n"
install+=batch(pre)
install+="IF EXISTS(SELECT 1 FROM sys.objects WHERE schema_id=SCHEMA_ID(N'dbo') AND (name LIKE N'AiPersistent%' OR name LIKE N'AiUntilRevoked%')) THROW 59800,'Reconcile existing until-revoked installation; no automatic retry.',1;\n"
install+=''.join(batch(s) for s in schema)+''.join(batch(s) for s in modules.values())+'\n'.join(perms)+'\n'
install+="EXEC sys.sp_addextendedproperty @name=N'PersistentV1.Source',@value=0x"+source+",@level0type=N'SCHEMA',@level0name=N'dbo',@level1type=N'PROCEDURE',@level1name=N'AiPersistentCompatibilityV1';\n"
install+=head+graph+"DECLARE @InitialPersistentSeal binary(32)=HASHBYTES('SHA2_256',@PersistentGraph);IF @InitialPersistentSeal IS NULL THROW 59800,'Missing until-revoked graph.',1;\n"
install+="EXEC sys.sp_addextendedproperty @name=N'PersistentV1.Catalog',@value=@InitialPersistentSeal,@level0type=N'SCHEMA',@level0name=N'dbo',@level1type=N'PROCEDURE',@level1name=N'AiPersistentCompatibilityV1';\n"
install+=batch(verify)+batch(pre)+"COMMIT;END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK;THROW;END CATCH;\n"
emit(SQL/'until-revoked-mcp-v1.sql',install)
emit(SQL/'until-revoked-mcp-v1-verify.sql',verify+batch(pre))
emit(B/'until-revoked-v1-manifest.json',__import__('json').dumps({'Source':source,'Roles':roles,'Objects':objects,'Modules':{n:h(b) for n,b in modules.items()}},indent=2)+'\n')
print('Until-revoked public graph: '+str(len(modules))+' modules; '+str(len(roles))+' additive roles')
