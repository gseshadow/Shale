# Production MCP resource authentication

## December 7, 2026 incident

The rollout ledger pins the deployed 1.1.139 server to PR #2018, commit `7c13b63f3b3ec24c3946e5491632fb593ade5a52` and JAR SHA-256 `17B82058D340128ED01D6502862E31924F545D55F1793049DD301BA22C76E944`. Its merge at 21:28:20 UTC precedes the reported build at 21:29:49.391 UTC. The version first appeared in `69ceb2a9` and does not itself identify the artifact. Git comparison against the investigation base `dddfa91c5f1511e5676128eb03da74b90ab97836` showed no differences in server or data source trees, the installed SQL scripts or the generated persistent runtime. This matches the two authentication timing records to the deployed source path using the ledger. The investigation did not read the live JAR. Confirm its hash and embedded build time against the retained release artifact before an operator changes the startup pointer. [Deployment ledger](production-mcp-tenant-settings-rollout.md#resume-the-current-production-rollout)

Hermes completed registration, tenant approval, consent and token exchange. At 16:30:30 UTC the token exchange returned HTTP 200 in 3,681 ms. The following POST returned 401 in 8,519 ms (operation `5aac8a880e22735abdfe8426d830554a`). The deployed path explains the ordered 2,693 ms legacy SQL rejection (`59101` during execute) and 5,741 ms external timeout (5,127 ms in execute). Those paths account for 8,434 ms of the request. The legacy store cannot authenticate a remembered external credential. The exact statement or wait responsible for the external execute timeout remains unconfirmed. The preceding and following completed verification passes (16:24:46 and 16:31:24 UTC) imply the next fixed-delay pass became eligible at about 16:29:46 UTC on the same worker. That supports investigating overlap. Confirm replica identity and verify wait data before attributing the timeout to the verifier.

## Request path and budgets

