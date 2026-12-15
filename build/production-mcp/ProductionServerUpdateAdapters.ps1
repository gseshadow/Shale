# Fixed production transport. Import performs no I/O.
function Invoke-PrivateConfigurationApi([string]$Method, [string]$Uri, $Body = $null, [string]$ETag = '', [switch]$ReadETag) {
    $request = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::new($Method), $Uri)
    try {
        if ($ETag) { $request.Headers.IfMatch.ParseAdd($ETag) }
        if ($null -ne $Body) {
            $request.Content = [Net.Http.StringContent]::new(
                ($Body | ConvertTo-Json -Depth 20 -Compress), [Text.Encoding]::UTF8, 'application/json')
        }
        $response = $script:client.Send($request)
        try {
            if (-not $response.IsSuccessStatusCode) { throw 'PRIVATE_AZURE_REQUEST_FAILED' }
            $raw = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            if ($raw) {
                $parsed = ConvertFrom-Json -InputObject $raw -AsHashtable -DateKind String
                if ($ReadETag -and $response.Headers.ETag -and -not $response.Headers.ETag.IsWeak) {
                    $parsed['etag'] = $response.Headers.ETag.ToString()
                }
                return $parsed
            }
        } finally { $response.Dispose() }
    } finally { $request.Dispose() }
}

function ConvertTo-UpdateCanonical($Value) {
    if ($Value -is [Collections.IDictionary]) {
        $sorted = [Collections.Specialized.OrderedDictionary]::new([StringComparer]::Ordinal)
        $keys = [string[]]@($Value.Keys)
        [Array]::Sort($keys, [StringComparer]::Ordinal)
        foreach ($key in $keys) { $sorted.Add($key, (ConvertTo-UpdateCanonical $Value[$key])) }
        return $sorted
    }
    if ($Value -is [array]) {
        $items = @(foreach ($item in $Value) { ,(ConvertTo-UpdateCanonical $item) })
        return ,$items
    }
    return $Value
}

function Read-UpdateConfig {
    $api = Invoke-PrivateConfigurationApi 'GET' ($script:arm + '?api-version=2024-11-01')
    $web = Invoke-PrivateConfigurationApi 'GET' ($script:arm + '/config/web?api-version=2024-11-01') -ReadETag
    $props = $web['properties']
    if ($api['id'] -ine $script:appId -or $api['properties']['state'] -cne 'Running' -or
        $api['properties']['httpsOnly'] -ne $true -or $api['properties']['clientAffinityEnabled'] -ne $false -or
        $props['numberOfWorkers'] -ne 1 -or $props['linuxFxVersion'] -cne 'JAVA|21-java21') {
        throw 'REVIEWED_SINGLE_WORKER_PRODUCTION_HOST_REQUIRED'
    }
    $settings = Get-PilotSettings
    $keys = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($key in $settings.Keys) {
        if (-not $keys.Add($key)) { throw 'CASE_COLLIDING_APP_SETTINGS' }
    }
    if ($settings['SPRING_PROFILES_ACTIVE'] -cne 'azure' -or
        $settings['SHALE_AI_DATA_DATABASE'] -cne 'Shale' -or $settings['SHALE_AI_OAUTH_IDENTITY'] -cne 'PRODUCTION' -or
        $settings['SHALE_AI_OAUTH_PUBLICORIGIN'] -cne $script:origin -or
        $settings['SHALE_AI_OAUTH_BROWSERORIGIN'] -cne 'https://app.myshale.com' -or
        $settings['SHALE_AI_DATA_CONTRACTVERSION'] -cne 'V2' -or
        $settings['SHALE_AI_CIMD_CONTRACTVERSION'] -cne 'UNTIL_REVOKED_V1' -or
        $settings['SHALE_AI_ACCEPTANCE_SLOWVERIFICATION'] -cne 'false') { throw 'PRODUCTION_CONFIGURATION_NOT_REVIEWED' }
    $connections = Invoke-PrivateConfigurationApi 'POST' ($script:arm + '/config/connectionstrings/list?api-version=2024-11-01')
    if ($connections['properties'] -isnot [Collections.IDictionary]) { throw 'PRODUCTION_CONNECTION_CONFIGURATION_REQUIRED' }
    $startup = [string]$props['appCommandLine']
    $null = $props.Remove('appCommandLine')
    $platform = (ConvertTo-UpdateCanonical @{
        Web=$props; Connections=$connections['properties']; Identity=$api['identity']
        Host=$api['properties']['defaultHostName']; Plan=$api['properties']['serverFarmId']
    }) | ConvertTo-Json -Depth 75 -Compress
    return @{
        Startup=$startup; Settings=$settings; ETag=[string]$web['etag']
        Platform=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($platform)))
    }
}

function Get-UpdateOperator { return $script:updateOperator }

