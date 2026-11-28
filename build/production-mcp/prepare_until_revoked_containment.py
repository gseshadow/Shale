"""Prepare an OFF containment review packet offline; never invokes recovery or Azure/SQL."""
import argparse,hashlib,json,shutil
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
SOURCE=ROOT/'work/production-mcp-remembered-connection/rollout-standing-correction-ad7eef8250834fadb1bf1597c5ac2a0b'
PROOF=ROOT/'work/production-mcp-remembered-connection/rollout-standing-request-timing-298d052c10a34532b3f358cb1e9ff2b7/reconciliation-report.json'
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest().upper()
def prepare(out):
 out=out.resolve()
 if not out.is_relative_to((ROOT/'work').resolve()) or out.exists():raise ValueError('Fresh work packet required')
 proof=json.loads(PROOF.read_text())
 if proof['Status']!='DEPLOYMENT_RECONCILED_READY_CONTROLS_UNCHANGED' or not proof['NoSqlOrSettingsWrites']:raise ValueError('Recorded unchanged controls required')
 out.mkdir(parents=True)
 names=['ProductionStanding.ps1','ProductionStandingAdapters.ps1','PrivateAzureTransport.ps1','HermesProcess.ps1','Recover-ProductionStandingOff.ps1','standing-plan.json','journal.json','app-settings-before.dpapi.json']
 recovery=json.loads((SOURCE/'journal.json').read_text())['LatestRecovery']
 if not isinstance(recovery,int) or not 1<=recovery<=1000:raise ValueError('Recorded recovery required')
 names.append(f'control-recovery-{recovery}.dpapi.json')
 for n in names:shutil.copyfile(SOURCE/n,out/n)
 shutil.copytree(SOURCE/'sql',out/'sql')
 plan=json.loads((out/'standing-plan.json').read_text());plan.update(ServerSHA256=proof['CandidateSHA256'],StartupFingerprint=proof['StartupFingerprint'],ContainmentOnly=True,RecoverySource=str(SOURCE),Scope='OFF only for recorded SQL/app controls and participating tenant policies; no activation or business edits')
 (out/'standing-plan.json').write_text(json.dumps(plan,indent=2)+'\n')
 adapter=out/'ProductionStandingAdapters.ps1';body=adapter.read_text();old='/home/site/wwwroot/shale-mcp-dormant-c56ae57b32374c40b4f151db94d98373.jar';assert body.count(old)==2
 adapter.write_text(body.replace(old,'/home/site/wwwroot/shale-mcp-dormant-298d052c10a34532b3f358cb1e9ff2b7.jar'))
 shutil.copyfile(PROOF,out/'deployed-reconciliation.json')
 files=sorted(p for p in out.rglob('*') if p.is_file())
 shared=[ROOT/'build/production-mcp/ProductionDormantConfiguration.ps1',ROOT/'build/production-mcp/RememberedSchema.ps1']
 pins=[{'Path':str(p),'SHA256':sha(p)} for p in files+shared]
 (out/'pinned-files.json').write_text(json.dumps(pins,indent=2)+'\n')
 manifest={'Status':'PREPARED_NOT_AUTHORIZED','Gate':'DISABLE_SHALE_MCP_STANDING_PRODUCTION','Target':'shale-api/Shale','Purpose':'Temporarily contain MCP before separately approved until-revoked rollout','NoSecretDecryptionDuringPreparation':True,'NoProductionChanges':True,'RecoveryBindingPhase':plan['PhaseId'],'ServerSHA256':plan['ServerSHA256'],'StartupFingerprint':plan['StartupFingerprint'],'PinsSHA256':sha(out/'pinned-files.json'),'Scope':'Disable recorded global SQL/application controls and recorded tenant policies. Normal API remains running; app flags briefly restart it. Drift stops overwrites. No deployment, new approval, password change or Case business edits.'}
 (out/'containment-manifest.json').write_text(json.dumps(manifest,indent=2)+'\n');return sha(out/'containment-manifest.json')
if __name__=='__main__':
 p=argparse.ArgumentParser();p.add_argument('destination',type=Path);a=p.parse_args();print(prepare(a.destination))
