#Requires -Version 7.4
[CmdletBinding()]
param(
    [ValidateSet('Review','Inspect','Upgrade','RestoreV1', IgnoreCase = $false)]
    [string]$Stage = 'Review',
    [string]$CatalogSHA256,
    [string]$MutationSHA256
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'DisconnectCatalog.ps1')
. (Join-Path $PSScriptRoot 'UntilRevokedSchema.ps1')

$sqlRoot = Join-Path $PSScriptRoot '../../docs/sql/ai-integration'
$catalog = Join-Path $sqlRoot 'until-revoked-disconnect-catalog-check.sql'
$upgrade = Join-Path $sqlRoot 'until-revoked-disconnect-v2.sql'
$restore = Join-Path $sqlRoot 'until-revoked-disconnect-v2-restore-v1.sql'
if ($Stage -ceq 'Review') {
    Get-FileHash -LiteralPath $catalog,$upgrade,$restore | Select-Object Hash,Path
    return
}

function Invoke-DisconnectOwnerSql([string]$Batch, [switch]$ExpectCatalog) {
    $builder = [System.Data.SqlClient.SqlConnectionStringBuilder]::new()
    $builder['Data Source'] = 'tcp:shale.database.windows.net,1433'
    $builder['Initial Catalog'] = 'Shale'
    $builder['Encrypt'] = $true
    $builder['TrustServerCertificate'] = $false
    $builder['Pooling'] = $false
    $builder['ConnectRetryCount'] = 0
    $builder['Connect Timeout'] = 30
    $builder['Application Name'] = 'Shale disconnect catalog qualification'
    $connection = [System.Data.SqlClient.SqlConnection]::new($builder.ConnectionString, $credential)
    try {
        $connection.Open()
        $command = $connection.CreateCommand()
        try {
            $command.CommandTimeout = 120
            $command.CommandText = $Batch
            if (-not $ExpectCatalog) { [void]$command.ExecuteNonQuery(); return }
            $reader = $command.ExecuteReader()
            try {
                $version = $null
                do {
                    if ($reader.FieldCount -eq 1 -and $reader.GetName(0) -ceq 'DisconnectCatalogVersion') {
                        if ($null -ne $version -or -not $reader.Read() -or $reader.IsDBNull(0)) {
                            throw 'CATALOG_RESULT_REJECTED'
                        }
                        $version = $reader.GetString(0)
                        if ($reader.Read()) { throw 'CATALOG_RESULT_REJECTED' }
                    } elseif ($reader.Read()) { throw 'CATALOG_RESULT_REJECTED' }
                } while ($reader.NextResult())
                if ($version -cnotin @('V1','V2')) { throw 'CATALOG_RESULT_REJECTED' }
                return $version
            } finally { $reader.Dispose() }
        } finally { $command.Dispose() }
    } finally { $connection.Dispose() }
}

function Assert-DisconnectAppOff {
    try {
        $expected = @{
            '/api/health' = 200
            '/api/health/db' = 200
            '/mcp' = 404
            '/.well-known/oauth-authorization-server/oauth/mcp' = 404
            '/.well-known/oauth-protected-resource/mcp' = 404
        }
        foreach ($path in $expected.Keys) {
            $response = Invoke-WebRequest -Uri ('https://api.myshale.com' + $path) -SkipHttpErrorCheck `
                -MaximumRedirection 0 -TimeoutSec 15
            if ([int]$response.StatusCode -ne $expected[$path]) { throw 'UNEXPECTED_RESPONSE' }
        }
    } catch { throw 'ORDINARY_HEALTH_AND_MCP_OFF_HTTP_REQUIRED' }
}

$verifyBatch = Read-DisconnectCatalogBatch $catalog $CatalogSHA256
$mutationBatch = if ($Stage -ceq 'Upgrade') { Read-DisconnectCatalogBatch $upgrade $MutationSHA256 }
    elseif ($Stage -ceq 'RestoreV1') { Read-DisconnectCatalogBatch $restore $MutationSHA256 }
$password = $null
$credential = $null
try {
    Write-Host "Target shale.database.windows.net/Shale. Stage $Stage."
    $password = Read-Host 'Existing production Shale owner credential (in memory)' -AsSecureString
    $credential = New-RememberedOwnerCredential $password
    $inspect = { Invoke-DisconnectOwnerSql $verifyBatch -ExpectCatalog }
    if ($Stage -ceq 'Inspect') { & $inspect; return }
    Write-Host "Reviewed SQL SHA-256 $MutationSHA256. Serving controls must already be OFF."
    Invoke-DisconnectCatalogTransition $Stage $inspect { Assert-DisconnectAppOff } `
        { param($phrase) Read-Host "Type $phrase to approve this one SQL catalog transition" } `
        { Invoke-DisconnectOwnerSql $mutationBatch }
} catch {
    $code = $_.Exception.Message
    if ($code -cin @('EXPLICIT_SQL_STAGE_APPROVAL_REQUIRED','UNEXPECTED_CATALOG_VERSION_RECONCILE',
            'ORDINARY_HEALTH_AND_MCP_OFF_HTTP_REQUIRED','SQL_TRANSITION_OUTCOME_REQUIRES_READ_ONLY_RECONCILIATION')) {
        throw $code
    }
    throw 'SQL_CATALOG_OPERATION_FAILED'
} finally {
    $credential = $null
    if ($null -ne $password) { $password.Dispose() }
}
