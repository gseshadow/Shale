#Requires -Version 7.5
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'ProductionStanding.ps1')
. (Join-Path $PSScriptRoot 'TenantSettingsRollout.ps1')
. (Join-Path $PSScriptRoot 'ProductionDormantConfiguration.ps1')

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

# Isolate these helper contracts. The operator fixture below also invokes the stage entry point.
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
    Assert-TenantSettingsRolloutSource (Get-TenantSettingsGit) $fixture $plan $captured ''
    Set-Content -LiteralPath (Join-Path $fixture 'build/production-mcp/Start-TenantSettingsRollout.ps1') -Value 'correction'
    git -C $fixture add .
    git -C $fixture -c user.name=Fixture -c user.email=fixture@example.invalid commit --quiet -m correction
    $correction = git -C $fixture rev-parse HEAD
    Assert-Refused { Assert-TenantSettingsRolloutSource (Get-TenantSettingsGit) $fixture $plan $correction '' } 'ROLLOUT_SOURCE_DRIFT'
    Assert-TenantSettingsRolloutSource (Get-TenantSettingsGit) $fixture $plan $correction $correction
    Assert-Refused { Assert-TenantSettingsRolloutSource (Get-TenantSettingsGit) $fixture @{Source=$captured} $correction $correction } 'ROLLOUT_SOURCE_DRIFT'
    Set-Content -LiteralPath (Join-Path $fixture 'unapproved.sql') -Value 'fixture'
    git -C $fixture add .
    git -C $fixture -c user.name=Fixture -c user.email=fixture@example.invalid commit --quiet -m unapproved
    $unapproved = git -C $fixture rev-parse HEAD
    Assert-Refused { Assert-TenantSettingsRolloutSource (Get-TenantSettingsGit) $fixture $plan $unapproved $unapproved } 'ROLLOUT_SOURCE_DRIFT'
    Assert-Refused { Assert-TenantSettingsRolloutSource (Get-TenantSettingsGit) $fixture @{Source=$unapproved;Mode='Resume'} $correction $correction } 'ROLLOUT_SOURCE_DRIFT'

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

# Exercise the process outcomes without relying on a platform-specific fake git executable.
& {
    function Invoke-TenantSettingsGit([string]$Git, [string]$Root, [string[]]$Arguments) {
        switch ($Arguments[1]) {
            '--show-toplevel' { return $responses.Root }
            '--verify' { return $responses.Head }
            '--porcelain' { return $responses.Status }
            default { throw 'Unexpected checkout Git arguments' }
        }
    }
    foreach ($case in @(
        @{At='Root'; Code=128; Output='PRIVATE_GIT_OUTPUT'; Reason='GIT_ROOT_COMMAND_FAILED'}
        @{At='Root'; Code=0; Output=(Split-Path $root -Parent); Reason='GIT_ROOT_MISMATCH'}
        @{At='Head'; Code=128; Output='PRIVATE_GIT_OUTPUT'; Reason='GIT_HEAD_COMMAND_FAILED'}
        @{At='Head'; Code=0; Output="`n"; Reason='GIT_HEAD_EMPTY'}
        @{At='Head'; Code=0; Output=(('a' * 40) + "`nPRIVATE_GIT_OUTPUT`n"); Reason='GIT_HEAD_INVALID'}
        @{At='Status'; Code=128; Output='PRIVATE_GIT_OUTPUT'; Reason='GIT_STATUS_COMMAND_FAILED'}
        @{At='Status'; Code=0; Output=" M PRIVATE_GIT_OUTPUT`n"; Reason='GIT_TRACKED_CHANGES'}
    )) {
        $responses = @{
            Root=@{ExitCode=0; Output="$root`n"}
            Head=@{ExitCode=0; Output=(('a' * 40) + "`n")}
            Status=@{ExitCode=0; Output=''}
        }
        $responses[$case.At] = @{ExitCode=$case.Code; Output=$case.Output}
        try { $null = Get-TenantSettingsCheckout 'unused' $root -RequireClean }
        catch {
            Assert-Equal $case.Reason $_.Exception.Message 'Checkout failure must identify its specific condition.'
            $diagnostic = Format-TenantSettingsFailure $root 'ReconcileSchema' 'OperatorPreflight' $_
            if ($diagnostic -cnotlike "*gate=REVIEWED_CLEAN_CHECKOUT_REQUIRED reason=$($case.Reason)" -or
                $diagnostic.Contains('PRIVATE_GIT_OUTPUT') -or $diagnostic.Contains($root)) {
                throw 'Checkout diagnostics must include the allowlisted reason and exclude private data.'
            }
            continue
        }
        throw "Checkout accepted failure fixture $($case.Reason)"
    }
}

