@echo off
setlocal
if "%~1"=="" exit /b 2
if not "%~2"=="" exit /b 2
if /I not "%SHALE_WINDOWS_SIGNING_REQUIRED%"=="true" (
    echo Signing disabled; developer artifact remains unsigned: "%~1"
    exit /b 0
)
set "SHALE_SIGNING_HOST="
for /f "delims=" %%P in ('where pwsh.exe 2^>nul') do if not defined SHALE_SIGNING_HOST set "SHALE_SIGNING_HOST=%%P"
if not defined SHALE_SIGNING_HOST for /f "delims=" %%P in ('where powershell.exe 2^>nul') do if not defined SHALE_SIGNING_HOST set "SHALE_SIGNING_HOST=%%P"
if not defined SHALE_SIGNING_HOST (
    echo A PowerShell host is required when Windows signing is enabled.
    exit /b 3
)
"%SHALE_SIGNING_HOST%" -NoProfile -File "%~dp0sign-windows-artifact.ps1" -Path "%~1"
exit /b %ERRORLEVEL%
