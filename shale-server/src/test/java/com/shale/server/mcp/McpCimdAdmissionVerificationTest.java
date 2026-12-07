package com.shale.server.mcp;
import com.shale.data.security.ai.*;

import java.lang.reflect.Proxy;
import java.sql.*;
import java.util.concurrent.atomic.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Scripted transport only: fresh SQL credential resolution, never a claim of native catalog validity. */
class McpCimdAdmissionVerificationTest {
    @Test void combinedStartupVerifiesThePredecessorOnceBeforePublishingEitherBoundary()throws Exception {
        var env=new MockEnvironment();
        env.setActiveProfiles("azure");
        env.setProperty("shale.ai.cimd.enabled","true");
        env.setProperty("shale.ai.cimd.contract-version","DCR_V3");
        env.setProperty("shale.ai.data.contract-version","V2");
        env.setProperty("shale.ai.data.database","db");
        for(String prefix:java.util.List.of("shale.ai.data","shale.ai.data.verifier","shale.ai.oauth.bootstrap")) {
            env.setProperty(prefix+".jdbc-url","jdbc:sqlserver://127.0.0.1:1;databaseName=db");
            env.setProperty(prefix+".username","unused");
            env.setProperty(prefix+".password","unused");
        }
        var sources=mock(com.shale.data.config.DataSources.class);
        var unused=mock(DataSource.class);
        when(sources.aiCaseData()).thenReturn(unused);
        when(sources.auth()).thenReturn(unused);
        when(sources.runtime()).thenReturn(unused);
        var identity=new com.shale.server.oauth.McpOAuthProperties("https://shale.example",
                com.shale.server.oauth.McpOAuthProperties.Identity.PRODUCTION,false);
        var queries=new AtomicInteger();var drift=new AtomicBoolean();
        var caller=source(false,queries,drift);var reviewer=source(true,queries,drift);
        var connections=new CimdCaseConnections(d->caller,d->reviewer);
        try(var attestations=mockConstruction(AiCaseDataAttestation.class);
            var predecessor=new McpAiCaseData(env,identity,sources)) {
            assertTrue(attestations.constructed().isEmpty(),"The combined verifier owns the startup pass");
            try(var external=new McpCimdConfiguration().cimdCaseData(predecessor,connections,identity,env)) {
                assertEquals(1,attestations.constructed().size());
                verify(attestations.constructed().getFirst()).verify();
                assertEquals(6,queries.get());
                predecessor.requireInstallationReady();
                external.requireInstallationReady();
                var provider=mock(org.springframework.beans.factory.ObjectProvider.class);
                when(provider.getIfAvailable()).thenReturn(external);
                try(var monitor=new McpTransportConfiguration().mcpInstallationMonitor(predecessor,provider)) {
                    drift.set(true);
                    monitor.refresh();
                    assertThrows(AiInstallationReadiness.Unavailable.class,predecessor::requireInstallationReady);
                    assertThrows(AiInstallationReadiness.Unavailable.class,external::requireInstallationReady);

                    drift.set(false);
                    assertThrows(AiInstallationReadiness.Unavailable.class,predecessor::requireInstallationReady);
                    assertThrows(AiInstallationReadiness.Unavailable.class,external::requireInstallationReady);
                    monitor.refresh();
                    predecessor.requireInstallationReady();
                    external.requireInstallationReady();
                    assertEquals(3,attestations.constructed().size(),"Recovery must rerun the predecessor and external proof");
                }
                assertThrows(AiInstallationReadiness.Unavailable.class,external::requireInstallationReady);
            }
            verifyNoInteractions(unused);
        }
    }

    @Test void lifecycleUsesSeparateInspectionProvidersWhileAdmissionKeepsRequestSource()throws Exception {
        var queries=new AtomicInteger();var drift=new AtomicBoolean();
        var requestSource=mock(DataSource.class);var requestCatalog=mock(DataSource.class);
        var installSource=source(false,queries,drift);var installCatalog=source(true,queries,drift);
        var predecessor=mock(AiCaseDataAttestation.class);
        try(var access=mockStatic(AiCaseDataAccess.class);
            var data=new AiCimdCaseData(d->predecessor,d->requestSource,d->requestCatalog,"db",
                "https://shale.test/oauth/mcp","https://shale.test/mcp",AiExternalContract.DCR_V3,
                d->installSource,d->installCatalog)) {
            assertEquals(6,queries.get(),"Azure external verification uses four identity probes, reviewer authority and one catalog batch");verifyNoInteractions(requestSource,requestCatalog);
            long deadline=System.nanoTime()+10_000_000_000L;
            var proof=mock(AiCaseDataRequest.class);
            access.when(()->AiCaseDataAccess.authenticate(requestSource,"token","https://shale.test/oauth/mcp",
                "https://shale.test/mcp",deadline,AiCaseDataAccess.Namespace.EXTERNAL_V2)).thenReturn(proof);
            assertSame(proof,data.authenticate("token",deadline));
            int before=queries.get();data.ready(com.shale.data.config.InstallationVerificationBudget.deadline());
            assertEquals(6,queries.get()-before);verifyNoInteractions(requestSource,requestCatalog);
        }
    }

