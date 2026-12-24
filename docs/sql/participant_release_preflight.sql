-- PR 2037. Read-only, pre-expansion SQL Server inventory. Run with a GO-aware client.
-- Run first with approved complete visibility and no tenant context, then validate
-- tenant visibility separately. Missing metadata, partial visibility or errors mean STOP.
-- No instance/database selection, context changes, temp objects or dynamic statements.
SELECT DB_NAME() AS DatabaseName, compatibility_level, state_desc, is_read_only,
       TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')) AS ContextTenant,
       IS_MEMBER('db_owner') AS CatalogOwner, IS_MEMBER('ShaleAdmins') AS AdminRole,
       IIF(USER_NAME()='dbo',1,0) AS DboContext,
       HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','VIEW DEFINITION') AS CanInspect,
       HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','BACKUP DATABASE') AS CanBackup
FROM sys.databases WHERE database_id=DB_ID();

SELECT OBJECT_ID('dbo.ParticipantRelease') AS ExistingReleaseCheckpoint;
-- Effective permissions of THIS principal. Catalog additionally checks db_owner and unset tenant.
SELECT permission_name,HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE',permission_name) AS Allowed
FROM (VALUES ('CREATE TABLE'),('CREATE VIEW'),('ALTER ANY SECURITY POLICY'),('VIEW DEFINITION')) v(permission_name);
SELECT HAS_PERMS_BY_NAME('dbo','SCHEMA','ALTER') AS AlterDbo,
       HAS_PERMS_BY_NAME('sec','SCHEMA','ALTER') AS AlterSec,
       HAS_PERMS_BY_NAME('sec.fn_FilterByTenant','OBJECT','REFERENCES') AS ReferencePredicate;
SELECT target, HAS_PERMS_BY_NAME(target,'OBJECT','SELECT') AS CanRead,
       HAS_PERMS_BY_NAME(target,'OBJECT','ALTER') AS CanAlter,
       HAS_PERMS_BY_NAME(target,'OBJECT','REFERENCES') AS CanReference,
       HAS_PERMS_BY_NAME(target,'OBJECT','INSERT') AS CanInsert,
       HAS_PERMS_BY_NAME(target,'OBJECT','UPDATE') AS CanUpdate
FROM (VALUES ('dbo.CaseParties'),
('dbo.CaseTeamMemberRoles'),
('dbo.CaseTeamRoleDefinitions'),
('dbo.CaseTimelineEvents'),
('dbo.CaseUsers'),
('dbo.Cases'),
('dbo.Contacts'),
('dbo.EntityActionAuditLog'),
('dbo.Organizations'),
('dbo.PartyRoles'),
('dbo.PartySides'),
('dbo.Roles'),
('dbo.ShaleClients'),
('dbo.Users')) t(target);

