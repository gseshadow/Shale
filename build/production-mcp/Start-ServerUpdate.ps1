#Requires -Version 7.5
[CmdletBinding()]
param(
    [ValidateSet('Review','Capture','Stage','Deploy','Verify','RecoverOff','RestoreServer', IgnoreCase=$false)]
    [string]$Stage = 'Review',
    [string]$ServerJar,
    [ValidatePattern('^PR[0-9]+$')][string]$ReleaseId = 'PR2023',
    [ValidatePattern('^[a-f0-9]{40}$')][string]$ReviewedRunnerCommit
)
$ErrorActionPreference = 'Stop'
$WarningPreference = 'Stop'
$VerbosePreference = 'SilentlyContinue'
$DebugPreference = 'SilentlyContinue'
Set-StrictMode -Version Latest

$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
. (Join-Path $PSScriptRoot 'ProductionStanding.ps1')
. (Join-Path $PSScriptRoot 'ProductionDormantConfiguration.ps1')
. (Join-Path $PSScriptRoot 'RememberedSchema.ps1')
. (Join-Path $PSScriptRoot 'TenantSettingsRollout.ps1')
. (Join-Path $root 'build/azure-mcp-acceptance/HermesProcess.ps1')
. (Join-Path $PSScriptRoot 'ProductionStandingAdapters.ps1')
. (Join-Path $PSScriptRoot 'ProductionServerUpdate.ps1')
. (Join-Path $PSScriptRoot 'ProductionServerUpdateAdapters.ps1')

$script:appId = '/subscriptions/cd334e90-1e97-4b68-b4e3-80bf7b438546/resourceGroups/Shale/providers/Microsoft.Web/sites/shale-api'
$script:arm = 'https://management.azure.com' + $script:appId
$script:scm = 'https://shale-api-hsd6hrcya0g4amhv.scm.southcentralus-01.azurewebsites.net'
$script:origin = 'https://api.myshale.com'
$script:client = $null
$script:publicClient = $null
$script:ownerPassword = $null
$script:updateOperator = $null
$script:activationOffsets = @{}
$script:offOffsets = @{}
$script:lastBootDiagnostic = $null
$stateLock = $null
$token = $null

function Assert-UpdateOrdinaryPath([string]$Path) {
    $item = Get-Item -LiteralPath $Path -Force
    while ($item) {
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'REPARSE_POINT_REFUSED' }
        $item = if ($item -is [IO.FileInfo]) { $item.Directory } else { $item.Parent }
    }
}

function Assert-UpdateArtifact([string]$Path, [string]$Hash, [string]$Version, [string]$Time, [long]$Bytes = 0) {
    Assert-UpdateOrdinaryPath $Path
    $stream = [IO.File]::Open($Path, 'Open', 'Read', 'Read')
    try {
        if ($Bytes -and $stream.Length -ne $Bytes) { throw 'ARTIFACT_LENGTH_MISMATCH' }
        Assert-UpdateHash ([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($stream))) $Hash
        $stream.Position = 0
        $zip = [IO.Compression.ZipArchive]::new($stream, [IO.Compression.ZipArchiveMode]::Read, $true)
        try {
            $entries = @($zip.Entries | Where-Object {
                $_.FullName -cin @('META-INF/build-info.properties','BOOT-INF/classes/META-INF/build-info.properties')
            })
            if ($entries.Count -ne 1 -or $entries[0].Length -gt 8192) { throw 'BUILD_METADATA_REQUIRED' }
            $reader = [IO.StreamReader]::new($entries[0].Open())
            try { $metadata = $reader.ReadToEnd().Replace('\:', ':') -split '\r?\n' }
            finally { $reader.Dispose() }
            $values = @($metadata | Where-Object { $_ -cmatch '^build\.(?:version|time)=' })
            if ($values.Count -ne 2 -or "build.version=$Version" -cnotin $values -or "build.time=$Time" -cnotin $values) {
                throw 'BUILD_METADATA_MISMATCH'
            }
        } finally { $zip.Dispose() }
    } finally { $stream.Dispose() }
}

function Assert-UpdateLocalOriginal($Release) {
    Assert-UpdateArtifact (Join-Path $Release.StateDirectory $Release.OriginalName) $Release.OriginalHash $Release.Version $Release.OriginalBuildTime
}

