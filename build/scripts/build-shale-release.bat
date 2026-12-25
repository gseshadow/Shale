@echo off
setlocal
cd /d "%~dp0"

set "SCRIPT_DIR=%~dp0"
for %%I in ("%SCRIPT_DIR%..\..") do set "ROOT=%%~fI"

for /f %%i in ('powershell -NoProfile -Command "$m = [regex]::Match((Get-Content \"%ROOT%\pom.xml\" -Raw), '<version>([^<]+)</version>'); if ($m.Success) { $m.Groups[1].Value }"') do set VERSION=%%i
if "%VERSION%"=="" (
    echo Failed to resolve version from pom.xml
    exit /b 1
)

echo ====================================
echo Building Shale Release %VERSION%
echo ====================================

set DESKTOP_TARGET=%ROOT%\shale-desktop\target
set UPDATER_TARGET=%ROOT%\shale-updater\target
set DESKTOP_JAR=%DESKTOP_TARGET%\shale-desktop-%VERSION%.jar
set UPDATER_JAR=%UPDATER_TARGET%\shale-updater-%VERSION%.jar
set RUNTIME_INPUT=%ROOT%\build\staging\desktop-input
set DESKTOP_LIB=%DESKTOP_TARGET%\lib
set DIST=%ROOT%\dist
set DIST_APP=%ROOT%\dist-appimage
set ASSETS_DIR=%ROOT%\build\assets
set JMODS_DIR=%ASSETS_DIR%\javafx-jmods-21.0.10
set DIAGNOSTIC_LAUNCHER_CONFIG=%ROOT%\build\packaging\windows\shale-registration-diagnostic.properties

if not exist "%DIST%" mkdir "%DIST%"
if not exist "%DIST_APP%" mkdir "%DIST_APP%"

echo Cleaning dist folders...
if exist "%DIST%\*" del /q "%DIST%\*" 2>nul
if exist "%DIST_APP%\Shale" rmdir /s /q "%DIST_APP%\Shale" 2>nul
if exist "%ROOT%\dist-updater\ShaleUpdater" rmdir /s /q "%ROOT%\dist-updater\ShaleUpdater" 2>nul
echo Dist cleanup complete.
echo.

python "%ROOT%\build\scripts\credential_guard.py" scan "%ROOT%\shale-desktop\src\main\resources" "%ROOT%\build\packaging\windows" "%ROOT%\build\scripts\shale-signing.json" || goto :fail
pushd "%ROOT%" || goto :fail
call mvn -f "%ROOT%\pom.xml" -pl shale-desktop,shale-updater -am clean package
if errorlevel 1 (
    popd
    goto :fail
)
popd

if not exist "%DESKTOP_JAR%" goto :missing_desktop_jar
if not exist "%UPDATER_JAR%" goto :missing_updater_jar
if not exist "%DESKTOP_LIB%\" goto :missing_desktop_lib
if not exist "%DIAGNOSTIC_LAUNCHER_CONFIG%" goto :fail
python "%ROOT%\build\scripts\windows_msi_payload.py" launcher "%DIAGNOSTIC_LAUNCHER_CONFIG%" || goto :fail

>"%DESKTOP_TARGET%\shale-installed-version.properties" echo schemaVersion=1
>>"%DESKTOP_TARGET%\shale-installed-version.properties" echo version=%VERSION%
>>"%DESKTOP_TARGET%\shale-installed-version.properties" echo channel=PRODUCTION

call "%ROOT%\build\scripts\build-updater.bat" --package-only || goto :fail

python "%ROOT%\build\scripts\windows_runtime_input.py" "%DESKTOP_TARGET%" "%RUNTIME_INPUT%" "%VERSION%" || goto :fail
if not defined JAVA_HOME for /f "delims=" %%J in ('where java.exe 2^>nul') do if not defined JAVA_HOME for %%H in ("%%~dpJ..") do set "JAVA_HOME=%%~fH"
call "%ROOT%\build\native\windows-toast\build-native.bat" "%RUNTIME_INPUT%\native" || goto :fail
copy /y "%ROOT%\build\packaging\windows\shale-windows-toast.properties" "%RUNTIME_INPUT%\shale-windows-toast.properties" >nul || goto :fail

python "%ROOT%\build\scripts\credential_guard.py" release "%RUNTIME_INPUT%" || goto :fail
echo Building desktop application image...
jpackage ^
  --type app-image ^
  --name Shale ^
  --input "%RUNTIME_INPUT%" ^
  --dest "%DIST_APP%" ^
  --main-jar "shale-desktop-%VERSION%.jar" ^
  --main-class "com.shale.desktop.ShaleLauncher" ^
  --add-launcher ShaleRegistrationDiagnostic="%DIAGNOSTIC_LAUNCHER_CONFIG%" ^
  --module-path "%JMODS_DIR%" ^
  --add-modules javafx.controls,javafx.fxml,java.sql,java.naming,java.net.http,jdk.crypto.ec ^
  --icon "%ASSETS_DIR%\Shale.ico" || goto :fail

python "%ROOT%\build\scripts\windows_msi_payload.py" image "%DIST_APP%\Shale" || goto :fail

python "%ROOT%\build\scripts\credential_guard.py" release "%DIST_APP%\Shale" || goto :fail
rem Sign final executable bytes before ZIP hashing/manifest publication or MSI construction.
call "%ROOT%\build\scripts\sign-windows-artifact.bat" "%DIST_APP%\Shale\Shale.exe" || goto :fail
call "%ROOT%\build\scripts\sign-windows-artifact.bat" "%DIST_APP%\Shale\ShaleRegistrationDiagnostic.exe" || goto :fail
call "%ROOT%\build\scripts\sign-windows-artifact.bat" "%DIST_APP%\Shale\app\updater\ShaleUpdater.exe" || goto :fail

set "ZIP_HOST=powershell"
where pwsh.exe >nul 2>&1 && set "ZIP_HOST=pwsh.exe"
%ZIP_HOST% -NoProfile -Command "Compress-Archive -Path '%DIST_APP%\Shale\*' -DestinationPath '%DIST%\ShaleApp-%VERSION%.zip' -Force" || goto :fail

python "%ROOT%\build\scripts\credential_guard.py" release "%DIST%\ShaleApp-%VERSION%.zip" || goto :fail
echo Starting validated Windows MSI build...
call "%ROOT%\build\scripts\build-shale-windows-msi.bat" || goto :fail

echo Release build complete.
exit /b 0

:missing_desktop_jar
echo Combined Maven build completed but the exact-version desktop JAR is missing.
echo Missing artifact: desktop JAR
echo Expected path: "%DESKTOP_JAR%"
echo Resolved root-POM version: "%VERSION%"
goto :fail

:missing_updater_jar
echo Combined Maven build completed but the exact-version updater JAR is missing.
echo Missing artifact: updater JAR
echo Expected path: "%UPDATER_JAR%"
echo Resolved root-POM version: "%VERSION%"
goto :fail

:missing_desktop_lib
echo Combined Maven build completed but the desktop dependency directory is missing.
echo Missing artifact: desktop runtime dependency directory
echo Expected path: "%DESKTOP_LIB%"
echo Resolved root-POM version: "%VERSION%"
goto :fail

:fail
echo build-shale-release.bat failed.
exit /b 1