    @Test void externalAdmissionUsesLiveCredentialResolutionWithoutRepeatingCatalogInspection()throws Exception {
        var queries=new AtomicInteger();var drift=new AtomicBoolean();
        var caller=source(false,queries,drift);var reviewer=source(true,queries,drift);
        var predecessor=mock(AiCaseDataAttestation.class);
        try(var access=mockStatic(AiCaseDataAccess.class);
            var data=new AiCimdCaseData(d->predecessor,d->caller,d->reviewer,"db","https://shale.test/oauth/mcp","https://shale.test/mcp",AiExternalContract.DCR_V3)) {
            int startupQueries=queries.get();assertTrue(startupQueries>0);verify(predecessor).verify();
            long deadline=System.nanoTime()+10_000_000_000L;String token="a".repeat(43);var proof=mock(AiCaseDataRequest.class);
            access.when(()->AiCaseDataAccess.authenticate(caller,token,"https://shale.test/oauth/mcp","https://shale.test/mcp",deadline,AiCaseDataAccess.Namespace.EXTERNAL_V2))
                .thenReturn(proof).thenThrow(new SecurityException("Synthetic expired/revoked token"));
            assertSame(proof,data.authenticate(token,deadline));
            assertThrows(SecurityException.class,()->data.authenticate(token,deadline));
            assertEquals(startupQueries,queries.get(),"An RPC must not inspect system catalogs");
            verify(predecessor,times(1)).verify();
            access.verify(()->AiCaseDataAccess.authenticate(caller,token,"https://shale.test/oauth/mcp","https://shale.test/mcp",deadline,AiCaseDataAccess.Namespace.EXTERNAL_V2),times(2));
            data.requireInstallationReady();
            drift.set(true);assertThrows(IllegalStateException.class,()->data.ready(deadline));
            drift.set(false);assertThrows(AiInstallationReadiness.Unavailable.class,()->data.authenticate(token,deadline));
            data.ready(com.shale.data.config.InstallationVerificationBudget.deadline());
            data.requireInstallationReady();
        }
    }
    private static DataSource source(boolean review,AtomicInteger queries,AtomicBoolean drift)throws Exception {
        var data=mock(DataSource.class);var connection=mock(Connection.class);
        when(data.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenAnswer(call->{
            var statement=mock(Statement.class);
            when(statement.getUpdateCount()).thenReturn(-1);
            when(statement.execute(anyString())).thenAnswer(query->{
                queries.incrementAndGet();if(drift.get()&&((String)query.getArgument(0)).length()>10000)throw new SQLException("PRIVATE_SENTINEL","private",59804);return false;
            });
            when(statement.executeQuery(anyString())).thenAnswer(query->{
                queries.incrementAndGet();String sql=query.getArgument(0);
                if(sql.startsWith("SELECT DB_NAME"))return rows(new Object[]{"db",review?"reviewer":"caller",10,0,0,null,null,5,"synthetic-server",new byte[]{(byte)(review?2:1)}});
                if(sql.contains("sys.user_token"))return rows(new Object[]{review?"reviewer":"caller"},new Object[]{"public"},new Object[]{review?"AiCimdAuthorizationCatalogV1":"AiExternalCaseRuntimeV2"});
                throw new AssertionError("Unexpected metadata query in scripted verifier");
            });return statement;
        });return data;
    }
    private static ResultSet rows(Object[]... values) {
        int[] position={-1};boolean[] wasNull={false};
        return (ResultSet)Proxy.newProxyInstance(ResultSet.class.getClassLoader(),new Class<?>[]{ResultSet.class},(proxy,method,args)->{
            if(method.getName().equals("next"))return ++position[0]<values.length;
            if(method.getName().equals("wasNull"))return wasNull[0];
            if(method.getName().startsWith("get")&&args!=null&&args[0] instanceof Integer index) {
                Object value=values[position[0]][index-1];wasNull[0]=value==null;
                return switch(method.getName()){case "getInt"->value==null?0:((Number)value).intValue();case "getString"->value==null?null:value.toString();default->value;};
            }
            return null;
        });
    }
}