-- Exact comparison with the tested starting schema. Byte lengths, not characters.
-- A difference requires review, not automatic alteration. Id width may be adaptable.
WITH expected(tbl,col,typ,bytes,sc,nullable,ident,hasDefault) AS (
 SELECT * FROM (VALUES
('Contacts','Id','int',4,0,0,1,0),
('Contacts','IsDeleted','bit',1,0,1,0,0),
('Contacts','ShaleClientId','int',4,0,0,0,0),
('Users','id','int',4,0,0,1,0),
('Users','is_attorney','bit',1,0,1,0,0),
('Users','is_admin','bit',1,0,1,0,0),
('Users','is_deleted','bit',1,0,1,0,0),
('Users','IsRemoved','bit',1,0,0,0,1),
('Users','ShaleClientId','int',4,0,1,0,0),
('EntityActionAuditLog','Id','bigint',8,0,0,1,0),
('EntityActionAuditLog','ShaleClientId','int',4,0,0,0,0),
('EntityActionAuditLog','ActorUserId','int',4,0,0,0,0),
('EntityActionAuditLog','EntityType','varchar',64,0,0,0,0),
('EntityActionAuditLog','EntityId','bigint',8,0,0,0,0),
('EntityActionAuditLog','Action','varchar',64,0,0,0,0),
('EntityActionAuditLog','OccurredAt','datetime2',8,7,0,0,1),
('EntityActionAuditLog','ParentEntityType','varchar',64,0,1,0,0),
('EntityActionAuditLog','ParentEntityId','bigint',8,0,1,0,0),
('EntityActionAuditLog','CorrelationId','uniqueidentifier',16,0,1,0,0),
('EntityActionAuditLog','Source','varchar',64,0,1,0,0),
('EntityActionAuditLog','Metadata','nvarchar',2000,0,1,0,0),
('Organizations','Id','int',4,0,0,1,0),
('Organizations','ShaleClientId','int',4,0,0,0,0),
('Organizations','IsDeleted','bit',1,0,0,0,1),
('PartyRoles','Id','int',4,0,0,1,0),
('PartyRoles','Name','nvarchar',200,0,0,0,0),
('PartyRoles','Description','nvarchar',510,0,1,0,0),
('PartyRoles','IsActive','bit',1,0,0,0,1),
('PartyRoles','CreatedAt','datetime2',8,7,0,0,1),
('PartyRoles','UpdatedAt','datetime2',8,7,0,0,1),
('PartyRoles','ShaleClientId','int',4,0,1,0,0),
('PartyRoles','SystemKey','nvarchar',128,0,1,0,0),
('PartySides','Id','bigint',8,0,0,1,0),
('PartySides','ShaleClientId','int',4,0,1,0,0),
('PartySides','Name','nvarchar',256,0,0,0,0),
('PartySides','SystemKey','nvarchar',128,0,1,0,0),
('PartySides','CreatedAt','datetime2',8,7,1,0,1),
('PartySides','UpdatedAt','datetime2',8,7,1,0,1),
('Roles','Id','int',4,0,0,1,0),
('Roles','IsActive','bit',1,0,0,0,1),
('Roles','ShaleClientId','int',4,0,0,0,1),
('ShaleClients','Id','int',4,0,0,1,0),
('CaseParties','Id','int',4,0,0,1,0),
('CaseParties','CaseId','int',4,0,0,0,0),
('CaseParties','ContactId','int',4,0,1,0,0),
('CaseParties','OrganizationId','int',4,0,1,0,0),
('CaseParties','PartyRoleId','int',4,0,0,0,0),
('CaseParties','Side','nvarchar',40,0,1,0,0),
('CaseParties','IsPrimary','bit',1,0,0,0,1),
('CaseParties','Notes','nvarchar',-1,0,1,0,0),
('CaseParties','CreatedAt','datetime2',8,7,0,0,1),
('CaseParties','UpdatedAt','datetime2',8,7,0,0,1),
('CaseParties','RowVer','timestamp',8,0,0,0,0),
('Cases','Id','int',4,0,0,1,0),
('Cases','IsDeleted','bit',1,0,0,0,0),
('Cases','UpdatedAt','datetime2',8,7,0,0,0),
('Cases','ShaleClientId','int',4,0,0,0,0),
('CaseTeamMemberRoles','Id','bigint',8,0,0,1,0),
('CaseTeamMemberRoles','ShaleClientId','int',4,0,0,0,0),
('CaseTeamMemberRoles','CaseId','int',4,0,0,0,0),
('CaseTeamMemberRoles','CaseUserId','int',4,0,0,0,0),
('CaseTeamMemberRoles','CaseTeamRoleDefinitionId','int',4,0,0,0,0),
('CaseTeamMemberRoles','RoleDefinitionTenantKey','int',4,0,0,0,0),
('CaseTeamMemberRoles','IsDeleted','bit',1,0,0,0,1),
('CaseTeamMemberRoles','CreatedAt','datetime2',8,7,0,0,1),
('CaseTeamMemberRoles','CreatedByUserId','int',4,0,1,0,0),
('CaseTeamMemberRoles','UpdatedAt','datetime2',8,7,1,0,0),
('CaseTeamMemberRoles','UpdatedByUserId','int',4,0,1,0,0),
('CaseTeamMemberRoles','DeletedAt','datetime2',8,7,1,0,0),
('CaseTeamMemberRoles','DeletedByUserId','int',4,0,1,0,0),
('CaseTeamMemberRoles','RowVer','timestamp',8,0,0,0,0),
('CaseTeamRoleDefinitions','Id','int',4,0,0,1,0),
('CaseTeamRoleDefinitions','ShaleClientId','int',4,0,1,0,0),
('CaseTeamRoleDefinitions','SystemKey','varchar',64,0,1,0,0),
('CaseTeamRoleDefinitions','LegacyRoleId','int',4,0,1,0,0),
('CaseTeamRoleDefinitions','Name','nvarchar',400,0,0,0,0),
('CaseTeamRoleDefinitions','Description','nvarchar',1020,0,1,0,0),
('CaseTeamRoleDefinitions','Color','nvarchar',40,0,0,0,1),
('CaseTeamRoleDefinitions','SortOrder','int',4,0,0,0,1),
('CaseTeamRoleDefinitions','IsActive','bit',1,0,0,0,1),
('CaseTeamRoleDefinitions','IsDeleted','bit',1,0,0,0,1),
('CaseTeamRoleDefinitions','IsProtected','bit',1,0,0,0,1),
('CaseTeamRoleDefinitions','CreatedAt','datetime2',8,7,0,0,1),
('CaseTeamRoleDefinitions','CreatedByUserId','int',4,0,1,0,0),
('CaseTeamRoleDefinitions','UpdatedAt','datetime2',8,7,1,0,0),
('CaseTeamRoleDefinitions','UpdatedByUserId','int',4,0,1,0,0),
('CaseTeamRoleDefinitions','DeletedAt','datetime2',8,7,1,0,0),
('CaseTeamRoleDefinitions','DeletedByUserId','int',4,0,1,0,0),
('CaseTeamRoleDefinitions','RowVer','timestamp',8,0,0,0,0),
('CaseTeamRoleDefinitions','TenantKey','int',4,0,0,0,0),
('CaseTimelineEvents','Id','bigint',8,0,0,1,0),
('CaseTimelineEvents','CaseId','int',4,0,0,0,0),
('CaseTimelineEvents','ShaleClientId','int',4,0,0,0,0),
('CaseTimelineEvents','EventType','varchar',50,0,0,0,0),
('CaseTimelineEvents','OccurredAt','datetime2',8,7,0,0,1),
('CaseTimelineEvents','ActorUserId','int',4,0,1,0,0),
('CaseTimelineEvents','Title','nvarchar',400,0,0,0,0),
('CaseTimelineEvents','Body','nvarchar',-1,0,1,0,0),
('CaseUsers','Id','int',4,0,0,1,0),
('CaseUsers','CaseId','int',4,0,0,0,0),
('CaseUsers','UserId','int',4,0,0,0,0),
('CaseUsers','RoleId','int',4,0,1,0,0),
('CaseUsers','IsPrimary','bit',1,0,0,0,0),
('CaseUsers','Notes','nvarchar',2000,0,1,0,0),
('CaseUsers','CreatedAt','datetime2',7,3,0,0,1),
('CaseUsers','UpdatedAt','datetime2',7,3,0,0,1),
('CaseUsers','ShaleClientId','int',4,0,0,0,1),
('CaseUsers','RowVer','timestamp',8,0,0,0,0)
 ) v(tbl,col,typ,bytes,sc,nullable,ident,hasDefault)
)
SELECT e.*,TYPE_NAME(c.system_type_id) AS actualType,c.max_length,c.scale,c.is_nullable,c.is_identity,
       c.is_computed, IIF(c.default_object_id>0,1,0) AS actualDefault,
       CASE WHEN c.column_id IS NULL THEN 'MISSING'
            WHEN c.is_computed<>IIF(e.tbl='CaseTeamRoleDefinitions' AND e.col='TenantKey',1,0) OR TYPE_NAME(c.system_type_id)<>typ OR c.max_length<>bytes OR c.scale<>sc
              OR c.is_nullable<>nullable OR c.is_identity<>ident OR IIF(c.default_object_id>0,1,0)<>hasDefault
            THEN 'REVIEW' ELSE 'MATCH' END AS Comparison
