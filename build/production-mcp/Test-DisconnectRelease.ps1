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
$hashProbe = $parsed.Find({
    $args[0] -is [Management.Automation.Language.FunctionDefinitionAst] -and $args[0].Name -ceq 'Get-ReleaseJarHash'
}, $false)
. ([scriptblock]::Create($hashProbe.Extent.Text))

$scm = 'https://synthetic.invalid'
$scmResult = @{Calls=0; Mode='Existing'}
function Invoke-PilotScm([string]$Command) {
    $scmResult.Calls++
    if (-not $Command.StartsWith('/bin/sh -c "if test -f /home/site/wwwroot/', [StringComparison]::Ordinal) -or
        -not $Command.Contains('test ! -L /home/site/wwwroot/') -or -not $Command.EndsWith('; else exit 1; fi"')) {
        throw 'KUDU_REQUIRES_AN_EXECUTABLE'
    }
    switch ($scmResult.Mode) {
        'Existing' { return ('a'*64+'  /home/site/wwwroot/shale-synthetic.jar') }
        'Missing' { return 'ABSENT' }
        'Refused' { throw 'SCM_PROJECTION_FAILED' }
    }
}
if ((Get-ReleaseJarHash 'shale-synthetic.jar') -cne ('A'*64)) { throw 'Kudu hash readback failed' }
$scmResult.Mode = 'Missing'
if ((Get-ReleaseJarHash 'shale-synthetic.jar' -AllowMissing) -cne 'ABSENT') { throw 'Expected absent candidate' }
Expect-Denial { Get-ReleaseJarHash 'shale-synthetic.jar' } 'JAR_READBACK_REQUIRED'
$scmResult.Mode = 'Refused'
Expect-Denial { Get-ReleaseJarHash 'shale-synthetic.jar' -AllowMissing } 'SCM_PROJECTION_FAILED'
$calls = $scmResult.Calls
Expect-Denial { Get-ReleaseJarHash 'shale-a.jar;unexpected' } 'JAR_NAME_REFUSED'
if ($scmResult.Calls -ne $calls) { throw 'Untrusted file name reached Kudu' }

try {
    $failure = [InvalidOperationException]::new('SCM_PROJECTION_FAILED', [InvalidOperationException]::new('private-stderr-token'))
    $failure.Data['ShaleScmExitCode'] = 127
    $failure.Data['private-response'] = 'private-response-body'
    throw $failure
} catch {
    $diagnostic = Format-DisconnectReleaseFailure 'Capture' 'ApiArtifactReadback' $_
    if ($diagnostic -cnotmatch '^RELEASE_STAGE_FAILED stage=Capture check=ApiArtifactReadback code=SCM_PROJECTION_FAILED category=\w+ scmExit=127$') {
        throw 'Expected sanitized Kudu diagnostics'
    }
}
foreach ($check in @('AzureArmToken','CandidateApiArtifact','CandidateWebArchive','RollbackWebArchive',
        'WebResourceDiscovery','HostedWebManifest','ApiStartupPointer','ApiConfiguration')) {
    try { throw [InvalidOperationException]::new('private-credential') } catch {
        $diagnostic = Format-DisconnectReleaseFailure 'Capture' $check $_
        if (-not $diagnostic.Contains("stage=Capture check=$check code=RELEASE_PREREQUISITE_FAILED") -or
            $diagnostic.Contains('private-credential')) { throw 'Unsafe or unidentified capture prerequisite diagnostic' }
    }
}
try { throw [IO.IOException]::new('private-lock-path', -2147024864) } catch {
    $diagnostic = Format-DisconnectReleaseFailure 'Capture' 'InstallationLock' $_
    if ($diagnostic -cnotmatch '^RELEASE_STAGE_FAILED stage=Capture check=InstallationLock code=RELEASE_LOCK_IN_USE category=\w+$') {
        throw 'Expected sanitized lock contention'
    }
}
$ambiguousReported = $false
try {
    Invoke-ApprovedDisconnectReleaseStep 'StageApi' 'SHALE_PR2025_StageApi' {} {} {
        throw [Net.Http.HttpRequestException]::new('AZURE_RELEASE_HTTP_FAILED',
            [InvalidOperationException]::new('private-response-body'), [Net.HttpStatusCode]::Forbidden)
    } {}
} catch {
    $diagnostic = Format-DisconnectReleaseFailure 'StageApi' 'CandidateApiUpload' $_
    if ($diagnostic -cnotmatch '^RELEASE_STAGE_FAILED stage=StageApi check=CandidateApiUpload code=RELEASE_OUTCOME_REQUIRES_INDEPENDENT_READBACK category=\w+ underlying=AZURE_RELEASE_HTTP_FAILED httpStatus=403$') {
        throw 'Expected ambiguous write diagnostic with sanitized cause'
    }
    $ambiguousReported = $true
}
if (-not $ambiguousReported) { throw 'Ambiguous write fault went unreported' }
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

