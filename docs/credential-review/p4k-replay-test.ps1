# Local revision-2 P4B fixture only. All schema changes are rolled back.
$ErrorActionPreference='Stop'
$cn=[Data.SqlClient.SqlConnection]::new('Data Source=lpc:.\SQLEXPRESS;Initial Catalog=ShaleDev_P4BDev;Integrated Security=true;TrustServerCertificate=true;Pooling=false')
function Invoke-ContractBatch([string]$sql) {
    $cmd=$cn.CreateCommand()
    try {
        $cmd.CommandText=$sql
        [void]$cmd.ExecuteNonQuery()
    } finally { $cmd.Dispose() }
}
$before=@'
IF DB_NAME()<>'ShaleDev_P4BDev' OR SERVERPROPERTY('InstanceName')<>'SQLEXPRESS'
 OR CONNECTIONPROPERTY('net_transport')<>'Shared memory' OR @@TRANCOUNT<>0
 OR NOT EXISTS(SELECT 1 FROM dbo.ShaleDevFixtures WHERE Code='cedar' AND TenantId=1)
 THROW 51110,'Disposable revision-2 P4B fixture required',1;
IF NOT EXISTS(SELECT 1 FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID('dbo.EntityActionAuditLog')
 AND name='CK_EntityActionAuditLog_EntityType'
 AND HASHBYTES('SHA2_256',definition)=0xD376B115659E508F2B74169CE3402DBE6993E2A8ACA5D7F3BC2FC948EFBB4C34)
 THROW 51111,'Start with the reviewed P4B contract',1;
EXEC dbo.CheckTaskReplay;
'@
try {
    $cn.Open()
    Invoke-ContractBatch $before
    $upgrade=Get-Content -LiteralPath "$PSScriptRoot/p4b-audit.sql" -Raw
    $extend=Get-Content -LiteralPath "$PSScriptRoot/p4k-configuration.sql" -Raw
    Invoke-ContractBatch 'BEGIN TRANSACTION;'
    Invoke-ContractBatch "IF DATABASE_PRINCIPAL_ID('ShaleApiRuntime140') IS NULL CREATE ROLE ShaleApiRuntime140 AUTHORIZATION dbo;"
    Invoke-ContractBatch "CREATE USER ReplayFixture140 WITHOUT LOGIN; ALTER ROLE ShaleApiRuntime140 ADD MEMBER ReplayFixture140;"
    foreach($batch in @($upgrade,$extend,$extend,$upgrade)){
        Invoke-ContractBatch $batch
        Invoke-ContractBatch 'IF @@TRANCOUNT<>1 THROW 51112,''Transaction lost'',1; EXEC dbo.CheckTaskReplay;'
    }
    Invoke-ContractBatch @'
IF NOT EXISTS(SELECT 1 FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID('dbo.EntityActionAuditLog')
 AND name='CK_EntityActionAuditLog_EntityType'
 AND HASHBYTES('SHA2_256',definition)=0x21F6A71580D98BEC46B98DE6259F9C9C82C7E6C2C7A18D70CC4A412F4D4546D5)
 THROW 51113,'Expected combined constraint',1;
EXECUTE AS USER='ReplayFixture140';
EXEC dbo.CheckTaskReplay;
REVERT;
-- A trusted superset with both legitimate tokens must still fail.
DECLARE @old nvarchar(max)=(SELECT definition FROM sys.check_constraints
 WHERE parent_object_id=OBJECT_ID('dbo.EntityActionAuditLog') AND name='CK_EntityActionAuditLog_EntityType');
ALTER TABLE dbo.EntityActionAuditLog DROP CONSTRAINT CK_EntityActionAuditLog_EntityType;
DECLARE @bad nvarchar(max)=N'ALTER TABLE dbo.EntityActionAuditLog WITH CHECK ADD CONSTRAINT CK_EntityActionAuditLog_EntityType CHECK ('
 +@old+N' OR EntityType=''UNREVIEWED'')';
EXEC sys.sp_executesql @bad;
'@
    try {
        Invoke-ContractBatch 'EXEC dbo.CheckTaskReplay;'
        throw 'Unreviewed superset accepted'
    } catch {
        if($_.Exception.InnerException.Number -ne 51002){throw}
    }
    Invoke-ContractBatch 'IF @@TRANCOUNT>0 ROLLBACK;'
    Invoke-ContractBatch $before
    'Combined replay contract passed. Original P4B schema restored.'
} finally {
    $cn.Dispose()
}
