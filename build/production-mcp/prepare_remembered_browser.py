"""Prepare a drift-bound remembered browser publication; read-only metadata/public files only."""
from pathlib import Path
import hashlib,json,shutil,zipfile,importlib.util,datetime,uuid
ROOT=Path(__file__).resolve().parents[2];BASE=ROOT/'work/production-mcp-remembered-connection';OLD=ROOT/'work/production-mcp-browser-timeout-84e8774b1da848fe95bc0c795a3ad2a9'
sha=lambda p:hashlib.sha256(p.read_bytes()).hexdigest().upper()
def prepare():
 server=Path(json.loads((BASE/'server-deployment-packet.json').read_text())['Path'])
 report=json.loads((server/'report.json').read_text())
 if report['Status']!='SERVER_DEPLOYED_HEALTHY_CONTROLS_OFF' or report['CandidateSHA256']!='DEE301FB05053CBCED6FA42E35C9B2B14C3D8D16C80CFB7D3333AF595D49F3A6':raise ValueError('Exact deployed server required')
 previous=json.loads((OLD/'report.json').read_text());oldplan=json.loads((OLD/'publication-plan.json').read_text())
 if previous['Status']!='BROWSER_PUBLISHED_VERIFIED_MCP_OFF' or not previous['Approved'] or sha(OLD/'publish.zip')!=previous['PublishZipSHA256']:raise ValueError('Reviewed current website required')
 spec=importlib.util.spec_from_file_location('current_browser',OLD/'publish_browser.py');m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
 trial=m.Trial(oldplan);stamp=trial.metadata()
 if trial.last_status!='Ready':raise ValueError('Website must be Ready')
 baseline=json.loads((OLD/'publish-files.json').read_text());m.files_match(OLD/'publish',baseline)
 if not trial.static_match(baseline):raise ValueError('Current public bundle drifted')
 trial.api_off()
 out=BASE/('rollout-browser-'+uuid.uuid4().hex);out.mkdir()
 for name in ('publish','rollback'):shutil.copytree(OLD/'publish',out/name)
 candidate=BASE/'public-wiring/candidate-artifacts/browser-candidate.zip'
 if sha(candidate)!='125CC77C2DCA930CB7D10721121DA4D28AA2267C31F55EBE5A2DE320E615A863':raise ValueError('Exact local website candidate required')
 with zipfile.ZipFile(candidate) as z:
  for name in z.namelist():
   target=(out/'publish'/name).resolve()
   if not target.is_relative_to((out/'publish').resolve()) or target==(out/'publish').resolve():raise ValueError('Candidate path refused')
   if name.endswith('/'):continue
   data=z.read(name)
   if target.exists() and name.startswith('assets/') and target.read_bytes()!=data:raise ValueError('Hashed asset collision')
   if name=='staticwebapp.config.json' and target.read_bytes()!=data:raise ValueError('Routing/header change outside scope')
   target.parent.mkdir(parents=True,exist_ok=True);target.write_bytes(data)
 for name in ('publish','rollback'):
  rows=[{'Path':p.relative_to(out/name).as_posix(),'SHA256':sha(p),'Bytes':p.stat().st_size} for p in sorted((out/name).rglob('*')) if p.is_file()]
  (out/(name+'-files.json')).write_text(json.dumps(rows,indent=2)+'\n')
  if name=='rollback':shutil.copyfile(OLD/'publish.zip',out/'rollback.zip')
  else:
   with zipfile.ZipFile(out/'publish.zip','w',zipfile.ZIP_DEFLATED) as z:
    for row in rows:z.write(out/name/row['Path'],row['Path'])
 for name in ('StaticSitesClient.exe','test_publish_browser.py','Publish-ProductionBrowserOff.ps1','preflight-publication.py'):shutil.copyfile(OLD/name,out/name)
 publisher=(OLD/'publish_browser.py').read_text()
 publisher=publisher.replace("print('PRODUCTION OAUTH BROWSER FIX: bounded 60-second authorization wait; MCP remains OFF.')","print('REMEMBERED MCP WEBSITE: consent disclosure and Settings Connected apps / Disconnect; MCP stays OFF.')")
 publisher=publisher.replace("print('Updates only the authorization wait/message. Normal login, case screens, API/tool/SQL deadlines and security headers are unchanged.')","print('Adds remembered-connection consent and account controls. Existing login/case flows, API/tool/SQL deadlines and security headers are preserved.')")
 publisher=publisher.replace("handle=open(PHASE.parent/name,'a+b')","handle=open(Path(r'C:\\Eclipse\\Workspace\\shale-parent\\work')/name,'a+b')")
 (out/'publish_browser.py').write_text(publisher)
 plan=dict(oldplan);plan.update(BaselineUpdated=stamp,BaselineStatus='Ready',PublishZipSHA256=sha(out/'publish.zip'),RollbackZipSHA256=sha(out/'rollback.zip'),PreviousAttemptReport=str(OLD/'report.json'),ChangeScope='Remembered OAuth consent disclosure and authenticated Connected apps/Disconnect in existing Settings; existing ordinary workflows/security headers/API origin unchanged')
 (out/'publication-plan.json').write_text(json.dumps(plan,indent=2)+'\n')
 (out/'current-site-metadata.json').write_text(json.dumps({'BaselineUpdated':stamp,'Status':'Ready','NoCredentialsRetrieved':True,'SiteId':plan['SiteId'],'Origin':plan['Origin'],'DefaultHost':plan['DefaultHost']},indent=2)+'\n')
 (out/'capture-report.json').write_text(json.dumps({'CapturedFiles':baseline,'AllPublicBaselineHashesVerified':True,'Source':'Prior reviewed published bundle plus fresh exact public-byte and site-metadata verification','NoCredentialsRetrieved':True},indent=2)+'\n')
 paths=[out/n for n in ('publish_browser.py','Publish-ProductionBrowserOff.ps1','StaticSitesClient.exe','publication-plan.json','publish-files.json','rollback-files.json','publish.zip','rollback.zip','capture-report.json')]
 paths += [server/'report.json',server/'operator-ordinary-smoke-confirmation.json',BASE/'public-wiring/verification-report.json',candidate]
 (out/'pinned-files.json').write_text(json.dumps([{'Path':str(p),'SHA256':sha(p)} for p in paths],indent=2)+'\n')
 (BASE/'browser-publication-packet.json').write_text(json.dumps({'Path':str(out),'Status':'PREPARED_NOT_AUTHORIZED','PublishZipSHA256':plan['PublishZipSHA256'],'RollbackZipSHA256':plan['RollbackZipSHA256']},indent=2)+'\n')
 print(json.dumps({'Path':str(out),'CurrentPublicBytesVerified':True,'NoSecretsRetrieved':trial.token is None,'PublishZipSHA256':plan['PublishZipSHA256'],'RollbackZipSHA256':plan['RollbackZipSHA256']}))
if __name__=='__main__':prepare()
