SELECT COUNT_BIG(*) AS MissingIdentifierCount FROM dbo.MaterialItems WHERE PublicId IS NULL;
SELECT OBJECT_NAME(p.target_object_id) AS TargetTable,s.is_enabled,p.predicate_type_desc,p.operation_desc
FROM sys.security_predicates p JOIN sys.security_policies s ON s.object_id=p.object_id
WHERE p.target_object_id IN(OBJECT_ID('dbo.MaterialStorageLocations'),OBJECT_ID('dbo.MaterialCustodyEvents'),OBJECT_ID('dbo.MaterialItems'));
SELECT is_disabled FROM sys.triggers WHERE object_id=OBJECT_ID('dbo.MaterialInventoryHistory');

SELECT name AS IndexName,is_unique,is_disabled,filter_definition FROM sys.indexes
WHERE name IN ('UX_Material_Public','UX_Location_Name','IX_Custody_Context','UX_Material_Context','IX_Material_Storage');
SELECT OBJECT_NAME(major_id) AS TargetTable,permission_name,state_desc
FROM sys.database_permissions WHERE grantee_principal_id=DATABASE_PRINCIPAL_ID('shale_runtime')
AND major_id IN (OBJECT_ID('dbo.MaterialStorageLocations'),OBJECT_ID('dbo.MaterialCustodyEvents'));
SELECT COUNT_BIG(*) AS InvalidSnapshotCount FROM dbo.MaterialCustodyEvents
WHERE ISJSON(NewState)<>1 OR (PreviousState IS NOT NULL AND ISJSON(PreviousState)<>1);
SELECT name,is_disabled,is_not_trusted FROM sys.check_constraints
WHERE name IN ('CK_MaterialItems_CustodyStatus','CK_EntityActionAuditLog_EntityType');