class DisconnectTestUploadClient {
    [hashtable]$Fixture
    DisconnectTestUploadClient([hashtable]$Fixture) { $this.Fixture = $Fixture }
    [Net.Http.HttpResponseMessage] Send([Net.Http.HttpRequestMessage]$Request) {
        $f = $this.Fixture
        $f.PutCalls++
        if ($Request.Method -ne [Net.Http.HttpMethod]::Put -or
            $Request.RequestUri.AbsolutePath -cne ('/api/vfs/site/wwwroot/' + $f.Transfer) -or
            $Request.Headers.IfNoneMatch.Count -ne 1 -or $Request.Headers.IfNoneMatch.ToString() -cne '*' -or
            -not $f.Records.ContainsKey('StageApi-intent')) {
            $f.BadRequest = $true
            throw 'FIXTURE_EXPECTED_CONDITIONAL_TRANSFER'
        }
        $body = $Request.Content.ReadAsByteArrayAsync().GetAwaiter().GetResult()
        if ([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($body)) -cne $f.Expected) {
            $f.BadRequest = $true
            throw 'FIXTURE_UNEXPECTED_TRANSFER_BYTES'
        }
        if ($f.Mode -ceq 'Rejected') {
            $response = [Net.Http.HttpResponseMessage]::new([Net.HttpStatusCode]::PreconditionFailed)
            $response.Content = [Net.Http.StringContent]::new('fixture-private-response')
            return $response
        }
        if ($f.Mode -ceq 'LostPartial') {
            $f.Remote[$f.Transfer] = 'F'*64
            throw [IO.IOException]::new('fixture-private-socket-detail')
        }
        $f.Remote[$f.Transfer] = $f.Expected
        if ($f.Mode -ceq 'LostFull') { throw [IO.IOException]::new('fixture-private-socket-detail') }
        return [Net.Http.HttpResponseMessage]::new([Net.HttpStatusCode]::Created)
    }
}

