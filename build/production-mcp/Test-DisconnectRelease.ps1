#Requires -Version 7.5
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'DisconnectRelease.ps1')
. (Join-Path $PSScriptRoot 'DisconnectCatalog.ps1')

function Expect-Denial([scriptblock]$Command,[string]$Code) {
    try { & $Command | Out-Null } catch {
        if ($_.Exception.Message -cne $Code) { throw "Expected gate $Code, received $($_.Exception.Message)" }
        return
    }
    throw "Expected gate $Code"
}

$events = [Collections.Generic.List[string]]::new()
$precheck = { $events.Add('precheck') }
$intent = { $events.Add('intent') }
$write = { $events.Add('write') }
$readback = { $events.Add('readback') }
Expect-Denial { Invoke-ApprovedDisconnectReleaseStep 'StageApi' 'SHALE_PR2025_SwitchApi' $precheck $intent $write $readback } 'EXPLICIT_RELEASE_STAGE_APPROVAL_REQUIRED'
if ($events.Count) { throw 'Unapproved stage ran' }
Expect-Denial { Invoke-ApprovedDisconnectReleaseStep 'StageApi' 'SHALE_PR2025_StageApi' { throw 'SYNTHETIC_DRIFT' } $intent $write $readback } 'SYNTHETIC_DRIFT'
if ($events.Count) { throw 'Stage wrote intent despite drift' }
Invoke-ApprovedDisconnectReleaseStep 'StageApi' 'SHALE_PR2025_StageApi' $precheck $intent $write $readback
if (($events -join ',') -cne 'precheck,intent,write,readback') { throw 'Incorrect mutation order' }
$events.Clear()
Expect-Denial { Invoke-ApprovedDisconnectReleaseStep 'StageApi' 'SHALE_PR2025_StageApi' $precheck $intent {
        $events.Add('write'); throw 'SYNTHETIC_AMBIGUOUS_WRITE'
    } $readback } 'RELEASE_OUTCOME_REQUIRES_INDEPENDENT_READBACK'
if (($events -join ',') -cne 'precheck,intent,write') { throw 'Ambiguous write continued' }

