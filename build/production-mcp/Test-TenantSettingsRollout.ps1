#Requires -Version 7.5
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'ProductionStanding.ps1')
. (Join-Path $PSScriptRoot 'TenantSettingsRollout.ps1')

function Assert-Equal($Expected, $Actual, [string]$Reason) {
    if ($Expected -cne $Actual) { throw $Reason }
}
function Assert-Refused([scriptblock]$Action, [string]$Reason) {
    try { $null = & $Action }
    catch {
        if ($_.Exception.Message -ceq $Reason) { return }
        throw
    }
    throw "Expected refusal: $Reason"
}

$baseline = @{SHALE_APP_USER='ordinary'; SHALE_APP_PASS='ordinary-pass';
    SHALE_RT_USER='runtime'; SHALE_AI_CIMD_RUNTIME_APPROVAL_PASSWORD='existing-secret';
    SHALE_AI_CIMD_CONTRACTVERSION='UNTIL_REVOKED_V1'}
foreach ($key in (Get-ProductionStandingFlags)) { $baseline[$key] = 'true' }
$secret = 'A!a1' + ('x' * 64)
$keys = Get-TenantSettingsKeys
$off = New-TenantSettingsAppProjection $baseline $false ''
$installed = New-TenantSettingsAppProjection $off $false $secret
$on = New-TenantSettingsAppProjection $installed $true ''
$rollback = New-TenantSettingsAppProjection $on $false ''

foreach ($key in $baseline.Keys) {
    if ($key -cin (Get-ProductionStandingFlags)) {
        Assert-Equal 'false' $off[$key] 'Every serving flag must go OFF before installation.'
        Assert-Equal 'true' $on[$key] 'Every reviewed serving flag must return ON.'
    } else {
        foreach ($projection in @($off,$installed,$on,$rollback)) {
            Assert-Equal $baseline[$key] $projection[$key] "Unrelated setting changed: $key"
        }
    }
}
Assert-Equal ($baseline.Count + 4) $installed.Count 'Scope is exactly four additive settings.'
Assert-Equal 'shale_prod_ai_tenant_policy_settings_v1' $installed[$keys[2]] 'Dedicated identity required.'
Assert-Equal $secret $installed[$keys[3]] 'Intended credential must be installed.'
Assert-Equal 'false' $installed[$keys[0]] 'Dormant configuration must retain Settings OFF.'
Assert-Equal 'true' $on[$keys[0]] 'Serving must activate Settings.'
Assert-Equal 'false' $rollback[$keys[0]] 'Recovery must disable Settings.'
Assert-Equal $null $baseline[$keys[0]] 'The reviewed baseline must never be mutated.'
Assert-Refused { New-TenantSettingsAppProjection $installed $false $secret } 'SETTINGS_CONFIGURATION_ALREADY_PRESENT'
Assert-Refused { New-TenantSettingsAppProjection $off $true $secret } 'SETTINGS_CONFIGURATION_SCOPE_REFUSED'
Assert-Refused { New-TenantSettingsAppProjection $off $false 'invalid' } 'SETTINGS_CONFIGURATION_SCOPE_REFUSED'
$off['SHALE_AI_CIMD_RUNTIME_APPROVAL_PASSWORD'] = $secret
Assert-Refused { New-TenantSettingsAppProjection $off $false $secret } 'SETTINGS_PASSWORD_REUSE_REFUSED'
$off.Remove('SHALE_AI_ENABLED')
Assert-Refused { New-TenantSettingsAppProjection $off $false '' } 'REVIEWED_SERVING_FLAGS_REQUIRED'

