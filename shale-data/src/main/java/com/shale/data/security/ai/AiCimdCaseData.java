package com.shale.data.security.ai;

import com.shale.data.config.AcceptanceVerificationBudget;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import java.util.function.LongFunction;

/** Explicit dormant composition; owns no pools and registers no HTTP routes.
 * Complete predecessor/additive verification runs at startup and explicit background refresh.
 * Callers supply deadline-bound sources and the unchanged predecessor attestation.
 * All providers are trusted composition dependencies, never request-selected identities. */
public final class AiCimdCaseData implements AutoCloseable {
    private final LongFunction<AiCaseDataAttestation> predecessor;
    private final LongFunction<DataSource> data, catalog, installationData, installationCatalog;
    private final String database, issuer, resource;
    private final List<String> verification;
    private final AiInstallationReadiness installation;
    private final AiExternalContract contract;
    private final AiCaseDataAccess.Namespace namespace;

    public AiCimdCaseData(LongFunction<AiCaseDataAttestation> predecessor,
                          LongFunction<DataSource> data, LongFunction<DataSource> catalog,
                          String database, String issuer, String resource) {
        this(predecessor,data,catalog,database,issuer,resource,AiExternalContract.CIMD_V1);
    }
    public AiCimdCaseData(LongFunction<AiCaseDataAttestation> predecessor,
                          LongFunction<DataSource> data, LongFunction<DataSource> catalog,
                          String database, String issuer, String resource,AiExternalContract contract) {
        this(predecessor,data,catalog,database,issuer,resource,contract,data,catalog);
    }
    public AiCimdCaseData(LongFunction<AiCaseDataAttestation> predecessor,
                          LongFunction<DataSource> data, LongFunction<DataSource> catalog,
                          String database, String issuer, String resource,AiExternalContract contract,
                          LongFunction<DataSource> installationData,LongFunction<DataSource> installationCatalog) {
        this(predecessor,data,catalog,database,issuer,resource,contract,installationData,installationCatalog,
                new AiInstallationReadiness());
    }
    public AiCimdCaseData(LongFunction<AiCaseDataAttestation> predecessor,
                          LongFunction<DataSource> data, LongFunction<DataSource> catalog,
                          String database, String issuer, String resource,AiExternalContract contract,
                          LongFunction<DataSource> installationData,LongFunction<DataSource> installationCatalog,
                          AiInstallationReadiness installation) {
        this.installation=Objects.requireNonNull(installation);
        this.installationData=Objects.requireNonNull(installationData);
        this.installationCatalog=Objects.requireNonNull(installationCatalog);
        this.contract=Objects.requireNonNull(contract);
        this.namespace=contract.untilRevokedApproval()?AiCaseDataAccess.Namespace.UNTIL_REVOKED_V1:contract==AiExternalContract.REMEMBERED_V1?AiCaseDataAccess.Namespace.REMEMBERED_V1:contract==AiExternalContract.CIMD_V1?AiCaseDataAccess.Namespace.CIMD_V1:AiCaseDataAccess.Namespace.EXTERNAL_V2;
        this.predecessor=Objects.requireNonNull(predecessor);
        this.data=Objects.requireNonNull(data); this.catalog=Objects.requireNonNull(catalog);
        this.database=Objects.requireNonNull(database);
        this.issuer=issuer; this.resource=resource;
        AiIntegrationSecurityService.configuredHttps(issuer);
        AiIntegrationSecurityService.configuredHttps(resource);
        var batches=new ArrayList<String>();
        for(String path:contract.authorizationResources())try(var stream=getClass().getResourceAsStream(path)) {
            if(stream==null)throw unavailable();
            batches.add(AiDailyQuotaCatalog.batch(path,new String(stream.readAllBytes(), StandardCharsets.UTF_8),contract));
        } catch(Exception failure) { throw unavailable(); }
        verification=List.copyOf(batches);
        ready(com.shale.data.config.InstallationVerificationBudget.deadline());
    }

