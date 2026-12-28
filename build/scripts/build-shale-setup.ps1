# Requires the existing release-signed.ps1 signing environment and trusted 139 media.
param([Parameter(Mandatory)][string]$Dist,
      [Parameter(Mandatory)][string]$LegacyMsi,
      [Parameter(Mandatory)][string]$LegacyZip)
$ErrorActionPreference='Stop'
$Dist=(Resolve-Path -LiteralPath $Dist).Path
$msi=Join-Path $Dist 'Shale-1.1.140.msi'
$zip=Join-Path $Dist 'ShaleApp-1.1.140.zip'
$exe=Join-Path $Dist 'ShaleSetup-1.1.140.exe'
$stage=Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString())
New-Item -ItemType Directory $stage|Out-Null
function Assert-Publisher([string]$File) {
    $sig=Get-AuthenticodeSignature -LiteralPath $File
    if ($sig.Status -ne 'Valid' -or !$sig.TimeStamperCertificate -or $sig.SignerCertificate.GetNameInfo(0,$false) -ne 'Brian Downing') {
        throw 'Untrusted setup package'
    }
}
try {
    if ($env:SHALE_WINDOWS_SIGNING_REQUIRED -ne 'true' -or $env:SHALE_SIGN_PROVIDER -ne 'ShaleProduction') { throw 'Signed setup required' }
    Assert-Publisher $msi
    $hash=(Get-FileHash -LiteralPath $msi).Hash
    $guard=Join-Path $PSScriptRoot 'credential_guard.py'
    & python -B $guard release $msi $zip
    if ($LASTEXITCODE) { throw 'Input inspection failed' }
    & python -B "$PSScriptRoot/setup_inventory.py" $LegacyMsi $LegacyZip "$stage/old" legacy
    if ($LASTEXITCODE) { throw 'Legacy inventory failed' }
    & python -B "$PSScriptRoot/setup_inventory.py" $msi $zip "$stage/current"
    if ($LASTEXITCODE) { throw 'Payload inventory failed' }
    $installer=New-Object -ComObject WindowsInstaller.Installer
    $db=$installer.OpenDatabase($msi,0)
    $query=$db.OpenView("SELECT Value FROM Property WHERE Property='ProductCode'")
    $query.Execute()
    $product=$query.Fetch().StringData(1)
    if ($product -notmatch '^\{[0-9a-f-]{36}\}$') { throw 'Unexpected product ID' }
    "internal static class Payload {public const string Hash=""$hash"", Product=""$product"";}" | Set-Content "$stage\Payload.cs" -Encoding ascii
    $src=Join-Path $PSScriptRoot '..\packaging\windows\setup'
    & "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /target:winexe /platform:x64 /optimize+ /codepage:65001 "/out:$stage\ShaleSetup-1.1.140.exe" "/win32icon:$PSScriptRoot\..\assets\Shale.ico" "/resource:$msi,package" "/resource:$stage\old,legacy" "/resource:$stage\current,current" "$src\Setup.cs" "$stage\Payload.cs"
    if ($LASTEXITCODE) { throw 'Setup compilation failed' }
    $candidate="$stage\ShaleSetup-1.1.140.exe"
    & python -B $guard scan $candidate
    if ($LASTEXITCODE) { throw 'Setup inspection failed' }
    & "$PSScriptRoot/sign-windows-artifact.bat" $candidate
    if ($LASTEXITCODE) { throw 'Setup signing failed' }
    Assert-Publisher $candidate
    & python -B $guard scan $candidate
    if ($LASTEXITCODE) { throw 'Signed setup inspection failed' }
    $assembly=[Reflection.Assembly]::Load([IO.File]::ReadAllBytes($candidate))
    $stream=$assembly.GetManifestResourceStream("package")
    try { if ((Get-FileHash -InputStream $stream).Hash -ne $hash) {throw 'Embedded MSI mismatch'} }
    finally { $stream.Dispose() }
    Copy-Item -LiteralPath $candidate -Destination $exe -Force
    Assert-Publisher $exe
    Get-FileHash -LiteralPath $exe
} finally {
    Remove-Item -LiteralPath $stage -Recurse -Force
}