$prior = 'java -Duser.timezone=UTC -jar /home/site/wwwroot/shale-mcp-dormant-' + ('a' * 32) + '.jar'
$file = 'shale-mcp-settings-' + ('b' * 64) + '.jar'
Assert-Equal "java -Duser.timezone=UTC -jar /home/site/wwwroot/$file" (Get-TenantSettingsStartup $prior $file) 'Change the JAR pointer only.'
Assert-Refused { Get-TenantSettingsStartup $prior 'shale-server.jar' } 'REVIEWED_STARTUP_POINTER_REQUIRED'
Assert-Refused { Get-TenantSettingsStartup "$prior -Dshale.ai.enabled=true" $file } 'REVIEWED_STARTUP_POINTER_REQUIRED'
Assert-Refused { Get-TenantSettingsStartup "$prior $prior" $file } 'REVIEWED_STARTUP_POINTER_REQUIRED'

$resumeOff = New-TenantSettingsAppProjection $baseline $false ''
Assert-TenantSettingsResumeOff $resumeOff
$resumeOff[$keys[0]] = 'false'
$resumeConfigured = New-TenantSettingsAppProjection $resumeOff $false $secret
Assert-Equal ($resumeOff.Count + 3) $resumeConfigured.Count 'Only the dedicated connection is added when Settings is explicitly OFF.'
Assert-Equal 'false' $resumeConfigured[$keys[0]] 'The explicit Settings flag stays OFF.'
$resumeOff['shale.ai.mcp.enabled'] = 'false'
Assert-Refused { Assert-TenantSettingsResumeOff $resumeOff } 'REVIEWED_RESUME_OFF_BASELINE_REQUIRED'
$resumeOff.Remove('shale.ai.mcp.enabled')
$resumeOff['SHALE_AI_MCP_ENABLED'] = 'true'
Assert-Refused { Assert-TenantSettingsResumeOff $resumeOff } 'REVIEWED_RESUME_OFF_BASELINE_REQUIRED'
Assert-Refused { Assert-TenantSettingsResumeOff @{} } 'REVIEWED_RESUME_OFF_BASELINE_REQUIRED'

$active = 'java -Duser.timezone=America/Denver -Xmx768m -jar /home/site/wwwroot/shale-server-pr2018.jar'
Assert-Equal 'shale-server-pr2018.jar' (Get-TenantSettingsResumeJar $active) 'Use the reviewed active pointer in place.'
Assert-Equal 'shale-server.jar' (Get-TenantSettingsResumeJar 'java -jar /home/site/wwwroot/shale-server.jar') 'Retain the original pointer.'
Assert-Refused { Get-TenantSettingsResumeJar "$active; true" } 'REVIEWED_RESUME_STARTUP_REQUIRED'
Assert-Refused { Get-TenantSettingsResumeJar "java -jar /tmp/shale-other.jar -jar /home/site/wwwroot/shale-server.jar" } 'REVIEWED_RESUME_STARTUP_REQUIRED'
Assert-Refused { Get-TenantSettingsResumeJar $active.Replace('-Xmx768m','-Dshale.ai.enabled=true') } 'REVIEWED_RESUME_STARTUP_REQUIRED'

$dormantJar = 'shale-mcp-dormant-7d4375660b4b436297532775abd38ee9.jar'
$settingsJar = 'shale-mcp-settings-17b82058d340128ed01d6502862e31924f545d55f1793049dd301ba22c76e944.jar'
foreach ($artifact in @($dormantJar, $settingsJar)) {
    $command = "java -jar /home/site/wwwroot/$artifact"
    $azureStartup = "$command --spring.profiles.active=azure"
    Assert-Equal $artifact (Get-TenantSettingsResumeJar $azureStartup) "Accept the production startup command for $artifact."
    foreach ($suffix in @(
        ' --spring.profiles.active=dev'
        ' --spring.profiles.active=azure,test'
        ' --springXprofilesXactive=azure'
        ' --spring.profiles.active=azure --spring.profiles.active=local'
        ' --spring.profiles.active=azure --spring.profiles.active=azure'
        ' --spring.profiles.active=azure --spring.config.location=/tmp/other'
        ' --spring.profiles.active=azure; true'
        ' --spring.profiles.active=azure && true'
        " --spring.profiles.active=azure`ntrue"
    )) {
        Assert-Refused { Get-TenantSettingsResumeJar ($command + $suffix) } 'REVIEWED_RESUME_STARTUP_REQUIRED'
    }
}

