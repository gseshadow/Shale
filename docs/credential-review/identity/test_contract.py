"""Run with python -B docs/credential-review/identity/test_contract.py."""
import re
import sqlite3
import unittest
from contextlib import closing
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

    def test_public_firewall_metadata(self):
        # Exercise the actual WHERE clause offline. Supply synthetic Azure catalog
        # metadata and translate only the SQL Server integer conversion.
        sql = read(HERE / "03-Provision.sql")
        match = re.search(
            r"FROM\s+sys\.database_permissions(?:\s+AS\s+p)?\s+WHERE\s+"
            r"(grantee_principal_id\s*=\s*USER_ID\('public'\).*?)\)\s*THROW\s+51505",
            sql, re.I | re.S)
        self.assertIsNotNone(match)
        predicate = re.sub(r"CONVERT\(int,SERVERPROPERTY\('EngineEdition'\)\)",
                           ":engine", match[1], flags=re.I).replace("N'", "'")
        query = f'''
            WITH p AS (SELECT 0 AS grantee_principal_id, :class AS class,
                :object AS major_id, :minor AS minor_id, :state AS state,
                :type AS type, :permission AS permission_name, :grantor AS grantor_principal_id)
            SELECT EXISTS(SELECT 1 FROM p WHERE {predicate})
        '''
        expected = {"engine": 5, "class": 1, "object": 42, "minor": 0,
                    "state": "G", "type": "SL", "permission": "SELECT", "grantor": 4}
        cases = {
            "Expected": {},
            "GrantOption": {"state": "W"},
            "Write": {"type": "UP", "permission": "UPDATE"},
            "OtherObject": {"object": 1},
            "Column": {"minor": 1},
            "OtherGrantor": {"grantor": 1},
            "Schema": {"class": 3},
            "UnknownObject": {"object": 2147483647},
            "Execute": {"type": "EX", "permission": "EXECUTE"},
            "MissingGrantor": {"grantor": None},
            "OtherEngine": {"engine": 3},
            "UnknownEngine": {"engine": None},
            "WrongType": {"type": "UP"},
        }
        with closing(sqlite3.connect(":memory:")) as db:
            db.create_function("USER_ID", 1, {"public": 0, "sys": 4}.get)
            db.create_function("OBJECT_ID", 1, {"sys.database_firewall_rules": 42}.get)
            db.create_function("SCHEMA_ID", 1, {"sys": 7}.get)
            db.execute("ATTACH ':memory:' AS sys")
            db.execute("CREATE TABLE sys.all_objects(object_id, schema_id, name, is_ms_shipped)")
            db.execute("INSERT INTO sys.all_objects VALUES (42,7,'database_firewall_rules',1)")
            for label, changes in cases.items():
                with self.subTest(label=label):
                    rejected = db.execute(query, {**expected, **changes}).fetchone()[0]
                    self.assertEqual(rejected, label != "Expected")
            db.execute("UPDATE sys.all_objects SET is_ms_shipped=0")
            self.assertEqual(db.execute(query, expected).fetchone()[0], 1)
            db.execute("DELETE FROM sys.all_objects")
            self.assertEqual(db.execute(query, expected).fetchone()[0], 1)

    def test_pinned_authentication_batches(self):
        hashes = source_hashes()
        self.assertEqual(len(set(hashes)), 2)
        for digest in hashes:
            self.assertRegex(digest, r"^0x[A-F0-9]{64}$")


if __name__ == "__main__":
    unittest.main()
