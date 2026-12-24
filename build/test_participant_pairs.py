"""Exercise the release SQL grouping decision offline. SQL Express is still required for DML."""
import sqlite3
from pathlib import Path
import unittest

SQL = (Path(__file__).resolve().parents[1] / 'docs/sql/participant_conversion.sql').read_text(encoding='utf8')
# Run the actual CTE over already-resolved, tenant-scoped input. SQLite has
# different local-table syntax, but the decision uses standard aggregates.
GROUPS = ('WITH eligible AS (' + SQL.split(';WITH eligible AS (')[1].split('INSERT dbo.ParticipantMigrationMap')[0]
          + 'SELECT ParentId,Problem FROM groups').replace('@callerPairs','approved').replace('#src','src').replace('@tenant','7')


class PairDecision(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(':memory:')
        self.addCleanup(self.db.close)
        self.db.executescript("""
        CREATE TABLE approved(TenantId,CaseId,ContactId,PrimaryId,SecondaryId);
        CREATE TABLE src(Id,CaseId,ContactId,ParentId,IsPrimary,RoleKey,PartyRoleId,SideId,Problem,SameRole,NoteHash);
        INSERT INTO approved VALUES(7,1,1,2,1),(7,2,2,3,4);
        INSERT INTO src VALUES(1,1,1,1,0,'caller',50,1,NULL,2,'note'),
          (2,1,1,1,1,'caller',50,1,NULL,2,NULL),
          (3,2,2,3,1,'caller',50,2,NULL,2,NULL),
          (4,2,2,3,0,'caller',50,2,NULL,2,NULL);
        """)

    def test_two_pairs_preserve_both_sources_but_create_one_assignment_each(self):
        self.assertEqual(dict(self.db.execute(GROUPS)), {1:None,3:None})
        predicate = SQL.split('FROM #ok s JOIN #ok p ON p.Id=s.ParentId')[1].split(';')[0]
        self.assertEqual(sorted(self.db.execute('SELECT Id FROM src s '+predicate)), [(1,), (3,)])
        audit = SQL.split('v(Kind,Id,Action)')[1].split(';')[0]
        for kind, count in [('CASE_PARTY',4), ('CASE_PARTY_ASSIGNMENT',2)]:
            self.assertEqual(self.db.execute('SELECT COUNT(*) FROM src s CROSS JOIN (SELECT ? Kind) v '+audit,
                                             (kind,)).fetchone()[0],count)

    def test_full_external_group_distribution(self):
        # Start with the two approved pairs. Six dual-role source rows and ten single-role
        # rows have archived directory parents. Two of the singles are unkeyed.
        db=self.db
        db.executescript("""
        CREATE TABLE directory(Id PRIMARY KEY, Archived);
        CREATE TABLE cases(Id PRIMARY KEY, Deleted);
        """)
        db.executemany('INSERT INTO cases VALUES(?,?)', ((i,int(i>1587)) for i in range(1,1823)))
        db.executemany('INSERT INTO directory VALUES(?,?)', ((i,int(3<=i<=5 or 781<=i<=790))
                                                             for i in range(1,2776)))
        for entity in range(3,2776):
            case = 1+(entity-1)%1587 if entity<=2540 else 1588+entity-2541
            parent = entity*2+10
            for offset in range(2 if entity<=780 else 1):
                key = None if entity in (789,790) else ('client','witness')[offset]
                db.execute('INSERT INTO src VALUES(?,?,?,?,?,?,?,?,?,?,?)',
                           (parent+offset,case,entity,parent,0,key,80 if key is None else 60+offset,
                            1+offset,None,1,None))
        self.assertEqual(db.execute('SELECT COUNT(*) FROM src').fetchone()[0],3555)
        self.assertFalse(any(problem for _,problem in db.execute(GROUPS)))
        db.execute('CREATE VIEW current_rows AS SELECT s.*,d.Archived FROM src s JOIN cases c ON c.Id=s.CaseId '
                   'JOIN directory d ON d.Id=s.ContactId WHERE c.Deleted=0')
        self.assertEqual(db.execute('SELECT COUNT(*),COUNT(DISTINCT ParentId),SUM(Archived),'
                                    'SUM(RoleKey IS NULL) FROM current_rows').fetchone(),(3320,2540,16,2))
        predicate = SQL.split('FROM #ok s JOIN #ok p ON p.Id=s.ParentId')[1].split(';')[0]
        self.assertEqual(db.execute('SELECT COUNT(*),SUM(s.SideId<>p.SideId) FROM current_rows s '
                                    'JOIN current_rows p ON p.Id=s.ParentId '+predicate).fetchone(),(3318,778))

    def test_review_conflicts_or_unapproved_rows(self):
        for change in ['DELETE FROM approved', 'UPDATE approved SET TenantId=8',
                       'UPDATE approved SET CaseId=9', 'UPDATE approved SET ContactId=9',
                       "UPDATE src SET RoleKey='expert'", 'UPDATE src SET IsPrimary=1 WHERE Id=1',
                       'UPDATE src SET IsPrimary=NULL WHERE Id=1','UPDATE src SET SideId=2 WHERE Id=2',
                       "UPDATE src SET NoteHash='different' WHERE Id=2",
                       "UPDATE src SET Problem='Review identity' WHERE Id=1",
                       "INSERT INTO src SELECT 5,1,1,1,0,'expert',66,1,NULL,1,NULL"]:
            with self.subTest(change=change):
                self.db.execute('SAVEPOINT fixture')
                self.db.execute(change)
                self.assertTrue(dict(self.db.execute(GROUPS))[1].startswith('Review'))
                self.db.execute('ROLLBACK TO fixture')
                self.db.execute('RELEASE fixture')

    def test_distinct_roles_still_convert_with_overrides(self):
        self.db.execute("UPDATE src SET SameRole=1 WHERE ParentId=1")
        self.db.execute("UPDATE src SET PartyRoleId=66,RoleKey='expert',SideId=2 WHERE Id=2")
        self.assertIsNone(dict(self.db.execute(GROUPS))[1])


if __name__ == '__main__':
    unittest.main()
