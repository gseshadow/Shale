-- Include through quota-operator-install.sql. Do not run this file separately.
CREATE PROCEDURE quota_observer.IssueIncident195Approval
    @SyntheticTenantId int, @SyntheticUserId int,
    @WindowStartUtc datetime2(7), @WindowEndUtc datetime2(7),
    @Purpose varchar(128), @ExpiresAtUtc datetime2(7),
    @ApprovalReference uniqueidentifier, @AuthorizationId uniqueidentifier OUTPUT
AS
BEGIN
    SET ROWCOUNT 0;
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    SET LOCK_TIMEOUT 3000;
    SET TRANSACTION ISOLATION LEVEL READ COMMITTED;
    SET @AuthorizationId=NULL;
    IF @@TRANCOUNT<>0 OR (2 & @@OPTIONS)<>0
       OR ISNULL(IS_ROLEMEMBER(N'QuotaIncidentApprover'),0)<>1
       OR ISNULL(IS_ROLEMEMBER(N'QuotaIncidentOperator'),0)<>0
       OR ISNULL(IS_ROLEMEMBER(N'ShaleAdmins'),0)<>0
       OR ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','CONTROL'),0)<>0
       OR SUSER_SNAME() IS NULL OR ORIGINAL_LOGIN() IS NULL
       OR SUSER_SNAME() COLLATE Latin1_General_100_BIN2<>ORIGINAL_LOGIN() COLLATE Latin1_General_100_BIN2
       OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
       OR NOT EXISTS(SELECT 1 FROM sys.databases WHERE database_id=DB_ID() AND delayed_durability_desc<>N'FORCED')
        THROW 50001,'QUOTA_APPROVAL_REFUSED',1;

    DECLARE @now datetime2(7), @id uniqueidentifier=NEWID(),
            @deploymentVersion binary(8), @scopeVersion binary(8), @evidenceHash binary(32);
    DECLARE @sid varbinary(85)=(SELECT sid FROM sys.database_principals
                              WHERE principal_id=USER_ID() AND principal_id>4
                                AND type IN('S','U','E') AND authentication_type<>0);
    BEGIN TRY
        BEGIN TRANSACTION;
        SELECT @deploymentVersion=TargetVersion FROM quota_observer.DeploymentTarget WITH(HOLDLOCK)
        WHERE Id=1 AND LogicalServer=CONVERT(sysname,SERVERPROPERTY('ServerName')) COLLATE Latin1_General_100_BIN2
          AND DatabaseName=DB_NAME() COLLATE Latin1_General_100_BIN2
          AND EngineEdition=CONVERT(int,SERVERPROPERTY('EngineEdition'));
        SELECT @scopeVersion=ScopeVersion FROM quota_observer.Incident WITH(HOLDLOCK)
           WHERE Id=1 AND TenantId=@SyntheticTenantId AND ActorId=@SyntheticUserId
             AND WindowStartUtc=@WindowStartUtc AND WindowEndUtc=@WindowEndUtc
             AND DATALENGTH(Purpose)=DATALENGTH(@Purpose)
             AND Purpose COLLATE Latin1_General_100_BIN2=@Purpose COLLATE Latin1_General_100_BIN2
             AND OperatorSid<>@sid AND OperatorLogin<>ORIGINAL_LOGIN();
        -- Read the same lock order as execution. Even a revert changes rowversion.
        SELECT @evidenceHash=HASHBYTES('SHA2_256',STRING_AGG(
               CONVERT(varchar(max),CONCAT(ObjectId,':',CONVERT(varchar(16),EvidenceVersion,2))),',')
               WITHIN GROUP(ORDER BY ObjectId))
        FROM quota_observer.IncidentEvidenceTarget WITH(HOLDLOCK)
        HAVING COUNT(*)=6;
        SET @now=SYSUTCDATETIME();
        IF @sid IS NULL OR @deploymentVersion IS NULL OR @scopeVersion IS NULL OR @evidenceHash IS NULL
           OR @ApprovalReference IS NULL OR @ExpiresAtUtc IS NULL
           OR @ExpiresAtUtc<=@now OR @ExpiresAtUtc>DATEADD(minute,30,@now)
            THROW 50001,'QUOTA_APPROVAL_REFUSED',1;
        INSERT quota_observer.Approval
            (AuthorizationId,IncidentId,IssuedAtUtc,ExpiresAtUtc,ApproverSid,ApproverLogin,ApprovalReference,
             DeploymentVersion,IncidentVersion,EvidenceFingerprint)
        VALUES(@id,1,@now,@ExpiresAtUtc,@sid,ORIGINAL_LOGIN(),@ApprovalReference,
               @deploymentVersion,@scopeVersion,@evidenceHash);
        COMMIT TRANSACTION WITH (DELAYED_DURABILITY=OFF);
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
        THROW 50001,'QUOTA_APPROVAL_REFUSED',1;
    END CATCH;
    SET @AuthorizationId=@id;