$paths = @('Start-TenantSettingsRollout.ps1','tenant-settings/Invoke-NativeAttestation.ps1',
    'TenantSettingsRollout.ps1','ProductionStanding.ps1','ProductionStandingAdapters.ps1')
foreach ($path in $paths) {
    $parseErrors = $null
    $null = [System.Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot $path), [ref]$null, [ref]$parseErrors)
    Assert-Equal 0 $parseErrors.Count "PowerShell parse error in $path"
}

# Load only the two runner definitions. The stage entry point never runs on the test host.
$runnerAst = [System.Management.Automation.Language.Parser]::ParseFile(
    (Join-Path $PSScriptRoot $paths[0]), [ref]$null, [ref]$null)
foreach ($name in @('Invoke-GlobalControls','Confirm-ResumeSqlOff','Invoke-RolloutSchemaStage','Restore-RolloutServer','Get-RolloutSchemaDisposition')) {
    $definition = $runnerAst.Find({ param($node)
        $node -is [System.Management.Automation.Language.FunctionDefinitionAst] -and $node.Name -ceq $name
    }, $false)
    . ([scriptblock]::Create($definition.Extent.Text))
}
$files = Join-Path $PSScriptRoot 'tenant-settings'
$script:rolloutOperation = 'Test'
$productVersion = 'A1' * 8
$policyDigest = 'B2' * 32
$sqlEvents = [Collections.Generic.List[string]]::new()
function Read-Checkpoint([string]$Name) {
    Assert-Equal 'original-sql' $Name 'Quiesce must start from the captured snapshot.'
    @{Enabled=$capturedEnabled;ProductVersion=$productVersion;PolicyDigest=$policyDigest}
}
function Write-Checkpoint([string]$Name, $Value) { $sqlEvents.Add("$Name/$($Value.Enabled)") }
function Invoke-RolloutSql([string]$Sql, $Parameters) {
    Assert-Equal $productVersion ([Convert]::ToHexString($Parameters.ExpectedVersion[2])) 'Pin the captured rowversion.'
    Assert-Equal $policyDigest ([Convert]::ToHexString($Parameters.ExpectedPolicyDigest[2])) 'Pin the tenant policy digest.'
    $from = $Parameters.FromEnabled[2]
    $to = $Parameters.ToEnabled[2]
    if ($to -eq [DBNull]::Value) {
        Assert-Equal ([DBNull]::Value) $from 'Observe actual uniform state without an expected ON/OFF value.'
        $sqlEvents.Add('read')
        if ($mixed) { throw 'PRODUCTION_SQL_STAGE_FAILED_RECONCILE_BEFORE_RETRY' }
        $enabled = $observedEnabled -ceq 'true'
    } else {
        Assert-Equal $true $from 'Transition only from observed ON.'
        Assert-Equal $false $to 'Quiesce must only transition to OFF.'
        $sqlEvents.Add('write')
        $enabled = $false
    }
    @{Enabled=$enabled;ProductVersion=[Convert]::FromHexString($productVersion);PolicyDigest=[Convert]::FromHexString($policyDigest)}
}

$mixed = $false
$capturedEnabled = $observedEnabled = 'false'
$null = Confirm-ResumeSqlOff
Assert-Equal 'read,sql-off/false' ($sqlEvents -join ',') 'Verified OFF must skip the SQL write and intent.'
$sqlEvents.Clear()
$capturedEnabled = $observedEnabled = 'true'
$null = Confirm-ResumeSqlOff
Assert-Equal 'read,sql-off-intent/true,write,sql-off/false' ($sqlEvents -join ',') 'Observed ON requires the recorded intent before the audited transition.'
$sqlEvents.Clear()
$observedEnabled = 'false'
Assert-Refused { Confirm-ResumeSqlOff } 'CONTROL_CONCURRENT_DRIFT'
Assert-Equal 'read' ($sqlEvents -join ',') 'State drift must refuse a SQL write.'
$sqlEvents.Clear()
$mixed = $true
Assert-Refused { Confirm-ResumeSqlOff } 'PRODUCTION_SQL_STAGE_FAILED_RECONCILE_BEFORE_RETRY'
Assert-Equal 'read' ($sqlEvents -join ',') 'A mixed or failed read must refuse a SQL write.'
Assert-Refused { Invoke-GlobalControls $null $false } 'CONTROL_WRITE_REQUIRES_OBSERVED_STATE'

