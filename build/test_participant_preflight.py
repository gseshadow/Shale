"""Offline contracts only. Never open a database from this suite."""
from hashlib import sha256
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
SQL = (ROOT / "docs/sql/participant_release_preflight.sql").read_text(encoding="utf-8")
RUNNER = (ROOT / "build/Invoke-ParticipantPreflight.ps1").read_text(encoding="utf-8")


class ParticipantPreflightTest(unittest.TestCase):
    def test_reviewed_bytes_and_sections_are_bound_to_runner(self):
        self.assertIn(sha256(SQL.encode()).hexdigest(), RUNNER)
        names = re.search(r"\$names=\('([^']+)'", RUNNER)[1].split()
        self.assertEqual(len(names), len(set(names)))
        self.assertEqual(len(names), len(re.findall(r";\s*$", SQL, re.M)))
        for section in ("Principals", "Grants", "RlsCoverage", "HistoricalAssociations",
                        "MissingInheritance", "Associations", "Columns"):
            self.assertIn(section, names)

    def test_no_write_or_sqlcmd_escape_in_reviewed_inventory(self):
        # Additional regression check alongside human review and the exact digest.
        body = re.sub(r"(?m)^--.*$|^GO$", "", SQL)
        body = re.sub(r"'(?:[^']|'')*'", "''", body)
        self.assertNotRegex(body, r"(?im)^\s*(?:!!|:)|\$\(")
        self.assertNotRegex(body, r"(?i)\b(?:INTO|UPDATE|DELETE|INSERT|MERGE|EXEC(?:UTE)?|"
                            r"ALTER|DROP|TRUNCATE|GRANT|DENY|REVOKE|CREATE|USE|OPENROWSET|OPENQUERY)\b")
        for statement in body.split(";"):
            if statement.strip():
                self.assertRegex(statement.strip(), r"^(SELECT|WITH)\s")

    def test_review_default_and_no_inline_password_or_production_trust_override(self):
        self.assertIn("$Mode='Review'", RUNNER)
        self.assertNotIn("'-P'", RUNNER)
        self.assertNotIn("SQLCMDPASSWORD", RUNNER)
        self.assertEqual(1, RUNNER.count("'-C'"))
        self.assertIn("if($local){$options+='-C'}", RUNNER)
        self.assertIn("'-N','-b','-X1','-x'", RUNNER)
        self.assertLess(RUNNER.index("if($Mode -eq 'Review')"), RUNNER.index("& $exe @options"))
        for token in ("ORIGINAL_LOGIN()", "SESSION_CONTEXT(N'ShaleClientId') IS NULL",
                      "VIEW DEFINITION", "CONNECTIONPROPERTY('auth_scheme')",
                      "SERVERPROPERTY('EngineEdition')=5", "STOP_FOR_REVIEW"):
            self.assertIn(token, RUNNER)
