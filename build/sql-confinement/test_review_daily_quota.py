"""Executable predicate regressions with SQLite serialization as an offline model.

This runs no SQL Server, never opens a network connection, and does not attest
SQL Server lock semantics or Azure catalog compatibility.
"""
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from pathlib import Path
import re
import sqlite3
import tempfile
from threading import Barrier
import unittest

from review_daily_quota import CONTROLS, OLD, NEW, ROOT, SQL, bodies, catalog_prefix, change, definition_hash, inspect, pins, render

NOW = 100_000
SCHEMA = '''CREATE TABLE AiQuotaReservation(
  InvocationId TEXT PRIMARY KEY, ShaleClientId INTEGER, UserId INTEGER, IntegrationId INTEGER,
  RowCost INTEGER, Admitted INTEGER, AdmittedAt INTEGER, LeaseExpiresAt INTEGER, ReleasedAt INTEGER
)'''


def predicate(body):
    guard, = re.findall(r'SELECT @admit=(CASE WHEN.*?AdmittedAt>DATEADD\(hour,-24,@now\));', body, re.S)
    guard = guard.replace('dbo.', '').replace('CONVERT(int,RowCost)', 'CAST(RowCost AS int)')
    guard = guard.replace('DATEADD(hour,-24,@now)', '(@now-86400)').replace('DATEADD(second,-60,@now)', '(@now-60)')
    return 'SELECT ' + guard


class QuotaProposalTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.modules = dict(bodies())
        cls.updated = {name: change(name, body, OLD, NEW) for name, body in cls.modules.items()}
        cls.guard = predicate(cls.updated['AiPersistentRememberedDataAdmitV1'])

    def setUp(self):
        self.db = sqlite3.connect(':memory:')
        self.addCleanup(self.db.close)
        self.db.execute(SCHEMA)

    def seed(self, costs, user=1, integration=1, tenant=1, when=NOW-300, released=1):
        start = self.db.execute('SELECT COUNT(*) FROM AiQuotaReservation').fetchone()[0]
        rows = [(f'seed-{start+i}', tenant, user, integration, cost, int(cost>0), when, when+15, released)
                for i, cost in enumerate(costs)]
        self.db.executemany('INSERT INTO AiQuotaReservation VALUES (?,?,?,?,?,?,?,?,?)', rows)

    def admitted(self, cost, user=1, integration=1, tenant=1):
        return self.db.execute(self.guard, dict(cost=cost, u=user, IntegrationId=integration, t=tenant, now=NOW)).fetchone()[0]

    def test_six_routes_change_only_three_predicates_and_exactly_reverse(self):
        self.assertEqual(len(self.modules), 6)
        for name, body in self.modules.items():
            with self.subTest(name=name):
                updated = self.updated[name]
                self.assertEqual(change(name, updated, NEW, OLD), body)
                self.assertNotEqual(updated, body)
                expected = self.guard.replace('@IntegrationId', '@integration') if name == 'AiReserveQuotaV1' else self.guard
                self.assertEqual(predicate(updated), expected)
                self.assertIn('CASE WHEN @admit=1 THEN @cost ELSE 0 END', updated)
                self.assertIn('AI reservation already accounted.', updated)

    def test_generated_scripts_are_off_gated_and_inspect_only_reads_catalog(self):
        for suffix, sql in [('migration', render(False)), ('rollback', render(True)), ('inspect', inspect())]:
            self.assertEqual((SQL / f'daily-quota-proposal-{suffix}.sql').read_text(), sql)
        for direction in (False, True):
            sql = render(direction)
            for control in CONTROLS:
                self.assertIn(f'FROM dbo.{control} WITH(UPDLOCK,HOLDLOCK) WHERE Id=1 AND Enabled=0', sql)
            for guard in ('DAILY_QUOTA_TARGET_REFUSED', 'DAILY_QUOTA_V2_REQUIRED',
                          'DAILY_QUOTA_SOURCE_DEFINITION_REFUSED', 'DAILY_QUOTA_SQL_OFF_REQUIRED'):
                self.assertLess(sql.index(guard), sql.index('EXEC sys.sp_executesql @body'))
            self.assertIn('ROLLBACK TRANSACTION', sql)
            self.assertNotIn('dbo.AiQuotaReservation', sql)
        self.assertNotRegex(inspect(), r'(?im)^\s*(?:UPDATE|ALTER|DELETE|EXEC|CREATE|DROP)\b')
        self.assertNotRegex(inspect(), r'(?im)^\s*INSERT\s+(?!@)')

    def test_packaged_fingerprints_match_both_exact_catalogs(self):
        self.assertEqual((ROOT / 'shale-data/src/main/resources/ai/daily-quota-catalog.sql').read_text(),
                         catalog_prefix())
        for name, line_endings, old, new_create, new_alter in pins():
            with self.subTest(name=name, line_endings=line_endings):
                self.assertNotIn(old, (new_create, new_alter))
                self.assertNotEqual(new_create, new_alter)
                for fingerprint in (old, new_create, new_alter):
                    self.assertIn(fingerprint, catalog_prefix())
        self.assertIn("WHERE ModuleState<>'UPDATED'", catalog_prefix())

    def test_only_reserve_accepts_the_confirmed_crlf_variant(self):
        fingerprints = {(name, style): old for name, style, old, _, _ in pins()}
        self.assertEqual(7, len(fingerprints))
        self.assertEqual({('AiReserveQuotaV1', 'CRLF')},
                         {(name, style) for name, style in fingerprints if style != 'LF'})
        self.assertEqual('d73f52950fa61ac68eacda3ffae87e5148d50384fc2e8ddb1c301f7124a64d07',
                         fingerprints['AiReserveQuotaV1', 'CRLF'])
        self.assertEqual('4c8aedf778949a926fdd9705a9e042a1ce583321c54a8f85b52273e357ea0508',
                         fingerprints['AiReserveQuotaV1', 'LF'])
        reserve = dict(bodies())['AiReserveQuotaV1']
        mixed_endings = reserve.replace('\n', '\r\n', 1)
        self.assertNotIn(definition_hash(mixed_endings), fingerprints.values())
        self.assertNotIn(definition_hash(change('AiReserveQuotaV1', mixed_endings, OLD, NEW)),
                         {fingerprint for _, _, _, create, alter in pins() for fingerprint in (create, alter)})
        for rollback in (False, True):
            self.assertIn('q.Name=r.Name AND q.LineEndings=r.LineEndings', render(rollback))
        self.assertIn('LineEndings AS DefinitionLineEndings', inspect())

    def test_search_and_overview_exact_user_limit(self):
        self.seed([10]*49)
        self.assertEqual(self.admitted(10), 1)
        self.seed([1]*9)
        self.assertEqual(self.admitted(10), 0)
        self.assertEqual(self.admitted(1), 1)
        self.seed([1])
        self.assertEqual(self.admitted(1), 0)

    def test_existing_usage_remains_charged_and_rollback_has_no_refund(self):
        self.seed([10]*19+[1]*5)
        self.assertEqual(self.admitted(10), 1)
        old_guard = predicate(self.modules['AiPersistentRememberedDataAdmitV1'])
        self.assertEqual(self.db.execute(old_guard, dict(cost=10, u=1, IntegrationId=1, t=1, now=NOW)).fetchone()[0], 0)
        self.assertEqual(self.db.execute('SELECT SUM(RowCost) FROM AiQuotaReservation').fetchone()[0], 195)

    def test_tenant_boundary_across_integrations_and_tenant_isolation(self):
        for user in range(2, 62):
            self.seed([10]*(9 if user==61 else 10), user=user, integration=user)
        self.assertEqual(self.admitted(10), 1)
        self.seed([10], user=62, integration=62)
        self.assertEqual(self.admitted(1), 0)
        self.assertEqual(self.admitted(10, tenant=2), 1)

    def test_equal_tenant_and_integration_boundary_for_one_integration(self):
        for user in range(2, 62):
            self.seed([10]*(9 if user==61 else 10), user=user)
        self.assertEqual(self.admitted(10), 1)
        self.seed([10], user=62)
        self.assertEqual(self.admitted(1), 0)

    def test_exact_rolling_window_and_denials(self):
        self.seed([10]*50, when=NOW-86400)
        self.assertEqual(self.admitted(10), 1)
        self.seed([10]*50, when=NOW-86399)
        self.assertEqual(self.admitted(10), 0)
        self.seed([0]*20, user=2, when=NOW-1)
        self.assertEqual(self.admitted(1, user=3), 0)  # integration attempt count includes denials
        self.assertEqual(self.admitted(1, user=3, integration=2), 1)

    def test_minute_and_lease_caps_preserved(self):
        for user in range(1, 6):
            self.seed([1], user=user, integration=user, when=NOW-1, released=None)
        self.assertEqual(self.admitted(1, user=7, integration=7), 0)
        self.db.execute('UPDATE AiQuotaReservation SET ReleasedAt=1 WHERE UserId=5')
        self.assertEqual(self.admitted(1, user=1, integration=7), 0)
        self.assertEqual(self.admitted(1, user=7, integration=7), 1)
        self.seed([0]*10, user=7, integration=7, when=NOW-1)
        self.assertEqual(self.admitted(1, user=7, integration=7), 0)

    def test_tenant_minute_cap_and_integration_lease_boundary(self):
        for user in range(2, 8):
            self.seed([0]*10, user=user, integration=user, when=NOW-1)
        self.assertEqual(self.admitted(1), 0)
        self.db.execute('DELETE FROM AiQuotaReservation')  # Reset only this offline fixture.
        self.seed([1], user=2, when=NOW-15, released=None)
        self.seed([1], user=3, when=NOW-1, released=None)
        self.assertEqual(self.admitted(1), 1)
        self.seed([1], user=4, when=NOW-1, released=None)
        self.assertEqual(self.admitted(1), 0)

    def test_two_concurrent_claims_charge_once_and_record_zero_cost_denial(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'quota.sqlite'
            with closing(sqlite3.connect(path)) as target, target:
                self.seed([10]*49+[1]*9)
                self.db.commit()
                self.db.backup(target)
            barrier = Barrier(2)

            def claim(index):
                with closing(sqlite3.connect(path, timeout=10)) as db, db:
                    barrier.wait(timeout=10)
                    db.execute('BEGIN IMMEDIATE')
                    ok = db.execute(self.guard, dict(cost=1, u=1, IntegrationId=1, t=1, now=NOW)).fetchone()[0]
                    db.execute('INSERT INTO AiQuotaReservation VALUES(?,?,?,?,?,?,?,?,?)',
                               (f'claim-{index}', 1, 1, 1, ok, ok, NOW, NOW+15, 1))
                    return ok

            with ThreadPoolExecutor(2) as pool:
                self.assertEqual(sorted(pool.map(claim, range(2))), [0, 1])
            with closing(sqlite3.connect(path)) as db:
                self.assertEqual(db.execute('SELECT SUM(RowCost) FROM AiQuotaReservation').fetchone()[0], 500)
                self.assertEqual(db.execute("SELECT COUNT(*) FROM AiQuotaReservation WHERE InvocationId LIKE 'claim-%' AND Admitted=0 AND RowCost=0").fetchone()[0], 1)


if __name__ == '__main__':
    unittest.main()
