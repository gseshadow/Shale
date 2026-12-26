$ErrorActionPreference='Stop'
$source=Get-Content -LiteralPath "$PSScriptRoot/p4d-receipts.sql" -Raw
$guard=@'
IF SERVERPROPERTY('InstanceName')<>N'SQLEXPRESS' OR CONNECTIONPROPERTY('net_transport')<>N'Shared memory'
 OR DB_NAME()<>N'ShaleDev_P4CDev' OR NOT EXISTS(SELECT 1 FROM dbo.ShaleDevFixtures WHERE Code='cedar')
 THROW 51499,'Wrong lab',1;
'@
$cases=@(
 @(51401,'ALTER TABLE dbo.DirectoryReceipts ADD Unexpected int NULL'),
 @(51401,'ALTER TABLE dbo.DirectoryReceipts ALTER COLUMN PayloadHash binary(33) NOT NULL'),
 @(51401,'ALTER TABLE dbo.DirectoryReceipts NOCHECK CONSTRAINT ALL'),
 @(51402,'ALTER TABLE dbo.DirectoryReceipts DROP CONSTRAINT PK_DirectoryReceipts; ALTER TABLE dbo.DirectoryReceipts ADD PRIMARY KEY(ActorId,ShaleClientId,RequestId)'),
 @(51402,'ALTER TABLE dbo.DirectoryReceipts DROP CONSTRAINT PK_DirectoryReceipts; ALTER TABLE dbo.DirectoryReceipts ADD PRIMARY KEY(ShaleClientId,ActorId,RequestId) WITH(IGNORE_DUP_KEY=ON)'),
 @(51402,'ALTER TABLE dbo.DirectoryReceipts DROP CONSTRAINT FK_DirectoryActor'),
 @(51402,'ALTER TABLE dbo.DirectoryReceipts NOCHECK CONSTRAINT FK_DirectoryActor'),
 @(51403,'ALTER SECURITY POLICY sec.DirectoryReceiptsPolicy WITH (STATE=OFF)'),
 @(51403,'ALTER SECURITY POLICY sec.DirectoryReceiptsPolicy DROP BLOCK PREDICATE ON dbo.DirectoryReceipts AFTER INSERT'),
 @(51404,'GRANT UPDATE ON dbo.DirectoryReceipts TO shale_runtime_role'),
 @(51404,'REVOKE INSERT ON dbo.DirectoryReceipts FROM shale_runtime_role'),
 @(51404,'DENY SELECT ON dbo.DirectoryReceipts TO shale_runtime_role'),
 @(51404,'GRANT DELETE ON dbo.DirectoryReceipts TO public')
)
foreach($case in $cases){
 $db=[Data.SqlClient.SqlConnection]::new('Data Source=lpc:.\SQLEXPRESS;Initial Catalog=ShaleDev_P4CDev;Integrated Security=true;TrustServerCertificate=true;Pooling=false')
 try{
  $db.Open()
  $cmd=$db.CreateCommand()
  $cmd.CommandText=$guard
  $null=$cmd.ExecuteNonQuery()
  $cmd.Transaction=$db.BeginTransaction()
  $cmd.CommandText=$case[1]
  $null=$cmd.ExecuteNonQuery()
  $cmd.CommandText=$source
  try{$null=$cmd.ExecuteNonQuery();throw 'Accepted malformed table'}
  catch{if($_.Exception.InnerException.Number -ne $case[0]){throw}}
 }finally{$db.Dispose()} # Outer transaction never commits.
}
"Rejected $($cases.Count) malformed receipt contracts"
