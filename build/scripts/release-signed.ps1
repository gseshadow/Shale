param([Parameter(Mandatory)][ValidatePattern('^\d+\.\d+\.\d+$')][string]$Version,
      [ValidateSet('true','false')][string]$MandatoryUpdate = 'false',
      [string]$SetupFromDist, [string]$LegacyMsi, [string]$LegacyZip)
$ErrorActionPreference = 'Stop'
if (-not [Environment]::Is64BitProcess) { throw 'Use x64 PowerShell.' }
if ((az account show --query name -o tsv 2>$null) -ne 'Shale Subscription' -or $LASTEXITCODE) {
    throw 'Check Azure CLI login and active subscription.'
}
if (-not (dotnet --list-runtimes | Select-String '^Microsoft.NETCore.App 10\.')) { throw 'Install x64 .NET 10.' }
$env:SHALE_SIGNTOOL_PATH = Join-Path ${env:ProgramFiles(x86)} 'Windows Kits\10\bin\10.0.26100.0\x64\signtool.exe'
$tool = Get-AuthenticodeSignature -LiteralPath $env:SHALE_SIGNTOOL_PATH
if ($tool.Status -ne 'Valid' -or $tool.SignerCertificate.GetNameInfo(0,$false) -ne 'Microsoft Corporation') {
    throw 'Install Microsoft Windows SDK 26100 x64 SignTool.'
}
$stage = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString())
New-Item -ItemType Directory -Path $stage | Out-Null
try {
    $name = 'microsoft.artifactsigning.client.1.0.151.nupkg'
    $file = Join-Path $stage $name
    Invoke-WebRequest "https://api.nuget.org/v3-flatcontainer/microsoft.artifactsigning.client/1.0.151/$name" -OutFile $file
    if ((Get-FileHash $file).Hash -ne '35375A4BC4E1102DA729FC3D8D9925F774C3BAAE6B8B7FF6398D948CA9AB0D8A') {
        throw 'Unexpected Microsoft signing package digest.'
    }
    dotnet nuget verify $file
    if ($LASTEXITCODE) { throw 'NuGet signature verification failed.' }
    [IO.Compression.ZipFile]::ExtractToDirectory($file, $stage)
    $env:SHALE_SIGN_DLIB = Join-Path $stage 'bin\x64\Azure.CodeSigning.Dlib.dll'
    $env:SHALE_WINDOWS_SIGNING_REQUIRED = 'true'
    $env:SHALE_SIGN_PROVIDER = 'ShaleProduction'
    $env:AZURE_TOKEN_CREDENTIALS = $null
    $env:SHALE_SIGN_CERT_PASSWORD = $null
    $env:SHALE_SIGN_CERT_PATH = $null
    $env:SHALE_SIGN_CERT_THUMBPRINT = $null
    if ($SetupFromDist) {
        if ($Version -ne '1.1.140' -or !$LegacyMsi -or !$LegacyZip) { throw 'Expected 140 release and both 139 archives.' }
        & "$PSScriptRoot\build-shale-setup.ps1" -Dist $SetupFromDist -LegacyMsi $LegacyMsi -LegacyZip $LegacyZip
        return
    }
    & "$PSScriptRoot\release.bat" $Version $MandatoryUpdate
    if ($LASTEXITCODE) { throw 'Signed build failed. Discard partial outputs.' }
    & "$PSScriptRoot\verify-shale-release.ps1" -Version $Version
} finally {
    Remove-Item -LiteralPath $stage -Recurse -Force
}