END;
GO
CREATE PROCEDURE quota_observer.RunIncident195 @AuthorizationId uniqueidentifier
AS
BEGIN
    SET ROWCOUNT 0;
    SET NOCOUNT ON;
    IF @@TRANCOUNT<>0 OR (2 & @@OPTIONS)<>0 OR @AuthorizationId IS NULL
       OR ISNULL(IS_ROLEMEMBER(N'QuotaIncidentOperator'),0)<>1
       OR ISNULL(IS_ROLEMEMBER(N'QuotaIncidentApprover'),0)<>0
       OR ISNULL(IS_ROLEMEMBER(N'ShaleAdmins'),0)<>0
       OR ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','CONTROL'),0)<>0
       OR SUSER_SNAME() IS NULL OR ORIGINAL_LOGIN() IS NULL
       OR SUSER_SNAME() COLLATE Latin1_General_100_BIN2<>ORIGINAL_LOGIN() COLLATE Latin1_General_100_BIN2
       OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
        THROW 50002,'QUOTA_DIAGNOSTIC_REFUSED',1;

    -- Check caller authority before the private module adds its signing token.
    IF EXISTS(
        SELECT 1 FROM (VALUES(N'dbo.AiQuotaReservation'),(N'dbo.AiRememberedInvocationV1'),
          (N'dbo.AiCaseDataInvocation'),(N'dbo.AiCimdInvocationV1'),(N'dbo.IntegrationAccessAuditLog'),
          (N'dbo.AiRememberedUseV1'),(N'quota_observer.Approval'),(N'quota_observer.DiagnosticAudit'),
          (N'quota_observer.DeploymentTarget'),(N'quota_observer.Incident'),(N'quota_observer.IncidentEvidenceTarget')) t(ObjectName)
        WHERE HAS_PERMS_BY_NAME(t.ObjectName,'OBJECT','SELECT')=1
           OR EXISTS(SELECT 1 FROM sys.columns c WHERE c.object_id=OBJECT_ID(t.ObjectName)
               AND HAS_PERMS_BY_NAME(t.ObjectName,'OBJECT','SELECT',c.name,'COLUMN')=1)
    )
        THROW 50002,'QUOTA_DIAGNOSTIC_REFUSED',1;

    BEGIN TRY
        EXEC quota_observer.ReadApprovedIncident195 @AuthorizationId;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
        THROW 50002,'QUOTA_DIAGNOSTIC_REFUSED',1;
    END CATCH;
