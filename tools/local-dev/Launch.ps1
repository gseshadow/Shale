function Build-Local {
    Push-Location $Source
    try{
        & mvn -o -q -pl shale-desktop,shale-server -am -DskipTests compile org.apache.maven.plugins:maven-dependency-plugin:3.7.0:build-classpath '-Dmdep.outputFile=target/dev.cp'
        if($LASTEXITCODE){throw 'Offline compile failed. Check the Maven cache and JDK 21.'}
    }finally{Pop-Location}
}
function Get-Instance($kind){
    if(!(Test-Path "$state\$kind.json")){return}
    $meta=Get-Content "$state\$kind.json" -Raw | ConvertFrom-Json
    $p=Get-Process -Id $meta.pid -ErrorAction SilentlyContinue
    if($p -and $p.ProcessName -eq 'java' -and $p.StartTime.ToUniversalTime().Ticks.ToString() -eq $meta.started){
        $cmd=(Get-CimInstance Win32_Process -Filter "ProcessId=$($p.Id)").CommandLine
        if(!$cmd.Contains("@$state\$kind.args") -or !$cmd.Contains("LocalBoot $kind")){throw 'Unrecognized Java process'}
        return $p
    }
}
function Start-Local($kind) {
    if($kind -ne 'Probe' -and (Get-Instance $kind)){throw "$kind already running. Stop first."}
    if($kind -eq 'Api' -and (Get-NetTCPConnection -State Listen | Where-Object LocalPort -eq 8080)){throw 'Port 8080 in use'}
    $module=if($kind -eq 'Desktop'){'shale-desktop'}else{'shale-server'}
    $target="$Source\$module\target"
    $classes="$state\$kind-classes"
    $null=New-Item -ItemType Directory -Force $classes
    $cp="$classes;$target\classes;"+(Get-Content "$target\dev.cp" -Raw).Trim()
    $sources=@("$PSScriptRoot\LocalBoot.java","$PSScriptRoot\DevWorkers.java")
    if($kind -eq 'Probe'){$sources+="$PSScriptRoot\DevSmoke.java"}
    if($kind -eq 'Desktop'){
        $router=Get-Content "$Source\shale-desktop\src\main\java\com\shale\desktop\navigation\SceneRouter.java" -Raw
        $anchor='var serverSession=new DesktopServerSession();'
        if(!$router.Contains($anchor)){throw 'Review changed desktop composition'}
        $router.Replace($anchor,$anchor+' localdev.LocalHints.start(dispatcher,serverSession);').Replace('dispatcher, dbProvider, negotiateEndpointUrl,','dispatcher, dbProvider, null,') | Set-Content "$classes\SceneRouter.java"
        $sources+=@("$PSScriptRoot\DevDesktop.java","$PSScriptRoot\LocalHints.java","$classes\SceneRouter.java","$PSScriptRoot\..\..\build\local-recovery\substitutes\DesktopUiUpdateLauncher.java")
    }
    # Build only the local Hikari pool adapter into the private, leading classpath directory.
    # The normal source pins Azure TLS properties after parsing the supplied URL.
    $original=Get-Content "$Source\shale-data\src\main\java\com\shale\data\config\DataSources.java" -Raw
    $pin='c.addDataSourceProperty("hostNameInCertificate", "*.database.windows.net");'
    if(([regex]::Matches($original,[regex]::Escape($pin))).Count -ne 1){throw 'Review changed Hikari TLS configuration'}
    $replacement='if (!url.equals("'+$jdbc+'")) throw new IllegalStateException("Nonlocal database"); c.addDataSourceProperty("trustServerCertificate","true");'
    $original.Replace($pin,$replacement) | Set-Content "$state\$kind-classes\DataSources.java"
    $sources+="$classes\DataSources.java"
    if($kind -eq 'Api'){
        # SQL Server rejects bare OUTPUT against tables with enabled triggers (error 334).
        # Return exactly the same affected IDs after the statement and trigger have run.
        $service=Get-Content "$Source\shale-server\src\main\java\com\shale\server\runtime\SessionManagementService.java" -Raw
        $publish='invalidations.sessionInvalidated(actor.shaleClientId(),session);'
        if(!$service.Contains($publish)){throw 'Review changed server invalidation path'}
        $service=$service.Replace($publish,'try{java.nio.file.Files.writeString(java.nio.file.Path.of("hint-"+session),Integer.toString(actor.shaleClientId()));}catch(java.io.IOException ignored){}')
        if($service.Contains('OUTPUT INSERTED.SessionId WHERE')){
            $anchor='Integer targetUser=null;'
            if(!$service.Contains($anchor)){throw 'Review changed session management query'}
            $service=$service.Replace($anchor,'sql="DECLARE @changed table (sid uniqueidentifier); "+sql.replace("OUTPUT INSERTED.SessionId WHERE","OUTPUT INSERTED.SessionId INTO @changed WHERE")+"; SELECT sid FROM @changed;"; '+$anchor)
        }
        $service | Set-Content "$classes\SessionManagementService.java"
        $sources+="$classes\SessionManagementService.java"
    }
    $argsFile="$state\$kind.args"
    if($cp -match '["\r\n]'){throw 'Invalid classpath'}
    '-classpath "'+$cp.Replace('\','/')+'"' | Set-Content $argsFile -Encoding utf8
    & javac "@$argsFile" -d $classes @sources
    if($LASTEXITCODE){throw 'Local guard compile failed'}
    $info=[Diagnostics.ProcessStartInfo]::new((Get-Command java.exe).Source)
    $info.WorkingDirectory=$state
    $info.UseShellExecute=$false
    $info.CreateNoWindow=$true
    $info.Environment.Clear()
    foreach($key in 'Path','SystemRoot','TEMP','TMP','USERPROFILE','USERNAME','COMPUTERNAME','SystemDrive','WINDIR','ComSpec','JAVA_HOME'){
        $v=[Environment]::GetEnvironmentVariable($key)
        if($v){$info.Environment[$key]=$v}
    }
    foreach($key in 'LOCALAPPDATA','APPDATA','ProgramData'){
        $info.Environment[$key]="$state\$key"
        if($kind -eq 'Desktop' -and $key -ne 'ProgramData'){$info.Environment[$key]="$state\profiles\$Firm-$Account\$key"}
        $null=New-Item -ItemType Directory -Force "$state\$key"
    }
    foreach($role in 'APP','RT'){
        $id=if($role -eq 'APP'){'app'}else{'runtime'}
        $info.Environment["SHALE_$( $role )_DB_URL"]=$jdbc
        $info.Environment["SHALE_$( $role )_DB_USER"]="ShaleDev_$id"
        $info.Environment["SHALE_$( $role )_DB_PASSWORD"]=Get-LocalSecret $id
    }
    $info.Environment['APP_ENV']='dev'
    $info.Environment['SHALE_SERVER_API_BASE_URL']=$api
    foreach($key in 'NEGOTIATE_ENDPOINT_URL','LIVE_NEGOTIATE_ENDPOINT_URL','LIVE_PUBLISH_ENDPOINT_URL'){
        $info.Environment[$key]="$api/local-live-disabled"
    }
    if($kind -eq 'Api'){
        $info.Environment['SHALE_AUTH_TOKEN_SECRET']=Get-LocalSecret signing
        $info.Environment['SHALE_AUTH_TOKEN_TTL_SECONDS']=if($Accelerated){'240'}else{'28800'}
        $info.Environment['SHALE_AUTH_SESSION_BINDING_CUTOVER_AT']='2025-01-01T00:00:00Z'
        $info.Environment['SERVER_ADDRESS']='127.0.0.1'
        $info.Environment['SERVER_PORT']='8080'
        $info.Environment['SPRING_PROFILES_ACTIVE']='prod'
    }elseif($kind -eq 'Desktop'){
        if($ExerciseLogin){$info.Environment['DEV_EXERCISE']='1'}
        $info.Environment['DEV_EMAIL']="$Account@$Firm.example.test"
        $info.Environment['DEV_PASSWORD']=Get-LocalSecret $Firm
    }else{
        if($Action -eq 'Acceptance'){
            $info.Environment['DEV_SMOKE']=[string](Get-LocalValue "SELECT CONCAT(f.TenantId,',',f.AdminId,',',f.CaseId) FROM dbo.ShaleDevFixtures f JOIN dbo.Cases c ON c.Id=f.CaseId AND c.ShaleClientId=f.TenantId WHERE f.Code='cedar' AND c.CaseNumber='DEV-cedar-001'")
        }
        $db=Open-LocalDb
        try{$q=$db.CreateCommand();$q.CommandText="SELECT STRING_AGG(TenantId,',') FROM dbo.ShaleDevFixtures";$info.Environment['DEV_TENANTS']=[string]$q.ExecuteScalar()}finally{$db.Dispose()}
    }
    foreach($a in @("-DSHALE_UPDATE_ATTEMPT_DIR=$state\attempts","-DSHALE_UPDATE_EXECUTION_LOCK=$state\update.lock",'-Djava.util.concurrent.ForkJoinPool.common.threadFactory=DevWorkers','-Djava.net.preferIPv4Stack=true',"-Duser.home=$state",'-Djava.security.manager=allow',"-Djava.security.policy=$PSScriptRoot\loopback.policy","@$argsFile",'LocalBoot',$kind)){$info.ArgumentList.Add($a)}
    if($kind -eq 'Probe'){
        $info.RedirectStandardOutput=$true
        $info.RedirectStandardError=$true
    }
    $p=[Diagnostics.Process]::Start($info)
    if($kind -eq 'Probe'){
        $result=$p.StandardOutput.ReadToEnd()
        $err=$p.StandardError.ReadToEnd()
        $p.WaitForExit()
        if($p.ExitCode -or $result -notmatch 'JDBC and tenant isolation verified'){
            $safe=[regex]::Match($result+$err,'SQL error [0-9]+|RLS [A-Za-z]+|Unexpected authority|\w+Exception').Value
            throw "JDBC isolation failed $safe"
        }
        Write-Host 'JDBC and tenant isolation verified'
    }else{
        @{pid=$p.Id;started=$p.StartTime.ToUniversalTime().Ticks.ToString();source=$Source;accelerated=[bool]$Accelerated} | ConvertTo-Json | Set-Content "$state\$kind.json"
        Write-Host "DEVELOPMENT $kind process $($p.Id)"
    }
}
function Stop-Local {
    $desktop=Get-Instance Desktop
    if($desktop){
        $null=$desktop.CloseMainWindow()
        if(!$desktop.WaitForExit(15000)){throw 'Close the development desktop normally before stopping the API.'}
    }
    $server=Get-Instance Api
    if($server){
        $server.Kill()
        if(!$server.WaitForExit(10000)){throw 'Development API still running'}
    }
}
