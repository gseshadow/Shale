"""Exercise the unmodified Hermes tool handlers without emitting result bodies."""
import json
import sys
import time

from tools.mcp_tool_discovery import register_mcp_servers
from tools.mcp_tool_handlers import _make_tool_handler


def main():
    expected_case = int(sys.argv[1]) if len(sys.argv) == 2 else 100
    servers = {'shale': {'url': 'https://shale.test/mcp', 'auth': 'oauth', 'connect_timeout': 30}}
    names = register_mcp_servers(servers)
    if len(names) != 2:
        raise AssertionError('EXPECTED_TWO_FIXTURE_TOOLS')
    for tool, arguments in (
            ('search_cases', {'query': 'Literal', 'page': 0}),
            ('get_case_overview', {'caseId': expected_case})):
        started = time.monotonic()
        reply = json.loads(_make_tool_handler('shale', tool, 10)(arguments))
        if 'error' in reply:
            raise AssertionError('FIXTURE_TOOL_REJECTED')
        result = reply.get('structuredContent', reply.get('result'))
        if isinstance(result, str):
            result = json.loads(result)
        if not isinstance(result, dict):
            raise AssertionError('STRUCTURED_FIXTURE_RESULT_REQUIRED')
        if tool == 'get_case_overview' and result.get('case', {}).get('caseId') != expected_case:
            raise AssertionError('EXPECTED_SYNTHETIC_OVERVIEW')
        if tool == 'search_cases' and not result.get('items'):
            raise AssertionError('EXPECTED_SYNTHETIC_SEARCH')
        print(json.dumps({'stage': tool, 'status': 'PASS',
                          'elapsedMs': round((time.monotonic() - started) * 1000)}), flush=True)


if __name__ == '__main__':
    try:
        main()
    except Exception:
        print('{"stage":"FIXTURE_HERMES_TOOL","status":"FAIL"}', flush=True)
        raise SystemExit(1) from None
