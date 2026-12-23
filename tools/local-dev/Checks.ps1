function Assert-Api {
    $p=Get-Instance Api
    if(!$p){throw 'No managed API process. Start the local API first.'}
    $socket=@(Get-NetTCPConnection -State Listen -LocalPort 8080 -ErrorAction SilentlyContinue)
    if($socket.Count -ne 1 -or $socket[0].LocalAddress -ne '127.0.0.1' -or $socket[0].OwningProcess -ne $p.Id){throw 'Local API listener mismatch'}
}
function Send-Local($method,$path,$body=$null,$token='',$expected=@(200)){
    if($path -notmatch '^/api/[a-zA-Z0-9/-]+$'){throw 'Only local API routes allowed'}
    $handler=[Net.Http.HttpClientHandler]::new()
    $handler.AllowAutoRedirect=$false
    $handler.UseProxy=$false
    $http=[Net.Http.HttpClient]::new($handler)
    $http.Timeout=[TimeSpan]::FromSeconds(20)
    $request=[Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::new($method),"$api$path")
    try{
        if($token){$request.Headers.Authorization=[Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer',$token)}
        if($null -ne $body){$request.Content=[Net.Http.StringContent]::new(($body | ConvertTo-Json -Compress),[Text.Encoding]::UTF8,'application/json')}
        $reply=$http.Send($request)
        $status=[int]$reply.StatusCode
        if($expected -notcontains $status){throw 'Unexpected status'}
        if($status -eq 200){
            $data=$reply.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            if($data){return ($data | ConvertFrom-Json)}
        }
    }catch{
        if(!(Get-Variable status -Scope Local -ErrorAction SilentlyContinue)){$status='transport'}
        throw "Local $method $path failed ($status)"
    }finally{$request.Dispose();$http.Dispose()}
}
function Wait-LocalApi {
    for($i=0;$i -lt 45;$i++){
        if(!(Get-Instance Api)){throw 'Managed API not running'}
        try{Assert-Api; if((Send-Local GET /api/health).status -eq 'ok'){break}}catch{}
        Start-Sleep -Seconds 1
    }
    Assert-Api
    if((Send-Local GET /api/health/db).status -ne 'ok'){throw 'DB health failed'}
    Write-Host 'DEVELOPMENT API and database ready on http://127.0.0.1:8080'
}
function Get-LocalValue($query){
    $db=Open-LocalDb
    try{$q=$db.CreateCommand();$q.CommandText=$query;return $q.ExecuteScalar()}finally{$db.Dispose()}
}
function Test-Authentication {
    Assert-Api
    $case=Get-LocalValue "SELECT CaseId FROM dbo.ShaleDevFixtures WHERE Code='cedar'"
    $other=Get-LocalValue "SELECT CaseId FROM dbo.ShaleDevFixtures WHERE Code='lumen'"
    $install=[guid]::NewGuid().ToString()
    $user=$null
    $adminLogin=$null
    try{
        $user=Send-Local POST /api/auth/desktop-session @{email='employee@cedar.example.test';password=(Get-LocalSecret cedar);remember=$true;installationId=$install}
        $remaining=([DateTimeOffset]$user.expiresAt-[DateTimeOffset]::UtcNow).TotalSeconds
        $limit=if((Get-Content "$state\Api.json" -Raw|ConvertFrom-Json).accelerated){240}else{28800}
        if($remaining -le ($limit-60) -or $remaining -gt $limit+2){throw 'Unexpected token lifetime'}
        Write-Host "Synthetic employee login succeeded ($limit second profile)"
        $null=Send-Local GET /api/admin/sessions $null $user.accessToken @(403)
        $old=$user.accessToken
        $sid=$user.sessionId
        $deadline=$user.rememberExpiresAt
        for($i=0;$i -lt 2;$i++){
            $next=[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)).TrimEnd('=').Replace('+','-').Replace('/','_')
            $user=Send-Local POST /api/auth/desktop-session/restore @{credential=$user.rememberCredential;replacementCredential=$next;installationId=$install}
            if($user.sessionId -ne $sid -or $user.rememberExpiresAt -ne $deadline){throw 'Session continuity check failed'}
            $null=Send-Local GET /api/sessions $null $old @(401)
            $old=$user.accessToken
        }
        Write-Host 'Two rotations, unchanged deadline and stale bearer rejection verified'
        $null=Send-Local GET /api/sessions $null $user.accessToken
        $items=@(Send-Local POST "/api/cases/$case/materials/search" @{offset=0} $user.accessToken)
        if(!$items.Count){throw 'Missing synthetic inventory'}
        $null=Send-Local POST "/api/cases/$other/materials/search" @{offset=0} $user.accessToken @(403,404)
        Write-Host 'Case and inventory loading and cross-tenant denial verified'
        $adminLogin=Send-Local POST /api/auth/desktop-session @{email='admin@cedar.example.test';password=(Get-LocalSecret cedar)}
        $null=Send-Local POST "/api/admin/sessions/$sid/revoke" $null $adminLogin.accessToken @(204)
        $hint=Join-Path $state "hint-$([guid]$sid)"
        $tenant=Get-LocalValue "SELECT TenantId FROM dbo.ShaleDevFixtures WHERE Code='cedar'"
        if(!(Test-Path -LiteralPath $hint) -or [IO.File]::ReadAllText($hint) -ne [string]$tenant){throw 'Missing local post-commit hint'}
        Remove-Item -LiteralPath $hint
        Write-Host 'Tenant-scoped post-commit notification verified'
        $null=Send-Local GET /api/sessions $null $user.accessToken @(401)
        $null=Send-Local POST /api/auth/desktop-session/restore @{credential=$user.rememberCredential;replacementCredential=[guid]::NewGuid().ToString('N')+'01234567890';installationId=$install} '' @(401)
        $null=Send-Local POST /api/auth/logout $null $adminLogin.accessToken @(200,204)
        $null=Send-Local GET /api/sessions $null $adminLogin.accessToken @(401)
        $adminLogin=$null
        Write-Host 'Administrator revocation, saved credential rejection and explicit logout verified'
    }finally{
        foreach($login in $user,$adminLogin){
            if($login){$null=Send-Local POST /api/auth/logout $null $login.accessToken @(200,204,401)}
        }
    }
}
