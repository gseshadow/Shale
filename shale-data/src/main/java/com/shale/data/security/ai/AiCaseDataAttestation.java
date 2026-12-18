package com.shale.data.security.ai;

import com.shale.data.config.AcceptanceVerificationBudget;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.*;
import java.util.*;

/** Live read-only catalog/effective-authority attestation using separately governed catalog visibility.
 * Run before readiness and on explicit/background revalidation. Request authorization is separate.
 * No installer, grant or unchecked receipt file. */
public final class AiCaseDataAttestation {
    private static final Set<String> PUBLIC=Set.of("AiDataAuthenticateV1","AiDataSearchCasesV1","AiDataGetCaseOverviewV1","AiDataRecordCaseFailureV1","AiDataFinishCaseQuotaV1","AiDataAuthorizeCaseHandoffV1");
    private final DataSource ai,verifier;
    private final List<DataSource> forbidden;
    private final String database,issuer,resource;
    private final boolean productionInfrastructure;
    private final Properties definitions=new Properties();
    private final String catalog;
    private final List<String> registryCatalog;
    private final Contract contract;
    private final AiExternalContract registryContract;
    public enum Contract { V1, V2 }
    public AiCaseDataAttestation(DataSource ai,DataSource verifier,List<DataSource> forbidden,String database,String issuer,String resource) {
        this(ai,verifier,forbidden,database,issuer,resource,false);
    }
    /** Production callers supply ordinary auth, ordinary runtime, then OAuth bootstrap in that order. */
    public AiCaseDataAttestation(DataSource ai,DataSource verifier,List<DataSource> forbidden,String database,String issuer,String resource,boolean productionInfrastructure) {
        this(ai,verifier,forbidden,database,issuer,resource,productionInfrastructure,Contract.V1);
    }
    /** Explicit contract selection. No failed version may fall back to another verifier. */
    public AiCaseDataAttestation(DataSource ai,DataSource verifier,List<DataSource> forbidden,String database,String issuer,String resource,boolean productionInfrastructure,Contract contract) {
        this(ai,verifier,forbidden,database,issuer,resource,productionInfrastructure,contract,AiExternalContract.CIMD_V1);
    }
    public AiCaseDataAttestation(DataSource ai,DataSource verifier,List<DataSource> forbidden,String database,String issuer,String resource,boolean productionInfrastructure,Contract contract,AiExternalContract registryContract) {
        this.registryContract=Objects.requireNonNull(registryContract);
        this.contract=Objects.requireNonNull(contract);
        this.ai=Objects.requireNonNull(ai);this.verifier=Objects.requireNonNull(verifier);this.forbidden=List.copyOf(forbidden);
        this.productionInfrastructure=productionInfrastructure;
        this.database=Objects.requireNonNull(database);this.issuer=Objects.requireNonNull(issuer);this.resource=Objects.requireNonNull(resource);
        String prefix=contract==Contract.V2?"/ai/confinement-v2":"/ai/confinement";
        String catalogResource=contract==Contract.V2?"/ai/confinement-v2-audit-lookup-catalog.sql":prefix+"-catalog.sql";
        try(var manifest=getClass().getResourceAsStream(prefix+"-modules.properties");var sql=getClass().getResourceAsStream(catalogResource)) {
            if(manifest==null||sql==null)throw new IllegalStateException();definitions.load(manifest);catalog=AiDailyQuotaCatalog.batch(catalogResource,new String(sql.readAllBytes(),StandardCharsets.UTF_8),registryContract);
        } catch(Exception missing) { throw refused(); }
        var catalogs=new ArrayList<String>();
        for(String catalogPath:registryContract.registryResources())try(var extension=getClass().getResourceAsStream(catalogPath)) {
            if(extension==null)throw new IllegalStateException();
            catalogs.addAll(AiDailyQuotaCatalog.registryBatches(catalogPath,new String(extension.readAllBytes(),StandardCharsets.UTF_8),registryContract));
        } catch(Exception missing) { throw refused(); }
        registryCatalog=List.copyOf(catalogs);
    }
    void requireRegistryContract(AiExternalContract expected) {
        if(registryContract!=expected)throw refused();
    }
    public void verify() {
        String stage="PLATFORM",identityStep="CALLER_CONNECT";
        long started=System.nanoTime();
        try(Connection caller=ai.getConnection()) {
            identityStep="VERIFIER_CONNECT";
            try(Connection review=verifier.getConnection()) {
            identityStep="CALLER_PLATFORM";
            Platform platform=platform(caller);
            identityStep="VERIFIER_PLATFORM";
            if(platform(review)!=platform)throw refused();
            stage="IDENTITY";
            identityStep="CALLER_IDENTITY";
            Identity identity=identity(caller,platform);
            if(!database.equals(identity.database())||identity.userId()==1||identity.sysadmin()!=0)throw refused();
            identityStep="VERIFIER_IDENTITY";
            Identity catalogIdentity=identity(review,platform);
            if(!database.equals(catalogIdentity.database())||Arrays.equals(identity.sid(),catalogIdentity.sid())
                    ||platform==Platform.AZURE_SQL_DATABASE&&!identity.server().equals(catalogIdentity.server()))throw refused();
            var otherIdentities=new ArrayList<Identity>();
            int sourceIndex=0;
            for(DataSource source:forbidden) {
                String role=switch(sourceIndex++){case 0 -> "AUTH";case 1 -> "RUNTIME";case 2 -> "BOOTSTRAP";default -> "EXTRA";};
                identityStep=role+"_CONNECT";
                try(Connection other=source.getConnection()) {
                    identityStep=role+"_PLATFORM";
                    if(platform(other)!=platform)throw refused();
                    identityStep=role+"_IDENTITY";
                    Identity otherIdentity=identity(other,platform,false);
                    if(platform==Platform.AZURE_SQL_DATABASE&&(!database.equals(otherIdentity.database())||!identity.server().equals(otherIdentity.server())))throw refused();
                    if(Arrays.equals(identity.sid(),otherIdentity.sid()))throw refused();
                    if(productionInfrastructure&&Arrays.equals(catalogIdentity.sid(),otherIdentity.sid()))throw refused();
                    otherIdentities.add(otherIdentity);
                    identityStep=role+"_CLOSE";
                }
            }
            // VIEW DEFINITION is a prerequisite, not an inference from an empty catalog.
            identityStep="VERIFIER_VISIBILITY";
            requireCatalogVisibility(review);
            if(platform==Platform.AZURE_SQL_DATABASE) {
                identityStep="CALLER_CONTAINED_AUTH";
                contained(caller,review,identity);
                identityStep="VERIFIER_CONTAINED_AUTH";
                contained(review,review,catalogIdentity);
                identityStep="AZURE_ISOLATION";
                azureExternalRoutes(review);
            }
            identityStep="PUBLIC_AUTHORITY";
            publicAuthority(review);
            if(productionInfrastructure) {
                if(otherIdentities.size()!=3)throw refused();
                for(int n=0;n<2;n++)if(Arrays.equals(otherIdentities.get(2).sid(),otherIdentities.get(n).sid()))throw refused();
            }
            if(productionInfrastructure||platform==Platform.AZURE_SQL_DATABASE) {
                if(catalogIdentity.userId()==1||catalogIdentity.sysadmin()!=0)throw refused();
                identityStep="VERIFIER_TOKENS";
                var catalogTokens=new HashSet<String>();
                try(var s=statement(review);var r=s.executeQuery("SELECT name,type FROM sys.user_token")) {
                    while(r.next()) {
                        String name=r.getString(1);catalogTokens.add(name);
                        if(name.equals(catalogIdentity.user())&&!r.getString(2).equals("SQL USER"))throw refused();
                    }
                }
                if(!catalogTokens.equals(Set.of(catalogIdentity.user(),"public","AiCaseDataCatalogVerifier")))throw refused();
                if(platform==Platform.SQL_SERVER_OR_MI)try(var s=statement(review);var r=s.executeQuery("SELECT name FROM sys.login_token")) {
                    while(r.next())if(!Set.of(catalogIdentity.login(),"public").contains(r.getString(1)))throw refused();
                }
                identityStep="VERIFIER_DIRECT_GRANTS";
                try(var p=review.prepareStatement("SELECT COUNT(*) FROM sys.database_permissions WHERE grantee_principal_id=? AND NOT(class=0 AND permission_name='CONNECT' AND state='G')")) {
                    p.setQueryTimeout(AcceptanceVerificationBudget.querySeconds(3));p.setInt(1,catalogIdentity.userId());
                    try(var r=p.executeQuery()){if(!r.next()||r.getInt(1)!=0)throw refused();}
                }
                if(platform==Platform.SQL_SERVER_OR_MI)try(var p=review.prepareStatement("SELECT COUNT(*) FROM sys.server_permissions p JOIN sys.server_principals s ON s.principal_id=p.grantee_principal_id WHERE s.sid=? AND p.state IN('G','W') AND NOT(p.class=100 AND p.state='G' AND p.permission_name IN('CONNECT SQL','VIEW ANY DATABASE','VIEW ANY DEFINITION'))")) {
                    p.setQueryTimeout(AcceptanceVerificationBudget.querySeconds(3));p.setBytes(1,catalogIdentity.sid());
                    try(var r=p.executeQuery()){if(!r.next()||r.getInt(1)!=0)throw refused();}
                }
                identityStep="VERIFIER_OWNERSHIP";
                try(var p=review.prepareStatement("SELECT (SELECT COUNT(*) FROM sys.schemas WHERE principal_id IN(SELECT principal_id FROM sys.user_token))+(SELECT COUNT(*) FROM sys.objects WHERE principal_id IN(SELECT principal_id FROM sys.user_token))+(SELECT COUNT(*) FROM sys.database_principals WHERE owning_principal_id IN(SELECT principal_id FROM sys.user_token))+(SELECT COUNT(*) FROM sys.database_permissions WHERE grantee_principal_id IN(SELECT principal_id FROM sys.user_token) AND state='W')")) {
                    p.setQueryTimeout(AcceptanceVerificationBudget.querySeconds(3));
                    try(var r=p.executeQuery()){if(!r.next()||r.getInt(1)!=0)throw refused();}
                }
            }
            stage="TOKENS";
            var tokens=new ArrayList<Integer>();var names=new HashSet<String>();
            try(var s=statement(caller);var r=s.executeQuery("SELECT principal_id,name,type FROM sys.user_token")) {
                while(r.next()) {
                    String name=r.getString(2),type=r.getString(3);tokens.add(r.getInt(1));names.add(name);
                    if(!name.equals(identity.user())&&!Set.of("public","AiCaseDataRuntime").contains(name))throw refused();
                    if(name.equals(identity.user())&&!type.equals("SQL USER"))throw refused();
                }
            }
            if(!names.equals(Set.of(identity.user(),"public","AiCaseDataRuntime")))throw refused();
            if(platform==Platform.SQL_SERVER_OR_MI)try(var s=statement(caller);var r=s.executeQuery("SELECT name,type FROM sys.login_token")) {
                while(r.next())if(!r.getString(1).equals(identity.login())&&!r.getString(1).equals("public"))throw refused();
            }
            stage="DATABASE_AUTHORITY";
            allowed(caller,null,"DATABASE",Set.of("CONNECT","VIEW ANY COLUMN ENCRYPTION KEY DEFINITION","VIEW ANY COLUMN MASTER KEY DEFINITION"));
            if(platform==Platform.SQL_SERVER_OR_MI) {
                allowed(caller,null,"SERVER",Set.of("CONNECT SQL","VIEW ANY DATABASE"));
                stage="SERVER_PERMISSION_VISIBILITY";
                try(var s=statement(review);var r=s.executeQuery("SELECT HAS_PERMS_BY_NAME(NULL,NULL,'VIEW ANY DEFINITION')")){if(!r.next()||r.getInt(1)!=1)throw refused();}
                stage="SERVER_TOKEN_GRANTS";
                try(var p=review.prepareStatement("SELECT COUNT(*) FROM sys.server_permissions p JOIN sys.server_principals s ON s.principal_id=p.grantee_principal_id LEFT JOIN sys.endpoints e ON p.class=105 AND p.major_id=e.endpoint_id WHERE (s.sid=? OR s.name='public') AND p.state IN('G','W') AND NOT(p.class=100 AND p.state='G' AND p.permission_name IN('CONNECT SQL','VIEW ANY DATABASE') OR s.name='public' AND p.state='G' AND p.class=105 AND p.permission_name='CONNECT' AND e.is_admin_endpoint=0 AND e.type=2 AND e.name IN('TSQL Local Machine','TSQL Named Pipes','TSQL Default TCP','TSQL Default VIA'))")) {
                    p.setQueryTimeout(AcceptanceVerificationBudget.querySeconds(3));p.setBytes(1,identity.sid());try(var r=p.executeQuery()){if(!r.next()||r.getInt(1)!=0)throw refused();}
                }
                stage="PUBLIC_DDL_GRANTS";
                // Specific public impersonation/DDL grants need not appear as database-wide permissions.
                try(var s=statement(review);var r=s.executeQuery("SELECT COUNT(*) FROM sys.database_permissions WHERE grantee_principal_id=DATABASE_PRINCIPAL_ID('public') AND state IN('G','W') AND permission_name IN('IMPERSONATE','ALTER','CONTROL','TAKE OWNERSHIP')")){if(!r.next()||r.getInt(1)!=0)throw refused();}
                stage="CROSS_DATABASE";
                try(var s=statement(review);var r=s.executeQuery("SELECT HAS_PERMS_BY_NAME(NULL,NULL,'VIEW ANY DATABASE')")){if(!r.next()||r.getInt(1)!=1)throw refused();}
                try(var s=statement(review);var databases=s.executeQuery("SELECT name FROM sys.databases WHERE database_id>4 AND name<>DB_NAME()")) {
                    while(databases.next())try(var p=caller.prepareStatement("SELECT HAS_DBACCESS(?)")) {
                        p.setQueryTimeout(AcceptanceVerificationBudget.querySeconds(3));p.setString(1,databases.getString(1));try(var r=p.executeQuery()){if(!r.next()||r.getInt(1)!=0||r.wasNull())throw refused();}
                    }
                }
            }
            stage="CATALOG_RECEIPT";
            // Complete visibility belongs to the verifier, never to the AI data principal.
            try(var s=statement(review)) { boolean more=s.execute(catalog);while(true){if(more)try(var r=s.getResultSet()){while(r.next()){} }else if(s.getUpdateCount()==-1)break;more=s.getMoreResults(Statement.CLOSE_CURRENT_RESULT);} }
            stage="REGISTRY_COMPATIBILITY";
            try(var s=statement(review);var r=s.executeQuery("SELECT COUNT(*) FROM sys.objects WHERE schema_id=SCHEMA_ID('dbo') AND name IN('AiExternalCompatibilityV2','AiDcrMetadataV2','AiExternalControlV2')")) {
                if(!r.next()||(registryContract==AiExternalContract.CIMD_V1?r.getInt(1)!=0:r.getInt(1)!=3))throw refused();
            }
            // The historical verifier remains authoritative for its original scope. A registry or
            // preparation marker additionally requires the closed, independently versioned graph.
            boolean registryPresent;
            try(var s=statement(review);var r=s.executeQuery("SELECT (SELECT COUNT(*) FROM sys.objects WHERE schema_id=SCHEMA_ID('dbo') AND name IN('AiExternalApplication','AiExternalApplicationRevision','AiTenantApplicationApproval','AiPublishApplicationV1','AiRequestApplicationV1','AiDecideApplicationV1','AiRegistryConfinementV1'))+(SELECT COUNT(*) FROM sys.database_principals WHERE name IN('AiApplicationPublisher','AiApplicationTenant'))+(SELECT COUNT(*) FROM sys.extended_properties WHERE class=1 AND major_id=OBJECT_ID('dbo.AiCaseDataInvocation') AND name='Shale.RegistryConfinementV1.Required')")) {
                if(!r.next())throw refused();registryPresent=r.getInt(1)>0;
            }
            if(registryPresent)for(String registryBatch:registryCatalog)try(var s=statement(review)) { boolean more=s.execute(registryBatch);while(true){if(more)try(var r=s.getResultSet()){while(r.next()){} }else if(s.getUpdateCount()==-1)break;more=s.getMoreResults(Statement.CLOSE_CURRENT_RESULT);} }
            stage="SOURCE_RECEIPT";
            try(var p=review.prepareStatement("SELECT CONVERT(varchar(64),CONVERT(varbinary(32),value),2) FROM sys.extended_properties WHERE class=1 AND major_id=OBJECT_ID(N'dbo.AiCaseDataInvocation') AND name=N'Shale.AiCaseData"+contract+".Source'")) {
                p.setQueryTimeout(AcceptanceVerificationBudget.querySeconds(3));try(var r=p.executeQuery()){if(!r.next()||!definitions.getProperty("Source").equalsIgnoreCase(r.getString(1))||r.next())throw refused();}
            }
            stage="MODULE_BODIES";
            verifyModules(review,definitions,registryContract.untilRevokedApproval());
            stage="OWNERSHIP";
            requireNoTokenOwnership(review,tokens);
            // Reject positive grants to the login itself, including column exceptions to role DENY.
            // Complete metadata comes from the verifier; AI metadata visibility is intentionally limited.
            try(var p=review.prepareStatement("SELECT COUNT(*) FROM sys.database_permissions WHERE grantee_principal_id=? AND NOT(class=0 AND permission_name='CONNECT' AND state='G')")) {
                p.setQueryTimeout(AcceptanceVerificationBudget.querySeconds(3));p.setInt(1,identity.userId());
                try(var r=p.executeQuery()){if(!r.next()||r.getInt(1)!=0)throw refused();}
            }
            if(platform==Platform.AZURE_SQL_DATABASE) {
                allowed(review,null,"DATABASE",Set.of("CONNECT","VIEW DEFINITION","VIEW ANY COLUMN ENCRYPTION KEY DEFINITION","VIEW ANY COLUMN MASTER KEY DEFINITION"));
            }
            stage="OBJECT_AUTHORITY";
            AiObjectAuthorityAttestation.verify(caller,review,PUBLIC,platform==Platform.AZURE_SQL_DATABASE);
            stage="DEPLOYMENT_TIMEZONE";
            try(var s=statement(review);var r=s.executeQuery("SELECT Issuer,Resource,JavaTimeZone,SqlTimeZone FROM dbo.AiCaseDataDeployment WHERE Id=1")) {
                if(!r.next()||!issuer.equals(r.getString(1))||!resource.equals(r.getString(2))||!ZoneId.systemDefault().equals(ZoneId.of(r.getString(3))))throw refused();
                String javaZone=r.getString(3),sqlZone=r.getString(4);if(r.next())throw refused();
                verifyTimeZones(review,ZoneId.of(javaZone),sqlZone);
            }
            }
        } catch(Exception failure) {
            String kind=failure instanceof SQLTimeoutException ? ("MCP deadline.".equals(failure.getMessage())?"DEADLINE":"QUERY_TIMEOUT")
                    : failure instanceof SQLTransientConnectionException || failure instanceof SQLNonTransientConnectionException ? "CONNECTION"
                    : failure instanceof SQLException ? "SQL" : failure instanceof IllegalStateException ? "REFUSED" : "UNEXPECTED";
            long elapsedMillis=Math.min(600_000L,Math.max(0L,(System.nanoTime()-started)/1_000_000L));
            // Closed operational metadata only. Do not retain driver messages, SQL, identity values or causes.
            throw new AiInstallationVerificationFailure("AI Case datasource attestation failed closed: "+stage
                    +(failure instanceof SQLException sql?" (SQL "+sql.getErrorCode()+")":"")
                    +" [step="+((stage.equals("IDENTITY")||stage.equals("PLATFORM"))?identityStep:"NONE")+" kind="+kind
                    +" origin="+failureOrigin(failure)
                    +" elapsedMillis="+elapsedMillis+" interrupted="+Thread.currentThread().isInterrupted()+"]",
                    AiInstallationVerificationFailure.diagnostic(stage,(stage.equals("IDENTITY")||stage.equals("PLATFORM"))?identityStep:"NONE",kind,failureOrigin(failure),failure instanceof SQLException sql?sql.getErrorCode():0,elapsedMillis),null);
        }
    }
    static void requireNoTokenOwnership(Connection review,List<Integer> tokens)throws SQLException {
        // Use the caller's actual tokens with independent catalog visibility. Check each catalog
        // once and stop looking as soon as any ownership or grant-option edge is found.
        String values=String.join(",",Collections.nCopies(tokens.size(),"(?)"));
        String sql="""
                WITH CallerTokens(Id) AS (SELECT Id FROM (VALUES %s) AS v(Id))
                SELECT CASE WHEN EXISTS(SELECT 1 FROM sys.schemas WHERE principal_id IN(SELECT Id FROM CallerTokens))
                  OR EXISTS(SELECT 1 FROM sys.objects WHERE principal_id IN(SELECT Id FROM CallerTokens))
                  OR EXISTS(SELECT 1 FROM sys.database_principals WHERE owning_principal_id IN(SELECT Id FROM CallerTokens))
                  OR EXISTS(SELECT 1 FROM sys.database_permissions WHERE grantee_principal_id IN(SELECT Id FROM CallerTokens) AND state='W')
                THEN 1 ELSE 0 END
                """.formatted(values);
        try(var query=review.prepareStatement(sql)) {
            query.setQueryTimeout(AcceptanceVerificationBudget.querySeconds(3));
            for(int i=0;i<tokens.size();i++)query.setInt(i+1,tokens.get(i));
            try(var rows=query.executeQuery()) {
                if(!rows.next()||rows.getInt(1)!=0||rows.wasNull()||rows.next())throw refused();
            }
        }
    }
    /** Same independently visible bodies and execution/ownership checks, with bounded transport. */
    static void verifyModules(Connection review,Properties definitions)throws SQLException {
        verifyModules(review,definitions,false);
    }