. (Join-Path $PSScriptRoot 'ProductionStandingAdapters.ps1')
$offOffsets = @{}
$activationOffsets = @{}
$script:observations = 0
function Start-Sleep([int]$Seconds) {}
function Get-PilotWorker($Offsets) {
    $script:observations++
    if ($script:observations -eq 1) { return @{Started=0;Ready=0;Disabled=0;Fatal=1} }
    return @{Started=1;Ready=1;Disabled=1;Fatal=1}
}
function Assert-PilotOrdinaryHealth { if ($script:observations -eq 1) { throw 'ORDINARY_API_HEALTH_FAILED' } }
function Assert-PilotOffHttp { Assert-PilotOrdinaryHealth }
function Invoke-PilotHttp([string]$Path,[string]$Method,$Body) {
    if ($Path -ceq '/mcp') { return @{Status=401;Cookie=$false} }
    return @{Status=200;Json=@{issuer='https://api.myshale.com/oauth/mcp'}}
}
Assert-Refused { Wait-PilotBoot $false -FailOnFatal } 'REVIEWED_SERVER_STARTUP_FAILED'
foreach ($enabled in @($false,$true)) {
    $script:observations = 0
    Wait-PilotBoot $enabled -AllowWarmup
    Assert-Equal 2 $script:observations 'Wait for successful Azure warm-up after a transient fatal marker.'
    Assert-Equal 'VERIFIED' $lastBootDiagnostic.Code 'Warm-up still requires fresh startup, health and readiness/OFF evidence.'
}
'PASS Tenant Settings projections, pointer guards, SQL resume decisions, warm-up and script syntax'

$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
. (Join-Path $files 'Invoke-NativeAttestation.ps1')
$privateSentinel = 'OFFLINE_PRIVATE_SENTINEL'
try { throw [IO.IOException]::new($privateSentinel) } catch {
    $report = Format-TenantSettingsFailure $root 'Schema' 'CheckpointRead/plan' $_
    Assert-Equal 'SHALE_MCP_SETTINGS_FAILURE stage=Schema operation=CheckpointRead/plan category=IO source=Unavailable' $report 'Include only the operation, category and safe script location.'
}
try {
    try { throw [Security.Cryptography.CryptographicException]::new($privateSentinel) }
    catch { throw [InvalidOperationException]::new($privateSentinel, $_.Exception) }
} catch {
    $report = Format-TenantSettingsFailure $root 'Schema' 'CheckpointRead/plan' $_
    if ($report -cnotmatch 'category=Cryptography' -or $report.Contains($privateSentinel)) { throw 'DPAPI diagnostics lost their category or leaked exception data.' }
}
try { Get-TenantSettingsResumeJar $privateSentinel } catch {
    $report = Format-TenantSettingsFailure $root 'Schema' 'SchemaDeployedArtifactReadback' $_
    if ($report -cnotmatch 'source=TenantSettingsRollout[.]ps1:[1-9][0-9]*$' -or $report.Contains($root)) {
        throw 'The report must identify only the allowlisted source basename and line number.'
    }
}
try { throw $privateSentinel } catch {
    $report = Format-TenantSettingsFailure $root 'Attest' 'NativeVerifierResult' $_
    if ($report.Contains($privateSentinel)) { throw 'A token-shaped exception message leaked.' }
}

