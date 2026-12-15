# The production adapter lives in Start-DisconnectCatalog.ps1. These gates are testable offline.
Set-StrictMode -Version Latest

function Read-DisconnectCatalogBatch([string]$Path, [string]$ExpectedSHA256) {
    if ($ExpectedSHA256 -cnotmatch '^[A-Fa-f0-9]{64}$') { throw 'REVIEWED_SQL_HASH_REQUIRED' }
    $bytes = [IO.File]::ReadAllBytes($Path)
    $actual = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes))
    if ($actual -ine $ExpectedSHA256) { throw 'REVIEWED_SQL_HASH_MISMATCH' }
    return [Text.UTF8Encoding]::new($false, $true).GetString($bytes)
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
