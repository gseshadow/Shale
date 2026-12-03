# Production MCP tenant Settings rollout

**Status** · The PR #2018 server is already deployed with MCP dormant. Use [Resume the current production rollout](#resume-the-current-production-rollout) for the Settings successor. Production execution and live acceptance require separate authorization.

Shale employees continue using the existing API and website. The current MCP operator is the sole live acceptance participant. Use the existing synthetic tenant on `https://api.myshale.com/mcp`. Keep the separate Azure acceptance application stopped. Destructive cases, fault injection, replay, two-tenant denial and disable tests belong to disposable SQL. This rollout offers tenant opt-in to eligible administrators. Tenant policy, exact application approval, personal consent and live Case authorization still govern each use. The catalog remains `search_cases` and `get_case_overview`.

## Resume the current production rollout

The operator verified release `7c13b63f3b3ec24c3946e5491632fb593ade5a52` (PR #2018) with the active JAR SHA-256 `17B82058D340128ED01D6502862E31924F545D55F1793049DD301BA22C76E944`. The corrected worker started at 22:00:42 UTC. All 11 existing app flags were OFF. MCP and both OAuth discovery endpoints returned 404. Over 34 minutes of SQL monitoring recorded 1.68% average CPU, 18.74% peak CPU, zero samples above 90%, and no new recurring MCP installation-verification entries. The original artifact and encrypted app settings backup were verified, original SQL firewall access was preserved, and the rollout's four Review hashes matched. The state of the five SQL global controls remains a separate live read.

### Prepare the operator session

On MedicalLNC, use PowerShell 7.5+, Java 21, the existing Azure CLI session, and the same Windows account and machine that can decrypt the retained Settings backup. Start in a clean, approved checkout of the resume procedure based on the deployed release. Review the runner change and compare the four Review hashes to the approved record. Obtain the exact local copy of the deployed JAR from the retained release artifact store for native attestation. Use the private record of the prior startup command, prior JAR SHA-256 and encrypted backup SHA-256. The backup must be the full DPAPI CurrentUser settings envelope from the existing deployment procedure. The startup file must contain the exact prior one-line Java command.

Complete the [ordinary availability, PITR and Web resource checks](#2-verify-availability-and-recovery-material), including the ordinary Web and desktop observations. Close active MCP work and exclude concurrent deploys and policy administration. Keep the existing production host running and the separate Azure acceptance application stopped. Preserve SQL firewall and public connectivity.

```powershell
$ErrorActionPreference = 'Stop'
$runner = '.\build\production-mcp\Start-TenantSettingsRollout.ps1'
$release = '7c13b63f3b3ec24c3946e5491632fb593ade5a52'
$serverHash = '17B82058D340128ED01D6502862E31924F545D55F1793049DD301BA22C76E944'
git merge-base --is-ancestor $release HEAD
if ($LASTEXITCODE -or (git status --porcelain --untracked-files=no)) { throw 'Use the approved clean resume checkout' }
& $runner -Stage Review
python .\build\sql-confinement\generate-tenant-policy-settings.py --check
if ($LASTEXITCODE) { throw 'Generated Settings SQL differs from source' }
$serverJar = Read-Host 'Private path to the retained deployed PR #2018 JAR'
if ((Get-FileHash -LiteralPath $serverJar).Hash -ine $serverHash) { throw 'Deployed candidate hash mismatch' }
$oldServerHash = Read-Host 'Reviewed SHA-256 of the retained prior JAR'
$oldStartup = Read-Host 'Private path to the file containing the exact prior App Service startup command'
$oldSettings = Read-Host 'Private path to the retained DPAPI app settings backup'
$oldSettingsHash = Read-Host 'Reviewed SHA-256 of the encrypted app settings backup'
$previousWebArchive = Read-Host 'Private path to the retained exact production Web archive'
$previousWebSHA256 = Read-Host 'Reviewed SHA-256 of that archive'
if ((Get-FileHash -LiteralPath $previousWebArchive).Hash -ine $previousWebSHA256) { throw 'Web rollback hash mismatch' }
$work = (New-Item -ItemType Directory -Path .\work -Force).FullName
$state = (New-Item -ItemType Directory -Path (Join-Path $work ('mcp-settings-' + [guid]::NewGuid().ToString('N')))).FullName
$continue = @{ StateDirectory = $state }
```

### Capture, quiesce and install

Run each command individually and require the matching `SHALE_MCP_SETTINGS_<Stage>: VERIFIED` before continuing. For each authorized stage, type the exact phrase printed by the runner. Enter the existing SQL owner password at the secure prompt. Preserve the protected state directory with the operator's rollback materials.

```powershell
& $runner -Stage CaptureResume -StateDirectory $state -ServerJar $serverJar -OriginalSHA256 $oldServerHash -OriginalStartupFile $oldStartup -OriginalSettingsBackup $oldSettings -OriginalSettingsBackupSHA256 $oldSettingsHash
$previousWeb = Join-Path $state 'previous-web'
Expand-Archive -LiteralPath $previousWebArchive -DestinationPath $previousWeb
if (-not (Test-Path -LiteralPath (Join-Path $previousWeb 'index.html') -PathType Leaf)) { throw 'Web rollback archive root invalid' }
Get-ChildItem -LiteralPath $previousWeb -Recurse -File | Sort-Object FullName | Get-FileHash
```

Compare the extracted manifest to the retained prior release manifest before Quiesce. Identify the currently served index/assets against the verified prior release or the exact reviewed Web candidate if it is already live.

```powershell
& $runner -Stage Quiesce -StateDirectory $state
& $runner -Stage Schema -StateDirectory $state -ServerJar $serverJar
& $runner -Stage Identity -StateDirectory $state
& $runner -Stage Configure -StateDirectory $state
& $runner -Stage Attest -StateDirectory $state -ServerJar $serverJar
```

| Stage | Required evidence |
| --- | --- |
| CaptureResume | Pinned active hash and startup, prior startup and retained JAR hash, decryptable hash-matched rollback settings, exact reviewed OFF configuration, ordinary health and OFF routes. Read all five SQL controls in one locked read-only batch. Record uniform ON or OFF, product rowversion and tenant policy digest. Stop on mixed or missing controls, pre-existing Settings credentials or unexpected drift. |
| Quiesce | Re-read against the captured state and digest. Uniform OFF records a checkpoint without an update. Uniform ON uses the existing audited SQL-only ON → OFF transition with the verified rowversion and digest. Keep the application settings and worker as captured. |
| Schema and Identity | Native read-only attestation of the 18 configured inputs before installing the additive Settings SQL. Then create the dedicated Settings user with its one role and verify the catalog in the same transaction. |
| Configure | Add the three dedicated connection settings and set the Settings flag false. Allow App Service to recycle from the settings write. Require fresh Started/OFF evidence and ordinary health within the existing 15-minute observation window. A transient startup error can be followed by a successful warm-up. |
| Attest | Native isolation and catalog verification of all 19 inputs. Require the same active JAR and configured OFF settings and recheck the SQL OFF snapshot. |

Use the SQL batches and evidence in the [installation table](#3-quiesce-install-and-deploy). The resume path goes directly from Configure to Attest because the candidate startup pointer and deployed hash are already verified. Keep the captured worker in place through SQL-only stages. Reconcile any ambiguous write or startup result before attempting another stage.

### Reconcile a failed Schema stage

Use this procedure when CaptureResume and Quiesce are verified and Schema failed before recording a verified result. A missing `schema.dpapi.json` can mean the native check stopped before SQL, the SQL transaction rolled back, or SQL committed before its acknowledgement or the DPAPI checkpoint was written. A missing `native-*` directory is expected after normal verifier cleanup.

On the original Windows machine, use the same Windows account, checkout directory, and existing protected `work\mcp-settings-…` directory. Use `pwsh` 7.5 or newer with the JDK 21 executables on PATH. Open the same checkout at the exact, reviewed correction commit and compare the four Review hashes to the captured run. Run the offline regression script on the operator machine. It checks local Java command resolution, argument passing and UTF-8 stdin, and exercises the runner against a temporary Git checkout with mocked production dependencies.

```powershell
$ErrorActionPreference = 'Stop'
$reviewed = Read-Host 'Approved full correction commit SHA'
if ($reviewed -notmatch '^[0-9a-fA-F]{40}$') { throw 'Full correction commit SHA required' }
if ((git rev-parse HEAD) -ine $reviewed -or (git status --porcelain --untracked-files=no)) { throw 'Approved clean correction checkout required' }
$runner = '.\build\production-mcp\Start-TenantSettingsRollout.ps1'
& $runner -Stage Review
& .\build\production-mcp\Test-TenantSettingsRollout.ps1
$state = (Resolve-Path -LiteralPath (Read-Host 'Existing rollout state directory')).Path
$serverJar = (Resolve-Path -LiteralPath (Read-Host 'Retained deployed PR #2018 server JAR')).Path
if ((Get-FileHash -LiteralPath $serverJar).Hash -cne '17B82058D340128ED01D6502862E31924F545D55F1793049DD301BA22C76E944') { throw 'Deployed candidate hash mismatch' }
$continue = @{ StateDirectory = $state; ReviewedContinuationCommit = $reviewed }
& $runner -Stage ReconcileSchema @continue
```

`ReconcileSchema` requires its own stage approval and uses the existing secure SQL owner prompt. It acquires the existing local locks, verifies the protected plan and source, compares the dormant startup, deployed JAR, OFF routes and app settings, and reads all five SQL controls against the Quiesce rowversion and tenant policy digest. With both schema and capability locks held in SQL, it checks metadata with owner visibility. It creates no rollout checkpoint and makes no production changes.

- `SHALE_MCP_SETTINGS_SCHEMA_CATALOG: ABSENT` means the Settings procedure, role and dedicated user are absent. After the stage also prints `SHALE_MCP_SETTINGS_ReconcileSchema: VERIFIED`, authorize the normal Schema stage.
- `SHALE_MCP_SETTINGS_SCHEMA_CATALOG: INSTALLED` means the exact checked-in module, owner, hash, grant and role passed catalog verification, and the anticipated Settings user and role members are absent. After the stage also prints `VERIFIED`, authorize Schema with `-ConfirmInstalledSchema`. It re-runs the 18-input native attestation and the readbacks, then records the missing local checkpoint without executing the installer.
- Missing evidence, partial objects, catalog drift or an unexpected identity/membership blocks both paths. Keep the captured dormant state and reconcile with the database owner. Use the sanitized `SHALE_MCP_SETTINGS_FAILURE` line with its operation, category, source and any approved gate or SQL error number. Keep checkpoint snapshots, raw exception records, command output from the child verifier and SQL parameter values private.

Run the one matching Schema command, then each later stage individually only after the previous one reports verified.

```powershell
# If ReconcileSchema reports ABSENT:
& $runner -Stage Schema @continue -ServerJar $serverJar

# If ReconcileSchema reports INSTALLED:
& $runner -Stage Schema @continue -ServerJar $serverJar -ConfirmInstalledSchema
```

```powershell
& $runner -Stage Identity @continue
& $runner -Stage Configure @continue
& $runner -Stage Attest @continue -ServerJar $serverJar
```

The `OperatorPreflight` diagnostic keeps `gate=REVIEWED_CLEAN_CHECKOUT_REQUIRED` and includes a fixed `reason` code. `GIT_APPLICATION_NOT_FOUND` means PowerShell could not resolve the native Git executable. `GIT_PROCESS_START_FAILED` and `GIT_PROCESS_TIMEOUT` identify launch and timeout failures. `GIT_ROOT_COMMAND_FAILED` and `GIT_ROOT_MISMATCH` identify worktree discovery failures. `GIT_HEAD_COMMAND_FAILED`, `GIT_HEAD_EMPTY` and `GIT_HEAD_INVALID` identify HEAD failures. `GIT_STATUS_COMMAND_FAILED` and `GIT_TRACKED_CHANGES` distinguish an unsuccessful status check from tracked changes. Share the fixed diagnostic line with the rollout reviewer. Keep raw output, local paths and repository filenames private.

The source argument explicitly pins the reviewed continuation to the operator's current clean HEAD. For an existing Resume plan, the captured source must be its ancestor and the net diff must contain only the permitted rollout scripts, test and runbook. The original DPAPI source stays intact. On source drift, confirm the reviewed commit and captured ancestry before making any further stage attempt. Use the same source argument for separately authorized recovery or activation stages. If Identity or Configure gives an ambiguous result, preserve `settings-secret` or `candidate-app-off` checkpoints and reconcile the identity catalog or App Service readback before attempting another write.

### Publish Web, activate and accept

Prepare the reviewed [Web candidate and manifest](#web-build-and-manifest). If the matched production Web resource already serves the exact reviewed candidate, retain the matching release and manifest evidence. Otherwise publish with the [private-token commands](#publish-the-web-candidate). Complete the hosted Web smoke, verify ordinary Shale availability, and review the existing monitoring and recovery gates before separately authorizing Reactivate.

```powershell
& $runner -Stage Reactivate @continue
```

Require fresh resident ready evidence, anonymous challenge and discovery, SQL readback and unchanged application settings and artifact. Complete [reactivation verification](#4-reactivate-and-verify), the [enabled monitoring window](architecture/ai-integration-and-mcp.md#rollout-monitoring-and-recovery) and [Hermes and ChatGPT synthetic acceptance](#5-synthetic-only-live-client-acceptance). These are the two clients in the initial live window.

On a failed gate or rollback decision, use the same state directory and follow [containment and rollback](#6-containment-and-rollback). RecoverOff fences SQL and the application using the recorded settings. RestoreServer is for a required return to the prior release after OFF is confirmed. It rechecks the retained original artifact, restores the prior settings with serving OFF and restores the prior startup pointer only if needed. Wait for App Service warm-up after necessary writes. If Web was published, restore the reviewed prior Web release through the same private token process.

## Original rollout from a previous dormant JAR

## 1. Review and build

Start in the reviewed clean repository checkout on MedicalLNC, using PowerShell 7.5+, Java 21, Maven, the existing Windows Azure CLI and the approved Node/npm/SWA CLI versions. Use a checkout at the reviewed release SHA. Run each later command individually and require its stated evidence before continuing.

```powershell
pwsh -NoProfile -File .\build\production-mcp\Start-TenantSettingsRollout.ps1 -Stage Review
python .\build\sql-confinement\generate-tenant-policy-settings.py --check
git status --porcelain --untracked-files=no
git rev-parse HEAD
```

The [December 2 isolated SQL result](testing/tenant-ai-policy-settings-verification.md#isolated-successor-sql-acceptance--december-2-2026) covers the reviewed PR #2016 candidate. Before production authorization, confirm that the release source matches that verified scope and retain the native Settings successor result. To reproduce the scenario, use the [approved fixture and TLS setup](testing/mcp-phase1-acceptance.md#targeted-reproduction). Verify the original candidate or source export by its recorded SHA-256. Preserve private fixture bytes outside Git and run on an owned TLS-enabled loopback SQL instance. A build that reports zero tests is blocked. Keep test database teardown and safe evidence with the review.

```powershell
$env:SHALE_AI_SQL_OPT_IN = 'LOCAL_DISPOSABLE_AI'
$env:SHALE_CASE_VERIFY_SCHEMA = 'C:\ShalePrivateEvidence\authoritative-fixture-20261028\authoritative-candidate.sql'
$env:SHALE_CASE_VERIFY_SCHEMA_SHA256 = '4b64b50da531ebc6a2eb9dc26c6555ef555621df371fe9d8a5cf994fb6e8417f'
if ((Get-FileHash -LiteralPath $env:SHALE_CASE_VERIFY_SCHEMA).Hash -ine $env:SHALE_CASE_VERIFY_SCHEMA_SHA256) { throw 'Fixture hash mismatch' }
mvn -B -ntp '-Duser.timezone=Etc/UTC' -pl shale-data -am '-Dtest=AiUntilRevokedPublicLocalSqlServerTest#untilRevokedTenantSettingsInstallerAndSharedCaseFlow' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

Set the existing private loopback port, SQL password, truststore and forked JVM TLS trust before this invocation. Confirm one executed test, zero failures/skips, and nonce fixture teardown. Review the focused, affected and critical tests and the PowerShell checks on the candidate SHA.

```powershell
$ErrorActionPreference = 'Stop'
mvn -B -ntp -pl shale-server -am clean package '-DskipTests'
if ($LASTEXITCODE) { throw 'Server build failed' }
$server = @(Get-ChildItem .\shale-server\target\shale-server-*.jar -File)
if ($server.Count -ne 1) { throw 'Exactly one executable server JAR required' }
$serverJar = $server[0].FullName
$serverHash = (Get-FileHash -LiteralPath $serverJar).Hash
$oldServerHash = '4D06DB4C8C14F496ADFC97EE9CC01D1464C5A617D47A43BD8F75608CB4A2D604'
```

### Web build and manifest

Build Web from the reviewed release checkout. The resume path uses the retained server JAR and starts the build here.

```powershell
$overrides = @(Get-ChildItem .\shale-web\.env* -Force -File | Where-Object Name -in '.env','.env.local','.env.production','.env.production.local')
if ($overrides.Count) { throw 'Local Vite overrides require review' }
$env:VITE_SHALE_API_BASE_URL = 'https://api.myshale.com'
npm ci --prefix shale-web
if ($LASTEXITCODE) { throw 'Web dependency installation failed' }
npm run build --prefix shale-web
if ($LASTEXITCODE) { throw 'Web build failed' }
Remove-Item Env:\VITE_SHALE_API_BASE_URL
$webCandidate = (Resolve-Path .\shale-web\dist).Path
$webManifest = @(Get-ChildItem -LiteralPath $webCandidate -Recurse -File | Sort-Object FullName | Get-FileHash)
$serverHash
$webManifest
```

Record SHA, lockfile hash, tool versions, artifact manifest and build provenance in the private change record. Use the last recorded production JAR hash above only if confirmed by the capture stage. A different current artifact requires source and rollback reconciliation before continuing.

## 2. Verify availability and recovery material

Confirm ordinary Shale API/database health, browser and desktop sign-in, and permitted Shale navigation with the existing synthetic account. Maintain independent ordinary API and authenticated Web observation throughout. The existing single-worker host may recycle when configuration or startup changes. Confirm that the approved existing production procedure meets the ordinary Shale availability requirement during those operations. Abort the change if it cannot meet that requirement. Keep the App Service running. Arrange an operator at the console with immediate access to app restoration and SQL OFF recovery.

Verify the existing Azure SQL point-in-time restore window and the retained successful restore evidence for this database in the private change record. Confirm that a usable recovery point at or before the planned change, the required retention and restore permissions meet the incident recovery objective. An earliest-restore timestamp alone is not a successful restore test. Keep SQL recovery evidence private and use the established database recovery procedure if a full recovery is ever necessary.

```powershell
$subscription = 'cd334e90-1e97-4b68-b4e3-80bf7b438546'
az account show --subscription $subscription --query id -o tsv
az sql db show --subscription $subscription --resource-group Shale --server shale --name Shale --query '{id:id,status:status,earliestRestoreDate:earliestRestoreDate}' -o json
az sql db str-policy show --subscription $subscription --resource-group Shale --server shale --name Shale --query retentionDays -o tsv
az staticwebapp list --subscription $subscription --query "[?starts_with(defaultHostname,'proud-water-049dc3010.')].{id:id,name:name,resourceGroup:resourceGroup,host:defaultHostname}" -o json
```

Verify the retained exact prior Web release from the established hosted Web recovery store. Extract it into a private directory. Compare its recorded archive hash, per-file manifest and currently served index/assets. Confirm that the matched Static Web Apps resource owns `app.myshale.com`. Retain both Web versions and the original deployed server JAR. Confirm the deployment token belongs to this existing Web resource and keep it out of command arguments, transcripts and the change record.

```powershell
$previousWebArchive = Read-Host 'Private path to the retained exact production Web archive'
$previousWebSHA256 = Read-Host 'Reviewed SHA-256 of that archive'
if ((Get-FileHash -LiteralPath $previousWebArchive).Hash -ine $previousWebSHA256) { throw 'Web rollback hash mismatch' }
$state = (New-Item -ItemType Directory -Path (Join-Path (Resolve-Path .\work) ('mcp-settings-' + [guid]::NewGuid().ToString('N')))).FullName
$continue = @{ StateDirectory = $state }
$runner = '.\build\production-mcp\Start-TenantSettingsRollout.ps1'
& $runner -Stage Capture -StateDirectory $state -ServerJar $serverJar -ServerSHA256 $serverHash -OriginalSHA256 $oldServerHash
$previousWeb = Join-Path $state 'previous-web'
Expand-Archive -LiteralPath $previousWebArchive -DestinationPath $previousWeb
if (-not (Test-Path -LiteralPath (Join-Path $previousWeb 'index.html') -PathType Leaf)) { throw 'Web rollback archive root invalid' }
Get-ChildItem -LiteralPath $previousWeb -Recurse -File | Sort-Object FullName | Get-FileHash
```

Capture records the active artifact, startup, full settings and SQL version/digest. The runner restricts its state directory to the current Windows account and SYSTEM and verifies each DPAPI file by round trip. Preserve that directory and account access for rollback. Stop if existing controls are mixed, a prior Settings binding exists, the policy digest changes unexpectedly, startup/credentials differ from the reviewed installation, or a write result is ambiguous. Reconcile readback before repeating a stage. Close active MCP work and exclude concurrent deployment and policy administration for this window. Existing sessions may naturally expire.

## 3. Quiesce, install and deploy

Each stage prints a fresh approval phrase and requires `VERIFIED`. The runner holds the existing local deployment locks. SQL execution uses the hard-pinned production Azure SQL target via TLS and an in-memory owner credential. The first transition takes the same global lock as the product setter, verifies the recorded product rowversion and tenant policy digest, writes five global switches and the established product audit in one transaction. It never calls the tenant-disable procedure. The app then disables MCP, OAuth, and discovery and must return healthy ordinary routes and OFF responses.

```powershell
& $runner -Stage Quiesce -StateDirectory $state
& $runner -Stage Schema -StateDirectory $state -ServerJar $serverJar
& $runner -Stage Identity -StateDirectory $state
& $runner -Stage Configure -StateDirectory $state
& $runner -Stage Deploy -StateDirectory $state -ServerJar $serverJar
& $runner -Stage Attest -StateDirectory $state -ServerJar $serverJar
```

Review these exact SQL batches in execution order. Supply parameters through the runner.

| Stage | SQL / required evidence |
| --- | --- |
| Quiesce | [controls.sql](../build/production-mcp/tenant-settings/controls.sql) with `@FromEnabled=1`, `@ToEnabled=0`, pinned product rowversion, policy digest and generated audit correlation. |
| Schema | Candidate-based native read-only verifier on the 18 existing configured inputs, then [tenant-policy-settings-v1.sql](sql/ai-integration/tenant-policy-settings-v1.sql). The SQL takes schema and capability locks and installs only the generated procedure, role and its one EXECUTE grant. |
| Identity | [install-identity.sql](../build/production-mcp/tenant-settings/install-identity.sql) with the runner-generated secret and [catalog verification](../shale-data/src/main/resources/ai/tenant-policy-settings-v1-verify.sql) in the same transaction. The fixed contained user has one role and no additional runtime grants, broad data role, object ownership or shared credential. |
| Configure and deploy | Add only the three Settings connection entries and its false flag. Upload the exact hash-named JAR alongside the retained original. Switch the existing startup pointer. Require fresh Started/OFF evidence and ordinary health. |
| Attest | Require both native isolation and catalog verification of the deployed candidate, all 19 configured inputs, the sole Settings role member, its exact procedure and grant, and the approved predecessor installations/binding. Require unchanged settings and deployed hash after the check. |

### Publish the Web candidate

Use the same Web deployment CLI private token process for release and rollback. Publish only the reviewed build to the confirmed existing production Web resource.

```powershell
$currentManifest = @(Get-ChildItem -LiteralPath $webCandidate -Recurse -File | Sort-Object FullName | Get-FileHash)
if (Compare-Object -ReferenceObject $webManifest -DifferenceObject $currentManifest -Property Path,Hash) {
    throw 'Candidate Web files changed after review'
}
$webSecret = Read-Host 'Existing production Static Web Apps deployment token (private)' -AsSecureString
try {
    $env:SWA_CLI_DEPLOYMENT_TOKEN = [pscredential]::new('swa', $webSecret).GetNetworkCredential().Password
    swa deploy $webCandidate --env production
    if ($LASTEXITCODE) { throw 'Web publish failed' }
} finally {
    Remove-Item Env:\SWA_CLI_DEPLOYMENT_TOKEN -ErrorAction SilentlyContinue
    $webSecret.Dispose()
}
```

Run [hosted Web route and asset smoke](shale-web-deployment.md#routing-validation-follow-up--october-12-2026). Confirm browser login, synthetic Case open and ordinary settings. Confirm workload monitor health and record deployed Web release identity before reactivation.

## 4. Reactivate and verify

```powershell
& $runner -Stage Reactivate -StateDirectory $state
```

This stage verifies the current OFF checkpoint and candidate, turns on the five global SQL controls and reviewed app serving flags plus the Settings flag, and requires fresh resident readiness and anonymous discovery. Existing tenant policies and their versions must match the maintenance snapshot. There is no tenant opt-in in the runner. Use ordinary Shale health/login and synthetic Case navigation smoke again. In the synthetic tenant only, verify the current administrator's Settings card and an ordinary employee's lack of the administrator action. Record already-enabled readback if the synthetic policy was already on. Exercise disabled-to-enabled and tenant disable on the private fixture so live rollback never revokes an existing tenant's authority.

Run the [Hermes and ChatGPT acceptance steps](#5-synthetic-only-live-client-acceptance) before recording a live result. Keep revocation scoped to the disposable acceptance connection when separately approved. Keep the saved pre-existing MCP connection.

## 5. Synthetic-only live client acceptance

1. Confirm the retained synthetic tenant and approved test account in the production Shale Web UI before opening either OAuth flow. Reconcile the exact tenant association, Case access and synthetic canary record with the operator. Use a test account whose visible Case set contains only reviewed synthetic data. Verify every exposed field of the canary, including assigned user display names. Use a separate signed-out browser profile. Stop at a tenant, account, scope, client identity, or Case-data mismatch. Never use a real Shale tenant login, broad prompt, real Case identifier, or real user data in ChatGPT. Verify the selected private ChatGPT workspace and its data-handling controls before authorizing.
2. On MedicalLNC use a fresh approved test-only Hermes profile and preserve the existing entry. Read the installed version and help, then use the stock interactive path to avoid the short test timeout. If the installed release has different flags, use its documented equivalents and record them.

   ```powershell
   hermes --version
   hermes profile list
   hermes profile create shale-test --no-credentials
   hermes -p shale-test mcp add shale-test --url https://api.myshale.com/mcp --auth oauth --connect-timeout 300
   hermes -p shale-test mcp login shale-test --flow browser
   hermes -p shale-test mcp test shale-test
   ```

   If `mcp add` already completed browser sign-in, continue with discovery using that saved identity. Approve the exact synthetic tenant application as its admin and separately consent with the synthetic employee. Retain the saved profile for restart. Note the observed CIMD or DCR mechanism. Do not change production advertisement to force the other mechanism.
3. In the selected private ChatGPT workspace, choose **Plugins → + → Add custom MCP server**, paste `https://api.myshale.com/mcp`, select OAuth and prefer CIMD when offered. Use the approved private draft/tool scan surface. Reuse the same plugin during approvals. Before any Case call, verify the effective Shale tenant, actor and Case-only scopes and the discovered names `search_cases` and `get_case_overview`. Keep the connector private. Confirm the expected client document/callback and issuer/resource without storing sensitive URLs or credentials.
4. In each client, request `search_cases` with `{"query":"<verified unique synthetic Case name>","page":0}`. Expect exactly one result and `hasMore=false`. Avoid pagination. Confirm that the returned Case ID matches the operator’s preverified synthetic ID, then request `get_case_overview` with that integer as `caseId`. If the canary is absent/ambiguous or any output appears outside the synthetic envelope, stop and close the affected draft/connection using Shale's scoped Disconnect. Treat any potential real disclosure as an incident. Compare only approved synthetic fields against expectations. A Shale-authorized observer reconciles the committed Case read and handoff audit to the synthetic actor, tenant, client and operation. Retain only sanitized pass/fail, client version, mechanism, protocol/status, timing and internal correlation.
5. Reopen each client from its own saved authorization after natural access expiry and repeat the exact synthetic read to verify rotation. After separate approval, disconnect only the new synthetic acceptance connection and confirm no next call succeeds. Leave the original operator grant, app approvals and tenant policy in place. Test replay, cross-tenant queries, faults, account deactivation and tenant disable only in isolated SQL.

## 6. Containment and rollback

If activation or a stage fails, use the latest state directory with the same Windows account. Run OFF recovery first. A failed reactivation attempts automatic OFF containment. The explicit OFF stage also tries independently to fence SQL and restore app OFF, so failure in one branch does not skip the other. Date/record the result. Never load the historical standing OFF packet for this change. That packet can disable a tenant and revoke its downstream authority.

```powershell
& $runner -Stage RecoverOff @continue
& $runner -Stage RestoreServer @continue
```

RestoreServer requires global/app OFF, matches the exact observed candidate or original startup and verifies the original JAR. It restores the prior startup and the original app settings snapshot with MCP still OFF. In the resume path, its writes are conditional on the observed settings and pointer. App Service handles warm-up from the changes. Leave the additive SQL module, dedicated identity, policies and audit history in place. A future cleanup of SQL objects needs dependency and usage review.

If the new Web release was published, verify the retained Web manifest, then republish `$previousWeb` through the same private-token block using `swa deploy $previousWeb --env production`. Verify frontend, API and database health, synthetic ordinary-user smoke, OFF HTTP status and production worker readback. Unknown drift, a mixed set of SQL controls or an unconfirmed write needs live readback and operator reconciliation. Use the read-only operation of [controls.sql](../build/production-mcp/tenant-settings/controls.sql) with `@ToEnabled=NULL`. A full PITR restore can discard employee work. Escalate to the database recovery owner if ever required. Any later reactivation of the prior release is a separately reviewed settings/global-only transition and uses its freshly verified artifacts and control state.
