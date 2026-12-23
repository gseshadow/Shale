SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME()<>N'ShaleDev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'SQLEXPRESS'
 OR CONVERT(nvarchar(128),SERVERPROPERTY('MachineName'))<>HOST_NAME()
 OR ISNULL(CONVERT(nvarchar(40),CONNECTIONPROPERTY('net_transport')),'')<>'Shared memory'
 THROW 51000,'Local ShaleDev only',1;
BEGIN TRAN;
IF @confirmation<>N'RESET-SHALEDEV-SAMPLE-FIELDS' OR @confirmation IS NULL
 THROW 51234,'Confirmation required',1;
-- Narrow in-place reset. Do not remove history, related records, credentials or other edits.
IF (SELECT COUNT(*) FROM dbo.ShaleDevFixtures f JOIN dbo.ShaleClients t ON t.Id=f.TenantId AND t.Code='DEV-'+f.Code
 JOIN dbo.Cases c ON c.Id=f.CaseId AND c.ShaleClientId=f.TenantId AND c.CaseNumber='DEV-'+f.Code+'-001'
 JOIN dbo.Tasks k ON k.Id=f.TaskId AND k.CaseId=c.Id AND k.ShaleClientId=f.TenantId
 WHERE f.Code IN ('cedar','lumen'))<>2 THROW 51235,'Fixture scope is ambiguous',1;
UPDATE c SET Description='Synthetic medical negligence review',UpdatedAt=SYSUTCDATETIME()
 FROM dbo.Cases c JOIN dbo.ShaleDevFixtures f ON c.Id=f.CaseId AND c.ShaleClientId=f.TenantId
 WHERE f.Code IN ('cedar','lumen') AND c.CaseNumber='DEV-'+f.Code+'-001';
UPDATE k SET Title='Review discharge summary',UpdatedAt=SYSUTCDATETIME()
 FROM dbo.Tasks k JOIN dbo.ShaleDevFixtures f ON k.Id=f.TaskId AND k.CaseId=f.CaseId AND k.ShaleClientId=f.TenantId
 WHERE f.Code IN ('cedar','lumen');
COMMIT;
