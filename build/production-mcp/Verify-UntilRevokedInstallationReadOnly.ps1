#Requires -Version 7.5
param([switch]$Verify)
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
foreach($name in @('report.json','journal.json')){if(Test-Path -LiteralPath (Join-Path $PSScriptRoot $name)){throw 'PRESERVED_NATIVE_CHECK_NO_RETRY'}}
Set-Location -LiteralPath 'C:\Eclipse\Workspace\shale-parent'
$Host.UI.RawUI.WindowTitle='Shale PRODUCTION - catalog-only installation check; serving OFF'
$pins=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'pinned-files.json') -Raw|ConvertFrom-Json
foreach($p in $pins){if((Get-FileHash -LiteralPath $p.Path).Hash -cne $p.SHA256){throw 'INSTALLATION_CHECK_INPUT_CHANGED'}}
function Assert-LocalVerifierInventory {
 $expected=@(Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'runtime-files.json')|ConvertFrom-Json)
 $actual=@(foreach($directory in @('runtime','classes')){Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot $directory) -Recurse -File|ForEach-Object {[IO.Path]::GetRelativePath($PSScriptRoot,$_.FullName).Replace('\','/')}})
 if($actual.Count -ne $expected.Count -or @(Compare-Object -ReferenceObject @($expected) -DifferenceObject @($actual)).Count -ne 0){throw 'UNREVIEWED_VERIFIER_CLASSPATH_FILE'}
}
Assert-LocalVerifierInventory
. .\build\production-mcp\ProductionSchema.ps1
. .\build\production-mcp\ProductionOriginalPasswordRecovery.ps1
. .\build\production-mcp\ProductionDormantConfiguration.ps1
. .\build\production-mcp\ProductionInstallationInput.ps1
. (Join-Path $PSScriptRoot 'PrivateAzureTransport.ps1')
. (Join-Path $PSScriptRoot 'HermesProcess.ps1')
$packet='C:\Eclipse\Workspace\shale-parent\work\production-mcp-package-0aadf729f0724679833a2dbddb830a8f';$mh='C1F4184CF4FF8A46953EE39649565F81B5EC7E57B69D352B00327B70E505984A';$hh='FB9E3F03A2C5FE2DE10B6553F15A9F3FD9D11E551AEE5CC827AFEA3DFA9A5BD9'
$appId='/subscriptions/cd334e90-1e97-4b68-b4e3-80bf7b438546/resourceGroups/Shale/providers/Microsoft.Web/sites/shale-api';$arm='https://management.azure.com'+$appId;$scm='https://shale-api-hsd6hrcya0g4amhv.scm.southcentralus-01.azurewebsites.net'
$client=$null;$token=$null;$process=$null;$processStarted=$false;$settings=$null;$password=$null;$encoded=$null;$bytes=$null;$inputConsumer=$null;$phase='validation';$status='FAILED';$failure='INSTALLATION_CHECK_FAILED';$approved=$false;$safeLines=@();$sqlCode=0;$before=$null;$after=$null
$nativePlan=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'native-plan.json')|ConvertFrom-Json
$selectedMap=@(Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'selected-map.json')|ConvertFrom-Json)
$locks=[Collections.Generic.List[IDisposable]]::new();$journalPath=Join-Path $PSScriptRoot 'journal.json'
function Assert-ReviewedSchemaPacket([string]$Packet,[string]$ManifestHash,[string]$HashListHash) {
 $root=[IO.Path]::GetFullPath($Packet)
 $work=[IO.Path]::GetFullPath('C:\Eclipse\Workspace\shale-parent\work')+[IO.Path]::DirectorySeparatorChar
 if(-not $root.StartsWith($work,[StringComparison]::OrdinalIgnoreCase)){throw 'PACKET_OUTSIDE_WORK'}
 if((Get-FileHash -LiteralPath (Join-Path $root 'manifest.json')).Hash -cne $ManifestHash -or
    (Get-FileHash -LiteralPath (Join-Path $root 'sha256.json')).Hash -cne $HashListHash){throw 'PACKET_CHANGED'}
 $manifest=Get-Content -LiteralPath (Join-Path $root 'manifest.json') -Raw|ConvertFrom-Json
 if($manifest.Status -cne 'PREPARED_NOT_AUTHORIZED' -or $manifest.ProductionSqlTarget -cne 'shale.database.windows.net/Shale'){throw 'PRODUCTION_PACKET_REQUIRED'}
 $hashes=@(Get-Content -LiteralPath (Join-Path $root 'sha256.json') -Raw|ConvertFrom-Json)
 foreach($entry in $hashes){
  $full=[IO.Path]::GetFullPath((Join-Path $root $entry.File))
  if(-not $full.StartsWith($root+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase) -or
     ((Get-Item -LiteralPath $full).Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0 -or
     (Get-FileHash -LiteralPath $full).Hash -cne $entry.SHA256){throw 'PACKET_CHANGED'}
 }
 return $true
}
function Get-CheckSettings {
 $s=(Invoke-PrivateConfigurationApi 'POST' ($script:arm+'/config/appsettings/list?api-version=2024-11-01'))['properties']
 if($s['SPRING_PROFILES_ACTIVE'] -cne 'azure'){throw 'FIXED_AZURE_PROFILE_REQUIRED'}
 $proposal=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'dormant-proposal.json')|ConvertFrom-Json -AsHashtable
 foreach($k in $proposal.Keys){if(-not $s.ContainsKey($k) -or $s[$k] -cne $proposal[$k]){throw 'APP_NOT_IN_REVIEWED_UNTIL_REVOKED_DORMANT_STATE'}}
 $known=@($proposal.Keys)
 foreach($e in $script:selectedMap){
  if($s[$e.Prefix+'_USERNAME'] -cne $e.User -or $s[$e.Prefix+'_JDBCURL'] -cne 'jdbc:sqlserver://shale.database.windows.net;databaseName=Shale'){throw 'CAPABILITY_CONSUMER_DRIFT'}
  foreach($suffix in @('JDBCURL','USERNAME','PASSWORD')){$known+=$e.Prefix+'_'+$suffix}
 }
 if($script:selectedMap.Count -ne 16){throw 'SIXTEEN_MCP_CONSUMERS_REQUIRED'}
 foreach($k in $s.Keys){
  if($k -imatch '^shale[._-]ai' -and $k -cnotin $known){throw 'UNREVIEWED_AI_SETTING_ALIAS'}
  if($k -imatch '^(JAVA_OPTS|JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS|SPRING_APPLICATION_JSON|SPRING_CONFIG_.*|SPRING_MAIN_.*)$' -and -not [string]::IsNullOrWhiteSpace($s[$k])){throw 'RUNTIME_OVERRIDE_REQUIRES_REVIEW'}
 }
 return $s
}
function Confirm-ExactDeployedJar {
 $web=(Invoke-PrivateConfigurationApi 'GET' ($script:arm+'/config/web?api-version=2024-11-01'))['properties']
 $file=$script:nativePlan.ServerFile
 if($web['numberOfWorkers'] -ne 1 -or [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes([string]$web['appCommandLine']))) -cne $script:nativePlan.StartupSHA256 -or $web['linuxFxVersion'] -cne 'JAVA|21-java21' -or ([string]$web['appCommandLine']) -cnotmatch [regex]::Escape('/home/site/wwwroot/'+$file) -or ([string]$web['appCommandLine']) -imatch 'shale[._-]ai|spring[._-]config|spring[._-]application[._-]json|profiles.active\s*=\s*(dev|local|test)'){throw 'DEPLOYED_STARTUP_CHANGED'}
 $r=Invoke-PrivateConfigurationApi 'POST' ($script:scm+'/api/command') @{command=('sha256sum /home/site/wwwroot/'+$file);dir='/home/site/wwwroot'}
 if($r['ExitCode'] -ne 0 -or ([string]$r['Output']).Trim() -ine ($script:nativePlan.ServerSHA256.ToLowerInvariant()+'  /home/site/wwwroot/'+$file)){throw 'DEPLOYED_ARTIFACT_HASH_CHANGED'}
 return Get-SettingsFingerprint @{Startup=[string]$web['appCommandLine'];Runtime=[string]$web['linuxFxVersion']}
}
function Write-CheckJournal([string]$State){[IO.File]::WriteAllText($script:journalPath,(@{State=$State;Approved=$script:approved;Target='shale.database.windows.net/Shale';NoAppMutation=$true;NoSqlMutation=$true;Utc=[datetime]::UtcNow.ToString('o')}|ConvertTo-Json))}
if(-not $Verify){Write-Output 'REVIEW ONLY: exact native check inputs validated. No configured credentials read, Azure/SQL or JVM verifier started.';exit}
try{
 [void](Assert-ReviewedSchemaPacket $packet $mh $hh)
 $deployed=Get-Content -LiteralPath $nativePlan.DeploymentReport -Raw|ConvertFrom-Json
 if($deployed.Status -cne 'DEPLOYMENT_RECONCILED_HEALTHY_CONTROLS_OFF' -or $deployed.CandidateSHA256 -cne $nativePlan.ServerSHA256 -or $deployed.StartupFingerprint -cne $nativePlan.StartupSHA256){throw 'VERIFIED_DORMANT_SERVER_REQUIRED'}
 $configured=Get-Content -Raw -LiteralPath $nativePlan.ConfigurationReport|ConvertFrom-Json
 if($configured.Status -cne 'UNTIL_REVOKED_CONFIGURATION_APPLIED_CONTROLS_OFF' -or -not $configured.Approved -or $configured.FreshStartupProjection.Off -lt 1 -or $configured.FreshStartupProjection.BoundLaunch -lt 1 -or $configured.FreshStartupProjection.Started -lt 1 -or $configured.Contract -cne 'UNTIL_REVOKED_V1' -or $configured.AllowedSettingEntries -ne 22){throw 'VERIFIED_UNTIL_REVOKED_DORMANT_CONFIGURATION_REQUIRED'}
 if(Test-Path -LiteralPath $journalPath){throw 'INSTALLATION_CHECK_ALREADY_STARTED_NO_RETRY'}
 foreach($name in @('production-mcp-installation.lock','production-mcp-inventory.lock')){$locks.Add([IO.File]::Open((Join-Path (Get-Location) ('work/'+$name)),'OpenOrCreate','ReadWrite','None'))}
 Write-Host 'PRODUCTION READ ONLY: exact deployed until-revoked MCP installation and eighteen isolated configured service identities; Shale only.'
 Write-Host 'Reads configured credentials privately after approval; no owner or service password entry is needed.'
 Write-Host 'Catalog/isolation verification only. No Case/User records, OAuth issuance, functional replay, SQL mutation, App Settings, restart, deployment, tenant enablement or MCP activation.'
 Write-Host 'One standalone JVM in UTC uses the exact deployed JAR verifier classes. Full catalog checks may take several minutes; progress notices are not results.'
 Write-Host 'This does not certify resident application readiness or activate serving. Controls remain OFF.'
 $phase='approval';$clock=[Diagnostics.Stopwatch]::StartNew()
 $inputProtocol=Read-Host 'Type VERIFY_SHALE_MCP_UNTIL_REVOKED_INSTALLATION_READ_ONLY to approve ONLY private configured-credential use and these read-only checks'
 if($inputProtocol -cne 'VERIFY_SHALE_MCP_UNTIL_REVOKED_INSTALLATION_READ_ONLY'){throw 'EXACT_UNTIL_REVOKED_READ_ONLY_APPROVAL_REQUIRED'}
 if($clock.Elapsed.TotalMinutes -gt 15){throw 'APPROVAL_WINDOW_EXPIRED'}
 $approved=$true;foreach($p in $pins){if((Get-FileHash -LiteralPath $p.Path).Hash -cne $p.SHA256){throw 'INSTALLATION_CHECK_INPUT_CHANGED'}}
 Assert-LocalVerifierInventory
 $token=Invoke-HermesAzureRaw -Arguments @('account','get-access-token','--resource','https://management.azure.com/','--subscription','cd334e90-1e97-4b68-b4e3-80bf7b438546','--query','accessToken','--output','tsv')
 if([string]::IsNullOrWhiteSpace($token)){throw 'EXISTING_AZURE_SIGNIN_REQUIRED'}
 $h=[Net.Http.HttpClientHandler]::new();$h.AllowAutoRedirect=$false;$h.UseCookies=$false;$client=[Net.Http.HttpClient]::new($h);$client.Timeout=[TimeSpan]::FromSeconds(180);$client.DefaultRequestHeaders.Authorization=[Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer',$token.Trim());$token=$null
 $phase='private-configured-identity-read';$settings=Get-CheckSettings;$before=Get-SettingsFingerprint $settings;$startupBefore=Confirm-ExactDeployedJar
 $prefixes=@('SHALE_AI_DATA','SHALE_AI_DATA_VERIFIER','SHALE_APP','SHALE_RT','SHALE_AI_OAUTH_BOOTSTRAP')+@(($selectedMap|Select-Object -Skip 3)|ForEach-Object Prefix)
 if($prefixes.Count -ne 18){throw 'EIGHTEEN_IDENTITY_INPUTS_REQUIRED'}
 $inputs=[Collections.Generic.List[object]]::new()
 foreach($prefix in $prefixes){
  $inputConsumer=$prefix
  if($prefix -cin @('SHALE_APP','SHALE_RT')){
   $userKey=Get-FirstNonblankSettingKey $settings @(($prefix+'_DB_USER'),($prefix+'_USER'))
   $passKey=Get-FirstNonblankSettingKey $settings @(($prefix+'_DB_PASSWORD'),($prefix+'_PASS'))
   $urlKey=Get-FirstNonblankSettingKey $settings @(($prefix+'_DB_URL'),($prefix+'_JDBC_URL'))
  }else{$userKey=$prefix+'_USERNAME';$passKey=$prefix+'_PASSWORD';$urlKey=$prefix+'_JDBCURL'}
  $inputConsumer=$prefix;Assert-FixedProductionJdbcTarget ([string]$settings[$urlKey])
  if([string]::IsNullOrEmpty($settings[$userKey]) -or [string]::IsNullOrEmpty($settings[$passKey])){throw 'CONFIGURED_SERVICE_CREDENTIAL_REQUIRED'}
  $inputs.Add(@([string]$settings[$userKey],[string]$settings[$passKey]))
 }
 $settings=$null
 $info=[Diagnostics.ProcessStartInfo]::new();$info.FileName=(Get-Command java).Source;$info.UseShellExecute=$false;$info.CreateNoWindow=$true;$info.RedirectStandardInput=$true;$info.RedirectStandardOutput=$true;$info.RedirectStandardError=$true
 foreach($argument in @('-Duser.timezone=UTC','-cp',([IO.File]::ReadAllText((Join-Path $PSScriptRoot 'classpath.txt'))),'com.shale.server.oauth.UntilRevokedInstallationCheck')){[void]$info.ArgumentList.Add($argument)}
 foreach($key in @($info.Environment.Keys)){if($key -notin @('PATH','SystemRoot','WINDIR','TEMP','TMP','USERPROFILE','LOCALAPPDATA','APPDATA','JAVA_HOME')){[void]$info.Environment.Remove($key)}}
 $process=[Diagnostics.Process]::new();$process.StartInfo=$info;Write-CheckJournal 'STARTING_STANDALONE_READ_ONLY_VERIFIER';[void]$process.Start();$processStarted=$true
 $stdout=$process.StandardOutput.ReadToEndAsync();$stderr=$process.StandardError.ReadToEndAsync();$process.StandardInput.WriteLine($inputProtocol)
 foreach($pair in $inputs){foreach($value in $pair){$bytes=[Text.Encoding]::UTF8.GetBytes($value);try{$process.StandardInput.WriteLine([Convert]::ToBase64String($bytes))}finally{[Security.Cryptography.CryptographicOperations]::ZeroMemory($bytes);$bytes=$null}}}
 $process.StandardInput.Close();$inputs.Clear();$pair=$null;$value=$null
 $phase='native-catalog-verification';$watch=[Diagnostics.Stopwatch]::StartNew();$notice=0
 while(-not $process.WaitForExit(1000)){
  if($watch.Elapsed.TotalSeconds -ge 1320){$process.Kill($true);throw 'INSTALLATION_CHECK_WATCHDOG_TIMEOUT'}
  if($watch.Elapsed.TotalSeconds -ge $notice+30){$notice=[int]$watch.Elapsed.TotalSeconds;Write-Host ('Read-only installation verification still running; '+$notice+' seconds. No serving controls have changed.')}
 }
 $raw=$stdout.GetAwaiter().GetResult();[void]$stderr.GetAwaiter().GetResult()
 $safeLines=@($raw -split '\r?\n'|Where-Object {$_ -cmatch '^(?:PHASE\|(?:IDENTITIES|CATALOG)\|(?:START|PASS)|FAILURE_PHASE\|(?:INPUT|IDENTITIES|CATALOG)|RESULT\|(?:PASS|FAIL)\|[0-9]+\|-?[0-9]+)$'});$raw=$null
 [IO.File]::WriteAllLines((Join-Path $PSScriptRoot 'safe-verifier-results.log'),$safeLines)
 $result=@($safeLines|Where-Object {$_ -cmatch '^RESULT\|'});if($result.Count -ne 1){throw 'VERIFIER_CLOSED_RESULT_REQUIRED'}
 $sqlCode=[int]($result[0].Split('|')[3]);if($process.ExitCode -ne 0 -or $result[0] -cnotmatch '^RESULT\|PASS\|'){throw 'NATIVE_INSTALLATION_VERIFICATION_FAILED'}
 $phase='unchanged-application-postcheck';$settings=Get-CheckSettings;$after=Get-SettingsFingerprint $settings;$settings=$null
 if($before -cne $after -or $startupBefore -cne (Confirm-ExactDeployedJar)){throw 'APPLICATION_DRIFT_DURING_READ_ONLY_CHECK'}
 $status='UNTIL_REVOKED_CONFIGURED_NATIVE_READ_ONLY_PASS';$failure=$null;Write-CheckJournal $status
}catch{if($_.Exception.Message -cmatch '^[A-Z][A-Z0-9_]{5,100}$'){$failure=$_.Exception.Message}}
finally{
 if($process){if($processStarted -and -not $process.HasExited){$process.Kill($true);[void]$process.WaitForExit(10000)};$process.Dispose()};if($client){$client.Dispose()};foreach($held in $locks){$held.Dispose()}
 $client=$null;$token=$null;$settings=$null;$inputs=$null;$pair=$null;$value=$null;$password=$null;$encoded=$null;$bytes=$null;$raw=$null;$Error.Clear()
 $report=@{Status=$status;FailureCode=$failure;Phase=$phase;InputConsumer=$inputConsumer;NativeProcessStarted=$processStarted;Approved=$approved;Target='shale.database.windows.net/Shale';CurrentDeployedServerSHA256=$nativePlan.ServerSHA256;Contract='UNTIL_REVOKED_V1';ConfiguredIdentityCount=18;AuthorizationSource='Fresh exact operator read-only gate';FreshGateEntered=$approved;SafeVerifierResults=$safeLines;SqlCode=$sqlCode;NoAppChanges=$true;NoSqlDataSchemaPermissionChanges=$true;NoCaseOrUserRecordReads=$true;NoDeploymentOrActivation=$true;StandaloneJvmTimeZone='UTC';ResidentApplicationReadiness='NOT_ENABLED_OR_CERTIFIED';ApplicationConfigurationUnchanged=if($null -ne $before -and $null -ne $after){$before -ceq $after}else{$null};CompletedUtc=[datetime]::UtcNow.ToString('o')}
 [IO.File]::WriteAllText((Join-Path $PSScriptRoot 'report.json'),($report|ConvertTo-Json -Depth 4))
 Write-Host ('Production read-only installation check: '+$status+'; safe code: '+$failure+'; report: '+(Join-Path $PSScriptRoot 'report.json'))
 Write-Host 'Serving stays OFF. No automatic repair, retry, restart or activation.'
}