function Assert-UpdateOperator([string]$Token, $Account) {
    $payload = $Token.Split('.')[1].Replace('-', '+').Replace('_', '/')
    $payload = $payload.PadRight([int]([Math]::Ceiling($payload.Length / 4) * 4), '=')
    $claims = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($payload)) | ConvertFrom-Json -AsHashtable
    if ($Account['id'] -ine $script:appId.Split('/')[2] -or $Account['user']['type'] -cne 'user' -or
        $claims['tid'] -ine $Account['tenantId'] -or $claims['tid'] -notmatch '^[0-9a-f-]{36}$' -or
        $claims['oid'] -notmatch '^[0-9a-f-]{36}$') { throw 'APPROVED_AZURE_USER_SESSION_REQUIRED' }
    $permissions = Invoke-PrivateConfigurationApi 'GET' (
        $script:arm + '/providers/Microsoft.Authorization/permissions?api-version=2022-04-01')
    foreach ($action in @('Microsoft.Web/sites/read','Microsoft.Web/sites/config/read',
            'Microsoft.Web/sites/config/list/action','Microsoft.Web/sites/instances/read',
            'Microsoft.Web/sites/publish/action','Microsoft.Web/sites/config/write')) {
        $allowed = @($permissions['value'] | Where-Object {
            $rule = $_
            @($rule['actions'] | Where-Object { $action -like $_ }).Count -gt 0 -and
                @($rule['notActions'] | Where-Object { $action -like $_ }).Count -eq 0
        })
        if ($allowed.Count -eq 0) { throw 'AZURE_OPERATOR_PERMISSIONS_NOT_CONFIRMED' }
    }
    $script:updateOperator = "$($claims['tid'])/$($claims['oid'])"
}

function Invoke-UpdateSqlControls($Snapshot, [bool]$WriteOff) {
    if ($null -eq $script:ownerPassword) {
        $script:ownerPassword = Read-Host 'Existing production Shale SQL owner password (memory only)' -AsSecureString
    }
    $credential = New-RememberedOwnerCredential $script:ownerPassword
    $connection = [System.Data.SqlClient.SqlConnection]::new(
        'Server=tcp:shale.database.windows.net,1433;Database=Shale;Encrypt=True;TrustServerCertificate=False;Pooling=False;ConnectRetryCount=0',
        $credential)
    try {
        $connection.Open()
        $command = $connection.CreateCommand()
        try {
            $command.CommandTimeout = 180
            $command.CommandText = @'
SET ANSI_NULLS ON; SET ANSI_PADDING ON; SET ANSI_WARNINGS ON; SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON; SET QUOTED_IDENTIFIER ON; SET NUMERIC_ROUNDABORT OFF;
'@ + [Environment]::NewLine + [IO.File]::ReadAllText((Join-Path $PSScriptRoot 'tenant-settings/controls.sql'))
            $parameters = @{
                FromEnabled=@('Bit',0,[DBNull]::Value); ToEnabled=@('Bit',0,[DBNull]::Value)
                ExpectedVersion=@('VarBinary',8,[DBNull]::Value); ExpectedPolicyDigest=@('VarBinary',32,[DBNull]::Value)
                Correlation=@('UniqueIdentifier',0,[guid]::NewGuid())
            }
            if ($Snapshot) {
                $parameters.FromEnabled[2] = [bool]$Snapshot.Enabled
                $parameters.ExpectedVersion[2] = [Convert]::FromHexString($Snapshot.ProductVersion)
                $parameters.ExpectedPolicyDigest[2] = [Convert]::FromHexString($Snapshot.PolicyDigest)
            }
            if ($WriteOff) {
                if (-not $Snapshot -or $Snapshot.Enabled -ne $true) { throw 'SQL_OFF_REQUIRES_OBSERVED_ON_STATE' }
                $parameters.ToEnabled[2] = $false
            }
            foreach ($key in $parameters.Keys) {
                $arg = $parameters[$key]
                $parameter = $command.Parameters.Add('@' + $key, [System.Data.SqlDbType]$arg[0], $arg[1])
                $parameter.Value = $arg[2]
            }
            $reader = $command.ExecuteReader()
            try {
                if (-not $reader.Read()) { throw 'SQL_CONTROL_SNAPSHOT_REQUIRED' }
                $row = @{
                    Enabled=$reader.GetBoolean(0); ProductVersion=[Convert]::ToHexString($reader.GetValue(1))
                    PolicyDigest=[Convert]::ToHexString($reader.GetValue(2))
                }
                if ($row.ProductVersion.Length -ne 16 -or $row.PolicyDigest.Length -ne 64 -or
                    $reader.Read() -or $reader.NextResult() -or ($WriteOff -and $row.Enabled)) {
                    throw 'SQL_CONTROL_SNAPSHOT_REQUIRED'
                }
                return $row
            } finally { $reader.Dispose() }
        } finally { $command.Dispose() }
    } finally { $connection.Dispose() }
}

