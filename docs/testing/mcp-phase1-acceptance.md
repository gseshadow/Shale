# MCP Phase 1 acceptance — November 30, 2026

The initial Phase 1 run used `origin/codex/latest` at
[`bba40a1b46b8844d27ac4209dc0327f695d6754e`](https://github.com/gseshadow/Shale/commit/bba40a1b46b8844d27ac4209dc0327f695d6754e).
This is the test and evidence record for the [canonical architecture and operating guide](../architecture/ai-integration-and-mcp.md#mcp-operating-guide-and-implementation-map).
No production endpoint, account, record, configuration, registration, deployment or tool change was involved.

## Resumed successor acceptance — November 30, 2026

The resumed run started from `codex/latest` at `0c7946e96882d74a026965f64a856143e5e85f2d`, the merge of [PR #2010](https://github.com/gseshadow/Shale/pull/2010). Both supplied copies were 328,542 bytes and matched the pinned candidate SHA-256. The file remained private and the existing restricted schema parser ran against the approved bytes. The run used the TEST server identity on `shale.test`, loopback-only Developer SQL Server 2022 with verified TLS, nonce databases, restricted SQL identities and synthetic users and Case rows. The certificate, browser, client and evidence helpers stayed on the isolated fixture paths. Public Hermes CIMD metadata was fetched through the existing numeric-address fixture proxy with TLS verification. This is isolated acceptance evidence. SQL Server image digest was `sha256:4525e3efac9f3e241cb003bb2ff2a82818b502f37e12049d788b1a9fa7e13b7f`.

| Phase 1 requirement | Evidence |
| --- | --- |
| Fresh CIMD and DCR | Stock Hermes `v2026.9.24` completed the DCR discovery, registration, browser authorization, code exchange and modern tool discovery path. With CIMD advertised, stock Hermes used its published client identity and completed the same lifecycle. The legacy probe correctly gave way to modern discovery. |
| Administrator and two employees | For each mechanism, the administrator approved the application once and separately consented. Two ordinary employees reached personal consent without a second tenant approval. Restricted SQL evidence independently attributed completed tool handoffs to all three principals in each mechanism. The other tenant saw a pending application for the same CIMD identity. |
| Retained versus fresh DCR | A positive stock control copied only the synthetic public client's registration metadata into the two separate employee profiles. Each obtained its own consent and token. No personal credential or session was copied. Two other untouched profiles automatically received different client IDs and stopped at tenant approval. SQL recorded three DCR registrations and one approved application. Reusing a public registration this way was a controlled comparison. Ordinary employees should keep their own saved profile and follow their operator's approved setup. |
| Actual authorized tool delivery | Stock Hermes handlers returned a verified nonempty synthetic search and the expected minimized synthetic overview for the administrator and both employees. The output bodies stayed private. Aggregate SQL evidence joined three distinct actors per mechanism to consumed handoffs and committed allowed-read audits. |
| Existing web session and user denial | A synthetic employee signed into Shale in the same browser tab before initiating OAuth. The page reused the existing session, the employee denied consent, and the stock client received no credential. |
| Restart and automatic refresh | New stock processes loaded the saved CIMD and retained DCR profiles and discovered both tools without a browser prompt. After access expired naturally, fresh stock processes rotated both stored OAuth credentials and delivered both tools for the DCR administrator and a CIMD employee. |
| Individual and tenant revocation | The isolated live HTTP paths revoked one remembered OAuth connection while the other employee retained access, then revoked the DCR application as the current tenant administrator. The affected DCR access and refresh were denied and the independent CIMD connection still worked. The native owner Disconnect test separately checks the self-management path and owner boundary. |
| Refresh reuse protection, deactivation and cross-tenant data denial | Eight targeted authoritative SQL tests passed. The successor rejected reuse of a rotated refresh token and denied the revoked descendant access. Account deactivation blocked tool admission and refresh for that employee while a second employee retained access. The second tenant retained its own authority and could not read the first tenant’s Case. |
| Existing pre-registered flows | The already-registered public client completed a fresh S256 authorization and an authorized tool call over HTTP on the same successor fixture. A separate TLS-validated loopback SQL endpoint test passed the existing pre-registered pinned RS256 proof, S256, refresh rotation, assertion reuse checks and rejection contract. |
| Fixture teardown | The browser and loopback front end exited and the private stock profiles were retired. Before removing the task-owned SQL Server container, read-only catalog checks confirmed zero remaining fixture databases and logins. |

The first native test attempt failed closed at deployment-timezone verification before scenario assertions. The fixture's SQL Server used UTC and the Maven JVM initially inherited a different timezone. The rerun used `TZ=Etc/UTC` and `-Duser.timezone=Etc/UTC` to match the fixture. The initial scripted stock enable-tools prompt timed out after successful token issuance and discovery. A stock save from the existing OAuth cache completed without another personal consent. One initial retained-DCR browser attempt ended after consent presentation and before a confirmed callback. The retained-registration cases subsequently completed for both employees. Prior PR #2009 component and transport results remain historical evidence at their recorded scope.

**Phase 1 passes at isolated successor scope.** The [closed successor evidence](evidence/mcp-phase1/successor.json) retains outcome labels, counts and timing without credentials, callback values, application or user identifiers, or synthetic Case output. No production change, deployment or Phase 2 implementation occurred.

### Targeted reproduction

Use the [C2 successor instructions](../../build/universal-mcp-pr-c2/README.md#phase-1-successor-mode), RSA certificate and truststore in a private local directory, and the approved candidate. Set the existing `LOCAL_DISPOSABLE_AI` opt-in and exact fixture SHA. Match the JVM timezone to the disposable SQL Server timezone. Use method-only selection so the authoritative suite does not repeat unrelated historical scenarios:

```sh
TZ=Etc/UTC mvn -B -ntp -Duser.timezone=Etc/UTC -pl shale-data -am \
  '-Dtest=AiUntilRevokedPublicLocalSqlServerTest#untilRevokedNativeOAuthCaseRefreshLogoutAndTenantRevocation+untilRevokedMissingGrantAndRequiredAuditFailureStayDenied+untilRevokedCimdPublicationUsesPersistentBrowserTokenAndCaseAuthority+sameDcrApplicationNeedsOneTenantApprovalAndThreeIndependentConsents+freshDcrRegistrationsWithIdenticalMetadataHaveSeparateTenantTrust+cimdSamePublishedIdentityReusesApprovalForSeparateEmployees+rememberedTwoTenantToolsRotationAndWebsiteLogout+deactivatedEmployeeLosesToolAndRefreshWhileAnotherEmployeeRetainsAccess' \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

The additional confidential continuity invocation used `-pl shale-server -am -Dshale.acceptance.production=true -Dtest=OAuthAuthorizationFlowTest#maintainedConfidentialEndpointRequiresPinnedJwtAndPkceAndRejectsReplayAcrossCodes -Dsurefire.failIfNoSpecifiedTests=false`, with the disposable CA in the forked JVM truststore. The production-mode flag selects the existing local TLS test composition. The database target stayed loopback. The two Phase 1 browser/ingress guard tests and `git diff --check` passed.

## Initial PR #2009 outcomes and evidence levels

| Stage | Result and boundary |
| --- | --- |
| Independent modern transport | PASS on an ephemeral loopback servlet using actual `McpGate`, mounted SDK transport and Shale's empty fixture catalog. Pinned TypeScript MCP SDK 2.4.0 used modern discovery and listing with a synthetic bearer. Pinned unmodified Hermes `v2026.9.24` also listed successfully in two separate processes. The restart reused fixture configuration and did not exercise OAuth credential storage or renewal. |
| Focused wire and authorization policies | PASS for the executed Java suite. It covers protected-resource and AS discovery, feature gates, scoped catalog behavior, actual modern wire, legacy rejection, token/PKCE/resource rules, pinned assertions, DCR request/response profile, consent transport and the remembered owner controller. These are component and local transport cases. |
| Employee browser flow | PASS for four added React tests with mocked service responses. Each of two employee actors goes directly from an approved CIMD or DCR response to a separate personal consent, without a tenant approval mutation. Existing tests cover pending ordinary employee, administrator approval, explicit denial, session teardown and callback behavior. They do not establish that SQL or the stock client produced those responses. |
| Tenant trust and separate employee grants on current schema | BLOCKED before SQL. Added current-contract scenarios for one admin followed by two employees on shared CIMD and retained DCR identities, independent attribution, scoped owner Disconnect, a different tenant and persisted service composition across logout and refresh. Maven compiles them. The existing suite stopped at its fixture assumption, with zero native successor tests executed. |
| Fresh DCR installations | The source assigns a new registration ID and application row to each successful registration. Independent fresh profiles with identical metadata are expected to trigger separate approvals if each performs DCR. The added native test verifies this at the SQL boundary when the fixture is available. Stock end-to-end confirmation was still open at that checkpoint. |
| Real browser, current SQL and tools | BLOCKED. Fresh stock CIMD, DCR, pre-registered public/confidential continuity, login with real synthetic accounts, resumed WEB authorization, employee revocation and attribution, real tool handoff, refresh/reuse, deactivation and restart without browser login or personal re-consent on the current contract require the disposable fixture. Existing predecessor and local policy evidence remains valid at its own scope. |

The fixture expects the approved schema-only SQL export with SHA-256
`4b64b50da531ebc6a2eb9dc26c6555ef555621df371fe9d8a5cf994fb6e8417f`.
It was absent from the checkout and attached file locations at execution.
The current C2 fixture refuses to start without the disposable opt-in. No shared remote database or
substitute schema was used. Docker could fetch SQL Server, but no SQL container was started without the approved export.

## Fixture recovery and operator handoff

**Historical operator handoff.** Phase 1 was blocked before the candidate was supplied. The recovery review used `codex/latest` at
`855e4691ac3b6cd2e0f472ede34c93a3db24fb58`, the merge of [PR #2009](https://github.com/gseshadow/Shale/pull/2009).
It checked both prior attachment locations, available workspace and scratch files by name, size and hash, and the available Git history for the two artifact names. Neither approved file was accessible. The Windows location below is a recorded operator path and has not been checked from this environment. No Azure or SQL connection or new acceptance run occurred. Previously recorded test results above retain their original scope.
Offline validation confirmed that the PowerShell block rejects a wrong-hash file and stops without a verified file, and that the existing preparer rejects a wrong source before writing derived SQL.

### Identify the approved bytes

| File | Identity and provenance |
| --- | --- |
| `authoritative-candidate.sql` | **Input consumed by the harness**, UTF-8, SHA-256 `4b64b50da531ebc6a2eb9dc26c6555ef555621df371fe9d8a5cf994fb6e8417f`. The operator runbook names `C:\ShalePrivateEvidence\authoritative-fixture-20261028\authoritative-candidate.sql`. PR A and PR B verified an unchanged owner reattachment. [Windows operator record](../sql/ai-integration/azure-acceptance/README.md#generate-expected-evidence-offline), [PR A verification](universal-mcp-pr-a-verification.md#environment-and-private-input), [PR B verification](universal-mcp-pr-b-verification.md). |
| `shale-schema-source.sql` | Original owner-supplied schema-only SSMS export, 728,862 bytes, UTF-16LE with BOM and CRLF, embedded script date October 13, 2026. SHA-256 `4ac397b0eef874b319d60be043fd0fa27c5ec30ac45e3b807a791ced37243eda`. The owner previously recovered it by reattaching the original file. [Original evidence](case-read-local-security-verification.md#evidence-schema-and-contract-decision), [recovered-input closeout](phase3b7-local-acceptance-closeout.md). |
| `authoritative-derived.sql` | Intermediate UTF-8 DDL projection, SHA-256 `40a665caefb3203a6c364d0caac3fadcc1a58d24a66a994f48e058b73ae6f243`. The [existing preparer](../../build/sql-confinement/prepare-authoritative-fixture.py) verifies the original before decoding, selects approved DDL and reproduces this projection. It adds the three reviewed Users/auditLog/Statuses RLS filters to produce the final candidate and verifies both output hashes before writing SQL files. [Derivation record](phase3b7-sql-confinement-implementation.md#candidate-and-provenance). |

A verified copy of either the final candidate or the original export resolves the dependency. The intermediate file, receipts, manifests and rendered Azure scripts are separate artifacts. The harness pins the final candidate and uses its existing [restricted schema importer](../../shale-data/src/test/java/com/shale/data/verification/CaseReadVerificationSafety.java). These records provide no authority to reconstruct a substitute schema from object counts or deploy anything.

### Next operator action

On the Windows workstation used for the earlier acceptance run, open PowerShell and paste the block below. It checks the recorded private folder and the current user's Downloads folder. If the original attachment was saved elsewhere, paste the full path of the recovered file when prompted. Paths containing spaces work as entered. The command reads file bytes for hashing only.

```powershell
$ErrorActionPreference = 'Stop'
$privateFolder = 'C:\ShalePrivateEvidence\authoritative-fixture-20261028'
$downloads = Join-Path ([Environment]::GetFolderPath('UserProfile')) 'Downloads'
$candidateHash = '4B64B50DA531EBC6A2EB9DC26C6555EF555621DF371FE9D8A5CF994FB6E8417F'
$sourceHash = '4AC397B0EEF874B319D60BE043FD0FA27C5EC30AC45E3B807A791CED37243EDA'
$files = foreach ($folder in @($privateFolder, $downloads)) {
    Join-Path $folder 'authoritative-candidate.sql'
    Join-Path $folder 'shale-schema-source.sql'
}

function Get-ApprovedShaleFixture([string[]] $Paths) {
    foreach ($path in $Paths) {
        if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { continue }
        $file = Get-Item -LiteralPath $path
        $hash = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash
        if ($hash -ceq $candidateHash) {
            return [pscustomobject]@{ Kind = 'APPROVED_CANDIDATE'; Path = $file.FullName; SHA256 = $hash }
        }
        if ($hash -ceq $sourceHash -and $file.Length -eq 728862) {
            return [pscustomobject]@{ Kind = 'APPROVED_ORIGINAL'; Path = $file.FullName; SHA256 = $hash }
        }
        Write-Host "Skipped unapproved bytes at $($file.FullName)"
    }
}

$verified = Get-ApprovedShaleFixture $files
if (-not $verified) {
    $other = (Read-Host 'Full path to an archived candidate or original export, or Enter if unavailable').Trim('"')
    if ($other) { $verified = Get-ApprovedShaleFixture @($other) }
}
if (-not $verified) { throw 'STOP: neither approved file was found.' }
$verified | Format-List
```

Attach the file at the printed `Path` to the private Codex session. Attach the file itself, preserving its bytes and line endings. Keep it out of GitHub and the PR. If the command returns `APPROVED_ORIGINAL`, Codex can reproduce the candidate offline using the checked-in preparer. If neither file is available, report that result and retain the blocked status.

### Fallback if neither original is recoverable

A new export requires separate identification and authorization of a retained **isolated, schema-only Shale baseline**, plus review as a new fixture. If the operator has an approved baseline, use SSMS Object Explorer on that isolated instance. Right-click the approved database, select **Tasks → Generate Scripts → Script entire database and all database objects**, then **Save scripts to a specific location → Save to file**. Use **Single script file**, choose Unicode text, and save as `C:\ShalePrivateEvidence\shale-schema-new-unreviewed.sql`. In **Advanced**, select **Types of data to script → Schema only** and **Script CREATE**. Include indexes, primary and unique keys, foreign keys, defaults, checks, collations and required schema-bound functions and policies. Set logins and object-level permissions to **False**. Verify the file includes the expected `sec` functions and security-policy definitions, and review it for row-data batches before supplying it. Keep the file private. [Microsoft SSMS Generate Scripts Wizard](https://learn.microsoft.com/en-us/ssms/scripting/generate-and-publish-scripts-wizard).

Record the approved source baseline, SSMS version, scripting options and file SHA-256. A different hash requires review of the complete DDL shape, ownership, RLS, dependencies and immutable catalog evidence, followed by a separately approved fixture and pin. Existing pins remain authoritative while that is pending. A current live or already-installed acceptance database export cannot supply provenance for the October baseline. The recovery step requires no access to live client records.

### Acceptance still open

After the exact artifact passes the source and import gates, use the existing `UNTIL_REVOKED_V1` fixture with a task-owned loopback SQL instance, verified TLS, synthetic tenants, nonce databases and scoped identities. Complete fresh CIMD and DCR with one administrator and two independent employees. Compare retained DCR and fresh registration, verify each person's consent and audit attribution, and obtain an actual authorized tool handoff. Verify saved-profile restart and automatic refresh, replay protection in the synthetic fixture, individual and tenant revocation, deactivation and cross-tenant denial. Confirm teardown of fixture-owned databases, logins and private state before recording a pass. Update the canonical guide and evidence record alongside the results. No new audit event is required for offline recovery; existing approval, authority, Case disclosure and revocation audit behavior remains the acceptance contract.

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
The resumed run above records execution of the targeted `AiUntilRevokedPublicLocalSqlServerTest` methods and the stock browser matrix with the exact export and disposable TLS setup. Preserve no raw logs, callback URLs, private profiles,
credentials or Case results in Git. The next bounded prompt in the canonical guide gates changes on
this remaining evidence.
