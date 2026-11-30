# MCP Phase 1 acceptance — November 30, 2026

Phase 1 used `origin/codex/latest` at
[`bba40a1b46b8844d27ac4209dc0327f695d6754e`](https://github.com/gseshadow/Shale/commit/bba40a1b46b8844d27ac4209dc0327f695d6754e).
This is the test and evidence record for the [canonical architecture and operating guide](../architecture/ai-integration-and-mcp.md#mcp-operating-guide-and-implementation-map).
No production endpoint, account, record, configuration, registration, deployment or tool change was involved.

## Outcome and evidence levels

| Stage | Result and boundary |
| --- | --- |
| Independent modern transport | PASS on an ephemeral loopback servlet using actual `McpGate`, mounted SDK transport and Shale's empty fixture catalog. Pinned TypeScript MCP SDK 2.4.0 used modern discovery and listing with a synthetic bearer. Pinned unmodified Hermes `v2026.9.24` also listed successfully in two separate processes. The restart reused fixture configuration and did not exercise OAuth credential storage or renewal. |
| Focused wire and authorization policies | PASS for the executed Java suite. It covers protected-resource and AS discovery, feature gates, scoped catalog behavior, actual modern wire, legacy rejection, token/PKCE/resource rules, pinned assertions, DCR request/response profile, consent transport and the remembered owner controller. These are component and local transport cases. |
| Employee browser flow | PASS for four added React tests with mocked service responses. Each of two employee actors goes directly from an approved CIMD or DCR response to a separate personal consent, without a tenant approval mutation. Existing tests cover pending ordinary employee, administrator approval, explicit denial, session teardown and callback behavior. They do not establish that SQL or the stock client produced those responses. |
| Tenant trust and separate employee grants on current schema | BLOCKED before SQL. Added current-contract scenarios for one admin followed by two employees on shared CIMD and retained DCR identities, independent attribution, scoped owner Disconnect, a different tenant and persisted service composition across logout and refresh. Maven compiles them. The existing suite stopped at its fixture assumption, with zero native successor tests executed. |
| Fresh DCR installations | The source assigns a new registration ID and application row to each successful registration. Independent fresh profiles with identical metadata are expected to trigger separate approvals if each performs DCR. The added native test verifies this at the SQL boundary when the fixture is available. The current stock end-to-end result is open. |
| Real browser, current SQL and tools | BLOCKED. Fresh stock CIMD, DCR, pre-registered public/confidential continuity, login with real synthetic accounts, resumed WEB authorization, employee revocation and attribution, real tool handoff, refresh/reuse, deactivation and restart without browser login or personal re-consent on the current contract require the disposable fixture. Existing predecessor and local policy evidence remains valid at its own scope. |

The fixture expects the approved schema-only SQL export with SHA-256
`4b64b50da531ebc6a2eb9dc26c6555ef555621df371fe9d8a5cf994fb6e8417f`.
It was absent from the checkout and attached file locations at execution.
The current C2 fixture refuses to start without the disposable opt-in. No shared remote database or
substitute schema was used. Docker could fetch SQL Server, but no SQL container was started without the approved export.

## Employee and application identity findings

The [DCR registration SQL](../../build/sql-confinement/external-v2-registration.sql) creates a unique
wire ID and application ID even for matching metadata. The fingerprint in the [DCR admission path](../../build/sql-confinement/dcr-v3.sql)
bounds repeated submissions. It does not transfer approval. [Persistent trust](../../build/sql-confinement/until-revoked-v1-policy.sql)
ties exact application identity/revision, metadata digest, integration, tenant, approval revision and
scope to the administrator decision. One known eligible identity can support many employees in the
same tenant. A changed CIMD revision, scope ceiling or newly issued DCR ID requires the relevant
tenant decision. In the DCR case, a different registration is a genuine Shale identity boundary even
when the user experiences the same product being installed twice. Unverified names or identical
metadata strings cannot establish trust across those boundaries.

See [employee steps](../architecture/ai-integration-and-mcp.md#connect-as-an-employee) and
[administrator steps](../architecture/ai-integration-and-mcp.md#enable-and-manage-as-an-administrator).
The Phase 1 fixture supports separate synthetic actors, pending versus approved comparisons, explicit
consent or denial, closed timings and a nonce-database cleanup path. Approval, consent, authority,
tool and audit outcomes are still decided by the original application and SQL procedures. The phase
adds no application audit type or new production state.

## Commands and reproducibility

The existing local JDK 21/Maven wrapper was used. Run these from the repository root unless noted.

| Check | Command or invocation | Result |
| --- | --- | --- |
| Pinned stock dependencies | `npm install --prefix shale-server/target/phase1-client --save-exact @modelcontextprotocol/client@2.4.0`. Check out Hermes `v2026.9.24` at `f97608f178d1ffeca59860195ab7da295f7c8e5f` and run `uv sync --frozen --python 3.12 --extra mcp` in that checkout. | SDK 2.4.0 and Hermes release installed outside serving artifacts. Hermes reported v0.21.5 (2026.9.24). |
| Focused Maven | `SHALE_PHASE1_STOCK_NODE=true SHALE_PHASE1_HERMES_BIN=/absolute/path/to/hermes mvn -B -ntp -pl shale-server -am -Dtest=McpTransportTest,McpSdkCompatibilityTest,OAuthMetadataTest,OAuthBrowserFilterTest,OAuthCodeExchangePolicyTest,DcrRegistrationEndpointTest,CimdBrowserBindingTest,PinnedClientAssertionTest,RememberedConnectionControllerTest,AiUntilRevokedPublicLocalSqlServerTest -Dsurefire.failIfNoSpecifiedTests=false test` | 64 passed. Zero native successor cases executed under the fixture assumption. |
| Affected Maven | `python3 build/test-selection/select_tests.py --base origin/codex/latest --head HEAD --format json`, then `mvn -B -ntp` with its `selected_maven_args` and the stock probe opt-in. | 288 executed and passed across core/data/server. Local SQL classes stopped at their opt-in assumptions. |
| Critical Maven | `SHALE_PHASE1_STOCK_NODE=true mvn -B -ntp test` | 294 executed and passed across the reactor. |
| Web | From `shale-web/`, `npm ci`, `npm test -- src/OAuthConsent.test.tsx src/RememberedConnections.test.tsx src/rememberedConnectionsApi.test.ts`, and `npm run typecheck`. | 44 tests and typecheck passed. |
| Evidence and target guards | `node --test build/mcp-transport/phase1-client.test.mjs` and `python3 -m unittest discover -s build/universal-mcp-pr-c2 -p test_phase1_harness.py -v`. | Four passed. Fixed report shape, local URL refusal, callback refusal and closed ingress logging. |
| Existing DCR and deployment contracts | `python3 -m unittest discover -s build/sql-confinement -p test_dcr_v3.py`, the same command with `test_external_v2.py`, and `python3 -m unittest discover -s build/deployment-binding -p test_packet.py`. | 14 passed. Offline generation/check mode, no database operation. |
| Existing Hermes PowerShell harness | `python3 -m unittest discover -s build/azure-mcp-acceptance -p test_hermes_acceptance.py` with PowerShell 7.5.4. | 19 passed, one Windows MSI launcher case blocked by the absent `az.cmd`/bundled `python.exe` installation. This host never ran an Azure acceptance command. |
| Successor HTTP fixture | `mvn -B -ntp -pl shale-server -am test-compile`, then `javac --release 21 -cp "$TEST_CLASSPATH"` over `build/universal-mcp-pr-c2/src` using server Surefire Java classpath plus `shale-data/target/test-classes`. Invoke `DcrConnectionFixture --until-revoked` without the disposable opt-in to check refusal. | Sources compiled, expected startup refusal before SQL passed. Runtime with authoritative SQL is open. |
| Change checks | `git diff --check`, changed-path review, Markdown relative links and Mermaid parse. | Application code, runtime SQL, production settings and tool catalog are outside the diff. |

The [sanitized evidence](evidence/mcp-phase1/summary.json) contains only approved execution stages
and timings. For the blocked run, follow the [successor fixture instructions](../../build/universal-mcp-pr-c2/README.md#phase-1-successor-mode).
Run the existing `AiUntilRevokedPublicLocalSqlServerTest` and the stock browser matrix once the exact
export and disposable TLS setup are available. Preserve no raw logs, callback URLs, private profiles,
credentials or Case results in Git. The next bounded prompt in the canonical guide gates changes on
this remaining evidence.