function Assert-UpdateLocalArtifacts($Release, [string]$CandidatePath) {
    if (-not $CandidatePath) { throw 'ACCEPTED_CANDIDATE_JAR_REQUIRED' }
    Assert-UpdateArtifact $CandidatePath $Release.CandidateHash $Release.Version $Release.CandidateBuildTime $Release.CandidateBytes
    Assert-UpdateLocalOriginal $Release
}

function Open-UpdateState($Release, [bool]$Create) {
    $directory = $Release.StateDirectory
    Assert-UpdateOrdinaryPath $directory
    if ($Create) {
        foreach ($file in @('original-appsettings.dpapi','original-startup.dpapi','recovery-state.json')) {
            $path = Join-Path $directory $file
            Assert-UpdateOrdinaryPath $path
            if ((Get-Item -LiteralPath $path).Length -le 0) { throw 'EXISTING_RECOVERY_EVIDENCE_REQUIRED' }
        }
    }
    $script:updateState = Join-Path $directory ("server-update-v1-" + $Release.Id)
    $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User
    $system = [Security.Principal.SecurityIdentifier]::new('S-1-5-18')
    $acl = [Security.AccessControl.DirectorySecurity]::new()
    $acl.SetAccessRuleProtection($true, $false)
    foreach ($identity in @($sid,$system)) {
        $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($identity, 'FullControl',
            'ContainerInherit,ObjectInherit', 'None', 'Allow'))
    }
    if (-not (Test-Path -LiteralPath $script:updateState)) {
        if (-not $Create) { throw 'CAPTURE_STATE_REQUIRED' }
        $null = [IO.FileSystemAclExtensions]::CreateDirectory($acl, $script:updateState)
    }
    Assert-UpdateOrdinaryPath $script:updateState
    $actual = Get-Acl -LiteralPath $script:updateState
    $rules = @($actual.GetAccessRules($true, $true, [Security.Principal.SecurityIdentifier]))
    if (-not $actual.AreAccessRulesProtected -or $rules.Count -ne 2 -or
        @($rules | Where-Object {
            $_.IdentityReference -notin @($sid,$system) -or $_.AccessControlType -ne 'Allow' -or
                $_.FileSystemRights -ne [Security.AccessControl.FileSystemRights]::FullControl -or
                $_.InheritanceFlags -ne 'ContainerInherit,ObjectInherit' -or $_.PropagationFlags -ne 'None'
        }).Count -ne 0) { throw 'PRIVATE_UPDATE_STATE_ACL_REQUIRED' }
    $script:updateBinding = "ShaleServerUpdateV1|$script:appId|$script:updateState"
    $lockPath = Join-Path $script:updateState 'exclusive.lock'
    if (Test-Path -LiteralPath $lockPath) { Assert-UpdateOrdinaryPath $lockPath }
    return [IO.File]::Open($lockPath, 'OpenOrCreate', 'ReadWrite', 'None')
}

function Get-UpdateStatePath([string]$Name) {
    if ($Name -cnotmatch '\A[a-z-]+\z') { throw 'INVALID_UPDATE_RECORD' }
    return Join-Path $script:updateState ($Name + '.dpapi.json')
}

function Test-UpdateState([string]$Name) {
    if (-not (Test-Path -LiteralPath (Get-UpdateStatePath $Name))) { return $false }
    $null = Read-UpdateState $Name
    return $true
}

function Read-UpdateState([string]$Name) {
    $path = Get-UpdateStatePath $Name
    Assert-UpdateOrdinaryPath $path
    $encoded = Read-DormantSettingsBackup $path "$script:updateBinding|$Name"
    return ConvertFrom-Json -InputObject $encoded.Payload -AsHashtable -DateKind String
}

function Save-UpdateState([string]$Name, $Values) {
    $path = Get-UpdateStatePath $Name
    $temp = Join-Path $script:updateState ([guid]::NewGuid().ToString('N') + '.pending')
    # The shared helper roundtrips string-valued maps. Wrap the structured journal payload.
    $encoded = @{Payload=($Values | ConvertTo-Json -Compress -Depth 30)}
    $null = Save-DormantSettingsBackup $encoded $temp "$script:updateBinding|$Name"
    [IO.File]::Move($temp, $path)
}

function Save-UpdateMarker([string]$Name) {
    if (-not (Test-UpdateState $Name)) { Save-UpdateState $Name @{RecordedUtc=[datetime]::UtcNow.ToString('o')} }
    else { $null = Read-UpdateState $Name }
}

function Confirm-UpdateMutation([string]$Action) {
    $phrase = "SHALE_$($release.Id)_$Action"
    if ((Read-Host "With exclusive change authority, type $phrase to authorize this production write") -cne $phrase) {
        throw 'PRODUCTION_MUTATION_NOT_AUTHORIZED'
    }
}

