import unittest
from pathlib import Path

from check import main, review


class OutputCompatibilityTest(unittest.TestCase):
    def findings(self, sql, path="Example.java"):
        return review([(Path(path), sql)], {("tasks", "Updated", "UPDATE")})[1]

    def test_repository(self):
        # main is also used by the inventory generator, without forcing line-number churn.
        self.assertEqual(0, main([]), "Review the reported DML before running against SQL Server")

    def test_operation_and_temporary_targets(self):
        self.assertFalse(self.findings("INSERT dbo.Tasks OUTPUT inserted.Id VALUES(1)"))
        self.assertFalse(self.findings("DELETE FROM Tasks OUTPUT deleted.Id WHERE Id=1"))
        self.assertFalse(self.findings("UPDATE #Tasks SET Col=0 OUTPUT inserted.Id"))
        self.assertFalse(self.findings("UPDATE @Tasks SET Col=0 OUTPUT inserted.Id"))
        self.assertTrue(self.findings("UPDATE [dbo].[Tasks] SET Col=? OUTPUT INSERTED.Id WHERE Id=?"))

    def test_capture_does_not_mask_a_later_bare_statement(self):
        self.assertFalse(self.findings("UPDATE Tasks SET X=1 OUTPUT inserted.Id, deleted.X\n INTO @changes"))
        self.assertEqual(1, len(self.findings("""
            UPDATE Tasks SET Col=1 OUTPUT inserted.Id INTO #ids;
            UPDATE dbo.Tasks SET Col=2 OUTPUT inserted.Id;
            INSERT INTO #ids VALUES(1);
        """)))

    def test_alias_and_dynamic_concatenation(self):
        self.assertTrue(self.findings("UPDATE t SET Col=1 OUTPUT inserted.Id FROM dbo.Tasks AS t"))
        self.assertTrue(self.findings('"UPDATE dbo.Tasks SET " + assignments + " OUTPUT inserted.Id"'))
        self.assertTrue(self.findings('s.append("UPDATE Tasks SET Col=? "); s.append("OUTPUT inserted.Id");'))
        self.assertTrue(self.findings('"UPDATE dbo." + table + " SET Col=? OUTPUT inserted.Id"'))
        self.assertFalse(self.findings('"UPDATE Tasks SET " + fields + " OUTPUT inserted.Id " + "INTO @ids"'))

    def test_new_trigger_definition_and_comment(self):
        self.assertTrue(self.findings("""
            CREATE OR ALTER TRIGGER [dbo].[guard] ON [dbo].[Notes] AFTER INSERT, UPDATE AS RETURN;
            INSERT dbo.Notes OUTPUT inserted.Id VALUES(1)
        """, "schema.sql"))
        self.assertFalse(self.findings("/*UPDATE Tasks SET X=1 OUTPUT inserted.Id*/ -- OUTPUT inserted.Id"))

    def test_catalog_selector_is_scoped_to_one_method(self):
        sql = """
        void one() { String table = a ? "dbo.Users" : "dbo.Roles"; }
        void two() {
            String table = b ? "dbo.Tasks" : "dbo.Notes";
            String q = "UPDATE " + table + " SET Col=0 OUTPUT CAST(inserted.Id AS bigint)";
        }"""
        self.assertIn("Use OUTPUT INTO", self.findings(sql)[0])
        self.assertFalse(self.findings(sql.replace("dbo.Tasks", "dbo.Other")))

    def test_original_role_and_session_queries(self):
        for sql in ("INSERT dbo.UserFirmWideRoleAssignments(UserId) OUTPUT inserted.Id VALUES(?)",
                    "UPDATE dbo.UserFirmWideRoleAssignments SET IsDeleted=? OUTPUT inserted.Id WHERE Id=?",
                    "UPDATE dbo.UserSessions SET RevokedAt=? OUTPUT INSERTED.SessionId WHERE ShaleClientId=?"):
            self.assertTrue(review([(Path("Dao.java"), sql)], {
                ("userfirmwideroleassignments", "roles", "INSERT"),
                ("userfirmwideroleassignments", "roles", "UPDATE"),
                ("usersessions", "cascade", "UPDATE")})[1])
