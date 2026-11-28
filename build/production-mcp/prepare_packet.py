"""Prepare an offline production MCP review packet. Never runs Azure or SQL."""
import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import zipfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
API = 'https://api.myshale.com'
BROWSER = 'https://app.myshale.com'
DATABASE = 'Shale'
CONTROLS = ('SHALE_AI_ENABLED','SHALE_AI_MCP_ENABLED','SHALE_AI_MCP_CASEDATACOMPOSITIONENABLED',
    'SHALE_AI_MCP_SEARCHCASESENABLED','SHALE_AI_MCP_GETCASEOVERVIEWENABLED',
    'SHALE_AI_OAUTH_COMPOSITIONENABLED','SHALE_AI_OAUTH_AUTHORIZATIONENABLED',
    'SHALE_AI_OAUTH_EXCHANGEENABLED','SHALE_AI_CIMD_ENABLED','SHALE_AI_DCR_ENABLED')
# Known missing extension chain only. Historic installers/fixtures are intentionally absent.
STAGES = (
 ('02-registry', 'universal-pr3.sql', ('universal-pr3-verify.sql','universal-pr3-confinement-verify.sql')),
 ('03-proof', 'universal-pr4a-proof.sql', ('universal-pr4a-proof-verify.sql',)),
 ('04-oauth', 'universal-pr4b-oauth.sql', ('universal-pr4b-oauth-verify.sql',)),
 ('05-reviewer', 'universal-pr-a-reviewer.sql', ()),
 ('06-onboarding', 'universal-pr-b-onboarding.sql', ()),
 ('07-external', 'universal-pr-c1-external-v2.sql', ()),
 ('08-dcr', 'universal-pr-c2-dcr-v3.sql', ()),
)
ROLES = {
 'case':'AiExternalCaseRuntimeV2','reviewer':'AiCimdAuthorizationCatalogV1',
 'publisher':'AiApplicationPublisher','approval':'AiApplicationTenant',
 'onboarding':'AiExternalOnboardingRuntimeV2','browser':'AiExternalOAuthBrowserV2',
 'issuer':'AiExternalOAuthIssuerV2','metadata':'AiExternalMetadataPublisherV2',
 'resolver':'AiExternalOAuthResolverV2','neutral':'AiExternalOAuthNeutralV2',
 'dcr_endpoint':'AiDcrEndpointV3','dcr_metadata':'AiDcrMetadataReaderV2',
}
SESSION = """/* Fixed production target; inspection does not authorize a mutation. */
SET NOCOUNT ON; SET XACT_ABORT ON; SET LOCK_TIMEOUT 5000;
IF DB_NAME()<>N'Shale' OR CONVERT(int,SERVERPROPERTY('EngineEdition'))<>5
 OR CONVERT(nvarchar(128),SERVERPROPERTY('ServerName'))<>N'shale'
 OR USER_NAME()<>N'dbo' OR ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','CONTROL'),0)<>1
 OR @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0
 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 59901,'Production target/fresh owner session required.',1;
IF NOT EXISTS(SELECT 1 FROM dbo.AiProductCapability WHERE Id=1 AND Enabled=0)
 OR EXISTS(SELECT 1 FROM dbo.TenantAiIntegrationPolicy WHERE Enabled<>0)
 THROW 59901,'Keep production capability and tenant controls OFF.',1;
IF (SELECT COUNT_BIG(*) FROM dbo.AiCaseDataDeployment)<>1
 OR NOT EXISTS(SELECT 1 FROM dbo.AiCaseDataDeployment WHERE Id=1
 AND Issuer=N'https://api.myshale.com/oauth/mcp' AND Resource=N'https://api.myshale.com/mcp'
 AND Contract='case-read-v1' AND JavaTimeZone='UTC' AND SqlTimeZone=N'UTC')
 THROW 59901,'Existing immutable production binding differs; do not repair it.',1;
DECLARE @ProdControl sysname,@ProdCheck nvarchar(max);
DECLARE ProdControls CURSOR LOCAL FAST_FORWARD FOR
 SELECT name FROM sys.tables WHERE schema_id=SCHEMA_ID(N'dbo') AND name IN
 (N'AiCimdProofControlV1',N'AiCimdOAuthControlV1',N'AiExternalControlV2',N'AiDcrControlV3');
OPEN ProdControls; FETCH NEXT FROM ProdControls INTO @ProdControl;
WHILE @@FETCH_STATUS=0 BEGIN
 SET @ProdCheck=N'IF EXISTS(SELECT 1 FROM dbo.'+QUOTENAME(@ProdControl)+N' WHERE Enabled<>0) THROW 59901,''Successor controls must remain OFF.'',1;';
 EXEC sys.sp_executesql @ProdCheck;
 FETCH NEXT FROM ProdControls INTO @ProdControl;
END;
CLOSE ProdControls; DEALLOCATE ProdControls;
"""
APPROVAL = """/* REVIEW COPY: disabled. This bit is not execution authorization.
   A later operator runner must obtain explicit production SQL approval first. */
DECLARE @ProductionSqlApproved bit=0;
IF @ProductionSqlApproved<>1 THROW 59902,'Production SQL installation is NOT authorized by this packet.',1;
"""


