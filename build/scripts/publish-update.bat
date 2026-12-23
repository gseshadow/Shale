@echo off
setlocal
cd /d "%~dp0"

set SCRIPT_DIR=%~dp0
set ROOT=%SCRIPT_DIR%..\..
for %%I in ("%ROOT%") do set ROOT=%%~fI

for /f %%i in ('powershell -NoProfile -Command "$m = [regex]::Match((Get-Content \"%ROOT%\pom.xml\" -Raw), '<version>([^<]+)</version>'); if ($m.Success) { $m.Groups[1].Value }"') do set VERSION=%%i
if "%VERSION%"=="" (
    echo Failed to resolve version from pom.xml
    exit /b 1
)

set DIST=%ROOT%\dist
set STORAGE_ACCOUNT=shalestorage
set CONTAINER=$web

set EXE_FILE=%DIST%\Shale-%VERSION%.msi
set ZIP_FILE=%DIST%\ShaleApp-%VERSION%.zip
set MAC_ZIP_FILE=%DIST%\ShaleApp-%VERSION%-mac.zip
set JSON_FILE=%DIST%\shale-stable.json

if not exist "%EXE_FILE%" (
    echo Missing installer: %EXE_FILE%
    exit /b 1
)
if not exist "%ZIP_FILE%" (
    echo Missing update zip: %ZIP_FILE%
    exit /b 1
)
if not exist "%JSON_FILE%" (
    echo Missing manifest: %JSON_FILE%
    exit /b 1
)

echo ====================================
pwsh.exe -NoProfile -File "%SCRIPT_DIR%\verify-shale-release.ps1" -Version "%VERSION%" -ForPublication || exit /b 1
echo Publishing Shale %VERSION%
echo ====================================
echo.

echo Azure account:
call az account show || exit /b 1
echo.

echo Uploading installer...
call az storage blob upload --account-name "%STORAGE_ACCOUNT%" --container-name "%CONTAINER%" --name "Shale-%VERSION%.msi" --file "%EXE_FILE%" --overwrite true --auth-mode login --no-progress --only-show-errors --output none || exit /b 1
echo Installer uploaded.
echo.

echo Uploading Windows update zip...
call az storage blob upload --account-name "%STORAGE_ACCOUNT%" --container-name "%CONTAINER%" --name "ShaleApp-%VERSION%.zip" --file "%ZIP_FILE%" --overwrite true --auth-mode login --no-progress --only-show-errors --output none || exit /b 1
echo Windows zip uploaded.
echo.

if exist "%MAC_ZIP_FILE%" (
    echo Uploading Mac update zip...
    call az storage blob upload --account-name "%STORAGE_ACCOUNT%" --container-name "%CONTAINER%" --name "ShaleApp-%VERSION%-mac.zip" --file "%MAC_ZIP_FILE%" --overwrite true --auth-mode login --no-progress --only-show-errors --output none || exit /b 1
    echo Mac zip uploaded.
    echo.
) else (
    echo No Mac zip found at:
    echo   %MAC_ZIP_FILE%
    echo Skipping Mac zip upload.
    echo.
)

echo Importing structured release notes into the authoritative release catalog...
python "%SCRIPT_DIR%import_release_catalog.py" "%JSON_FILE%" || exit /b 1
echo Release catalog import complete or not required.
echo.

echo Uploading manifest...
call az storage blob upload --account-name "%STORAGE_ACCOUNT%" --container-name "%CONTAINER%" --name "shale-stable.json" --file "%JSON_FILE%" --overwrite true --auth-mode login --no-progress --only-show-errors --output none || exit /b 1
echo Manifest uploaded.
echo.

echo Pruning old installers and zips (keeping newest 2 per platform)...
powershell -NoProfile -Command ^
  "$ErrorActionPreference='Stop';" ^
  "$acct='%STORAGE_ACCOUNT%';" ^
  "$container='%CONTAINER%';" ^
  "$blobs = az storage blob list --account-name $acct --container-name $container --auth-mode login | ConvertFrom-Json; if ($LASTEXITCODE -ne 0) { throw 'Release inventory failed' };" ^
  "$installers = $blobs | Where-Object { $_.name -match '^Shale-\d+\.\d+\.\d+\.msi$' } | Sort-Object { [DateTimeOffset]$_.properties.lastModified } -Descending;" ^
  "$winZips    = $blobs | Where-Object { $_.name -match '^ShaleApp-\d+\.\d+\.\d+\.zip$' } | Sort-Object { [DateTimeOffset]$_.properties.lastModified } -Descending;" ^
  "$macZips    = $blobs | Where-Object { $_.name -match '^ShaleApp-\d+\.\d+\.\d+-mac\.zip$' } | Sort-Object { [DateTimeOffset]$_.properties.lastModified } -Descending;" ^
  "$installers | Select-Object -Skip 2 | Where-Object { $_.name -ne 'Shale-%VERSION%.msi' } | ForEach-Object { Write-Host ('Deleting ' + $_.name); az storage blob delete --account-name $acct --container-name $container --name $_.name --auth-mode login --only-show-errors --output none | Out-Null; if ($LASTEXITCODE -ne 0) { throw 'Release artifact deletion failed' } };" ^
  "$winZips | Select-Object -Skip 2 | Where-Object { $_.name -ne 'ShaleApp-%VERSION%.zip' } | ForEach-Object { Write-Host ('Deleting ' + $_.name); az storage blob delete --account-name $acct --container-name $container --name $_.name --auth-mode login --only-show-errors --output none | Out-Null; if ($LASTEXITCODE -ne 0) { throw 'Release artifact deletion failed' } };" ^
  "$macZips | Select-Object -Skip 2 | Where-Object { $_.name -ne 'ShaleApp-%VERSION%-mac.zip' } | ForEach-Object { Write-Host ('Deleting ' + $_.name); az storage blob delete --account-name $acct --container-name $container --name $_.name --auth-mode login --only-show-errors --output none | Out-Null; if ($LASTEXITCODE -ne 0) { throw 'Release artifact deletion failed' } }" || exit /b 1
echo Prune complete.
echo.

echo Verifying blobs:
call az storage blob list --account-name "%STORAGE_ACCOUNT%" --container-name "%CONTAINER%" --auth-mode login --output table || exit /b 1

echo.
echo Publish complete.
exit /b 0
