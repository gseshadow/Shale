param([Parameter(Mandatory)][ValidatePattern('^\d+\.\d+\.\d+$')][string]$Version,
      [switch]$ForPublication)
$ErrorActionPreference = 'Stop'
$dist = Join-Path $PSScriptRoot '..\..\dist'
$sdk = Join-Path ${env:ProgramFiles(x86)} 'Windows Kits\10\bin\10.0.26100.0\x64\signtool.exe'
function Assert-ShaleSignature([string]$File) {
    $result = & $sdk verify /pa /all /tw $File
    if ($LASTEXITCODE -or !($result -match '^\s*0\s+sha256\s+RFC3161')) { throw "Invalid digest or timestamp on $File" }
    $sig = Get-AuthenticodeSignature -LiteralPath $File
    if ($sig.Status -ne 'Valid' -or !$sig.TimeStamperCertificate -or
        $sig.SignerCertificate.GetNameInfo(0,$false) -ne 'Brian Downing') { throw "Untrusted publisher or timestamp on $File" }
    Write-Host "Verified Brian Downing, SHA256 and RFC3161 on $File"
}
$guard = Join-Path $PSScriptRoot 'credential_guard.py'
$packages = @("$dist\Shale-$Version.msi", "$dist\ShaleApp-$Version.zip")
if ($ForPublication) { $packages += "$dist\ShaleApp-$Version-mac.zip" }
& python $guard release @packages
if ($LASTEXITCODE -ne 0) { throw 'Release package inspection failed.' }
& python $guard scan "$dist\shale-stable.json"
if ($LASTEXITCODE -ne 0) { throw 'Release configuration inspection failed.' }
$manifest = Get-Content "$dist\shale-stable.json" -Raw | ConvertFrom-Json
$zip = "$dist\ShaleApp-$Version.zip"
if ($manifest.version -ne $Version -or $manifest.sha256 -ne (Get-FileHash $zip).Hash) { throw 'Windows manifest mismatch.' }
if ($ForPublication) {
    $mac = "ShaleApp-$Version-mac.zip"
    if ($manifest.macZipUrl -notlike "*/$mac" -or $manifest.macSha256 -ne (Get-FileHash "$dist\$mac").Hash) {
        throw 'Matching Mac handoff required before publication.'
    }
}
Assert-ShaleSignature "$dist\Shale-$Version.msi"
$stage = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString())
New-Item -ItemType Directory -Path $stage | Out-Null
$archive = [IO.Compression.ZipFile]::OpenRead($zip)
try {
    $expected = @('Shale.exe','ShaleRegistrationDiagnostic.exe','app/updater/ShaleUpdater.exe')
    $entries = @($archive.Entries | Where-Object FullName -like '*.exe')
    if ($entries.Count -ne $expected.Count) { throw 'Unexpected launcher count.' }
    foreach ($name in $expected) {
        $entry = $archive.GetEntry($name)
        if (!$entry) { throw "Missing $name" }
        $target = Join-Path $stage $entry.Name
        [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,$target)
        Assert-ShaleSignature $target
    }
} finally {
    $archive.Dispose()
    Remove-Item -LiteralPath $stage -Recurse -Force
}