# Run the real stage, mutation wrapper and upload functions with a fixture HTTP client.
& {
    foreach ($name in @('Invoke-ReleaseMutation','Get-ReleaseTransferName','Send-ReleaseJarTransfer',
            'Move-ReleaseJarTransfer','Publish-ReleaseJar')) {
        $definition = $parsed.Find({
            $args[0] -is [Management.Automation.Language.FunctionDefinitionAst] -and $args[0].Name -ceq $name
        }, $false)
        . ([scriptblock]::Create($definition.Extent.Text))
    }
    $testRoot = Join-Path ([IO.Path]::GetTempPath()) ('shale-stage-api-test-'+[guid]::NewGuid().ToString('N'))
    $state = Join-Path $testRoot ('pr2025-'+[guid]::NewGuid().ToString('N'))
    [void][IO.Directory]::CreateDirectory($state)
    try {
        $Stage = 'StageApi'
        $ReviewedCommit = 'a'*40
        $localJar = Join-Path $state 'candidate-api.jar'
        [IO.File]::WriteAllText($localJar,'fixture candidate jar bytes')
        $expected = (Get-FileHash -LiteralPath $localJar).Hash
        $plan = @{CandidateSHA256=$expected; CandidateName=('shale-mcp-pr2025-'+$expected.ToLowerInvariant()+'.jar')}
        $transfer = Get-ReleaseTransferName
        $fixture = @{Transfer=$transfer; Expected=$expected; Remote=@{}; Records=@{}; PutCalls=0;
            PromoteCalls=0; BadRequest=$false; Mode='Normal'; PublishedVerified=$false; TransferVerified=$false}
        $client = [DisconnectTestUploadClient]::new($fixture)
        function Has-ReleaseState($Name) { $fixture.Records.ContainsKey($Name) }
        function Save-ReleaseState($Name,$Data) {
            $fixture.Records.Add($Name,$Data)
            if ($Name -ceq 'StageApi-complete' -and -not $fixture.PublishedVerified) {
                throw 'FIXTURE_COMPLETED_WITHOUT_INDEPENDENT_READBACK'
            }
        }
        function Read-Host($Prompt) {
            if ($Prompt.Contains('SHALE_PR2025_PublishApiArtifact')) {
                if (-not $fixture.TransferVerified) { throw 'FIXTURE_APPROVAL_BEFORE_TRANSFER_VERIFICATION' }
                if ($fixture.Mode -ceq 'DeclinePublication') { return 'decline' }
                return 'SHALE_PR2025_PublishApiArtifact'
            }
            return 'SHALE_PR2025_StageApi'
        }
        function Get-ReleaseJarHash([string]$Name,[switch]$AllowMissing) {
            if (-not $fixture.Remote.ContainsKey($Name)) {
                if ($AllowMissing) { return 'ABSENT' }
                throw 'JAR_READBACK_REQUIRED'
            }
            $hash = $fixture.Remote[$Name]
            if ($Name -ceq $fixture.Transfer -and $hash -ceq $fixture.Expected) { $fixture.TransferVerified = $true }
            if ($Name -ceq $plan.CandidateName -and $hash -ceq $fixture.Expected) { $fixture.PublishedVerified = $true }
            return $hash
        }
        function Invoke-PilotScm([string]$Command) {
            $fixture.PromoteCalls++
            if (-not $fixture.TransferVerified -or -not $fixture.Records.ContainsKey('StageApi-publish-intent') -or
                $Command -cnotmatch "^python3 -c .+b64decode\('([a-zA-Z0-9+/=]+)'\)") {
                $fixture.BadRequest = $true
                throw 'FIXTURE_UNEXPECTED_PUBLICATION'
            }
            $source = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($Matches[1]))
            if (-not $source.Contains('renameat2') -or
                -not $source.Contains("b'/home/site/wwwroot/$($fixture.Transfer)', -100, b'/home/site/wwwroot/$($plan.CandidateName)', 1")) {
                $fixture.BadRequest = $true
                throw 'FIXTURE_PUBLICATION_MUST_BE_NO_REPLACE'
            }
            if ($fixture.Mode -ceq 'PromotionConflict') {
                # A different writer creates the final path after the precheck.
                $fixture.Remote[$plan.CandidateName] = $fixture.Expected
                throw 'SCM_PROJECTION_FAILED'
            }
            $fixture.Remote.Add($plan.CandidateName,$fixture.Remote[$fixture.Transfer])
            $fixture.Remote.Remove($fixture.Transfer)
            if ($fixture.Mode -ceq 'LostPromotion') { throw 'SCM_PROJECTION_FAILED' }
            return 'PUBLISHED'
        }
        function Assert-ReleaseApi($App,$Artifact) {
            if ($App -cne 'ON' -or $Artifact -cne 'Original') { throw 'FIXTURE_UNEXPECTED_STAGE_BASELINE' }
        }
        # Restore the real local hash guard after the earlier dispatch mocks.
        . (Join-Path $PSScriptRoot 'DisconnectRelease.ps1')

        foreach ($mode in @('Normal','Rejected','LostFull','LostPartial','DeclinePublication','PromotionConflict','LostPromotion','BadHash')) {
            $fixture.Mode = $mode
            $fixture.Remote.Clear()
            $fixture.Records.Clear()
            $fixture.PutCalls = 0
            $fixture.PromoteCalls = 0
            $fixture.BadRequest = $false
            $fixture.PublishedVerified = $false
            $fixture.TransferVerified = $false

            # Corrupt the file after the protected intent to exercise the upload-time rehash.
            if ($mode -ceq 'BadHash') {
                Invoke-ApprovedDisconnectReleaseStep $Stage 'SHALE_PR2025_StageApi' {} {
                    Save-ReleaseState 'StageApi-intent' @{}
                    [IO.File]::WriteAllText($localJar,'changed fixture candidate')
                } {
                    Expect-Denial { Send-ReleaseJarTransfer $transfer } 'REVIEWED_RELEASE_ARTIFACT_REQUIRED'
                } {}
                if ($fixture.PutCalls) { throw 'Changed bytes reached HTTP' }
                continue
            }

            $diagnostic = $null
            try { & $dispatch | Out-Null }
            catch { $diagnostic = Format-DisconnectReleaseFailure $Stage $script:releaseCheck $_ }
            $success = $mode -cin @('Normal','LostFull','LostPromotion')
            if ($fixture.BadRequest -or $fixture.PutCalls -ne 1 -or -not $fixture.Records.ContainsKey('StageApi-intent') -or
                $fixture.Records.ContainsKey('StageApi-complete') -ne $success) {
                throw "StageApi upload or evidence mismatch in $mode"
            }
            if ($success) {
                if ($diagnostic -or $fixture.PromoteCalls -ne 1 -or -not $fixture.PublishedVerified -or $fixture.Remote.ContainsKey($transfer)) {
                    throw "Expected one independently verified, immutable publication in $mode"
                }
            } else {
                $reason = switch ($mode) {
                    'Rejected' { 'IMMUTABLE_UPLOAD_FAILED httpStatus=412' }
                    'LostPartial' { 'CANDIDATE_TRANSFER_ACK_UNKNOWN' }
                    'DeclinePublication' { 'EXPLICIT_RELEASE_STAGE_APPROVAL_REQUIRED' }
                    'PromotionConflict' { 'SCM_PROJECTION_FAILED' }
                }
                if (-not $diagnostic -or -not $diagnostic.Contains("underlying=$reason") -or
                    $diagnostic.Contains('fixture-private') -or
                    $fixture.PromoteCalls -ne [int]($mode -ceq 'PromotionConflict')) {
                    throw "Upload failure or ambiguous acknowledgement diagnostic mismatch in $mode"
                }
                Expect-Denial { & $dispatch } 'PREVIOUS_ATTEMPT_RECONCILE_NO_RETRY'
                if ($fixture.PutCalls -ne 1) { throw "Stage retried after $mode" }
            }
        }
        [IO.File]::WriteAllText($localJar,'fixture candidate jar bytes')
        $fixture.Records.Clear()
        $fixture.Remote[$transfer] = $expected
        Expect-Denial { & $dispatch } 'TRANSFER_MUST_BE_NEW'
        if ($fixture.PutCalls -or $fixture.Records.Count) { throw 'Existing transfer reached authorized write path' }
        $Stage = 'SwitchApi'
        Expect-Denial { & $dispatch } 'STAGE_API_RECEIPT_REQUIRED'
    } finally {
        $entry = Get-Item -LiteralPath $testRoot
        if ($entry.FullName -ceq $testRoot -and -not ($entry.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
            Remove-Item -LiteralPath $entry.FullName -Recurse -Force
        }
    }
}
Write-Output 'PASS coordinated release approval, immutable staging, acknowledgement reconciliation, and rollback order mocks.'