    /** Unchanged predecessor verification followed by the complete additive checks. */
    public synchronized void ready(long deadline) {
        installation.requireOpen();
        String stage="PREDECESSOR";
        long verificationStarted=System.nanoTime();
        try {
            checkDeadline(deadline);
            var previous=predecessor.apply(deadline);
            previous.requireRegistryContract(contract);previous.verify();
            checkDeadline(deadline);
            stage="IDENTITY";
            try(Connection review=installationCatalog.apply(deadline).getConnection();
                Connection caller=installationData.apply(deadline).getConnection()) {
                var callerIdentity=identity(caller,contract.untilRevokedApproval()?"AiPersistentCaseRuntimeV1":contract==AiExternalContract.REMEMBERED_V1?"AiRememberedCaseRuntimeV1":contract==AiExternalContract.CIMD_V1?"AiCimdCaseRuntimeV1":"AiExternalCaseRuntimeV2",deadline);
                var reviewerIdentity=identity(review,"AiCimdAuthorizationCatalogV1",deadline);
                if(callerIdentity.platform()!=reviewerIdentity.platform()
                        || !callerIdentity.server().equals(reviewerIdentity.server())
                        || Arrays.equals(callerIdentity.sid(),reviewerIdentity.sid()))throw unavailable();
                stage="REVIEWER";
                reviewerPermissions(review,reviewerIdentity.platform(),deadline);
                stage="CATALOG";
                // Catalog checks include exact new role/member permissions and source/receipt/RLS
                // facts. There is no owner-context gate, signing certificate or receipt refresh.
                for(String batch:verification)try(var statement=review.createStatement()) {
                    checkDeadline(deadline);
                    statement.setQueryTimeout(seconds(deadline));
                    boolean result=statement.execute(batch);
                    while(true) {
                        if(result)try(var rows=statement.getResultSet()){while(rows.next())checkDeadline(deadline);}
                        else if(statement.getUpdateCount()==-1)break;
                        result=statement.getMoreResults(Statement.CLOSE_CURRENT_RESULT);
                    }
                }
            }
            checkDeadline(deadline);
            // Publish once for both composed boundaries, only after the complete graph passes.
            installation.verified();
        } catch(Exception failure) {
            installation.withdraw();
            var predecessorFailure=failure instanceof AiInstallationVerificationFailure typed?typed.diagnostic():null;
            int code=failure instanceof SQLException sql?sql.getErrorCode():predecessorFailure==null?0:predecessorFailure.sqlCode();
            String kind=predecessorFailure!=null?"DEPENDENCY":failure instanceof SQLTimeoutException?"QUERY_TIMEOUT":failure instanceof SQLException?"SQL":failure instanceof IllegalStateException?"REFUSED":"UNEXPECTED";
            var diagnostic=AiInstallationVerificationFailure.diagnostic(stage,"NONE",kind,
                    predecessorFailure==null?AiCaseDataAttestation.failureOrigin(failure):predecessorFailure.origin().name(),
                    code,(System.nanoTime()-verificationStarted)/1_000_000L);
            throw new AiInstallationVerificationFailure("CIMD verification failed closed; stage="+stage+"; sqlCode="+code,diagnostic,predecessorFailure);
        }
    }

    public AiExternalContract contract() { return contract; }
    public void requireInstallationReady() {
        installation.requireReady();
    }
    public AiCaseDataRequest authenticate(String token,long deadline) {
        long generation=installation.admissionGeneration();
        return installation.confirm(generation,AiCaseDataAccess.authenticate(data.apply(deadline),token,issuer,resource,deadline,namespace));
    }

    public IntegrationCaseReader reader(AiCaseDataRequest request,long deadline) {
        requireInstallationReady();
        request.requireInstallationReady();
        if(request.namespace()!=namespace)throw unavailable();
        return new AiCaseDataAccess(data.apply(deadline),data,request);
    }
    public boolean accepts(AiCaseDataRequest request) {
        return request!=null&&request.namespace()==namespace;
    }

    private record Identity(AiCaseDataAttestation.Platform platform,String server,byte[] sid) {}

