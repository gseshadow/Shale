#Requires -Version 7.5
[CmdletBinding()]
param(
    [ValidateSet('Review','Capture','Quiesce','Schema','Identity','Configure','Deploy','Attest','Reactivate','RecoverOff','RestoreServer')]
    [string]$Stage = 'Review',
    [string]$StateDirectory,
    [string]$ServerJar,
    [ValidatePattern('^[0-9a-fA-F]{64}$')][string]$ServerSHA256,
    [ValidatePattern('^[0-9a-fA-F]{64}$')][string]$OriginalSHA256
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$sqlRoot = Join-Path $root 'docs/sql/ai-integration'
$files = Join-Path $PSScriptRoot 'tenant-settings'
. (Join-Path $PSScriptRoot 'ProductionStanding.ps1')
. (Join-Path $PSScriptRoot 'ProductionDormantConfiguration.ps1')
. (Join-Path $PSScriptRoot 'RememberedSchema.ps1')
. (Join-Path $PSScriptRoot 'TenantSettingsRollout.ps1')
. (Join-Path $root 'build/azure-mcp-acceptance/HermesProcess.ps1')
. (Join-Path $PSScriptRoot 'ProductionStandingAdapters.ps1')

if ($Stage -ceq 'Review') {
    git -C $root log -1 --format='Review source: %H'
    if ($LASTEXITCODE) { throw 'SOURCE_COMMIT_REQUIRED' }
    Get-FileHash (Join-Path $sqlRoot 'tenant-policy-settings-v1.sql'),
        (Join-Path $sqlRoot 'until-revoked-mcp-v1-verify.sql'),
        (Join-Path $files 'install-identity.sql'), (Join-Path $files 'controls.sql') |
        Format-List Algorithm,Hash,Path
    Write-Output 'Review only. Production SQL, Azure, and client acceptance were not contacted.'
    return
}
if (-not $IsWindows -or -not $StateDirectory) { throw 'WINDOWS_PRIVATE_STATE_DIRECTORY_REQUIRED' }
$work = (Resolve-Path (Join-Path $root 'work')).Path
$state = (Resolve-Path -LiteralPath $StateDirectory).Path
if ((Split-Path $state -Parent) -ine $work -or (Split-Path $state -Leaf) -notmatch '^mcp-settings-[a-f0-9]{32}$' -or
    ((Get-Item -LiteralPath $state).Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw 'PRIVATE_ROLLOUT_STATE_PATH_REQUIRED' }
$checkout = (git -C $root rev-parse HEAD | Select-Object -First 1)
if ($LASTEXITCODE -or (git -C $root status --porcelain --untracked-files=no)) { throw 'REVIEWED_CLEAN_CHECKOUT_REQUIRED' }
$approval = Read-Host "Type SHALE_MCP_SETTINGS_${Stage} to run the reviewed production stage"
if ($approval -cne "SHALE_MCP_SETTINGS_${Stage}") { throw 'STAGE_APPROVAL_REQUIRED' }

$appId = '/subscriptions/cd334e90-1e97-4b68-b4e3-80bf7b438546/resourceGroups/Shale/providers/Microsoft.Web/sites/shale-api'
$arm = 'https://management.azure.com' + $appId
$scm = 'https://shale-api-hsd6hrcya0g4amhv.scm.southcentralus-01.azurewebsites.net'
$origin = 'https://api.myshale.com'
$binding = "ShaleTenantSettingsV1|$appId|$(Split-Path $state -Leaf)"
$client = $null
$publicClient = $null
$ownerSql = $null
$ownerPassword = $null
$locks = [Collections.Generic.List[IDisposable]]::new()
$activationOffsets = @{}
$offOffsets = @{}
$lastBootDiagnostic = $null

function Get-CheckpointPath([string]$Name) { return Join-Path $state ($Name + '.dpapi.json') }
function Write-Checkpoint([string]$Name, $Values) {
    $null = Save-DormantSettingsBackup $Values (Get-CheckpointPath $Name) "$binding|$Name"
}
function Read-Checkpoint([string]$Name) {
    return Read-DormantSettingsBackup (Get-CheckpointPath $Name) "$binding|$Name"
}
function Test-Checkpoint([string]$Name) { return Test-Path -LiteralPath (Get-CheckpointPath $Name) }
function Assert-NewCheckpoint([string]$Name) {
    if (Test-Checkpoint $Name) { throw 'STAGE_ALREADY_RECORDED' }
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
    if ($Name -cnotmatch '^shale-mcp-(?:dormant-[a-f0-9]{32}|settings-[a-f0-9]{64})\.jar$') { throw 'UNREVIEWED_JAR_NAME' }
    $result = (Invoke-PilotScm "sha256sum /home/site/wwwroot/$Name").Trim()
    if ($result -cnotmatch '^[a-f0-9]{64}  /home/site/wwwroot/') { throw 'JAR_HASH_READBACK_REQUIRED' }
    return $result.Substring(0, 64).ToUpperInvariant()
}
function Set-ApiStartup([string]$Before, [string]$After) {
    if ((Get-ApiStartup) -cne $Before) { throw 'STARTUP_POINTER_DRIFT' }
    $null = Invoke-PrivateConfigurationApi 'PATCH' ($arm + '/config/web?api-version=2024-11-01') @{properties=@{appCommandLine=$After}}
    if ((Get-ApiStartup) -cne $After) { throw 'STARTUP_READBACK_FAILED' }
    $null = Invoke-PrivateConfigurationApi 'POST' ($arm + '/restart?api-version=2024-11-01')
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
    Open-OwnerCredential
    $connection = [System.Data.SqlClient.SqlConnection]::new(
        'Server=tcp:shale.database.windows.net,1433;Database=Shale;Encrypt=True;TrustServerCertificate=False;Pooling=False;ConnectRetryCount=0',
        $ownerSql)
    try {
        $connection.Open()
        $command = $connection.CreateCommand()
        try {
            $command.CommandTimeout = 180
            $command.CommandText = "SET ANSI_NULLS ON; SET ANSI_PADDING ON; SET ANSI_WARNINGS ON; SET ARITHABORT ON; SET CONCAT_NULL_YIELDS_NULL ON; SET QUOTED_IDENTIFIER ON; SET NUMERIC_ROUNDABORT OFF;`n" + $Sql
            foreach ($key in $Parameters.Keys) {
                $arg = $Parameters[$key]
                $parameter = $command.Parameters.Add("@$key", [System.Data.SqlDbType]$arg[0], $arg[1])
                $parameter.Value = $arg[2]
            }
            $reader = $command.ExecuteReader()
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
    } catch { throw 'PRODUCTION_SQL_STAGE_FAILED_RECONCILE_BEFORE_RETRY' }
    finally { $connection.Dispose() }
}
function Invoke-GlobalControls([bool]$From, $To = [DBNull]::Value, $Snapshot = $null) {
    $version = [DBNull]::Value
    $digest = [DBNull]::Value
    if ($Snapshot) {
        $version = [Convert]::FromHexString($Snapshot['ProductVersion'])
        $digest = [Convert]::FromHexString($Snapshot['PolicyDigest'])
    }
    $rows = @(Invoke-RolloutSql (Get-Content -Raw (Join-Path $files 'controls.sql')) @{
        FromEnabled=@('Bit',0,$From); ToEnabled=@('Bit',0,$To); ExpectedVersion=@('VarBinary',8,$version)
        ExpectedPolicyDigest=@('VarBinary',32,$digest); Correlation=@('UniqueIdentifier',0,[guid]::NewGuid())
    })
    if ($rows.Count -ne 1) { throw 'CONTROL_READBACK_REQUIRED' }
    return @{ProductVersion=[Convert]::ToHexString($rows[0]['ProductVersion']); PolicyDigest=[Convert]::ToHexString($rows[0]['PolicyDigest'])}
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
function Restore-RolloutAppOff($Off, $On) {
    $current = Get-SettingsFingerprint (Get-PilotSettings)
    if ($current -ceq (Get-SettingsFingerprint $Off)) { Assert-PilotOffHttp; return }
    if ($current -cne (Get-SettingsFingerprint $On)) { throw 'UNKNOWN_SETTINGS_DRIFT_NO_OVERWRITE' }
    $script:offOffsets = (Get-PilotWorker @{} -CaptureOnly)['Offsets']
    Set-ReviewedSettings $On $Off
    Wait-PilotBoot $false -FailOnFatal
}
function Invoke-RolloutOffRecovery {
    $fail = $false
    try {
        if (Test-Checkpoint 'sql-recovered-off') { $null = Invoke-GlobalControls $false ([DBNull]::Value) (Read-Checkpoint 'sql-recovered-off') }
        elseif ((Test-Checkpoint 'sql-on') -or (Test-Checkpoint 'sql-on-intent') -or (Test-Checkpoint 'sql-off-intent')) {
            $now = $null
            try { $now = Invoke-GlobalControls $true }
            catch { $null = Invoke-GlobalControls $false }
            if ($now) {
                if ((Test-Checkpoint 'sql-on') -and
                    $now['ProductVersion'] -cne (Read-Checkpoint 'sql-on')['ProductVersion']) { throw 'CONTROL_CONCURRENT_DRIFT' }
                # Explicit recovery can fence a lost SQL acknowledgement at the current version.
                # It never reuses an old tenant-policy snapshot after Settings has been available.
                Write-Checkpoint 'sql-recovered-off' (Invoke-GlobalControls $true $false $now)
            }
        }
        else { $null = Invoke-GlobalControls $false }
    } catch { $fail = $true; Write-Warning 'SQL OFF unconfirmed. Reconcile before proceeding.' }
    try {
        if (Test-Checkpoint 'candidate-app-on') {
            Restore-RolloutAppOff (Read-Checkpoint 'candidate-app-off') (Read-Checkpoint 'candidate-app-on')
        } elseif (Test-Checkpoint 'candidate-app-off') {
            try { Assert-SettingsMatch (Read-Checkpoint 'candidate-app-off') }
            catch { Assert-SettingsMatch (Read-Checkpoint 'original-app-off') }
            Assert-PilotOffHttp
        } else {
            Restore-RolloutAppOff (Read-Checkpoint 'original-app-off') (Read-Checkpoint 'original-app')
        }
    } catch { $fail = $true; Write-Warning 'Application OFF unconfirmed. Reconcile before proceeding.' }
    if ($fail) { throw 'OFF_RECOVERY_NOT_CONFIRMED' }
}
function Restore-RolloutServer {
    $null = Invoke-GlobalControls $false
    $startup = Get-ApiStartup
    if ($startup -ceq $plan['CandidateStartup']) {
        if ((Get-DeployedJarHash $plan['OriginalName']) -cne $plan['OriginalSHA256']) { throw 'ORIGINAL_ARTIFACT_DRIFT' }
        $offOffsets = (Get-PilotWorker @{} -CaptureOnly)['Offsets']
        Assert-SettingsMatch (Read-Checkpoint 'candidate-app-off')
        Set-ApiStartup $plan['CandidateStartup'] $plan['OriginalStartup']
        Wait-PilotBoot $false -FailOnFatal
    }
    Assert-Original
    $originalOff = Read-Checkpoint 'original-app-off'
    if ((Get-SettingsFingerprint (Get-PilotSettings)) -cne (Get-SettingsFingerprint $originalOff)) {
        $offOffsets = (Get-PilotWorker @{} -CaptureOnly)['Offsets']
        Set-ReviewedSettings (Read-Checkpoint 'candidate-app-off') $originalOff
        Wait-PilotBoot $false -FailOnFatal
    }
    Assert-PilotOffHttp
}
try {
    foreach ($lock in @('production-mcp-installation.lock','production-mcp-inventory.lock')) {
        $locks.Add([IO.File]::Open((Join-Path $work $lock), 'OpenOrCreate', 'ReadWrite', 'None'))
    }
    foreach ($entry in @($state, (Join-Path $state 'native'))) {
        if (-not (Test-Path -LiteralPath $entry)) { continue }
        if ((Get-Item -LiteralPath $entry).Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'PRIVATE_ROLLOUT_PATH_REQUIRED' }
    }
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

    if ($Stage -cne 'Capture') {
        if (-not (Get-Acl -LiteralPath $state).AreAccessRulesProtected) { throw 'PRIVATE_DIRECTORY_ACL_NOT_CONFIRMED' }
        $plan = Read-Checkpoint 'plan'
        if ($plan['Source'] -cne $checkout) { throw 'ROLLOUT_SOURCE_DRIFT' }
    }
    switch -CaseSensitive ($Stage) {
        'Capture' {
            Protect-ProductionStandingDirectory -SettingsDirectory $state
            Assert-NewCheckpoint 'plan'
            $original = Get-ApiStartup
            $candidateHash = $ServerSHA256.ToUpperInvariant()
            $name = "shale-mcp-settings-$($candidateHash.ToLowerInvariant()).jar"
            $next = Get-TenantSettingsStartup $original $name
            $old = [regex]::Match($original, 'shale-mcp-dormant-[a-f0-9]{32}\.jar').Value
            if ((Get-DeployedJarHash $old) -cne $OriginalSHA256.ToUpperInvariant() -or
                (Get-FileHash -LiteralPath $ServerJar).Hash -cne $candidateHash) { throw 'REVIEWED_ARTIFACT_HASH_REQUIRED' }
            Assert-PilotOrdinaryHealth
            $settings = Get-PilotSettings
            if ($settings['SPRING_PROFILES_ACTIVE'] -cne 'azure' -or $settings['SHALE_AI_CIMD_CONTRACTVERSION'] -cne 'UNTIL_REVOKED_V1' -or
                $settings['SHALE_AI_ACCEPTANCE_SLOWVERIFICATION'] -cne 'false' -or
                $settings['SHALE_AI_DATA_CONTRACTVERSION'] -cne 'V2' -or
                $settings['SHALE_AI_DATA_DATABASE'] -cne 'Shale' -or $settings['SHALE_AI_OAUTH_IDENTITY'] -cne 'PRODUCTION' -or
                $settings['SHALE_AI_OAUTH_PUBLICORIGIN'] -cne $origin -or $settings['SHALE_AI_OAUTH_BROWSERORIGIN'] -cne 'https://app.myshale.com') {
                throw 'REVIEWED_PRODUCTION_CONFIGURATION_REQUIRED'
            }
            foreach ($key in $settings.Keys) {
                $normalized = $key -replace '[^a-zA-Z0-9]', ''
                if ($normalized -imatch '^SHALEAI(?:TENANTPOLICYSETTINGS|CIMDRUNTIMETENANTPOLICYSETTINGS)' -or
                    ($key -imatch '^(JAVA_OPTS|JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS|SPRING_APPLICATION_JSON|SPRING_CONFIG_.*|SPRING_MAIN_.*)$' -and $settings[$key])) {
                    throw 'PREEXISTING_SETTINGS_OR_OVERRIDE_REQUIRES_REVIEW'
                }
            }
            if ((Get-SettingsFingerprint (New-TenantSettingsAppProjection $settings $true '')) -cne (Get-SettingsFingerprint $settings)) {
                throw 'REVIEWED_STANDING_ON_BASELINE_REQUIRED'
            }
            $sql = Invoke-GlobalControls $true
            Write-Checkpoint 'original-app' $settings
            Write-Checkpoint 'original-sql' $sql
            Write-Checkpoint 'plan' @{Source=$checkout; OriginalStartup=$original; OriginalName=$old; OriginalSHA256=$OriginalSHA256.ToUpperInvariant();
                CandidateStartup=$next; CandidateName=$name; CandidateSHA256=$candidateHash}
        }
        'Quiesce' {
            Assert-NewCheckpoint 'sql-off'
            Assert-Original
            $on = Read-Checkpoint 'original-app'
            Assert-SettingsMatch $on
            $off = New-TenantSettingsAppProjection $on $false ''
            Write-Checkpoint 'original-app-off' $off
            Write-Checkpoint 'sql-off-intent' (Read-Checkpoint 'original-sql')
            Write-Checkpoint 'sql-off' (Invoke-GlobalControls $true $false (Read-Checkpoint 'original-sql'))
            Restore-RolloutAppOff $off $on
        }
        'Schema' {
            Assert-NewCheckpoint 'schema'
            Assert-PilotOffHttp
            Assert-SettingsMatch (Read-Checkpoint 'original-app-off')
            $null = Invoke-GlobalControls $false ([DBNull]::Value) (Read-Checkpoint 'sql-off')
            . (Join-Path $files 'Invoke-NativeAttestation.ps1')
            Invoke-TenantSettingsNativeAttestation $root $state $ServerJar $plan['CandidateSHA256'] (Read-Checkpoint 'original-app-off')
            Assert-Original
            Assert-SettingsMatch (Read-Checkpoint 'original-app-off')
            $null = Invoke-RolloutSql (Get-Content -Raw (Join-Path $sqlRoot 'tenant-policy-settings-v1.sql'))
            Write-Checkpoint 'schema' @{Result='INSTALLED'}
        }
        'Identity' {
            Assert-NewCheckpoint 'identity'
            $null = Read-Checkpoint 'schema'
            Assert-PilotOffHttp
            Assert-SettingsMatch (Read-Checkpoint 'original-app-off')
            $null = Invoke-GlobalControls $false ([DBNull]::Value) (Read-Checkpoint 'sql-off')
            Assert-NewCheckpoint 'settings-secret'
            $entropy = [byte[]]::new(48)
            try {
                [Security.Cryptography.RandomNumberGenerator]::Fill($entropy)
                Write-Checkpoint 'settings-secret' @{Password=('A!a1' + [Convert]::ToBase64String($entropy))}
            } finally { [Security.Cryptography.CryptographicOperations]::ZeroMemory($entropy) }
            $catalog = Get-Content -Raw (Join-Path $root 'shale-data/src/main/resources/ai/tenant-policy-settings-v1-verify.sql')
            $identitySql = (Get-Content -Raw (Join-Path $files 'install-identity.sql')).Replace('/* SETTINGS_CATALOG_VERIFICATION */', $catalog)
            $null = Invoke-RolloutSql $identitySql @{SettingsPassword=@('NVarChar',128,(Read-Checkpoint 'settings-secret')['Password'])}
            Write-Checkpoint 'identity' @{Result='INSTALLED'}
        }
        'Configure' {
            Assert-NewCheckpoint 'configured'
            $null = Read-Checkpoint 'identity'
            Assert-Original
            Assert-PilotOffHttp
            $null = Invoke-GlobalControls $false ([DBNull]::Value) (Read-Checkpoint 'sql-off')
            $before = Read-Checkpoint 'original-app-off'
            $after = New-TenantSettingsAppProjection $before $false (Read-Checkpoint 'settings-secret')['Password']
            Write-Checkpoint 'candidate-app-off' $after
            $offOffsets = (Get-PilotWorker @{} -CaptureOnly)['Offsets']
            Set-ReviewedSettings $before $after
            Wait-PilotBoot $false -FailOnFatal
            Write-Checkpoint 'configured' @{Result='VERIFIED'}
        }
        'Deploy' {
            Assert-NewCheckpoint 'deployed'
            $null = Read-Checkpoint 'configured'
            Assert-Original
            Assert-PilotOffHttp
            Assert-SettingsMatch (Read-Checkpoint 'candidate-app-off')
            $null = Invoke-GlobalControls $false ([DBNull]::Value) (Read-Checkpoint 'sql-off')
            Publish-CandidateJar $ServerJar $plan['CandidateName'] $plan['CandidateSHA256']
            $offOffsets = (Get-PilotWorker @{} -CaptureOnly)['Offsets']
            Write-Checkpoint 'deploy-intent' @{Result='STARTUP_SWITCH_ATTEMPTING'}
            Set-ApiStartup $plan['OriginalStartup'] $plan['CandidateStartup']
            Wait-PilotBoot $false -FailOnFatal
            Assert-Candidate $plan['CandidateStartup']
            Write-Checkpoint 'deployed' @{Result='VERIFIED'}
        }
        'Attest' {
            Assert-NewCheckpoint 'attested'
            $null = Read-Checkpoint 'deployed'
            Assert-PilotOffHttp
            Assert-Candidate $plan['CandidateStartup']
            $null = Invoke-GlobalControls $false ([DBNull]::Value) (Read-Checkpoint 'sql-off')
            $settings = Read-Checkpoint 'candidate-app-off'
            Assert-SettingsMatch $settings
            . (Join-Path $files 'Invoke-NativeAttestation.ps1')
            Invoke-TenantSettingsNativeAttestation $root $state $ServerJar $plan['CandidateSHA256'] $settings -WithSettings
            Assert-SettingsMatch $settings
            Assert-Candidate $plan['CandidateStartup']
            Write-Checkpoint 'attested' @{Result='VERIFIED'}
        }
        'Reactivate' {
            Assert-NewCheckpoint 'sql-on'
            $null = Read-Checkpoint 'attested'
            Assert-Candidate $plan['CandidateStartup']
            Assert-PilotOffHttp
            $off = Read-Checkpoint 'candidate-app-off'
            Assert-SettingsMatch $off
            $on = New-TenantSettingsAppProjection $off $true ''
            Write-Checkpoint 'candidate-app-on' $on
            Write-Checkpoint 'sql-on-intent' (Read-Checkpoint 'sql-off')
            Write-Checkpoint 'sql-on' (Invoke-GlobalControls $false $true (Read-Checkpoint 'sql-off'))
            $activationOffsets = (Get-PilotWorker @{} -CaptureOnly)['Offsets']
            Set-ReviewedSettings $off $on
            Wait-PilotBoot $true
            $metadata = Invoke-PilotHttp '/.well-known/oauth-protected-resource/mcp'
            if ($metadata.Status -ne 200 -or $metadata.Cookie -or $metadata.Json.resource -cne "$origin/mcp" -or
                @($metadata.Json.authorization_servers).Count -ne 1 -or $metadata.Json.authorization_servers[0] -cne "$origin/oauth/mcp") {
                throw 'PRODUCTION_RESOURCE_METADATA_BINDING_REQUIRED'
            }
            $null = Invoke-GlobalControls $true ([DBNull]::Value) (Read-Checkpoint 'sql-on')
            Write-Checkpoint 'reactivated' @{Result='VERIFIED'}
        }
        'RecoverOff' { Invoke-RolloutOffRecovery }
        'RestoreServer' { Restore-RolloutServer }
    }
    Write-Output "SHALE_MCP_SETTINGS_${Stage}: VERIFIED"
} catch {
    $message = $_.Exception.Message
    if ($Stage -ceq 'Reactivate' -and (Test-Checkpoint 'sql-on-intent')) {
        try { Invoke-RolloutOffRecovery; Write-Warning 'Reactivation failed. Global and application OFF verified.' }
        catch { Write-Warning 'Reactivation failed. OFF unconfirmed. Run RecoverOff.' }
    }
    if ($Stage -ceq 'Deploy' -and (Test-Checkpoint 'deploy-intent')) {
        try { Restore-RolloutServer; Write-Warning 'Deployment failed. Previous API and OFF settings verified.' }
        catch { Write-Warning 'Deployment failed. Previous API unconfirmed. Run RecoverOff, then RestoreServer.' }
    }
    if ($message -cmatch '^[A-Z][A-Z0-9_]{5,100}$') { throw $message }
    throw 'PRODUCTION_STAGE_FAILED_RECONCILE_BEFORE_RETRY'
} finally {
    if ($ownerPassword) { $ownerPassword.Dispose() }
    if ($publicClient) { $publicClient.Dispose() }
    if ($client) { $client.Dispose() }
    foreach ($lock in $locks) { $lock.Dispose() }
}