FROM expected e LEFT JOIN sys.columns c ON c.object_id=OBJECT_ID(N'dbo.'+e.tbl,'U') AND c.name=e.col
ORDER BY Comparison DESC,tbl,col;

-- Any pre-existing expansion artifact requires phase verification before a rerun.
SELECT OBJECT_NAME(c.object_id) AS TableName,c.name,TYPE_NAME(c.system_type_id) AS TypeName,c.max_length,
       c.is_nullable,c.is_computed,c.default_object_id
FROM sys.columns c WHERE OBJECT_SCHEMA_NAME(c.object_id)='dbo' AND
 (OBJECT_NAME(c.object_id) IN ('CasePartyAssignments','CasePartyHistory','ActiveCaseUsers','ActiveCaseParties','EffectiveCasePartyRoles')
 OR (OBJECT_NAME(c.object_id) IN ('CaseUsers','CaseParties','PartySides','PartyRoles') AND
 (c.name LIKE 'Participant%' OR c.name IN ('TeamRemovedAt','TeamRemovedByUserId','DefaultSideId','DefaultSideScope',
 'RemovedAtUtc','RemovedByUserId','ParticipationVersion','AllowsContact','AllowsOrganization','SuggestedSideKey'))));
SELECT name,type_desc FROM sys.objects WHERE schema_id=SCHEMA_ID('dbo') AND name IN
 ('ActiveCaseUsers','ActiveCaseParties','EffectiveCasePartyRoles','CasePartyAssignments','CasePartyHistory',
 'CK_CaseUsers_Removal','CK_PartyRoles_Applicable','FK_Participation_Case','FK_Participation_Default');

-- All trigger events, including disabled and INSTEAD OF. Review against build/sql-output/inventory.md.
SELECT OBJECT_SCHEMA_NAME(t.parent_id) AS TargetSchema,OBJECT_NAME(t.parent_id) AS TargetTable,t.name,
       t.is_disabled,t.is_instead_of_trigger,e.type_desc,
       CASE WHEN t.is_disabled=0 AND
         ((OBJECT_NAME(t.parent_id) IN ('CaseUsers','CaseTeamMemberRoles') AND e.type_desc='INSERT')
           OR (OBJECT_NAME(t.parent_id) IN ('CaseParties','CasePartyAssignments','PartyRoles','PartySides')
                AND e.type_desc IN ('INSERT','UPDATE'))) THEN 'REVIEW DIRECT OUTPUT / 334' END AS Risk
FROM sys.triggers t LEFT JOIN sys.trigger_events e ON e.object_id=t.object_id
WHERE t.is_ms_shipped=0 ORDER BY TargetTable,t.name,e.type_desc;

SELECT SCHEMA_NAME(s.schema_id) AS PolicySchema,s.name,s.is_enabled,s.is_schema_bound,
       OBJECT_SCHEMA_NAME(p.target_object_id) AS TargetSchema,OBJECT_NAME(p.target_object_id) AS TargetTable,
       p.predicate_type_desc,p.operation_desc,
 LTRIM(LEFT(REPLACE(p.predicate_definition,'(',' '),NULLIF(CHARINDEX('(',p.predicate_definition,2),0)-1)) AS PredicateFunction,
 CASE WHEN p.predicate_definition LIKE '%fn_FilterByTenant%' THEN 1 ELSE 0 END AS UsesTenantFunction,p.security_predicate_id