function Read-UpdateSql($Snapshot = $null) { Invoke-UpdateSqlControls $Snapshot $false }
function Write-UpdateSqlOff($Snapshot) { Invoke-UpdateSqlControls $Snapshot $true }

function Assert-UpdateRemoteName([string]$Name) {
    if ($Name -cnotmatch '\A(?:shale-[A-Za-z0-9][A-Za-z0-9._-]{0,140}\.jar|shale-transfer-[a-f0-9]{32}\.upload)\z') {
        throw 'INVALID_REMOTE_ARTIFACT_NAME'
    }
}

function Invoke-UpdateScmPython([string]$Code) {
    $encoded = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($Code))
    return (Invoke-PilotScm ('python3 -c "exec(__import__(''base64'').b64decode(''' + $encoded + '''))"')).Trim()
}

function Get-UpdateRemoteHash([string]$Name) {
    Assert-UpdateRemoteName $Name
    $code = @'
import hashlib, os, stat
try:
    fd = os.open('/home/site/wwwroot/__FILE__', os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
except FileNotFoundError:
    print('ABSENT')
else:
    with os.fdopen(fd, 'rb') as f:
        before = os.fstat(f.fileno())
        if not stat.S_ISREG(before.st_mode):
            raise SystemExit(1)
        digest = hashlib.sha256()
        for chunk in iter(lambda: f.read(1048576), b''):
            digest.update(chunk)
        after = os.fstat(f.fileno())
        if (before.st_size, before.st_mtime_ns) != (after.st_size, after.st_mtime_ns):
            raise SystemExit(1)
        print(digest.hexdigest().upper())
'@
    $hash = Invoke-UpdateScmPython ($code.Replace('__FILE__', $Name))
    if ($hash -ceq 'ABSENT') { return }
    if ($hash -cnotmatch '\A[A-F0-9]{64}\z') { throw 'AZURE_ARTIFACT_READBACK_REQUIRED' }
    return $hash
}

function Send-UpdateTransfer([string]$Path, [string]$Transfer, [string]$Expected) {
    if ($Transfer -cnotmatch '\Ashale-transfer-[a-f0-9]{32}\.upload\z') { throw 'INVALID_TRANSFER_NAME' }
    $file = [IO.File]::Open($Path, 'Open', 'Read', 'Read')
    try {
        Assert-UpdateHash ([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($file))) $Expected
        $file.Position = 0
        if (Get-UpdateRemoteHash $Transfer) { throw 'TRANSFER_MUST_BE_NEW' }
        $request = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::Put,
            "$script:scm/api/vfs/site/wwwroot/$Transfer")
        try {
            $request.Headers.IfNoneMatch.ParseAdd('*')
            $request.Content = [Net.Http.StreamContent]::new($file)
            $response = $script:client.Send($request)
            try { if (-not $response.IsSuccessStatusCode) { throw 'CANDIDATE_TRANSFER_UNCONFIRMED' } }
            finally { $response.Dispose() }
        } finally { $request.Dispose() }
    } finally { $file.Dispose() }
}

function Move-UpdateTransfer([string]$Transfer, [string]$Name, [string]$Expected) {
    if ($Transfer -cnotmatch '\Ashale-transfer-[a-f0-9]{32}\.upload\z' -or
        $Name -cnotmatch '\Ashale-mcp-recovery-[a-f0-9]{64}\.jar\z') { throw 'INVALID_TRANSFER_TARGET' }
    Assert-UpdateHash (Get-UpdateRemoteHash $Transfer) $Expected
    # RENAME_NOREPLACE. Unsupported filesystems have no overwrite-capable fallback.
    $code = @'
import ctypes
rename = ctypes.CDLL(None, use_errno=True).renameat2
rename.argtypes = (ctypes.c_int, ctypes.c_char_p, ctypes.c_int, ctypes.c_char_p, ctypes.c_uint)
if rename(-100, b'/home/site/wwwroot/__FROM__', -100, b'/home/site/wwwroot/__TO__', 1) != 0:
    raise SystemExit(1)
print('PUBLISHED')
'@
    if ((Invoke-UpdateScmPython ($code.Replace('__FROM__', $Transfer).Replace('__TO__', $Name))) -cne 'PUBLISHED') {
        throw 'CANDIDATE_PUBLISH_UNCONFIRMED'
    }
}

function Set-UpdatePointer($Capture, [string]$Before, [string]$After, [string]$SettingsHash) {
    $current = Read-UpdateConfig
    Assert-UpdateConfig $current $Capture $Before $SettingsHash
    $uri = $script:arm + '/config/web?api-version=2024-11-01'
    try { $null = Invoke-PrivateConfigurationApi 'PATCH' $uri @{properties=@{appCommandLine=$After}} $current.ETag }
    catch {
        Assert-UpdateConfig (Read-UpdateConfig) $Capture $After $SettingsHash
        return
    }
    Assert-UpdateConfig (Read-UpdateConfig) $Capture $After $SettingsHash
}

function Set-UpdateAppOff($Capture, [string]$Startup, $Off) {
    Assert-UpdateConfig (Read-UpdateConfig) $Capture $Startup $Capture.SettingsHash
    try { Write-PilotSettings $Off }
    catch {
        Assert-UpdateConfig (Read-UpdateConfig) $Capture $Startup $Capture.OffSettingsHash
        return
    }
    Assert-UpdateConfig (Read-UpdateConfig) $Capture $Startup $Capture.OffSettingsHash
}

function Get-UpdateInstance {
    $instances = Invoke-PrivateConfigurationApi 'GET' ($script:arm + '/instances?api-version=2024-11-01')
    if (@($instances['value']).Count -ne 1 -or $instances['nextLink']) { throw 'EXACTLY_ONE_SERVING_INSTANCE_REQUIRED' }
    $id = [string]$instances['value'][0]['name']
    if ($id -cnotmatch '\A[A-Za-z0-9_-]{3,128}\z') { throw 'SERVING_INSTANCE_ID_REQUIRED' }
    return $id
}

function Read-UpdateWorker([string]$Name, [string]$Expected) {
    Assert-UpdateRemoteName $Name
    $instance = Get-UpdateInstance
    $nonce = [guid]::NewGuid().ToString('N')
    $line = [IO.File]::ReadAllText((Join-Path $PSScriptRoot 'Read-ServerUpdateWorker.sh'))
    $line = $line.Replace('__FILE__', $Name).Replace('__NONCE__', $nonce)
    # Kudu's command API sees a different process namespace.
    $encoded = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes(($line -replace '\r\n', [char]10)))
    Write-Host "In a second terminal connect to the serving container: az webapp ssh --resource-group Shale --name shale-api --instance $instance"
    Write-Host "Run in that container: printf '%s' '$encoded' | base64 -d | bash"
    $evidence = Read-Host 'Paste the complete SHALE_WORKER result line'
    $match = [regex]::Match($evidence, '\ASHALE_WORKER ([a-f0-9]{32}) ([A-Za-z0-9_-]{3,128}) ([0-9]+:[0-9]+) ([a-f0-9]{64})\z')
    if (-not $match.Success -or $match.Groups[1].Value -cne $nonce -or
        $match.Groups[2].Value -ine $instance -or (Get-UpdateInstance) -ine $instance) {
        throw 'FRESH_SERVING_WORKER_EVIDENCE_REQUIRED'
    }
    Assert-UpdateHash $match.Groups[4].Value.ToUpperInvariant() $Expected
    return @{Instance=$instance; Process=$match.Groups[3].Value; Hash=$Expected}
}

function Confirm-UpdateReadiness([bool]$Enabled, $Offsets) {
    $script:activationOffsets = $Offsets
    $script:offOffsets = $Offsets
    Wait-PilotBoot $Enabled -AllowWarmup
}

function Assert-UpdateDiscovery {
    $resource = Invoke-PilotHttp '/.well-known/oauth-protected-resource/mcp'
    $issuer = Invoke-PilotHttp '/.well-known/oauth-authorization-server/oauth/mcp'
    $challenge = Invoke-PilotHttp '/mcp' 'POST' @{}
    if ($resource.Status -ne 200 -or $resource.Cookie -or $resource.Json.resource -cne "$script:origin/mcp" -or
        @($resource.Json.authorization_servers).Count -ne 1 -or
        $resource.Json.authorization_servers[0] -cne "$script:origin/oauth/mcp" -or
        $issuer.Status -ne 200 -or $issuer.Cookie -or $issuer.Json.issuer -cne "$script:origin/oauth/mcp" -or
        $challenge.Status -ne 401 -or $challenge.Cookie) { throw 'MCP_DISCOVERY_OR_READINESS_UNCONFIRMED' }
}

function Assert-UpdateOffHttp {
    Assert-PilotOffHttp
    if ((Invoke-PilotHttp '/mcp' 'POST' @{}).Status -ne 404 -or
        (Invoke-PilotHttp '/oauth/mcp/token' 'POST' @{}).Status -ne 404) { throw 'MCP_OFF_ROUTES_UNCONFIRMED' }
}

function Wait-UpdateOffHttp {
    $watch = [Diagnostics.Stopwatch]::StartNew()
    do {
        try { Assert-UpdateOffHttp; return }
        catch { Start-Sleep -Seconds 10 }
    } while ($watch.Elapsed.TotalSeconds -lt 900)
    throw 'MCP_OFF_ROUTES_UNCONFIRMED'
}
