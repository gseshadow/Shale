/* Read-only supplemental attestation for the Settings capability. */
DECLARE @SettingsModule int=OBJECT_ID(N'dbo.AiTenantPolicySettingsV1',N'P'),
 @SettingsRole int=DATABASE_PRINCIPAL_ID(N'AiTenantPolicySettingsRoleV1');

IF ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','VIEW DEFINITION'),0)<>1
 OR NOT EXISTS(SELECT 1 FROM sys.sql_modules m JOIN sys.objects o ON o.object_id=m.object_id
  JOIN sys.schemas s ON s.schema_id=o.schema_id
  WHERE m.object_id=@SettingsModule AND COALESCE(o.principal_id,s.principal_id)=1
  AND m.uses_ansi_nulls=1 AND m.uses_quoted_identifier=1 AND m.execute_as_principal_id IS NULL
  AND HASHBYTES('SHA2_256',m.definition) IN(0x8bcf48c01e18952f3dc886e3524c8ede89767118b308d8a22043753df1769c36,0x41b82df212f11818ba46daf70ca7e45ffb019a2b8963f537fe9ace794277b907))
 OR EXISTS(SELECT 1 FROM sys.crypt_properties WHERE major_id=@SettingsModule)
 OR NOT EXISTS(SELECT 1 FROM sys.database_principals WHERE principal_id=@SettingsRole AND type='R' AND owning_principal_id=1)
 OR NOT EXISTS(SELECT 1 FROM sys.database_permissions WHERE grantee_principal_id=@SettingsRole AND major_id=@SettingsModule
  AND class=1 AND minor_id=0 AND permission_name='EXECUTE' AND state='G' AND grantor_principal_id=1)
 OR EXISTS(SELECT 1 FROM sys.database_permissions WHERE (grantee_principal_id=@SettingsRole OR class=1 AND major_id=@SettingsModule)
  AND NOT(grantee_principal_id=@SettingsRole AND major_id=@SettingsModule AND class=1 AND minor_id=0
   AND permission_name='EXECUTE' AND state='G' AND grantor_principal_id=1))
 THROW 59832,'Tenant policy Settings module or grant drift.',1;

DECLARE @SettingsMembers table(Id int PRIMARY KEY);
INSERT @SettingsMembers SELECT member_principal_id FROM sys.database_role_members WHERE role_principal_id=@SettingsRole;
IF EXISTS(SELECT 1 FROM @SettingsMembers a JOIN sys.database_principals p ON p.principal_id=a.Id
  WHERE p.type<>'S' OR p.principal_id<=4 OR (CONVERT(int,SERVERPROPERTY('EngineEdition'))=5 AND p.authentication_type<>2))
 OR EXISTS(SELECT 1 FROM sys.database_role_members r JOIN @SettingsMembers a ON a.Id=r.member_principal_id WHERE r.role_principal_id<>@SettingsRole)
 OR EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id=@SettingsRole)
 OR EXISTS(SELECT 1 FROM sys.database_permissions p JOIN @SettingsMembers a ON a.Id=p.grantee_principal_id
  WHERE NOT(p.class=0 AND p.permission_name='CONNECT' AND p.state='G'))
 THROW 59832,'Tenant policy Settings role membership drift.',1;

INSERT @SettingsMembers VALUES(@SettingsRole);
IF EXISTS(SELECT 1 FROM sys.schemas WHERE principal_id IN(SELECT Id FROM @SettingsMembers))
 OR EXISTS(SELECT 1 FROM sys.objects WHERE principal_id IN(SELECT Id FROM @SettingsMembers))
 OR EXISTS(SELECT 1 FROM sys.database_principals WHERE owning_principal_id IN(SELECT Id FROM @SettingsMembers))
 OR EXISTS(SELECT 1 FROM sys.types WHERE is_user_defined=1 AND principal_id IN(SELECT Id FROM @SettingsMembers))
 OR EXISTS(SELECT 1 FROM sys.certificates WHERE principal_id IN(SELECT Id FROM @SettingsMembers))
 OR EXISTS(SELECT 1 FROM sys.asymmetric_keys WHERE principal_id IN(SELECT Id FROM @SettingsMembers))
 OR EXISTS(SELECT 1 FROM sys.assemblies WHERE principal_id IN(SELECT Id FROM @SettingsMembers))
 THROW 59832,'Tenant policy Settings ownership drift.',1;
