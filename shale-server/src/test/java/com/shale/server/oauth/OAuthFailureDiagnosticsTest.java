package com.shale.server.oauth;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.microsoft.sqlserver.jdbc.SQLServerError;
import com.microsoft.sqlserver.jdbc.SQLServerException;
import com.shale.data.security.ai.AiCimdOAuthStore;
import com.shale.data.security.ai.AiExternalContract;
import com.shale.data.security.ai.AiOAuthExchangeStore;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import java.sql.SQLTimeoutException;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OAuthFailureDiagnosticsTest {
    private final Logger logger=(Logger)LoggerFactory.getLogger(OAuthFailureDiagnostics.class);
    private final ListAppender<ILoggingEvent> events=new ListAppender<>();
    private Level previous;
    @BeforeEach void capture(){previous=logger.getLevel();logger.setLevel(Level.DEBUG);events.start();logger.addAppender(events);}
    @AfterEach void cleanup(){logger.detachAppender(events);logger.setLevel(previous);events.stop();SecurityContextHolder.clearContext();}
    @Test void sqlRejectionLogsOnlyClosedMetadataAndNeverTheThrowable() {
        OAuthFailureDiagnostics.rejected(OAuthFailureDiagnostics.Stage.CODE_EXCHANGE,
                new IllegalStateException("SENSITIVE_CODE_VERIFIER",new SQLException("SENSITIVE_SQL_TOKEN", "S0001",58503)));
        assertEquals("SHALE_MCP_OAUTH_FAILURE stage=CODE_EXCHANGE reason=SQL_REJECTED sqlCode=58503 sqlState=S0001",events.list.getFirst().getFormattedMessage());
        assertEquals(Level.WARN,events.list.getFirst().getLevel());
        sanitized();
    }
    @Test void invalidSqlStateCannotInjectLogContent() {
        OAuthFailureDiagnostics.rejected(OAuthFailureDiagnostics.Stage.APPROVAL,
                new IllegalStateException("SENSITIVE",new SQLTimeoutException("SENSITIVE","SENSITIVE\nforged",-2)));
        assertTrue(events.list.getFirst().getFormattedMessage().endsWith("reason=SQL_TIMEOUT sqlCode=-2 sqlState=UNKNOWN"));
        sanitized();
    }
    @Test void followsDriverNextExceptionWithoutLoggingWrapperText() {
        var wrapper=new SQLException("SENSITIVE");wrapper.setNextException(new SQLException("SENSITIVE","42000",229));
        OAuthFailureDiagnostics.rejected(OAuthFailureDiagnostics.Stage.CLIENT_AUTH,new IllegalStateException("SENSITIVE",wrapper));
        assertTrue(events.list.getFirst().getFormattedMessage().endsWith("sqlCode=229 sqlState=42000"));sanitized();
    }
    @Test void cyclicCausesCannotHangDenialHandling() {
        var first=new IllegalStateException("SENSITIVE");var second=new IllegalStateException("SENSITIVE",first);first.initCause(second);
        assertTimeoutPreemptively(Duration.ofSeconds(1),()->OAuthFailureDiagnostics.rejected(OAuthFailureDiagnostics.Stage.AUTHORIZE,first));
        assertEquals(1,events.list.size());sanitized();
    }
    @Test void expectedInvalidGrantIsDebugOnly() {
        OAuthFailureDiagnostics.rejected(OAuthFailureDiagnostics.Stage.CODE_EXCHANGE,new SecurityException("SENSITIVE"));
        assertEquals(Level.DEBUG,events.list.getFirst().getLevel());
        assertTrue(events.list.getFirst().getFormattedMessage().contains("reason=SECURITY sqlCode=0 sqlState=NONE"));sanitized();
    }
    @Test void browserUnavailableKeeps503AndClearsHumanContext() throws Exception {
        var human=mock(ShaleOAuthHuman.class);
        when(human.authenticate(any())).thenReturn(new ShaleOAuthHuman.Identity(7,71,UUID.randomUUID()));
        var request=new MockHttpServletRequest("POST","/oauth/mcp/authorize");
        var response=new MockHttpServletResponse();
        new OAuthHumanFilter(human,null).doFilter(request,response,(q,s)->{throw new IllegalStateException("SENSITIVE",new SQLException("SENSITIVE","S0001",58503));});
        assertEquals(503,response.getStatus());assertEquals("",response.getContentAsString());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        assertTrue(events.list.getFirst().getFormattedMessage().contains("stage=AUTHORIZE"));sanitized();
    }
    @Test void neutralMetadataAcquisitionFailureRetainsOnlySafeSqlDetails() throws Exception {
        var source = mock(DataSource.class);
        when(source.getConnection()).thenThrow(new SQLException("SENSITIVE_PASSWORD", "08S01", 40613));
        var runtime = new CimdRuntimeConnections(Map.of("metadata", source), "Synthetic");

        var response = authorize(() -> store(runtime.neutral("metadata"))
                .resolvePublication("https://client.example/SENSITIVE", new byte[32], 1));

        assertBrowserFailure(response, "CONNECTION_ACQUIRE", "sqlCode=40613 sqlState=08S01");
        var failure = assertThrows(IllegalStateException.class, runtime.neutral("metadata")::requireConnection);
        assertNull(failure.getCause(), "The raw JDBC exception must not escape the lease wrapper");
    }

    @Test void failedSessionSetupClosesLeaseAndNeverExecutesBrowserProcedure() throws Exception {
        var physical = mock(Connection.class);
        var setup = mock(PreparedStatement.class);
        when(physical.prepareStatement(contains("ShaleClientId"))).thenReturn(setup);
        when(setup.execute()).thenThrow(new SQLTimeoutException("SENSITIVE_SQL_PARAMETERS", "HYT00", -2));

        var browser = browser(singleSource(physical));
        var response = authorize(() -> load(browser));

        assertBrowserFailure(response, "SESSION_SETUP", "reason=SQL_TIMEOUT sqlCode=-2 sqlState=HYT00");
        verify(setup).setInt(1, 7);
        verify(setup).setQueryTimeout(5);
        verify(setup).close();
        verify(physical).close();
        verify(physical, never()).prepareStatement(contains("PrincipalUserId"));
        verify(physical, never()).prepareCall(anyString());
    }

    @Test void exhaustedPoolIsAnAcquisitionFailureAndDoesNotRunSessionSetup() throws Exception {
        var physical = mock(Connection.class);
        when(physical.isValid(anyInt())).thenReturn(true);
        var config = new HikariConfig();
        config.setPoolName("synthetic-oauth-test");
        config.setDataSource(singleSource(physical));
        config.setMaximumPoolSize(1);
        config.setConnectionTimeout(250);

        try (var pool = new HikariDataSource(config); var held = pool.getConnection()) {
            assertEquals(1, pool.getHikariPoolMXBean().getActiveConnections());
            var response = authorize(() -> load(browser(pool)));
            assertBrowserFailure(response, "CONNECTION_ACQUIRE", "sqlCode=0");
            verify(physical, never()).prepareStatement(anyString());
            verify(physical, never()).prepareCall(anyString());
            assertEquals(1, pool.getHikariPoolMXBean().getActiveConnections());
        }
    }

    @Test void browserProcedureTimeoutIsSeparateFromSuccessfulSessionSetup() throws Exception {
        var physical = mock(Connection.class);
        var tenantSetup = mock(PreparedStatement.class);
        var userSetup = mock(PreparedStatement.class);
        var statement = mock(CallableStatement.class);
        when(physical.prepareStatement(contains("ShaleClientId"))).thenReturn(tenantSetup);
        when(physical.prepareStatement(contains("PrincipalUserId"))).thenReturn(userSetup);
        when(physical.getAutoCommit()).thenReturn(true);
        when(physical.prepareCall(contains("AiPersistentLoadClientV1"))).thenReturn(statement);
        when(statement.execute()).thenThrow(new SQLTimeoutException("SENSITIVE_TOKEN", "HYT01", -2));

        var browser = browser(singleSource(physical));
        var response = authorize(() -> load(browser));

        assertBrowserFailure(response, "SQL_CALL", "reason=SQL_TIMEOUT sqlCode=-2 sqlState=HYT01");
        var ordered = inOrder(tenantSetup, userSetup, statement, physical);
        ordered.verify(tenantSetup).setInt(1, 7);
        ordered.verify(tenantSetup).execute();
        ordered.verify(userSetup).setInt(1, 71);
        ordered.verify(userSetup).execute();
        ordered.verify(statement).setQueryTimeout(5);
        ordered.verify(statement).execute();
        ordered.verify(statement).close();
        ordered.verify(physical).close();
        verify(physical, never()).commit();
    }

    @Test void concurrentVerifierIdentityProbeUsesItsOwnSourceAndDoesNotMaskBrowserFailure() throws Exception {
        var requestSource = mock(DataSource.class);
        when(requestSource.getConnection()).thenThrow(new SQLException("SENSITIVE_BROWSER", "08S01", 40613));
        var probe = new CimdRuntimeConfigurationTest.ScriptedSource("browser", "AiExternalOAuthBrowserV2");
        var predecessor = new CimdRuntimeConfigurationTest.ScriptedSource("predecessor", "unused");
        var verifierSource = mock(DataSource.class);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(verifierSource.getConnection()).thenAnswer(invocation -> {
            entered.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("Verifier probe did not resume");
            return probe.source.getConnection();
        });
        var runtime = new CimdRuntimeConnections(Map.of("browser", requestSource),
                Map.of("browser", verifierSource), "Synthetic");
        var browser = store(runtime.scoped("browser", new AiOAuthExchangeStore.Owner(7, 71)));

        try (var executor = Executors.newSingleThreadExecutor()) {
            var verification = executor.submit(
                    () -> runtime.verifyIsolation(Map.of("browser", "AiExternalOAuthBrowserV2"), List.of(predecessor.source)));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS), "Installation identity probe must be in flight");
                var response = authorize(() -> load(browser));
                assertBrowserFailure(response, "CONNECTION_ACQUIRE", "sqlCode=40613 sqlState=08S01");
                assertFalse(verification.isDone());
                verify(requestSource, times(1)).getConnection();
            } finally {
                release.countDown();
            }
            verification.get(5, TimeUnit.SECONDS);
            verify(verifierSource, times(1)).getConnection();
        }
    }

    private MockHttpServletResponse authorize(Runnable browserOperation) throws Exception {
        var human = mock(ShaleOAuthHuman.class);
        when(human.authenticate(any())).thenReturn(new ShaleOAuthHuman.Identity(7, 71, UUID.randomUUID()));
        var request = new MockHttpServletRequest("GET", "/oauth/mcp/authorize");
        request.addHeader("X-Shale-Operation-Id", "SENSITIVE_UNTRUSTED_CORRELATION");
        request.setParameter("state", "SENSITIVE_STATE");
        var response = new MockHttpServletResponse();
        new OAuthHumanFilter(human, null).doFilter(request, response, (req, res) -> browserOperation.run());
        return response;
    }

    private void assertBrowserFailure(MockHttpServletResponse response, String failureStage, String expected) throws Exception {
        assertEquals(503, response.getStatus());
        assertEquals("", response.getContentAsString());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        var correlation = UUID.fromString(response.getHeader("X-Shale-Operation-Id"));
        assertEquals(1, events.list.size());
        var line = events.list.getFirst().getFormattedMessage();
        assertTrue(line.contains("stage=AUTHORIZE "), line);
        assertTrue(line.contains("failedStage=" + failureStage + " "), line);
        assertTrue(line.contains(expected), line);
        assertTrue(line.matches(".* elapsedMillis=[0-9]+ leaseMillis=(?:[0-9]+|NONE) correlation=" + correlation), line);
        sanitized();
    }

    private static DataSource singleSource(Connection connection) throws SQLException {
        var source = mock(DataSource.class);
        when(source.getConnection()).thenReturn(connection);
        return source;
    }

    private static AiCimdOAuthStore browser(DataSource source) {
        var runtime = new CimdRuntimeConnections(Map.of("browser", source), "Synthetic");
        return store(runtime.scoped("browser", new AiOAuthExchangeStore.Owner(7, 71)));
    }

    private static AiCimdOAuthStore store(com.shale.core.runtime.DbSessionProvider db) {
        return new AiCimdOAuthStore(db, "https://shale.example/oauth/mcp", "https://shale.example/mcp",
                AiExternalContract.UNTIL_REVOKED_V1);
    }

    private static void load(AiCimdOAuthStore browser) {
        browser.loadClient("https://client.example/SENSITIVE", ShaleOAuthHuman.current().session());
    }
    @Test void exchangeSqlFailureKeepsInvalidGrantAndRemovesRequestState() {
        var lifecycle=mock(CimdOAuthLifecycle.class);var state=mock(CimdOAuthLifecycle.Exchange.class);
        var request=new MockHttpServletRequest("POST","/oauth/mcp/token");
        request.setParameter("client_id","https://client.test/SENSITIVE");request.setParameter("grant_type","authorization_code");
        request.setParameter("code","SENSITIVE_CODE");request.setParameter("redirect_uri","https://client.test/SENSITIVE");request.setParameter("code_verifier","SENSITIVE_VERIFIER");
        String attribute=CimdOAuthProviders.class.getName()+".exchange";request.setAttribute(attribute,state);
        when(lifecycle.redeem(eq(state),anyString(),anyString(),anyString())).thenThrow(new IllegalStateException("SENSITIVE",new SQLException("SENSITIVE","S0001",58503)));
        var provider=new CimdOAuthProviders(lifecycle,()->request).grants();
        var failure=assertThrows(OAuth2AuthenticationException.class,()->provider.authenticate(null));
        assertEquals("invalid_grant",failure.getError().getErrorCode());assertNull(request.getAttribute(attribute));
        verify(lifecycle,times(1)).redeem(state,"SENSITIVE_CODE","https://client.test/SENSITIVE","SENSITIVE_VERIFIER");
        assertTrue(events.list.getFirst().getFormattedMessage().contains("stage=CODE_EXCHANGE"));sanitized();
    }
    @Test void refreshClientFailureKeepsWireErrorAndIdentifiesTheAllowlistedSqlSource() {
        var lifecycle=mock(CimdOAuthLifecycle.class);
        var request=new MockHttpServletRequest("POST","/oauth/mcp/token");
        request.setParameter("client_id","https://client.test/SENSITIVE");
        request.setParameter("grant_type","refresh_token");
        request.setParameter("refresh_token","SENSITIVE_REFRESH");
        var rejected=new IllegalStateException("SENSITIVE",sqlServerError("dbo.AiPersistentRememberedRequireLifetimeV1"));
        when(lifecycle.authenticateExchange(anyString(),anyString(),eq("REFRESH"),eq("none"),isNull()))
                .thenThrow(rejected);
        var input=new org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken(
                request.getParameter("client_id"),org.springframework.security.oauth2.core.ClientAuthenticationMethod.NONE,
                null,java.util.Map.of());
        var provider=new CimdOAuthProviders(lifecycle,()->request).clients();
        var failure=assertThrows(OAuth2AuthenticationException.class,()->provider.authenticate(input));
        assertEquals("server_error",failure.getError().getErrorCode());
        assertEquals("SHALE_MCP_OAUTH_FAILURE stage=CLIENT_AUTH reason=SQL_REJECTED sqlCode=59101 sqlState=S0001 "
                + "flow=REFRESH_TOKEN sqlProcedure=AiPersistentRememberedRequireLifetimeV1",
                events.list.getFirst().getFormattedMessage());
        sanitized();
    }
    @Test void managementLogsA503WithoutArbitraryProcedureNamesOrAnyExceptionText() throws Exception {
        var fixture=RememberedConnectionControllerTest.fixture();
        var root=UUID.randomUUID();
        when(fixture.store().list(fixture.web())).thenThrow(new SecurityException("SENSITIVE"));
        doThrow(new IllegalStateException("SENSITIVE",sqlServerError("dbo.SENSITIVE_PROC")))
                .when(fixture.store()).disconnect(fixture.web(),root);
        var get=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/mcp/connections");
        var post=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/mcp/connections/"+root+"/disconnect");
        for(var request:java.util.List.of(get,post)) {
            var response=fixture.mvc().perform(request.header("Authorization","Bearer "+fixture.bearer()))
                    .andReturn().getResponse();
            assertEquals(503,response.getStatus());
            assertFalse(response.getContentAsString().contains("SENSITIVE"));
        }
        assertEquals(2,events.list.size());
        assertEquals(Level.WARN,events.list.getFirst().getLevel());
        assertEquals("SHALE_MCP_CONNECTION_FAILURE stage=CONNECTION_LIST reason=SECURITY sqlCode=0 sqlState=NONE sqlProcedure=NONE",
                events.list.getFirst().getFormattedMessage());
        assertEquals("SHALE_MCP_CONNECTION_FAILURE stage=CONNECTION_DISCONNECT reason=SQL_REJECTED sqlCode=59101 sqlState=S0001 sqlProcedure=UNKNOWN",
                events.list.getLast().getFormattedMessage());
        sanitized();
    }
    private static SQLServerException sqlServerError(String procedure) {
        var error=mock(SQLServerError.class);
        when(error.getProcedureName()).thenReturn(procedure);
        var failure=mock(SQLServerException.class);
        when(failure.getSQLServerError()).thenReturn(error);
        when(failure.getErrorCode()).thenReturn(59101);
        when(failure.getSQLState()).thenReturn("S0001");
        return failure;
    }
    private void sanitized(){
        for(var event:events.list){assertFalse(event.getFormattedMessage().contains("SENSITIVE"));assertNull(event.getThrowableProxy());}
    }
}
