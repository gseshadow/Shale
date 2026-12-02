# Tenant AI connections acceptance

The change starts from [`fd328cff1fff3caa6487f363115d92a6bb3462fc`](https://github.com/gseshadow/Shale/commit/fd328cff1fff3caa6487f363115d92a6bb3462fc) on `codex/latest`. The [operating guide](../architecture/ai-integration-and-mcp.md#shared-tenant-availability-and-release-acceptance) builds on the availability assessment in [PR #2014](https://github.com/gseshadow/Shale/pull/2014).

## Local verification

| Evidence | Result |
| --- | --- |
| Restricted SQL Server, two synthetic tenants | Both tenants started disabled with no policy row. Each administrator enabled their own tenant. Employee enablement, cross-tenant actor/session combinations and direct SQL attempts under the dedicated role were denied. Parallel enablement returned the same version and wrote one audit. A stale disabled revision was rejected and forced audit failure rolled back the insert. |
| Existing OAuth and revocation contracts | Employees could load their own tenant's eligible client and initiate a browser intent after enablement. A foreign client stayed unavailable after the other tenant enabled. The established disable denied subsequent authorization and invalidated the earlier delegated session. Re-enabling did not restore it. Global OFF denied authorization for a separately opted-in tenant. These are foundation-level tests. |
| Server and Web Settings | API tests cover authenticated browser authority, principal-derived tenant and actor, no-store response, administrator denial and generic errors. Web tests cover employee visibility, an explicit click, row version binding, duplicate submission and readback after an uncertain response. Headless Chromium exercised the actual Settings route with synthetic API responses. |
| Successor Case acceptance | **Passed on December 2, 2026** with the approved private fixture. The exact successor method completed with one test executed and zero failures, errors or skips. [Run details](#isolated-successor-sql-acceptance--december-2-2026). |
| ChatGPT public OAuth publication | Shale's current parsers accepted the published stable CIMD document and its JWKS. It offered `none` and `private_key_jwt`, authorization code and refresh grants, one redirect and one RS256 key. Actual ChatGPT callback, token exchange, Streamable HTTP tool discovery and calls remain unobserved. The compatible transport documented for MCP Events does not establish what private custom-server setup negotiates. [OpenAI authentication](https://developers.openai.com/plugins/build/auth) · [OpenAI setup](https://developers.openai.com/plugins/deploy/connect-chatgpt) |

### Commands and results

- `mvn -B -ntp -pl shale-server -am '-Dtest=TenantAiPolicyControllerTest,CimdRuntimeConfigurationTest,ShaleOAuthHumanTest,RememberedConnectionControllerTest,AiSecurityLocalSqlServerTest#settings*+tenantPolicyUsesCurrentAdminContextAndRowVersion+globalTenantIntegrationAndUserRevocationAreLiveAcrossServiceInstances+oauthFreshClientLoaderAndSelfConsentBindEveryOwnerAndExactScopes' -Dsurefire.failIfNoSpecifiedTests=false test` passed 38 tests with the local disposable SQL opt-in. Six were native SQL tests.
- `python build/test-selection/select_tests.py --base fd328cff1fff3caa6487f363115d92a6bb3462fc --head HEAD --format json` selected security data, server and Settings. The emitted Maven batch passed 299 tests. Tests gated on private SQL fixtures executed zero scenarios in that batch. The selector suggested the informational historical suite because of the new SQL resource. That historical suite was outside the focused and critical runs.
- `mvn -B -ntp test` passed the 294-test critical reactor.
- `npm test -- src/RememberedConnections.test.tsx src/App.test.tsx src/rememberedConnectionsApi.test.ts` passed 94 tests. `npm test -- src` passed 702. `node --test tests/static-routing.test.mjs` passed four. `npm run build` passed.
- `python build/sql-confinement/generate-tenant-policy-settings.py --check` and `git diff --check` passed.

### Isolated successor SQL acceptance — December 2, 2026

[PR #2016](https://github.com/gseshadow/Shale/pull/2016) was tested at `df7937b9aeb0012478ae853e61c0d1eb9e07f4a5`. The attached 328,542-byte private candidate matched the pinned SHA-256 `4b64b50da531ebc6a2eb9dc26c6555ef555621df371fe9d8a5cf994fb6e8417f`. The test used the existing hash-gated launcher, certificate-verified TLS to a task-owned loopback SQL Server 2022 Developer container, nonce databases and logins, and synthetic tenant and Case rows. Both SQL and the forked JVM used UTC. The SQL Server image digest was `sha256:4525e3efac9f3e241cb003bb2ff2a82818b502f37e12049d788b1a9fa7e13b7f`.

```bash
TZ=Etc/UTC mvn -B -ntp -Duser.timezone=Etc/UTC -pl shale-data -am \
  '-Dtest=AiUntilRevokedPublicLocalSqlServerTest#untilRevokedTenantSettingsInstallerAndSharedCaseFlow' \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

The execution supplied the documented private fixture and SQL variables, a Maven settings file for the workspace cache, and the local CA truststore to the forked JVM. The first run executed the selected method and failed closed on a registry compatibility query timeout before exercising tenant and Case assertions. The second run used four allocated SQL vCPUs in place of three, with the same image, fixture, code and verification deadlines. Surefire recorded the exact method, one test, zero failures, zero errors and zero skips.

The completed method installed the generated Settings SQL with all five global controls OFF, checked the dedicated role and module through the reviewer, enabled the two synthetic tenants independently, confirmed the second tenant had no approval after the first approved, and obtained separate consent and token exchange for each. Three successful Case overviews reached the audited handoff. Cross-tenant overview attempts were denied in both directions. Disabling one tenant denied its existing access while the other tenant still completed an audited overview. Read-only cleanup checks reported zero fixture databases and logins before the test-owned container and private run material were removed.

The production package review confirmed that the schema stage references the same additive installer, the attestation stage uses the same supplemental catalog verification, and maintenance uses global controls without invoking tenant disable. Generated SQL consistency, the offline PowerShell Review stage and the rollout projection checks passed. Azure-specific contained-user creation, live app settings and live Hermes and ChatGPT acceptance remain subsequent operator stages. No production service was contacted.

### Settings previews

- [Light, tenant disabled and ready to enable](evidence/tenant-ai-policy-settings/light.png)
- [Dark, enablement confirmed on mobile](evidence/tenant-ai-policy-settings/dark.png)

## Historical nonproduction observations and live-client preparation

The historical test site was `shale-mcp-acceptance` in resource group `Shale`. Read the [scoped Azure metadata commands](azure-mcp-acceptance-next-steps.md#2-next-read-only-azure-metadata-commands-powershell-7) with the operator's existing Azure session. Confirm the exact app, artifact, test issuer/resource, browser origin and `ShaleMcpAcceptance` database binding. The recorded cleanup left the site stopped. Anonymous checks returned HTTP 403 with Azure's stopped page for the root, MCP resource, authorization metadata and, on retry, protected-resource metadata. Restoration requires separate authorization for the existing app and the shared-plan readiness checks. If a different retained route is already available, obtain its verified URL and database binding from the operator.

Before opening either client, reconcile the retained synthetic tenant ID, current test administrator and employee, known synthetic Cases, installed schema/RLS, effective policy, app/approval state and OAuth metadata using existing read-only access. The historical fixture's tenant and Case IDs do not identify the retained tenant. The prior study verified the offline schema hashes. The original assessment had no private schema export, SQL access or deployed test identity.

- **Hermes on MedicalLNC.** MedicalLNC did not resolve from this Cloud environment. In an approved local session run `Get-Command hermes -All`, `hermes --version`, `hermes profile list` and the installed release's MCP help. Use a separate test profile and the confirmed test endpoint. Follow the [Hermes runbook](../architecture/ai-integration-and-mcp.md#existing-tenant-and-hermes-acceptance) for setup, administrator review, employee consent, both synthetic Case operations, audit reconciliation, restart, token renewal and revocation.
- **ChatGPT in the selected workspace.** After the test service is verified, the workspace administrator opens **Plugins → + → Add custom MCP server**, names it **Shale Synthetic Test**, enters the verified HTTPS MCP endpoint and selects OAuth with CIMD where offered. Record the actual callback and client document from the management page. Follow the [private workspace runbook](../architecture/ai-integration-and-mcp.md#chatgpt-compatibility-and-workspace-runbook) through Shale sign-in, separate tenant approval and employee consent, discovery, both synthetic Case calls, refresh and revocation. The plan and actual registration method remain unconfirmed.

No production change, live client authorization or Case operation was performed. Earlier [isolated successor verification](mcp-phase1-acceptance.md#resumed-successor-acceptance--november-30-2026) remains the evidence for stock Hermes tool calls, refresh replay protection, employee deactivation and audited Case handoff. The current [production rollout](../production-mcp-tenant-settings-rollout.md) uses the existing production endpoint and synthetic test tenant for live Hermes and ChatGPT, following the private fixture gate and separately authorized deployment. The separate Azure acceptance app stays stopped.