& {
    function Invoke-RolloutSql([string]$Sql) {
        if ($Sql -cnotmatch "AiSchemaV1'.*?'Shared'" -or $Sql -cnotmatch "AiCapabilityV1'.*?'Shared'" -or
            $Sql -cnotmatch "Settings module or grant drift" -or $Sql -cmatch '(?im)^\s*(?:CREATE|ALTER|DROP|GRANT|UPDATE|DELETE)\s') {
            throw 'Catalog reconciliation must use shared locks and the exact verifier without persistent writes.'
        }
        return $fixtureRows
    }
    foreach ($expected in @('ABSENT','INSTALLED')) {
        $fixtureRows = @(@{Disposition=$expected})
        Assert-Equal $expected (Get-RolloutSchemaDisposition) 'Only one exact catalog disposition is accepted.'
    }
    foreach ($fixtureRows in @(@(),@(@{Disposition='PARTIAL'}),@(@{Disposition='ABSENT'},@{Disposition='INSTALLED'}))) {
        Assert-Refused { Get-RolloutSchemaDisposition } 'SCHEMA_CATALOG_READBACK_REQUIRED'
    }
}

$Stage = 'Schema'
$baselineOff = 'resume-app-off'
$plan = @{CandidateSHA256='A' * 64}
$sqlRoot = Join-Path $root 'docs/sql/ai-integration'
$schemaEvents = [Collections.Generic.List[string]]::new()
function Assert-NewCheckpoint([string]$Name) { $schemaEvents.Add("new/$Name") }
function Assert-SchemaBaseline { $schemaEvents.Add('off/artifact/settings/sql') }
function Get-RolloutSchemaDisposition {
    $schemaEvents.Add('catalog')
    return $disposition
}
function Read-Checkpoint([string]$Name) { $schemaEvents.Add("read/$Name"); return @{} }
function Write-Checkpoint([string]$Name, $Value) { $schemaEvents.Add("write/$Name/$($Value.Result)") }
function Invoke-TenantSettingsNativeAttestation($Root,$State,$Jar,$Hash,$Settings,[string]$Stage) {
    $schemaEvents.Add('native18')
    if ($nativeFailure) { throw 'NATIVE_VERIFIER_DID_NOT_ATTEST' }
}
function Invoke-RolloutSql($Sql) {
    if ($Sql -cnotmatch 'CREATE ROLE AiTenantPolicySettingsRoleV1') { throw 'Expected the existing installer.' }
    $schemaEvents.Add('install')
}
$state = 'unused-state'
$serverJar = 'unused-jar'
$nativeFailure = $false
$ConfirmInstalledSchema = $false
$disposition = 'ABSENT'
Invoke-RolloutSchemaStage
Assert-Equal 'new/schema,off/artifact/settings/sql,catalog,read/resume-app-off,native18,off/artifact/settings/sql,install,write/schema/INSTALLED' ($schemaEvents -join ',') 'Install only after all pre-install and readback gates.'
$schemaEvents.Clear()
$disposition = 'INSTALLED'
Assert-Refused { Invoke-RolloutSchemaStage } 'SCHEMA_ABSENT_REQUIRED'
Assert-Equal 'new/schema,off/artifact/settings/sql,catalog' ($schemaEvents -join ',') 'An existing catalog must block ordinary Schema before it can run the installer.'
$schemaEvents.Clear()
$ConfirmInstalledSchema = $true
Invoke-RolloutSchemaStage
Assert-Equal 'new/schema,off/artifact/settings/sql,catalog,read/resume-app-off,native18,off/artifact/settings/sql,catalog,write/schema/INSTALLED' ($schemaEvents -join ',') 'A separately confirmed installation still requires native attestation and a second exact catalog read.'
$schemaEvents.Clear()
$nativeFailure = $true
Assert-Refused { Invoke-RolloutSchemaStage } 'NATIVE_VERIFIER_DID_NOT_ATTEST'
Assert-Equal 'new/schema,off/artifact/settings/sql,catalog,read/resume-app-off,native18' ($schemaEvents -join ',') 'A failed native attestation must block DDL and the checkpoint even after catalog reconciliation.'
$ConfirmInstalledSchema = $true
$disposition = 'ABSENT'
Assert-Refused { Invoke-RolloutSchemaStage } 'SCHEMA_INSTALLED_REQUIRED'
'PASS sanitized failures and Schema retry decisions'

