#Requires -Version 7.2
# Run with pwsh -NoProfile -File. Never pass a live credential as a canary.
$ErrorActionPreference='Stop'
$root=(Resolve-Path "$PSScriptRoot\..\..").Path
Push-Location $root
$previous=@{}
try {
    foreach($entry in (Get-ChildItem Env: | Where-Object Name -Match '^(SHALE|AZURE|SPRING|WEBSITE|SQLCMD|APP_|LIVE_|NEGOTIATE|WEBPUBSUB|JAVA_TOOL_OPTIONS|_JAVA_OPTIONS|JDK_JAVA_OPTIONS|MAVEN_ARGS|MAVEN_OPTS|DB_|SQLAZURE|SQLCONNSTR)')){
        $previous[$entry.Name]=$entry.Value
        Remove-Item -LiteralPath ('Env:'+$entry.Name)
    }
    $canary=[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
    $env:SHALE_AUTH_TOKEN_SECRET=$canary
    $tests='McpProductionOffBootTest,ShaleServerServiceConfigurationTest,McpProductionReadinessLocalSqlServerTest,SessionManagementContractTest,ServerAuthSessionLogoutTest,AuthControllerTest'
    $output= & mvn -o -pl shale-server -am "-Dtest=$tests" '-Dsurefire.failIfNoSpecifiedTests=false' test 2>&1
    $result=$LASTEXITCODE
    if(($output -join [Environment]::NewLine).Contains($canary)){throw 'Synthetic marker in Maven output'}
    $reports=@(Get-ChildItem -File shale-*/target/surefire-reports/*,shale-*/target/failsafe-reports/* -ErrorAction SilentlyContinue)
    foreach($file in $reports){
        if([IO.File]::ReadAllText($file.FullName).Contains($canary)){throw 'Synthetic marker in test reports'}
    }
    if($result -or !($reports | Where-Object Name -like 'TEST-*McpProductionOffBootTest.xml')){
        throw 'Isolated Maven tests failed or missing. Do not dump raw logs.'
    }
    $output | ForEach-Object {
        if("$_" -match 'Tests run: \d+, Failures: \d+, Errors: \d+, Skipped: \d+$'){Write-Host $Matches[0]}
    }
    Write-Host "Synthetic parent marker absent from Maven output and $($reports.Count) reports."
} finally {
    Remove-Item Env:SHALE_AUTH_TOKEN_SECRET -ErrorAction SilentlyContinue
    foreach($name in $previous.Keys){[Environment]::SetEnvironmentVariable($name,$previous[$name],'Process')}
    Pop-Location
}

