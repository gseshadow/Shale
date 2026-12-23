#Requires -Version 7.2
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
$homeDev='C:\ShaleDev'
$state="$homeDev\private"
$jdbc='jdbc:sqlserver://127.0.0.1:51433;databaseName=ShaleDev;encrypt=true;trustServerCertificate=true;loginTimeout=5'
$api='http://127.0.0.1:8080'
$admin='Data Source=lpc:.\SQLEXPRESS;Initial Catalog=ShaleDev;Integrated Security=true;TrustServerCertificate=true;Pooling=false'
function Open-LocalDb {
    $db=[Data.SqlClient.SqlConnection]::new($admin)
    $db.Open()
    $cmd=$db.CreateCommand()
    $cmd.CommandText=@"
IF DB_NAME() <> N'ShaleDev' OR CONVERT(nvarchar(128),SERVERPROPERTY('MachineName')) <> HOST_NAME()
 OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) <> 'SQLEXPRESS'
 OR CONVERT(nvarchar(40),CONNECTIONPROPERTY('net_transport')) <> 'Shared memory'
 OR SERVERPROPERTY('EngineEdition') <> 4 OR DATABASEPROPERTYEX(DB_NAME(),'Status') <> 'ONLINE'
 THROW 51000,'Local Express guard failed',1;
IF NOT EXISTS (SELECT 1 FROM sys.databases WHERE name='ShaleDev' AND compatibility_level=160 AND containment=0)
 OR (SELECT COUNT(*) FROM sys.security_policies WHERE is_enabled=1 AND name IN ('TenantFilter','MaterialCustodyEventsPolicy','MaterialStorageLocationsPolicy'))<>3
 OR EXISTS(SELECT 1 FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1)
 OR EXISTS(SELECT 1 FROM sys.check_constraints WHERE is_disabled=1 OR is_not_trusted=1)
 OR EXISTS(SELECT 1 FROM sys.triggers WHERE is_disabled=1)
 OR OBJECT_ID('dbo.LookupAuthenticationCredentialV1','P') IS NULL
 OR OBJECT_ID('dbo.ResolveDesktopRememberCredentialV2','P') IS NULL
 THROW 51001,'Incomplete local schema or disabled protections',1;
"@
    $null=$cmd.ExecuteNonQuery()
    return $db
}
function Assert-Local {
    $db=Open-LocalDb
    try {
        $q=$db.CreateCommand()
        $q.CommandText="SELECT CONVERT(int,SERVERPROPERTY('IsIntegratedSecurityOnly')), CONVERT(int,SERVERPROPERTY('ProcessID')), (SELECT COUNT(*) FROM sys.tables),(SELECT COUNT(*) FROM sys.procedures)"
        $r=$q.ExecuteReader()
        $null=$r.Read()
        Write-Host "ShaleDev tables=$($r[2]) procedures=$($r[3]) WindowsOnly=$($r[0])"
        if($r[0] -ne 0){throw 'Mixed mode required. See instance approval steps.'}
        $listeners=@(Get-NetTCPConnection -State Listen -OwningProcess $r[1])
        if($listeners.Count -ne 1 -or $listeners[0].LocalAddress -ne '127.0.0.1' -or $listeners[0].LocalPort -ne 51433){throw 'Unexpected SQL listener'}
    } finally {$db.Dispose()}
}
function Initialize-Secrets {
    if(!(Test-Path $state)){
        $null=New-Item -ItemType Directory $state
        & icacls.exe $state /inheritance:r /grant:r "$([Security.Principal.WindowsIdentity]::GetCurrent().Name):(OI)(CI)F" | Out-Null
        if($LASTEXITCODE){throw 'Failed to secure private directory'}
    }
    foreach($name in 'app','runtime','signing','cedar','lumen'){
        $path="$state\$name.xml"
        if(!(Test-Path $path)){
            $value=[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(36))+'Aa1!'
            ConvertTo-SecureString $value -AsPlainText -Force | Export-Clixml -LiteralPath $path -NoClob
        }
    }
}
function Get-LocalSecret($name){
    $protected=Import-Clixml -LiteralPath "$state\$name.xml"
    return [Net.NetworkCredential]::new('local',$protected).Password
}
function Invoke-LocalScript($name,$values=@{}){
    $db=Open-LocalDb
    try{
        $cmd=$db.CreateCommand()
        $cmd.CommandText=Get-Content "$PSScriptRoot\$name.sql" -Raw
        foreach($key in $values.Keys){$null=$cmd.Parameters.AddWithValue("@$key",$values[$key])}
        $null=$cmd.ExecuteNonQuery()
    }catch{
        $ex=$_.Exception.GetBaseException()
        if($ex -is [Data.SqlClient.SqlException]){throw "$name SQL error $($ex.Number) at line $($ex.LineNumber)"}
        throw "$name failed"
    }finally{$db.Dispose()}
}
function Initialize-Fixtures {
    $jar="$HOME\.m2\repository\org\mindrot\jbcrypt\0.4\jbcrypt-0.4.jar"
    if(!(Test-Path $jar)){throw 'Build the project to populate jbcrypt 0.4'}
    $hashes=@{}
    foreach($name in 'cedar','lumen'){
        $hash=(Get-LocalSecret $name) | java -cp $jar "$PSScriptRoot\FixtureHash.java"
        if($LASTEXITCODE -or $hash -notmatch '^\$2a\$12\$'){throw 'bcrypt failed'}
        $hashes[$name]=$hash
    }
    Invoke-LocalScript Seed $hashes
}
function Show-Inventory {
    $db=Open-LocalDb
    try{
        $cmd=$db.CreateCommand()
        $cmd.CommandText=@"
SELECT type,COUNT(*) AS objects FROM sys.objects WHERE is_ms_shipped=0 AND type IN ('U','P','TR','F','C','D','PK','UQ','IF','FN','V') GROUP BY type;
"@
        $reader=$cmd.ExecuteReader()
        while($reader.Read()){Write-Host "$($reader[0].Trim())=$($reader[1])"}
        $reader.Close()
        foreach($object in 'ShaleClients','Users','Cases','UserSessions','DesktopRememberCredentials','CaseDateTypes','CaseDateSemanticRoles','MaterialItems','MaterialInventoryHistory','ApplicationInstances'){
            $cmd.CommandText="SELECT OBJECT_ID('dbo.$object')"
            if($cmd.ExecuteScalar() -is [DBNull]){throw "Missing schema object $object"}
        }
        foreach($role in 'ShaleAuthTableFenceV1','ShaleRuntimeHashFenceV1','shale_runtime_role'){
            $cmd.CommandText="SELECT DATABASE_PRINCIPAL_ID('$role')"
            if($cmd.ExecuteScalar() -is [DBNull]){throw "Missing database role $role"}
        }
        $cmd.CommandText="SELECT COUNT(*) FROM sys.security_policies WHERE is_enabled=1"
        Write-Host "Enabled policies=$($cmd.ExecuteScalar())"
    }finally{$db.Dispose()}
}
