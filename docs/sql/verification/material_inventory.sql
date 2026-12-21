SELECT COUNT_BIG(*) AS MissingIdentifierCount FROM dbo.MaterialItems WHERE PublicId IS NULL;
SELECT OBJECT_NAME(p.target_object_id) AS TargetTable,s.is_enabled,p.predicate_type_desc,p.operation_desc
FROM sys.security_predicates p JOIN sys.security_policies s ON s.object_id=p.object_id
WHERE p.target_object_id IN(OBJECT_ID('dbo.MaterialStorageLocations'),OBJECT_ID('dbo.MaterialCustodyEvents'),OBJECT_ID('dbo.MaterialItems'));
SELECT is_disabled FROM sys.triggers WHERE object_id=OBJECT_ID('dbo.MaterialInventoryHistory');