# Run the script file normally in a real temporary checkout. Replace only the named I/O
# boundaries in the copies. Keep the runner's stage dispatch, helpers, path and source checks,
# approval, local locks, checkpoint ordering, settings projections, and boot decisions.
function New-OperatorFixtureFile([string]$Relative, [string]$Mocks) {
    $inputPath = Join-Path $root $Relative
    $targetPath = Join-Path $operatorRoot $Relative
    $null = [IO.Directory]::CreateDirectory((Split-Path -Parent $targetPath))
    $source = [IO.File]::ReadAllText($inputPath)
    if ($Mocks) {
        $nodes = [Management.Automation.Language.Parser]::ParseInput($source, [ref]$null, [ref]$null)
        $mockNodes = [Management.Automation.Language.Parser]::ParseInput($Mocks, [ref]$null, [ref]$null)
        $mockFunctions = $mockNodes.FindAll({ $args[0] -is [Management.Automation.Language.FunctionDefinitionAst] }, $false)
        foreach ($mock in $mockFunctions) {
            $definition = $nodes.Find({ $args[0] -is [Management.Automation.Language.FunctionDefinitionAst] -and
                $args[0].Name -ceq $mock.Name }, $false)
            if (-not $definition) { throw "Operator fixture boundary missing: $($mock.Name)" }
        }
        $replacements = $nodes.FindAll({ $args[0] -is [Management.Automation.Language.FunctionDefinitionAst] -and
            $args[0].Name -cin $mockFunctions.Name }, $false)
        foreach ($definition in ($replacements | Sort-Object { $_.Extent.StartOffset } -Descending)) {
            $replacement = $mockFunctions | Where-Object Name -CEQ $definition.Name
            $source = $source.Remove($definition.Extent.StartOffset, $definition.Extent.Text.Length).
                Insert($definition.Extent.StartOffset, $replacement.Extent.Text)
        }
    }
    if ($Relative -ceq 'build/production-mcp/Start-TenantSettingsRollout.ps1' -and -not $IsWindows) {
        # DPAPI/ACL are mocked independently. Keep the state-directory side of the platform gate.
        $platformGuard = 'if (-not $IsWindows -or -not $StateDirectory)'
        if (-not $source.Contains($platformGuard)) { throw 'Operator fixture platform guard changed.' }
        $source = $source.Replace($platformGuard, 'if (-not $StateDirectory)')
    }
    [IO.File]::WriteAllText($targetPath, $source)
}