FROM sys.security_policies s LEFT JOIN sys.security_predicates p ON s.object_id=p.object_id ORDER BY s.name,TargetTable;
SELECT (SELECT COUNT(*) FROM sys.security_policies WHERE name='TenantFilter' AND is_enabled=1) AS TenantFilterCount,
 OBJECT_ID('sec.fn_FilterByTenant','IF') AS RequiredFunction,
 (SELECT COUNT(*) FROM sys.security_predicates p JOIN sys.security_policies s ON s.object_id=p.object_id
 WHERE p.target_object_id=OBJECT_ID('dbo.CaseUsers') AND p.predicate_type_desc='FILTER'
 AND p.predicate_definition LIKE '%fn_FilterByTenant%' AND s.is_enabled=1) AS CaseUsersFilters,
 (SELECT COUNT(*) FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID('dbo.EntityActionAuditLog')
 AND name='CK_EntityActionAuditLog_EntityType' AND definition LIKE '%''CASE_TEAM_MEMBER_ROLE''%'
 AND is_disabled=0 AND is_not_trusted=0) AS AuditPredecessor;
SELECT OBJECT_NAME(parent_object_id) AS TableName,name,is_disabled,is_not_trusted,object_id AS ConstraintId FROM sys.check_constraints
WHERE parent_object_id IN (OBJECT_ID('dbo.CaseParties'),OBJECT_ID('dbo.EntityActionAuditLog'),OBJECT_ID('dbo.CaseTeamMemberRoles'))
 OR is_disabled=1 OR is_not_trusted=1;
SELECT OBJECT_NAME(parent_object_id) AS TableName,name,is_disabled,is_not_trusted,OBJECT_NAME(referenced_object_id) AS ParentTable
FROM sys.foreign_keys WHERE referenced_object_id IN (OBJECT_ID('dbo.CaseParties'),OBJECT_ID('dbo.CaseUsers'))
 OR is_disabled=1 OR is_not_trusted=1;
-- Require an unfiltered unique Cases(Id,ShaleClientId) key, review filtered uniqueness and alterations.
SELECT OBJECT_NAME(i.object_id) AS TableName,i.name,i.is_unique,i.is_disabled,i.has_filter,
       k.key_ordinal,k.is_included_column,c.name AS ColumnName
FROM sys.indexes i JOIN sys.index_columns k ON k.object_id=i.object_id AND k.index_id=i.index_id
JOIN sys.columns c ON c.object_id=k.object_id AND c.column_id=k.column_id
WHERE i.object_id IN (OBJECT_ID('dbo.Cases'),OBJECT_ID('dbo.CaseUsers'),OBJECT_ID('dbo.CaseTeamMemberRoles'),
 OBJECT_ID('dbo.PartyRoles'),OBJECT_ID('dbo.PartySides'),OBJECT_ID('dbo.CaseParties'))
ORDER BY TableName,i.name,k.key_ordinal;
SELECT OBJECT_SCHEMA_NAME(referencing_id) AS DependentSchema,OBJECT_NAME(referencing_id) AS DependentObject,
 referenced_entity_name,is_schema_bound_reference FROM sys.sql_expression_dependencies
WHERE referenced_id IN (OBJECT_ID('dbo.CaseParties'),OBJECT_ID('dbo.CaseUsers'),OBJECT_ID('dbo.PartyRoles'),OBJECT_ID('dbo.PartySides'))
 AND is_schema_bound_reference=1;
GO
-- Explicit stop conditions for expansion and required compatibility identities.
SELECT 'Missing unfiltered unique Cases(Id,ShaleClientId) key' AS Blocker
WHERE NOT EXISTS (
 SELECT 1 FROM sys.indexes i WHERE i.object_id=OBJECT_ID('dbo.Cases') AND i.is_unique=1
 AND i.has_filter=0 AND i.is_disabled=0 AND i.is_hypothetical=0
 AND INDEX_COL('dbo.Cases',i.index_id,1)='Id' AND INDEX_COL('dbo.Cases',i.index_id,2)='ShaleClientId'
 AND INDEX_COL('dbo.Cases',i.index_id,3) IS NULL);
SELECT n.tbl,c.name AS AdditionalRequiredInsertColumn
FROM (VALUES ('PartyRoles'),('PartySides'),('CaseTeamMemberRoles'),('CaseUsers'),('CaseParties')) n(tbl)
JOIN sys.columns c ON c.object_id=OBJECT_ID('dbo.'+n.tbl)
WHERE c.is_nullable=0 AND c.is_identity=0 AND c.is_computed=0 AND c.default_object_id=0
 AND c.generated_always_type=0 AND c.system_type_id<>189
 AND NOT ((n.tbl IN ('PartyRoles','PartySides') AND c.name IN ('ShaleClientId','Name','SystemKey'))
 OR (n.tbl='CaseTeamMemberRoles' AND c.name IN ('ShaleClientId','CaseId','CaseUserId','CaseTeamRoleDefinitionId','RoleDefinitionTenantKey'))
 OR (n.tbl='CaseUsers' AND c.name IN ('ShaleClientId','CaseId','UserId','RoleId','IsPrimary','Notes','CreatedAt','UpdatedAt'))
 OR (n.tbl='CaseParties' AND c.name IN ('CaseId','ContactId','OrganizationId','PartyRoleId','Side','IsPrimary','Notes','CreatedAt','UpdatedAt')));
SELECT k.RoleId,k.SystemKey,r.IsActive AS LegacyActive,d.Id AS DefinitionId,d.IsActive AS DefinitionActive,
 d.LegacyRoleId,d.IsProtected,d.IsDeleted
