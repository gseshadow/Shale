# Run with Windows PowerShell 5.1 and SQL Server Express LocalDB 2022 or newer.
[CmdletBinding()]
param([switch]$IsolatedLocalDB)
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
if (!$IsolatedLocalDB -or $env:OS -ne 'Windows_NT') { throw 'FAIL: explicitly select -IsolatedLocalDB on Windows.' }
$engine=Get-Command SqlLocalDB.exe -CommandType Application -ErrorAction SilentlyContinue
if (!$engine) { throw 'FAIL: install SQL Server Express LocalDB 2022 or later and add SqlLocalDB.exe to PATH. No connection attempted.' }
Add-Type -AssemblyName System.Data
$id=[guid]::NewGuid().ToString('N')
$instance="Materials_$id"
$db="ShaleMaterialTest_$id"
$created=$false
$owned=$false
$master=$null
$one=$null
$two=$null
$folder=Split-Path -Parent $PSScriptRoot
$baseFile=Join-Path $folder '2026-07-21_case_materials_foundation_phase1.sql'
$base=[regex]::Match((Get-Content -LiteralPath $baseFile -Raw),'(?ms)^CREATE TABLE dbo\.MaterialItems \(.*?^\);').Value
if (!$base) { throw 'FAIL: unrecognized foundation DDL' }
function Open-MaterialLocalConnection([string]$catalog){
    $c=New-Object System.Data.SqlClient.SqlConnection
    $c.ConnectionString="Data Source=(localdb)\$instance;Initial Catalog=$catalog;Integrated Security=True;Pooling=False;Connect Timeout=20;Application Name=ShaleMaterialTest"
    $c.Open()
    $cmd=$c.CreateCommand()
    $cmd.CommandText="SELECT CASE WHEN TRY_CONVERT(int,SERVERPROPERTY('IsLocalDB'))=1 AND DB_NAME()=N'$catalog' AND TRY_CONVERT(int,SERVERPROPERTY('ProductMajorVersion'))>=16 THEN 1 ELSE 0 END"
    if ($cmd.ExecuteScalar() -ne 1) { $c.Dispose();throw 'Not the expected disposable LocalDB target' }
    $cmd.CommandText='SET ANSI_NULLS ON;SET ANSI_PADDING ON;SET ANSI_WARNINGS ON;SET ARITHABORT ON;SET CONCAT_NULL_YIELDS_NULL ON;SET QUOTED_IDENTIFIER ON;SET NUMERIC_ROUNDABORT OFF;SET XACT_ABORT ON;'
    [void]$cmd.ExecuteNonQuery()
    return $c
}
function Invoke-MaterialBatch($connection,[string]$sql){
    $cmd=$connection.CreateCommand()
    try { $cmd.CommandText=$sql; $cmd.CommandTimeout=45; [void]$cmd.ExecuteNonQuery() }
    finally { $cmd.Dispose() }
}
function Assert-MaterialDenied([string]$sql,[int[]]$numbers){
    try { Invoke-MaterialBatch $one $sql }
    catch [System.Data.SqlClient.SqlException] {
        if ($_.Exception.Number -notin $numbers){ throw }
        return
    }
    throw 'Expected SQL rejection did not occur'
}
try {
    & $engine.Source create $instance | Out-Null
    if ($LASTEXITCODE -ne 0) {throw 'LocalDB creation failed'}
    $created=$true
    & $engine.Source start $instance | Out-Null
    if ($LASTEXITCODE -ne 0) {throw 'LocalDB startup failed'}
    $master=Open-MaterialLocalConnection 'master'
    Invoke-MaterialBatch $master "CREATE DATABASE [$db]"
    $owned=$true
    $one=Open-MaterialLocalConnection $db
    Invoke-MaterialBatch $one 'CREATE SCHEMA sec AUTHORIZATION dbo'
    Invoke-MaterialBatch $one @'
CREATE FUNCTION sec.fn_FilterByTenant(@tenant int)
RETURNS TABLE WITH SCHEMABINDING AS RETURN
 SELECT 1 AS allowed WHERE @tenant=CONVERT(int,SESSION_CONTEXT(N'ShaleClientId'));
'@
    Invoke-MaterialBatch $one @'
CREATE ROLE shale_runtime;
CREATE USER MaterialTester WITHOUT LOGIN;
ALTER ROLE shale_runtime ADD MEMBER MaterialTester;
CREATE TABLE dbo.Users(Id int PRIMARY KEY,ShaleClientId int NOT NULL);
CREATE TABLE dbo.Cases(Id int PRIMARY KEY,ShaleClientId int NOT NULL);
CREATE TABLE dbo.MaterialTypes(Id int PRIMARY KEY,ShaleClientId int NOT NULL);
CREATE TABLE dbo.MaterialRequests(Id bigint PRIMARY KEY,ShaleClientId int NOT NULL,CaseId int NOT NULL,
 MaterialTypeId int NOT NULL,Status varchar(100) NOT NULL,IsDeleted bit DEFAULT 0,RowVer rowversion,
 UNIQUE(ShaleClientId,CaseId,Id));
CREATE TABLE dbo.EntityActionAuditLog(EntityType varchar(80) NOT NULL,
 CONSTRAINT CK_EntityActionAuditLog_EntityType CHECK(EntityType IN ('MATERIAL_ITEM','MATERIAL_REQUEST')));
INSERT dbo.Users VALUES(101,7),(201,8);
INSERT dbo.Cases VALUES(31,7),(32,7),(41,8);
INSERT dbo.MaterialTypes VALUES(1,7),(2,8);
INSERT dbo.MaterialRequests(Id,ShaleClientId,CaseId,MaterialTypeId,Status)
 VALUES(71,7,31,1,'REQUESTED'),(72,7,32,1,'REQUESTED'),(81,8,41,2,'REQUESTED');
'@
    Invoke-MaterialBatch $one $base
    Invoke-MaterialBatch $one @'
ALTER TABLE dbo.MaterialItems ADD CONSTRAINT FK_MaterialItems_Request_Tenant_Case
 FOREIGN KEY(ShaleClientId,CaseId,MaterialRequestId) REFERENCES dbo.MaterialRequests(ShaleClientId,CaseId,Id);
GRANT SELECT,INSERT,UPDATE ON dbo.MaterialItems TO shale_runtime;
GRANT SELECT,UPDATE ON dbo.MaterialRequests TO shale_runtime;
GRANT INSERT ON dbo.EntityActionAuditLog TO shale_runtime;
INSERT dbo.MaterialItems(ShaleClientId,CaseId,MaterialTypeId,Format,Name,SourceText,ReceivedByUserId,ReceivedAt,StorageLocation,CreatedByUserId)
 VALUES(7,31,1,'PAPER','Synthetic','Unknown',101,SYSUTCDATETIME(),'Legacy shelf',101),
 (8,41,2,'PAPER','Synthetic','Unknown',201,SYSUTCDATETIME(),'Other shelf',201);
'@
    foreach($table in 'MaterialItems','MaterialRequests','Cases','Users','MaterialTypes'){
        Invoke-MaterialBatch $one "CREATE SECURITY POLICY sec.Test$table ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.$table, ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.$table AFTER INSERT, ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.$table AFTER UPDATE WITH (STATE=ON)"
    }
    $phase1=Get-Content -LiteralPath (Join-Path $folder '2026-12-21_material_inventory.sql') -Raw
    $phase3=Get-Content -LiteralPath (Join-Path $folder '2026-12-22_material_receipt_retry.sql') -Raw
    Invoke-MaterialBatch $one $phase1
    Assert-MaterialDenied $phase1 @(51007,51001)
    Invoke-MaterialBatch $one $phase3
    Invoke-MaterialBatch $one $phase3
    Write-Host 'PASS migration, guarded Phase 1 rerun and repeatable Phase 3'
    $session="EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=7; EXEC sys.sp_set_session_context @key=N'PrincipalUserId',@value=101;"
    Invoke-MaterialBatch $one $session
    Invoke-MaterialBatch $one (Get-Content -LiteralPath (Join-Path $PSScriptRoot 'material_inventory.sql') -Raw)
    Invoke-MaterialBatch $one @'
IF (SELECT COUNT(*) FROM sys.security_predicates p JOIN sys.security_policies s ON s.object_id=p.object_id
 WHERE s.is_enabled=1 AND p.target_object_id IN(OBJECT_ID('dbo.MaterialStorageLocations'),OBJECT_ID('dbo.MaterialCustodyEvents')))<>6
 THROW 51400,'Missing enabled predicates',1;
EXECUTE AS USER='MaterialTester';
IF (SELECT COUNT(*) FROM dbo.MaterialItems)<>1 OR NOT EXISTS(SELECT 1 FROM dbo.MaterialItems WHERE PublicId IS NOT NULL AND StorageLocation='Legacy shelf')
 OR EXISTS(SELECT 1 FROM dbo.MaterialCustodyEvents) THROW 51401,'Backfill or isolation failed',1;
'@
    Invoke-MaterialBatch $one (Get-Content -LiteralPath (Join-Path $PSScriptRoot 'material_inventory_local_test.sql') -Raw)
    Assert-MaterialDenied "UPDATE dbo.MaterialItems SET PublicId=NEWID() WHERE Id=1" @(51002)
    Assert-MaterialDenied "UPDATE dbo.MaterialItems SET MaterialRequestId=72 WHERE Id=1" @(547)
    Assert-MaterialDenied "UPDATE dbo.MaterialItems SET MaterialRequestId=81 WHERE Id=1" @(547)
    Assert-MaterialDenied "INSERT dbo.MaterialStorageLocations(ShaleClientId,Name,Kind,CreatedByUserId) VALUES(8,'Blocked','BOTH',101)" @(33504)
    Assert-MaterialDenied "DELETE FROM dbo.MaterialCustodyEvents" @(229)
    Invoke-MaterialBatch $one @'
INSERT dbo.MaterialStorageLocations(ShaleClientId,Name,Kind,CreatedByUserId) VALUES(7,'Archive','BOTH',101);
UPDATE dbo.MaterialItems SET StorageLocationId=SCOPE_IDENTITY(),UpdatedByUserId=101 WHERE Id=1;
UPDATE dbo.MaterialItems SET CustodyStatus='WITH_REVIEWER',HolderText='Synthetic reviewer',UpdatedByUserId=101 WHERE Id=1;
UPDATE dbo.MaterialItems SET CustodyStatus='IN_FIRM_CUSTODY',HolderText=NULL,CorrectionReason='Synthetic correction',UpdatedByUserId=101 WHERE Id=1;
UPDATE dbo.MaterialItems SET CustodyStatus='RELEASED',ReturnedOrReleasedAt=SYSUTCDATETIME(),ReturnedOrReleasedToText='Synthetic',UpdatedByUserId=101 WHERE Id=1;
IF NOT EXISTS(SELECT 1 FROM dbo.MaterialCustodyEvents WHERE EventType='CORRECTION' AND CorrectsEventId IS NOT NULL)
 OR NOT EXISTS(SELECT 1 FROM dbo.MaterialCustodyEvents WHERE EventType='RELEASED') THROW 51402,'Missing history',1;
'@
    Assert-MaterialDenied "INSERT dbo.MaterialStorageLocations(ShaleClientId,Name,Kind,CreatedByUserId) VALUES(7,' archive ','BOTH',101)" @(2601,2627)
    $two=Open-MaterialLocalConnection $db
    Invoke-MaterialBatch $two @'
EXEC sys.sp_set_session_context @key=N'ShaleClientId',@value=8;
EXECUTE AS USER='MaterialTester';
IF EXISTS(SELECT 1 FROM dbo.MaterialCustodyEvents) OR EXISTS(SELECT 1 FROM dbo.MaterialStorageLocations)
 OR NOT EXISTS(SELECT 1 FROM dbo.MaterialItems WHERE Id=2 AND PublicId IS NOT NULL)
 THROW 51403,'Other tenant isolation failed',1;
REVERT;
'@
    Write-Host 'PASS legacy, role, tenant, case, movement, correction, disposition and history checks'
    Assert-MaterialDenied @'
BEGIN TRAN;
UPDATE dbo.MaterialRequests SET Status='FULLY_RECEIVED' WHERE Id=71;
UPDATE dbo.MaterialItems SET StorageLocation='Rollback',UpdatedByUserId=101 WHERE Id=1;
INSERT dbo.EntityActionAuditLog VALUES('INVALID');
COMMIT;
'@ @(547)
    Invoke-MaterialBatch $one @'
IF @@TRANCOUNT<>0 OR EXISTS(SELECT 1 FROM dbo.MaterialRequests WHERE Id=71 AND Status<>'REQUESTED')
 OR EXISTS(SELECT 1 FROM dbo.MaterialCustodyEvents WHERE JSON_VALUE(NewState,'$.StorageLocation')='Rollback')
 OR EXISTS(SELECT 1 FROM dbo.MaterialItems WHERE StorageLocation='Rollback')
 THROW 51404,'Audit error did not roll back',1;
'@
    Invoke-MaterialBatch $two ($session+"EXECUTE AS USER='MaterialTester'; SELECT RowVer AS OriginalVersion INTO #prior FROM dbo.MaterialItems WHERE Id=1;")
    Invoke-MaterialBatch $one "BEGIN TRAN; UPDATE dbo.MaterialItems SET Name='Winner' WHERE Id=1;"
    $writer=$two.CreateCommand()
    $writer.CommandText="UPDATE dbo.MaterialItems SET Name='Stale' WHERE Id=1 AND RowVer=(SELECT OriginalVersion FROM #prior)"
    $pending=$writer.ExecuteNonQueryAsync()
    Invoke-MaterialBatch $one 'COMMIT'
    if ($pending.GetAwaiter().GetResult() -ne 0) {throw 'Stale writer succeeded'}
    Write-Host 'PASS audit rollback and two-connection stale writer'
} catch {
    Write-Host 'FAIL disposable inventory verification'
    throw
} finally {
    foreach($c in $one,$two){if($null -ne $c){$c.Dispose()}}
    try {
        if($owned -and $db -match '^ShaleMaterialTest_[0-9a-f]{32}$'){
            Invoke-MaterialBatch $master "DROP DATABASE [$db]"
        }
    } finally {
        if($null -ne $master){$master.Dispose()}
        if($created -and $instance -match '^Materials_[0-9a-f]{32}$'){
            & $engine.Source stop $instance -k | Out-Null
            & $engine.Source delete $instance | Out-Null
            if($LASTEXITCODE -ne 0){throw "FAIL cleanup of generated instance $instance"}
        }
    }
}
Write-Host 'PASS disposable Materials database verification and cleanup'