$operatorRoot = Join-Path ([IO.Path]::GetTempPath()) ('Shale operator [fixture] ' + [guid]::NewGuid().ToString('N'))
$operatorRunner = Join-Path $operatorRoot 'build/production-mcp/Start-TenantSettingsRollout.ps1'
$operatorState = Join-Path $operatorRoot ('work/mcp-settings-' + ('a' * 32))
$null = [IO.Directory]::CreateDirectory($operatorState)
try {
    New-OperatorFixtureFile 'build/production-mcp/Start-TenantSettingsRollout.ps1' @'
function Invoke-PrivateConfigurationApi([string]$Method, [string]$Uri, $Body) {
    switch -Exact ("$Method $Uri") {
        "GET ${arm}?api-version=2024-11-01" {
            return @{id=$appId; properties=@{state='Running'; httpsOnly=$true; clientAffinityEnabled=$false}}
        }
        "GET $arm/config/web?api-version=2024-11-01" {
            return @{properties=@{numberOfWorkers=1; linuxFxVersion='JAVA|21-java21'; appCommandLine=$operatorModel.Startup}}
        }
        "PATCH $arm/config/web?api-version=2024-11-01" {
            $operatorModel.Events.Add('app/startup')
            $operatorModel.Startup = $Body.properties.appCommandLine
            return
        }
        "POST $arm/restart?api-version=2024-11-01" {
            $operatorModel.Events.Add('app/restart')
            return
        }
        "POST $arm/config/appsettings/list?api-version=2024-11-01" {
            return @{properties=(Copy-TenantSettingsAppSettings $operatorModel.Settings)}
        }
        "PUT $arm/config/appsettings?api-version=2024-11-01" {
            $operatorModel.Events.Add("app/settings/$($Body.properties['SHALE_AI_ENABLED'])")
            $operatorModel.Settings = Copy-TenantSettingsAppSettings $Body.properties
            return
        }
        "POST $scm/api/command" {
            if ($Body.command -cmatch '^sha256sum /home/site/wwwroot/(.+)$') {
                $name = $Matches[1]
                return @{ExitCode=0; Output=($operatorModel.Artifacts[$name].ToLowerInvariant() + "  /home/site/wwwroot/$name")}
            }
            if ($Body.command -clike 'python3 -c *') {
                $enabled = $operatorModel.Settings['SHALE_AI_ENABLED'] -ceq 'true'
                $projection = @{Offsets=@{fixture=@{Size=128; Prefix=('a' * 64)}}; Started=1
                    Ready=[int]$enabled; Disabled=[int](-not $enabled); Fatal=0}
                return @{ExitCode=0; Output=($projection | ConvertTo-Json -Depth 4 -Compress)}
            }
        }
    }
    throw 'UNEXPECTED_FIXTURE_AZURE_OPERATION'
}
function Invoke-RolloutSql([string]$Sql, $Parameters = @{}) {
    if ($Parameters.ContainsKey('ToEnabled')) {
        $from = $Parameters.FromEnabled[2]
        $to = $Parameters.ToEnabled[2]
        if ($from -is [bool] -and $from -ne $operatorModel.SqlEnabled) { throw 'FIXTURE_SQL_STATE_DRIFT' }
        $expected = $Parameters.ExpectedVersion[2]
        if ($expected -is [byte[]] -and [Convert]::ToHexString($expected) -cne $operatorModel.Version) {
            throw 'FIXTURE_SQL_VERSION_DRIFT'
        }
        $digest = $Parameters.ExpectedPolicyDigest[2]
        if ($digest -is [byte[]] -and [Convert]::ToHexString($digest) -cne $operatorModel.Digest) {
            throw 'FIXTURE_SQL_POLICY_DRIFT'
        }
        if ($to -is [bool]) {
            $operatorModel.Events.Add("sql/$($to.ToString().ToLowerInvariant())")
            $operatorModel.SqlEnabled = $to
            $operatorModel.Version = [guid]::NewGuid().ToString('N').Substring(0,16).ToUpperInvariant()
            if ($operatorModel.LoseSqlAcknowledgement -and $to) { throw 'PRIVATE_FIXTURE_LOST_ACKNOWLEDGEMENT' }
        }
        $enabled = $operatorModel.SqlEnabled -and -not ($to -is [bool] -and $to -and $operatorModel.WrongSqlReadback)
        return @{Enabled=$enabled; ProductVersion=[Convert]::FromHexString($operatorModel.Version)
            PolicyDigest=[Convert]::FromHexString($operatorModel.Digest)}
    }
    if ($Parameters.ContainsKey('SettingsPassword')) {
        if ($operatorModel.Catalog -cne 'INSTALLED' -or $Sql.Contains('/* SETTINGS_CATALOG_VERIFICATION */') -or
            $Parameters.SettingsPassword[2] -cnotmatch '^A!a1[A-Za-z0-9+/]{64}$') { throw 'FIXTURE_IDENTITY_PRECONDITION' }
        $operatorModel.Events.Add('sql/identity')
        return
    }
    if ($Sql.Contains("SELECT 'ABSENT' AS Disposition")) {
        $operatorModel.Events.Add("sql/catalog/$($operatorModel.Catalog)")
        return @{Disposition=$operatorModel.Catalog}
    }
    if ($Stage -ceq 'Schema' -and $operatorModel.Catalog -ceq 'ABSENT') {
        $operatorModel.Events.Add('sql/schema')
        $operatorModel.Catalog = 'INSTALLED'
        return
    }
    throw 'UNEXPECTED_FIXTURE_SQL_OPERATION'
}
'@
    New-OperatorFixtureFile 'build/production-mcp/ProductionStandingAdapters.ps1' @'
function Invoke-PilotHttp([string]$Path, [string]$Method='GET', $Body=$null, [string]$Token=$null) {
    if ($Path -cin @('/api/health','/api/health/db')) { return @{Status=200; Cookie=$false} }
    if ($operatorModel.Settings['SHALE_AI_ENABLED'] -ceq 'false') { return @{Status=404; Cookie=$false} }
    switch -CaseSensitive ($Path) {
        '/mcp' { return @{Status=401; Cookie=$false} }
        '/.well-known/oauth-authorization-server/oauth/mcp' {
            return @{Status=200; Cookie=$false; Json=@{issuer="$origin/oauth/mcp"}}
        }
        '/.well-known/oauth-protected-resource/mcp' {
            return @{Status=200; Cookie=$operatorModel.FailDiscovery
                Json=@{resource="$origin/mcp"; authorization_servers=@("$origin/oauth/mcp")}}
        }
        default { throw 'UNEXPECTED_FIXTURE_HTTP_OPERATION' }
    }
}
'@
    New-OperatorFixtureFile 'build/azure-mcp-acceptance/HermesProcess.ps1' @'
function Invoke-HermesAzureRaw([string[]]$Arguments) {
    if ($Arguments[0] -cne 'account' -or $Arguments[1] -cne 'get-access-token') { throw 'UNEXPECTED_FIXTURE_AZURE_AUTH' }
    $operatorModel.Events.Add('azure/auth')
    return 'fixture-token'
}
'@
    New-OperatorFixtureFile 'build/production-mcp/ProductionDormantConfiguration.ps1' @'
function Save-DormantSettingsBackup($Current, [string]$Path, [string]$Binding) {
    $checkpoint = [IO.Path]::GetFileName($Path).Replace('.dpapi.json','')
    $operatorModel.Events.Add("checkpoint/$checkpoint")
    if ($checkpoint -ceq $operatorModel.FailCheckpoint) { throw 'PRIVATE_FIXTURE_CHECKPOINT_ERROR' }
    Save-OperatorCheckpoint $Current $Path $Binding
}
function Read-DormantSettingsBackup([string]$Path, [string]$Binding) {
    $saved = $operatorModel.Checkpoints[$Path]
    if ($null -eq $saved -or $saved.Binding -cne $Binding) { throw 'SETTINGS_BACKUP_BINDING_REFUSED' }
    return Copy-TenantSettingsAppSettings $saved.Values
}
'@
    New-OperatorFixtureFile 'build/production-mcp/tenant-settings/Invoke-NativeAttestation.ps1' @'
function Invoke-TenantSettingsNativeAttestation([string]$Root, [string]$State, [string]$Jar, [string]$SHA256,
        $Settings, [switch]$WithSettings, [string]$Stage) {
    if ($Root -cne $operatorRoot -or $State -cne $operatorState -or $Jar -cne $operatorJar -or
        (Get-FileHash -LiteralPath $Jar).Hash -cne $SHA256 -or
        (Get-SettingsFingerprint $Settings) -cne (Get-SettingsFingerprint $operatorModel.Settings)) {
        throw 'FIXTURE_ATTESTATION_INPUT_DRIFT'
    }
    $operatorModel.Events.Add("native/$Stage/$([bool]$WithSettings)")
    if ($operatorModel.FailAttestation) { throw 'NATIVE_VERIFIER_DID_NOT_ATTEST' }
}
'@
    foreach ($relative in @(
        'build/production-mcp/ProductionStanding.ps1'
        'build/production-mcp/RememberedSchema.ps1'
        'build/production-mcp/TenantSettingsRollout.ps1'
        'build/production-mcp/tenant-settings/install-identity.sql'
        'build/production-mcp/tenant-settings/controls.sql'
        'docs/sql/ai-integration/tenant-policy-settings-v1.sql'
        'docs/sql/ai-integration/until-revoked-mcp-v1-verify.sql'
        'shale-data/src/main/resources/ai/tenant-policy-settings-v1-verify.sql'
    )) { New-OperatorFixtureFile $relative }

    $operatorGit = Get-TenantSettingsGit
    function Invoke-OperatorFixtureGit([string[]]$Arguments) {
        $result = Invoke-TenantSettingsGit $operatorGit $operatorRoot $Arguments
        if ($result.ExitCode -ne 0) { throw "Fixture Git failed: $($Arguments[0])" }
        return $result.Output.TrimEnd("`r","`n")
    }
    $null = Invoke-OperatorFixtureGit @('init','--quiet','--object-format=sha1')
    $null = Invoke-OperatorFixtureGit @('add','build','docs','shale-data')
    $commitArgs = @('-c','user.name=Fixture','-c','user.email=fixture@example.invalid','-c','commit.gpgSign=false','commit','--quiet','-m')
    $null = Invoke-OperatorFixtureGit ($commitArgs + 'captured')
    $operatorCaptured = Invoke-OperatorFixtureGit @('rev-parse','HEAD')
    [IO.File]::AppendAllText($operatorRunner, "`n# Reviewed fixture continuation`n")
    $null = Invoke-OperatorFixtureGit @('add','build/production-mcp/Start-TenantSettingsRollout.ps1')
    $null = Invoke-OperatorFixtureGit ($commitArgs + 'reviewed continuation')
    $operatorReviewed = Invoke-OperatorFixtureGit @('rev-parse','HEAD')

    $operatorJar = Join-Path $operatorState 'synthetic.jar'
    [IO.File]::WriteAllText($operatorJar, 'offline artifact fixture')
    $jarHash = (Get-FileHash -LiteralPath $operatorJar).Hash
    $oldName = 'shale-prior.jar'
    $newName = 'shale-candidate.jar'
    $oldStartup = "java -jar /home/site/wwwroot/$oldName"
    $newStartup = "java -jar /home/site/wwwroot/$newName --spring.profiles.active=azure"
    $operatorOriginal = @{}
    foreach ($flag in (Get-ProductionStandingFlags)) { $operatorOriginal[$flag] = 'false' }
    $operatorOriginal['SHALE_APP_PASS'] = 'PRIVATE_FIXTURE_SETTING'
    $operatorResume = Copy-TenantSettingsAppSettings $operatorOriginal
    $operatorResume[(Get-TenantSettingsKeys)[0]] = 'false'

    function Save-OperatorCheckpoint($Values, [string]$Path, [string]$Binding) {
        if ([IO.File]::Exists($Path)) { throw 'FIXTURE_CHECKPOINT_OVERWRITE' }
        # The placeholder is purely for the runner's filesystem checks. Values stay in memory.
        [IO.File]::WriteAllText($Path, 'offline fixture')
        $operatorModel.Checkpoints[$Path] = @{Values=(Copy-TenantSettingsAppSettings $Values); Binding=$Binding}
    }
    function Set-OperatorFixture {
        foreach ($path in @($operatorModel.Checkpoints.Keys)) { [IO.File]::Delete($path) }
        $operatorModel.Checkpoints.Clear()
        $operatorModel.Events.Clear()
        $operatorModel.Settings = Copy-TenantSettingsAppSettings $operatorResume
        $operatorModel.Startup = $newStartup
        $operatorModel.SqlEnabled = $false
        $operatorModel.Version = 'A1' * 8
        $operatorModel.Catalog = 'ABSENT'
        $operatorModel.FailAttestation = $false
        $operatorModel.FailDiscovery = $false
        $operatorModel.LoseSqlAcknowledgement = $false
        $operatorModel.WrongSqlReadback = $false
        $operatorModel.FailCheckpoint = ''
        $capturedBinding = "ShaleTenantSettingsV1|/subscriptions/cd334e90-1e97-4b68-b4e3-80bf7b438546/resourceGroups/Shale/providers/Microsoft.Web/sites/shale-api|$(Split-Path -Leaf $operatorState)"
        $checkpoints = @{
            'plan'=@{Source=$operatorCaptured; Mode='Resume'; OriginalStartup=$oldStartup; OriginalName=$oldName
                OriginalSHA256=$operatorModel.Artifacts[$oldName]; CandidateStartup=$newStartup
                CandidateName=$newName; CandidateSHA256=$jarHash}
            'original-app-off'=$operatorOriginal
            'resume-app-off'=$operatorResume
            'original-sql'=@{Enabled='false'; ProductVersion=$operatorModel.Version; PolicyDigest=$operatorModel.Digest}
        }
        foreach ($name in $checkpoints.Keys) {
            Save-OperatorCheckpoint $checkpoints[$name] (Join-Path $operatorState "$name.dpapi.json") "$capturedBinding|$name"
        }
    }
    function Invoke-OperatorStage([string]$Name, [string]$ExpectedFailure, [switch]$Confirm, [switch]$OmitContinuation) {
        function Read-Host([string]$Prompt, [switch]$AsSecureString) {
            if ($AsSecureString -or $Prompt -cnotlike "Type SHALE_MCP_SETTINGS_$Name *") { throw 'UNEXPECTED_FIXTURE_PROMPT' }
            $operatorModel.Events.Add('operator/approval')
            return "SHALE_MCP_SETTINGS_$Name"
        }
        function Get-Acl([string]$LiteralPath) {
            if ($LiteralPath -cne $operatorState) { throw 'UNEXPECTED_FIXTURE_ACL_PATH' }
            return @{AreAccessRulesProtected=$true}
        }
        function Start-Sleep { throw 'Fixture boot readback did not settle on the first probe.' }
        function git { throw 'PowerShell git function must never be invoked by the rollout.' }
        Set-Alias -Name git -Value gitDisabledForOperatorFixture
        if ($IsWindows) { Set-Alias -Name git.exe -Value gitDisabledForOperatorFixture }
        $LASTEXITCODE = 73
        $PSNativeCommandUseErrorActionPreference = $true
        $parameters = @{ Stage=$Name; StateDirectory=$operatorState; ServerJar=$operatorJar; ConfirmInstalledSchema=$Confirm }
        if (-not $OmitContinuation) { $parameters.ReviewedContinuationCommit = $operatorReviewed }
        $output = [Collections.Generic.List[object]]::new()
        try {
            & $operatorRunner @parameters 3>&1 | ForEach-Object { $output.Add($_) }
        } catch {
            Assert-Equal 'PRODUCTION_STAGE_FAILED_RECONCILE_BEFORE_RETRY' $_.Exception.Message "Operator $Name must fail safely."
            $report = $output -join "`n"
            if (-not $ExpectedFailure -or $report -cnotlike "*$ExpectedFailure*") {
                throw "Unexpected $Name failure. $report"
            }
            if ($report.Contains('PRIVATE_FIXTURE_') -or $report.Contains($operatorRoot)) { throw 'Operator diagnostic exposed private data.' }
            return
        }
        if ($ExpectedFailure -or "SHALE_MCP_SETTINGS_${Name}: VERIFIED" -cnotin $output) {
            throw "Operator $Name returned unexpected result. $($output -join ' ')"
        }
        return $output.ToArray()
    }
    function Assert-OperatorEvents([string[]]$Expected, [string]$Reason) {
        $mutations = @($operatorModel.Events | Where-Object { $_ -clike 'checkpoint/*' -or
            $_ -cin @('sql/true','sql/false','sql/schema','sql/identity') -or $_ -clike 'app/*' -or $_ -clike 'native/*' })
        Assert-Equal ($Expected -join '|') ($mutations -join '|') $Reason
        $operatorModel.Events.Clear()
    }

    $operatorModel = @{Events=[Collections.Generic.List[string]]::new(); Checkpoints=@{}; Digest=('B2' * 32)
        Artifacts=@{$oldName=('9' * 64); $newName=$jarHash}}
    Set-OperatorFixture

    # Run from outside the fixture repository. The untracked rollback files must be allowed.
    Push-Location ([IO.Path]::GetTempPath())
    try {
        $review = & $operatorRunner -Stage Review | Out-String
        if (-not $review.Contains("Review source: $operatorReviewed") -or
            [regex]::Matches($review, '(?m)^Hash\s*:\s*[A-F0-9]{64}\s*$').Count -ne 4) { throw 'Review must emit its pinned SHA and four hashes.' }
        Assert-Equal 0 $operatorModel.Events.Count 'Review must contact no production dependency.'

        Invoke-OperatorStage CaptureResume 'gate=RESUME_REVIEWED_RELEASE_REQUIRED'
        if ($operatorModel.Events.Contains('azure/auth')) { throw 'Unrelated source must block resume capture before Azure authentication.' }
        $operatorModel.Events.Clear()
        Invoke-OperatorStage ReconcileSchema 'gate=ROLLOUT_SOURCE_DRIFT' -OmitContinuation
        if ($operatorModel.Events.Contains('azure/auth')) { throw 'Source drift must fail before Azure authentication.' }
        $operatorModel.Events.Clear()
        [IO.File]::AppendAllText($operatorRunner, "`n# Local tracked change`n")
        Invoke-OperatorStage ReconcileSchema 'reason=GIT_TRACKED_CHANGES'
        Assert-Equal 0 $operatorModel.Events.Count 'Dirty checkout must fail before approval or Azure authentication.'
        $null = Invoke-OperatorFixtureGit @('restore','--','build/production-mcp/Start-TenantSettingsRollout.ps1')

        $null = Invoke-OperatorStage Quiesce
        Assert-OperatorEvents @('checkpoint/sql-off') 'Already-OFF Quiesce must only record its readback.'
        $result = Invoke-OperatorStage ReconcileSchema
        if ('SHALE_MCP_SETTINGS_SCHEMA_CATALOG: ABSENT' -cnotin $result) { throw 'ReconcileSchema must report absent catalog.' }
        Assert-OperatorEvents @() 'ReconcileSchema must be read-only.'
        Invoke-OperatorStage Schema 'gate=SCHEMA_INSTALLED_REQUIRED' -Confirm
        Assert-OperatorEvents @() 'Schema confirmation must refuse an absent catalog.'
        $operatorModel.FailAttestation = $true
        Invoke-OperatorStage Schema 'gate=NATIVE_VERIFIER_DID_NOT_ATTEST'
        Assert-OperatorEvents @('native/Schema/False') 'Native refusal must stop Schema before a SQL write or checkpoint.'
        $operatorModel.FailAttestation = $false
        $operatorModel.FailCheckpoint = 'schema'
        Invoke-OperatorStage Schema 'operation=CheckpointWrite/schema'
        Assert-OperatorEvents @('native/Schema/False','sql/schema','checkpoint/schema') 'Schema must install before recording its checkpoint.'
        $operatorModel.FailCheckpoint = ''
        $result = Invoke-OperatorStage ReconcileSchema
        if ('SHALE_MCP_SETTINGS_SCHEMA_CATALOG: INSTALLED' -cnotin $result) { throw 'ReconcileSchema must discover a committed install after a lost checkpoint.' }
        Assert-OperatorEvents @() 'Installed catalog reconciliation must be read-only.'
        Invoke-OperatorStage Schema 'gate=SCHEMA_ABSENT_REQUIRED'
        Assert-OperatorEvents @() 'Schema must refuse to replay an installed catalog.'
        $null = Invoke-OperatorStage Schema -Confirm
        Assert-OperatorEvents @('native/Schema/False','checkpoint/schema') 'Confirmation must record the existing schema without replaying SQL.'
        $null = Invoke-OperatorStage Identity
        Assert-OperatorEvents @('checkpoint/settings-secret','sql/identity','checkpoint/identity') 'Identity must preserve the secret before provisioning.'
        $null = Invoke-OperatorStage Configure
        Assert-OperatorEvents @('checkpoint/candidate-app-off','app/settings/false','checkpoint/configured') 'Configure must persist the OFF intent before writing settings.'
        $null = Invoke-OperatorStage Attest
        Assert-OperatorEvents @('native/Attest/True','checkpoint/attested') 'Attest must include the Settings identity before recording verification.'

        # Save the pre-activation state and replay independent outcomes without changing prior checkpoints.
        $activationVersion = $operatorModel.Version
        foreach ($fault in @('FailDiscovery','LoseSqlAcknowledgement','WrongSqlReadback','')) {
            if ($fault) { $operatorModel[$fault] = $true }
            switch -CaseSensitive ($fault) {
                'FailDiscovery' { Invoke-OperatorStage Reactivate 'operation=ReactivationDiscoveryReadback' }
                'LoseSqlAcknowledgement' { Invoke-OperatorStage Reactivate 'operation=GlobalControlsTransition' }
                'WrongSqlReadback' { Invoke-OperatorStage Reactivate 'gate=CONTROL_READBACK_REQUIRED' }
                '' { $null = Invoke-OperatorStage Reactivate }
            }
            if ($fault -ceq 'FailDiscovery') {
                Assert-OperatorEvents @('checkpoint/candidate-app-on','checkpoint/sql-on-intent','sql/true','checkpoint/sql-on',
                    'app/settings/true','sql/false','checkpoint/sql-recovered-off','app/settings/false') 'Discovery failure must recover both planes to OFF.'
            } elseif ($fault) {
                Assert-OperatorEvents @('checkpoint/candidate-app-on','checkpoint/sql-on-intent','sql/true',
                    'sql/false','checkpoint/sql-recovered-off') 'An unconfirmed SQL ON must be fenced before any app ON write.'
            } else {
                Assert-OperatorEvents @('checkpoint/candidate-app-on','checkpoint/sql-on-intent','sql/true','checkpoint/sql-on',
                    'app/settings/true','checkpoint/reactivated') 'Reactivation must order SQL, app and verified checkpoint.'
            }

            $null = Invoke-OperatorStage RecoverOff
            if ($fault) { Assert-OperatorEvents @() 'Recovery after automatic OFF must only recheck.' }
            else { Assert-OperatorEvents @('sql/false','checkpoint/sql-recovered-off','app/settings/false') 'Explicit recovery must fence and restore application OFF.' }
            Assert-Equal $false $operatorModel.SqlEnabled 'Recovery must verify SQL OFF.'
            Assert-Equal 'false' $operatorModel.Settings['SHALE_AI_ENABLED'] 'Recovery must verify application OFF.'
            if ($fault) {
                $operatorModel[$fault] = $false
                foreach ($name in @('candidate-app-on','sql-on-intent','sql-on','sql-recovered-off')) {
                    $path = Join-Path $operatorState "$name.dpapi.json"
                    [IO.File]::Delete($path)
                    $operatorModel.Checkpoints.Remove($path)
                }
                $operatorModel.Version = $activationVersion
            }
        }

        $null = Invoke-OperatorStage RestoreServer
        Assert-OperatorEvents @('app/startup','app/settings/false') 'RestoreServer must restore the retained pointer and OFF settings.'
        Assert-Equal $oldStartup $operatorModel.Startup 'RestoreServer must read back the prior startup.'
        Assert-Equal (Get-SettingsFingerprint $operatorOriginal) (Get-SettingsFingerprint $operatorModel.Settings) 'RestoreServer must restore the captured original OFF settings.'
        $null = Invoke-OperatorStage RestoreServer
        Assert-OperatorEvents @() 'RestoreServer must tolerate a previously completed restoration.'
        Assert-Equal $operatorCaptured $operatorModel.Checkpoints[(Join-Path $operatorState 'plan.dpapi.json')].Values.Source 'Continuation must preserve the captured plan source.'

        Set-OperatorFixture
        $null = Invoke-OperatorStage Quiesce
        Assert-OperatorEvents @('checkpoint/sql-off') 'New fixture must establish the OFF checkpoint.'
        $null = Invoke-OperatorStage Schema
        Assert-OperatorEvents @('native/Schema/False','sql/schema','checkpoint/schema') 'A fresh install must record verified Schema.'
        $operatorModel.Settings['SHALE_APP_PASS'] = 'PRIVATE_FIXTURE_CONCURRENT_DRIFT'
        Invoke-OperatorStage RecoverOff 'gate=UNKNOWN_SETTINGS_DRIFT_NO_OVERWRITE'
        Assert-OperatorEvents @() 'Recovery must preserve unrecognized application settings.'
        Assert-Equal 'PRIVATE_FIXTURE_CONCURRENT_DRIFT' $operatorModel.Settings['SHALE_APP_PASS'] 'Recovery must refuse to overwrite drift.'
    } finally { Pop-Location }
} finally {
    Remove-Item -LiteralPath $operatorRoot -Recurse -Force
}
'PASS complete mocked operator entry point, checkout refusal, continuation, Schema reconciliation, activation and recovery'