FROM (VALUES(4,'responsible_attorney'),(7,'attorney'),(11,'legal_assistant')) k(RoleId,SystemKey)
LEFT JOIN dbo.Roles r ON r.Id=k.RoleId
LEFT JOIN dbo.CaseTeamRoleDefinitions d ON d.SystemKey=k.SystemKey AND d.ShaleClientId IS NULL;
SELECT m.ShaleClientId,m.CaseId,m.Id AS MembershipId,MIN(d.Id) AS DefinitionId,COUNT_BIG(*) AS ActiveLinks
FROM dbo.CaseTeamMemberRoles a JOIN dbo.CaseUsers m ON m.Id=a.CaseUserId AND m.ShaleClientId=a.ShaleClientId
JOIN dbo.CaseTeamRoleDefinitions d ON d.Id=a.CaseTeamRoleDefinitionId
WHERE a.IsDeleted=0 AND d.SystemKey IS NOT NULL
GROUP BY m.ShaleClientId,m.CaseId,m.Id,d.SystemKey HAVING COUNT_BIG(*)>1;
-- 'party' and 'counsel' are consumed by compatibility paths but not created by this seed.
SELECT sc.Id AS TenantId,k.SystemKey AS MissingLegacyKey FROM dbo.ShaleClients sc
CROSS JOIN (VALUES('party'),('counsel')) k(SystemKey) WHERE NOT EXISTS (
 SELECT 1 FROM dbo.PartyRoles r WHERE r.SystemKey=k.SystemKey AND (r.ShaleClientId=sc.Id OR r.ShaleClientId IS NULL));
SELECT p.ShaleClientId,p.Id AS DefinitionId,COUNT_BIG(cp.Id) AS ReferencedRows
FROM dbo.PartyRoles p LEFT JOIN dbo.CaseParties cp ON cp.PartyRoleId=p.Id
WHERE p.IsActive=0 GROUP BY p.ShaleClientId,p.Id;
-- Null scope is global. A non-null zero scope collapses into global ownership.
SELECT 'role' AS Catalog,Id FROM dbo.PartyRoles WHERE ShaleClientId<=0
UNION ALL SELECT 'side',Id FROM dbo.PartySides WHERE ShaleClientId<=0;

-- Complete visibility must be independently confirmed. RLS may suppress rows silently.
SELECT sc.Id AS TenantId,
 (SELECT COUNT_BIG(*) FROM dbo.Cases c WHERE c.ShaleClientId=sc.Id) AS CasesVisible,
 (SELECT COUNT_BIG(*) FROM dbo.CaseUsers m WHERE m.ShaleClientId=sc.Id) AS MembershipsVisible,
 (SELECT COUNT_BIG(*) FROM dbo.CaseParties p JOIN dbo.Cases c ON c.Id=p.CaseId WHERE c.ShaleClientId=sc.Id) AS AssociationsVisible,
 (SELECT COUNT_BIG(*) FROM dbo.CaseTeamMemberRoles a WHERE a.ShaleClientId=sc.Id) AS RoleLinksVisible,
 (SELECT COUNT_BIG(*) FROM dbo.Contacts d WHERE d.ShaleClientId=sc.Id) AS ContactsVisible,
 (SELECT COUNT_BIG(*) FROM dbo.Organizations d WHERE d.ShaleClientId=sc.Id) AS OrganizationsVisible,
 (SELECT COUNT_BIG(*) FROM dbo.Users u WHERE u.ShaleClientId=sc.Id) AS UsersVisible,
 (SELECT COUNT_BIG(*) FROM dbo.CaseTeamRoleDefinitions d WHERE d.ShaleClientId=sc.Id OR d.ShaleClientId IS NULL) AS TeamDefinitionsVisible,
 (SELECT COUNT_BIG(*) FROM dbo.PartyRoles d WHERE d.ShaleClientId=sc.Id OR d.ShaleClientId IS NULL) AS RolesVisible,
 (SELECT COUNT_BIG(*) FROM dbo.PartySides d WHERE d.ShaleClientId=sc.Id OR d.ShaleClientId IS NULL) AS SidesVisible
FROM dbo.ShaleClients sc ORDER BY sc.Id;
SELECT Id,ShaleClientId,IsActive FROM dbo.Roles WHERE Id IN(4,7,11);
SELECT Id,ShaleClientId,CASE WHEN SystemKey IN ('attorney','responsible_attorney','legal_assistant') THEN SystemKey END AS SystemKey,LegacyRoleId,IsActive,IsDeleted,IsProtected
FROM dbo.CaseTeamRoleDefinitions ORDER BY ShaleClientId,Id;
-- Include inactive cases. The new team uniqueness constraint covers them too.
SELECT ShaleClientId,CaseId,UserId,COUNT_BIG(*) AS MembershipCount,MIN(Id) AS FirstId,MAX(Id) AS LastId,
 SUM(CASE WHEN IsPrimary=1 AND RoleId IN (4,11) THEN 1 ELSE 0 END) AS DedicatedSeats
