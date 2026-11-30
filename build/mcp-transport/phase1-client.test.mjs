import assert from 'node:assert/strict';
import { test } from 'node:test';
import { fixtureTarget, transportEvidence } from './phase1-client.mjs';

test('the stock probe refuses external destinations and ambiguous fixture URLs', () => {
  assert.equal(fixtureTarget('http://127.0.0.1:18443/mcp').port, '18443');
  for (const value of [undefined, 'https://api.myshale.com/mcp', 'http://localhost:18443/mcp',
    'http://127.0.0.1:18443/mcp?secret=synthetic', 'http://127.0.0.1:18443/mcp#fragment',
    'http://127.0.0.1:70000/mcp', 'http://127.0.0.1:80/mcp']) {
    assert.throws(() => fixtureTarget(value), { message: 'PHASE1_FIXTURE_TARGET_REFUSED' });
  }
});

test('the stock probe report has a fixed shape and refuses arbitrary values', () => {
  assert.deepEqual(transportEvidence(0, 12.4), {
    client: 'MCP TypeScript SDK', build: '2.4.0', protocol: '2026-07-28',
    stage: 'DISCOVER_AND_LIST', status: 'PASS', elapsedMs: 12,
  });
  assert.throws(() => transportEvidence(0, 'synthetic secret'), { message: 'PHASE1_TIMING_REFUSED' });
});