function Confirm-UpdateSynthetic {
    Write-Host 'Complete the synthetic-only acceptance and ordinary-user smoke in the administrator runbook.'
    if ((Read-Host 'After checking the current worker and acceptance evidence, type SYNTHETIC_ACCEPTANCE_PASSED') -cne 'SYNTHETIC_ACCEPTANCE_PASSED') {
        throw 'SYNTHETIC_ACCEPTANCE_UNCONFIRMED'
    }
}

function New-UpdateHttpClient([TimeSpan]$Timeout) {
    $handler = [Net.Http.HttpClientHandler]::new()
    $handler.AllowAutoRedirect = $false
    $handler.UseCookies = $false
    $http = [Net.Http.HttpClient]::new($handler)
    $http.Timeout = $Timeout
    return $http
}

$phase = 'SOURCE'
try {
    $planFile = 'server-update-' + $ReleaseId.ToLowerInvariant() + '.json'
    $release = Get-Content -LiteralPath (Join-Path $PSScriptRoot $planFile) -Raw |
        ConvertFrom-Json -AsHashtable -DateKind String
    if ($release.Id -cne $ReleaseId -or $release.StateDirectory -cnotmatch (
            '^C:\\ShalePrivateEvidence\\' + $ReleaseId + '-production-[0-9]{8}-[0-9]{6}$')) {
        throw 'REVIEWED_RELEASE_PLAN_REQUIRED'
    }
    $git = Get-TenantSettingsGit
    $revision = Get-TenantSettingsCheckout $git $root -RequireClean
    $sourceTree = Invoke-TenantSettingsGit $git $root @('rev-parse', ($release.Source + '^{tree}'))
    $ancestry = Invoke-TenantSettingsGit $git $root @('merge-base','--is-ancestor',$release.Source,$revision)
    if ($sourceTree.ExitCode -ne 0 -or $sourceTree.Output.Trim() -cne $release.Tree -or $ancestry.ExitCode -ne 0) {
        throw 'REVIEWED_RELEASE_SOURCE_REQUIRED'
    }
    if ($Stage -ceq 'Review') {
        $phase = 'ARTIFACTS'
        Assert-UpdateLocalArtifacts $release $ServerJar
        Write-Output "REVIEW_VERIFIED runner=$revision source=$($release.Source) candidate=$($release.CandidateHash) original=$($release.OriginalHash)"
        return
    }
    if (-not $IsWindows -or $revision -cne $ReviewedRunnerCommit) { throw 'REVIEWED_RUNNER_COMMIT_REQUIRED' }
    $phase = 'PRIVATE_STATE'
    $stateLock = Open-UpdateState $release ($Stage -ceq 'Capture')
    if ($Stage -cne 'Capture' -and -not (Test-UpdateState 'capture')) { throw 'CAPTURE_STATE_REQUIRED' }
    $phase = 'OPERATOR_AUTHORITY'
    $subscription = $script:appId.Split('/')[2]
    $account = Invoke-HermesAzureRaw @('account','show','--subscription',$subscription,'--only-show-errors','--output','json') |
        ConvertFrom-Json -AsHashtable
    $token = (Invoke-HermesAzureRaw @('account','get-access-token','--resource','https://management.azure.com/',
        '--subscription',$subscription,'--query','accessToken','--only-show-errors','--output','tsv')).Trim()
    $script:client = New-UpdateHttpClient ([TimeSpan]::FromMinutes(10))
    $script:client.DefaultRequestHeaders.Authorization = [Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $token)
    Assert-UpdateOperator $token $account
    $token = $null
    $script:publicClient = New-UpdateHttpClient ([TimeSpan]::FromSeconds(30))
    $phase = 'STAGE'
    Invoke-ServerUpdateStage $Stage $release $ServerJar $revision
} catch {
    # Strict allowlist: native exceptions can contain command text, configuration, URLs or credentials.
    $code = $_.Exception.Message
    if ($code -cnotmatch '\A[A-Z][A-Z0-9_]{5,90}\z') { $code = 'PRIVATE_OPERATION_FAILED' }
    throw "SERVER_UPDATE_${Stage}_${phase}: $code"
} finally {
    foreach ($resource in @($script:ownerPassword,$script:publicClient,$script:client,$stateLock)) {
        if ($null -ne $resource) { $resource.Dispose() }
    }
    $token = $null
}
