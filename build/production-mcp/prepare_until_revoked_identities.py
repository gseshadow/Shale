"""Offline packet preparation; never connects to Azure/SQL or generates credentials."""
import argparse,hashlib,json,shutil
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2];B=ROOT/'build/production-mcp'
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest().upper()
def prepare(out):
 out=out.resolve()
 if not out.is_relative_to((ROOT/'work').resolve()) or out.exists():raise ValueError('Fresh work packet required')
 schema=ROOT/'work/production-mcp-remembered-connection/approval-lifetime-correction/schema-review-20261127'
 report=json.loads((schema/'operator-report.json').read_text())
 if sha(schema/'manifest.json')!='1A8E6FDAB1BC05A770C3A071F9B0F95D9F004688E0E3084C0CFABE79696A24E0' or report['ManifestSHA256']!='1A8E6FDAB1BC05A770C3A071F9B0F95D9F004688E0E3084C0CFABE79696A24E0' or report['Status']!='UNTIL_REVOKED_SCHEMA_INSTALLED_CONTROLS_OFF' or not report['ControlsOffVerified']:raise ValueError('Completed schema required')
 sources={
 'controller.ps1':B/'UntilRevokedIdentities.ps1','operator.ps1':B/'Start-UntilRevokedIdentities.ps1',
 'owner-helper.ps1':B/'UntilRevokedSchema.ps1','CleanSql.cs':ROOT/'build/azure-mcp-acceptance/CleanSql.cs',
 'session.sql':schema/'session.sql','verify.sql':schema/'verify.sql','schema-report.json':schema/'operator-report.json',
 'identities.template.sql':B/'until-revoked-identities.template.sql','preservation.sql':B/'until-revoked-identities-preservation.sql',
 'native.sql':ROOT/'work/production-mcp-identities-3612d17733aa4081a4d9eb5917f66a7c/native-identity-readonly.sql',
 'connection.ps1':ROOT/'work/production-mcp-identities-3612d17733aa4081a4d9eb5917f66a7c/SqlConnection.ps1'}
 out.mkdir(parents=True)
 for name,p in sources.items():shutil.copyfile(p,out/name)
 roles={'case': 'AiPersistentCaseRuntimeV1', 'issuer': 'AiPersistentOAuthIssuerV1', 'resolver': 'AiPersistentOAuthResolverV1', 'connections': 'AiPersistentConnectionUserV1', 'browser': 'AiPersistentOAuthBrowserV1', 'onboarding': 'AiPersistentOnboardingV1', 'approval': 'AiPersistentApplicationTenantV1'}
 (out/'identities.json').write_text(json.dumps([{'ProposedNewUser':'shale_prod_ai_persistent_'+n+'_v1','Role':r} for n,r in roles.items()],indent=2)+'\n')
 hashes={name:sha(out/name) for name in [*sources,'identities.json']}
 manifest={'Status':'PREPARED_NOT_AUTHORIZED','Target':'shale.database.windows.net/Shale','Gate':'PROVISION_SHALE_MCP_UNTIL_REVOKED_IDENTITIES_OFF','SchemaManifestSHA256':report['ManifestSHA256'],'Files':hashes,'Scope':'Seven new contained SQL identities and sole capability memberships. Existing identities unchanged. Serving controls OFF.','Recovery':'Verified DPAPI CurrentUser recovery copy before SQL; preserve uncertainty, no automatic retry/rotation/drop.'}
 (out/'manifest.json').write_text(json.dumps(manifest,indent=2)+'\n');return sha(out/'manifest.json')
if __name__=='__main__':
 p=argparse.ArgumentParser();p.add_argument('destination',type=Path);a=p.parse_args();print(prepare(a.destination))
