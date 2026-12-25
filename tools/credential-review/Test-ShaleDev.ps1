# Deliberately has no server, database, identity, credential or script overrides.
[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$connectionString = 'Data Source=lpc:.\SQLEXPRESS;Initial Catalog=ShaleDev;Integrated Security=true;TrustServerCertificate=true;Pooling=false;Connect Timeout=5'
try {
    foreach ($role in @('app','runtime')) {
        $connection = [System.Data.SqlClient.SqlConnection]::new($connectionString)
        try {
            $connection.Open()
            $cmd = $connection.CreateCommand()
            $cmd.CommandText = @'
IF DB_NAME() <> N'ShaleDev' OR CONVERT(nvarchar(128),SERVERPROPERTY('MachineName')) <> HOST_NAME()
   OR SERVERPROPERTY('InstanceName') <> N'SQLEXPRESS'
   OR CONNECTIONPROPERTY('net_transport') <> N'Shared memory'
   OR NOT EXISTS (SELECT 1 FROM sys.database_principals
                  WHERE name=@principal AND sid=SUSER_SID(@expected))
    THROW 51001, 'Local identity guard failed', 1;
'@
            $cmd.Parameters.Add('@principal',[Data.SqlDbType]::NVarChar,128).Value = "shale_$role"
            $cmd.Parameters.Add('@expected',[Data.SqlDbType]::NVarChar,128).Value = "ShaleDev_$role"
            $null = $cmd.ExecuteNonQuery()
            $cmd.CommandText = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'principal-review.sql') -Raw
            $sets = [Data.DataSet]::new()
            $null = [Data.SqlClient.SqlDataAdapter]::new($cmd).Fill($sets)
            if ($sets.Tables.Count -ne 6) { throw 'Incomplete result.' }
            Write-Output "ShaleDev $role identity mapping verified"
            foreach ($table in $sets.Tables) { $table | Format-Table -AutoSize }
        } finally {
            $connection.Dispose()
        }
    }
} catch {
    Write-Error 'Local diagnostic incomplete. Check ShaleDev availability, mappings and operator permissions.' -ErrorAction Continue
    exit 1
}