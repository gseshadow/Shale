# The production adapter lives in Start-DisconnectCatalog.ps1. These gates are testable offline.
Set-StrictMode -Version Latest

function Read-DisconnectCatalogBatch([string]$Path, [string]$ExpectedSHA256) {
    if ($ExpectedSHA256 -cnotmatch '^[A-Fa-f0-9]{64}$') { throw 'REVIEWED_SQL_HASH_REQUIRED' }
    $bytes = [IO.File]::ReadAllBytes($Path)
    $actual = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes))
    if ($actual -ine $ExpectedSHA256) { throw 'REVIEWED_SQL_HASH_MISMATCH' }
    return [Text.UTF8Encoding]::new($false, $true).GetString($bytes)
}

function Read-DisconnectCatalogResult([System.Data.Common.DbDataReader]$Reader) {
    $findingsVerified = $false
    $version = $null
    do {
        if ($Reader.FieldCount -eq 0) { continue }
        if ($Reader.FieldCount -ne 1 -or -not $Reader.Read() -or $Reader.IsDBNull(0)) {
            throw 'CATALOG_RESULT_REJECTED'
        }
        $name = $Reader.GetName(0)
        $value = $Reader.GetValue(0)
        if ($Reader.Read()) { throw 'CATALOG_RESULT_REJECTED' }
        if ($name -ceq 'RegistryConfinementFindingCount' -and -not $findingsVerified -and $null -eq $version) {
            if ($value -isnot [int] -or $value -ne 0) { throw 'CATALOG_FINDINGS_REJECTED' }
            $findingsVerified = $true
        } elseif ($name -ceq 'DisconnectCatalogVersion' -and $findingsVerified -and $null -eq $version) {
            if ($value -isnot [string] -or $value -cnotin @('V1','V2')) { throw 'CATALOG_RESULT_REJECTED' }
            $version = $value
        } else { throw 'CATALOG_RESULT_REJECTED' }
    } while ($Reader.NextResult())
    if ($null -eq $version) { throw 'CATALOG_RESULT_REJECTED' }
    return $version
}

function Invoke-DisconnectSql([string]$Batch, [Data.SqlClient.SqlCredential]$Credential,
    [scriptblock]$Read, $Parameters = @{}) {
    $connection = [Data.SqlClient.SqlConnection]::new(
        'Server=tcp:shale.database.windows.net,1433;Database=Shale;Encrypt=True;TrustServerCertificate=False;Pooling=False;ConnectRetryCount=0;Connect Timeout=30',
        $Credential)
    try {
        $connection.Open()
        $command = $connection.CreateCommand()
        try {
            $command.CommandTimeout = 120
            $command.CommandText = "SET ANSI_NULLS ON; SET ANSI_PADDING ON; SET ANSI_WARNINGS ON; SET ARITHABORT ON; SET CONCAT_NULL_YIELDS_NULL ON; SET QUOTED_IDENTIFIER ON; SET NUMERIC_ROUNDABORT OFF;`n" + $Batch
            foreach ($key in $Parameters.Keys) {
                $arg = $Parameters[$key]
                $parameter = $command.Parameters.Add("@$key", [Data.SqlDbType]$arg[0], $arg[1])
                $parameter.Value = $arg[2]
            }
            if (-not $Read) { [void]$command.ExecuteNonQuery(); return }
            $reader = $command.ExecuteReader()
            try { & $Read $reader } finally { $reader.Dispose() }
        } finally { $command.Dispose() }
    } finally { $connection.Dispose() }
}

function Invoke-DisconnectCatalogTransition(
    [ValidateSet('Upgrade','RestoreV1', IgnoreCase = $false)][string]$Stage,
    [scriptblock]$Inspect, [scriptblock]$AssertAppOff, [scriptblock]$Approve, [scriptblock]$Execute
) {
    $from = if ($Stage -ceq 'Upgrade') { 'V1' } else { 'V2' }
    $to = if ($from -ceq 'V1') { 'V2' } else { 'V1' }
    $phrase = "SHALE_MCP_DISCONNECT_${from}_TO_${to}_OFF"
    & $AssertAppOff
    if ((& $Inspect) -cne $from) { throw 'UNEXPECTED_CATALOG_VERSION_RECONCILE' }
    $clock = [Diagnostics.Stopwatch]::StartNew()
    if ((& $Approve $phrase) -cne $phrase -or $clock.Elapsed.TotalMinutes -gt 15) {
        throw 'EXPLICIT_SQL_STAGE_APPROVAL_REQUIRED'
    }
    & $AssertAppOff
    if ((& $Inspect) -cne $from) { throw 'UNEXPECTED_CATALOG_VERSION_RECONCILE' }
    try {
        & $Execute
        if ((& $Inspect) -cne $to) { throw 'CATALOG_POSTCHECK_MISMATCH' }
        & $AssertAppOff
    } catch {
        throw 'SQL_TRANSITION_OUTCOME_REQUIRES_READ_ONLY_RECONCILIATION'
    }
    return $to
}
