# Windows-only offline test. Real DPAPI and Capture with entirely synthetic inputs.
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
if (-not $IsWindows) { throw 'WINDOWS_DPAPI_FIXTURE_REQUIRED' }
. (Join-Path $PSScriptRoot 'QuotaRelease.ps1')
. (Join-Path $PSScriptRoot 'ProductionDormantConfiguration.ps1')
. (Join-Path $PSScriptRoot 'DisconnectRelease.ps1')
$ast=[Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot 'Start-DisconnectRelease.ps1'),[ref]$null,[ref]$null)
foreach($name in 'Save-ReleaseState','Read-ReleaseState') {
    $def=$ast.Find({$args[0] -is [Management.Automation.Language.FunctionDefinitionAst] -and $args[0].Name -ceq $name},$false)
    . ([scriptblock]::Create($def.Extent.Text))
}
function Expect-Failure([scriptblock]$Operation,[string]$Expected) {
    try { & $Operation | Out-Null } catch { if ($_.Exception.Message -ceq $Expected) { return }; throw }
    throw "Expected $Expected"
}

$fixture=(New-Item -ItemType Directory -Path (Join-Path ([IO.Path]::GetTempPath()) ('pr2028-capture-offline-'+[guid]::NewGuid().ToString('N')))).FullName
try {
    $binding='SYNTHETIC_CAPTURE_ONLY'
    $baseline=@{Control=@{Enabled=$true;ProductVersion='0000000000000001';PolicyDigest='B'*64}
        Fingerprints=@(@{Name='AiReserveQuotaV1';Variant='BASELINE';Format='CRLF';SHA256='D'*64})
        Worker=@{Instance='synthetic-instance';Process='1:2';SHA256='A'*64}}
    $old=(New-Item -ItemType Directory -Path (Join-Path $fixture 'old')).FullName
    $flat=@{ONLY_SYNTHETIC='true'}
    $null=Save-DormantSettingsBackup $flat (Join-Path $old 'app-on.dpapi.json') $binding
    $null=Save-DormantSettingsBackup $flat (Join-Path $old 'app-off.dpapi.json') $binding
    $oldBaseline=Join-Path $old 'baseline.dpapi.json'
    Expect-Failure { Save-DormantSettingsBackup $baseline $oldBaseline $binding } 'AZURE_STRING_SETTINGS_REQUIRED'
    if (-not (Test-Path -LiteralPath $oldBaseline) -or (Test-Path -LiteralPath (Join-Path $old 'plan.dpapi.json'))) {
        throw 'EXPECTED_PARTIAL_CAPTURE_FILE_PATTERN'
    }

    $state=(New-Item -ItemType Directory -Path (Join-Path $fixture 'corrected')).FullName
    $plan=$null
    $QuotaRelease=$true
    $ReviewedCommit='a'*40
    $pins=Get-QuotaReleasePins
    $origin='https://synthetic-api.invalid';$webOrigin='https://synthetic-web.invalid'
    $ApiJar=Join-Path $fixture 'fake-candidate.jar';$BaselineJar=Join-Path $fixture 'fake-original.jar'
    Set-Content -LiteralPath $ApiJar 'synthetic candidate'
    Set-Content -LiteralPath $BaselineJar 'synthetic original'
    function Assert-DisconnectReleaseHash($Path,$Hash) {
        if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) { throw 'FIXTURE_ARTIFACT_MISSING' }
    }
    function Get-PilotSettings {
        @{SPRING_PROFILES_ACTIVE='azure'; SHALE_AI_CIMD_CONTRACTVERSION='UNTIL_REVOKED_V1'
            SHALE_AI_DATA_CONTRACTVERSION='V2';SHALE_AI_DATA_DATABASE='Shale';SHALE_AI_OAUTH_IDENTITY='PRODUCTION'
            SHALE_AI_OAUTH_PUBLICORIGIN=$origin;SHALE_AI_OAUTH_BROWSERORIGIN=$webOrigin;SHALE_AI_ACCEPTANCE_SLOWVERIFICATION='false'}
    }
    function New-TenantSettingsAppProjection($On,$Serving,$Secret) { @{SYNTHETIC_ONLY='false'} }
    function Assert-TenantSettingsResumeOff($Settings) {}
    function Get-ReleaseStartup { "java -jar /home/site/wwwroot/shale-mcp-pr2026-$($pins.Original.ToLowerInvariant()).jar" }
    function Get-TenantSettingsResumeJar($Startup) { Split-Path $Startup -Leaf }
    function Read-Controls($Expected) { $baseline.Control }
    function Read-QuotaCatalog { @{Variant='BASELINE';Fingerprints=$baseline.Fingerprints} }
    function Read-Catalog { $script:releaseCheck='SqlCatalog';'V2' }
    function Assert-ReleaseApi($App,$Artifact) {}
    function Read-QuotaWorker($Name,$Expected) { $baseline.Worker }
    function Copy-ReleaseOriginal($Name,$Destination) { Copy-Item -LiteralPath $BaselineJar -Destination $Destination }

    if ((Capture-QuotaRelease).Result -cne 'VERIFIED' -or $script:releaseCheck -cne 'QuotaCaptureEvidence') { throw 'CAPTURE_DID_NOT_COMPLETE' }
    $saved=Read-ReleaseState 'baseline'
    if (-not ($saved.Control.Enabled -is [bool]) -or $saved.Control.Enabled -ne $true -or
        $saved.Worker.Process -cne '1:2' -or (Get-QuotaFingerprint $saved.Fingerprints) -cne (Get-QuotaFingerprint $baseline.Fingerprints) -or
        (Read-ReleaseState 'plan').BaselineFingerprint -cne (Get-QuotaFingerprint $baseline.Fingerprints)) {
        throw 'STRUCTURED_CAPTURE_RECEIPT_CHANGED'
    }
    Expect-Failure { Save-ReleaseState 'baseline' $baseline } 'FRESH_WINDOWS_SETTINGS_BACKUP_REQUIRED'
    Expect-Failure { Read-DormantSettingsBackup (Join-Path $state 'baseline.dpapi.json') "$binding|other" } 'SETTINGS_BACKUP_BINDING_REFUSED'
    $wrong=[Text.Encoding]::UTF8.GetBytes('synthetic unexpected plaintext')
    Expect-Failure { Read-DormantSettingsBackup (Join-Path $state 'baseline.dpapi.json') "$binding|baseline" -ExpectedPlaintext $wrong } 'SETTINGS_BACKUP_ROUNDTRIP_FAILED'
    Write-Output 'PASS DPAPI Capture reproduces previous partial write, verifies nested receipts, completes plan, and refuses overwrite, wrong binding and mismatched plaintext.'
} finally {
    $actual=(Resolve-Path -LiteralPath $fixture).Path
    $temp=(Resolve-Path -LiteralPath ([IO.Path]::GetTempPath())).Path.TrimEnd('\')
    if ((Split-Path $actual -Parent) -ieq $temp -and (Split-Path $actual -Leaf) -cmatch '^pr2028-capture-offline-[a-f0-9]{32}$') {
        Remove-Item -LiteralPath $actual -Recurse -Force
    }
}
