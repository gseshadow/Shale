#Requires -Version 7.5
[CmdletBinding()]
param(
    [ValidateSet('Review','Capture','CaptureResume','Quiesce','ReconcileSchema','Schema','Identity','Configure','Deploy','Attest','Reactivate','RecoverOff','RestoreServer', IgnoreCase = $false)]
    [string]$Stage = 'Review',
    [string]$StateDirectory,
    [string]$ServerJar,
    [ValidatePattern('^[0-9a-fA-F]{64}$')][string]$ServerSHA256,
    [ValidatePattern('^[0-9a-fA-F]{64}$')][string]$OriginalSHA256,
    [string]$OriginalStartupFile,
    [string]$OriginalSettingsBackup,
    [ValidatePattern('^[0-9a-fA-F]{64}$')][string]$OriginalSettingsBackupSHA256,
    [ValidatePattern('^[0-9a-fA-F]{40}$')][string]$ReviewedContinuationCommit,
    [switch]$ConfirmInstalledSchema
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$sqlRoot = Join-Path $root 'docs/sql/ai-integration'
$files = Join-Path $PSScriptRoot 'tenant-settings'
. (Join-Path $PSScriptRoot 'ProductionStanding.ps1')
. (Join-Path $PSScriptRoot 'ProductionDormantConfiguration.ps1')
. (Join-Path $PSScriptRoot 'RememberedSchema.ps1')
. (Join-Path $PSScriptRoot 'TenantSettingsRollout.ps1')
. (Join-Path $root 'build/azure-mcp-acceptance/HermesProcess.ps1')
. (Join-Path $PSScriptRoot 'ProductionStandingAdapters.ps1')

if ($Stage -ceq 'Review') {
    try {
        $checkout = Get-TenantSettingsCheckout (Get-TenantSettingsGit) $root
    } catch {
        Write-Warning -WarningAction Continue (Format-TenantSettingsFailure $root $Stage 'ReviewSource' $_)
        throw 'SOURCE_COMMIT_REQUIRED'
    }
    Write-Output "Review source: $checkout"
    Get-FileHash -LiteralPath (Join-Path $sqlRoot 'tenant-policy-settings-v1.sql'),
        (Join-Path $sqlRoot 'until-revoked-mcp-v1-verify.sql'),
        (Join-Path $files 'install-identity.sql'), (Join-Path $files 'controls.sql') |
        Format-List Algorithm,Hash,Path
    Write-Output 'Review only. Production SQL, Azure, and client acceptance were not contacted.'
    return
}
$appId = '/subscriptions/cd334e90-1e97-4b68-b4e3-80bf7b438546/resourceGroups/Shale/providers/Microsoft.Web/sites/shale-api'
$arm = 'https://management.azure.com' + $appId
$scm = 'https://shale-api-hsd6hrcya0g4amhv.scm.southcentralus-01.azurewebsites.net'
$origin = 'https://api.myshale.com'
$state = $null
$binding = $null
$client = $null
$publicClient = $null
$ownerSql = $null
$ownerPassword = $null
$locks = [Collections.Generic.List[IDisposable]]::new()
$activationOffsets = @{}
$offOffsets = @{}
$lastBootDiagnostic = $null
$resumeRelease = '7c13b63f3b3ec24c3946e5491632fb593ade5a52'
$resumeHash = '17B82058D340128ED01D6502862E31924F545D55F1793049DD301BA22C76E944'
$resume = $Stage -ceq 'CaptureResume'

function Get-CheckpointPath([string]$Name) { return Join-Path $state ($Name + '.dpapi.json') }
function Write-Checkpoint([string]$Name, $Values) {
    $operation = $script:rolloutOperation
    $script:rolloutOperation = "CheckpointWrite/$Name"
    $null = Save-DormantSettingsBackup $Values (Get-CheckpointPath $Name) "$binding|$Name"
    $script:rolloutOperation = $operation
}
function Read-Checkpoint([string]$Name) {
    $operation = $script:rolloutOperation
    $script:rolloutOperation = "CheckpointRead/$Name"
    $path = Get-CheckpointPath $Name
    if ((Get-Item -LiteralPath $path -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
        throw 'PRIVATE_ROLLOUT_PATH_REQUIRED'
    }
    $result = Read-DormantSettingsBackup $path "$binding|$Name"
    $script:rolloutOperation = $operation
    return $result
}
function Test-Checkpoint([string]$Name) { return Test-Path -LiteralPath (Get-CheckpointPath $Name) }
function Assert-NewCheckpoint([string]$Name) {
    if (Test-Checkpoint $Name) {
        $script:rolloutOperation = "CheckpointAlreadyRecorded/$Name"
        throw 'STAGE_ALREADY_RECORDED'
    }
}
function Invoke-PrivateConfigurationApi([string]$Method, [string]$Uri, $Body = $null) {
    if (-not ($Uri.StartsWith($arm + '?') -or $Uri.StartsWith($arm + '/config/') -or $Uri -ceq ($arm + '/restart?api-version=2024-11-01') -or $Uri -ceq "$scm/api/command")) {
        throw 'AZURE_REQUEST_OUTSIDE_EXISTING_API'
    }
    $request = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::new($Method), $Uri)
    try {
        if ($null -ne $Body) {
            $request.Content = [Net.Http.StringContent]::new(($Body | ConvertTo-Json -Depth 8 -Compress), [Text.Encoding]::UTF8, 'application/json')
        }
        $response = $client.Send($request)
        try {
            if (-not $response.IsSuccessStatusCode) { throw 'AZURE_REQUEST_FAILED' }
            $raw = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            if ($raw) { return ConvertFrom-Json -InputObject $raw -AsHashtable -DateKind String }
        } finally { $response.Dispose() }
    } finally { $request.Dispose() }
}
function Get-ApiStartup {
    $api = Invoke-PrivateConfigurationApi 'GET' ($arm + '?api-version=2024-11-01')
    $web = (Invoke-PrivateConfigurationApi 'GET' ($arm + '/config/web?api-version=2024-11-01'))['properties']
    if ($api['id'] -ine $appId -or $api['properties']['state'] -cne 'Running' -or
        $api['properties']['httpsOnly'] -ne $true -or $api['properties']['clientAffinityEnabled'] -ne $false -or
        $web['numberOfWorkers'] -ne 1 -or $web['linuxFxVersion'] -cne 'JAVA|21-java21') { throw 'REVIEWED_RUNNING_PRODUCTION_HOST_REQUIRED' }
    return [string]$web['appCommandLine']
}
function Get-DeployedJarHash([string]$Name) {
    $pattern = if ($resume) { '^shale-[a-zA-Z0-9][a-zA-Z0-9._-]{0,140}\.jar$' }
        else { '^shale-mcp-(?:dormant-[a-f0-9]{32}|settings-[a-f0-9]{64})\.jar$' }
    if ($Name -cnotmatch $pattern) { throw 'UNREVIEWED_JAR_NAME' }
    $result = (Invoke-PilotScm "sha256sum /home/site/wwwroot/$Name").Trim()
    if ($result -cnotmatch ('^[a-f0-9]{64}  /home/site/wwwroot/' + [regex]::Escape($Name) + '$')) { throw 'JAR_HASH_READBACK_REQUIRED' }
    return $result.Substring(0, 64).ToUpperInvariant()
}
function Set-ApiStartup([string]$Before, [string]$After) {
    if ((Get-ApiStartup) -cne $Before) { throw 'STARTUP_POINTER_DRIFT' }
    $null = Invoke-PrivateConfigurationApi 'PATCH' ($arm + '/config/web?api-version=2024-11-01') @{properties=@{appCommandLine=$After}}
    if ((Get-ApiStartup) -cne $After) { throw 'STARTUP_READBACK_FAILED' }
    if (-not $resume) { $null = Invoke-PrivateConfigurationApi 'POST' ($arm + '/restart?api-version=2024-11-01') }
}
function Publish-CandidateJar([string]$Path, [string]$Name, [string]$Expected) {
    if ((Get-FileHash -LiteralPath $Path).Hash -cne $Expected) { throw 'CANDIDATE_ARTIFACT_DRIFT' }
    $stream = [IO.File]::Open($Path, 'Open', 'Read', 'Read')
    $payload = [Net.Http.StreamContent]::new($stream)
    try {
        if ([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($stream)) -cne $Expected) { throw 'CANDIDATE_ARTIFACT_DRIFT' }
        $stream.Position = 0
        $request = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::Put, "$scm/api/vfs/site/wwwroot/$Name")
        try {
            $request.Headers.IfNoneMatch.ParseAdd('*')
            $request.Content = $payload
            $response = $client.Send($request)
            try { if (-not $response.IsSuccessStatusCode) { throw 'CANDIDATE_UPLOAD_FAILED' } }
            finally { $response.Dispose() }
        } finally { $request.Dispose() }
    } finally { $payload.Dispose() }
    if ((Get-DeployedJarHash $Name) -cne $Expected) { throw 'CANDIDATE_UPLOAD_HASH_MISMATCH' }
}
function Open-OwnerCredential {
    if ($null -eq $script:ownerSql) {
        $script:ownerPassword = Read-Host 'Existing production Shale SQL owner password (memory only)' -AsSecureString
        $script:ownerSql = New-RememberedOwnerCredential $script:ownerPassword
    }
}
function Invoke-RolloutSql([string]$Sql, $Parameters = @{}) {
    $operation = $script:rolloutOperation
    $script:rolloutOperation = "$operation/SqlOwnerCredential"
    Open-OwnerCredential
    $script:rolloutOperation = "$operation/SqlConnect"
    $connection = [System.Data.SqlClient.SqlConnection]::new(
        'Server=tcp:shale.database.windows.net,1433;Database=Shale;Encrypt=True;TrustServerCertificate=False;Pooling=False;ConnectRetryCount=0',
        $ownerSql)
    try {
        $connection.Open()
        $script:rolloutOperation = "$operation/SqlPrepare"
        $command = $connection.CreateCommand()
        try {
            $command.CommandTimeout = 180
            $command.CommandText = "SET ANSI_NULLS ON; SET ANSI_PADDING ON; SET ANSI_WARNINGS ON; SET ARITHABORT ON; SET CONCAT_NULL_YIELDS_NULL ON; SET QUOTED_IDENTIFIER ON; SET NUMERIC_ROUNDABORT OFF;`n" + $Sql
            foreach ($key in $Parameters.Keys) {
                $arg = $Parameters[$key]
                $parameter = $command.Parameters.Add("@$key", [System.Data.SqlDbType]$arg[0], $arg[1])
                $parameter.Value = $arg[2]
            }
            $script:rolloutOperation = "$operation/SqlExecute"
            $reader = $command.ExecuteReader()
            $script:rolloutOperation = "$operation/SqlReadback"
            try {
                do {
                    while ($reader.Read()) {
                        $row = @{}
                        for ($i = 0; $i -lt $reader.FieldCount; $i++) { $row[$reader.GetName($i)] = $reader.GetValue($i) }
                        Write-Output $row
                    }
                } while ($reader.NextResult())
            } finally { $reader.Dispose() }
        } finally { $command.Dispose() }
    } finally { $connection.Dispose() }
    $script:rolloutOperation = $operation
}
function Invoke-GlobalControls($From, $To = [DBNull]::Value, $Snapshot = $null) {
    # Comparing a Boolean on the left can coerce DBNull to true.
    $writing = $To -isnot [DBNull]
    if ($null -eq $From -and $writing) { throw 'CONTROL_WRITE_REQUIRES_OBSERVED_STATE' }
    # A SQL NULL skips the batch's expected-state comparison while the five-row uniformity check still runs.
    $fromParameter = if ($null -eq $From) { [DBNull]::Value } else { [bool]$From }
    $version = [DBNull]::Value
    $digest = [DBNull]::Value
    if ($Snapshot) {
        $version = [Convert]::FromHexString($Snapshot['ProductVersion'])
        $digest = [Convert]::FromHexString($Snapshot['PolicyDigest'])
    }
    $operation = $script:rolloutOperation
    $script:rolloutOperation = if ($writing) { 'GlobalControlsTransition' } else { 'GlobalControlsRead' }
    $rows = @(Invoke-RolloutSql (Get-Content -Raw -LiteralPath (Join-Path $files 'controls.sql')) @{
        FromEnabled=@('Bit',0,$fromParameter); ToEnabled=@('Bit',0,$To); ExpectedVersion=@('VarBinary',8,$version)
        ExpectedPolicyDigest=@('VarBinary',32,$digest); Correlation=@('UniqueIdentifier',0,[guid]::NewGuid())
    })
    if ($rows.Count -ne 1 -or $rows[0]['Enabled'] -isnot [bool] -or
        ($writing -and $rows[0]['Enabled'] -ne $To)) { throw 'CONTROL_READBACK_REQUIRED' }
    $enabled = if ($rows[0]['Enabled']) { 'true' } else { 'false' }
    $result = @{Enabled=$enabled; ProductVersion=[Convert]::ToHexString($rows[0]['ProductVersion']); PolicyDigest=[Convert]::ToHexString($rows[0]['PolicyDigest'])}
    $script:rolloutOperation = $operation
    return $result
}
function Confirm-ResumeSqlOff {
    $captured = Read-Checkpoint 'original-sql'
    $now = Invoke-GlobalControls $null ([DBNull]::Value) $captured
    if ($now['Enabled'] -cne $captured['Enabled']) { throw 'CONTROL_CONCURRENT_DRIFT' }
    if ($now['Enabled'] -ceq 'true') {
        Write-Checkpoint 'sql-off-intent' $now
        $now = Invoke-GlobalControls $true $false $now
        Write-Output 'Five SQL global controls transitioned to OFF with product audit.'
    } else {
        Write-Output 'Five SQL global controls verified OFF. No SQL control write required.'
    }
    Write-Checkpoint 'sql-off' $now
}
function Assert-RolloutOffHttp {
    Assert-PilotOffHttp
    if ($resume -and ((Invoke-PilotHttp '/mcp' 'POST' @{}).Status -ne 404 -or
            (Invoke-PilotHttp '/oauth/mcp/token' 'POST' @{}).Status -ne 404)) {
        throw 'API_OFF_ROUTES_NOT_CONFIRMED'
    }
}
function Assert-RolloutCaptureSettings($Settings) {
    if ($Settings['SPRING_PROFILES_ACTIVE'] -cne 'azure' -or $Settings['SHALE_AI_CIMD_CONTRACTVERSION'] -cne 'UNTIL_REVOKED_V1' -or
        $Settings['SHALE_AI_ACCEPTANCE_SLOWVERIFICATION'] -cne 'false' -or
        $Settings['SHALE_AI_DATA_CONTRACTVERSION'] -cne 'V2' -or
        $Settings['SHALE_AI_DATA_DATABASE'] -cne 'Shale' -or $Settings['SHALE_AI_OAUTH_IDENTITY'] -cne 'PRODUCTION' -or
        $Settings['SHALE_AI_OAUTH_PUBLICORIGIN'] -cne $origin -or $Settings['SHALE_AI_OAUTH_BROWSERORIGIN'] -cne 'https://app.myshale.com') {
        throw 'REVIEWED_PRODUCTION_CONFIGURATION_REQUIRED'
    }
    $settingsFlag = (Get-TenantSettingsKeys)[0]
    foreach ($key in $Settings.Keys) {
        $normalized = $key -replace '[^a-zA-Z0-9]', ''
        if ($resume -and $key -ceq $settingsFlag -and $Settings[$key] -ceq 'false') { continue }
        if ($normalized -imatch '^SHALEAI(?:TENANTPOLICYSETTINGS|CIMDRUNTIMETENANTPOLICYSETTINGS)' -or
            ($key -imatch '^(JAVA_OPTS|JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS|SPRING_APPLICATION_JSON|SPRING_CONFIG_.*|SPRING_MAIN_.*)$' -and $Settings[$key])) {
            throw 'PREEXISTING_SETTINGS_OR_OVERRIDE_REQUIRES_REVIEW'
        }
    }
}
function Assert-RolloutBaselineArtifact {
    if ($resume) { Assert-Candidate $plan['CandidateStartup'] }
    else { Assert-Original }
}
function Assert-SettingsMatch($Expected) {
    if ((Get-SettingsFingerprint (Get-PilotSettings)) -cne (Get-SettingsFingerprint $Expected)) { throw 'APP_SETTINGS_DRIFT' }
}
function Set-ReviewedSettings($Before, $After) {
    Assert-SettingsMatch $Before
    Write-PilotSettings $After
    Assert-SettingsMatch $After
}
function Assert-Candidate([string]$ExpectedStartup) {
    if ((Get-ApiStartup) -cne $ExpectedStartup -or (Get-DeployedJarHash $plan['CandidateName']) -cne $plan['CandidateSHA256']) {
        throw 'DEPLOYED_CANDIDATE_DRIFT'
    }
}
function Assert-Original {
    if ((Get-ApiStartup) -cne $plan['OriginalStartup'] -or (Get-DeployedJarHash $plan['OriginalName']) -cne $plan['OriginalSHA256']) {
        throw 'DEPLOYED_ORIGINAL_DRIFT'
    }
}
function Assert-SchemaBaseline {
    $script:rolloutOperation = 'SchemaOffHttpReadback'
    Assert-RolloutOffHttp
    $script:rolloutOperation = 'SchemaDeployedArtifactReadback'
    Assert-RolloutBaselineArtifact
    $script:rolloutOperation = 'SchemaAppSettingsReadback'
    Assert-SettingsMatch (Read-Checkpoint $baselineOff)
    $null = Invoke-GlobalControls $false ([DBNull]::Value) (Read-Checkpoint 'sql-off')
}

