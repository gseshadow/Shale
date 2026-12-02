# Production MCP deployment preflight

The [Settings resume procedure](production-mcp-tenant-settings-rollout.md#resume-the-current-production-rollout) governs continuation from the verified, already-deployed PR #2018 server with application flags OFF. It verifies the live SQL global controls and uses the existing native, identity, rollback and activation gates. The following checks describe earlier production packages.

## Binding preparation update — 2026-11-09

Identity verification is operator-reported PASS for all three dedicated contained users. Accept that
completed prerequisite; do not repeat provisioning/identity verification or completed migrations.
See [immutable binding readiness](production-mcp-deployment-binding-readiness.md) for read-only
checks and the **unexecuted**, separately authorized initial-insert proposal. Approved production
OAuth origin and actual Java/SQL mapping require operator evidence; no URL or UTC value is inferred.
Historical pending-identity statements below are superseded only for that reported gate. Full live
attestation and retained deployment/activation gates remain open. Preparation authorizes no execution.

## Current decision — 2026-11-06

The [updated readiness assessment](production-mcp-integration-readiness.md) reconciles baseline
`600723b92fe34731e1d6d25e598fc9e3cbfc2770` with the operator's November 6 production confirmations.
**Stage B installed; fence/effective-read postchecks PASS. Phase 1R installed; POSTCHECK PASS.**
Desktop/API login, remembered login, Cases, user directory, statuses and authorized-update smoke PASS.
Existing function provenance, inventory hash, pool-reuse and authoritative local Case/RLS acceptance
remain accepted. Do not repeat these investigations or rerun installed migrations.

**Production MCP readiness/activation and pilot remain NO-GO.** V2 has accepted local evidence and
repeated disposable Azure setup/install success, but production V2 installation is not confirmed.
Native restricted catalog/read-only and disposable mutation/fault acceptance remain OPEN. The Azure
diagnosis remains stopped; no permission/timeout repair is justified. All controls stay OFF.

The single next bounded step is offline preparation/review of a V2-only production SQL change packet:
accepted installed-change records -> V2 read-only prerequisite -> separately authorized V2 installer
-> cumulative verification -> capabilities OFF -> STOP. No execution is authorized here.
Phase 1R and Stage B are completed prerequisites, not steps in that future packet.
Restricted identities/secrets/binding, complete live attestation, exact artifact/configuration/rollback
evidence, native/live acceptance and operational/legal/SDK/security/tenant approvals remain governed
gates. An ordinary all-OFF JAR remains independent of AI SQL/native acceptance under its own release gates.

The November 4 decisions below are historical wherever they call Stage B/Phase 1R pending, deferred
or unknown, or propose Phase 1R installation. Their diagnostic evidence and other unclosed gates
retain their scope. Follow the November 6 assessment instead of replaying those older sequences.


**Ordinary release compatibility review — 2026-11-04:** see the
[dependency evidence table and exact dormant release gate](dormant-server-release-compatibility.md).
The reviewed head is `1f12091aef3275721c1e35d6ba00a2ecb80c5173` (#1929 merged).
Deployment remains BLOCKED on ordinary compatibility/configuration/artifact evidence; no SQL change
is established as necessary. Stage B, Phase1R and Phase3B.8 remain deferred. No execution is authorized.

## Current decision — 2026-11-04

The [final evidence, SQL disposition and decision table](testing/native-azure-diagnostic-closeout.md)
record the operator's decision to stop Azure-specific catalog diagnosis. Repeated full disposable Azure
setup/V2 installation passed; native restricted catalog/read-only acceptance remains OPEN at
`VERIFIER_COMPONENT_READ; component=0:before_first_component; phase=BATCH_EXECUTE`.
No permission defect was established; no grant or timeout change is justified. Launcher and tiny-probe
Windows validation passed, but the tiny probe did NOT run in Azure. No production change/deployment
or AI/MCP/OAuth activation occurred. #1929 merged into codex/latest on 2026-11-04; native acceptance remains OPEN. Do not execute/refresh the old
fixture packet or resume diagnosis as this preflight's next step.

**Minimum path: conditional GO for a dormant JAR; AI readiness/serving and pilot remain NO-GO.**
A passing native catalog verifier is not required to upload/start a compatible JAR with **all** AI
controls OFF, including `shale.ai.mcp.case-data-composition-enabled=false`. Existing conditional
composition and `McpProductionOffBootTest` establish that OFF Boot creates no AI pool/attestation;
readiness is `disabled`. This narrows earlier umbrella deployment-blocked statements for the dormant
release only. No SQL-bound/readiness/activation gate is waived and no architectural contract changes.

The minimum remaining release gate is reviewed exact source/build/artifact SHA-256, retained rollback
JAR, ordinary auth/session SQL and installed-caller compatibility from existing change records,
effective all-OFF App Service settings, normal release authorization and post-upload ordinary health/
login/session/remembered-restore/no-disclosure smoke. A missing ordinary dependency is a STOP for
that specific release; the seven installed AI migrations alone do not prove all JAR dependencies.
No new AI SQL is required merely for this OFF release. Do not replay completed evidence or retirement.

For separately chosen SQL preparation, the exact existing chain remains:
`docs/sql/phase1r/preflight.sql` -> `docs/sql/phase1r/apply.sql` ->
`docs/sql/phase1r/postcheck.sql` -> `docs/sql/ai-integration/phase3b8-confinement-prerequisite.sql` ->
`docs/sql/ai-integration/phase3b8-confinement.sql` -> `docs/sql/ai-integration/verify.sql`.
Phase1R plus V2 are the two unapplied change candidates in the recorded production baseline;
Phase3B.8 is the sole new AI confinement installer, not the sole SQL change in that chain.
Phase1R requires reviewed destination inputs and compatible ordinary callers; OFF flags do not
neutralize its FILTERs. If caller rollout is still missing, release compatible dormant callers first.
Do not turn unknown auth Stage A/B status into blanket migration/replay instructions.

The seven already installed AI installers listed in Stage 1 MUST NOT be rerun. No additional migration
was introduced by the diagnostics. If SQL-first is separately approved after those prerequisites:
existing chain above -> verify SQL capabilities OFF -> compatible JAR with all controls OFF -> ordinary/
OFF smoke -> stop. SQL preparation is not native acceptance or authorization for readiness/pilot.
The smaller recommended release defers both Phase1R/V2 SQL and AI activation until their separate gates.

Stages 0–7 below retain the detailed future SQL-bound/readiness/activation sequence and original
operator evidence, not a requirement to perform all of them before a dormant JAR upload. All controls
in the configuration table below, **including readiness**, remain false for the dormant release.
AI identities, independent secrets, immutable binding, complete live attestation, native read-only and
disposable mutation/fault acceptance, ingress/OAuth/operational/legal/SDK/security/tenant-owner approvals
remain required for the later AI rollout. Native acceptance is not claimed or waived by shipping OFF.


The archived native Azure investigation has a separate
[disposable owner packet](testing/native-azure-readonly-operator-runbook.md) and
[pending acceptance record](testing/native-azure-readonly-acceptance.md). The native JUnit selector
explicitly refuses production targets and was scoped only to a fresh disposable fixture.
It is not selected by this closeout. Future deployed production attestation remains separately governed. No production step below
is authorized by preparation of this packet.

This is a future governed sequence, not execution authorization. The production composition's
[prior SQL Server local acceptance passed](testing/production-mcp-case-composition.md), including the
inherited-verifier-authority fix. The [Azure SQL Database successor](testing/azure-sql-case-attestation.md)
has a separate [current acceptance record](testing/azure-sql-case-attestation.md). The operator-reported
production Azure SQL Stage 0 platform gate is **PASS**; identity/catalog attestation remains **OPEN**.
No deployment, production SQL, principal
provisioning or activation is authorized by either local result.

## Configuration and safe deployment state

All controls default false. Existing JDBC configuration and certificate validation remain required.

| Setting/control | Category | Safe readiness-only state |
| --- | --- | --- |
| `shale.ai.mcp.case-data-composition-enabled` | SQL composition/readiness | Explicitly true only after separate readiness authorization |
| `shale.ai.oauth.identity` | Identity | PRODUCTION, profile azure/prod, no test/dev/local profile |
| `shale.ai.oauth.public-origin` | Identity | Canonical HTTPS origin; issuer appends /oauth/mcp, resource appends /mcp |
| `shale.ai.data.jdbc-url`, `.username`, `.password` | Readiness configuration | Restricted AI SQL identity; password is a secret |
| `shale.ai.data.database` | Readiness configuration | Exact expected database |
| `shale.ai.data.contract-version` | Attestation version | Explicit V2; no automatic fallback |
| `shale.ai.data.verifier.jdbc-url`, `.username`, `.password` | Readiness configuration | Separate catalog verifier; password is a secret |
| `shale.ai.oauth.bootstrap.jdbc-url`, `.username`, `.password` | Readiness/activation configuration | Separate bootstrap identity; password is a secret |
| `shale.ai.oauth.composition-enabled` | OAuth composition | false |
| `shale.ai.oauth.authorization-enabled` | OAuth authorization | false |
| `shale.ai.oauth.exchange-enabled` | OAuth issuance/revocation | false |
| `shale.ai.enabled` | Application capability | false |
| `shale.ai.mcp.enabled` | Transport activation | false |
| `shale.ai.mcp.search-cases-enabled` | Search activation | false |
| `shale.ai.mcp.get-case-overview-enabled` | Overview activation | false |
| `shale.ai.mcp.allowed-origins` | Transport Origin policy | Explicit exact reviewed HTTPS list before activation; no wildcard |
| `AiProductCapability.Enabled` | Database capability | 0 |
| `TenantAiIntegrationPolicy.Enabled` | Tenant capability | Missing/disabled |
| Registration/grant/session/credentials | Integration authority | No real authority provisioned by this sequence |

AI pool aliases are `SHALE_AI_DATA_JDBC_URL`, `SHALE_AI_DATA_USERNAME`, `SHALE_AI_DATA_PASSWORD`.
Use exact Spring properties or verified bindings for other settings. Store passwords only through
approved secret mechanisms; no values in command history, logs or evidence. Preserve existing ordinary
auth/runtime secrets, token signing secret, session cutover boundary and browser CORS consumers.
Readiness uses read-only SQL catalog/reference/identity queries, not Case data or OAuth issuance.

## Stage 0 Read only inventory

The [Azure attestation contract](architecture/azure-sql-case-attestation.md) replaces the invalid
SQL Server/MI-only platform assumption. **PRODUCTION AZURE SQL PLATFORM STAGE 0: PASS**,
based on the existing authorized operator's manually reported production result below.
Unknown/unsupported engines always STOP. This platform gate does not close identity/catalog attestation.

The operator reported executing this exact read-only command against the actual production database:

```text
sqlcmd -S tcp:shale.database.windows.net,1433 -d Shale -U brian -N -b -l 5 -t 15 -i docs/sql/ai-integration/stage0-platform-verify.sql
```

Reported output: `EngineEdition=5`, `Platform=AZURE_SQL_DATABASE`;
`ExternalDataSourceFindingCount=0`, `ExternalTableFindingCount=0`,
`ScopedCredentialFindingCount=0`, `SynonymFindingCount=0`,
`CrossDatabaseDependencyFindingCount=0`, `OwnershipRouteFindingCount=0`,
`PublicAuthorityFindingCount=0`;
`PlatformStatus=PLATFORM_COMPATIBLE_PENDING_IDENTITY_AND_CATALOG_ATTESTATION`.
This is operator-reported live production evidence, not a command rerun by this task.
No migration, principal provisioning, Azure change, JAR deployment or capability activation occurred.
**Production identity/catalog attestation: OPEN. Production deployment: NOT AUTHORIZED.
Pilot: NOT AUTHORIZED.**

Run the bounded read-only platform dispatcher using an already authorized operator connection:

```bash
sqlcmd -S "$SQL_SERVER" -d "$SQL_DATABASE" -U "$SQL_INVENTORY_USER" -N -b -l 5 -t 15 -i docs/sql/ai-integration/stage0-platform-verify.sql
```

Supply the password through the approved secure prompt/secret mechanism, never a command argument.
Certificate validation stays enabled (no `-C`). This parameterized command remains the future
operator recheck instruction; this task has made no production connection.

| Positive engine detection | Required verifier |
| --- | --- |
| EngineEdition 5 | `azure-sql-stage0-verify.sql`, dispatched automatically; no server permission/principal/endpoint/login-token query |
| EngineEdition 8 | Managed Instance server catalog verifier branch |
| EngineEdition 2, 3, 4 | Supported SQL Server server catalog verifier branch |
| NULL / any other edition | STOP |

The Azure script requires existing CONTROL DATABASE operator visibility **only for this read-only
inventory**, including scoped credentials. Never grant it to the application/verifier. It returns
one bounded count/status row; zero external sources/tables/scoped credentials/synonyms/cross-database
dependencies/unsafe ownership routes/unexpected public grants is required. Missing visibility stops.
Names, credential identities/locations, PHI and secrets are never output. A platform-compatible
result is not migration, identity, catalog, readiness or disclosure acceptance. The existing general
inventory below and all later independently authorized stages remain required.


**READ ONLY — SAFE PREFLIGHT.** Establish actual engine/edition, database/login/user, NULL application
context, migration/source/catalog receipts, roles and effective permissions; inventory Cases, Users,
auditLog and Statuses predicates, owners/triggers/constraints and enabled capability/tenant counts.
No credential/hash/PHI rows may be exported. Missing visibility means UNKNOWN, never an empty pass. Include inherited
`public` grants when reviewing the catalog verifier: exact role membership and its own direct grants
do not exclude public Case/application authority. Production attestation rejects unexpected public
application grants and grant options. Inventory existing grants read-only; do not inject the local
adversarial fault or automatically revoke permissions in production.
Verify existing Stage A/B, remembered/session security and legacy retirement before proposing changes.
Preserve the October 20 operator-reported retirement; do not replay it. Stage A's historical preflight
predates the three FILTERs and refuses their presence; reconcile uncertain state instead of weakening it.

## Stage 1 SQL migration

**DO NOT RUN — FUTURE SQL CHANGE.** The operator reports the following seven migrations already
installed: phase3b1.sql, phase3b2b.sql, phase3b2c1.sql, phase3b2c2.sql, revocation.sql,
phase3b2d.sql and phase3b3.sql. **Do not rerun any of them.** Phase1R is now installed with POSTCHECK PASS (November 6 operator report); production V2 confinement remains unconfirmed/uninstalled in the last established baseline.
Historical phase3b7-confinement.sql correctly refused the production representation before installation;
it must not be retried as a repair. Physical column-ID gaps and reviewed SQL storage representation
prevent its exact fingerprint even after Phase1R. Never rebuild tables, renumber IDs or rewrite modules
to satisfy V1. Preserve its historical receipts, expected hash and failure evidence.

The [V2 contract](architecture/phase3b8-confinement-v2.md) has completed its recorded local acceptance;
no repeat local campaign is requested here. The separately governed SQL-bound future sequence is:

1. Retain the seven installed migrations and accepted production Phase1R POSTCHECK/receipt and review inputs. Do not rerun any installer or Phase1R PREFLIGHT/APPLY.
2. Read-only phase3b8-confinement-prerequisite.sql; stop on any finding/error.
3. Separately authorized phase3b8-confinement.sql in a fresh dbo/autocommit/NULL-context session; stop on failure.
4. Cumulative verify.sql. V2 receipts select only V2; a failure cannot fall back to V1. Confirm SQL global/tenant capabilities OFF; stop at the SQL preparation boundary.
5. Later, separately govern dedicated contained AI runtime/verifier and bootstrap identities, independent secrets, immutable binding, explicit V2 configuration, and complete live attestation.
6. Retain native Azure catalog/read-only and disposable mutation/fault gates; the stopped diagnostic campaign is not resumed by SQL preparation.
7. Build/package/deploy the reviewed server JAR only under separate release authorization and exact artifact/rollback/effective-OFF gates.
8. Separately authorize readiness-only composition only after its retained gates; require fresh live attestation and no-disclosure smoke with every disclosure/OAuth/tenant capability OFF.
9. Obtain all retained live/operational/legal/SDK/security/operator/tenant-owner approvals and separate monitored-pilot authorization before activation.

All SQLCMD invocations in the eventual operator packet require validated TLS, `-N -b -V 16`,
interactive password, no `-C`/`-P`, and immediate exit-code checks. No script may continue after
failed Phase1R, receipt, prerequisite, installer, source/catalog or cumulative verification.
V2 writes Shale.AiCaseDataV2 and Shale.AiCaseDataV2.Source; V1 receipts are never interpreted as V2.
The six existing RPC procedure names and case-read-v1 data/audit contract remain unchanged.

## Stage 2 Restricted identities and immutable binding

**DO NOT RUN — FUTURE SQL CHANGE.** After SQL verification, separately provision SQL-authenticated AI
and catalog identities. On EngineEdition 5 use dedicated database-contained users (type S,
authentication_type 2), independent secrets and explicit target database; no server login/master
user or server role. Login-mapped and external/group AI/verifier identities fail closed. AI membership is own SQL user/public/AiCaseDataRuntime only, with the six exact
role EXECUTEs and no direct data/PHI/legacy EXECUTE/impersonation/DDL/grant authority. Catalog membership
is own SQL user/public/AiCaseDataCatalogVerifier, with the existing definition/dependency/four reference
table permissions. SQL Server/MI additionally need separately governed server VIEW ANY
DEFINITION/VIEW ANY DATABASE. Azure SQL Database uses the reviewed contained-principal and
database-scoped contract; no server metadata grant or broader role compensates for missing catalogs.
Confirm independent secret consumers and the Stage 0 scoped-credential inventory. After provisioning,
run the explicit live read-only Azure attestation gate documented in the acceptance record. A local
SQL Server run cannot close it.
Keep governed contained AI, contained verifier and bootstrap identities, independent secrets,
exact live database token/SID proof, complete live attestation, secret-consumer separation,
immutable deployment binding and an authorized disposable Azure SQL mutation/fault fixture as
separate gates. No disposable Azure fixture is configured/authorized for this task; its mutation
tests remain an AI readiness/activation gate; the current dormant all-OFF release disposition above
is separate. Never use production for fault injection.
Provision exactly one AiCaseDataDeployment row with Id 1, case-read-v1, canonical issuer/resource and
the actual existing JVM/SQL time-zone mapping. It is immutable; do not guess UTC or update a binding.
Verify the real AI login's tokens, column permissions, six EXECUTEs, 42 denials, no ownership, cross-DB
or escalation route, and distinct AI/verifier/bootstrap versus ordinary auth/runtime SIDs.

## Stage 3 Configuration

**DO NOT RUN — FUTURE AZURE CHANGE.** Provision dedicated configuration/secrets while every switch,
including readiness, remains false. Do not change DNS/proxy/certificates or ordinary configuration.
AI URLs cannot override TLS/authentication/MARS/timeouts. Do not use test profile or TEST identity.

## Stage 4 Build and deploy

**DO NOT RUN — FUTURE DEPLOYMENT.** After local acceptance, build the reviewed successor source using
JDK 21 and `mvn -B -pl shale-server -am clean package`, capture SHA-256, retain the previous executable,
and deploy only the executable JAR (never .jar.original) through the approved App Service process.
The inspected parent/server version is 1.0.138; record the exact candidate source and artifact identity.
Keep every disclosure/OAuth/tenant control OFF. Repository version/health alone does not prove production parity.

## Stage 5 Readiness only

**DO NOT RUN — FUTURE AZURE CHANGE.** Separately authorize only
`shale.ai.mcp.case-data-composition-enabled=true`, with the production identity and dedicated settings.
Restart/drain through the approved lifecycle and observe the bounded `AI_CASE_SQL_READINESS ready`
startup marker. Missing configuration or failed initial attestation blocks construction/startup.
**READ ONLY — SAFE PREFLIGHT.** Verify ordinary health/auth/session compatibility, effective OFF settings,
SQL receipts/permissions, deployment binding and real public TLS/proxy/Origin/logging policy. The marker
is a startup observation. Internal `McpCaseReadiness.state()` reads the bounded in-memory proof. This
readiness-only mode has no background monitor. An active MCP transport with Case composition verifies
on startup and by scheduled refresh. Protected requests continue to establish live SQL authority.

## Stage 6 No disclosure smoke

**READ ONLY — SAFE PREFLIGHT.** With readiness ready and OAuth/MCP/handlers/capabilities OFF, verify
no token issuance, no usable MCP route and no handlers. Confirm ordinary health behavior. Do not issue
a credential, enable transport or register a real integration merely to manufacture a smoke test.

## Stage 7 Pilot

**DO NOT RUN — FUTURE AZURE CHANGE.** Obtain the separately recorded legal retention, SDK prerelease,
security/operator/tenant-owner approvals and explicit pilot authorization. Verify monitored capacity,
failover/restart, installed caller/native parity and actual ingress. This candidate supplies no live
activation commands. OAuth composition/authorization/exchange, application capability, transport, each
handler, SQL global capability, tenant and integration/grant authority remain independent controls.

## Monitoring and containment

For the Settings successor on PR #2018, use the [resume commands](production-mcp-tenant-settings-rollout.md#resume-the-current-production-rollout). The previous Azure acceptance application remains stopped. Initial live acceptance is limited to Hermes and ChatGPT using the approved synthetic tenant.

Follow the [production SQL saturation acceptance and recovery procedure](architecture/ai-integration-and-mcp.md#rollout-monitoring-and-recovery). Readiness-only attestation is a one-shot startup check and its state ages out. For ordinary-service containment and rollback, stop every replica with an active monitor and restart with Case composition and serving controls OFF. Preserve the existing public SQL connectivity required by deployed desktop clients.

Before pilot establish safe OAuth/MCP authentication/authority denial rates, quota/throttling, audit
failure, SQL attestation and ai-case-data-pool readiness, final-handoff denial, unexpected activation,
5xx/timeouts and ordinary regressions. Do not log proofs, bearer/assertion/code parameters, PHI, SQL
binds or request/response bodies. Monitoring/dashboard availability is not established by source alone.

Containment is capability/transport/handlers OFF -> governed integration/grant/session/credential
revocation -> drain AI pools/disable dedicated connection if necessary -> verify no new disclosures.
Retain all audits, invocation/quota history, revocations and receipts. Never restore broad-runtime
fallback, erase history or automatically uninstall SQL.
