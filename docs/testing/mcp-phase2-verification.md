# MCP Phase 2 web onboarding verification

Phase 2 starts at [`9d4165528a7bdbe7691e8730fe49a07aa794f740`](https://github.com/gseshadow/Shale/commit/9d4165528a7bdbe7691e8730fe49a07aa794f740), the merge of [PR #2011](https://github.com/gseshadow/Shale/pull/2011). The prior stock-client, native SQL and teardown results retain their isolated [`UNTIL_REVOKED_V1` Phase 1 acceptance scope](mcp-phase1-acceptance.md#resumed-successor-acceptance--november-30-2026).

## Browser behavior

| Scenario | Verified behavior |
| --- | --- |
| First tenant approval | The administrator sees the application ID and requested permissions. An explicit tenant approval leads to a separate personal consent screen. The browser sends each decision through its existing endpoint. Employees see no administrative approval action. |
| Existing exact approval | Separate employee sessions proceed to personal consent using the current server approval for both CIMD and retained DCR in the component suite. Chromium exercised the administrator sign-in and two separate employee sessions with an already-approved CIMD fixture. The browser test fixtures simulate the authority projection. Phase 1 independently verified the real SQL authority and stock-client handoff. |
| Waiting, fresh registration and renewed approval | Pending employees can check the same request after review. A new DCR ID with the same display name remains pending in the UI fixture. Renewed approval explains the effect on existing connections and requires an explicit administrator action. |
| Personal consent, expiry and denial | Consent shows the signed-in actor, application, approved permissions, disclosure notice and intent deadline. Expiry disables both decisions. Denial returns through the original validated callback and the assistant receives `access_denied`. |
| Expired or interrupted setup | A missing request or unreadable response provides a restart instruction using the same saved assistant setup. After a lost mutation response, the UI explains where to check the outcome before retrying. No mutation is replayed. |
| Connected apps | The Settings card provides the canonical production URL and separate user and administrator instructions. Clipboard success is announced. When clipboard access fails, the URL is selected for manual copy. An explicit Disconnect uses the existing owner endpoint. Removing a connection on the assistant and revoking future access on Shale are described separately. |
| Confidential client compatibility | The pre-registered browser fixture continues directly to personal consent with the existing bound decision and callback. Focused Java tests pass the pinned assertion and related browser and actor checks. The isolated Phase 1 live pinned RS256 acceptance is retained. |

## Checks

- `npm test -- src/OAuthConsent.test.tsx src/RememberedConnections.test.tsx src/App.test.tsx` passed 120 tests.
- `npm test -- src` passed 693 tests and `node --test tests/static-routing.test.mjs` passed all four routing checks. The unfiltered `npm test` also discovers the Node-only routing file under jsdom and fails to load it there.
- `npm run build` passed TypeScript and the Vite build.
- `mvn -pl shale-server -am -Dtest=PinnedClientAssertionTest,OAuthBrowserFilterTest,CimdApplicationAccessTest,ShaleOAuthHumanTest -Dsurefire.failIfNoSpecifiedTests=false test` passed all 17 focused checks.
- `python build/test-selection/select_tests.py --base origin/codex/latest --head HEAD` mapped the changed web consumers to the server authorization and MCP contracts. The selected Maven batch passed 88 tests and the critical `mvn test` reactor passed 294 tests. `git diff --check` passed.
- Headless Chromium 151 exercised the actual Vite routes using loopback-only synthetic responses and callbacks. The run covered administrator sign-in and approval, employee reuse, fresh pending registration, renewed review, expiry, denial, interruption, keyboard copy, and owner disconnect. Clipboard fallback, decision-response loss and callback rejection are covered in the web component tests.

## Visual previews

The previews contain synthetic names, application IDs and connection information.

| Surface | Previews |
| --- | --- |
| Onboarding approval | [Administrator review, Light](evidence/mcp-phase2/approval-light.png), [employee waiting, Light](evidence/mcp-phase2/pending-light.png), [renewed review, Light](evidence/mcp-phase2/renewal-light.png) |
| Personal consent | [Approved application and personal consent, Dark at 390 px](evidence/mcp-phase2/consent-dark.png) |
| Web Settings | [Employee copy and existing connection, Light](evidence/mcp-phase2/connected-apps-light.png), [administrator guidance, Dark](evidence/mcp-phase2/connected-apps-dark.png) |

## Documentation and operating limits

The [canonical operating guide](../architecture/ai-integration-and-mcp.md#mcp-operating-guide-and-implementation-map) tracks endpoints, component ownership, registration, tenant and personal authorization, token and revocation behavior, SQL and audit boundaries, tool wiring, setup, operations and troubleshooting. Its constrained next-phase prompt covers owner connection details and a desktop entry point. The [production rollout ledger](../architecture/mcp-until-revoked-approval-v1.md) retains its point-in-time scope.

**Phase 2 passes at local web acceptance scope.** Phase 1 supplies the existing isolated server and independent-client evidence. Fresh installs that present a different application ID can still require separate approval. Workspace policies, compatible client versions and Shale tenant opt-in still govern onboarding. Desktop connection management, bulk owner revocation and a tenant administration console remain planned.