FROM dbo.CaseUsers GROUP BY ShaleClientId,CaseId,UserId HAVING COUNT_BIG(*)>1;
SELECT ShaleClientId,CaseId,RoleId,COUNT_BIG(*) AS PrimaryCount FROM dbo.CaseUsers
WHERE IsPrimary=1 GROUP BY ShaleClientId,CaseId,RoleId HAVING COUNT_BIG(*)>1 OR RoleId IS NULL;
SELECT m.ShaleClientId,m.CaseId,m.Id AS MembershipId,m.RoleId,m.IsPrimary
FROM dbo.CaseUsers m LEFT JOIN dbo.Cases c ON c.Id=m.CaseId AND c.ShaleClientId=m.ShaleClientId
LEFT JOIN dbo.Users u ON u.Id=m.UserId AND u.ShaleClientId=m.ShaleClientId
WHERE c.Id IS NULL OR u.Id IS NULL OR (m.IsPrimary=1 AND (u.is_deleted=1 OR u.IsRemoved=1 OR (m.RoleId=4 AND ISNULL(u.is_attorney,0)=0)));
SELECT ShaleClientId,MIN(Id) AS FirstDefinitionId,COUNT_BIG(*) AS DuplicateDefinitions FROM dbo.CaseTeamRoleDefinitions
WHERE IsDeleted=0 AND SystemKey IS NOT NULL GROUP BY ShaleClientId,SystemKey HAVING COUNT_BIG(*)>1;
WITH required AS (
 SELECT m.ShaleClientId,m.CaseId,m.Id AS MembershipId,k.SemanticKey,d.Id AS DefinitionId,d.IsActive,
        c.IsDeleted AS CaseDeleted
 FROM dbo.CaseUsers m JOIN dbo.Cases c ON c.Id=m.CaseId AND c.ShaleClientId=m.ShaleClientId
 JOIN (VALUES(4,'attorney'),(4,'responsible_attorney'),(11,'legal_assistant')) k(RoleId,SemanticKey) ON k.RoleId=m.RoleId
 OUTER APPLY(SELECT TOP(1) r.Id,r.IsActive FROM dbo.CaseTeamRoleDefinitions r
 WHERE r.SystemKey=k.SemanticKey AND r.IsDeleted=0 AND (r.ShaleClientId=m.ShaleClientId OR r.ShaleClientId IS NULL)
 ORDER BY r.ShaleClientId DESC,r.Id) d WHERE m.IsPrimary=1
)
SELECT r.*,CASE WHEN CaseDeleted=1 THEN 'DEFERRED CASE' WHEN ISNULL(IsActive,0)=0 THEN 'MISSING OR INACTIVE' ELSE 'RECONCILE' END AS Finding
FROM required r WHERE NOT EXISTS (SELECT 1 FROM dbo.CaseTeamMemberRoles a JOIN dbo.CaseTeamRoleDefinitions d
 ON d.Id=a.CaseTeamRoleDefinitionId WHERE a.ShaleClientId=r.ShaleClientId AND a.CaseId=r.CaseId
 AND a.CaseUserId=r.MembershipId AND a.IsDeleted=0 AND d.IsDeleted=0 AND d.IsActive=1 AND d.SystemKey=r.SemanticKey
 AND (d.ShaleClientId=a.ShaleClientId OR d.ShaleClientId IS NULL));
SELECT a.ShaleClientId,a.CaseId,a.Id AS AssignmentId,a.CaseTeamRoleDefinitionId FROM dbo.CaseTeamMemberRoles a
LEFT JOIN dbo.CaseUsers m ON m.Id=a.CaseUserId AND m.ShaleClientId=a.ShaleClientId AND m.CaseId=a.CaseId
LEFT JOIN dbo.CaseTeamRoleDefinitions d ON d.Id=a.CaseTeamRoleDefinitionId AND (d.ShaleClientId=a.ShaleClientId OR d.ShaleClientId IS NULL)
WHERE a.IsDeleted=0 AND (m.Id IS NULL OR d.Id IS NULL OR d.IsDeleted=1 OR d.IsActive=0
 OR (d.SystemKey='responsible_attorney' AND (ISNULL(m.RoleId,0)<>4 OR m.IsPrimary=0)));

-- Same key and label pairs as participant_catalog.sql. Do not output custom labels or notes.
WITH seed(kind,semanticKey,label) AS (SELECT * FROM (VALUES
('role',N'client',N'Client'),
('role',N'caller',N'Caller'),
('role',N'plaintiff',N'Plaintiff'),
('role',N'defendant',N'Defendant'),
('role',N'potential_defendant',N'Potential Defendant'),
('role',N'decedent',N'Decedent'),
('role',N'personal_representative',N'Personal Representative'),
('role',N'guardian',N'Guardian'),
('role',N'power_of_attorney',N'Power of Attorney'),
('role',N'family_member',N'Family Member'),
('role',N'beneficiary',N'Beneficiary'),
('role',N'witness',N'Witness'),
('role',N'expert',N'Expert'),
('role',N'treating_provider',N'Treating Provider'),
('role',N'medical_facility',N'Medical Facility'),
('role',N'records_custodian',N'Records Custodian'),
('role',N'attorney',N'Attorney'),
('role',N'law_firm',N'Law Firm'),
('role',N'referring_attorney',N'Referring Attorney'),
('role',N'referring_firm',N'Referring Firm'),
('role',N'co_counsel',N'Co-Counsel'),
('role',N'insurance_carrier',N'Insurance Carrier'),
('role',N'insurance_adjuster',N'Insurance Adjuster'),
('role',N'employer',N'Employer'),
('role',N'judge',N'Judge'),
('role',N'court',N'Court'),
('role',N'mediator',N'Mediator'),
('role',N'arbitrator',N'Arbitrator'),
('role',N'lienholder',N'Lienholder'),
('role',N'investigator',N'Investigator'),
('role',N'other',N'Other'),
('side',N'represented',N'Represented'),
('side',N'opposing',N'Opposing'),
('side',N'neutral',N'Neutral'),
('side',N'unspecified',N'Unspecified')
 ) s(kind,semanticKey,label)),
