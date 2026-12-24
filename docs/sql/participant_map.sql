-- Install after expansion. Original payloads stay on the original rows.
SET XACT_ABORT ON;
BEGIN TRANSACTION;
IF OBJECT_ID('dbo.ParticipantMigrationMap') IS NULL
BEGIN
 CREATE TABLE dbo.ParticipantMigrationMap(
  ShaleClientId int NOT NULL, Kind varchar(12) NOT NULL, OriginalId bigint NOT NULL,
  CaseId int NOT NULL, OriginalParent bigint NULL, OriginalRole bigint NULL, OriginalFlag bit NULL,
  OriginalVersion binary(8) NULL, Payload binary(32) NULL,
  CanonicalId bigint NULL, AssignmentId bigint NULL, Disposition varchar(48) NOT NULL,
  PRIMARY KEY(ShaleClientId,Kind,OriginalId));
 DECLARE @policy nvarchar(517)=(SELECT QUOTENAME(SCHEMA_NAME(schema_id))+N'.'+QUOTENAME(name)
  FROM sys.security_policies WHERE name=N'TenantFilter' AND is_enabled=1);
 IF @policy IS NULL THROW 51909,'Tenant policy required.',1;
 EXEC(N'ALTER SECURITY POLICY '+@policy+N'
 ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.ParticipantMigrationMap,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.ParticipantMigrationMap AFTER INSERT,
 ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.ParticipantMigrationMap AFTER UPDATE;');
END;
COMMIT;
GO
CREATE OR ALTER VIEW dbo.ParticipantOriginals AS
 SELECT m.ShaleClientId,'Team' Kind,m.Id OriginalId,m.CaseId,m.UserId OriginalParent,m.RoleId OriginalRole,m.IsPrimary OriginalFlag,
 m.RowVer OriginalVersion,HASHBYTES('SHA2_256',CONCAT(CONVERT(nvarchar(max),m.CreatedAt,126),'|',CONVERT(nvarchar(40),m.UpdatedAt,126),'|',DATALENGTH(m.Notes),'|',m.Notes)) Payload
 FROM dbo.CaseUsers m
 UNION ALL
 SELECT c.ShaleClientId,'Party',p.Id,p.CaseId,COALESCE(p.ContactId,-p.OrganizationId),p.PartyRoleId,p.IsPrimary,p.RowVer,
 HASHBYTES('SHA2_256',CONCAT(CONVERT(nvarchar(max),p.CreatedAt,126),'|',CONVERT(nvarchar(40),p.UpdatedAt,126),'|',p.ContactId,'|',p.OrganizationId,'|',DATALENGTH(p.Side),'|',p.Side,'|',DATALENGTH(p.Notes),'|',p.Notes))
 FROM dbo.CaseParties p JOIN dbo.Cases c ON c.Id=p.CaseId
 UNION ALL
 SELECT a.ShaleClientId,'Link',a.Id,a.CaseId,a.CaseUserId,a.CaseTeamRoleDefinitionId,a.IsDeleted,a.RowVer,
 HASHBYTES('SHA2_256',CONCAT(CONVERT(nvarchar(40),a.CreatedAt,126),'|',CONVERT(nvarchar(40),a.UpdatedAt,126),'|',a.CreatedByUserId,'|',a.UpdatedByUserId,'|',a.DeletedByUserId,'|',CONVERT(nvarchar(40),a.DeletedAt,126)))
 FROM dbo.CaseTeamMemberRoles a;
GO
