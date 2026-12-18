#Requires -Version 7.5
[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [ValidateSet('Capture','InspectApi','InspectSql','InspectWeb','StageApi','AppOff','SqlOff','SwitchApi',
        'PublishWeb','UpgradeSql','Attest','SqlOn','AppOn','RecoverAppOff','RecoverSqlOff','RestoreSql','RestoreApi','RestoreWeb','Inspect','Upload','Promote','Switch','AttestBaseline','MigrateSql','AttestUpdated','AttestRestored','RestoreSqlOn','RestoreAppOn','Verify','Reconcile',IgnoreCase=$false)]
    [string]$Stage,
    [Parameter(Mandatory)][string]$StateDirectory,
    [Parameter(Mandatory)][ValidatePattern('^[a-f0-9]{40}$')][string]$ReviewedCommit,
    [string]$ApiJar, [string]$ApiSHA256, [string]$WebZip, [string]$WebSHA256,
    [string]$PreviousWebZip, [string]$PreviousWebSHA256,
    [string]$ObservedProductVersion, [string]$ObservedWorkerSHA256,
    [switch]$QuotaRelease, [string]$BaselineJar, [string]$Attempt,
    [ValidatePattern('^[a-f0-9]{40}$')][string]$JournalCommit
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
foreach ($helper in @('DisconnectRelease','DisconnectCatalog','UntilRevokedSchema','ProductionStanding',
        'ProductionStandingAdapters','ProductionDormantConfiguration','TenantSettingsRollout')) {
    . (Join-Path $PSScriptRoot "$helper.ps1")
}
. (Join-Path $root 'build/azure-mcp-acceptance/HermesProcess.ps1')
$subscription = 'cd334e90-1e97-4b68-b4e3-80bf7b438546'
$appId = "/subscriptions/$subscription/resourceGroups/Shale/providers/Microsoft.Web/sites/shale-api"
$arm = "https://management.azure.com$appId"
$scm = 'https://shale-api-hsd6hrcya0g4amhv.scm.southcentralus-01.azurewebsites.net'
$origin = 'https://api.myshale.com'
$webOrigin = 'https://app.myshale.com'
$previousHash = 'D88FF3D5A52312CAE51BD63C55081CC51297AB31A55038E93D22017585E55D97'
$candidateApiHash = 'AB95D7843CEC75E9299B1BB5E6DA551F6C984D71F31526845DEE176AB50003F3'
$candidateWebHash = 'E4A7984E10CBFB5D638387D9404B10600CB09828E67AD46BB89187E3B3AD0E58'
$catalogHash = '9E70E4A006F70BBBDD049560BD2AB98FEC1A5F8AB77C492C9370960A7DAAF724'
$sqlPath = Join-Path $root 'docs/sql/ai-integration'
$releaseCheck = 'ReviewedSqlBatches'
$client = $null
$publicClient = $null
$credential = $null
$password = $null
$locks = [Collections.Generic.List[IDisposable]]::new()
$plan = $null
$activationOffsets = @{}
$offOffsets = @{}
$changedControls = $null

function Open-ReleaseSql {
    if ($null -eq $script:credential) {
        $script:password = Read-Host 'Existing production Shale SQL owner password (memory only)' -AsSecureString
        $script:credential = New-RememberedOwnerCredential $script:password
    }
}
function Read-Catalog {
    $script:releaseCheck = 'SqlCatalog'
    Open-ReleaseSql
    Invoke-DisconnectSql $catalogBatch $credential { param($reader) Read-DisconnectCatalogResult $reader }
}
function Read-Controls($Expected = $null, $To = [DBNull]::Value) {
    $script:releaseCheck = 'SqlControls'
    Open-ReleaseSql
    $from = [DBNull]::Value
    $version = [DBNull]::Value
    $policy = [DBNull]::Value
    if ($Expected) {
        $from = $Expected.Enabled
        $version = [Convert]::FromHexString($Expected.ProductVersion)
        $policy = [Convert]::FromHexString($Expected.PolicyDigest)
    }
    Invoke-DisconnectSql $controlsBatch $credential {
        param($reader)
        if ($reader.FieldCount -ne 3 -or -not $reader.Read() -or
            $reader.GetName(0) -cne 'Enabled' -or $reader.GetName(1) -cne 'ProductVersion' -or
            $reader.GetName(2) -cne 'PolicyDigest') { throw 'CONTROL_READBACK_REQUIRED' }
        $result = @{Enabled=$reader.GetBoolean(0); ProductVersion=[Convert]::ToHexString($reader.GetValue(1));
            PolicyDigest=[Convert]::ToHexString($reader.GetValue(2))}
        if ($reader.Read() -or $reader.NextResult() -or $result.ProductVersion.Length -ne 16 -or
            $result.PolicyDigest.Length -ne 64 -or ($To -is [bool] -and $result.Enabled -ne $To)) {
            throw 'CONTROL_READBACK_REQUIRED'
        }
        return $result
    } @{
        FromEnabled=@('Bit',0,$from); ToEnabled=@('Bit',0,$To); ExpectedVersion=@('VarBinary',8,$version)
        ExpectedPolicyDigest=@('VarBinary',32,$policy); Correlation=@('UniqueIdentifier',0,[guid]::NewGuid())
    }
}
function Invoke-PrivateConfigurationApi([string]$Method,[string]$Uri,$Body=$null) {
    $key = "$Method $Uri"
    if ($key -ceq "GET $arm/instances?api-version=2024-11-01" -and -not $QuotaRelease) { throw 'RELEASE_TARGET_REFUSED' }
    if ($key -cnotin @(('GET '+$arm+'?api-version=2024-11-01'),"GET $arm/instances?api-version=2024-11-01","GET $arm/config/web?api-version=2024-11-01",
        "PATCH $arm/config/web?api-version=2024-11-01","POST $arm/config/appsettings/list?api-version=2024-11-01",
        "PUT $arm/config/appsettings?api-version=2024-11-01","POST $scm/api/command")) { throw 'RELEASE_TARGET_REFUSED' }
    $request = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::new($Method),$Uri)
    try {
        if ($null -ne $Body) {
            $request.Content = [Net.Http.StringContent]::new(($Body | ConvertTo-Json -Depth 8 -Compress),[Text.Encoding]::UTF8,'application/json')
        }
        $response = $client.Send($request)
        try {
            if (-not $response.IsSuccessStatusCode) {
                throw [Net.Http.HttpRequestException]::new('AZURE_RELEASE_HTTP_FAILED', $null, $response.StatusCode)
            }
            $raw = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            if ($raw) {
                $result = ConvertFrom-Json -InputObject $raw -AsHashtable -DateKind String
                if ($key -ceq "POST $scm/api/command" -and $result -is [Collections.IDictionary] -and
                    ($result['ExitCode'] -is [int] -or $result['ExitCode'] -is [long]) -and
                    $result['ExitCode'] -ne 0 -and $result['ExitCode'] -ge [int]::MinValue -and
                    $result['ExitCode'] -le [int]::MaxValue) {
                    $failure = [InvalidOperationException]::new('SCM_PROJECTION_FAILED')
                    $failure.Data['ShaleScmExitCode'] = [int]$result['ExitCode']
                    throw $failure
                }
                return $result
            }
        } finally { $response.Dispose() }
    } finally { $request.Dispose() }
}
function Get-ReleaseStartup {
    $script:releaseCheck = 'ApiStartup'
    $site = Invoke-PrivateConfigurationApi 'GET' ($arm+'?api-version=2024-11-01')
    $web = (Invoke-PrivateConfigurationApi 'GET' "$arm/config/web?api-version=2024-11-01").properties
    if ($site.id -ine $appId -or $site.properties.state -cne 'Running' -or -not $site.properties.httpsOnly -or
        $site.properties.clientAffinityEnabled -ne $false -or $web.numberOfWorkers -ne 1 -or
        $web.linuxFxVersion -cne 'JAVA|21-java21') { throw 'REVIEWED_RUNNING_PRODUCTION_HOST_REQUIRED' }
    return [string]$web.appCommandLine
}
function Get-ReleaseJarHash([string]$Name,[switch]$AllowMissing) {
    $script:releaseCheck = 'ApiArtifactReadback'
    if ($Name -cnotmatch '\Ashale-(?:[a-zA-Z0-9][a-zA-Z0-9._-]{0,140}\.jar|transfer-[a-f0-9]{32}\.upload)\z') {
        throw 'JAR_NAME_REFUSED'
    }
    $path = "/home/site/wwwroot/$Name"
    # Kudu starts the named executable. Only /bin/sh interprets the guarded conditional.
    $guard = "if test -f $path && test ! -L $path; then sha256sum $path; elif test ! -e $path && test ! -L $path; then printf ABSENT; else exit 1; fi"
    $read = (Invoke-PilotScm ('/bin/sh -c "' + $guard + '"')).Trim()
    if ($AllowMissing -and $read -ceq 'ABSENT') { return 'ABSENT' }
    if ($read -cnotmatch ('^[a-f0-9]{64}  ' + [regex]::Escape($path) + '$')) { throw 'JAR_READBACK_REQUIRED' }
    return $read.Substring(0,64).ToUpperInvariant()
}
function Copy-ReleaseOriginal([string]$Name,[string]$Destination) {
    $script:releaseCheck = 'OriginalApiDownload'
    $response = $client.GetAsync("$scm/api/vfs/site/wwwroot/$Name",[Net.Http.HttpCompletionOption]::ResponseHeadersRead).GetAwaiter().GetResult()
    try {
        if (-not $response.IsSuccessStatusCode) { throw 'ORIGINAL_DOWNLOAD_FAILED' }
        $output = [IO.File]::Open($Destination,'CreateNew','Write','None')
        try { $response.Content.CopyToAsync($output).GetAwaiter().GetResult(); $output.Flush($true) }
        finally { $output.Dispose() }
    } finally { $response.Dispose() }
    Assert-DisconnectReleaseHash $Destination $previousHash
}
function Get-ReleaseTransferName {
    $leaf = Split-Path $state -Leaf
    if ($leaf -cnotmatch '\Apr2025-([a-f0-9]{32})\z') { throw 'INVALID_TRANSFER_NAME' }
    return "shale-transfer-$($Matches[1]).upload"
}
function Send-ReleaseJarTransfer([string]$Transfer) {
    if ($Transfer -cnotmatch '\Ashale-transfer-[a-f0-9]{32}\.upload\z') { throw 'INVALID_TRANSFER_NAME' }
    if ((Get-ReleaseJarHash $Transfer -AllowMissing) -cne 'ABSENT') { throw 'TRANSFER_MUST_BE_NEW' }
    $script:releaseCheck = 'CandidateApiTransfer'
    $file = Join-Path $state 'candidate-api.jar'
    $stream = [IO.File]::Open($file,'Open','Read','Read')
    try {
        if ([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($stream)) -cne $plan.CandidateSHA256) {
            throw 'REVIEWED_RELEASE_ARTIFACT_REQUIRED'
        }
        $stream.Position = 0
        $request = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::Put,"$scm/api/vfs/site/wwwroot/$Transfer")
        try {
            $request.Headers.IfNoneMatch.ParseAdd('*')
            $request.Content = [Net.Http.StreamContent]::new($stream)
            try { $response = $client.Send($request) } catch {
                throw [InvalidOperationException]::new('CANDIDATE_TRANSFER_ACK_UNKNOWN', $_.Exception)
            }
            try {
                if (-not $response.IsSuccessStatusCode) {
                    throw [Net.Http.HttpRequestException]::new('IMMUTABLE_UPLOAD_FAILED', $null, $response.StatusCode)
                }
            } finally { $response.Dispose() }
        } finally { $request.Dispose() }
    } finally { $stream.Dispose() }
}
function Move-ReleaseJarTransfer([string]$Transfer,[string]$Name,[ValidateSet('pr2025','pr2028')][string]$Release='pr2025') {
    $script:releaseCheck = 'CandidateApiPublication'
    if ($Transfer -cnotmatch '\Ashale-transfer-[a-f0-9]{32}\.upload\z' -or
        $Name -cnotmatch ('\Ashale-mcp-'+$Release+'-[a-f0-9]{64}\.jar\z')) { throw 'INVALID_TRANSFER_TARGET' }
    # Same Linux no-replace promotion as PR #2023. Unavailable renameat2 fails closed.
    $code = @'
import ctypes
rename = ctypes.CDLL(None, use_errno=True).renameat2
rename.argtypes = (ctypes.c_int, ctypes.c_char_p, ctypes.c_int, ctypes.c_char_p, ctypes.c_uint)
if rename(-100, b'/home/site/wwwroot/__FROM__', -100, b'/home/site/wwwroot/__TO__', 1) != 0:
    raise SystemExit(1)
print('PUBLISHED')
'@
    $encoded = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($code.Replace('__FROM__',$Transfer).Replace('__TO__',$Name)))
    $answer = Invoke-PilotScm ('python3 -c "exec(__import__(''base64'').b64decode(''' + $encoded + '''))"')
    if ($answer.Trim() -cne 'PUBLISHED') { throw 'CANDIDATE_PUBLISH_UNCONFIRMED' }
}
function Publish-ReleaseJar {
    $transfer = Get-ReleaseTransferName
    $uploadFailure = $null
    try { Send-ReleaseJarTransfer $transfer } catch {
        if ($_.Exception.Message -cne 'CANDIDATE_TRANSFER_ACK_UNKNOWN') { throw }
        $uploadFailure = $_.Exception
    }
    try {
        if ((Get-ReleaseJarHash $transfer -AllowMissing) -cne $plan.CandidateSHA256) {
            throw 'CANDIDATE_TRANSFER_HASH_MISMATCH'
        }
    } catch {
        if ($uploadFailure) { $script:releaseCheck = 'CandidateApiTransfer'; throw $uploadFailure }
        throw
    }

    $script:releaseCheck = 'CandidateApiPublicationApproval'
    $clock = [Diagnostics.Stopwatch]::StartNew()
    $approval = Read-Host 'Type SHALE_PR2025_PublishApiArtifact to promote the verified transfer without replacing an existing file'
    if ($approval -cne 'SHALE_PR2025_PublishApiArtifact' -or $clock.Elapsed.TotalMinutes -gt 15) {
        throw 'EXPLICIT_RELEASE_STAGE_APPROVAL_REQUIRED'
    }
    Assert-ReleaseApi 'ON' 'Original'
    if ((Get-ReleaseJarHash $plan.CandidateName -AllowMissing) -cne 'ABSENT') { throw 'CANDIDATE_ALREADY_STAGED' }
    if ((Get-ReleaseJarHash $transfer -AllowMissing) -cne $plan.CandidateSHA256) { throw 'CANDIDATE_TRANSFER_HASH_MISMATCH' }
    $script:releaseCheck = 'CandidateApiPublicationIntent'
    Save-ReleaseState 'StageApi-publish-intent' @{Transfer=$transfer; Utc=[datetime]::UtcNow.ToString('o'); Source=$ReviewedCommit}
    $publishFailure = $null
    try { Move-ReleaseJarTransfer $transfer $plan.CandidateName } catch { $publishFailure = $_.Exception }
    try {
        $published = Get-ReleaseJarHash $plan.CandidateName -AllowMissing
        $remaining = Get-ReleaseJarHash $transfer -AllowMissing
        if ($published -cne $plan.CandidateSHA256 -or $remaining -cne 'ABSENT') {
            throw 'CANDIDATE_PUBLISH_UNCONFIRMED'
        }
    } catch {
        if ($publishFailure) { $script:releaseCheck = 'CandidateApiPublication'; throw $publishFailure }
        throw
    }
}
function Get-ReleaseWebsite {
    $script:releaseCheck = 'WebResourceDiscovery'
    $sites = @(Invoke-HermesAzureRaw @('staticwebapp','list','--subscription',$subscription,'-o','json',
        '--query',"[?starts_with(defaultHostname,'proud-water-049dc3010.')].{Id:id,Name:name,Group:resourceGroup,Host:defaultHostname}") | ConvertFrom-Json)
    if ($sites.Count -ne 1 -or $sites[0].Name -cnotmatch '^[a-zA-Z0-9-]+$' -or
        $sites[0].Group -cnotmatch '^[a-zA-Z0-9_.()-]+$' -or
        $sites[0].Id -ine "/subscriptions/$subscription/resourceGroups/$($sites[0].Group)/providers/Microsoft.Web/staticSites/$($sites[0].Name)") {
        throw 'REVIEWED_WEB_RESOURCE_REQUIRED'
    }
    $site = $sites[0]
    $script:releaseCheck = 'WebDomainReadback'
    $domains = @(Invoke-HermesAzureRaw @('staticwebapp','hostname','list','--name',$site.Name,'--resource-group',
        $site.Group,'--subscription',$subscription,'--query','[].name','-o','json') | ConvertFrom-Json)
    if ($domains -inotcontains 'app.myshale.com' -or ($plan -and $plan.WebResource -ine $site.Id)) {
        throw 'REVIEWED_WEB_DOMAIN_REQUIRED'
    }
    return $site
}
function Test-HostedManifest($Manifest) {
    $script:releaseCheck = 'HostedWebManifest'
    foreach ($name in @('index.html') + @($Manifest.Keys | Where-Object { $_ -cnotin @('index.html','staticwebapp.config.json') })) {
        $relative = if ($name -ceq 'index.html') { '/' } else { '/'+$name }
        $request = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::Get,($webOrigin+$relative+'?release-check='+[guid]::NewGuid().ToString('N')))
        $request.Headers.CacheControl = [Net.Http.Headers.CacheControlHeaderValue]::new()
        $request.Headers.CacheControl.NoCache = $true
        try {
            $response = $publicClient.Send($request,[Net.Http.HttpCompletionOption]::ResponseHeadersRead)
            try {
                if ([int]$response.StatusCode -ne 200 -or $response.Content.Headers.ContentLength -gt 20MB) { return $false }
                $stream = $response.Content.ReadAsStream()
                try {
                    if ([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($stream)) -cne $Manifest[$name]) { return $false }
                } finally { $stream.Dispose() }
            } finally { $response.Dispose() }
        } finally { $request.Dispose() }
    }
    return $true
}
function Confirm-ReleaseWeb([string]$Which) {
    $null = Get-ReleaseWebsite
    $hash = if ($Which -ceq 'candidate') { $plan.WebSHA256 } else { $plan.PreviousWebSHA256 }
    $archive = Join-Path $state "$Which-web.zip"
    $script:releaseCheck = 'WebArchiveValidation'
    if (-not (Test-HostedManifest (Get-DisconnectReleaseWebManifest $archive $hash))) { throw 'HOSTED_WEB_HASH_MISMATCH' }
}
function Wait-ReleaseWeb([string]$Which) {
    $watch = [Diagnostics.Stopwatch]::StartNew()
    do {
        try { Confirm-ReleaseWeb $Which; return }
        catch { if ($_.Exception.Message -cne 'HOSTED_WEB_HASH_MISMATCH') { throw } }
        Start-Sleep -Seconds 5
    } while ($watch.Elapsed.TotalSeconds -lt 90)
    throw 'HOSTED_WEB_HASH_MISMATCH'
}
function Publish-ReleaseWeb([string]$Which) {
    $site = Get-ReleaseWebsite
    $script:releaseCheck = 'WebArchiveValidation'
    $archive = Join-Path $state "$Which-web.zip"
    $hash = if ($Which -ceq 'candidate') { $plan.WebSHA256 } else { $plan.PreviousWebSHA256 }
    $null = Get-DisconnectReleaseWebManifest $archive $hash
    $directory = Join-Path $state ('web-stage-'+[guid]::NewGuid().ToString('N'))
    $script:releaseCheck = 'WebDeploymentCredential'
    $swa = Get-Command swa.cmd -CommandType Application | Select-Object -First 1
    $token = (Invoke-HermesAzureRaw @('staticwebapp','secrets','list','--name',$site.Name,'--resource-group',
        $site.Group,'--subscription',$subscription,'--query','properties.apiKey','-o','tsv')).Trim()
    if ($token -cnotmatch '^[a-zA-Z0-9._+/=-]{25,1024}$') { throw 'WEB_RESOURCE_TOKEN_REQUIRED' }
    if (Test-Path Env:SWA_CLI_DEPLOYMENT_TOKEN) { throw 'INHERITED_WEB_DEPLOYMENT_TOKEN_REFUSED' }
    try {
        $script:releaseCheck = 'WebPublication'
        [IO.Compression.ZipFile]::ExtractToDirectory($archive,$directory)
        $env:SWA_CLI_DEPLOYMENT_TOKEN = $token
        # The archive has already been built. Retain the token in the child environment only.
        & $swa.Source deploy $directory --env production *> $null
        if ($LASTEXITCODE) { throw 'WEB_PUBLISH_FAILED' }
    } finally {
        Remove-Item Env:SWA_CLI_DEPLOYMENT_TOKEN -ErrorAction SilentlyContinue
        $token = $null
        if (Test-Path -LiteralPath $directory) {
            $entry = Get-Item -LiteralPath $directory
            if ($entry.FullName -ceq $directory -and (Split-Path $entry.FullName -Parent) -ceq $state -and
                -not ($entry.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
                Remove-Item -LiteralPath $directory -Recurse -Force
            }
        }
    }
}

function Save-ReleaseState([string]$Name,$Data) {
    $path = Join-Path $state "$Name.dpapi.json"
    if ($QuotaRelease -and $Name -cnotin @('app-on','app-off')) {
        $null = Save-DormantSettingsBackup $Data $path "$binding|$Name" -StructuredReceipt
    } else {
        $null = Save-DormantSettingsBackup $Data $path "$binding|$Name"
    }
}
function Read-ReleaseState([string]$Name) {
    $file = Get-Item -LiteralPath (Join-Path $state "$Name.dpapi.json")
    if ($file.PSIsContainer -or ($file.Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw 'PRIVATE_STATE_PATH_REQUIRED' }
    return Read-DormantSettingsBackup $file.FullName "$binding|$Name"
}
function Has-ReleaseState([string]$Name) { Test-Path -LiteralPath (Join-Path $state "$Name.dpapi.json") -PathType Leaf }
function Save-ReleaseControls([string]$Name,$Control) {
    Save-ReleaseState $Name @{Enabled=$Control.Enabled.ToString(); ProductVersion=$Control.ProductVersion; PolicyDigest=$Control.PolicyDigest}
}
function Read-ReleaseControls([string]$Name) {
    $saved = Read-ReleaseState $Name
    $saved.Enabled = [bool]::Parse($saved.Enabled)
    return $saved
}
function Assert-ReleaseSql([bool]$Enabled,[string]$Version) {
    $control = Read-Controls
    if ($control.Enabled -ne $Enabled -or $control.PolicyDigest -cne $plan.PolicyDigest -or (Read-Catalog) -cne $Version) {
        throw 'SQL_CONTROLS_OR_VARIANT_DRIFT'
    }
}
function Get-ReleaseApi {
    $startup = Get-ReleaseStartup
    $expected = switch -CaseSensitive ($startup) {
        $plan.OriginalStartup { @('Original',$plan.OriginalName,$previousHash); break }
        $plan.CandidateStartup { @('Candidate',$plan.CandidateName,$plan.CandidateSHA256); break }
        default { throw 'STARTUP_POINTER_DRIFT' }
    }
    if ((Get-ReleaseJarHash $expected[1]) -cne $expected[2]) { throw 'RUNNING_POINTER_ARTIFACT_DRIFT' }
    $script:releaseCheck = 'ApiConfiguration'
    $fingerprint = Get-SettingsFingerprint (Get-PilotSettings)
    $appState = switch -CaseSensitive ($fingerprint) {
        $plan.OnFingerprint { 'ON'; break }
        $plan.OffFingerprint { 'OFF'; break }
        default { throw 'APP_SETTINGS_DRIFT' }
    }
    return @{Artifact=$expected[0]; Jar=$expected[1]; SHA256=$expected[2]; App=$appState}
}
function Assert-ReleaseApi([string]$App,[string]$Artifact = '') {
    $live = Get-ReleaseApi
    if ($live.App -cne $App -or ($Artifact -and $live.Artifact -cne $Artifact)) { throw 'APP_STATE_DRIFT' }
    $script:releaseCheck = 'ApiHealthAndServing'
    if ($App -ceq 'OFF') {
        Assert-PilotOffHttp
        if ((Invoke-PilotHttp '/mcp' 'POST' @{}).Status -ne 404 -or
            (Invoke-PilotHttp '/oauth/mcp/token' 'POST' @{}).Status -ne 404) { throw 'MUTATION_REQUIRES_APP_OFF' }
    } else {
        Assert-PilotOrdinaryHealth
        $anonymous = Invoke-PilotHttp '/mcp' 'POST' @{}
        $discovery = Invoke-PilotHttp '/.well-known/oauth-authorization-server/oauth/mcp'
        if ($anonymous.Status -ne 401 -or $anonymous.Cookie -or $discovery.Status -ne 200 -or
            $discovery.Json.issuer -cne "$origin/oauth/mcp") { throw 'MCP_READY_REQUIRED' }
    }
}
function Invoke-ReleaseMutation([scriptblock]$Check,[scriptblock]$Mutation,[scriptblock]$Verify) {
    $script:releaseCheck = 'ReleaseIntent'
    if (Has-ReleaseState "$Stage-intent") { throw 'PREVIOUS_ATTEMPT_RECONCILE_NO_RETRY' }
    & $Check
    $script:releaseCheck = 'OperatorApproval'
    $clock = [Diagnostics.Stopwatch]::StartNew()
    $answer = Read-Host "Type SHALE_PR2025_$Stage to authorize this single production mutation"
    if ($clock.Elapsed.TotalMinutes -gt 15) { throw 'EXPLICIT_RELEASE_STAGE_APPROVAL_REQUIRED' }
    Invoke-ApprovedDisconnectReleaseStep $Stage $answer $Check {
        $script:releaseCheck = 'ReleaseIntent'
        Save-ReleaseState "$Stage-intent" @{Stage=$Stage; Utc=[datetime]::UtcNow.ToString('o'); Source=$ReviewedCommit}
        Write-Host "$Stage attempt recorded"
        $script:releaseCheck = 'ReleaseWrite'
    } $Mutation {
        $script:releaseCheck = 'ReleaseReadback'
        & $Verify
        $script:releaseCheck = 'ReleaseReceipt'
        Save-ReleaseState "$Stage-complete" @{Stage=$Stage; Utc=[datetime]::UtcNow.ToString('o'); Source=$ReviewedCommit}
    }
    Write-Output "$Stage verified"
}
function Capture-Release {
    $script:releaseCheck = 'CaptureState'
    if (Has-ReleaseState 'plan') { throw 'CAPTURE_ALREADY_PRESENT' }
    $script:releaseCheck = 'CandidateArtifactPins'
    if ($ApiSHA256 -cne $candidateApiHash -or $WebSHA256 -cne $candidateWebHash) { throw 'REVIEWED_RELEASE_ARTIFACT_REQUIRED' }
    $script:releaseCheck = 'CandidateApiArtifact'
    Assert-DisconnectReleaseHash $ApiJar $ApiSHA256
    $script:releaseCheck = 'CandidateWebArchive'
    $candidateWeb = Get-DisconnectReleaseWebManifest $WebZip $WebSHA256
    $script:releaseCheck = 'RollbackWebArchive'
    $priorWeb = Get-DisconnectReleaseWebManifest $PreviousWebZip $PreviousWebSHA256
    if ($candidateWeb['index.html'] -ceq $priorWeb['index.html'] -or $ApiSHA256 -ceq $previousHash) { throw 'DISTINCT_RELEASE_ARTIFACTS_REQUIRED' }
    $website = Get-ReleaseWebsite
    if (-not (Test-HostedManifest $priorWeb)) { throw 'ORIGINAL_WEB_HASH_MISMATCH' }
    $startup = Get-ReleaseStartup
    $script:releaseCheck = 'ApiStartupPointer'
    $old = Get-TenantSettingsResumeJar $startup
    $new = "shale-mcp-pr2025-$($ApiSHA256.ToLowerInvariant()).jar"
    $wanted = $startup.Replace("/home/site/wwwroot/$old","/home/site/wwwroot/$new")
    if ((Get-TenantSettingsResumeJar $wanted) -cne $new -or (Get-ReleaseJarHash $old) -cne $previousHash) {
        throw 'ORIGINAL_API_HASH_MISMATCH'
    }
    $script:releaseCheck = 'ApiConfiguration'
    $on = Get-PilotSettings
    $fixed = @{SPRING_PROFILES_ACTIVE='azure'; SHALE_AI_CIMD_CONTRACTVERSION='UNTIL_REVOKED_V1';
        SHALE_AI_DATA_CONTRACTVERSION='V2'; SHALE_AI_DATA_DATABASE='Shale'; SHALE_AI_OAUTH_IDENTITY='PRODUCTION';
        SHALE_AI_OAUTH_PUBLICORIGIN=$origin; SHALE_AI_OAUTH_BROWSERORIGIN=$webOrigin; SHALE_AI_ACCEPTANCE_SLOWVERIFICATION='false'}
    foreach ($key in $fixed.Keys) { if ($on[$key] -cne $fixed[$key]) { throw 'PRODUCTION_API_CONFIGURATION_DRIFT' } }
    foreach ($key in $on.Keys) {
        if ($key -imatch '^(JAVA_OPTS|JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS|SPRING_APPLICATION_JSON|SPRING_CONFIG_.*|SPRING_MAIN_.*)$' -and
            $on[$key]) { throw 'PRODUCTION_API_OVERRIDE_REQUIRES_REVIEW' }
    }
    $script:releaseCheck = 'AppOffProjection'
    $off = New-TenantSettingsAppProjection $on $false ''
    Assert-TenantSettingsResumeOff $off
    $sql = Read-Controls
    if (-not $sql.Enabled -or (Read-Catalog) -cne 'V1') { throw 'INITIAL_SQL_BASELINE_REQUIRED' }
    $script:plan = @{Source=$ReviewedCommit; OriginalStartup=$startup; OriginalName=$old;
        CandidateStartup=$wanted; CandidateName=$new; CandidateSHA256=$ApiSHA256;
        OnFingerprint=(Get-SettingsFingerprint $on); OffFingerprint=(Get-SettingsFingerprint $off);
        PolicyDigest=$sql.PolicyDigest; WebResource=$website.Id; WebSHA256=$WebSHA256; PreviousWebSHA256=$PreviousWebSHA256}
    Assert-ReleaseApi 'ON' 'Original'
    Copy-ReleaseOriginal $old (Join-Path $state 'original-api.jar')
    $script:releaseCheck = 'LocalArtifactBackup'
    foreach ($item in @(@($ApiJar,'candidate-api.jar',$ApiSHA256),@($WebZip,'candidate-web.zip',$WebSHA256),
            @($PreviousWebZip,'original-web.zip',$PreviousWebSHA256))) {
        $destination = Join-Path $state $item[1]
        [IO.File]::Copy((Resolve-Path -LiteralPath $item[0]).Path,$destination,$false)
        Assert-DisconnectReleaseHash $destination $item[2]
    }
    $script:releaseCheck = 'WorkerReadback'
    $worker = Get-PilotWorker @{} -CaptureOnly
    Save-ReleaseState 'original-worker' @{Offsets=($worker.Offsets | ConvertTo-Json -Compress -Depth 5)}
    Assert-ReleaseApi 'ON' 'Original'
    Confirm-ReleaseWeb 'original'
    $null = Read-Controls $sql
    if ((Read-Catalog) -cne 'V1') { throw 'INITIAL_SQL_BASELINE_REQUIRED' }
    $script:releaseCheck = 'ProtectedBaseline'
    Save-ReleaseState 'app-on' $on
    Save-ReleaseState 'app-off' $off
    Save-ReleaseControls 'sql-original' $sql
    Save-ReleaseState 'plan' $plan
    Write-Output 'Fresh production baseline and rollback artifacts verified. No remote writes.'
}
function Set-ReleaseAppOff {
    if ((Get-ReleaseApi).App -ceq 'OFF') { Assert-ReleaseApi 'OFF'; return }
    Invoke-ReleaseMutation {
        if ((Get-ReleaseApi).App -cne 'ON') { throw 'APP_SETTINGS_DRIFT' }
        if ($Stage -ceq 'AppOff') {
            Assert-ReleaseApi 'ON' 'Original'
            if ((Get-ReleaseJarHash $plan.CandidateName) -cne $plan.CandidateSHA256) { throw 'CANDIDATE_REMOTE_HASH_MISMATCH' }
        }
    } {
        $script:offOffsets = (Get-PilotWorker @{} -CaptureOnly).Offsets
        if ((Get-ReleaseApi).App -cne 'ON') { throw 'APP_SETTINGS_DRIFT' }
        $script:releaseCheck = 'ApiSettingsWrite'
        Write-PilotSettings (Read-ReleaseState 'app-off')
    } {
        Wait-PilotBoot $false -FailOnFatal -AllowWarmup
        Assert-ReleaseApi 'OFF'
    }
}
function Set-ReleaseSqlOff {
    $observed = Read-Controls
    if ($observed.PolicyDigest -cne $plan.PolicyDigest) { throw 'TENANT_POLICY_DRIFT' }
    if (-not $observed.Enabled) { $null = Read-Controls $observed; return }
    if ($Stage -ceq 'SqlOff') {
        $null = Read-Controls (Read-ReleaseControls 'sql-original')
    } elseif ($ObservedProductVersion -cnotmatch '^[A-F0-9]{16}$' -or $ObservedProductVersion -cne $observed.ProductVersion) {
        throw 'RECOVERY_REQUIRES_INDEPENDENT_CURRENT_PRODUCT_VERSION'
    }
    Invoke-ReleaseMutation {
        if ($Stage -ceq 'SqlOff') { Assert-ReleaseApi 'OFF' 'Original' }
        $null = Read-Controls $observed
    } {
        $script:changedControls = Read-Controls $observed $false
    } {
        $null = Read-Controls $changedControls
        Save-ReleaseControls "$Stage-controls" $changedControls
    }
}
function Set-ReleasePointer([string]$From,[string]$To) {
    Assert-ReleaseApi 'OFF' $From
    if ((Get-ReleaseStartup) -cne $plan[($From+'Startup')]) { throw 'STARTUP_POINTER_DRIFT' }
    $script:offOffsets = (Get-PilotWorker @{} -CaptureOnly).Offsets
    $script:releaseCheck = 'ApiStartupWrite'
    $null = Invoke-PrivateConfigurationApi 'PATCH' "$arm/config/web?api-version=2024-11-01" @{properties=@{appCommandLine=$plan[($To+'Startup')]}}
}

if ($QuotaRelease) {
    . (Join-Path $PSScriptRoot 'QuotaRelease.ps1')
    try { Invoke-QuotaRelease } catch { throw (Format-DisconnectReleaseFailure $Stage $releaseCheck $_) }
    return
}
if ($BaselineJar -or $Attempt -or $JournalCommit -or $Stage -cin @('Inspect','Upload','Promote','Switch','AttestBaseline','MigrateSql','AttestUpdated',
        'AttestRestored','RestoreSqlOn','RestoreAppOn','Verify','Reconcile')) { throw 'QUOTA_RELEASE_PROFILE_REQUIRED' }
try {
    $catalogBatch = Read-DisconnectCatalogBatch (Join-Path $sqlPath 'until-revoked-disconnect-catalog-check.sql') $catalogHash
    $controlsBatch = [IO.File]::ReadAllText((Join-Path $PSScriptRoot 'tenant-settings/controls.sql'))
    $releaseCheck = 'EvidenceDirectory'
    $state = (Resolve-Path -LiteralPath $StateDirectory).Path
    if (-not $IsWindows -or (Split-Path $state -Parent) -ine 'C:\ShalePrivateEvidence\PR2023-production-20261215-094315' -or
        (Split-Path $state -Leaf) -cnotmatch '^pr2025-[a-f0-9]{32}$') { throw 'PRIVATE_STATE_PATH_REQUIRED' }
    foreach ($path in @('C:\ShalePrivateEvidence',(Split-Path $state -Parent),$state)) {
        if ((Get-Item -LiteralPath $path).Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'PRIVATE_STATE_PATH_REQUIRED' }
    }
    $releaseCheck = 'EvidenceAcl'
    if ($Stage -ceq 'Capture') { Protect-ProductionStandingDirectory -SettingsDirectory $state -DisconnectRelease }
    if (-not (Get-Acl -LiteralPath $state).AreAccessRulesProtected) { throw 'PRIVATE_STATE_ACL_REQUIRED' }
    $binding = "ShaleDisconnectReleaseV1|$appId|$(Split-Path $state -Leaf)"
    $releaseCheck = 'ReviewedCheckout'
    $git = Get-TenantSettingsGit
    if ((Get-TenantSettingsCheckout $git $root -RequireClean) -cne $ReviewedCommit) { throw 'REVIEWED_RELEASE_SOURCE_REQUIRED' }
    $lockPaths = [ordered]@{
        EvidenceLock=(Join-Path $state 'operator.lock')
        InstallationLock=(Join-Path $root 'work/production-mcp-installation.lock')
        InventoryLock=(Join-Path $root 'work/production-mcp-inventory.lock')
    }
    foreach ($releaseCheck in $lockPaths.Keys) {
        $path = $lockPaths[$releaseCheck]
        if ((Test-Path -LiteralPath $path) -and ((Get-Item -LiteralPath $path).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
            throw 'PRIVATE_STATE_PATH_REQUIRED'
        }
        $locks.Add([IO.File]::Open($path,'OpenOrCreate','ReadWrite','None'))
    }
    if ($Stage -cne 'Capture') {
        $releaseCheck = 'ProtectedBaseline'
        $plan = Read-ReleaseState 'plan'
        if ($plan.Source -cne $ReviewedCommit -or $plan.CandidateSHA256 -cne $candidateApiHash -or
            $plan.WebSHA256 -cne $candidateWebHash) { throw 'REVIEWED_RELEASE_SOURCE_REQUIRED' }
    }
    if ($Stage -cnotin @('InspectSql','RecoverSqlOff')) {
        $releaseCheck = 'HttpClientSetup'
        $publicHandler = [Net.Http.HttpClientHandler]::new()
        $publicHandler.AllowAutoRedirect = $false; $publicHandler.UseCookies = $false
        $publicHandler.AutomaticDecompression = [Net.DecompressionMethods]::All
        $publicClient = [Net.Http.HttpClient]::new($publicHandler)
        $publicClient.Timeout = [TimeSpan]::FromSeconds(25)
        $armHandler = [Net.Http.HttpClientHandler]::new()
        $armHandler.AllowAutoRedirect = $false; $armHandler.UseCookies = $false
        $client = [Net.Http.HttpClient]::new($armHandler)
        $client.Timeout = [TimeSpan]::FromMinutes(10)
        if ($Stage -cne 'InspectWeb') {
            $releaseCheck = 'AzureArmToken'
            Update-ProductionPilotAzureToken
        }
    }
    switch -CaseSensitive ($Stage) {
        'Capture' { Capture-Release }
        'InspectApi' {
            $live = Get-ReleaseApi
            $live.StagedSHA256 = Get-ReleaseJarHash $plan.CandidateName -AllowMissing
            $live.TransferSHA256 = Get-ReleaseJarHash (Get-ReleaseTransferName) -AllowMissing
            $live.Health = (Invoke-PilotHttp '/api/health').Status
            $live.DatabaseHealth = (Invoke-PilotHttp '/api/health/db').Status
            $live.McpStatus = (Invoke-PilotHttp '/mcp' 'POST' @{}).Status
            $live
        }
        'InspectSql' {
            $control = Read-Controls
            @{Enabled=$control.Enabled; ProductVersion=$control.ProductVersion;
                PolicyDigestMatches=($control.PolicyDigest -ceq $plan.PolicyDigest); Catalog=(Read-Catalog)}
        }
        'InspectWeb' {
            $null = Get-ReleaseWebsite
            foreach ($kind in @('original','candidate')) {
                $hash = if ($kind -ceq 'candidate') { $plan.WebSHA256 } else { $plan.PreviousWebSHA256 }
                if (Test-HostedManifest (Get-DisconnectReleaseWebManifest (Join-Path $state "$kind-web.zip") $hash)) { $kind; return }
            }
            throw 'HOSTED_WEB_HASH_MISMATCH'
        }
        'StageApi' {
            Invoke-ReleaseMutation {
                Assert-ReleaseApi 'ON' 'Original'
                if ((Get-ReleaseJarHash $plan.CandidateName -AllowMissing) -cne 'ABSENT') { throw 'CANDIDATE_ALREADY_STAGED' }
                if ((Get-ReleaseJarHash (Get-ReleaseTransferName) -AllowMissing) -cne 'ABSENT') { throw 'TRANSFER_MUST_BE_NEW' }
                Assert-DisconnectReleaseHash (Join-Path $state 'candidate-api.jar') $plan.CandidateSHA256
            } { Publish-ReleaseJar } {
                if ((Get-ReleaseJarHash $plan.CandidateName) -cne $plan.CandidateSHA256) { throw 'CANDIDATE_REMOTE_HASH_MISMATCH' }
                Assert-ReleaseApi 'ON' 'Original'
            }
        }
        { $_ -cin @('AppOff','RecoverAppOff') } { Set-ReleaseAppOff }
        { $_ -cin @('SqlOff','RecoverSqlOff') } { Set-ReleaseSqlOff }
        'SwitchApi' {
            Invoke-ReleaseMutation {
                if (-not (Has-ReleaseState 'StageApi-complete')) { throw 'STAGE_API_RECEIPT_REQUIRED' }
                $stageReceipt = Read-ReleaseState 'StageApi-complete'
                if ($stageReceipt.Stage -cne 'StageApi' -or $stageReceipt.Source -cne $ReviewedCommit) {
                    throw 'STAGE_API_RECEIPT_REQUIRED'
                }
                Assert-ReleaseApi 'OFF' 'Original'
                Assert-ReleaseSql $false 'V1'
                if ((Get-ReleaseJarHash $plan.CandidateName) -cne $plan.CandidateSHA256) { throw 'CANDIDATE_REMOTE_HASH_MISMATCH' }
            } { Set-ReleasePointer 'Original' 'Candidate' } {
                Wait-PilotBoot $false -FailOnFatal -AllowWarmup
                Assert-ReleaseApi 'OFF' 'Candidate'
            }
        }
        'PublishWeb' {
            Invoke-ReleaseMutation {
                Assert-ReleaseApi 'OFF' 'Candidate'
                Assert-ReleaseSql $false 'V1'
                Confirm-ReleaseWeb 'original'
                $null = Get-DisconnectReleaseWebManifest (Join-Path $state 'candidate-web.zip') $plan.WebSHA256
            } { Publish-ReleaseWeb 'candidate' } { Wait-ReleaseWeb 'candidate' }
        }
        'UpgradeSql' {
            $batch = Read-DisconnectCatalogBatch (Join-Path $sqlPath 'until-revoked-disconnect-v2.sql') '6D9E07A2D64E8189DDF8AF7E43157A8820A8C919D42CA9A95CCB04DC4DBE4EF3'
            Invoke-ReleaseMutation {
                Assert-ReleaseApi 'OFF' 'Candidate'
                Assert-ReleaseSql $false 'V1'
                Confirm-ReleaseWeb 'candidate'
                if ($ObservedWorkerSHA256 -cne $plan.CandidateSHA256) { throw 'INDEPENDENT_SERVING_WORKER_HASH_REQUIRED' }
            } {
                $script:releaseCheck = 'SqlCatalogUpgrade'
                Invoke-DisconnectSql $batch $credential
            } { Assert-ReleaseSql $false 'V2' }
        }
        'SqlOn' {
            $before = Read-ReleaseControls 'SqlOff-controls'
            $attested = Read-ReleaseState 'attested'
            if ($attested.ProductVersion -cne $before.ProductVersion -or $attested.PolicyDigest -cne $before.PolicyDigest) {
                throw 'CURRENT_OFF_ATTESTATION_REQUIRED'
            }
            Invoke-ReleaseMutation {
                Assert-ReleaseApi 'OFF' 'Candidate'
                Assert-ReleaseSql $false 'V2'
                Confirm-ReleaseWeb 'candidate'
                $null = Read-Controls $before
            } { $script:changedControls = Read-Controls $before $true } {
                $null = Read-Controls $changedControls
                Save-ReleaseControls 'SqlOn-controls' $changedControls
            }
        }
        'AppOn' {
            Invoke-ReleaseMutation {
                Assert-ReleaseApi 'OFF' 'Candidate'
                Assert-ReleaseSql $true 'V2'
                $null = Read-Controls (Read-ReleaseControls 'SqlOn-controls')
                Confirm-ReleaseWeb 'candidate'
            } {
                $script:activationOffsets = (Get-PilotWorker @{} -CaptureOnly).Offsets
                Assert-ReleaseApi 'OFF' 'Candidate'
                $script:releaseCheck = 'ApiSettingsWrite'
                Write-PilotSettings (Read-ReleaseState 'app-on')
            } {
                Wait-PilotBoot $true -FailOnFatal
                Assert-ReleaseApi 'ON' 'Candidate'
                Assert-ReleaseSql $true 'V2'
            }
        }
        'Attest' {
            Assert-ReleaseApi 'OFF' 'Candidate'
            Assert-ReleaseSql $false 'V2'
            $baseline = Read-ReleaseControls 'SqlOff-controls'
            $null = Read-Controls $baseline
            if (Has-ReleaseState 'attested') { throw 'ATTESTATION_ALREADY_RECORDED' }
            . (Join-Path $PSScriptRoot 'tenant-settings/Invoke-NativeAttestation.ps1')
            Invoke-TenantSettingsNativeAttestation $root $state (Join-Path $state 'candidate-api.jar') $plan.CandidateSHA256 (Read-ReleaseState 'app-off') -WithSettings -Stage $Stage
            Assert-ReleaseApi 'OFF' 'Candidate'
            Assert-ReleaseSql $false 'V2'
            $null = Read-Controls $baseline
            Save-ReleaseState 'attested' @{ProductVersion=$baseline.ProductVersion; PolicyDigest=$baseline.PolicyDigest}
        }
        'RestoreSql' {
            $batch = Read-DisconnectCatalogBatch (Join-Path $sqlPath 'until-revoked-disconnect-v2-restore-v1.sql') '5ED03CCBABCFB1EDE12C806D8DFFCCA2E36BD19A51C296B1E0C50B3D57555C2B'
            Invoke-ReleaseMutation {
                Assert-ReleaseApi 'OFF'
                Assert-ReleaseSql $false 'V2'
            } {
                $script:releaseCheck = 'SqlCatalogRestore'
                Invoke-DisconnectSql $batch $credential
            } { Assert-ReleaseSql $false 'V1' }
        }
        'RestoreApi' {
            Invoke-ReleaseMutation {
                Assert-ReleaseApi 'OFF' 'Candidate'
                Assert-ReleaseSql $false 'V1'
                Assert-DisconnectReleaseHash (Join-Path $state 'original-api.jar') $previousHash
                if ((Get-ReleaseJarHash $plan.OriginalName) -cne $previousHash) { throw 'ORIGINAL_REMOTE_JAR_MISMATCH' }
            } { Set-ReleasePointer 'Candidate' 'Original' } {
                Wait-PilotBoot $false -FailOnFatal -AllowWarmup
                Assert-ReleaseApi 'OFF' 'Original'
            }
        }
        'RestoreWeb' {
            Invoke-ReleaseMutation {
                Assert-ReleaseApi 'OFF' 'Original'
                Assert-ReleaseSql $false 'V1'
                Confirm-ReleaseWeb 'candidate'
                $null = Get-DisconnectReleaseWebManifest (Join-Path $state 'original-web.zip') $plan.PreviousWebSHA256
            } { Publish-ReleaseWeb 'original' } { Wait-ReleaseWeb 'original' }
        }
    }
} catch {
    throw (Format-DisconnectReleaseFailure $Stage $releaseCheck $_)
} finally {
    if ($null -ne $client) { $client.Dispose() }
    if ($null -ne $publicClient) { $publicClient.Dispose() }
    $credential = $null
    if ($null -ne $password) { $password.Dispose() }
    foreach ($lock in $locks) { $lock.Dispose() }
}
