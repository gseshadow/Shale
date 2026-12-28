param([Parameter(Mandatory=$true)][string]$Path)
$ErrorActionPreference = 'Stop'
$azure = $env:SHALE_SIGN_PROVIDER -eq 'ShaleProduction'
if ($env:SHALE_SIGN_PROVIDER -and (!$azure -or $env:SHALE_WINDOWS_SIGNING_REQUIRED -ne 'true')) {
    throw 'Invalid or disabled signing profile.'
}
if ($azure) {
    $env:SHALE_SIGN_TIMESTAMP_URL = 'http://timestamp.acs.microsoft.com'
    $env:SHALE_SIGN_EXPECTED_SUBJECT = 'Brian Downing'
}
if ($env:SHALE_WINDOWS_SIGNING_REQUIRED -ne 'true') {
    Write-Host "Signing disabled; developer artifact remains unsigned: $Path"
    exit 0
}
if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) { throw "Signing input is missing: $Path" }
if (-not $env:SHALE_SIGNTOOL_PATH) { throw 'SHALE_SIGNTOOL_PATH is required when production signing is enabled.' }
if (-not (Test-Path -LiteralPath $env:SHALE_SIGNTOOL_PATH -PathType Leaf)) { throw 'Configured signtool is unavailable.' }
if (-not $env:SHALE_SIGN_TIMESTAMP_URL) { throw 'SHALE_SIGN_TIMESTAMP_URL is required for RFC3161 timestamping.' }
if (-not $env:SHALE_SIGN_EXPECTED_SUBJECT) { throw 'SHALE_SIGN_EXPECTED_SUBJECT is required for publisher verification.' }

$identity = @()
$reuse = $false
if ($azure) {
    if (!(Test-Path -LiteralPath $env:SHALE_SIGN_DLIB -PathType Leaf)) { throw 'Missing Artifact Signing client.' }
    $identity = @('/dlib', $env:SHALE_SIGN_DLIB, '/dmdf', "$PSScriptRoot\shale-signing.json")
    $name = [IO.Path]::GetFileName($Path)
    if ($name -in 'Shale.exe','ShaleRegistrationDiagnostic.exe','ShaleUpdater.exe') {
        $status = (Get-AuthenticodeSignature -LiteralPath $Path).Status
        if ($status -eq 'NotSigned') {
            . "$PSScriptRoot\repair-shale-launcher.ps1"
            # jpackage emits read-only files in its generated image.
            (Get-Item -LiteralPath $Path).IsReadOnly = $false
            Repair-ShaleLauncher $Path
        } elseif ($status -eq 'Valid') {
            # The updater can already be signed when copied from its app image.
            $reuse = $true
        } else { throw 'Invalid existing launcher signature.' }
    } elseif ($name -ne 'ShaleSetup-1.1.140.exe' -and $name -notmatch '^Shale-\d+\.\d+\.\d+\.msi$') { throw 'Unexpected production signing target.' }
} elseif ($env:SHALE_SIGN_CERT_THUMBPRINT) {
    $identity = @('/sha1', $env:SHALE_SIGN_CERT_THUMBPRINT)
} elseif ($env:SHALE_SIGN_CERT_PATH) {
    if (-not (Test-Path -LiteralPath $env:SHALE_SIGN_CERT_PATH -PathType Leaf)) { throw 'Configured signing certificate file is unavailable.' }
    $identity = @('/f', $env:SHALE_SIGN_CERT_PATH)
    if ($env:SHALE_SIGN_CERT_PASSWORD) { $identity += @('/p', $env:SHALE_SIGN_CERT_PASSWORD) }
} else { throw 'A certificate thumbprint or certificate path is required when production signing is enabled.' }

if (!$reuse) {
    & $env:SHALE_SIGNTOOL_PATH sign /fd SHA256 /tr $env:SHALE_SIGN_TIMESTAMP_URL /td SHA256 @identity $Path *> $null
    if ($LASTEXITCODE -ne 0) { throw 'Authenticode signing failed.' }
}
& $env:SHALE_SIGNTOOL_PATH verify /pa /all /tw $Path
if ($LASTEXITCODE -ne 0) { throw 'Authenticode verification failed.' }
$signature = Get-AuthenticodeSignature -LiteralPath $Path
if ($signature.Status -ne 'Valid') { throw 'Authenticode status is not Valid.' }
if (-not $signature.TimeStamperCertificate) { throw 'A valid RFC3161 timestamp is required.' }
$publisher = $signature.SignerCertificate.GetNameInfo(0,$false)
if ($publisher -ne $env:SHALE_SIGN_EXPECTED_SUBJECT -and $signature.SignerCertificate.Subject -ne $env:SHALE_SIGN_EXPECTED_SUBJECT) { throw 'Authenticode publisher identity does not match release policy.' }
Write-Host "Authenticode signature verified for $Path"
