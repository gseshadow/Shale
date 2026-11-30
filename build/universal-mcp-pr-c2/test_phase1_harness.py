"""Offline contracts for the Phase 1 browser and ingress evidence fixtures."""
import json
import unittest
from urllib.parse import urlencode

from browser import browser_targets
from front import report_stage


class Phase1HarnessTest(unittest.TestCase):
    def test_fixture_browser_accepts_only_local_authority_and_callback(self):
        path = '/oauth/mcp/authorize?'
        callback = 'http://127.0.0.1:27890/callback'
        query = urlencode({'redirect_uri': callback, 'state': 'synthetic'})
        self.assertEqual(callback, browser_targets('https://shale.test' + path + query))
        for origin in ['https://api.myshale.com', 'http://shale.test', 'https://shale.test:444']:
            with self.subTest(origin=origin), self.assertRaisesRegex(ValueError, 'TARGET_REFUSED'):
                browser_targets(origin + path + query)
        for redirect in ['https://shale.test/callback', 'http://localhost:70000/oauth/callback',
                         'http://localhost:27890/callback?value=synthetic']:
            with self.subTest(redirect=redirect), self.assertRaisesRegex(ValueError, 'TARGET_REFUSED'):
                browser_targets('https://shale.test' + path + urlencode({'redirect_uri': redirect}))

    def test_ingress_uses_closed_stages_without_body_values_or_path_identifiers(self):
        for path, payload, expected in [
            ('/mcp', {'method': 'tools/call', 'params': {'query': 'synthetic'}}, 'CALL'),
            ('/mcp', {'method': 'synthetic'}, 'MCP'),
            ('/mcp', {'method': ['synthetic']}, 'MCP'),
            ('/oauth/mcp/token', {'refresh_token': 'synthetic'}, 'TOKEN'),
            ('/api/mcp/connections/synthetic/disconnect', {}, 'OTHER'),
        ]:
            with self.subTest(expected=expected):
                self.assertEqual(expected, report_stage(path, json.dumps(payload)))


if __name__ == '__main__':
    unittest.main()