1. `McpBodyFilter` admits the upload and starts one ten-second monotonic deadline. `McpGate` reuses it on dispatch, applies header, method, Origin and credential-source rules, parses exactly one opaque bearer, and passes the deadline through authentication and SDK dispatch. With no upload admission object, the gate starts the same ten-second budget itself. The token endpoint has a separate request budget. Both attempt orderings consume the original resource deadline.
2. On the deployed build, `McpTransportConfiguration` first calls `McpAiCaseData`. After checking installation freshness it uses the restricted Case pool and `AiCaseDataAccess` to call `dbo.AiDataAuthenticateV1`. Its private owner locator reads `AiOAuthCredential` and legacy authorization lineage. Any Java `SecurityException` triggered external fallback on the same deadline, including the generic exception produced for an execute timeout. The gate returned 401 with a discovery challenge whenever that exception reached it while the monotonic deadline still had time.
3. `AiCimdCaseData` checks installation freshness and selects the configured external namespace. For `UNTIL_REVOKED_V1` the Case runtime identity calls `dbo.AiPersistentRememberedDataAuthenticateV1`, which calls `AiPersistentRememberedDataLoadAuthorityV1` and the confined `AiPersistentRememberedDataLocateAccessOwnerV1`. The locator uses `AiRememberedAccessV1`, the remembered leaf/root and original external family lineage, exact issuer/resource/client bindings, and ACCESS kind. The loader establishes tenant/user session context, takes the application and authority locks, and validates the live controls, identity, exact current application/approval tuple, key where applicable, credential, grant, sessions, expiry and effective scopes. SQL records an invocation, commits, returns bounded authority and restores context. `AiCaseDataAccess` hashes the opaque bearer, binds the proof without logging it, validates the invocation and correlation IDs and configured issuer/resource, drains results, and closes the lease before accepting exactly one context. The gate scopes that proof to the request. Case tools retain its namespace and revalidate authority through SQL for the read and final handoff, with the existing tenant RLS, quota and audit rules. [Legacy SQL](sql/ai-integration/phase3b7-confinement.sql) · [Persistent runtime SQL](../build/sql-confinement/until-revoked-v1-runtime.sql)
4. Java computes the SQL deadline as UTC now plus the smaller of ten seconds and the remaining monotonic admission budget before connection acquisition. SQL clamps the invocation deadline to that bound, live authority expiry and SQL UTC now plus ten seconds. `McpJdbcDeadline` bounds the Hikari borrow by the remaining time and applies a remaining-time JDBC network timeout, rounded down to milliseconds with a one-millisecond floor and ten-second cap. Nonpooled external auth uses the dedicated source with a fixed two-second login timeout; the wrapper checks the deadline again after connecting. Statement query timeout is set during setup to `max(1, min(5, floor(remainingMillis / 1000)))` seconds. Each subsequent JDBC call rechecks the remaining budget and sets its network timeout, including at execute and during result draining. With about 6.7 seconds left after the first attempt and the second connection/setup, the second call can still receive the full five-second JDBC query timeout. These are operation and socket limits. Cancellation acknowledgement and cleanup can add wall time.
5. The pinned Microsoft JDBC driver (12.6.1.jre11) requests server cancellation on query timeout. Shale does not supply an additional cancel-ack timeout (the driver's default property is `-1`); the lease still has a bounded network read timeout. Shale checks interruption/deadline before JDBC operations and checks the request deadline before dispatch and response. The upload timer acts before dispatch. There is no independent HTTP timer that interrupts an executing authentication statement. On an uncertain or failed RPC, statement cleanup runs, then Shale aborts the physical lease or evicts the pooled connection and closes it. An aborted lease skips network-timeout restoration on close. An execute timeout is evidence of cancellation or deadline handling, not evidence that SQL never ran or that an invocation did not commit.

## Contention and recovery

Both live loaders resolve the digest owner **before** acquiring transaction-owned application locks. A matching credential flows through shared `AiCapabilityV1` and exclusive `AiTenantV1:<tenant>`, each with a separate 3,000 ms wait. A miss can wait on lookup or database resources without reaching either application lock. A negative application lock result collapses to the same `59101` as other denials. Both public auth procedures set `LOCK_TIMEOUT 3000` for SQL lock waits. One request can encounter multiple waits. Same-tenant OAuth issuance/refresh, reads/handoffs, revocation or administration can serialize on the tenant lock; global capability writes can block the shared capability lock. Authority rows, registry publication, invocation or quota key ranges, database scheduling and JDBC/SQL network response are additional wait points. A committed 200 token exchange does not imply that its own transaction held locks into the subsequent POST.

Periodic catalog SQL checks installation identity, grants, receipts, RLS and module definitions. It does not call either auth procedure or acquire either auth application lock. The predecessor borrows from its Case pool and briefly probes ordinary auth/runtime pools and the OAuth bootstrap identity. External identity probes use separate nonpooled connections to the same database; verifier SQL runs on dedicated catalog identities. The jobs can compete for SQL CPU/DTUs, sessions, metadata and receipt locks and, for the predecessor, shared pool slots. Metadata locks can interact with concurrent DDL. The earlier S0 measurements establish a capacity concern, not a causal finding for this execution. To distinguish blocking from CPU, compare operation timestamps, replica and verifier elapsed times with approved read-only Azure Monitor and Query Store aggregate waits, duration, CPU, executions and aborted executions. If available, use sanitized blocking/deadlock metadata and SQL error numbers. Do not collect SQL parameter payloads, row data, raw tokens, digests, connection secrets or case content. [Prior S0 investigation](architecture/ai-integration-and-mcp.md#production-sql-saturation-and-mcp-verification-lifecycle--december-2-2026)

The correction prefers the configured persistent procedure first. All issued access tokens have the same opaque format, so token shape, client headers or an in-memory token cache provide no trusted routing key for existing credentials. A SQL `59101` during procedure execution or result draining may trigger one independent check in the other configured credential store within the original deadline, provided no authority row was accepted and lease cleanup succeeded. Existing legacy credentials retain their authoritative path. Only the selected successful SQL proof can reach a tool. Proof-validation failures, timeouts and dependency failures do not fall through to another store. A credential denial returns 401 as before. Readiness or infrastructure failure returns 503 and JDBC timeout or SQL lock timeout `1222` returns 504, without a new OAuth challenge. `59101` is generic, so logs describe it as a SQL rejection. Neither the HTTP status nor fallback infers exactly where that procedure refused the request.

The old monitor called `close()` on the first refresh failure, permanently withdrew both Case boundaries and shut down its scheduler. The former readiness state also latched closed after expiry. The corrected combined worker shares one readiness state. A failed pass immediately withdraws it. The single five-minute fixed-delay task continues to perform complete checks on the next scheduled pass. A pass reruns predecessor verification and both applicable external authorization batches, along with the full current identity and reviewer checks. It publishes once, after the entire pass finishes within its original installation deadline. A withdrawal or expiry invalidates the generation of earlier admitted proofs. Requests recheck that generation after authentication, before SDK dispatch and before sending the buffered response. Repair alone, an in-progress check, a request or an expired proof cannot restore serving. Startup continues to require successful verification before serving. Shutdown and JVM errors close readiness permanently. Retries use the existing ten-minute installation deadline, 180-second installation query/network ceilings and short identity-probe budgets.

Operational events report trusted namespace (`LEGACY_V1` or the external contract), attempt-start remaining budget, typed SQL execution stage and numeric code, and final gate rejection reason and remaining time. Monitor events record scope, failed verification metadata, withdrawal and a successful recovery. Use the existing HTTP operation correlation to group the independently generated SQL correlation IDs. The events carry no exception text or authority values. Existing installed SQL owns persistence, revocation, scope and committed disclosure audit. No new tenant or administrative mutation is introduced by application readiness transitions, which are operational state.

## Deployment and acceptance

1. In a disposable certificate-validated SQL fixture, run the [production-profile and installed-schema tests](architecture/ai-integration-and-mcp.md#authoritative-local-acceptance-for-pr-2018). Check token exchange followed immediately by discovery/tool listing on the production profile. With the persistent contract, confirm the first and only attempt for a valid remembered credential is `UNTIL_REVOKED_V1`; for a valid predecessor credential, confirm one independent legacy proof after external SQL rejection. Confirm expiry, refresh-token rejection, wrong binding, revocation, disabled controls, scope intersection, cross-tenant denies and both tools' audit and PHI audit coverage. Induce the scripted timeout and an isolated verifier failure, confirm 504 or 503 without a bearer challenge, then restore the dependency. Require 503 until the complete next pass succeeds and fresh live authentication after recovery. Exercise this on disposable infrastructure only.
2. Build the reviewed clean server commit using JDK 21. Record the Git SHA, JAR SHA-256 and embedded version/time. Obtain separate deployment authorization. Capture the existing startup pointer and immutable JAR, approved settings and recovery snapshot. Use the guarded server-JAR procedure to change only the artifact path. Preserve the current SQL controls, grants, receipts, identities, firewall, website and desktop. Abort if artifact or live configuration diverges from the approved baseline. [Guarded production rollout](production-mcp-tenant-settings-rollout.md)
3. Confirm the candidate hash and fresh readiness on every serving replica. Check ordinary server/database health, authenticated web and desktop operations, then use the approved synthetic Hermes profile for private DCR, approval, consent, exchange, immediate discovery and tool listing, both enabled Case calls, audit linkage, restart/refresh and scoped disconnect. Include calls during at least two verification passes and compare with the baseline. Expect no predecessor attempt for a valid remembered bearer, a successful full pass, no 401 following a successful exchange, and ordinary traffic within its established latency/error budgets. If persistent-first still times out, correlate the execution stage with SQL waits and capacity before wider use.
4. Stop acceptance on authorization/audit drift, sustained SQL saturation, unexpected repeated timeouts or failed verification without recovery. Use the approved App Service containment and recorded JAR rollback procedure. Verify the restored hash and startup, the approved MCP state and ordinary Shale health. Record only sanitized timestamps, build IDs, numeric status, durations and rejection metadata.

## PR #2023 pre-merge acceptance

The PR #2018 record confirms teardown of the disposable databases and logins. This workspace had no retained SQL container, volume, matching candidate or original export. The hashes and operator paths below identify the needed private input. The native suite remains blocked until an approved copy is recovered. Keep the PR in draft. [PR #2018 acceptance record](https://github.com/gseshadow/Shale/pull/2018) · [Fixture provenance](testing/mcp-phase1-acceptance.md#identify-the-approved-bytes)

### Recreate the PR #2018 fixture

Use an operator-owned Linux or WSL Docker host with an available loopback port, Docker, Bash, OpenSSL, Python 3, JDK 21 and Maven. Use a clean checkout of the current draft commit. On MedicalLNC, check `C:\ShalePrivateEvidence\authoritative-fixture-20261028\authoritative-candidate.sql` and the private copy of the original attachment. Transfer the approved schema-only file to the disposable host through the approved private channel. Keep it outside Git and test reports.

Run the commands in order in one private Bash session with tracing disabled. The guards stop on a missing or wrong-hash file. The recorded V2 Docker image is pinned, and the test database and credentials are task-owned.

```bash
set -euo pipefail
set +x
umask 077
fixture_dir=$(mktemp -d "${TMPDIR:-/tmp}/shale-pr2023.XXXXXXXX")
export SHALE_CASE_VERIFY_SCHEMA_SHA256=4b64b50da531ebc6a2eb9dc26c6555ef555621df371fe9d8a5cf994fb6e8417f
read -r -p 'Path to approved candidate or original schema-only export: ' fixture_input
fixture_input=$(realpath -- "$fixture_input")
case "$(sha256sum < "$fixture_input" | cut -d ' ' -f1)" in
  "$SHALE_CASE_VERIFY_SCHEMA_SHA256")
    cp -- "$fixture_input" "$fixture_dir/authoritative-candidate.sql" ;;
  4ac397b0eef874b319d60be043fd0fa27c5ec30ac45e3b807a791ced37243eda)
    python3 build/sql-confinement/prepare-authoritative-fixture.py "$fixture_input" "$fixture_dir" ;;
  *) printf '%s\n' 'Approved fixture hash required' >&2; exit 1 ;;
esac
export SHALE_CASE_VERIFY_SCHEMA="$fixture_dir/authoritative-candidate.sql"
printf '%s  %s\n' "$SHALE_CASE_VERIFY_SCHEMA_SHA256" "$SHALE_CASE_VERIFY_SCHEMA" | sha256sum --check --status
python3 build/sql-confinement/checkout_bytes.py

openssl req -x509 -nodes -newkey rsa:2048 -days 2 \
  -subj '/CN=*.database.windows.net' \
  -addext 'subjectAltName=DNS:localhost,DNS:*.database.windows.net,IP:127.0.0.1' \
  -addext 'extendedKeyUsage=serverAuth' \
  -keyout "$fixture_dir/sql.key" -out "$fixture_dir/sql.crt"
cat > "$fixture_dir/mssql.conf" <<'CONF'
[network]
tlscert = /var/opt/mssql/sql.crt
tlskey = /var/opt/mssql/sql.key
tlsprotocols = 1.2
forceencryption = 1
CONF
# SQL Linux runs as UID 10001. These bind mounts are read-only and the parent directory is private.
chmod 0644 "$fixture_dir"/{mssql.conf,sql.crt,sql.key}
export SHALE_AI_SQL_TRUSTSTORE="$fixture_dir/sql-trust.p12"
keytool -importcert -noprompt -alias shale-pr2023-loopback -file "$fixture_dir/sql.crt" \
  -storetype PKCS12 -keystore "$SHALE_AI_SQL_TRUSTSTORE" -storepass changeit

export SHALE_AI_SQL_PASSWORD="Aa9!$(openssl rand -hex 24)"
export SHALE_AI_SQL_PORT=15433 SHALE_AI_SQL_OPT_IN=LOCAL_DISPOSABLE_AI
export MSSQL_SA_PASSWORD="$SHALE_AI_SQL_PASSWORD"
fixture_name="shale-pr2023-${fixture_dir##*.}"
docker run --detach --name "$fixture_name" --label shale.task=pr2023-disposable \
  --publish "127.0.0.1:$SHALE_AI_SQL_PORT:1433" --memory 4g --cpus 4 \
  --env ACCEPT_EULA=Y --env MSSQL_PID=Developer --env MSSQL_SA_PASSWORD --env TZ=Etc/UTC \
  --mount "type=bind,src=$fixture_dir/mssql.conf,dst=/var/opt/mssql/mssql.conf,readonly" \
  --mount "type=bind,src=$fixture_dir/sql.crt,dst=/var/opt/mssql/sql.crt,readonly" \
  --mount "type=bind,src=$fixture_dir/sql.key,dst=/var/opt/mssql/sql.key,readonly" \
  mcr.microsoft.com/mssql/server@sha256:cf8f0ab2ebe61feec2eed2629061a07d247f791c2a8ddda74a4ac9f06a291718
unset MSSQL_SA_PASSWORD
for ((attempt=0; attempt<90; attempt++)); do
  if docker logs "$fixture_name" 2>&1 | grep -F 'SQL Server is now ready for client connections' >/dev/null; then
    break
  fi
  sleep 2
done
if ((attempt==90)); then printf '%s\n' 'Disposable SQL did not become ready' >&2; exit 1; fi
docker port "$fixture_name" 1433/tcp
```

Require the mapping `127.0.0.1:15433`. The test JVM uses the task-local truststore and validates hostnames. The native data harness independently reads `SHALE_AI_SQL_TRUSTSTORE`. Clear inherited ordinary auth/runtime database settings by starting from a clean shell. These Maven commands require neither Caddy nor independent Node/Python clients. [V2 TLS fixture record](testing/phase3b8-confinement-v2.md)

```bash
tls=(-Djavax.net.ssl.trustStore="$SHALE_AI_SQL_TRUSTSTORE" -Djavax.net.ssl.trustStorePassword=changeit)
mvn -B -ntp -Duser.timezone=Etc/UTC -Dshale.acceptance.production=true -Dshale.acceptance.confinement=V2 \
  "${tls[@]}" -pl shale-server -am \
  '-Dtest=McpProductionReadinessLocalSqlServerTest,Phase3b7AcceptanceLocalSqlServerTest#productionCatalogPublicGrantDeniesServing' \
  -Dsurefire.failIfNoSpecifiedTests=false test
mvn -B -ntp -Duser.timezone=Etc/UTC "${tls[@]}" -pl shale-data -am \
  '-Dtest=AiUntilRevokedPublicLocalSqlServerTest#untilRevokedTenantSettingsInstallerAndSharedCaseFlow+untilRevokedNativeOAuthCaseRefreshLogoutAndTenantRevocation+untilRevokedMissingGrantAndRequiredAuditFailureStayDenied+untilRevokedSearchOnlyScopeAndGlobalDisableRemainAuthoritative' \
  -Dsurefire.failIfNoSpecifiedTests=false test
mvn -B -ntp -Duser.timezone=Etc/UTC "${tls[@]}" -pl shale-data -am \
  '-Dtest=AiCaseDataV2AuthoritativeLocalSqlServerTest#revokedAndExpiredProofHaveOnlyHistoricalFailureOwnershipAndCannotRead+suppressedPhiAndFailedParentOrChildRollBackEverySuccessFactWithoutRefund' \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Require two executed production-profile scenarios, four executed native successor scenarios and two executed V2 authority scenarios, with zero failures, errors or skips. Zero tests means the fixture was not exercised. The harness creates and removes nonce databases and logins. Retain only sanitized test counts and results. In the same shell, remove the task-owned container and its anonymous volumes with `docker rm -f -v "$fixture_name"`, clear the `SHALE_AI_SQL_*` and `SHALE_CASE_VERIFY_SCHEMA*` variables you set, and remove the private temporary fixture directory.

### Acceptance evidence to record

| Check | Evidence required |
| --- | --- |
| Resource routing and compatibility | Use the real Java admission router with scripted JDBC for exact procedure order, an unchanged deadline and no fallback on JDBC timeout or uncertain cleanup. In the native fixture prove the legacy RPC refuses the remembered bearer, the persistent RPC admits it, and production-profile HTTP admits a valid predecessor credential through its restricted identity. Record namespace and outcomes only. |
| Live authority | The native successor flow must cover separate tenant approvals, both cross-tenant directions, revocation, tenant disable, refresh-only bearer denial, and wrong issuer/resource. The production-profile fixture checks correct binding, live tool execution and required audits. The native successor checks also cover wrong-client code binding, global disable and search-only scope. The V2 authority checks cover expired legacy ACCESS. Record persistent ACCESS expiry separately in a disposable HTTP exercise. With disposable access expiry, allow the issued token to lapse and present that exact bearer with client auto-refresh disabled. Confirm no tool dispatch or auth challenge renewal beyond the ordinary 401 for the expired credential. |
| Verification overlap and recovery | The scheduled callback test holds each persistent authorization batch while a foreground authentication completes. It also observes both boundaries unavailable through the final recovery batch. The production-profile native run must return 503 during verifier withdrawal and succeed after a fresh complete pass. Use an approved disposable combined-worker run to collect native overlap timing and both namespace outcomes. |
| Dependency failure, timeout and cleanup | Verify isolated 503 for a connection or uncertain-cleanup failure and 504 for execute deadline, both without `WWW-Authenticate`. Verify no fallback after either. Collect the scripted JDBC regression separately from native cancellation evidence. Use isolated load or an operator-controlled SQL dependency on the disposable instance for the native check. Record only phase, status, elapsed time and numeric SQL code. |
| Audit | Require correlated committed disclosure and PHI read audit on successful reads, exact tenant/actor and resources, and no protected result on rollback or denial. Run the existing audit rollback scenario. Installation withdrawal/recovery adds only operational telemetry. |

### Read-only production JAR provenance

For the production operator, run the following from the approved Azure subscription. Compare the startup pointer privately and record only the allowlisted JAR filename, worker identifier, SHA-256, version and build time. The expected incident release is SHA-256 `17B82058D340128ED01D6502862E31924F545D55F1793049DD301BA22C76E944`, version `1.1.139`, UTC build time `2026-12-02T21:29:49.391Z`. A mismatch needs reconciliation with the rollout ledger before attributing behavior. This check was prepared offline.

```bash
# Use the already authenticated production operator Azure CLI session.
set +x
# Keep the startup response private. Do not execute it or print its raw arguments.
startup=$(az webapp config show --resource-group Shale --name shale-api \
  --query appCommandLine --output tsv)
printf '%s\n' "$startup" | grep -oE '/home/site/wwwroot/shale-[A-Za-z0-9][A-Za-z0-9._-]*\.jar' | sort -u
unset startup
az webapp list-instances --resource-group Shale --name shale-api --query '[].name' --output tsv
# On each serving instance, use its listed ID.
az webapp ssh --resource-group Shale --name shale-api --instance '<instance-id>'
```

Inside the serving container, use Bash. The process read filters to Java and the confined JAR path. It keeps the rest of each process command line private.

```bash
set -euo pipefail
mapfile -t jars < <(
  for proc in /proc/[0-9]*; do
    exe=$(readlink "$proc/exe" 2>/dev/null) || continue
    [[ ${exe##*/} == java ]] || continue
    mapfile -d '' -t argv < "$proc/cmdline" 2>/dev/null || continue
    for ((i=0; i+1<${#argv[@]}; i++)); do
      [[ ${argv[i]} == -jar ]] || continue
      jar=${argv[i+1]}
      if [[ $jar != /* ]]; then jar="$(readlink "$proc/cwd")/$jar"; fi
      jar=$(realpath -e -- "$jar") || break
      if [[ $jar =~ ^/home/site/wwwroot/shale-[A-Za-z0-9][A-Za-z0-9._-]*\.jar$ ]]; then
        printf '%s\n' "$jar"
      fi
      break
    done
  done | sort -u
)
[[ ${#jars[@]} -eq 1 ]] || { printf '%s\n' 'Expected one serving JAR path' >&2; exit 1; }
sha256sum -- "${jars[0]}"
mapfile -t build_entries < <(unzip -Z1 "${jars[0]}" |
  grep -Ex '(BOOT-INF/classes/)?META-INF/build-info\.properties')
[[ ${#build_entries[@]} -eq 1 ]] || { printf '%s\n' 'Expected one embedded build metadata entry' >&2; exit 1; }
unzip -p "${jars[0]}" "${build_entries[0]}" | sed 's/\\:/:/g' |
  awk -F= '/^build\.version=[0-9]+\.[0-9]+\.[0-9]+$/ {version=$0; versions++}
           /^build\.time=[0-9T:.Z-]+$/ {time=$0; times++}
           END {if(versions!=1 || times!=1)exit 1; print version; print time}'
```

Compare the startup file name with the serving process path at each worker. Repeat the hash with the retained immutable artifact when a process predates the on-disk file or the observation is ambiguous. These commands read configuration, process metadata and a JAR. They require no App Settings enumeration, SQL, restart or writes to the production filesystem.