defs AS (
 SELECT 'role' AS kind,Id,ShaleClientId,SystemKey,Name,IsActive FROM dbo.PartyRoles
 UNION ALL SELECT 'side',Id,ShaleClientId,SystemKey,Name,CONVERT(bit,NULL) FROM dbo.PartySides
), indexed AS (
 SELECT *,COUNT_BIG(*) OVER(PARTITION BY kind,ShaleClientId,SystemKey) AS sameKey,
 COUNT_BIG(*) OVER(PARTITION BY kind,ShaleClientId,LOWER(LTRIM(RTRIM(SystemKey)))) AS normalizedCount
 FROM defs
)
SELECT d.kind,d.Id,d.ShaleClientId,
 CASE WHEN EXISTS (SELECT 1 FROM seed k WHERE k.kind=d.kind AND k.semanticKey=d.SystemKey)
  OR d.SystemKey IN ('party','counsel','caller') THEN d.SystemKey END AS SystemKey,d.IsActive,s.semanticKey AS LabelMatches,
 CASE WHEN d.SystemKey IS NOT NULL AND sameKey>1 THEN 'BLOCK duplicate key'
 WHEN s.semanticKey IS NOT NULL AND ISNULL(d.SystemKey,'')<>s.semanticKey THEN 'BLOCK label collision'
 WHEN NULLIF(LTRIM(RTRIM(d.SystemKey)),'') IS NULL THEN 'REVIEW missing key'
 WHEN normalizedCount>1 THEN 'REVIEW normalized collision'
 WHEN NOT EXISTS(SELECT 1 FROM seed k WHERE k.kind=d.kind AND k.semanticKey=d.SystemKey) THEN 'REVIEW legacy or custom'
 WHEN d.IsActive=0 THEN 'REVIEW inactive' ELSE 'MATCH' END AS Finding
FROM indexed d LEFT JOIN seed s ON s.kind=d.kind AND s.label=d.Name ORDER BY d.kind,d.ShaleClientId,d.Id;
-- Detect ambiguous groups independently of the other review reasons. No entity names.
WITH legacy AS (
 SELECT p.Id,p.CaseId,p.ContactId,p.OrganizationId,p.PartyRoleId,p.Side,p.IsPrimary,
 COUNT_BIG(*) OVER(PARTITION BY p.CaseId,p.ContactId,p.OrganizationId) AS SameIdentity,
 SUM(CASE WHEN p.IsPrimary=1 THEN 1 ELSE 0 END) OVER(PARTITION BY p.CaseId,p.PartyRoleId,p.Side) AS PrimaryFlags
 FROM dbo.CaseParties p
)
SELECT c.ShaleClientId,p.CaseId,p.Id AS AssociationId,p.PartyRoleId,p.SameIdentity,p.PrimaryFlags,p.IsPrimary,
 f.Finding
FROM legacy p LEFT JOIN dbo.Cases c ON c.Id=p.CaseId
LEFT JOIN dbo.Contacts ct ON ct.Id=p.ContactId AND ct.ShaleClientId=c.ShaleClientId
LEFT JOIN dbo.Organizations o ON o.Id=p.OrganizationId AND o.ShaleClientId=c.ShaleClientId
LEFT JOIN dbo.PartyRoles r ON r.Id=p.PartyRoleId AND (r.ShaleClientId=c.ShaleClientId OR r.ShaleClientId IS NULL)
CROSS APPLY(VALUES(LOWER(LTRIM(RTRIM(ISNULL(p.Side,'')))))) t(sideKey)
CROSS APPLY(VALUES
 ('duplicate typed identity',IIF(p.SameIdentity>1,1,0)),
 ('conflicting external flags',IIF(p.PrimaryFlags>1 AND p.IsPrimary=1,1,0)),
 ('missing case',IIF(c.Id IS NULL,1,0)),('deferred deleted case',IIF(c.IsDeleted=1,1,0)),
 ('invalid identity',IIF((p.ContactId IS NULL AND p.OrganizationId IS NULL) OR (p.ContactId IS NOT NULL AND p.OrganizationId IS NOT NULL),1,0)),
 ('missing or foreign entity',IIF((p.ContactId IS NOT NULL AND ct.Id IS NULL) OR (p.OrganizationId IS NOT NULL AND o.Id IS NULL),1,0)),
 ('inactive entity',IIF(ct.IsDeleted=1 OR o.IsDeleted=1,1,0)),
 ('missing or foreign role',IIF(r.Id IS NULL OR r.Name IS NULL,1,0)),
 ('inactive or unkeyed role',IIF(r.IsActive=0 OR NULLIF(LTRIM(RTRIM(r.SystemKey)),'') IS NULL,1,0)),
 ('blank side becomes unspecified',IIF(t.sideKey='',1,0))
) f(Finding,flag)
WHERE f.flag=1
UNION ALL
SELECT c.ShaleClientId,p.CaseId,p.Id,p.PartyRoleId,p.SameIdentity,p.PrimaryFlags,p.IsPrimary,'unknown side'
FROM legacy p JOIN dbo.Cases c ON c.Id=p.CaseId
WHERE LOWER(LTRIM(RTRIM(ISNULL(p.Side,'')))) NOT IN ('','represented','neutral','opposing','unspecified')
 AND NOT EXISTS(SELECT 1 FROM dbo.PartySides d WHERE (d.ShaleClientId=c.ShaleClientId OR d.ShaleClientId IS NULL)
 AND d.SystemKey=LOWER(LTRIM(RTRIM(p.Side))));