& {
    $resume = $true
    $plan = @{CandidateStartup='candidate';OriginalStartup='original';OriginalSHA256='original-hash'}
    $script:offOffsets = @{}
    $script:fixtureStartup = 'candidate'
    function Invoke-GlobalControls($From) { Assert-Equal $false $From 'Restore requires SQL OFF.' }
    function Get-ApiStartup { return $script:fixtureStartup }
    function Get-DeployedJarHash($Name) { return 'original-hash' }
    function Assert-Candidate($Startup) { Assert-Equal 'candidate' $Startup 'Restore must confirm the running candidate.' }
    function Assert-Original { Assert-Equal 'original' $script:fixtureStartup 'Restore must read back the original startup.' }
    function Get-PilotSettings { return @{Flag='false'} }
    function Get-SettingsFingerprint($Settings) { return $Settings.Flag }
    function Read-Checkpoint($Name) { return @{Flag='false'} }
    function Assert-SettingsMatch($Settings) { Assert-Equal 'false' $Settings.Flag 'Restore requires known OFF settings.' }
    function Assert-RolloutOffHttp {}
    function Get-PilotWorker($Offsets,[switch]$CaptureOnly) {
        if (-not $CaptureOnly) { throw 'Expected to capture offsets before restoring the pointer.' }
        return @{Offsets=@{TestOffset=42}}
    }
    function Set-ApiStartup($Before,$After) { $script:fixtureStartup = $After }
    function Wait-PilotBoot([bool]$Enabled,[switch]$AllowWarmup) {
        Assert-Equal $false $Enabled 'Wait for OFF evidence.'
        Assert-Equal 42 $script:offOffsets['TestOffset'] 'Restore must pass the just-captured offsets to boot verification.'
    }
    Restore-RolloutServer
}
'PASS RestoreServer requires fresh worker evidence after pointer restore'