$directory = Join-Path ([IO.Path]::GetTempPath()) ('shale-release-test-'+[guid]::NewGuid().ToString('N'))
$null = [IO.Directory]::CreateDirectory($directory)
try {
    $archive = Join-Path $directory 'archive.zip'
    function New-TestArchive([string]$Path,[string[]]$Names) {
        $zip = [IO.Compression.ZipFile]::Open($Path,'Create')
        try {
            foreach ($name in $Names) {
                $writer = [IO.StreamWriter]::new($zip.CreateEntry($name).Open())
                try { $writer.Write($name) } finally { $writer.Dispose() }
            }
        } finally { $zip.Dispose() }
    }
    New-TestArchive $archive @('index.html','staticwebapp.config.json','assets/index-a.js')
    $hash = (Get-FileHash -LiteralPath $archive).Hash
    if ((Get-DisconnectReleaseWebManifest $archive $hash).Count -ne 3) { throw 'Expected public manifest and routing config' }
    Expect-Denial { Get-DisconnectReleaseWebManifest $archive ('0'*64) } 'REVIEWED_RELEASE_ARTIFACT_REQUIRED'
    $badArchive = Join-Path $directory 'bad.zip'
    New-TestArchive $badArchive @('../unsafe.js')
    Expect-Denial { Get-DisconnectReleaseWebManifest $badArchive (Get-FileHash -LiteralPath $badArchive).Hash } 'WEB_ARCHIVE_PATH_REJECTED'
} finally {
    $entry = Get-Item -LiteralPath $directory
    if ($entry.FullName -ceq $directory -and -not ($entry.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        Remove-Item -LiteralPath $directory -Recurse -Force
    }
}

# Execute the operator's real dispatch with live reads and writes replaced by private test delegates.
$runner = Join-Path $PSScriptRoot 'Start-DisconnectRelease.ps1'
$errors = $null
$parsed = [Management.Automation.Language.Parser]::ParseFile($runner,[ref]$null,[ref]$errors)
if ($errors.Count) { throw 'Release runner parse failed' }
$outerTry = $parsed.EndBlock.Statements | Where-Object { $_ -is [Management.Automation.Language.TryStatementAst] } | Select-Object -Last 1
$stageSwitch = $outerTry.Body.Statements | Where-Object { $_ -is [Management.Automation.Language.SwitchStatementAst] }
$dispatch = [scriptblock]::Create($stageSwitch.Extent.Text)
$sqlPath = Join-Path $PSScriptRoot '../../docs/sql/ai-integration'
$credential = $null
$plan = @{CandidateSHA256='A'*64; CandidateName='shale-candidate.jar'; OriginalName='shale-original.jar'; PreviousWebSHA256='B'*64}
$previousHash = 'C'*64
$state = 'offline-mock-state'
$baseline = @{ProductVersion='AB'*8; PolicyDigest='CD'*32; Enabled=$false}
$changedControls = $null
$m = @{App='OFF'; Artifact='Candidate'; Variant='V1'; Sql=$false; Web='candidate'; Writes=0; Attested=$false}
function Assert-ReleaseApi($App,$Artifact) {
    if ($m.App -cne $App -or ($Artifact -and $m.Artifact -cne $Artifact)) { throw 'MOCK_APP_DRIFT' }
}
function Assert-ReleaseSql($Enabled,$Version) {
    if ($m.Sql -ne $Enabled -or $m.Variant -cne $Version) { throw 'MOCK_SQL_DRIFT' }
}
function Confirm-ReleaseWeb($Which) {
    if ($m.Web -cne $Which) { throw 'MOCK_WEB_DRIFT' }
}
function Invoke-DisconnectSql($Batch,$Credential) {
    $m.Writes++
    $m.Variant = if ($Stage -ceq 'UpgradeSql') { 'V2' } else { 'V1' }
}
function Invoke-ReleaseMutation($Check,$Write,$Verify) {
    Invoke-ApprovedDisconnectReleaseStep $Stage "SHALE_PR2025_$Stage" $Check {} $Write $Verify
}
function Read-ReleaseControls($Name) { return $baseline }
function Read-ReleaseState($Name) {
    if ($Name -ceq 'attested' -and -not $m.Attested) { throw 'MOCK_ATTESTATION_MISSING' }
    return $baseline
}
function Read-Controls($Expected,$To) {
    if ($Expected -and $Expected.Enabled -ne $m.Sql) { throw 'MOCK_SQL_DRIFT' }
    if ($To -is [bool]) { $m.Writes++; $m.Sql=$To }
    return @{Enabled=$m.Sql; ProductVersion=$baseline.ProductVersion; PolicyDigest=$baseline.PolicyDigest}
}
function Save-ReleaseControls($Name,$Control) {}
function Assert-DisconnectReleaseHash($Path,$Hash) {}
function Get-ReleaseJarHash($Name) { $previousHash }
function Set-ReleasePointer($From,$To) { $m.Writes++; $m.Artifact=$To }
function Wait-PilotBoot { param($Enabled,[switch]$FailOnFatal,[switch]$AllowWarmup) }
function Get-PilotWorker { param($Offsets,[switch]$CaptureOnly) @{Offsets=@{}} }
function Write-PilotSettings($Settings) { $m.Writes++; $m.App='ON' }

$Stage = 'UpgradeSql'
$ObservedWorkerSHA256 = 'D'*64
Expect-Denial { & $dispatch } 'INDEPENDENT_SERVING_WORKER_HASH_REQUIRED'
$ObservedWorkerSHA256 = $plan.CandidateSHA256
$m.Web = 'original'
Expect-Denial { & $dispatch } 'MOCK_WEB_DRIFT'
if ($m.Writes) { throw 'Upgrade must wait for both verified artifacts' }
$m.Web = 'candidate'
& $dispatch
if ($m.Variant -cne 'V2' -or $m.Writes -ne 1) { throw 'Upgrade did not establish V2' }

$Stage = 'SqlOn'
Expect-Denial { & $dispatch } 'MOCK_ATTESTATION_MISSING'
$m.Attested = $true
& $dispatch
if (-not $m.Sql -or $m.Writes -ne 2) { throw 'Expected SQL activation after attestation' }
$Stage = 'RestoreSql'
Expect-Denial { & $dispatch } 'MOCK_SQL_DRIFT'
$m.Sql = $false
$Stage = 'RestoreApi'
Expect-Denial { & $dispatch } 'MOCK_SQL_DRIFT'
$Stage = 'RestoreSql'
& $dispatch
$Stage = 'RestoreApi'
& $dispatch
if ($m.Artifact -cne 'Original' -or $m.App -cne 'OFF' -or $m.Variant -cne 'V1' -or $m.Writes -ne 4) {
    throw 'Unexpected restore outcome'
}
Write-Output 'PASS coordinated release approval, artifact, attestation, SQL OFF and rollback order mocks.'
