"""Offline safety/packaging checks. Never invokes SQL, Azure, npm or Maven."""
import copy
import importlib.util
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

HERE=Path(__file__).resolve().parent
spec=importlib.util.spec_from_file_location('production_packet',HERE/'prepare_packet.py')
p=importlib.util.module_from_spec(spec);spec.loader.exec_module(p)


def inventory():
    return {'Status':'READ_ONLY_INVENTORY_COMPLETE','Target':'shale.database.windows.net/Shale',
        'NoSqlMutation':True,'ResultSets':[{'Rows':[
        {'Issuer':p.API+'/oauth/mcp','Resource':p.API+'/mcp','Contract':'case-read-v1','JavaTimeZone':'UTC','SqlTimeZone':'UTC'},
        {'ObjectName':'AiExternalApplication','ObjectState':'MISSING'},
        {'ControlName':'AiProductCapability','EnabledRows':0}]}]}


class ProductionPacketTest(unittest.TestCase):
    def test_refuses_other_database_incomplete_inventory_binding_change_and_enabled_controls(self):
        p.validate_inventory(inventory())
        for field,value in [('Target','shale.database.windows.net/ShaleMcpAcceptance'),('NoSqlMutation',False),('Status','FAILED')]:
            bad=inventory();bad[field]=value
            with self.assertRaises(ValueError):p.validate_inventory(bad)
        for index,field,value in [(0,'Issuer','https://other.invalid/oauth/mcp'),(0,'JavaTimeZone','Etc/UTC'),(1,'ObjectState','PRESENT'),(2,'EnabledRows',1)]:
            bad=inventory();bad['ResultSets'][0]['Rows'][index][field]=value
            with self.assertRaises(ValueError):p.validate_inventory(bad)

    def test_install_sequence_contains_only_missing_extensions_and_verifies_off_around_each(self):
        self.assertEqual(['02-registry','03-proof','04-oauth','05-reviewer','06-onboarding','07-external','08-dcr'],[r[0] for r in p.STAGES])
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);p.packet_sql(root)
            for label,source,checks in p.STAGES:
                wrapper=(root/'sql'/f'{label}.sql').read_text()
                self.assertTrue(wrapper.startswith(':on error exit\n:r sql/session.sql\nGO\n'))
                self.assertLess(wrapper.index(':r sql/approval.sql'),wrapper.index(':r sql/sources/'+source))
                self.assertTrue(wrapper.endswith(':r sql/session.sql\nGO\n'))
                self.assertEqual((p.ROOT/'docs/sql/ai-integration'/source).read_bytes(),(root/'sql/sources'/source).read_bytes())
            self.assertNotIn('phase3b8-confinement.sql',[v.name for v in (root/'sql/sources').iterdir()])
            self.assertNotIn('seed.sql',[v.name for v in (root/'sql/sources').iterdir()])
            self.assertIn('@ProductionSqlApproved bit=0',(root/'sql/approval.sql').read_text())

    def test_bridge_paths_are_disjoint_and_existing_path_uses_readonly_before_phase(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);p.packet_sql(root)
            new=(root/'sql/01a-bridge-new-only.sql').read_text();old=(root/'sql/01b-bridge-existing-readonly.sql').read_text()
            self.assertIn('Bridge already present or partial',new)
            self.assertIn('universal-pr3-confinement-prepare.sql',new)
            self.assertNotIn('universal-pr3-confinement-prepare.sql',old)
            self.assertIn("@Phase='BEFORE'",old)
            self.assertIn('HASHBYTES',old)
            self.assertNotIn('@ProductionSqlApproved',old)
            self.assertNotIn('SEAL',old)

    def test_identity_proposal_cannot_adopt_existing_users_or_contain_passwords(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);p.packet_sql(root)
            text=(root/'sql/09-identities.template.sql').read_text()
            self.assertIn('@ProvisionApproved bit=0',text)
            self.assertEqual(12,text.count("N'shale_prod_mcp_"))
            self.assertEqual(12,text.count(',NULL)'))
            self.assertNotIn('mcpacc_',text)
            self.assertNotIn('azure-acceptance',text)
            self.assertIn('existing user or missing role; no adoption/regrant',text)
            for old in ('shale_prod_ai_case_runtime','shale_prod_ai_catalog_verifier','shale_prod_ai_oauth_bootstrap'):
                self.assertNotIn(old,text)

    def test_output_cannot_escape_work_or_overwrite_existing_package(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(ValueError):p.prepare(Path(tmp),Path(tmp)/'inventory.json')
        with tempfile.TemporaryDirectory(dir=p.ROOT/'work') as tmp:
            root=Path(tmp);(root/'do-not-overwrite').write_text('existing')
            with self.assertRaises(ValueError):p.prepare(root,root/'inventory.json')
            self.assertEqual('existing',(root/'do-not-overwrite').read_text())

    def test_provenance_preserves_binary_diff_bytes_without_text_conversion(self):
        raw=b'diff --git a/file b/file\n+legacy-byte-\x97\n'
        def git(args,**kwargs):return raw if args[1]=='diff' else b'base-head\n'
        with tempfile.TemporaryDirectory() as tmp,patch.object(p.subprocess,'check_output',side_effect=git):
            root=Path(tmp);result=p.provenance(root)
            self.assertEqual(raw,(root/'source/tracked-changes.patch').read_bytes())
            self.assertEqual(p.sha(root/'source/tracked-changes.patch'),result['TrackedChangesSHA256'])

    def test_rejects_acceptance_jar_and_requires_fixed_lifecycle_class(self):
        with tempfile.TemporaryDirectory() as tmp:
            path=Path(tmp)/'server.jar'
            with zipfile.ZipFile(path,'w') as jar:jar.writestr('BOOT-INF/classes/acceptance-browser/index.html','x')
            with self.assertRaisesRegex(ValueError,'ACCEPTANCE_BROWSER'):p.validate_server(path,'1.0.138')
            with zipfile.ZipFile(path,'w') as jar:
                jar.writestr('BOOT-INF/classes/com/shale/server/ShaleServerApplication.class',b'x')
                jar.writestr('BOOT-INF/classes/com/shale/server/mcp/McpAiCaseData.class',b'old')
                jar.writestr('META-INF/build-info.properties',b'build.version=1.0.138')
            with self.assertRaisesRegex(ValueError,'LIFECYCLE_BUDGET'):p.validate_server(path,'1.0.138')


if __name__=='__main__':unittest.main()