def sha(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest().upper()


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(value, encoding='utf-8', newline='\n')


def dump(path, value):
    write(path, json.dumps(value, indent=2)+'\n')


def validate_inventory(report):
    if report.get('Status') != 'READ_ONLY_INVENTORY_COMPLETE' or report.get('Target') != 'shale.database.windows.net/Shale' or not report.get('NoSqlMutation'):
        raise ValueError('PRODUCTION_READ_ONLY_INVENTORY_REQUIRED')
    rows = [r for result in report['ResultSets'] for r in result['Rows']]
    bindings = [r for r in rows if 'Issuer' in r]
    if len(bindings)!=1 or any(bindings[0].get(k)!=v for k,v in {
        'Issuer':API+'/oauth/mcp','Resource':API+'/mcp','Contract':'case-read-v1',
        'JavaTimeZone':'UTC','SqlTimeZone':'UTC'}.items()):
        raise ValueError('EXISTING_PRODUCTION_BINDING_REQUIRED')
    if any(r.get('EnabledRows',0)!=0 for r in rows):
        raise ValueError('PRODUCTION_SQL_CONTROLS_MUST_BE_OFF')
    if not any(r.get('ObjectName')=='AiExternalApplication' and r.get('ObjectState')=='MISSING' for r in rows):
        raise ValueError('MISSING_EXTENSION_INVENTORY_REQUIRED')


def wrapper(sources, approved=True, before=''):
    parts=[':on error exit', ':r sql/session.sql', 'GO']
    if approved:
        parts += [':r sql/approval.sql','GO']
    if before:
        parts += [before,'GO']
    for source in sources:
        parts += [':r sql/sources/'+source,'GO']
    parts += [':r sql/session.sql','GO']
    return '\n'.join(parts)+'\n'


def packet_sql(output):
    source_names={'phase3b8-confinement-verify.sql','universal-pr3-authority-inventory.sql',
        'universal-pr3-confinement-prepare.sql','universal-pr3-confinement-verify.sql'}
    for _,install,checks in STAGES:
        source_names.add(install);source_names.update(checks)
    for name in sorted(source_names):
        original=ROOT/'docs/sql/ai-integration'/name
        raw=original.read_bytes()
        if re.search(rb'(?m)^:r\s',raw):
            raise ValueError('UNREVIEWED_NESTED_SQL_INCLUDE')
        destination=output/'sql/sources'/name
        destination.parent.mkdir(parents=True,exist_ok=True)
        destination.write_bytes(raw)
    write(output/'sql/session.sql',SESSION)
    write(output/'sql/approval.sql',APPROVAL)
    bridge_inventory="""SELECT CASE WHEN OBJECT_ID(N'dbo.AiRegistryConfinementV1',N'P') IS NULL
 THEN 'BRIDGE_ABSENT_REQUIRES_SEPARATE_APPROVAL' ELSE 'BRIDGE_PRESENT_VERIFY_EXISTING' END AS BridgeDisposition;
SELECT e.name AS ReceiptName,CONVERT(varchar(64),CONVERT(varbinary(32),e.value),2) AS ReceiptHash
FROM sys.extended_properties e WHERE e.class=1 AND e.minor_id=0
 AND e.name LIKE N'Shale.RegistryConfinementV1.%';"""
    write(output/'sql/00-readonly-preflight.sql',wrapper(
        ('phase3b8-confinement-verify.sql','universal-pr3-authority-inventory.sql'),False,before=bridge_inventory))
    guard="""IF OBJECT_ID(N'dbo.AiRegistryConfinementV1') IS NOT NULL OR EXISTS(
 SELECT 1 FROM sys.extended_properties WHERE name LIKE N'Shale.RegistryConfinementV1.%')
 THROW 59903,'Bridge already present or partial; verify/reconcile instead of reinstalling.',1;"""
    write(output/'sql/01a-bridge-new-only.sql',wrapper(('universal-pr3-confinement-prepare.sql',),before=guard))
    # Existing bridge includes an invariant/source check, without invoking its BEFORE marker or resealing receipts.
    verifier=(output/'sql/sources/universal-pr3-confinement-verify.sql').read_text()
    end=" THROW 59310,'Private compatibility module permission/signature drift.',1;"
    if verifier.count(end)!=1:raise ValueError('BRIDGE_IDENTITY_GUARD_CHANGED')
    identity_guard=verifier[:verifier.index(end)+len(end)]
    write(output/'sql/01b-bridge-existing-readonly.sql',wrapper((),False,
        before=identity_guard+"\nEXEC dbo.AiRegistryConfinementV1 @Phase='BEFORE';"))
    for label,installer,checks in STAGES:
        write(output/'sql'/f'{label}.sql',wrapper((installer,*checks)))
    template=(ROOT/'docs/sql/ai-integration/azure-acceptance/identities.sql').read_text()
    template=template.replace(':r docs/sql/ai-integration/azure-acceptance/target.sql\n:r docs/sql/ai-integration/azure-acceptance/owner.sql',':r sql/session.sql')
    for key in sorted(ROLES,key=len,reverse=True):
        template=template.replace("N'mcpacc_"+key+"'","N'shale_prod_mcp_"+key+"'")
    template=template.replace('17 separate contained SQL users','12 NEW separate contained SQL users')
    template=template.replace('PRIVATE OPERATOR COPY ONLY.','PRODUCTION REVIEW TEMPLATE. Existing three users are not modified.')
    write(output/'sql/09-identities.template.sql',template)
    # Full final checks are the same packaged catalog sources used by runtime, not acceptance fixture checks.
    for name in ('confinement-v2-catalog.sql','registry-dcr-v3-catalog.sql','authorization-dcr-v3-catalog.sql'):
        destination=output/'sql/sources'/name
        destination.write_bytes((ROOT/'shale-data/src/main/resources/ai'/name).read_bytes())
    write(output/'sql/10-readonly-postcheck.sql',wrapper(
        ('confinement-v2-catalog.sql','registry-dcr-v3-catalog.sql','authorization-dcr-v3-catalog.sql'),False))
    return [{'File':'sql/sources/'+n,'SHA256':sha(output/'sql/sources'/n)} for n in sorted(source_names)]


def validate_server(path, version):
    with zipfile.ZipFile(path) as jar:
        names=jar.namelist()
        if any(n.startswith('BOOT-INF/classes/acceptance-browser/') for n in names):
            raise ValueError('ACCEPTANCE_BROWSER_ARTIFACT_REFUSED')
        for name in ('BOOT-INF/classes/com/shale/server/ShaleServerApplication.class',
                     'BOOT-INF/classes/com/shale/server/mcp/McpAiCaseData.class','META-INF/build-info.properties'):
            if name not in names:
                raise ValueError('EXECUTABLE_PRODUCTION_SERVER_REQUIRED')
        if b'InstallationVerificationBudget' not in jar.read('BOOT-INF/classes/com/shale/server/mcp/McpAiCaseData.class'):
            raise ValueError('LIFECYCLE_BUDGET_FIX_REQUIRED')
        data_name='BOOT-INF/lib/shale-data-'+version+'.jar'
        with zipfile.ZipFile(io.BytesIO(jar.read(data_name))) as data:
            if 'com/shale/data/config/InstallationVerificationBudget.class' not in data.namelist():
                raise ValueError('LIFECYCLE_BUDGET_FIX_REQUIRED')


def build_artifacts(output):
    env={k:v for k,v in os.environ.items() if not k.startswith(('SHALE_','SPRING_','VITE_','SQL','MSSQL','LIVE_PUBLISH_','FUNCTION_KEY','AI_PROBE_'))}
    env['VITE_SHALE_API_BASE_URL']=API
    env['VITE_SHALE_MCP_ACCEPTANCE_BROWSER']='false'
    npm=shutil.which('npm.cmd') or shutil.which('npm')
    mvn=shutil.which('mvn.cmd') or shutil.which('mvn')
    if not npm or not mvn:
        raise ValueError('BUILD_TOOLS_REQUIRED')
    def run(args,cwd,log):
        with (output/log).open('w',encoding='utf-8') as stream:
            subprocess.run(args,cwd=cwd,env=env,stdout=stream,stderr=subprocess.STDOUT,check=True)
    run([npm,'test','--','src/OAuthConsent.test.tsx'],ROOT/'shale-web','frontend-tests.log')
    run([npm,'run','build','--','--outDir',str(output/'frontend')],ROOT/'shale-web','frontend-build.log')
    run([mvn,'-o','-B','-pl','shale-server','-am','-DskipTests','package'],ROOT,'server-build.log')
    version=ET.parse(ROOT/'shale-server/pom.xml').getroot().find('{*}parent/{*}version').text
    source=ROOT/'shale-server/target'/('shale-server-'+version+'.jar')
    validate_server(source,version)
    shutil.copyfile(source,output/'server.jar')
    frontend=output/'frontend'
    for name in ('index.html','foundation.html','staticwebapp.config.json'):
        if not (frontend/name).is_file():
            raise ValueError('FRONTEND_ASSETS_REQUIRED')
    scripts=list((frontend/'assets').glob('*.js'))
    if not scripts or not any(API in p.read_text(encoding='utf-8') for p in scripts):
        raise ValueError('PRODUCTION_API_BUILD_REQUIRED')
    with zipfile.ZipFile(output/'frontend.zip','w',zipfile.ZIP_DEFLATED) as archive:
        for path in sorted(frontend.rglob('*')):
            if path.is_symlink():raise ValueError('FRONTEND_LINK_REFUSED')
            if path.is_file():archive.write(path,path.relative_to(frontend).as_posix())
    return {'Version':version,'ServerSHA256':sha(output/'server.jar'),
        'FrontendZipSHA256':sha(output/'frontend.zip'),'ApiOrigin':API,'BrowserOrigin':BROWSER,
        'AcceptanceBrowserPackaged':False,'AcceptanceFrontendFlag':False}


def provenance(output):
    def git(*args):return subprocess.check_output(['git',*args],cwd=ROOT)
    patch=output/'source/tracked-changes.patch'
    patch.parent.mkdir(parents=True,exist_ok=True)
    patch.write_bytes(git('diff','--binary','HEAD'))
    additions=[]
    # Include the pending implementation and packet authoring source explicitly, never arbitrary work/private files.
    for name in ('shale-data/src/main/java/com/shale/data/config/InstallationVerificationBudget.java',
        'docs/testing/mcp-production-readiness-review-2026-11-19.md',
        'build/production-mcp/prepare_packet.py','build/production-mcp/test_packet.py',
        'build/production-mcp/packet-readme.md'):
        path=ROOT/name
        if path.exists():
            dest=output/'source/added'/name;dest.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(path,dest)
            additions.append({'File':name,'SHA256':sha(path)})
    return {'BaseHead':git('rev-parse','HEAD').decode().strip(),'WorkingTreeChanges':True,
        'TrackedChangesSHA256':sha(output/'source/tracked-changes.patch'),'AdditionalSourceFiles':additions}


def prepare(output, inventory, build=False):
    output=output.resolve();output.relative_to((ROOT/'work').resolve())
    if not output.is_dir() or any(output.iterdir()):raise ValueError('EMPTY_PRIVATE_OUTPUT_DIRECTORY_REQUIRED')
    validate_inventory(json.loads(inventory.read_text(encoding='utf-8-sig')))
    copied=packet_sql(output)
    settings={key:'false' for key in CONTROLS}
    settings.update({'SHALE_AI_CIMD_METADATAADVERTISEMENTENABLED':'false',
        'SHALE_AI_ACCEPTANCE_SLOWVERIFICATION':'false','SHALE_AI_DATA_DATABASE':DATABASE,
        'SHALE_AI_DATA_CONTRACTVERSION':'V2','SHALE_AI_CIMD_CONTRACTVERSION':'DCR_V3',
        'SHALE_AI_OAUTH_IDENTITY':'PRODUCTION','SHALE_AI_OAUTH_PUBLICORIGIN':API,
        'SHALE_AI_OAUTH_BROWSERORIGIN':BROWSER})
    dump(output/'config/dormant-settings.proposal.json',settings)
    dump(output/'config/capability-identities.proposal.json',[
        {'Capability':key,'Role':role,'ProposedNewUser':'shale_prod_mcp_'+key,
         'JdbcUrl':'jdbc:sqlserver://shale.database.windows.net;databaseName=Shale',
         'EnvironmentPrefix':'SHALE_AI_CIMD_RUNTIME_'+key.replace('_','').upper(),
         'Password':'REQUIRES_INDEPENDENT_PROTECTED_SECRET_REFERENCE_AFTER_APPROVAL'} for key,role in ROLES.items()])
    manifest={'Status':'PREPARED_NOT_AUTHORIZED','ProductionSqlExecuted':False,'DeploymentExecuted':False,
        'ActivationExecuted':False,'ProductionSqlTarget':'shale.database.windows.net/Shale',
        'ProductionApp':'shale-api','FrontendHost':'Shale-web-beta','PublicOrigin':API,'BrowserOrigin':BROWSER,
        'UsersAndTenants':'Multiple; ordinary tenant approval and independent user consent',
        'Tools':['search_cases','get_case_overview'],'InventorySHA256':sha(inventory),
        'SqlSourceHashes':copied,'Source':provenance(output),'Artifacts':None,
        'OutstandingDeploymentInputs':['Current rollback JAR/static bundle and exact hashes',
            'Fresh ordinary compatibility and effective all-OFF settings evidence',
            'Current browser-origin/CORS and production API route confirmation',
            'Registry bridge preflight and explicit missing-only SQL/provisioning approval',
            'Reviewed identity secret storage references and existing three credential consumers',
            'Separate dormant deployment and subsequent multi-user/multi-tenant activation approvals']}
    if build:manifest['Artifacts']=build_artifacts(output)
    write(output/'README.md',(ROOT/'build/production-mcp/packet-readme.md').read_text())
    dump(output/'manifest.json',manifest)
    hashes=[{'File':p.relative_to(output).as_posix(),'SHA256':sha(p)} for p in sorted(output.rglob('*')) if p.is_file()]
    dump(output/'sha256.json',hashes)
    return manifest


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output',type=Path,required=True)
    parser.add_argument('--inventory',type=Path,required=True)
    parser.add_argument('--build',action='store_true')
    args=parser.parse_args()
    result=prepare(args.output,args.inventory,args.build)
    print(json.dumps({'Status':result['Status'],'Directory':str(args.output),'Artifacts':result['Artifacts']}))