    private Identity identity(Connection c,String role,long deadline)throws SQLException {
        c.setNetworkTimeout(Runnable::run,millis(deadline));
        String user;
        Identity identity;
        try(var s=c.createStatement()) {
            s.setQueryTimeout(seconds(deadline));
            try(var r=s.executeQuery("""
                    SELECT DB_NAME(),USER_NAME(),USER_ID(),@@TRANCOUNT,@@OPTIONS,
                           SESSION_CONTEXT(N'ShaleClientId'),SESSION_CONTEXT(N'PrincipalUserId'),
                           CONVERT(int,SERVERPROPERTY('EngineEdition')),
                           CONVERT(nvarchar(128),SERVERPROPERTY('ServerName')),sid
                    FROM sys.database_principals WHERE principal_id=USER_ID()
                    """)) {
                if(!r.next()||!database.equals(r.getString(1))||r.getInt(3)<=4||r.getInt(4)!=0||(r.getInt(5)&2)!=0||r.getObject(6)!=null||r.getObject(7)!=null)throw unavailable();
                user=r.getString(2);
                var platform=AiCaseDataAttestation.platform(r.getInt(8));
                String server=r.getString(9);
                byte[] sid=r.getBytes(10);
                if(server==null||sid==null||sid.length==0||r.next())throw unavailable();
                identity=new Identity(platform,server,sid);
            }
            try(var rows=s.executeQuery("SELECT name FROM sys.user_token")) {
                var names=new HashSet<String>();while(rows.next())names.add(rows.getString(1));
                if(!names.equals(Set.of(user,"public",role)))throw unavailable();
            }
        }
        return identity;
    }
    private static void reviewerPermissions(Connection c,AiCaseDataAttestation.Platform platform,long deadline)throws SQLException {
        // No Case/control/credential visibility. The historical reviewer is not granted anything.
        String sql="""
            DECLARE @role int=DATABASE_PRINCIPAL_ID(N'AiCimdAuthorizationCatalogV1');
            IF NOT EXISTS(SELECT 1 FROM sys.database_principals WHERE principal_id=@role AND type='R' AND owning_principal_id=1)
             OR (SELECT COUNT(*) FROM sys.database_permissions WHERE grantee_principal_id=@role)<>3
             OR EXISTS(SELECT 1 FROM sys.database_permissions WHERE grantee_principal_id=@role AND NOT
               (state='G' AND grantor_principal_id=1 AND
                (class=0 AND permission_name='VIEW DEFINITION' OR class=1 AND minor_id=0 AND
                 (permission_name='SELECT' AND major_id=OBJECT_ID(N'sys.sql_expression_dependencies')
                  OR permission_name='EXECUTE' AND major_id=OBJECT_ID(N'dbo.AiCimdReadAuthorizationReceiptsV1')))))
             OR EXISTS(SELECT 1 FROM sys.database_permissions WHERE grantee_principal_id=USER_ID()
                       AND NOT(class=0 AND permission_name='CONNECT' AND state='G'))
             OR EXISTS(SELECT 1 FROM sys.schemas WHERE principal_id IN(USER_ID(),@role))
             OR EXISTS(SELECT 1 FROM sys.objects WHERE principal_id IN(USER_ID(),@role))
             OR EXISTS(SELECT 1 FROM sys.database_principals WHERE owning_principal_id IN(USER_ID(),@role))
             THROW 59520,'CIMD reviewer authority mismatch.',1;
            """;
        try(var s=c.createStatement()) { s.setQueryTimeout(seconds(deadline));s.execute(sql); }
        if(platform!=AiCaseDataAttestation.Platform.AZURE_SQL_DATABASE) {
            try(var s=c.createStatement();var r=s.executeQuery("SELECT permission_name FROM sys.fn_my_permissions(NULL,'SERVER')")) {
                while(r.next())if(!Set.of("CONNECT SQL","VIEW ANY DATABASE","VIEW ANY DEFINITION","VIEW ANY SECURITY DEFINITION","VIEW ANY PERFORMANCE DEFINITION").contains(r.getString(1)))throw unavailable();
            }
        }
    }
    private static void checkDeadline(long deadline) { if(deadline-System.nanoTime()<=0||Thread.currentThread().isInterrupted())throw unavailable(); }
    private static int millis(long deadline) { checkDeadline(deadline);return (int)Math.max(1,Math.min(AcceptanceVerificationBudget.networkMillis(10_000),(deadline-System.nanoTime())/1_000_000)); }
    private static int seconds(long deadline) { return Math.max(1,Math.min(AcceptanceVerificationBudget.querySeconds(5),millis(deadline)/1000)); }
    @Override public void close() { installation.close(); } // Sources belong to the composition root.
    private static IllegalStateException unavailable() { return new IllegalStateException("CIMD Case composition unavailable; verification required."); }
}
