[CmdletBinding()]param(
 [ValidateSet('Preflight','Permissions','Seed','Init','Verify','Api','Desktop','Start','Stop','PauseApi','Health','Acceptance','Reset')][string]$Action='Start',
 [string]$Source=(Resolve-Path "$PSScriptRoot\..\..").Path,
 [ValidateSet('cedar','lumen')][string]$Firm='cedar',
 [ValidateSet('admin','attorney1','attorney2','assistant1','assistant2','employee')][string]$Account='admin',
 [switch]$ExerciseLogin,[switch]$Accelerated,[switch]$SkipBuild,[string]$ConfirmReset
)
. "$PSScriptRoot\Common.ps1"
. "$PSScriptRoot\Launch.ps1"
. "$PSScriptRoot\Checks.ps1"
$Source=(Resolve-Path -LiteralPath $Source).Path
if($Source -notmatch '^[A-Za-z]:\\' -or $Source -match '[;"]'){throw 'Local source path required'}
if($Action -eq 'Stop'){Stop-Local;return}
if($Action -eq 'PauseApi'){Assert-Api; (Get-Instance Api).Kill();return}
if($Action -eq 'Reset' -and $ConfirmReset -cne 'RESET-SHALEDEV-SAMPLE-FIELDS'){throw 'Explicit sample-field reset phrase required'}
$inherited=@{}
try{
    foreach($entry in (Get-ChildItem Env: | Where-Object Name -Match '^(SHALE|AZURE|SPRING|WEBSITE|SQLCMD|APP_|LIVE_|NEGOTIATE|WEBPUBSUB|JAVA_TOOL_OPTIONS|_JAVA_OPTIONS|JDK_JAVA_OPTIONS|MAVEN_ARGS|MAVEN_OPTS|DB_|SQLAZURE|SQLCONNSTR)')){
        $inherited[$entry.Name]=$entry.Value
        Remove-Item -LiteralPath ('Env:'+$entry.Name)
    }
    Assert-Local
    if($Action -eq 'Preflight'){
        Show-Inventory
        foreach($name in 'java.exe','javac.exe','mvn.cmd'){$null=Get-Command $name}
        if((javac -version) -notmatch '^javac 21\.'){throw 'JDK 21 is required'}
        if(!(Test-Path "$Source\shale-server\pom.xml")){throw 'Missing Shale source'}
        if(!(Test-Path 'C:\Program Files\Microsoft SQL Server\Client SDK\ODBC\180\Tools\Binn\SQLCMD.EXE')){Write-Warning 'Optional SQLCMD 18 missing'}
        $null=Get-Service 'MSSQL$SQLEXPRESS'
        $package=Get-Command sqlpackage.exe -ErrorAction SilentlyContinue
        if($package){& $package.Source /Version}
        if(!(Test-Path "$HOME\.m2\repository\com\microsoft\sqlserver\mssql-jdbc")){Write-Warning 'Populate the offline Maven cache first'}
        if((Get-LocalValue "SELECT COUNT(*) FROM sys.security_policies WHERE is_enabled=0") -gt 0){throw 'Disabled security policies detected'}
        Write-Host "SQL Express loopback listener verified. Run Init or Verify for JDBC."
    }
    if($Action -eq 'Reset'){
        if((Get-Instance Desktop) -or (Get-Instance Api)){throw 'Stop local services first'}
        Invoke-LocalScript Reset @{confirmation=$ConfirmReset}
    }
if($Action -in 'Permissions','Init'){
    Initialize-Secrets
    Invoke-LocalScript Permissions @{app=(Get-LocalSecret app);runtime=(Get-LocalSecret runtime)}
}
if(!$SkipBuild -and $Action -in 'Start','Api','Desktop','Init'){Build-Local}
if($Action -in 'Seed','Init'){Initialize-Fixtures}
if($Action -in 'Init','Verify','Start','Api','Desktop'){Start-Local Probe}
if($Action -in 'Start','Api'){Start-Local Api}

if($Action -in 'Start','Api','Health','Acceptance','Desktop'){Wait-LocalApi}
if($Action -eq 'Health'){
    $desktop=Get-Instance Desktop
    Write-Host "Desktop present=$([bool]$desktop) accelerated=$((Get-Content "$state\Api.json" -Raw | ConvertFrom-Json).accelerated)"
}
if($Action -in 'Desktop','Acceptance'){
    $managed=Get-Content "$state\Api.json" -Raw|ConvertFrom-Json
    if($managed.source -ne $Source){throw 'Select the worktree used by the managed API'}
}
if($Action -in 'Start','Desktop'){Start-Local Desktop}
if($Action -eq 'Acceptance'){
    Start-Local Probe
    Write-Host 'Case note saved through CaseDao with an audit row'
    Test-Authentication
}
}finally{
    foreach($name in $inherited.Keys){[Environment]::SetEnvironmentVariable($name,$inherited[$name],'Process')}
}
