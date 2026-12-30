"""Run with python -B docs/credential-review/identity/test_contract.py."""
import re
import unittest
from pathlib import Path

from source_fingerprints import source_hashes

HERE = Path(__file__).resolve().parent
FILES = {
    "p4b-audit": 1, "p4d-receipts": 2, "p4d-consistency": 1,
    "p4d-runtime-verify": 1, "p4h": 3, "p4j-credential": 1,
    "p4k-configuration": 1,
}


def read(path):
    return path.read_text(encoding="utf-8-sig")


class IdentityContract(unittest.TestCase):
    def test_role_and_register(self):
        register = read(HERE.parent / "p4c.md")
        for name, count in FILES.items():
            with self.subTest(name=name):
                sql = read(HERE.parent / (name + ".sql"))
                self.assertNotIn("shale_runtime_role", sql.lower())
                self.assertEqual(sql.count("ShaleApiRuntime140"), count)
                self.assertIn(f"]({name}.sql)", register)

    def test_proposal_and_verifiers_agree(self):
        scripts = [read(HERE / f) for f in
                   ("03-Provision.sql", "04-Verify.sql", "09-Reconcile.sql")]
        manifests = [re.findall(r"\((13[9]|140),'([SIUDX]+)','([\w ]+)'\)", sql)
                     for sql in scripts]
        self.assertTrue(manifests[0])
        self.assertEqual(manifests[0], manifests[1])
        self.assertEqual(manifests[0], manifests[2])
        for _, operations, targets in manifests[0]:
            self.assertNotIn("Users", targets.split())
            if "D" in operations:
                self.assertNotIn("CaseParties", targets.split())
        self.assertNotRegex(scripts[0].lower(), r"alter\s+role\s+shale_runtime_role")
        self.assertIn("ALTER ROLE ShaleApiRuntime140 ADD MEMBER", scripts[0])
        self.assertIn("Legacy only - never assign to DB-F", scripts[2])
        self.assertIn("@dependencyOnly bit=0", scripts[2])

    def test_case_date_presentation_reads_are_runtime_140_only(self):
        # Both resolution branches reference these tables, even for a card
        # with no overview override. Keep legacy and mutation rights unchanged.
        for script in ("03-Provision.sql", "04-Verify.sql", "09-Reconcile.sql"):
            rules = re.findall(r"\((\d+),'([A-Z]+)','([^']+)'\)", read(HERE / script))
            for table in ("CaseOverviewConfigurations", "CaseOverviewDateSelections"):
                with self.subTest(script=script, table=table):
                    rights = [(stage, ops) for stage, ops, objects in rules
                              if table.lower() in objects.lower().split()]
                    self.assertEqual(rights, [("140", "S")])

    def test_workspace_organization_is_read_only_for_runtime_140(self):
        grant, verify, reconcile = (read(HERE / f) for f in
                                    ("03-Provision.sql", "04-Verify.sql", "09-Reconcile.sql"))
        baseline = "Id ShaleClientId name_first name_last email email_norm Color Initials is_admin is_deleted IsRemoved is_attorney Phone UpdatedAt RowVer"
        reads = re.findall(r"GRANT SELECT ON dbo[.]Users\(([^)]+)\) TO '\+@FName", grant)
        self.assertEqual(reads, [baseline.replace(" ", ","), "organization_id"])
        stage140 = grant.split("IF @stage=140\nBEGIN", 1)[1].split("\nEND;", 1)[0]
        self.assertIn("GRANT SELECT ON dbo.Users(organization_id)", stage140)
        self.assertIn("('organization_id')", read(HERE / "02-Effective.sql"))
        for sql, column in ((grant, "COL_NAME(p.major_id,p.minor_id)"), (verify, "p.subentity_name")):
            self.assertIn(f"@stage=140 AND p.permission_name='SELECT' AND {column}='organization_id'", sql)
            self.assertNotRegex(sql, r"UPDATE(?: ON dbo[.]Users\(|' AND (?:p.subentity_name|COL_NAME))[^\n]*organization_id")
        self.assertIn("'SELECT','organization_id','COLUMN'),0)<>IIF(@stage=140 AND @kind='F',1,0)", verify)
        self.assertIn("'UPDATE','organization_id','COLUMN')=1", verify)
        self.assertIn("('DB-C','Users','SELECT','organization_id',140)", reconcile)
        self.assertIn(f"'Users','SELECT',value,139 FROM STRING_SPLIT('{baseline}'", reconcile)
        self.assertIn("(''organization_id'')", reconcile)

    def test_pinned_authentication_batches(self):
        hashes = source_hashes()
        self.assertEqual(len(set(hashes)), 2)
        for digest in hashes:
            self.assertRegex(digest, r"^0x[A-F0-9]{64}$")


if __name__ == "__main__":
    unittest.main()
