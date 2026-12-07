package com.shale.server.mcp;
import com.shale.data.security.ai.*;

import java.lang.reflect.Proxy;
import java.sql.*;
import java.util.concurrent.*;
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
        env.setProperty("shale.ai.cimd.contract-version","UNTIL_REVOKED_V1");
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
        var catalogCheckpoint=new AtomicReference<Runnable>(()->{});
        var requestSource=mock(DataSource.class);
        var caller=source(false,queries,drift,"AiPersistentCaseRuntimeV1",()->{});
        var reviewer=source(true,queries,drift,"AiPersistentCaseRuntimeV1",()->catalogCheckpoint.get().run());
        var connections=new CimdCaseConnections(d->requestSource,d->reviewer,d->caller,d->reviewer);
        try(var attestations=mockConstruction(AiCaseDataAttestation.class);
            var predecessor=new McpAiCaseData(env,identity,sources)) {
            assertTrue(attestations.constructed().isEmpty(),"The combined verifier owns the startup pass");
            try(var external=new McpCimdConfiguration().cimdCaseData(predecessor,connections,identity,env)) {
                assertEquals(1,attestations.constructed().size());
                verify(attestations.constructed().getFirst()).verify();
                assertEquals(7,queries.get(),"Both persistent authorization batches must execute");
                predecessor.requireInstallationReady();
                external.requireInstallationReady();
                var scheduler=mock(ScheduledExecutorService.class);
                var scheduled=org.mockito.ArgumentCaptor.forClass(Runnable.class);
                try(var monitor=new McpInstallationMonitor(McpInstallationMonitor.Scope.CASE_AND_EXTERNAL,
                        ()->external.ready(com.shale.data.config.InstallationVerificationBudget.deadline()),
                        predecessor::close,scheduler);
                    var foreground=Executors.newSingleThreadExecutor()) {
                    verify(scheduler).scheduleWithFixedDelay(scheduled.capture(),eq(5L),eq(5L),eq(TimeUnit.MINUTES));
                    String token="a".repeat(43);
                    var legacy=mock(McpAiCaseData.class);
                    var healthyOverlaps=new AtomicInteger();
                    catalogCheckpoint.set(()->{
                        try {
                            foreground.submit(()->{
                                long deadline=System.nanoTime()+10_000_000_000L;
                                var proof=mock(AiCaseDataRequest.class);
                                try(var access=mockStatic(AiCaseDataAccess.class)) {
                                    access.when(()->AiCaseDataAccess.authenticate(requestSource,token,identity.issuer(),
                                            identity.resource(),deadline,AiCaseDataAccess.Namespace.UNTIL_REVOKED_V1)).thenReturn(proof);
                                    try(var result=McpTransportConfiguration.authenticateConfined(legacy,external,token,deadline)) {
                                        assertSame(proof,result);
                                    }
                                    verifyNoInteractions(legacy);
                                    healthyOverlaps.incrementAndGet();
                                }
                            }).get(5,TimeUnit.SECONDS);
                        } catch(Exception failure) { throw new AssertionError("Foreground authentication must finish while the verifier is in flight",failure); }
                    });
                    scheduled.getValue().run();
                    assertEquals(2,healthyOverlaps.get(),"Authenticate while each scheduled catalog batch is still in flight");

                    catalogCheckpoint.set(()->{});
                    drift.set(true);
                    scheduled.getValue().run();
                    assertThrows(AiInstallationReadiness.Unavailable.class,predecessor::requireInstallationReady);
                    assertThrows(AiInstallationReadiness.Unavailable.class,external::requireInstallationReady);

                    drift.set(false);
                    var closedCheckpoints=new AtomicInteger();
                    catalogCheckpoint.set(()->{
                        long deadline=System.nanoTime()+10_000_000_000L;
                        assertThrows(AiInstallationReadiness.Unavailable.class,()->predecessor.authenticate(token,deadline));
                        assertThrows(AiInstallationReadiness.Unavailable.class,()->external.authenticate(token,deadline));
                        closedCheckpoints.incrementAndGet();
                    });
                    scheduled.getValue().run();
                    assertEquals(2,closedCheckpoints.get(),"Both boundaries must remain closed through the last authorization batch");
                    predecessor.requireInstallationReady();
                    external.requireInstallationReady();
                    assertEquals(4,attestations.constructed().size(),"Recovery must rerun the predecessor and external proof");
                    verify(scheduler,never()).shutdownNow();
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
        return source(review,queries,drift,"AiExternalCaseRuntimeV2",()->{});
    }
    private static DataSource source(boolean review,AtomicInteger queries,AtomicBoolean drift,String callerRole,Runnable onCatalog)throws Exception {
        var data=mock(DataSource.class);var connection=mock(Connection.class);
        when(data.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenAnswer(call->{
            var statement=mock(Statement.class);
            when(statement.getUpdateCount()).thenReturn(-1);
            when(statement.execute(anyString())).thenAnswer(query->{
                queries.incrementAndGet();
                if(((String)query.getArgument(0)).length()>10000) {
                    onCatalog.run();
                    if(drift.get())throw new SQLException("PRIVATE_SENTINEL","private",59804);
                }
                return false;
            });
            when(statement.executeQuery(anyString())).thenAnswer(query->{
                queries.incrementAndGet();String sql=query.getArgument(0);
                if(sql.startsWith("SELECT DB_NAME"))return rows(new Object[]{"db",review?"reviewer":"caller",10,0,0,null,null,5,"synthetic-server",new byte[]{(byte)(review?2:1)}});
                if(sql.contains("sys.user_token"))return rows(new Object[]{review?"reviewer":"caller"},new Object[]{"public"},new Object[]{review?"AiCimdAuthorizationCatalogV1":callerRole});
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
