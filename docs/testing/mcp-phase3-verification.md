# MCP Phase 3 owner connection verification

The starting commit was [`dae1abf4ece6a7557894f854c90cf7f5b392ae77`](https://github.com/gseshadow/Shale/commit/dae1abf4ece6a7557894f854c90cf7f5b392ae77), the merge of [PR #2012](https://github.com/gseshadow/Shale/pull/2012) into `codex/latest`. Phase 3 uses the [existing operating guide](../architecture/ai-integration-and-mcp.md#manage-your-ai-connections) and preserves the separate [Phase 1](mcp-phase1-acceptance.md) and [Phase 2](mcp-phase2-verification.md) acceptance records.

## Acceptance

| Area | Evidence |
| --- | --- |
| Web owner inventory | Component tests cover multiple rows, active, expired and revoked states, mask values 1, 2 and 3, consent time, last successful use, idle deadline and available actions. The web list and single-connection mutation remain user-initiated. |
| Disconnect and interrupted outcomes | Tests cover the single POST and authoritative GET, duplicate-click suppression, confirmed disconnection with a failed readback, explicit recovery after lost mutation responses, retry by read only, and cancellation on session change. Expired and revoked rows offer no disconnect action. |
| Owner and tenant boundary | Controller tests verify the owner projection, request identity derived from the current WEB principal, same-tenant foreign actor and different tenant mismatch rejection, and generic failures. The unchanged restricted SQL list and single disconnect retain the Phase 1 native owner, cross-tenant and audit rollback evidence. Phase 3 ran no new SQL fixture. |
| Desktop action | An FXML runtime test verifies the Personal location, accessible control label, exact fixed public URI reaching the existing launcher, and manual fallback on launch failure. The test uses an injected browser launcher; the stock JavaFX application uses the existing OS browser helper. |
| Browser entry | Actual browser routes opened at the corresponding local shortcut destination. Chromium tested a fresh browser tab through ordinary login and a saved synthetic session through normal verification. Both focused Connected apps. The run exercised keyboard reload and Disconnect, a lost response and safe reload, and no horizontal page overflow at 390 px. Browser API responses were synthetic. |
| Owner Disconnect All | Deferred. The owner capability exposes a capped list and one-root disconnection. The [separate proposal](../architecture/ai-integration-and-mcp.md#disconnect-all-proposal-for-separate-review) covers required SQL, permission, audit, bounded inventory and concurrency review. |

## Checks

- `npm test -- src` passed 699 tests. `node --test tests/static-routing.test.mjs` passed four routing checks. `npm run build` passed TypeScript and Vite.
- `DISPLAY=:77 mvn -pl shale-ui,shale-server -am -Dtest=SettingsFxmlLoadTest,RememberedConnectionControllerTest -Dsurefire.failIfNoSpecifiedTests=false test` passed all nine tests. Xvfb supplied the local JavaFX display.
- `python build/test-selection/select_tests.py --base origin/codex/latest --head HEAD` selected the server owner and OAuth contracts, Settings, UI behavior, FXML and shared semantic controls. Its display-enabled Maven batch passed 112 tests.
- `DISPLAY=:77 mvn test` passed the 294-test critical reactor. `git diff --check` and the changed relative documentation links passed.
- The browser smoke used headless Chromium 151 on a loopback Vite instance with fixture-only responses. The JavaFX preview loaded the real Settings FXML and applied the application themes on the virtual display.

## Visual previews

| Surface | Light | Dark |
| --- | --- | --- |
| Web Settings owner inventory | [Desktop-width browser](evidence/mcp-phase3/web-light.png) | [390 px viewport](evidence/mcp-phase3/web-dark.png) |
| Shale Desktop Personal Settings | [JavaFX Light](evidence/mcp-phase3/desktop-light.png) | [JavaFX Dark](evidence/mcp-phase3/desktop-dark.png) |

## Scope

**Phase 3 passes local web and JavaFX acceptance within the owner-management scope.** The existing remembered owner API, SQL, OAuth authority, tenant approval and audit contracts apply. The view covers up to 100 most recent roots returned by the applicable owner projection. Other historical grant families remain outside this view. A default browser launched in a new tab can require sign-in because Shale Web credentials are per-tab. The desktop shortcut transfers only the public destination. The public website and installed desktop are outside this verification. No live client records, production deployment or installer publication were involved.