    private static void verifyModules(Connection review,Properties definitions,boolean dailyQuota)throws SQLException {
        var modules=definitions.stringPropertyNames().stream().filter(name->!name.equals("Source")).sorted().toList();
        for(int start=0;start<modules.size();start+=64) {
            var batch=modules.subList(start,Math.min(start+64,modules.size()));
            var cases=new ArrayList<String>();
            for(int index=0;index<batch.size();index++)cases.add("WHEN o.name=? THEN "+index);
            String sql="SELECT CASE "+String.join(" ",cases)+" ELSE -1 END AS ModuleOrdinal,m.definition,m.execute_as_principal_id,"
                    +"COALESCE(o.principal_id,s.principal_id) AS OwnerPrincipalId FROM sys.objects o JOIN sys.schemas s ON s.schema_id=o.schema_id "
                    +"JOIN sys.sql_modules m ON m.object_id=o.object_id WHERE s.name='dbo' AND o.name IN("
                    +String.join(",",Collections.nCopies(batch.size(),"?"))+")";
            if(dailyQuota && batch.contains("AiDataAdmitV1"))sql=AiDailyQuotaCatalog.moduleQuery(sql);
            try(var query=review.prepareStatement(sql)) {
                query.setQueryTimeout(AcceptanceVerificationBudget.querySeconds(3));
                for(int index=0;index<batch.size();index++) {
                    query.setString(index+1,batch.get(index));query.setString(batch.size()+index+1,batch.get(index));
                }
                var seen=new HashSet<Integer>();
                try(var rows=query.executeQuery()) {
                    while(rows.next()) {
                        int index=rows.getInt(1);
                        if(rows.wasNull()||index<0||index>=batch.size()||!seen.add(index))throw refused();
                        String module=batch.get(index),body=rows.getString(2);
                        int execution=rows.getInt(3);boolean callerIdentity=rows.wasNull();
                        if(body==null||!Objects.equals(definitions.getProperty(module),HexFormat.of().formatHex(AiSql.hash(body.getBytes(StandardCharsets.UTF_16LE))))||rows.getInt(4)!=1)throw refused();
                        if(module.equals("AiDataLocateAccessOwnerV1")?callerIdentity||execution!=-2:!callerIdentity)throw refused();
                    }
                }
                if(seen.size()!=batch.size())throw refused();
            }
        }
    }

