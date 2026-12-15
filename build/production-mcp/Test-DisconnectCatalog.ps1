#Requires -Version 7.4
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'DisconnectCatalog.ps1')
. (Join-Path $PSScriptRoot 'UntilRevokedSchema.ps1')

function Assert-Result($Actual, $Expected) {
    if ($Actual -cne $Expected) { throw "Expected $Expected, got $Actual" }
}

function Assert-Failure([scriptblock]$Action, [string]$Code) {
    try { $null = & $Action } catch {
        Assert-Result $_.Exception.Message $Code
        return
    }
    throw "Expected failure $Code"
}

function New-ResultTable([string]$Name, [type]$Type, [object[]]$Values) {
    $table = [Data.DataTable]::new()
    [void]$table.Columns.Add($Name, $Type)
    foreach ($value in $Values) { [void]$table.Rows.Add(@($value)) }
    return ,$table
}
function Read-TestCatalog([Data.DataTable[]]$Tables) {
    $reader = [Data.DataTableReader]::new($Tables)
    try { Read-DisconnectCatalogResult $reader } finally { $reader.Dispose() }
}
$count = New-ResultTable 'RegistryConfinementFindingCount' ([int]) @(0)
$v1 = New-ResultTable 'DisconnectCatalogVersion' ([string]) @('V1')
$v2 = New-ResultTable 'DisconnectCatalogVersion' ([string]) @('V2')
Assert-Result (Read-TestCatalog @($count,$v1)) 'V1'
Assert-Result (Read-TestCatalog @($count,$v2)) 'V2'
Assert-Failure { Read-TestCatalog (,$v1) } 'CATALOG_RESULT_REJECTED'
Assert-Failure { Read-TestCatalog (,$count) } 'CATALOG_RESULT_REJECTED'
Assert-Failure { Read-TestCatalog @($count,$count,$v1) } 'CATALOG_RESULT_REJECTED'
Assert-Failure { Read-TestCatalog @($count,$v1,$v2) } 'CATALOG_RESULT_REJECTED'
$nonzero = New-ResultTable 'RegistryConfinementFindingCount' ([int]) @(1)
$wrongType = New-ResultTable 'RegistryConfinementFindingCount' ([string]) @('0')
$unknown = New-ResultTable 'Unexpected' ([int]) @(0)
$duplicate = New-ResultTable 'DisconnectCatalogVersion' ([string]) @('V1','V1')
$nullVersion = New-ResultTable 'DisconnectCatalogVersion' ([string]) @([DBNull]::Value)
$unknownVersion = New-ResultTable 'DisconnectCatalogVersion' ([string]) @('V3')
Assert-Failure { Read-TestCatalog @($nonzero,$v1) } 'CATALOG_FINDINGS_REJECTED'
Assert-Failure { Read-TestCatalog @($wrongType,$v1) } 'CATALOG_FINDINGS_REJECTED'
Assert-Failure { Read-TestCatalog @($count,$unknown) } 'CATALOG_RESULT_REJECTED'
Assert-Failure { Read-TestCatalog @($count,$duplicate) } 'CATALOG_RESULT_REJECTED'
Assert-Failure { Read-TestCatalog @($count,$nullVersion) } 'CATALOG_RESULT_REJECTED'
Assert-Failure { Read-TestCatalog @($count,$unknownVersion) } 'CATALOG_RESULT_REJECTED'

$file = Join-Path $PSScriptRoot '../../docs/sql/ai-integration/until-revoked-disconnect-v2.sql'
$hash = (Get-FileHash -LiteralPath $file).Hash
Assert-Result (Read-DisconnectCatalogBatch $file $hash) ([IO.File]::ReadAllText($file))
Assert-Failure { Read-DisconnectCatalogBatch $file ('0'*64) } 'REVIEWED_SQL_HASH_MISMATCH'
Assert-Failure { Read-DisconnectCatalogBatch $file '' } 'REVIEWED_SQL_HASH_REQUIRED'
$synthetic = ConvertTo-SecureString 'synthetic-test-only' -AsPlainText -Force
try {
    $credential = New-RememberedOwnerCredential $synthetic
    Assert-Result $credential.Password.IsReadOnly() $true
} finally {
    $credential = $null
    $synthetic.Dispose()
}

$state = @{ Version = 'V1'; Writes = 0; Off = $true; Reads = 0 }
$inspect = { $state.Reads++; return $state.Version }
$appOff = { if (-not $state.Off) { throw 'APP_ON' } }
$approval = { param($phrase) Assert-Result $phrase 'SHALE_MCP_DISCONNECT_V1_TO_V2_OFF'; return $phrase }
$apply = { $state.Writes++; $state.Version = 'V2' }
Assert-Failure { Invoke-DisconnectCatalogTransition Upgrade $inspect $appOff { 'NO' } $apply } `
    'EXPLICIT_SQL_STAGE_APPROVAL_REQUIRED'
$state.Off = $false
Assert-Failure { Invoke-DisconnectCatalogTransition Upgrade $inspect $appOff $approval $apply } 'APP_ON'
$state.Off = $true
Assert-Failure { Invoke-DisconnectCatalogTransition Upgrade $inspect $appOff `
        { param($phrase) $state.Off = $false; $phrase } $apply } 'APP_ON'
$state.Off = $true
Assert-Failure { Invoke-DisconnectCatalogTransition Upgrade $inspect $appOff `
        { param($phrase) $state.Version = 'V2'; $phrase } $apply } 'UNEXPECTED_CATALOG_VERSION_RECONCILE'
Assert-Result $state.Writes 0
$state.Version = 'V1'
Assert-Result (Invoke-DisconnectCatalogTransition Upgrade $inspect $appOff $approval $apply) 'V2'
Assert-Failure { Invoke-DisconnectCatalogTransition Upgrade $inspect $appOff $approval $apply } `
    'UNEXPECTED_CATALOG_VERSION_RECONCILE'
Assert-Result $state.Writes 1

$restoreApproval = { param($phrase) Assert-Result $phrase 'SHALE_MCP_DISCONNECT_V2_TO_V1_OFF'; return $phrase }
Assert-Failure { Invoke-DisconnectCatalogTransition RestoreV1 $inspect $appOff $restoreApproval `
        { $state.Writes++; $state.Version = 'V1'; throw 'SIMULATED_CONNECTION_LOSS' } } `
    'SQL_TRANSITION_OUTCOME_REQUIRES_READ_ONLY_RECONCILIATION'
Assert-Result $state.Writes 2
Assert-Result (& $inspect) 'V1'
$state.Version = 'V2'
Assert-Failure { Invoke-DisconnectCatalogTransition RestoreV1 $inspect $appOff $restoreApproval `
        { $state.Writes++ } } 'SQL_TRANSITION_OUTCOME_REQUIRES_READ_ONLY_RECONCILIATION'
Assert-Result $state.Writes 3
Assert-Result (Invoke-DisconnectCatalogTransition RestoreV1 $inspect $appOff $restoreApproval `
        { $state.Writes++; $state.Version = 'V1' }) 'V1'
Assert-Result $state.Writes 4
Write-Output 'PASS disconnect catalog hash, app OFF, stage approval, drift and ambiguous-write mocks.'