function Get-RolloutSchemaDisposition {
    $script:rolloutOperation = 'SchemaCatalogRead'
    $catalog = Get-Content -Raw -LiteralPath (Join-Path $root 'shale-data/src/main/resources/ai/tenant-policy-settings-v1-verify.sql')
    # Both branches read metadata only. The installed branch uses the same exact
    # module/role/grant verifier as the installer and requires no Settings identity yet.
    $rows = @(Invoke-RolloutSql @"
SET NOCOUNT ON; SET XACT_ABORT ON;
IF DB_NAME()<>N'Shale' OR CONVERT(int,SERVERPROPERTY('EngineEdition'))<>5 OR USER_NAME()<>N'dbo'
 OR ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','CONTROL'),0)<>1
 OR @@TRANCOUNT<>0 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL
 OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 59832,'Fresh production owner lease required.',1;
BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @LockResult int;
 EXEC @LockResult=sys.sp_getapplock @Resource=N'AiSchemaV1',@LockMode='Shared',@LockOwner='Transaction',@LockTimeout=3000;
 IF @LockResult<0 THROW 59832,'Settings schema lock unavailable.',1;
 EXEC @LockResult=sys.sp_getapplock @Resource=N'AiCapabilityV1',@LockMode='Shared',@LockOwner='Transaction',@LockTimeout=3000;
 IF @LockResult<0 THROW 59832,'Settings capability lock unavailable.',1;
 IF NOT EXISTS(SELECT 1 FROM dbo.AiProductCapability WHERE Id=1 AND Enabled=0)
  OR NOT EXISTS(SELECT 1 FROM dbo.AiCimdProofControlV1 WHERE Id=1 AND Enabled=0)
  OR NOT EXISTS(SELECT 1 FROM dbo.AiCimdOAuthControlV1 WHERE Id=1 AND Enabled=0)
  OR NOT EXISTS(SELECT 1 FROM dbo.AiExternalControlV2 WHERE Id=1 AND Enabled=0)
  OR NOT EXISTS(SELECT 1 FROM dbo.AiDcrControlV3 WHERE Id=1 AND Enabled=0)
  THROW 59832,'All global AI controls must be OFF.',1;
 DECLARE @Object int=OBJECT_ID(N'dbo.AiTenantPolicySettingsV1'),
  @Role int=DATABASE_PRINCIPAL_ID(N'AiTenantPolicySettingsRoleV1');
 IF DATABASE_PRINCIPAL_ID(N'shale_prod_ai_tenant_policy_settings_v1') IS NOT NULL
  OR EXISTS(SELECT 1 FROM sys.database_role_members WHERE role_principal_id=@Role)
  THROW 59832,'Unexpected Settings identity or membership.',1;
 IF @Object IS NULL AND @Role IS NULL
  SELECT 'ABSENT' AS Disposition;
 ELSE
 BEGIN
 $catalog
  SELECT 'INSTALLED' AS Disposition;
 END;
 COMMIT TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
"@)
    if ($rows.Count -ne 1 -or $rows[0]['Disposition'] -cnotin @('ABSENT','INSTALLED')) {
        throw 'SCHEMA_CATALOG_READBACK_REQUIRED'
    }
    return $rows[0]['Disposition']
}

function Invoke-RolloutSchemaStage {
    Assert-NewCheckpoint 'schema'
    Assert-SchemaBaseline
    $expected = if ($ConfirmInstalledSchema) { 'INSTALLED' } else { 'ABSENT' }
    if ((Get-RolloutSchemaDisposition) -cne $expected) {
        if ($ConfirmInstalledSchema) { throw 'SCHEMA_INSTALLED_REQUIRED' }
        throw 'SCHEMA_ABSENT_REQUIRED'
    }
    Invoke-TenantSettingsNativeAttestation $root $state $ServerJar $plan['CandidateSHA256'] (Read-Checkpoint $baselineOff) -Stage $Stage
    Assert-SchemaBaseline
    if ($ConfirmInstalledSchema) {
        if ((Get-RolloutSchemaDisposition) -cne 'INSTALLED') { throw 'SCHEMA_INSTALLED_REQUIRED' }
    } else {
        $script:rolloutOperation = 'SchemaInstall'
        $null = Invoke-RolloutSql (Get-Content -Raw -LiteralPath (Join-Path $sqlRoot 'tenant-policy-settings-v1.sql'))
    }
    Write-Checkpoint 'schema' @{Result='INSTALLED'}
}

function Restore-RolloutAppOff($Off, $On) {
    $current = Get-SettingsFingerprint (Get-PilotSettings)
    if ($current -ceq (Get-SettingsFingerprint $Off)) { Assert-RolloutOffHttp; return }
    if ($current -cne (Get-SettingsFingerprint $On)) { throw 'UNKNOWN_SETTINGS_DRIFT_NO_OVERWRITE' }
    $script:rolloutOperation = 'CaptureWorkerLogOffsets'
    $script:offOffsets = (Get-PilotWorker @{} -CaptureOnly)['Offsets']
    $script:rolloutOperation = 'RestoreAppOffWriteAndReadback'
    Set-ReviewedSettings $On $Off
    $script:rolloutOperation = 'ResidentBootReadback'
    Wait-PilotBoot $false -FailOnFatal -AllowWarmup:$resume
    Assert-RolloutOffHttp
}
function Invoke-RolloutOffRecovery {
    $fail = $false
    $script:rolloutOperation = 'RecoverySqlOff'
    try {
        if (Test-Checkpoint 'sql-recovered-off') { $null = Invoke-GlobalControls $false ([DBNull]::Value) (Read-Checkpoint 'sql-recovered-off') }
        elseif ((Test-Checkpoint 'sql-on') -or (Test-Checkpoint 'sql-on-intent') -or (Test-Checkpoint 'sql-off-intent')) {
            $now = Invoke-GlobalControls $null
            if ($now['Enabled'] -ceq 'true') {
                if ((Test-Checkpoint 'sql-on') -and
                    $now['ProductVersion'] -cne (Read-Checkpoint 'sql-on')['ProductVersion']) { throw 'CONTROL_CONCURRENT_DRIFT' }
                # Explicit recovery can fence a lost SQL acknowledgement at the current version.
                # It never reuses an old tenant-policy snapshot after Settings has been available.
                Write-Checkpoint 'sql-recovered-off' (Invoke-GlobalControls $true $false $now)
            }
        }
        elseif ($resume -and -not (Test-Checkpoint 'sql-off')) {
            $captured = Read-Checkpoint 'original-sql'
            $now = Invoke-GlobalControls $null ([DBNull]::Value) $captured
            if ($now['Enabled'] -cne $captured['Enabled']) { throw 'CONTROL_CONCURRENT_DRIFT' }
            if ($now['Enabled'] -ceq 'true') {
                Write-Checkpoint 'sql-off-intent' $now
                Write-Checkpoint 'sql-recovered-off' (Invoke-GlobalControls $true $false $now)
            }
        }
        else { $null = Invoke-GlobalControls $false }
    } catch {
        $fail = $true
        Write-Warning -WarningAction Continue (Format-TenantSettingsFailure $root $Stage $script:rolloutOperation $_)
        Write-Warning -WarningAction Continue 'SQL OFF unconfirmed. Reconcile before proceeding.'
    }
    $script:rolloutOperation = 'RecoveryAppOff'
    try {
        if ($resume -and (Get-SettingsFingerprint (Get-PilotSettings)) -cin @(
                (Get-SettingsFingerprint (Read-Checkpoint 'original-app-off')),
                (Get-SettingsFingerprint (Read-Checkpoint 'resume-app-off')))) {
            Assert-RolloutOffHttp
        } elseif (Test-Checkpoint 'candidate-app-on') {
            Restore-RolloutAppOff (Read-Checkpoint 'candidate-app-off') (Read-Checkpoint 'candidate-app-on')
        } elseif (Test-Checkpoint 'candidate-app-off') {
            try { Assert-SettingsMatch (Read-Checkpoint 'candidate-app-off') }
            catch { Assert-SettingsMatch (Read-Checkpoint 'original-app-off') }
            Assert-RolloutOffHttp
        } elseif ($resume) {
            # Resume capture records OFF snapshots only.
            throw 'UNKNOWN_SETTINGS_DRIFT_NO_OVERWRITE'
        } else {
            Restore-RolloutAppOff (Read-Checkpoint 'original-app-off') (Read-Checkpoint 'original-app')
        }
    } catch {
        $fail = $true
        Write-Warning -WarningAction Continue (Format-TenantSettingsFailure $root $Stage $script:rolloutOperation $_)
        Write-Warning -WarningAction Continue 'Application OFF unconfirmed. Reconcile before proceeding.'
    }
    if ($fail) { throw 'OFF_RECOVERY_NOT_CONFIRMED' }
}
function Restore-RolloutServer {
    $script:rolloutOperation = 'RestoreSqlOffReadback'
    $null = Invoke-GlobalControls $false
    $script:rolloutOperation = 'RestoreStartupAndSettings'
    if ($resume) {
        $startup = Get-ApiStartup
        if ($startup -cnotin @($plan['CandidateStartup'],$plan['OriginalStartup'])) { throw 'STARTUP_POINTER_DRIFT' }
        if ((Get-DeployedJarHash $plan['OriginalName']) -cne $plan['OriginalSHA256']) { throw 'ORIGINAL_ARTIFACT_DRIFT' }
        $before = Get-PilotSettings
        $restore = Read-Checkpoint 'original-app-off'
        $knownOff = Get-SettingsFingerprint $before
        if ($knownOff -cne (Get-SettingsFingerprint $restore) -and
            $knownOff -cne (Get-SettingsFingerprint (Read-Checkpoint 'resume-app-off'))) {
            Assert-SettingsMatch (Read-Checkpoint 'candidate-app-off')
        }
        if ($startup -ceq $plan['CandidateStartup']) {
            Assert-Candidate $startup
            $script:rolloutOperation = 'CaptureWorkerLogOffsets'
            $script:offOffsets = (Get-PilotWorker @{} -CaptureOnly)['Offsets']
            Set-ApiStartup $startup $plan['OriginalStartup']
            $script:rolloutOperation = 'ResidentBootReadback'
            Wait-PilotBoot $false -AllowWarmup
        }
        Assert-Original
        if ($knownOff -cne (Get-SettingsFingerprint $restore)) {
            $script:rolloutOperation = 'CaptureWorkerLogOffsets'
            $script:offOffsets = (Get-PilotWorker @{} -CaptureOnly)['Offsets']
            Set-ReviewedSettings $before $restore
            $script:rolloutOperation = 'ResidentBootReadback'
            Wait-PilotBoot $false -AllowWarmup
        }
        Assert-SettingsMatch $restore
        Assert-RolloutOffHttp
        return
    }
    $startup = Get-ApiStartup
    if ($startup -ceq $plan['CandidateStartup']) {
        if ((Get-DeployedJarHash $plan['OriginalName']) -cne $plan['OriginalSHA256']) { throw 'ORIGINAL_ARTIFACT_DRIFT' }
        $script:rolloutOperation = 'CaptureWorkerLogOffsets'
        $script:offOffsets = (Get-PilotWorker @{} -CaptureOnly)['Offsets']
        $script:rolloutOperation = 'RestoreStartupAndSettings'
        Assert-SettingsMatch (Read-Checkpoint 'candidate-app-off')
        Set-ApiStartup $plan['CandidateStartup'] $plan['OriginalStartup']
        $script:rolloutOperation = 'ResidentBootReadback'
        Wait-PilotBoot $false -FailOnFatal
    }
    Assert-Original
    $originalOff = Read-Checkpoint 'original-app-off'
    if ((Get-SettingsFingerprint (Get-PilotSettings)) -cne (Get-SettingsFingerprint $originalOff)) {
        $script:rolloutOperation = 'CaptureWorkerLogOffsets'
        $script:offOffsets = (Get-PilotWorker @{} -CaptureOnly)['Offsets']
        $script:rolloutOperation = 'RestoreStartupAndSettings'
        Set-ReviewedSettings (Read-Checkpoint 'candidate-app-off') $originalOff
        $script:rolloutOperation = 'ResidentBootReadback'
        Wait-PilotBoot $false -FailOnFatal
    }
    Assert-PilotOffHttp
}
$script:rolloutOperation = 'OperatorPreflight'
$stageApproved = $false
$cleanupFailed = $false
try {
    if (-not $IsWindows -or -not $StateDirectory) { throw 'WINDOWS_PRIVATE_STATE_DIRECTORY_REQUIRED' }
    $work = (Resolve-Path -LiteralPath (Join-Path $root 'work')).Path
    $state = (Resolve-Path -LiteralPath $StateDirectory).Path
    if ((Split-Path $state -Parent) -ine $work -or (Split-Path $state -Leaf) -notmatch '^mcp-settings-[a-f0-9]{32}$' -or
        ((Get-Item -LiteralPath $state).Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw 'PRIVATE_ROLLOUT_STATE_PATH_REQUIRED' }
    $git = Get-TenantSettingsGit
    $checkout = Get-TenantSettingsCheckout $git $root -RequireClean
    $approval = Read-Host "Type SHALE_MCP_SETTINGS_${Stage} to run the reviewed production stage"
    if ($approval -cne "SHALE_MCP_SETTINGS_${Stage}") { throw 'STAGE_APPROVAL_REQUIRED' }
    $stageApproved = $true
    $binding = "ShaleTenantSettingsV1|$appId|$(Split-Path $state -Leaf)"
    if ($ConfirmInstalledSchema -and $Stage -cne 'Schema') { throw 'SCHEMA_CONFIRMATION_REQUIRES_SCHEMA_STAGE' }
    $script:rolloutOperation = 'AcquireDeploymentLocks'
    foreach ($lock in @('production-mcp-installation.lock','production-mcp-inventory.lock')) {
        $locks.Add([IO.File]::Open((Join-Path $work $lock), 'OpenOrCreate', 'ReadWrite', 'None'))
    }
    foreach ($entry in @($state, (Join-Path $state 'native'))) {
        if (-not (Test-Path -LiteralPath $entry)) { continue }
        if ((Get-Item -LiteralPath $entry).Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'PRIVATE_ROLLOUT_PATH_REQUIRED' }
    }
    $script:rolloutOperation = 'ValidateProtectedState'
    if ($Stage -cnotin @('Capture','CaptureResume')) {
        if (-not (Get-Acl -LiteralPath $state).AreAccessRulesProtected) { throw 'PRIVATE_DIRECTORY_ACL_NOT_CONFIRMED' }
        $plan = Read-Checkpoint 'plan'
        $script:rolloutOperation = 'CheckCapturedSource'
        Assert-TenantSettingsRolloutSource $git $root $plan $checkout $ReviewedContinuationCommit
        $resume = $plan['Mode'] -ceq 'Resume'
    } elseif ($resume) {
        $script:rolloutOperation = 'CheckReviewedRelease'
        $ancestry = Invoke-TenantSettingsGit $git $root @('merge-base','--is-ancestor',$resumeRelease,$checkout)
        if ($ancestry.ExitCode -ne 0) { throw 'RESUME_REVIEWED_RELEASE_REQUIRED' }
    }
    $script:rolloutOperation = 'AzureAuthentication'
    $token = Invoke-HermesAzureRaw @('account','get-access-token','--resource','https://management.azure.com/','--subscription',($appId.Split('/')[2]),'--query','accessToken','--output','tsv')
    if ([string]::IsNullOrWhiteSpace($token)) { throw 'AZURE_SIGN_IN_REQUIRED' }
    $handler = [Net.Http.HttpClientHandler]::new()
    $handler.AllowAutoRedirect = $false; $handler.UseCookies = $false
    $client = [Net.Http.HttpClient]::new($handler)
    $client.Timeout = [TimeSpan]::FromMinutes(10)
    $client.DefaultRequestHeaders.Authorization = [Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $token.Trim())
    $token = $null
    $publicHandler = [Net.Http.HttpClientHandler]::new()
    $publicHandler.AllowAutoRedirect = $false; $publicHandler.UseCookies = $false
    $publicClient = [Net.Http.HttpClient]::new($publicHandler)
    $publicClient.Timeout = [TimeSpan]::FromSeconds(30)

    $baselineOff = if ($resume) { 'resume-app-off' } else { 'original-app-off' }
    if ($resume -and $Stage -ceq 'Deploy') { throw 'RESUME_CANDIDATE_ALREADY_DEPLOYED' }
    switch -CaseSensitive ($Stage) {
        'Capture' {
            $script:rolloutOperation = 'CaptureProtectState'
            Protect-ProductionStandingDirectory -SettingsDirectory $state
            Assert-NewCheckpoint 'plan'
            $script:rolloutOperation = 'CaptureDeployedStartup'
            $original = Get-ApiStartup
            $candidateHash = $ServerSHA256.ToUpperInvariant()
            $name = "shale-mcp-settings-$($candidateHash.ToLowerInvariant()).jar"
            $next = Get-TenantSettingsStartup $original $name
            $old = [regex]::Match($original, 'shale-mcp-dormant-[a-f0-9]{32}\.jar').Value
            if ((Get-DeployedJarHash $old) -cne $OriginalSHA256.ToUpperInvariant() -or
                (Get-FileHash -LiteralPath $ServerJar).Hash -cne $candidateHash) { throw 'REVIEWED_ARTIFACT_HASH_REQUIRED' }
            Assert-PilotOrdinaryHealth
            $settings = Get-PilotSettings
            Assert-RolloutCaptureSettings $settings
            if ((Get-SettingsFingerprint (New-TenantSettingsAppProjection $settings $true '')) -cne (Get-SettingsFingerprint $settings)) {
                throw 'REVIEWED_STANDING_ON_BASELINE_REQUIRED'
            }
            $script:rolloutOperation = 'CaptureSqlSnapshot'
            $sql = Invoke-GlobalControls $true
            Write-Checkpoint 'original-app' $settings
            Write-Checkpoint 'original-sql' $sql
            Write-Checkpoint 'plan' @{Source=$checkout; OriginalStartup=$original; OriginalName=$old; OriginalSHA256=$OriginalSHA256.ToUpperInvariant();
                CandidateStartup=$next; CandidateName=$name; CandidateSHA256=$candidateHash}
        }
        'CaptureResume' {
            $script:rolloutOperation = 'CaptureProtectState'
            Protect-ProductionStandingDirectory -SettingsDirectory $state
            Assert-NewCheckpoint 'plan'
            if (-not $ServerJar -or -not $OriginalSHA256 -or -not $OriginalStartupFile -or -not $OriginalSettingsBackup -or
                -not $OriginalSettingsBackupSHA256 -or $OriginalSHA256 -ieq $resumeHash -or
                (Get-FileHash -LiteralPath $ServerJar).Hash -cne $resumeHash) {
                throw 'RESUME_ARTIFACT_AND_ROLLBACK_INPUTS_REQUIRED'
            }
            $original = (Get-Content -LiteralPath $OriginalStartupFile -Raw).TrimEnd("`r","`n")
            $old = Get-TenantSettingsResumeJar $original
            $script:rolloutOperation = 'CaptureDeployedStartup'
            $active = Get-ApiStartup
            $name = Get-TenantSettingsResumeJar $active
            if ($old -ceq $name -or (Get-DeployedJarHash $name) -cne $resumeHash -or
                (Get-DeployedJarHash $old) -ine $OriginalSHA256) { throw 'REVIEWED_ARTIFACT_HASH_REQUIRED' }

            $script:rolloutOperation = 'CaptureRollbackBackup'
            $backupCopy = Join-Path $state 'verified-prior-settings.dpapi.json'
            Assert-NewCheckpoint 'verified-prior-settings'
            Copy-Item -LiteralPath $OriginalSettingsBackup -Destination $backupCopy
            if ((Get-FileHash -LiteralPath $backupCopy).Hash -ine $OriginalSettingsBackupSHA256) {
                throw 'ORIGINAL_SETTINGS_BACKUP_HASH_MISMATCH'
            }
            $envelope = Get-Content -LiteralPath $backupCopy -Raw | ConvertFrom-Json -AsHashtable
            $prior = Read-DormantSettingsBackup $backupCopy $envelope['Binding']
            Assert-RolloutCaptureSettings $prior
            $originalOff = New-TenantSettingsAppProjection $prior $false ''

            $settings = Get-PilotSettings
            Assert-RolloutCaptureSettings $settings
            Assert-TenantSettingsResumeOff $settings
            $comparableLive = Copy-TenantSettingsAppSettings $settings
            $comparablePrior = Copy-TenantSettingsAppSettings $originalOff
            $settingsFlag = (Get-TenantSettingsKeys)[0]
            $comparableLive.Remove($settingsFlag)
            $comparablePrior.Remove($settingsFlag)
            if ((Get-SettingsFingerprint $comparableLive) -cne (Get-SettingsFingerprint $comparablePrior)) {
                throw 'RESUME_ROLLBACK_SETTINGS_DRIFT'
            }

            Assert-RolloutOffHttp
            $script:rolloutOperation = 'CaptureSqlSnapshot'
            $sql = Invoke-GlobalControls $null
            Assert-SettingsMatch $settings
            $plan = @{Source=$checkout; Mode='Resume'; OriginalStartup=$original; OriginalName=$old;
                OriginalSHA256=$OriginalSHA256.ToUpperInvariant(); CandidateStartup=$active; CandidateName=$name;
                CandidateSHA256=$resumeHash; ReleaseSource=$resumeRelease}
            Assert-Candidate $active
            Write-Checkpoint 'original-app-off' $originalOff
            Write-Checkpoint 'resume-app-off' $settings
            Write-Checkpoint 'original-sql' $sql
            Write-Checkpoint 'plan' $plan
            Write-Output ('Five SQL global controls observed uniformly ' + $(if ($sql['Enabled'] -ceq 'true') { 'ON' } else { 'OFF' }))
        }
        'Quiesce' {
            $script:rolloutOperation = 'QuiesceBaseline'
            Assert-NewCheckpoint 'sql-off'
            if ($resume) {
                Assert-RolloutBaselineArtifact
                Assert-SettingsMatch (Read-Checkpoint $baselineOff)
                Assert-RolloutOffHttp
                Confirm-ResumeSqlOff
                break
            }
            Assert-Original
            $on = Read-Checkpoint 'original-app'
            Assert-SettingsMatch $on
            $off = New-TenantSettingsAppProjection $on $false ''
            Write-Checkpoint 'original-app-off' $off
            Write-Checkpoint 'sql-off-intent' (Read-Checkpoint 'original-sql')
            Write-Checkpoint 'sql-off' (Invoke-GlobalControls $true $false (Read-Checkpoint 'original-sql'))
            Restore-RolloutAppOff $off $on
        }
        'ReconcileSchema' {
            Assert-SchemaBaseline
            $disposition = Get-RolloutSchemaDisposition
            Write-Output "SHALE_MCP_SETTINGS_SCHEMA_CATALOG: $disposition"
        }
        'Schema' {
            . (Join-Path $files 'Invoke-NativeAttestation.ps1')
            Invoke-RolloutSchemaStage
        }
        'Identity' {
            $script:rolloutOperation = 'IdentityBaseline'
            Assert-NewCheckpoint 'identity'
            $null = Read-Checkpoint 'schema'
            Assert-RolloutOffHttp
            if ($resume) { Assert-RolloutBaselineArtifact }
            Assert-SettingsMatch (Read-Checkpoint $baselineOff)
            $null = Invoke-GlobalControls $false ([DBNull]::Value) (Read-Checkpoint 'sql-off')
            Assert-NewCheckpoint 'settings-secret'
            $script:rolloutOperation = 'IdentityGenerateSecret'
            $entropy = [byte[]]::new(48)
            try {
                [Security.Cryptography.RandomNumberGenerator]::Fill($entropy)
                Write-Checkpoint 'settings-secret' @{Password=('A!a1' + [Convert]::ToBase64String($entropy))}
            } finally { [Security.Cryptography.CryptographicOperations]::ZeroMemory($entropy) }
            $script:rolloutOperation = 'IdentityPrepareSql'
            $catalog = Get-Content -Raw -LiteralPath (Join-Path $root 'shale-data/src/main/resources/ai/tenant-policy-settings-v1-verify.sql')
            $identitySql = (Get-Content -Raw -LiteralPath (Join-Path $files 'install-identity.sql')).Replace('/* SETTINGS_CATALOG_VERIFICATION */', $catalog)
            $script:rolloutOperation = 'IdentityInstall'
            $null = Invoke-RolloutSql $identitySql @{SettingsPassword=@('NVarChar',128,(Read-Checkpoint 'settings-secret')['Password'])}
            Write-Checkpoint 'identity' @{Result='INSTALLED'}
        }
        'Configure' {
            $script:rolloutOperation = 'ConfigureBaseline'
            Assert-NewCheckpoint 'configured'
            $null = Read-Checkpoint 'identity'
            Assert-RolloutBaselineArtifact
            Assert-RolloutOffHttp
            $null = Invoke-GlobalControls $false ([DBNull]::Value) (Read-Checkpoint 'sql-off')
            $before = Read-Checkpoint $baselineOff
            $script:rolloutOperation = 'ConfigureProjectSettings'
            $after = New-TenantSettingsAppProjection $before $false (Read-Checkpoint 'settings-secret')['Password']
            Write-Checkpoint 'candidate-app-off' $after
            $script:rolloutOperation = 'CaptureWorkerLogOffsets'
            $script:offOffsets = (Get-PilotWorker @{} -CaptureOnly)['Offsets']
            $script:rolloutOperation = 'ConfigureWriteAndReadback'
            Set-ReviewedSettings $before $after
            $script:rolloutOperation = 'ResidentBootReadback'
            Wait-PilotBoot $false -FailOnFatal -AllowWarmup:$resume
            if ($resume) {
                Assert-RolloutOffHttp
                Assert-RolloutBaselineArtifact
                Assert-SettingsMatch $after
            }
            Write-Checkpoint 'configured' @{Result='VERIFIED'}
        }
        'Deploy' {
            $script:rolloutOperation = 'DeployBaseline'
            Assert-NewCheckpoint 'deployed'
            $null = Read-Checkpoint 'configured'
            Assert-Original
            Assert-PilotOffHttp
            Assert-SettingsMatch (Read-Checkpoint 'candidate-app-off')
            $null = Invoke-GlobalControls $false ([DBNull]::Value) (Read-Checkpoint 'sql-off')
            $script:rolloutOperation = 'DeployCandidateArtifact'
            Publish-CandidateJar $ServerJar $plan['CandidateName'] $plan['CandidateSHA256']
            $script:rolloutOperation = 'CaptureWorkerLogOffsets'
            $script:offOffsets = (Get-PilotWorker @{} -CaptureOnly)['Offsets']
            Write-Checkpoint 'deploy-intent' @{Result='STARTUP_SWITCH_ATTEMPTING'}
            $script:rolloutOperation = 'DeployStartupWriteAndReadback'
            Set-ApiStartup $plan['OriginalStartup'] $plan['CandidateStartup']
            $script:rolloutOperation = 'ResidentBootReadback'
            $script:rolloutOperation = 'ResidentBootReadback'
        Wait-PilotBoot $false -FailOnFatal
            Assert-Candidate $plan['CandidateStartup']
            Write-Checkpoint 'deployed' @{Result='VERIFIED'}
        }
        'Attest' {
            $script:rolloutOperation = 'AttestBaseline'
            Assert-NewCheckpoint 'attested'
            if ($resume) { $null = Read-Checkpoint 'configured' }
            else { $null = Read-Checkpoint 'deployed' }
            Assert-RolloutOffHttp
            Assert-Candidate $plan['CandidateStartup']
            $null = Invoke-GlobalControls $false ([DBNull]::Value) (Read-Checkpoint 'sql-off')
            $settings = Read-Checkpoint 'candidate-app-off'
            Assert-SettingsMatch $settings
            . (Join-Path $files 'Invoke-NativeAttestation.ps1')
            Invoke-TenantSettingsNativeAttestation $root $state $ServerJar $plan['CandidateSHA256'] $settings -WithSettings -Stage $Stage
            Assert-SettingsMatch $settings
            Assert-Candidate $plan['CandidateStartup']
            $null = Invoke-GlobalControls $false ([DBNull]::Value) (Read-Checkpoint 'sql-off')
            Write-Checkpoint 'attested' @{Result='VERIFIED'}
        }
        'Reactivate' {
            $script:rolloutOperation = 'ReactivateBaseline'
            Assert-NewCheckpoint 'sql-on'
            $null = Read-Checkpoint 'attested'
            Assert-Candidate $plan['CandidateStartup']
            Assert-RolloutOffHttp
            if ($resume -and (Get-DeployedJarHash $plan['OriginalName']) -cne $plan['OriginalSHA256']) {
                throw 'ORIGINAL_ARTIFACT_DRIFT'
            }
            $off = Read-Checkpoint 'candidate-app-off'
            Assert-SettingsMatch $off
            $script:rolloutOperation = 'ReactivateProjectSettings'
            $on = New-TenantSettingsAppProjection $off $true ''
            Write-Checkpoint 'candidate-app-on' $on
            Write-Checkpoint 'sql-on-intent' (Read-Checkpoint 'sql-off')
            Write-Checkpoint 'sql-on' (Invoke-GlobalControls $false $true (Read-Checkpoint 'sql-off'))
            $script:rolloutOperation = 'CaptureWorkerLogOffsets'
            $activationOffsets = (Get-PilotWorker @{} -CaptureOnly)['Offsets']
            $script:rolloutOperation = 'ReactivateAppWriteAndReadback'
            Set-ReviewedSettings $off $on
            $script:rolloutOperation = 'ResidentBootReadback'
            Wait-PilotBoot $true -AllowWarmup:$resume
            $script:rolloutOperation = 'ReactivationDiscoveryReadback'
            $metadata = Invoke-PilotHttp '/.well-known/oauth-protected-resource/mcp'
            if ($metadata.Status -ne 200 -or $metadata.Cookie -or $metadata.Json.resource -cne "$origin/mcp" -or
                @($metadata.Json.authorization_servers).Count -ne 1 -or $metadata.Json.authorization_servers[0] -cne "$origin/oauth/mcp") {
                throw 'PRODUCTION_RESOURCE_METADATA_BINDING_REQUIRED'
            }
            $null = Invoke-GlobalControls $true ([DBNull]::Value) (Read-Checkpoint 'sql-on')
            if ($resume) {
                Assert-Candidate $plan['CandidateStartup']
                Assert-SettingsMatch $on
            }
            Write-Checkpoint 'reactivated' @{Result='VERIFIED'}
        }
        'RecoverOff' { Invoke-RolloutOffRecovery }
        'RestoreServer' { Restore-RolloutServer }
    }
} catch {
    Write-Warning -WarningAction Continue (Format-TenantSettingsFailure $root $Stage $script:rolloutOperation $_)
    if ($script:rolloutOperation -ceq 'ResidentBootReadback' -and $lastBootDiagnostic) {
        Write-Warning -WarningAction Continue ('Resident markers started={0} ready={1} disabled={2} fatal={3}' -f
            $lastBootDiagnostic.Started,$lastBootDiagnostic.Ready,$lastBootDiagnostic.Disabled,$lastBootDiagnostic.Fatal)
    }
    if ($stageApproved -and $client -and $Stage -ceq 'Reactivate' -and (Test-Checkpoint 'sql-on-intent')) {
        try { Invoke-RolloutOffRecovery; Write-Warning -WarningAction Continue 'Reactivation failed. Global and application OFF verified.' }
        catch { Write-Warning -WarningAction Continue 'Reactivation failed. OFF unconfirmed. Run RecoverOff.' }
    }
    if ($stageApproved -and $client -and $Stage -ceq 'Deploy' -and (Test-Checkpoint 'deploy-intent')) {
        try { Restore-RolloutServer; Write-Warning -WarningAction Continue 'Deployment failed. Previous API and OFF settings verified.' }
        catch {
            Write-Warning -WarningAction Continue (Format-TenantSettingsFailure $root $Stage $script:rolloutOperation $_)
            Write-Warning -WarningAction Continue 'Deployment failed. Previous API unconfirmed. Run RecoverOff, then RestoreServer.'
        }
    }
    throw 'PRODUCTION_STAGE_FAILED_RECONCILE_BEFORE_RETRY'
} finally {
    $token = $null
    foreach ($resource in @($ownerPassword,$publicClient,$client) + $locks.ToArray()) {
        if ($resource) {
            try { $resource.Dispose() }
            catch {
                $cleanupFailed = $true
                Write-Warning -WarningAction Continue (Format-TenantSettingsFailure $root $Stage 'ReleaseLocalResources' $_)
            }
        }
    }
}
if ($cleanupFailed) { throw 'PRODUCTION_STAGE_FAILED_RECONCILE_BEFORE_RETRY' }
Write-Output "SHALE_MCP_SETTINGS_${Stage}: VERIFIED"