    /** Pin every original UTC sample and compare the same SQL wall time, without 28 round trips. */
    static void verifyTimeZones(Connection review,ZoneId zone,String sqlZone)throws SQLException {
        var samples=new ArrayList<Instant>();
        for(int year=2025;year<=2028;year++)for(int month:List.of(1,3,4,7,10,11,12))
            samples.add(LocalDate.of(year,month,15).atStartOfDay(ZoneOffset.UTC).toInstant());
        var values=new ArrayList<String>();
        for(int index=0;index<samples.size();index++)values.add("("+index+",?)");
        String sql="SELECT v.SampleOrdinal,CONVERT(datetime2(7),(CONVERT(datetime2(7),v.SampleUtc) AT TIME ZONE 'UTC') AT TIME ZONE ?) "
                +"FROM (VALUES "+String.join(",",values)+") AS v(SampleOrdinal,SampleUtc)";
        try(var query=review.prepareStatement(sql)) {
            query.setQueryTimeout(AcceptanceVerificationBudget.querySeconds(3));query.setString(1,sqlZone);
            for(int index=0;index<samples.size();index++)com.shale.data.util.UtcJdbcTimestamp.set(query,index+2,samples.get(index));
            var seen=new HashSet<Integer>();
            try(var rows=query.executeQuery()) {
                while(rows.next()) {
                    int index=rows.getInt(1);
                    if(rows.wasNull()||index<0||index>=samples.size()||!seen.add(index))throw refused();
                    var actual=rows.getTimestamp(2);
                    if(actual==null||!actual.toLocalDateTime().equals(LocalDateTime.ofInstant(samples.get(index),zone)))throw refused();
                }
            }
            if(seen.size()!=samples.size())throw refused();
        }
    }
    // Inspect a bounded cause/next-exception graph without emitting messages, states or class names.
    static String failureOrigin(Throwable failure) {
        var pending=new java.util.ArrayDeque<Throwable>();
        var seen=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Throwable,Boolean>());
        pending.add(failure);
        for(int n=0;n<16&&!pending.isEmpty();n++) {
            Throwable item=pending.removeFirst();
            if(!seen.add(item))continue;
            if(item instanceof java.net.UnknownHostException)return "DNS";
            if(item instanceof javax.net.ssl.SSLException)return "TLS";
            if(item instanceof java.net.SocketTimeoutException)return "NETWORK_TIMEOUT";
            if(item instanceof java.net.ConnectException)return "NETWORK_CONNECT";
            if(item instanceof java.net.SocketException)return "NETWORK_SOCKET";
            if(item.getCause()!=null)pending.addLast(item.getCause());
            if(item instanceof SQLException sql&&sql.getNextException()!=null)pending.addLast(sql.getNextException());
        }
        return "UNCLASSIFIED";
    }
    private record Identity(byte[] sid,String login,String database,String user,int userId,int sysadmin,String server) {}
    enum Platform { SQL_SERVER_OR_MI, AZURE_SQL_DATABASE }
    static Platform platform(Connection c)throws SQLException {
        try(var s=statement(c);var r=s.executeQuery("SELECT CONVERT(int,SERVERPROPERTY('EngineEdition'))")) {
            if(!r.next())throw refused();int edition=r.getInt(1);if(r.wasNull()||r.next())throw refused();
            return platform(edition);
        }
    }
    static Platform platform(int edition) {
        return switch(edition) {case 2,3,4,8 -> Platform.SQL_SERVER_OR_MI;case 5 -> Platform.AZURE_SQL_DATABASE;default -> throw refused();};
    }
    private static Identity identity(Connection c,Platform platform)throws SQLException {
        return identity(c,platform,true);
    }
    private static Identity identity(Connection c,Platform platform,boolean requireCatalogIdentity)throws SQLException {
        if(platform==Platform.AZURE_SQL_DATABASE) {
            // Only existing forbidden-source SID comparisons may avoid catalog visibility.
            // Caller/verifier identity and contained-auth checks remain independently catalogued.
            String identityView=requireCatalogIdentity?"sys.database_principals":"sys.user_token";
            try(var s=statement(c);var r=s.executeQuery("SELECT sid,ORIGINAL_LOGIN(),DB_NAME(),USER_NAME(),USER_ID(),CONVERT(nvarchar(128),SERVERPROPERTY('ServerName')) FROM "+identityView+" WHERE principal_id=USER_ID()")) {
                if(!r.next())throw refused();var result=new Identity(r.getBytes(1),r.getString(2),r.getString(3),r.getString(4),r.getInt(5),0,r.getString(6));
                if(result.sid()==null||result.sid().length==0||result.user()==null||result.login()==null||result.server()==null||result.server().isBlank()||r.next())throw refused();return result;
            }
        }
        try(var s=statement(c);var r=s.executeQuery("SELECT SUSER_SID(),ORIGINAL_LOGIN(),DB_NAME(),USER_NAME(),USER_ID(),IS_SRVROLEMEMBER('sysadmin')")) {
            if(!r.next())throw refused();var result=new Identity(r.getBytes(1),r.getString(2),r.getString(3),r.getString(4),r.getInt(5),r.getInt(6),null);if(r.wasNull()||result.sid()==null||r.next())throw refused();return result;
        }
    }
    // Both the authenticated session and the independent full catalog must agree. Names alone
    // cannot select the model: INSTANCE, EXTERNAL, group, certificate and WITHOUT LOGIN users fail.
    private static void contained(Connection session,Connection review,Identity identity)throws SQLException {
        if(identity.userId()<=4||!identity.user().equals(identity.login()))throw refused();
        // Prove how THIS session authenticated, not just how a same-named catalog user was
        // provisioned. Own-session visibility needs no VIEW DATABASE STATE/server role.
        requireOne(session,"SELECT COUNT(*) FROM sys.dm_exec_sessions WHERE session_id=@@SPID AND authenticating_database_id=DB_ID() AND original_security_id=(SELECT sid FROM sys.database_principals WHERE principal_id=USER_ID())");
        String sql="SELECT sid,type,authentication_type FROM sys.database_principals WHERE principal_id=? AND name=?";
        for(Connection c:List.of(session,review))try(var p=c.prepareStatement(sql)) {
            p.setQueryTimeout(AcceptanceVerificationBudget.querySeconds(3));p.setInt(1,identity.userId());p.setString(2,identity.user());
            try(var r=p.executeQuery()) {
                if(!r.next()||!Arrays.equals(identity.sid(),r.getBytes(1))||!"S".equals(r.getString(2))||r.getInt(3)!=2||r.wasNull()||r.next())throw refused();
            }
        }
    }
    static void azureIsolation(Connection review)throws SQLException {
        requireCatalogVisibility(review);
        azureExternalRoutes(review);
    }
    private static void requireCatalogVisibility(Connection review)throws SQLException {
        requireOne(review,"SELECT HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','VIEW DEFINITION')");
    }
    private static void azureExternalRoutes(Connection review)throws SQLException {
        // VIEW DEFINITION covers these catalogs. Credentials have a different visibility rule:
        // never query their filtered catalog here and claim absence (see Stage 0 operator gate).
        // Reject all synonyms, including unresolved names; do not parse identifier strings.
        requireZero(review,"""
                SELECT CASE WHEN EXISTS(SELECT 1 FROM sys.external_data_sources)
                  OR EXISTS(SELECT 1 FROM sys.external_tables)
                  OR EXISTS(SELECT 1 FROM sys.synonyms)
                  OR EXISTS(SELECT 1 FROM sys.sql_expression_dependencies
                            WHERE referenced_server_name IS NOT NULL OR referenced_database_name IS NOT NULL)
                  OR EXISTS(SELECT 1 FROM sys.databases WHERE database_id=DB_ID()
                            AND (is_trustworthy_on<>0 OR is_db_chaining_on<>0))
                THEN 1 ELSE 0 END
                """);
    }
    static void publicAuthority(Connection review)throws SQLException {
        // Exact verifier role/own grants do not exclude authority inherited through public.
        // Keep ordinary system metadata/context facilities, but refuse application reads,
        // EXECUTEs, schema/database authority and every public grant option. Negative
        // system IDs include engine compatibility catalog views absent from sys.all_objects.
        try(var s=statement(review);var r=s.executeQuery("""
                SELECT COUNT(*) FROM sys.database_permissions p
                LEFT JOIN sys.all_objects o ON p.class=1 AND o.object_id=p.major_id
                WHERE p.grantee_principal_id=DATABASE_PRINCIPAL_ID('public')
                  AND (p.state='D' AND p.permission_name LIKE '%DEFINITION%'
                    OR p.state IN('G','W') AND (p.state='W' OR NOT(
                    p.class=0 AND p.permission_name IN('CONNECT','VIEW ANY COLUMN ENCRYPTION KEY DEFINITION','VIEW ANY COLUMN MASTER KEY DEFINITION')
                    OR p.class=1 AND p.permission_name IN('SELECT','EXECUTE','VIEW DEFINITION')
                      AND OBJECT_SCHEMA_NAME(p.major_id) IN('sys','INFORMATION_SCHEMA')
                      AND (COALESCE(o.is_ms_shipped,0)=1 OR p.major_id<0 AND p.permission_name='SELECT')
                    OR p.class IN(1,3) AND p.permission_name='VIEW DEFINITION')))
                """)) {
            if(!r.next()||r.getInt(1)!=0||r.wasNull()||r.next())throw refused();
        }
    }
    private static void requireOne(Connection c,String sql)throws SQLException {requireCount(c,sql,1);}
    private static void requireZero(Connection c,String sql)throws SQLException {requireCount(c,sql,0);}
    private static void requireCount(Connection c,String sql,int expected)throws SQLException {
        try(var s=statement(c);var r=s.executeQuery(sql)) {
            if(!r.next()||r.getInt(1)!=expected||r.wasNull()||r.next())throw refused();
        }
    }
    static Set<String> allowed(Connection c,String object,String scope,Set<String> allow)throws SQLException {
        var actual=new HashSet<String>();
        try(var p=c.prepareStatement("SELECT permission_name FROM sys.fn_my_permissions(?,?)")) {
            p.setQueryTimeout(AcceptanceVerificationBudget.querySeconds(3));p.setString(1,object);p.setString(2,scope);
            try(var r=p.executeQuery()) {
                while(r.next()) {
                    String permission=r.getString(1);
                    // Azure/SQL 2022 exposes these children of the already-required VIEW DEFINITION.
                    boolean impliedDefinition=allow.contains("VIEW DEFINITION")
                            &&Set.of("VIEW SECURITY DEFINITION","VIEW PERFORMANCE DEFINITION").contains(permission);
                    if(!allow.contains(permission)&&!impliedDefinition)throw refused();
                    actual.add(permission);
                }
            }
        } catch(SQLException denied) {
            // Complete verifier inventory identifies the object; an invisible object has no effective permission.
            if(denied.getErrorCode()!=15151||!allow.isEmpty())throw denied;
        }
        return actual;
    }
    private static Statement statement(Connection c)throws SQLException {var s=c.createStatement();s.setQueryTimeout(AcceptanceVerificationBudget.querySeconds(3));return s;}
    private static IllegalStateException refused(){return new IllegalStateException("AI Case datasource attestation failed closed.");}
}