-- Report database-scoped IDs, never principal names, login SIDs or credential material.
-- A shared identity group indicates the same non-null SID in this database.
SELECT p.principal_id AS PrincipalId,p.type_desc,p.authentication_type_desc,
 CASE WHEN p.type='R' THEN p.name END AS DatabaseRole,
 CASE WHEN p.sid IS NOT NULL AND p.type<>'R' THEN
  (SELECT MIN(q.principal_id) FROM sys.database_principals q WHERE q.sid=p.sid AND q.type<>'R') END AS IdentityGroup,
 p.is_fixed_role,p.owning_principal_id
FROM sys.database_principals p ORDER BY p.principal_id;
SELECT m.member_principal_id AS MemberId,m.role_principal_id AS RoleId,r.name AS DatabaseRole
FROM sys.database_role_members m JOIN sys.database_principals r ON m.role_principal_id=r.principal_id
ORDER BY MemberId,RoleId;
-- Direct grants and denies. Include column permissions, impersonation and schema rights.
SELECT grantee_principal_id AS PrincipalId,class_desc,major_id,minor_id,permission_name,state_desc,
 CASE WHEN class=1 THEN OBJECT_SCHEMA_NAME(major_id) WHEN class=3 THEN SCHEMA_NAME(major_id) END AS TargetSchema,
 CASE WHEN class=1 THEN OBJECT_NAME(major_id) END AS TargetObject
FROM sys.database_permissions
WHERE class IN(0,1,3,4) AND (class<>1 OR major_id>0)
ORDER BY PrincipalId,class,major_id,minor_id,permission_name;
SELECT schema_id, name AS SchemaName,principal_id AS OwnerId FROM sys.schemas WHERE schema_id<16384;
-- A missing policy is visible even when sys.security_predicates returns no row for the table.
SELECT v.tbl,OBJECT_ID('dbo.'+v.tbl,'U') AS TableId,
 COUNT(CASE WHEN s.is_enabled=1 AND p.predicate_type_desc='FILTER' THEN 1 END) AS EnabledFilters,
 COUNT(CASE WHEN s.is_enabled=1 AND p.operation_desc='AFTER INSERT' THEN 1 END) AS InsertBlocks,
 COUNT(CASE WHEN s.is_enabled=1 AND p.operation_desc='AFTER UPDATE' THEN 1 END) AS UpdateBlocks
FROM (VALUES ('Cases'),('CaseUsers'),('CaseParties'),('Contacts'),('Organizations'),('Users'),
 ('CaseTeamMemberRoles'),('CaseTeamRoleDefinitions'),('PartyRoles'),('PartySides'),('EntityActionAuditLog')) v(tbl)
LEFT JOIN sys.security_predicates p ON p.target_object_id=OBJECT_ID('dbo.'+v.tbl)
LEFT JOIN sys.security_policies s ON p.object_id=s.object_id
GROUP BY v.tbl;
-- Pre-expansion history consists of dormant associations and deleted role links.
-- Absence of CasePartyHistory here does not imply zero historical identities.
WITH h AS (
 SELECT c.ShaleClientId,p.CaseId,p.Id AS AssociationId,p.PartyRoleId,
 ISNULL(c.IsDeleted,0) AS DeletedCase,
 CASE WHEN ct.IsDeleted=1 OR o.IsDeleted=1 THEN 1 ELSE 0 END AS ArchivedDirectory,
 COUNT_BIG(*) OVER(PARTITION BY p.CaseId,p.ContactId,p.OrganizationId) AS IdentityRows
 FROM dbo.CaseParties p JOIN dbo.Cases c ON c.Id=p.CaseId
 LEFT JOIN dbo.Contacts ct ON ct.Id=p.ContactId AND ct.ShaleClientId=c.ShaleClientId
 LEFT JOIN dbo.Organizations o ON o.Id=p.OrganizationId AND o.ShaleClientId=c.ShaleClientId
)
SELECT * FROM h WHERE DeletedCase=1 OR ArchivedDirectory=1;
SELECT a.ShaleClientId,a.CaseId,a.CaseUserId,a.CaseTeamRoleDefinitionId,
 COUNT_BIG(*) AS Versions,COUNT_BIG(CASE WHEN a.IsDeleted=1 THEN 1 END) AS HistoricalLinks,
 COUNT_BIG(CASE WHEN a.IsDeleted=0 THEN 1 END) AS CurrentLinks
FROM dbo.CaseTeamMemberRoles a
GROUP BY a.ShaleClientId,a.CaseId,a.CaseUserId,a.CaseTeamRoleDefinitionId
HAVING COUNT_BIG(CASE WHEN a.IsDeleted=1 THEN 1 END)>0;
SELECT c.ShaleClientId,p.PartyRoleId,COUNT_BIG(*) AS AssociationCount,
 COUNT_BIG(CASE WHEN c.IsDeleted=1 THEN 1 END) AS DeferredCasesRows,
 COUNT_BIG(CASE WHEN p.IsPrimary=1 THEN 1 END) AS PrimaryRows
FROM dbo.CaseParties p LEFT JOIN dbo.Cases c ON c.Id=p.CaseId
GROUP BY c.ShaleClientId,p.PartyRoleId;