$fixture = Join-Path ([IO.Path]::GetTempPath()) ('shale rollout test ' + [guid]::NewGuid().ToString('N'))
$null = New-Item -ItemType Directory -Path $fixture
try {
    if ($IsWindows) {
        . (Join-Path $PSScriptRoot 'ProductionDormantConfiguration.ps1')
        $backup = Join-Path $fixture 'checkpoint.dpapi.json'
        $null = Save-DormantSettingsBackup @{Value=$privateSentinel} $backup 'fixture/plan'
        $decoded = Read-DormantSettingsBackup $backup 'fixture/plan'
        Assert-Equal $privateSentinel $decoded['Value'] 'CurrentUser DPAPI must round-trip the bound test checkpoint.'
        Assert-Refused { Read-DormantSettingsBackup $backup 'fixture/schema' } 'SETTINGS_BACKUP_BINDING_REFUSED'
        if ([IO.File]::ReadAllText($backup).Contains($privateSentinel)) { throw 'The DPAPI checkpoint contains plaintext.' }
    }

    git -C $fixture init --quiet
    $null = New-Item -ItemType Directory -Path (Join-Path $fixture 'build/production-mcp')
    Set-Content -LiteralPath (Join-Path $fixture 'build/production-mcp/Start-TenantSettingsRollout.ps1') -Value 'base'
    git -C $fixture add .
    git -C $fixture -c user.name=Fixture -c user.email=fixture@example.invalid commit --quiet -m base
    $captured = git -C $fixture rev-parse HEAD
    $plan = @{Source=$captured; Mode='Resume'}
    Assert-TenantSettingsRolloutSource $fixture $plan $captured ''
    Set-Content -LiteralPath (Join-Path $fixture 'build/production-mcp/Start-TenantSettingsRollout.ps1') -Value 'correction'
    git -C $fixture add .
    git -C $fixture -c user.name=Fixture -c user.email=fixture@example.invalid commit --quiet -m correction
    $correction = git -C $fixture rev-parse HEAD
    Assert-Refused { Assert-TenantSettingsRolloutSource $fixture $plan $correction '' } 'ROLLOUT_SOURCE_DRIFT'
    Assert-TenantSettingsRolloutSource $fixture $plan $correction $correction
    Assert-Refused { Assert-TenantSettingsRolloutSource $fixture @{Source=$captured} $correction $correction } 'ROLLOUT_SOURCE_DRIFT'
    Set-Content -LiteralPath (Join-Path $fixture 'unapproved.sql') -Value 'fixture'
    git -C $fixture add .
    git -C $fixture -c user.name=Fixture -c user.email=fixture@example.invalid commit --quiet -m unapproved
    $unapproved = git -C $fixture rev-parse HEAD
    Assert-Refused { Assert-TenantSettingsRolloutSource $fixture $plan $unapproved $unapproved } 'ROLLOUT_SOURCE_DRIFT'
    Assert-Refused { Assert-TenantSettingsRolloutSource $fixture @{Source=$unapproved;Mode='Resume'} $correction $correction } 'ROLLOUT_SOURCE_DRIFT'

    & {
        function Get-Command([string]$Name, $CommandType) {
            Assert-Equal 'Application' $CommandType 'Resolve direct native applications.'
            $expectedName = if ($IsWindows) { 'java.exe' } else { 'java' }
            Assert-Equal $expectedName $Name 'Use the native Windows executable to avoid command wrappers.'
            [pscustomobject]@{Source='first path'}
            [pscustomobject]@{Source='second path'}
        }
        Assert-Equal 'first path' (Get-TenantSettingsJavaTool 'java') 'More than one PATH match must still resolve to a single executable.'
    }
    $source = Join-Path $fixture 'InputProbe.java'
    @'
class InputProbe {
    public static void main(String[] args) throws Exception {
        byte[] expected = "PRIVATE_INPUT".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] actual = System.in.readNBytes(expected.length);
        if (!java.util.Arrays.equals(expected, actual)
                || System.getenv("SHALE_NATIVE_FIXTURE_SECRET") != null
                || args.length != 1 || !args[0].equals("argument with spaces")) System.exit(1);
        System.out.print("PASS");
    }
}
'@ | Set-Content -LiteralPath $source
    $env:SHALE_NATIVE_FIXTURE_SECRET = $privateSentinel
    $info = New-TenantSettingsJavaProcess (Get-TenantSettingsJavaTool 'java') $fixture @($source,'argument with spaces') -PrivateInput
    Remove-Item Env:\SHALE_NATIVE_FIXTURE_SECRET
    $process = [Diagnostics.Process]::Start($info)
    try {
        $process.StandardInput.WriteLine('PRIVATE_INPUT')
        $process.StandardInput.Close()
        $out = $process.StandardOutput.ReadToEndAsync()
        $err = $process.StandardError.ReadToEndAsync()
        if (-not $process.WaitForExit(30000)) { throw 'Local Java input probe timed out.' }
        Assert-Equal 0 $process.ExitCode 'Java must receive a BOM-free prelude, one spaced argument and no inherited secret.'
        Assert-Equal 'PASS' $out.GetAwaiter().GetResult() 'Only the fixture success marker should be present.'
        Assert-Equal '' $err.GetAwaiter().GetResult() 'The clean environment must suppress injected JVM options.'
    } finally {
        if (-not $process.HasExited) { $process.Kill($true) }
        $process.Dispose()
    }
} finally {
    Remove-Item -LiteralPath $fixture -Recurse -Force
}
'PASS reviewed source continuation and native Java launch with private input'
