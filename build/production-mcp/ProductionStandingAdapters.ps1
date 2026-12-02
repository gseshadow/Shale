# Production-only adapters. Import has no effects or credentials.
Set-StrictMode -Version Latest
function Invoke-PilotSql([string]$File,$Parameters=@{}){
 $b=[System.Data.SqlClient.SqlConnectionStringBuilder]::new();$b['Data Source']='tcp:shale.database.windows.net,1433';$b['Initial Catalog']='Shale';$b['Encrypt']=$true;$b['TrustServerCertificate']=$false;$b['Pooling']=$false;$b['ConnectRetryCount']=0;$b['Connect Timeout']=30;$b['Application Name']='Shale approved production MCP connection'
 $c=[System.Data.SqlClient.SqlConnection]::new($b.ConnectionString,$script:ownerSql);$cmd=$null;$reader=$null;$rows=[Collections.Generic.List[object]]::new()
 try{
  $c.Open();$cmd=$c.CreateCommand();$cmd.CommandTimeout=180;$cmd.CommandText=[IO.File]::ReadAllText((Join-Path $PSScriptRoot ('sql/'+$File+'.sql')))
  foreach($key in $Parameters.Keys){
   $value=$Parameters[$key];$type=switch($key){'Expected'{[System.Data.SqlDbType]::VarBinary}'Correlation'{[System.Data.SqlDbType]::UniqueIdentifier}'Enabled'{[System.Data.SqlDbType]::Bit}'AccessStart'{[System.Data.SqlDbType]::BigInt}'TenantIds'{[System.Data.SqlDbType]::NVarChar}default{[System.Data.SqlDbType]::Int}}
   $param=$cmd.Parameters.Add('@'+$key,$type);if($key -ceq 'Expected'){$param.Size=8};if($key -ceq 'TenantIds'){$param.Size=2000};if($null -eq $value){$param.Value=[DBNull]::Value}elseif($key -ceq 'Expected'){$param.Value=[byte[]]$value}else{$param.Value=$value}
  }
  $reader=$cmd.ExecuteReader();do{while($reader.Read()){$row=@{};for($i=0;$i -lt $reader.FieldCount;$i++){if($reader.IsDBNull($i)){$row[$reader.GetName($i)]=$null}else{$row[$reader.GetName($i)]=$reader.GetValue($i)}};$rows.Add($row);if($rows.Count -gt 10){throw 'POLICY_RESULT_BOUND'}}}while($reader.NextResult());return ,$rows.ToArray()
 }catch{
  $numbers=[Collections.Generic.List[int]]::new();$e=$_.Exception
  while($e){if($e -is [System.Data.SqlClient.SqlException]){foreach($entry in $e.Errors){if(-not $numbers.Contains([int]$entry.Number)){$numbers.Add([int]$entry.Number)}}};$e=$e.InnerException}
  if(Get-Variable sqlFailures -Scope Script -ErrorAction SilentlyContinue){$script:sqlFailures.Add(@{Operation=$File;Numbers=$numbers.ToArray()})}
  throw 'PRODUCTION_CONTROL_OR_POLICY_SQL_FAILED'
 }finally{if($reader){$reader.Dispose()};if($cmd){$cmd.Dispose()};$c.Dispose()}
}
function Get-PilotSettings {return (Invoke-PrivateConfigurationApi 'POST' ($script:arm+'/config/appsettings/list?api-version=2024-11-01'))['properties']}
function Write-PilotSettings($Settings){$null=Invoke-PrivateConfigurationApi 'PUT' ($script:arm+'/config/appsettings?api-version=2024-11-01') @{properties=$Settings}}
function Invoke-PilotScm([string]$Command){
 $r=Invoke-PrivateConfigurationApi 'POST' ($script:scm+'/api/command') @{command=$Command;dir='/home/site/wwwroot'}
 if($r['ExitCode'] -ne 0 -or ([string]$r['Output']).Length -gt 8192){throw 'SCM_PROJECTION_FAILED'}
 return [string]$r['Output']
}
function Get-PilotWorker($Offsets,[switch]$CaptureOnly){
 $encoded=[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes(($Offsets|ConvertTo-Json -Compress)))
 $capture=if($CaptureOnly){'True'}else{'False'}
 $code="import glob,json,os,base64,hashlib; capture="+$capture+"; old=json.loads(base64.b64decode('"+$encoded+"')); names=sorted(glob.glob('/home/LogFiles/Application/spring.*.log')+glob.glob('/home/LogFiles/*_docker.log')+glob.glob('/home/LogFiles/StartupLogs/*_success.log')+glob.glob('/home/LogFiles/StartupLogs/*_failure.log'),key=os.path.getmtime)[-8:]; fs=[open(p,'rb') for p in names]; heads={os.path.basename(f.name):f.read(4096) for f in fs}; meta={os.path.basename(f.name):{'Size':os.fstat(f.fileno()).st_size,'Prefix':hashlib.sha256(heads[os.path.basename(f.name)]).hexdigest()} for f in fs}; [f.seek(meta[os.path.basename(f.name)]['Size'] if capture else (old.get(os.path.basename(f.name),{}).get('Size',0) if old.get(os.path.basename(f.name),{}).get('Size',0)<=meta[os.path.basename(f.name)]['Size'] and old.get(os.path.basename(f.name),{}).get('Prefix')==hashlib.sha256(heads[os.path.basename(f.name)][:min(old.get(os.path.basename(f.name),{}).get('Size',0),4096)]).hexdigest() else 0)) for f in fs]; ts=[f.read(2097152).decode('utf-8','replace') for f in fs]; [f.close() for f in fs]; print(json.dumps({'Offsets':meta,'Started':sum('Started ShaleServerApplication' in t for t in ts),'Ready':sum('AI_CASE_SQL_READINESS ready' in t for t in ts),'Disabled':sum('AI_CASE_SQL_READINESS disabled' in t for t in ts),'Fatal':sum('Application run failed' in t for t in ts)}))"

 return (Invoke-PilotScm ('python3 -c "'+$code+'"'))|ConvertFrom-Json -AsHashtable
}
function Assert-PilotResource {
 $app=Invoke-PrivateConfigurationApi 'GET' ($script:arm+'?api-version=2024-11-01')
 if($app['id'] -ine $script:appId -or $app['properties']['state'] -cne 'Running' -or -not $app['properties']['httpsOnly'] -or $app['properties']['clientAffinityEnabled'] -cne $false){throw 'FIXED_RUNNING_COOKIE_FREE_API_REQUIRED'}
 $web=(Invoke-PrivateConfigurationApi 'GET' ($script:arm+'/config/web?api-version=2024-11-01'))['properties']
 if($web['numberOfWorkers'] -ne 1 -or $web['linuxFxVersion'] -cne 'JAVA|21-java21' -or ([string]$web['appCommandLine']).Contains('/home/site/wwwroot/shale-mcp-dormant-7d4375660b4b436297532775abd38ee9.jar') -ne $true){throw 'REVIEWED_SINGLE_WORKER_STARTUP_REQUIRED'}
 if($script:startup -and $script:startup -cne $web['appCommandLine']){throw 'STARTUP_POINTER_DRIFT'}
 if(Test-Path -LiteralPath (Join-Path $PSScriptRoot 'standing-plan.json')){
  $plan=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'standing-plan.json') -Raw|ConvertFrom-Json
  $fingerprint=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes([string]$web['appCommandLine'])))
  if($fingerprint -cne $plan.StartupFingerprint){throw 'REVIEWED_STARTUP_POINTER_DRIFT'}
 }
 $script:startup=[string]$web['appCommandLine']
 $code="import hashlib; print(hashlib.sha256(open('/home/site/wwwroot/shale-mcp-dormant-7d4375660b4b436297532775abd38ee9.jar','rb').read()).hexdigest().upper())"
 if((Invoke-PilotScm ('python3 -c "'+$code+'"')).Trim() -cne $script:jarHash){throw 'DEPLOYED_SERVER_HASH_DRIFT'}
}
function Invoke-PilotHttp([string]$Path,[string]$Method='GET',$Body=$null,[string]$Token=$null){
 $req=[Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::new($Method),($script:origin+$Path));$response=$null
 if($Path -ceq '/mcp'){$req.Headers.Accept.ParseAdd('application/json, text/event-stream')}else{$req.Headers.Accept.ParseAdd('application/json')}
 try{
  if($Token){$req.Headers.Authorization=[Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer',$Token)}
  if($null -ne $Body){$req.Content=[Net.Http.StringContent]::new(($Body|ConvertTo-Json -Compress -Depth 5),[Text.Encoding]::UTF8,'application/json')}
  $response=$script:publicClient.SendAsync($req).GetAwaiter().GetResult();$text=$response.Content.ReadAsStringAsync().GetAwaiter().GetResult();if($text.Length -gt 65536){throw 'HTTP_RESPONSE_BOUND'}
  $value=$null;if($response.Content.Headers.ContentType -and $response.Content.Headers.ContentType.MediaType -like '*json*' -and $text){$value=$text|ConvertFrom-Json}
  return @{Status=[int]$response.StatusCode;Json=$value;Cookie=$response.Headers.Contains('Set-Cookie')}
 }finally{if($response){$response.Dispose()};$req.Dispose();$text=$null}
}
function Assert-PilotOrdinaryHealth {foreach($path in @('/api/health','/api/health/db')){if((Invoke-PilotHttp $path).Status -ne 200){throw 'ORDINARY_API_HEALTH_FAILED'}}}
function Assert-PilotOffHttp {Assert-PilotOrdinaryHealth;foreach($path in @('/mcp','/.well-known/oauth-authorization-server/oauth/mcp','/.well-known/oauth-protected-resource/mcp')){if((Invoke-PilotHttp $path).Status -ne 404){throw 'API_OFF_ROUTES_NOT_CONFIRMED'}}}
function Assert-PilotAdmin($Admin){
 $r=Invoke-PilotHttp '/api/auth/me' 'GET' $null $Admin.Token
 if($r.Status -ne 200){throw 'LIVE_ADMIN_WEB_SESSION_REQUIRED'};$actor=Get-ProductionStandingActor $r.Json
 if($actor.User -ne $Admin.User -or $actor.Tenant -ne $Admin.Tenant){throw 'ADMIN_IDENTITY_CHANGED'}
}
function Read-PilotAdmins {
 do{
  $email=Read-Host 'Production tenant ADMIN email (blank after the first to continue)'
  if([string]::IsNullOrWhiteSpace($email)){if($script:admins.Count -eq 0){throw 'ONE_AUTHENTICATED_ADMIN_REQUIRED'};break}
  $secret=Read-Host 'Existing normal Shale login password; memory only' -AsSecureString;$cred=[pscredential]::new($email,$secret);$password=$null
  try{$password=$cred.GetNetworkCredential().Password;$r=Invoke-PilotHttp '/api/auth/login' 'POST' @{email=$email;password=$password}}
  finally{$password=$null;$secret.Dispose();$cred=$null}
  if($r.Status -ne 200 -or -not $r.Json.authenticated -or [string]::IsNullOrWhiteSpace($r.Json.accessToken)){throw 'NORMAL_ADMIN_LOGIN_FAILED'}
  $admin=@{Token=$r.Json.accessToken;User=$r.Json.user.userId;Tenant=$r.Json.user.shaleClientId;Before=$null;After=$null;Attempted=$false};$script:admins.Add($admin);Assert-PilotAdmin $admin
  if(@($script:admins|Where-Object {$_.Tenant -eq $admin.Tenant}).Count -ne 1){throw 'DUPLICATE_TENANT_ADMIN'}
  $rows=Invoke-PilotSql 'tenant-inspect' @{Tenant=$admin.Tenant;Actor=$admin.User}
  if($rows.Count -ne 1 -or $rows[0]['Enabled']){throw 'TENANT_ALREADY_ENABLED_NO_REPLAY'};$admin.Before=$rows[0]['RowVer'];Write-Host 'Authenticated tenant admin verified; policy is currently OFF.'
 }while($script:admins.Count -lt 5)
}
function Enable-PilotTenants {
 foreach($admin in $script:admins){Assert-PilotAdmin $admin;$admin.Attempted=$true;Save-StandingRecovery 'TENANT_ENABLE_ATTEMPT_RECORDED';$rows=Invoke-PilotSql 'tenant-set' @{Tenant=$admin.Tenant;Actor=$admin.User;Enabled=$true;Expected=$admin.Before;Correlation=[guid]::NewGuid()};if($rows.Count -ne 1 -or -not $rows[0]['Enabled']){throw 'TENANT_ENABLE_READBACK_FAILED'};$admin.After=$rows[0]['RowVer'];Save-StandingRecovery 'TENANT_ENABLE_READBACK_RECORDED'}
}
function Disable-PilotTenants {
 $failed=$false
 foreach($admin in $script:admins){
  if(-not $admin.Attempted){continue}
  try{
   Assert-PilotAdmin $admin;$rows=Invoke-PilotSql 'tenant-inspect' @{Tenant=$admin.Tenant;Actor=$admin.User}
   if($rows.Count -ne 1){throw 'TENANT_READBACK_FAILED'}
   if($rows[0]['Enabled']){
    if($null -eq $admin.After -or [Convert]::ToBase64String([byte[]]$rows[0]['RowVer']) -cne [Convert]::ToBase64String([byte[]]$admin.After)){throw 'TENANT_CONCURRENT_CHANGE_NO_OVERWRITE'}
    $rows=Invoke-PilotSql 'tenant-set' @{Tenant=$admin.Tenant;Actor=$admin.User;Enabled=$false;Expected=$admin.After;Correlation=[guid]::NewGuid()};if($rows.Count -ne 1 -or $rows[0]['Enabled']){throw 'TENANT_OFF_READBACK_FAILED'}
   }
  }catch{$failed=$true}
 }
 if($failed){throw 'TENANT_OFF_RECONCILIATION_REQUIRED'}
}
function Set-PilotSqlControls([bool]$Enabled){
 if($Enabled){$script:sqlAttempted=$true;Save-StandingRecovery 'SQL_ENABLE_ATTEMPT_RECORDED';$expected=$script:productBefore}else{
  if(-not $script:sqlAttempted){return}
  if($null -eq $script:productAfter){$null=Invoke-PilotSql 'verify-controls-off';return};$expected=$script:productAfter
 }
 $rows=Invoke-PilotSql 'controls' @{Enabled=$Enabled;Expected=$expected;Correlation=[guid]::NewGuid()}
 if($rows.Count -ne 1 -or $null -eq $rows[0]['RowVer']){throw 'PRODUCT_CONTROL_READBACK_FAILED'}
 if($Enabled){$script:productAfter=$rows[0]['RowVer'];Save-StandingRecovery 'SQL_ENABLE_READBACK_RECORDED'}
}
function Set-PilotAppControls {
 Update-ProductionPilotAzureToken;Assert-PilotResource
 if((Get-SettingsFingerprint (Get-PilotSettings)) -cne $script:baselineHash){throw 'SETTINGS_DRIFT_BEFORE_ACTIVATION'}
 $script:activationOffsets=(Get-PilotWorker @{} -CaptureOnly)['Offsets'];$script:appAttempted=$true
 Write-PilotSettings $script:wanted
 if((Get-SettingsFingerprint (Get-PilotSettings)) -cne $script:wantedHash){throw 'APP_CONTROL_READBACK_FAILED'}
}
function Restore-PilotAppControls {
 if(-not $script:appAttempted){return};Update-ProductionPilotAzureToken;Assert-PilotResource
 $current=Get-SettingsFingerprint (Get-PilotSettings)
 if($current -ceq $script:baselineHash){return}
 if($current -cne $script:wantedHash){throw 'SETTINGS_CONCURRENT_DRIFT_NO_OVERWRITE'}
 $script:offOffsets=(Get-PilotWorker @{} -CaptureOnly)['Offsets'];$script:offRestartExpected=$true;Write-PilotSettings $script:baseline
 if((Get-SettingsFingerprint (Get-PilotSettings)) -cne $script:baselineHash){throw 'APP_OFF_READBACK_FAILED'}
}
function Wait-PilotBoot([bool]$Enabled,[switch]$FailOnFatal,[switch]$AllowWarmup){
 $watch=[Diagnostics.Stopwatch]::StartNew();$offsets=if($Enabled){$script:activationOffsets}else{$script:offOffsets}
 while($watch.Elapsed.TotalSeconds -lt 900){
  $projection=$null;$script:lastBootDiagnostic=@{Enabled=$Enabled;Code='FRESH_STARTUP_MARKER_NOT_OBSERVED';Started=0;Ready=0;Disabled=0;Fatal=0}
  try{
   $projection=Get-PilotWorker $offsets
   $script:lastBootDiagnostic.Started=$projection['Started'];$script:lastBootDiagnostic.Ready=$projection['Ready'];$script:lastBootDiagnostic.Disabled=$projection['Disabled'];$script:lastBootDiagnostic.Fatal=$projection['Fatal']
   if(-not $AllowWarmup -and ($Enabled -or $FailOnFatal) -and $projection['Fatal'] -gt 0){throw 'REVIEWED_SERVER_STARTUP_FAILED'}
   Assert-PilotOrdinaryHealth
   $marker=if($Enabled){'Ready'}else{'Disabled'}
   if($projection['Started'] -gt 0 -and $projection[$marker] -gt 0){
    if($Enabled){
     $r=Invoke-PilotHttp '/mcp' 'POST' @{}
     if($r.Status -ne 401 -or $r.Cookie){throw 'COOKIE_FREE_MCP_CHALLENGE_REQUIRED'}
     $r=Invoke-PilotHttp '/.well-known/oauth-authorization-server/oauth/mcp'
     if($r.Status -ne 200 -or $r.Json.issuer -cne 'https://api.myshale.com/oauth/mcp'){throw 'PRODUCTION_DISCOVERY_BINDING_REQUIRED'}
    }else{Assert-PilotOffHttp}
    $script:lastBootDiagnostic.Code='VERIFIED';return
   }
  }catch{$script:lastBootDiagnostic.Code=if($_.Exception.Message -cmatch '^[A-Z][A-Z0-9_]{5,100}$'){$_.Exception.Message}else{'STARTUP_OBSERVATION_UNAVAILABLE'};if($script:lastBootDiagnostic.Code -ceq 'REVIEWED_SERVER_STARTUP_FAILED'){throw 'REVIEWED_SERVER_STARTUP_FAILED'}}
  Write-Host ('Waiting for fresh production startup and '+$(if($Enabled){'readiness'}else{'OFF'})+' evidence; '+[int]$watch.Elapsed.TotalSeconds+' seconds');Start-Sleep -Seconds 10
 }
 throw 'RESIDENT_STARTUP_OR_OFF_TIMEOUT'
}

function Update-ProductionPilotAzureToken {
 $value=Invoke-HermesAzureRaw -Arguments @('account','get-access-token','--resource','https://management.azure.com/','--subscription','cd334e90-1e97-4b68-b4e3-80bf7b438546','--query','accessToken','--output','tsv')
 if([string]::IsNullOrWhiteSpace($value)){throw 'EXISTING_AZURE_SIGNIN_REQUIRED'}
 try{$script:client.DefaultRequestHeaders.Authorization=[Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer',$value.Trim())}finally{$value=$null}
}

