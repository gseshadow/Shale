import assert from 'node:assert/strict';
import { performance } from 'node:perf_hooks';
import { pathToFileURL } from 'node:url';

const protocol = '2026-07-28';
const build = '2.4.0';

// Accept only the numeric IPv4 loopback fixture and its literal endpoint.
export function fixtureTarget(value) {
  if (typeof value !== 'string' || !/^http:\/\/127\.0\.0\.1:[1-9]\d{3,4}\/mcp$/.test(value)) {
    throw new Error('PHASE1_FIXTURE_TARGET_REFUSED');
  }
  try {
    return new URL(value);
  } catch {
    throw new Error('PHASE1_FIXTURE_TARGET_REFUSED');
  }
}

export function transportEvidence(started, elapsed = performance.now() - started) {
  if (!Number.isFinite(elapsed) || elapsed < 0 || elapsed > 60_000) {
    throw new Error('PHASE1_TIMING_REFUSED');
  }
  return { client: 'MCP TypeScript SDK', build, protocol, stage: 'DISCOVER_AND_LIST',
    status: 'PASS', elapsedMs: Math.round(elapsed) };
}

async function main() {
  const target = fixtureTarget(process.env.SHALE_PHASE1_MCP_URL);
  const token = process.env.SHALE_PHASE1_MCP_ACCESS;
  assert.match(token ?? '', /^[A-Za-z0-9_-]{43}$/);
  const { Client, StreamableHTTPClientTransport } = await import('@modelcontextprotocol/client');

  const started = performance.now();
  const client = new Client({ name: 'shale-phase1', version: '1' }, {
    versionNegotiation: { mode: { pin: protocol }, probe: { timeoutMs: 5000, maxRetries: 0 } },
  });
  let posts = 0;
  const transport = new StreamableHTTPClientTransport(target, {
    requestInit: { headers: { Authorization: `Bearer ${token}` } },
    fetch: async (input, init) => {
      assert.equal(fixtureTarget(String(input)).href, target.href);
      assert.equal(init.method, 'POST');
      const response = await fetch(input, { ...init, redirect: 'error' });
      assert.equal(response.status, 200);
      assert.equal(response.headers.get('mcp-session-id'), null);
      posts++;
      return response;
    },
  });
  try {
    await client.connect(transport);
    assert.equal(client.getProtocolEra(), 'modern');
    assert.equal(client.getServerVersion().name, 'shale-mcp');
    assert.deepEqual((await client.listTools()).tools, []);
    assert.equal(posts, 2);
  } finally {
    await client.close();
  }
  console.log(JSON.stringify(transportEvidence(started)));
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    await main();
  } catch {
    // SDK and fetch errors can include request/response data.
    console.error('PHASE1_STOCK_TRANSPORT_FAILED');
    process.exitCode = 1;
  }
}
