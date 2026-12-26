-- Execute in the intended database as the restricted API runtime. No impersonation.
WITH Needed(ObjectName, OperationName) AS (
 SELECT * FROM (VALUES
 ('dbo.ActiveCaseUsers','SELECT'),
 ('dbo.Cases','SELECT'),

 ('dbo.CasePrimaryResponsibilities','SELECT'),
 ('dbo.CaseStatuses','SELECT'),
 ('dbo.Statuses','SELECT'),
 ('dbo.PracticeAreas','SELECT'),

 ('dbo.Priorities','SELECT'),
 ('dbo.TaskStatuses','SELECT'),
 ('dbo.TaskPolicyConfigurations','SELECT'),
 ('dbo.Tasks','SELECT'),
 ('dbo.Tasks','INSERT'),
 ('dbo.Tasks','UPDATE'),
 ('dbo.TaskAssignments','SELECT'),
 ('dbo.TaskAssignments','INSERT'),
 ('dbo.TaskAssignments','UPDATE'),
 ('dbo.TaskAssignments','DELETE'),
 ('dbo.TaskUpdates','SELECT'),
 ('dbo.TaskUpdates','INSERT'),
 ('dbo.TaskUpdates','UPDATE'),
 ('dbo.TaskTimelineEvents','SELECT'),
 ('dbo.TaskTimelineEvents','INSERT'),
 ('dbo.Notifications','SELECT'),
 ('dbo.Notifications','INSERT'),
 ('dbo.auditLog','INSERT'),
 ('dbo.EntityActionAuditLog','INSERT')
 ) AS requirements(ObjectName, OperationName)
)
SELECT ObjectName, OperationName,
 HAS_PERMS_BY_NAME(ObjectName,'OBJECT',OperationName) AS ObjectPermission
FROM Needed ORDER BY ObjectName, OperationName;

-- Whole-table Users access is intentionally unnecessary. Check the approved projections only.
SELECT ColumnName, HAS_PERMS_BY_NAME(ObjectName,'OBJECT',OperationName,ColumnName,'COLUMN') AS ColumnPermission
FROM (VALUES
 ('dbo.Cases','UPDATE','UpdatedAt'),
 ('dbo.Users','SELECT','Id'),
 ('dbo.Users','SELECT','ShaleClientId'),
 ('dbo.Users','SELECT','name_first'),
 ('dbo.Users','SELECT','name_last'),
 ('dbo.Users','SELECT','email'),
 ('dbo.Users','SELECT','Color'),
 ('dbo.Users','SELECT','Initials'),
 ('dbo.Users','SELECT','is_admin'),
 ('dbo.Users','SELECT','is_deleted'),
 ('dbo.Users','SELECT','IsRemoved')
) AS requiredColumns(ObjectName,OperationName,ColumnName);

-- A metadata-restricted runtime may see NULL definitions. Have a schema reviewer verify the constraint.
SELECT COUNT(*) AS ReplayGuardCount FROM sys.indexes
WHERE object_id=OBJECT_ID(N'dbo.EntityActionAuditLog') AND name=N'UX_TaskRequest'
 AND is_unique=1 AND is_disabled=0 AND has_filter=1;
SELECT COUNT(*) AS TaskAuditConstraintCount FROM sys.check_constraints
WHERE parent_object_id=OBJECT_ID(N'dbo.EntityActionAuditLog') AND is_disabled=0
 AND name='CK_EntityActionAuditLog_EntityType' AND CHARINDEX('''TASK''',definition)>0;
