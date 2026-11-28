"""Prepare the additive, default-OFF until-revoked schema packet. Offline only."""
import argparse,hashlib,importlib.util,json,shutil
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
GATE='INSTALL_SHALE_MCP_UNTIL_REVOKED_SCHEMA_OFF'
def digest(path):return hashlib.sha256(path.read_bytes()).hexdigest().upper()
def prepare(destination):
 destination=destination.resolve();work=(ROOT/'work').resolve()
 if not destination.is_relative_to(work) or destination.exists():raise ValueError('New packet under work required')
 spec=importlib.util.spec_from_file_location('predecessor',ROOT/'build/production-mcp/prepare_packet.py');base=importlib.util.module_from_spec(spec);spec.loader.exec_module(base)
 destination.mkdir(parents=True)
 sources={
  'install.sql':'docs/sql/ai-integration/until-revoked-mcp-v1.sql',
  'verify.sql':'docs/sql/ai-integration/until-revoked-mcp-v1-verify.sql',
  'source-manifest.json':'build/sql-confinement/until-revoked-v1-manifest.json',
  'controller.ps1':'build/production-mcp/UntilRevokedSchema.ps1',
  'operator.ps1':'build/production-mcp/Start-UntilRevokedSchema.ps1',
  'CleanSql.cs':'build/azure-mcp-acceptance/CleanSql.cs',
 }
 for name,source in sources.items():shutil.copyfile(ROOT/source,destination/name)
 (destination/'session.sql').write_text(base.SESSION,encoding='utf-8')
 hashes={name:digest(destination/name) for name in [*sources,'session.sql']}
 manifest={'Status':'PREPARED_NOT_AUTHORIZED','Target':'shale.database.windows.net/Shale','Gate':GATE,
  'Scope':'Additive until-revoked approval schema and seven empty roles only. All serving controls stay OFF.',
  'Source':json.loads((destination/'source-manifest.json').read_text())['Source'],
  'Forbidden':['user provisioning','password changes','business data reads or edits','app settings','deployment','restart','activation'],
  'Files':hashes,'Recovery':'One schema transaction. Reconcile uncertain results; no automatic retry, drop or receipt repair.'}
 (destination/'manifest.json').write_text(json.dumps(manifest,indent=2)+'\n',encoding='utf-8')
 return digest(destination/'manifest.json')
if __name__=='__main__':
 p=argparse.ArgumentParser();p.add_argument('destination',type=Path);a=p.parse_args();print(prepare(a.destination))