END;
GO
-- Private entry point. No caller has EXECUTE here. Its cert carries the existing
-- RLS role marker and narrow metadata permissions. Static chaining supplies reads.
CREATE PROCEDURE quota_observer.ReadApprovedIncident195 @AuthorizationId uniqueidentifier
AS
BEGIN
    SET ROWCOUNT 0;
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    SET LOCK_TIMEOUT 3000;
    SET DEADLOCK_PRIORITY LOW;
    SET TRANSACTION ISOLATION LEVEL READ COMMITTED;
    DECLARE @SyntheticTenantId int, @SyntheticUserId int, @WindowStartUtc datetime2(7), @FailedAtUtc datetime2(7),
            @ExpectedUnits bigint, @purpose varchar(32), @hash binary(32), @expiry datetime2(7),
            @role int=DATABASE_PRINCIPAL_ID(N'ShaleAdmins'), @sid varbinary(85),
            @deploymentVersion binary(8), @scopeVersion binary(8), @evidenceHash binary(32);
    DECLARE @claim table (ExpiresAtUtc datetime2(7) NOT NULL);
    DECLARE @result table (
        Summary varchar(16) NOT NULL, Operation varchar(16) NULL, Admitted bit NULL, RowCost tinyint NULL,
        UtcHour datetime2(7) NULL, QuotaRoute varchar(32) NULL, OutcomeEvidence varchar(48) NULL,
        ReservationCount bigint NOT NULL, ChargedUnits bigint NOT NULL,
        DistinctIntegrationRegistrations bigint NOT NULL, DistinctChargedRegistrations bigint NOT NULL,
        ReservationsWithTerminalFailure bigint NOT NULL, AuditedHandoffs bigint NOT NULL, DeltaFrom195 bigint NULL
    );
    DECLARE @boundaryAll bigint, @boundaryDenials bigint, @boundaryQuotaAudit bigint;
    BEGIN TRY
        IF @@TRANCOUNT<>0 OR (2 & @@OPTIONS)<>0
           OR NOT EXISTS(SELECT 1 FROM sys.user_token WHERE name=N'QuotaIncident195EntrySigner')
           OR ISNULL(IS_ROLEMEMBER(N'QuotaIncidentOperator'),0)<>1
           OR ISNULL(IS_ROLEMEMBER(N'QuotaIncidentApprover'),0)<>0
           OR ISNULL(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','CONTROL'),0)<>0
           OR SUSER_SNAME() IS NULL OR ORIGINAL_LOGIN() IS NULL
           OR SUSER_SNAME() COLLATE Latin1_General_100_BIN2<>ORIGINAL_LOGIN() COLLATE Latin1_General_100_BIN2
           OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
           OR ISNULL(IS_MEMBER(N'ShaleAdmins'),0)<>1 OR @role IS NULL
           OR NOT EXISTS(SELECT 1 FROM sys.databases WHERE database_id=DB_ID() AND delayed_durability_desc<>N'FORCED')
            THROW 50002,'QUOTA_DIAGNOSTIC_REFUSED',1;

        BEGIN TRANSACTION;
        SELECT @deploymentVersion=TargetVersion FROM quota_observer.DeploymentTarget WITH(HOLDLOCK)
        WHERE Id=1 AND LogicalServer=CONVERT(sysname,SERVERPROPERTY('ServerName')) COLLATE Latin1_General_100_BIN2
          AND DatabaseName=DB_NAME() COLLATE Latin1_General_100_BIN2
          AND EngineEdition=CONVERT(int,SERVERPROPERTY('EngineEdition'));
        SELECT @sid=sid FROM sys.database_principals WHERE principal_id=USER_ID();
        SELECT @SyntheticTenantId=TenantId,@SyntheticUserId=ActorId,@WindowStartUtc=WindowStartUtc,
               @FailedAtUtc=WindowEndUtc,@ExpectedUnits=ExpectedUnits,@purpose=Purpose,@hash=RlsHash,@scopeVersion=ScopeVersion
        FROM quota_observer.Incident WITH(HOLDLOCK)
        WHERE Id=1 AND OperatorPrincipalId=USER_ID() AND OperatorSid=@sid
          AND OperatorName=USER_NAME() COLLATE Latin1_General_100_BIN2
          AND OperatorLogin=ORIGINAL_LOGIN() COLLATE Latin1_General_100_BIN2;
        SELECT @evidenceHash=HASHBYTES('SHA2_256',STRING_AGG(
               CONVERT(varchar(max),CONCAT(ObjectId,':',CONVERT(varchar(16),EvidenceVersion,2))),',')
               WITHIN GROUP(ORDER BY ObjectId))
        FROM quota_observer.IncidentEvidenceTarget WITH(HOLDLOCK)
        HAVING COUNT(*)=6;
        IF @deploymentVersion IS NULL OR @scopeVersion IS NULL OR @evidenceHash IS NULL
            THROW 50002,'QUOTA_DIAGNOSTIC_REFUSED',1;

        UPDATE quota_observer.Approval WITH(UPDLOCK)
        SET ConsumedAtUtc=SYSUTCDATETIME()
        OUTPUT inserted.ExpiresAtUtc INTO @claim
        WHERE AuthorizationId=@AuthorizationId AND IncidentId=1 AND ConsumedAtUtc IS NULL
          AND DeploymentVersion=@deploymentVersion AND IncidentVersion=@scopeVersion
          AND EvidenceFingerprint=@evidenceHash
          AND ExpiresAtUtc>SYSUTCDATETIME();
        SELECT @expiry=ExpiresAtUtc FROM @claim;
        IF @expiry IS NULL OR @expiry<=SYSUTCDATETIME() THROW 50002,'QUOTA_DIAGNOSTIC_REFUSED',1;

        DECLARE @filterDefinition nvarchar(max)=OBJECT_DEFINITION(OBJECT_ID(N'sec.fn_FilterByTenant'));
        IF @filterDefinition IS NULL OR HASHBYTES('SHA2_256',@filterDefinition)<>@hash
           OR NOT EXISTS(SELECT 1 FROM sys.database_principals WHERE principal_id=@role
                         AND type='R' AND owning_principal_id=USER_ID(N'dbo'))
           OR EXISTS(SELECT 1 FROM sys.database_permissions WHERE grantee_principal_id=@role)
           OR EXISTS(SELECT 1 FROM sys.database_role_members WHERE member_principal_id=@role)
           OR EXISTS(SELECT 1 FROM sys.schemas WHERE principal_id=@role)
           OR EXISTS(SELECT 1 FROM sys.objects WHERE principal_id=@role)
           OR EXISTS(SELECT 1 FROM sys.database_principals WHERE owning_principal_id=@role)
           OR EXISTS(SELECT 1 FROM sys.types WHERE principal_id=@role)
           OR EXISTS(SELECT 1 FROM sys.xml_schema_collections WHERE principal_id=@role)
           OR EXISTS(SELECT 1 FROM sys.certificates WHERE principal_id=@role)
           OR EXISTS(SELECT 1 FROM sys.asymmetric_keys WHERE principal_id=@role)
           OR EXISTS(SELECT 1 FROM sys.symmetric_keys WHERE principal_id=@role)
           OR EXISTS(SELECT 1 FROM sys.fulltext_catalogs WHERE principal_id=@role)
           OR EXISTS(
              SELECT 1 FROM quota_observer.IncidentEvidenceTarget t
              WHERE NOT EXISTS(SELECT 1 FROM sys.security_predicates p
                 JOIN sys.security_policies s ON s.object_id=p.object_id
                 WHERE p.target_object_id=t.ObjectId AND p.predicate_type=0
                   AND OBJECT_SCHEMA_NAME(s.object_id)=N'sec' AND s.name=N'TenantFilter'
                   AND s.is_enabled=1 AND s.is_schema_bound=1
                   AND p.predicate_definition COLLATE Latin1_General_100_BIN2=N'([sec].[fn_FilterByTenant]([ShaleClientId]))')
           )
            THROW 50002,'QUOTA_DIAGNOSTIC_REFUSED',1;

        -- Fixed aggregate body from the reviewed incident query.
        WITH WindowReservations AS (
            SELECT q.ShaleClientId, q.UserId, q.IntegrationId, q.GrantId, q.SessionId,
                   q.InvocationId, q.Operation, q.Admitted, q.RowCost,
                   DATEADD(hour, DATEDIFF(hour, CONVERT(datetime2(7), '2000-01-01'), q.AdmittedAt),
                           CONVERT(datetime2(7), '2000-01-01')) AS UtcHour
            FROM dbo.AiQuotaReservation q
            WHERE q.ShaleClientId = @SyntheticTenantId AND q.UserId = @SyntheticUserId
              AND q.AdmittedAt > @WindowStartUtc AND q.AdmittedAt < @FailedAtUtc
        ),
        Evidence AS (
            SELECT q.Operation, q.Admitted, q.RowCost, q.UtcHour, q.IntegrationId,
                   CASE route.RouteCount
                       WHEN 0 THEN 'UNMATCHED_INVOCATION'
                       WHEN 1 THEN CASE WHEN r.InvocationId IS NOT NULL THEN 'REMEMBERED'
                                        WHEN p.InvocationId IS NOT NULL THEN 'PREDECESSOR'
                                        ELSE 'EXTERNAL' END
                       ELSE 'AMBIGUOUS_INVOCATION'
                   END AS QuotaRoute,
                   CASE
                       WHEN route.RouteCount > 1 THEN 'AMBIGUOUS_INVOCATION'
                       WHEN allowed.Id IS NOT NULL AND route.HasHandoff = 1
                         AND (r.InvocationId IS NULL OR u.InvocationId IS NOT NULL) THEN 'AUDITED_HANDOFF'
                       WHEN allowed.Id IS NOT NULL THEN 'AUDITED_READ_HANDOFF_UNVERIFIED'
                       WHEN ISNULL(a.QuotaDenial, 0) = 1 THEN 'AUDITED_QUOTA_DENIAL'
                       WHEN ISNULL(a.InvalidInput, 0) = 1 THEN 'AUDITED_INVALID_INPUT'
                       WHEN ISNULL(a.OtherFailure, 0) = 1 THEN 'AUDITED_OTHER_FAILURE'
                       ELSE 'NO_MATCHED_OUTCOME_AUDIT'
                   END AS OutcomeEvidence,
                   ISNULL(a.TerminalFailure, 0) AS TerminalFailure
            FROM WindowReservations q
            LEFT JOIN dbo.AiRememberedInvocationV1 r
              ON r.InvocationId = q.InvocationId AND r.ShaleClientId = q.ShaleClientId AND r.UserId = q.UserId
             AND r.IntegrationId = q.IntegrationId AND r.GrantId = q.GrantId AND r.SessionId = q.SessionId
            LEFT JOIN dbo.AiCaseDataInvocation p
              ON p.InvocationId = q.InvocationId AND p.ShaleClientId = q.ShaleClientId AND p.UserId = q.UserId
             AND p.IntegrationId = q.IntegrationId AND p.GrantId = q.GrantId AND p.SessionId = q.SessionId
            LEFT JOIN dbo.AiCimdInvocationV1 c
              ON c.InvocationId = q.InvocationId AND c.ShaleClientId = q.ShaleClientId AND c.UserId = q.UserId
             AND c.IntegrationId = q.IntegrationId AND c.GrantId = q.GrantId AND c.SessionId = q.SessionId
            LEFT JOIN dbo.AiRememberedUseV1 u
              ON u.InvocationId = r.InvocationId AND u.ShaleClientId = r.ShaleClientId
            CROSS APPLY (VALUES (
                CASE WHEN r.InvocationId IS NULL THEN 0 ELSE 1 END
              + CASE WHEN p.InvocationId IS NULL THEN 0 ELSE 1 END
              + CASE WHEN c.InvocationId IS NULL THEN 0 ELSE 1 END,
                COALESCE(r.CorrelationId, p.CorrelationId, c.CorrelationId),
                COALESCE(r.ReadEventId, p.ReadEventId, c.ReadEventId),
                COALESCE(r.HandoffConsumed, p.HandoffConsumed, c.HandoffConsumed)
            )) route(RouteCount, CorrelationId, ReadEventId, HasHandoff)
            LEFT JOIN dbo.IntegrationAccessAuditLog allowed
              ON allowed.InvocationId = q.InvocationId AND allowed.ShaleClientId = q.ShaleClientId
             AND allowed.UserId = q.UserId AND allowed.IntegrationId = q.IntegrationId
             AND allowed.GrantId = q.GrantId AND allowed.SessionId = q.SessionId
             AND allowed.Tool = CASE q.Operation WHEN 'SEARCH' THEN 'search_cases' WHEN 'OVERVIEW' THEN 'get_case_overview' END
             AND allowed.Stage = 'READ' AND allowed.Outcome = 'ALLOWED_READ'
             AND (route.RouteCount = 0 OR (route.RouteCount = 1
                  AND allowed.CorrelationId = route.CorrelationId AND allowed.Id = route.ReadEventId))
            OUTER APPLY (
                SELECT MAX(CASE WHEN l.Outcome = 'THROTTLED' AND l.Reason = 'QUOTA' THEN 1 ELSE 0 END) AS QuotaDenial,
                       MAX(CASE WHEN l.Outcome = 'INVALID_INPUT' THEN 1 ELSE 0 END) AS InvalidInput,
                       MAX(CASE WHEN l.Outcome <> 'ALLOWED_READ' THEN 1 ELSE 0 END) AS OtherFailure,
                       MAX(CASE WHEN l.Stage = 'TERMINAL' AND l.Outcome <> 'ALLOWED_READ' THEN 1 ELSE 0 END) AS TerminalFailure
                FROM dbo.IntegrationAccessAuditLog l
                WHERE l.InvocationId = q.InvocationId AND l.ShaleClientId = q.ShaleClientId AND l.UserId = q.UserId
                  AND l.IntegrationId = q.IntegrationId AND l.GrantId = q.GrantId AND l.SessionId = q.SessionId
                  AND l.Tool = CASE q.Operation WHEN 'SEARCH' THEN 'search_cases' WHEN 'OVERVIEW' THEN 'get_case_overview' END
                  AND (route.RouteCount = 0 OR (route.RouteCount = 1 AND l.CorrelationId = route.CorrelationId))
            ) a
        )
        INSERT @result
        SELECT CASE WHEN GROUPING(Operation) = 1 THEN 'TOTAL'
                    WHEN GROUPING(UtcHour) = 0 THEN 'UTC_HOUR' ELSE 'ATTRIBUTION' END AS Summary,
               Operation, Admitted, RowCost, UtcHour, QuotaRoute, OutcomeEvidence,
               COUNT_BIG(RowCost) AS ReservationCount,
               COALESCE(SUM(CONVERT(bigint, RowCost)), 0) AS ChargedUnits,
               COUNT_BIG(DISTINCT IntegrationId) AS DistinctIntegrationRegistrations,
               COUNT_BIG(DISTINCT CASE WHEN RowCost > 0 THEN IntegrationId END) AS DistinctChargedRegistrations,
               COALESCE(SUM(CONVERT(bigint, TerminalFailure)), 0) AS ReservationsWithTerminalFailure,
               COUNT_BIG(CASE WHEN OutcomeEvidence='AUDITED_HANDOFF' THEN 1 END) AS AuditedHandoffs,
               CASE WHEN GROUPING(Operation) = 1
                    THEN COALESCE(SUM(CONVERT(bigint, RowCost)), 0) - @ExpectedUnits END AS DeltaFrom195
        -- Keep a single zero-valued TOTAL even when no reservations are visible.
        FROM (VALUES (1)) report(Anchor)
        LEFT JOIN Evidence ON report.Anchor = 1
        GROUP BY GROUPING SETS ((), (Operation, Admitted, RowCost, UtcHour),
                              (Operation, Admitted, RowCost, QuotaRoute, OutcomeEvidence))
        HAVING GROUPING(Operation) = 1 OR COUNT_BIG(RowCost) > 0
        OPTION (MAXDOP 1);

        SELECT @boundaryAll=COUNT_BIG(*),
               @boundaryDenials=COUNT_BIG(CASE WHEN q.Operation='SEARCH' AND q.Admitted=0 AND q.RowCost=0 THEN 1 END),
               @boundaryQuotaAudit=COUNT_BIG(a.Id)
        FROM dbo.AiQuotaReservation q
        LEFT JOIN dbo.IntegrationAccessAuditLog a
          ON a.InvocationId=q.InvocationId AND a.ShaleClientId=q.ShaleClientId AND a.UserId=q.UserId
         AND a.IntegrationId=q.IntegrationId AND a.GrantId=q.GrantId AND a.SessionId=q.SessionId
         AND a.Stage='READ' AND a.Tool='search_cases' AND a.Outcome='THROTTLED' AND a.Reason='QUOTA'
         AND q.Operation='SEARCH' AND q.Admitted=0 AND q.RowCost=0
        WHERE q.ShaleClientId=@SyntheticTenantId AND q.UserId=@SyntheticUserId AND q.AdmittedAt=@FailedAtUtc
        OPTION (MAXDOP 1);

        INSERT quota_observer.DiagnosticAudit
            (AuthorizationId,OperatorSid,OperatorLogin,TenantId,ActorId,WindowStartUtc,WindowEndUtc,
             Purpose,RecordedAtUtc,Reservations,ChargedUnits,ZeroCostBoundarySearches)
        SELECT @AuthorizationId,@sid,ORIGINAL_LOGIN(),@SyntheticTenantId,@SyntheticUserId,@WindowStartUtc,@FailedAtUtc,
               @purpose,SYSUTCDATETIME(),ReservationCount,ChargedUnits,@boundaryDenials
        FROM @result WHERE Summary='TOTAL';
        IF @@ROWCOUNT<>1 OR NOT EXISTS(SELECT 1 FROM quota_observer.DiagnosticAudit WHERE AuthorizationId=@AuthorizationId)
            THROW 50002,'QUOTA_DIAGNOSTIC_REFUSED',1;

        COMMIT TRANSACTION WITH (DELAYED_DURABILITY=OFF);
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
        THROW 50002,'QUOTA_DIAGNOSTIC_REFUSED',1;
    END CATCH;

    SELECT Summary,Operation,Admitted,RowCost,UtcHour,QuotaRoute,OutcomeEvidence,
           ReservationCount,ChargedUnits,DistinctIntegrationRegistrations,DistinctChargedRegistrations,
           ReservationsWithTerminalFailure,AuditedHandoffs,DeltaFrom195
    FROM @result
    ORDER BY CASE Summary WHEN 'TOTAL' THEN 0 WHEN 'UTC_HOUR' THEN 1 ELSE 2 END,
             UtcHour,Operation,Admitted,RowCost,QuotaRoute,OutcomeEvidence;
    SELECT @WindowStartUtc AS ExclusiveWindowStartUtc,@FailedAtUtc AS ExclusiveWindowEndUtc,
           @ExpectedUnits AS ExpectedPriorChargedUnits,@boundaryAll AS ReservationsAtEndForSyntheticActor,
           @boundaryDenials AS ZeroCostSearchDenialsAtEnd,@boundaryQuotaAudit AS AuditedQuotaDenialsAtEnd;
END;
