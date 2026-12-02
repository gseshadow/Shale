package com.shale.server.oauth;

import com.microsoft.sqlserver.jdbc.SQLServerDataSource;
import com.shale.data.security.ai.*;
import com.shale.core.security.ai.AiScope;
import java.sql.*;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Provider/configuration tests only. Scripted JDBC is not native Azure or SQL attestation evidence. */
class CimdRuntimeConfigurationTest {
    static final McpOAuthProperties IDENTITY = new McpOAuthProperties("https://shale.example",
            McpOAuthProperties.Identity.PRODUCTION, true);
    final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(CimdRuntimeConfiguration.class, CimdConnectionConfiguration.class, DcrConnectionConfiguration.class);

    static MockEnvironment eligible() {
        var env = new MockEnvironment();
        env.setActiveProfiles("azure");
        for (String key : List.of("shale.ai.cimd.enabled", "shale.ai.dcr.enabled", "shale.ai.enabled",
                "shale.ai.mcp.enabled", "shale.ai.mcp.case-data-composition-enabled",
                "shale.ai.oauth.composition-enabled", "shale.ai.oauth.authorization-enabled", "shale.ai.oauth.exchange-enabled"))
            env.setProperty(key, "true");
        env.setProperty("shale.ai.oauth.identity", "PRODUCTION");
        env.setProperty("shale.ai.oauth.public-origin", IDENTITY.publicOrigin());
        env.setProperty("shale.ai.oauth.browser-origin", "https://web.shale.example");
        env.setProperty("shale.ai.data.contract-version", "V2");
        env.setProperty("shale.ai.cimd.contract-version", "DCR_V3");
        env.setProperty("shale.ai.data.database", "Synthetic");
        for (String name : CimdRuntimeConnections.roles(env).keySet()) settings(env, "shale.ai.cimd.runtime." + name, name);
        settings(env, "shale.ai.data.verifier", "predecessor-reviewer");
        settings(env, "shale.ai.oauth.bootstrap", "bootstrap");
        env.setProperty("shale.ai.data.jdbc-url", "jdbc:sqlserver://sql.example;databaseName=Synthetic");
        env.setProperty("shale.ai.data.username", "predecessor");
        env.setProperty("shale.ai.data.password", "synthetic-predecessor");
        return env;
    }

    static void settings(MockEnvironment env, String prefix, String name) {
        env.setProperty(prefix + ".jdbc-url", "jdbc:sqlserver://sql.example;databaseName=Synthetic");
        env.setProperty(prefix + ".username", name);
        env.setProperty(prefix + ".password", "synthetic-" + name);
    }

    /** Prevents the enabled production factory rejecting remembered mode after native checks pass. */
    @Test void enabledRegistrationFactoryAcceptsBothReviewedContractsWithoutOpeningSql() {
        for(var contract:List.of(AiExternalContract.DCR_V3,AiExternalContract.REMEMBERED_V1,AiExternalContract.UNTIL_REVOKED_V1)) {
            var connections=mock(CimdRuntimeConnections.class);
            when(connections.contract()).thenReturn(contract);
            var provider=mock(com.shale.core.runtime.DbSessionProvider.class);
            when(connections.neutral("dcr-endpoint")).thenReturn(provider);
            when(connections.neutral("dcr-metadata")).thenReturn(provider);
            var capabilities=new CimdRuntimeConfiguration().dcrCapabilities(connections,IDENTITY);
            assertEquals(contract,capabilities.registrar().contract());
            assertEquals(contract,capabilities.metadata().contract());
            assertNotNull(capabilities.admission());
            verifyNoInteractions(provider);
        }
    }

    @Test void untilRevokedSelectsSevenIsolatedSuccessorCapabilities() {
        var env=eligible();env.setProperty("shale.ai.cimd.contract-version","UNTIL_REVOKED_V1");
        CimdRuntimeEligibility.require(env,true);var roles=CimdRuntimeConnections.roles(env);
        assertEquals("AiPersistentCaseRuntimeV1",roles.get("case"));
        assertEquals("AiPersistentOAuthIssuerV1",roles.get("issuer"));assertEquals("AiPersistentOAuthResolverV1",roles.get("resolver"));
        assertEquals("AiPersistentConnectionUserV1",roles.get("connections"));assertEquals("AiPersistentOAuthBrowserV1",roles.get("browser"));
        assertEquals("AiPersistentOnboardingV1",roles.get("onboarding"));assertEquals("AiPersistentApplicationTenantV1",roles.get("approval"));
        assertEquals("AiCimdAuthorizationCatalogV1",roles.get("reviewer"));
        assertEquals("AiExternalMetadataPublisherV2",roles.get("metadata"));
        assertNotEquals(CimdRuntimeConnections.ROLES,roles,"No legacy-role fallback for the persistent approval contract");
    }
    @Test void policySettingsRequiresAnExplicitDedicatedSuccessorBinding() {
        var env = eligible();
        assertFalse(CimdRuntimeConnections.roles(env).containsKey("tenant-policy-settings"));
        env.setProperty("shale.ai.tenant-policy-settings.enabled", "true");
        assertThrows(IllegalStateException.class, () -> CimdRuntimeConnections.roles(env));
        env.setProperty("shale.ai.cimd.contract-version", "UNTIL_REVOKED_V1");
        assertEquals("AiTenantPolicySettingsRoleV1", CimdRuntimeConnections.roles(env).get("tenant-policy-settings"));
    }

    @Test void productionEnvironmentNamesBindTheDedicatedSettingsIdentity() throws SQLException {
        var env = eligible();
        env.setProperty("shale.ai.cimd.contract-version", "UNTIL_REVOKED_V1");
        env.getPropertySources().addFirst(new org.springframework.core.env.SystemEnvironmentPropertySource("systemEnvironment",
                Map.of("SHALE_AI_TENANT_POLICY_SETTINGS_ENABLED", "true",
                        "SHALE_AI_CIMD_RUNTIME_TENANT_POLICY_SETTINGS_JDBC_URL", "jdbc:sqlserver://sql.example;databaseName=Synthetic",
                        "SHALE_AI_CIMD_RUNTIME_TENANT_POLICY_SETTINGS_USERNAME", "dedicated_settings",
                        "SHALE_AI_CIMD_RUNTIME_TENANT_POLICY_SETTINGS_PASSWORD", "synthetic-dedicated-settings")));
        org.springframework.boot.context.properties.source.ConfigurationPropertySources.attach(env);
        assertEquals("AiTenantPolicySettingsRoleV1", CimdRuntimeConnections.roles(env).get("tenant-policy-settings"));
        var source = CimdRuntimeConnections.source(env, "shale.ai.cimd.runtime.tenant-policy-settings")
                .unwrap(SQLServerDataSource.class);
        assertEquals("dedicated_settings", source.getUser());
        assertEquals("jdbc:sqlserver://sql.example;databaseName=Synthetic", source.getURL());
    }

    @Test void rememberedSelectionIsExplicitAndUsesFourDedicatedCapabilities() {
        var env=eligible();env.setProperty("shale.ai.cimd.contract-version","REMEMBERED_V1");
        CimdRuntimeEligibility.require(env,true);
        assertEquals(AiExternalContract.REMEMBERED_V1,CimdRuntimeEligibility.contract(env));
        var roles=CimdRuntimeConnections.roles(env);
        assertEquals("AiRememberedCaseRuntimeV1",roles.get("case"));
        assertEquals("AiRememberedOAuthIssuerV1",roles.get("issuer"));
        assertEquals("AiRememberedOAuthResolverV1",roles.get("resolver"));
        assertEquals("AiRememberedConnectionUserV1",roles.get("connections"));
        assertEquals("AiExternalOAuthBrowserV2",roles.get("browser"));
        assertThrows(IllegalStateException.class,()->CimdRuntimeConnections.validate(env));
        settings(env,"shale.ai.cimd.runtime.connections","connections");CimdRuntimeConnections.validate(env);
    }
    @Test void rememberedContractConfiguredDormantCreatesNoConnectionCapability() {
        runner.withPropertyValues("shale.ai.cimd.contract-version=REMEMBERED_V1","shale.ai.cimd.enabled=false")
                .run(c->{assertNull(c.getStartupFailure());assertFalse(c.containsBean("rememberedConnections"));});
    }
    @Test void offProductionDoesNotResolveSqlOrCapabilities() {
        for (String profile : List.of("azure", "prod")) runner.withInitializer(c -> c.getEnvironment().setActiveProfiles(profile))
                .run(c -> {
                    assertNull(c.getStartupFailure());
                    assertFalse(c.containsBean("cimdRuntimeConnections"));
                    assertFalse(c.containsBean("cimdServices"));
                    assertFalse(c.containsBean("cimdCaseConnections"));
                    assertFalse(c.containsBean("dcrCapabilities"));
                });
    }

    @Test void everyMissingDedicatedSettingRefusesBeforeResolvingAnyDatasource() {
        var complete = eligible();
        var keys = new ArrayList<String>();
        for (String name : CimdRuntimeConnections.roles(complete).keySet())
            for (String suffix : List.of("jdbc-url", "username", "password")) keys.add("shale.ai.cimd.runtime." + name + "." + suffix);
        for (String prefix : List.of("shale.ai.data.verifier", "shale.ai.oauth.bootstrap"))
            for (String suffix : List.of("jdbc-url", "username", "password")) keys.add(prefix + "." + suffix);
        for (String missing : keys) {
            var env = eligible(); env.setProperty(missing, "");
            runner.withInitializer(c -> c.setEnvironment(env)).run(c -> {
                assertNotNull(c.getStartupFailure(), missing);
                assertTrue(c.getStartupFailure().getMessage().contains(missing), "Must reject the missing setting before SQL/bean resolution: " + missing);
            });
        }
    }

    @Test void productionEligibilityRejectsMixedProfilesWrongIdentitiesContractsAndPartialControls() {
        for (String key : List.of("shale.ai.mcp.case-data-composition-enabled", "shale.ai.oauth.exchange-enabled")) {
            var env = eligible(); env.setProperty(key, "false");
            assertThrows(IllegalStateException.class, () -> CimdRuntimeEligibility.require(env, true), key);
        }
        for (var entry : Map.of("shale.ai.data.contract-version", "V1", "shale.ai.cimd.contract-version", "EXTERNAL_V2",
                "shale.ai.oauth.identity", "TEST").entrySet()) {
            var env = eligible(); env.setProperty(entry.getKey(), entry.getValue());
            assertThrows(IllegalStateException.class, () -> CimdRuntimeEligibility.require(env, true));
        }
        var mixed = eligible(); mixed.setActiveProfiles("azure", "test");
        assertThrows(IllegalStateException.class, () -> CimdRuntimeEligibility.require(mixed, true));
        var missing = eligible(); missing.setProperty("shale.ai.cimd.contract-version", "");
        assertThrows(IllegalStateException.class, () -> CimdRuntimeEligibility.require(missing, true));
        for (String origin : List.of("http://shale.example", "https://shale.test", "https://shale.example/")) {
            var env = eligible(); env.setProperty("shale.ai.oauth.public-origin", origin);
            assertThrows(IllegalArgumentException.class, () -> CimdRuntimeEligibility.require(env, true));
        }
        assertDoesNotThrow(() -> CimdRuntimeEligibility.require(eligible(), true));
    }

    @Test void developmentRetainsItsSeparateExplicitIdentity() {
        var env = eligible(); env.setActiveProfiles("test");
        assertThrows(IllegalStateException.class, () -> CimdRuntimeEligibility.require(env, true));
        env.setProperty("shale.ai.oauth.identity", "TEST");
        assertThrows(IllegalArgumentException.class, () -> CimdRuntimeEligibility.require(env, true));
        env.setProperty("shale.ai.oauth.public-origin", "https://shale.test");
        assertDoesNotThrow(() -> CimdRuntimeEligibility.require(env, true));
    }

    @Test void protectedUrlOptionsAndWrongDatabaseAreRejectedWithoutOpeningSql() throws Exception {
        for (String url : List.of("jdbc:sqlserver://sql.example;databaseName=Synthetic;trustServerCertificate=true",
                "jdbc:sqlserver://sql.example;databaseName=Other", "jdbc:sqlserver://sql.example")) {
            var env = eligible(); env.setProperty("shale.ai.cimd.runtime.browser.jdbc-url", url);
            assertThrows(IllegalStateException.class, () -> new CimdRuntimeConnections(env));
        }
        var source = CimdRuntimeConnections.source(eligible(), "shale.ai.cimd.runtime.browser").unwrap(SQLServerDataSource.class);
        assertEquals("true", source.getEncrypt());
        assertFalse(source.getTrustServerCertificate());
        assertEquals(2, source.getLoginTimeout());
        assertEquals(5000, source.getSocketTimeout());
    }

    @Test void v3SelectionDoesNotDependOnPublicRegistrationBeingEnabled() {
        var env = eligible(); env.setProperty("shale.ai.dcr.enabled", "false");
        assertEquals(AiExternalContract.DCR_V3, CimdRuntimeEligibility.contract(env));
        assertFalse(CimdRuntimeConnections.roles(env).containsKey("dcr-endpoint"));
        assertDoesNotThrow(() -> CimdRuntimeEligibility.require(env, false));
        var manual = new MockEnvironment(); manual.setActiveProfiles("azure");
        assertEquals(AiExternalContract.CIMD_V1, CimdRuntimeEligibility.contract(manual), "Retain existing manual/readiness selection");
    }

    static final class ScriptedSource {
        final DataSource source = mock(DataSource.class);
        final List<String> calls = new ArrayList<>();
        final Map<Integer, Integer> context = new HashMap<>();
        final List<Connection> opened = new ArrayList<>();
        final List<Statement> statements = new ArrayList<>();
        String role, database = "Synthetic", server = "sql.example", sid, user;
        int authentication = 2, sessionProof = 1, selfTokenRows = 1;
        boolean catalogVisible = true;
        final List<String> identityQueries = new ArrayList<>();
        ScriptedSource(String name, String role) throws Exception {
            this.role = role; sid = name; user = name;
            when(source.getConnection()).thenAnswer(invocation -> connection());
        }
        Connection connection() throws Exception {
            var c = mock(Connection.class); opened.add(c); when(c.getAutoCommit()).thenReturn(true);
            when(c.createStatement()).thenAnswer(invocation -> {
                var s = mock(Statement.class); statements.add(s);
                when(s.executeQuery(anyString())).thenAnswer(query -> {
                    String sql = query.getArgument(0); var r = mock(ResultSet.class);
                    if (sql.equals("SELECT name FROM sys.user_token")) {
                        when(r.next()).thenReturn(true, true, true, false);
                        when(r.getString(1)).thenReturn(user, "public", role);
                    } else {
                        identityQueries.add(sql);
                        boolean selfToken = sql.contains("sys.user_token");
                        if (selfToken && selfTokenRows > 1) when(r.next()).thenReturn(true, true, false);
                        else when(r.next()).thenReturn(selfToken ? selfTokenRows == 1 : catalogVisible, false);
                        when(r.getString(1)).thenReturn(database); when(r.getString(2)).thenReturn(server);
                        when(r.getBytes(3)).thenReturn(sid == null ? null : sid.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        when(r.getString(4)).thenReturn(user); when(r.getInt(5)).thenReturn(10);
                        when(r.getString(6)).thenReturn(user); when(r.getString(7)).thenReturn("S");
                        when(r.getInt(8)).thenReturn(authentication); when(r.getInt(9)).thenReturn(5);
                        when(r.getInt(14)).thenReturn(sessionProof);
                    }
                    return r;
                }); return s;
            });
            when(c.prepareStatement(anyString())).thenAnswer(invocation -> {
                String sql = invocation.getArgument(0); var p = mock(PreparedStatement.class);
                doAnswer(set -> { context.put(sql.contains("ShaleClientId") ? 1 : 2, set.getArgument(1)); return null; })
                        .when(p).setInt(eq(1), anyInt()); return p;
            });
            when(c.prepareCall(anyString())).thenAnswer(invocation -> {
                calls.add(invocation.getArgument(0)); var p = mock(CallableStatement.class);
                when(p.execute()).thenThrow(new SQLException("Synthetic stop after provider dispatch")); return p;
            });
            return c;
        }
    }

    Map<String, ScriptedSource> scripted() throws Exception {
        var result = new LinkedHashMap<String, ScriptedSource>();
        for (var entry : CimdRuntimeConnections.roles(eligible()).entrySet()) result.put(entry.getKey(), new ScriptedSource(entry.getKey(), entry.getValue()));
        return result;
    }
    CimdRuntimeConnections connections(Map<String, ScriptedSource> scripted) {
        var map = new HashMap<String, DataSource>(); scripted.forEach((name, source) -> map.put(name, source.source));
        return new CimdRuntimeConnections(map, "Synthetic");
    }
    static void dispatched(ScriptedSource source, String procedure, org.junit.jupiter.api.function.Executable action) {
        assertThrows(IllegalStateException.class, action);
        assertTrue(source.calls.getLast().startsWith("{call dbo." + procedure + "("), source.calls.toString());
    }

    @Test void validProvidersUseTheirDedicatedIdentityAndAuthenticatedOwnerWithV3Delegation() throws Exception {
        var scripted = scripted(); var c = connections(scripted);
        var config = new CimdRuntimeConfiguration();
        var services = config.cimdServices(c, IDENTITY); var dcr = config.dcrCapabilities(c, IDENTITY);
        var owner = new AiOAuthExchangeStore.Owner(7, 71); var web = UUID.randomUUID();
        String external = "https://client.example/metadata.json";
        dispatched(scripted.get("browser"), "AiExternalFindOAuthIntentV2", () -> services.browser().apply(owner).findIntent("A".repeat(43), web));
        dispatched(scripted.get("issuer"), "AiExternalRefreshV2", () -> services.issuer().apply(owner).refresh("A".repeat(43), external, null, null, null, null));
        dispatched(scripted.get("metadata"), "AiExternalResolvePublicationV2", () -> services.metadata().resolvePublication(external, new byte[32], 1));
        dispatched(scripted.get("resolver"), "AiExternalResolveCodeV2", () -> services.resolver().resolve("A".repeat(43), external, "CODE"));
        dispatched(scripted.get("neutral"), "AiExternalRevokeUnknownV2", () -> services.neutral().revokeUnknown(external, new byte[32], "none", null, null, null, null));
        dispatched(scripted.get("onboarding"), "AiExternalGetOnboardingV2", () -> services.onboarding().apply(owner).find(external, web));
        dispatched(scripted.get("approval"), "AiRequestApplicationV1", () -> services.approvals().apply(owner).request(UUID.randomUUID(), new AiIntegrationSecurityService.RowVersion(new byte[8]), AiScope.fromMask(1)));
        dispatched(scripted.get("publisher"), "AiPublishApplicationV1", () -> services.publisher().publishCimd(external, new byte[32], 1, false, null));
        dispatched(scripted.get("dcr-endpoint"), "AiDcrStatusV3", () -> dcr.admission().enabled());
        dispatched(scripted.get("dcr-endpoint"), "AiDcrRegisterApplicationV3", () -> dcr.registrar().register("Synthetic", "[\"http://127.0.0.1:8081/callback\"]", "[]", 1, 3));
        dispatched(scripted.get("dcr-metadata"), "AiDcrPrepareMetadataV2", () -> dcr.metadata().prepare(new DcrClientIdentifier("dcr." + "a".repeat(64))));
        for (String name : List.of("browser", "issuer", "onboarding", "approval")) assertEquals(Map.of(1, 7, 2, 71), scripted.get(name).context);
        for (String name : List.of("metadata", "resolver", "neutral", "publisher", "dcr-endpoint", "dcr-metadata")) assertTrue(scripted.get(name).context.isEmpty());
        assertEquals(AiExternalContract.DCR_V3, services.browser().apply(owner).contract());
        assertEquals(AiExternalContract.DCR_V3, services.issuer().apply(owner).contract());
        assertEquals(AiExternalContract.DCR_V3, dcr.registrar().contract());
        for (var source : scripted.values()) for (var opened : source.opened) verify(opened).close();
        var caseConnections = config.cimdCaseConnections(c);
        assertThrows(SQLTimeoutException.class, () -> caseConnections.data().apply(System.nanoTime()-1).getConnection());
        try (var data = caseConnections.data().apply(System.nanoTime()+1_000_000_000L).getConnection();
             var review = caseConnections.reviewer().apply(System.nanoTime()+1_000_000_000L).getConnection()) {
            assertFalse(scripted.get("case").opened.isEmpty()); assertFalse(scripted.get("reviewer").opened.isEmpty());
        }
    }

    @Test void actualPrincipalChecksRejectRoleSubstitutionSidReuseWrongDestinationAndAuthentication() throws Exception {
        var scripted = scripted(); var c = connections(scripted);
        var forbidden = new ScriptedSource("predecessor", "unused");
        var roles = CimdRuntimeConnections.roles(eligible());
        assertDoesNotThrow(() -> c.verifyIsolation(roles, List.of(forbidden.source)));
        var browser = scripted.get("browser"); browser.role = "AiExternalOAuthIssuerV2";
        assertThrows(IllegalStateException.class, () -> c.verifyIsolation(roles, List.of(forbidden.source)));
        browser.role = roles.get("browser"); browser.sid = "predecessor";
        assertThrows(IllegalStateException.class, () -> c.verifyIsolation(roles, List.of(forbidden.source)));
        browser.sid = "browser"; browser.database = "Other";
        assertThrows(IllegalStateException.class, () -> c.verifyIsolation(roles, List.of(forbidden.source)));
        browser.database = "Synthetic"; browser.server = "other.example";
        assertThrows(IllegalStateException.class, () -> c.verifyIsolation(roles, List.of(forbidden.source)));
        browser.server = "sql.example"; browser.authentication = 1;
        assertThrows(IllegalStateException.class, () -> c.verifyIsolation(roles, List.of(forbidden.source)));
        browser.authentication = 2; browser.sessionProof = 0;
        assertThrows(IllegalStateException.class, () -> c.verifyIsolation(roles, List.of(forbidden.source)));
        for (var source : scripted.values()) for (var opened : source.opened) verify(opened).close();
    }
    @Test void hiddenOrdinaryCatalogRowUsesOnlyCurrentPrincipalTokenWithoutRelaxingCapabilities() throws Exception {
        var scripted = scripted(); var c = connections(scripted);
        var ordinary = new ScriptedSource("ordinary-auth", "unused"); ordinary.catalogVisible = false;
        var roles = CimdRuntimeConnections.roles(eligible());
        assertDoesNotThrow(() -> c.verifyIsolation(roles, List.of(ordinary.source)));
        assertFalse(ordinary.identityQueries.isEmpty());
        for (String sql : ordinary.identityQueries) {
            assertTrue(sql.contains("sys.user_token") && sql.contains("USER_ID()"),
                    "Existing pools must compare the current database principal token only");
            assertFalse(sql.contains("sys.database_principals"), "Do not require ordinary catalog visibility");
        }
        for (var capability : scripted.values()) for (String sql : capability.identityQueries)
            assertTrue(sql.contains("sys.database_principals") && sql.contains("authenticating_database_id"),
                    "Restricted capabilities must retain native contained-user proof");
        scripted.get("browser").catalogVisible = false;
        assertThrows(IllegalStateException.class, () -> c.verifyIsolation(roles, List.of(ordinary.source)),
                "A capability with hidden catalog identity cannot use the ordinary comparison path");
        for (var opened : ordinary.opened) verify(opened).close();
    }

    @Test void currentPrincipalTokenMustHaveOneNonemptySidAndStayDistinctOnTheSameDestination() throws Exception {
        var scripted = scripted(); var c = connections(scripted);
        var ordinary = new ScriptedSource("ordinary-auth", "unused"); ordinary.catalogVisible = false;
        var roles = CimdRuntimeConnections.roles(eligible());
        ordinary.selfTokenRows = 0;
        assertThrows(IllegalStateException.class, () -> c.verifyIsolation(roles, List.of(ordinary.source)));
        ordinary.selfTokenRows = 2;
        assertThrows(IllegalStateException.class, () -> c.verifyIsolation(roles, List.of(ordinary.source)));
        ordinary.selfTokenRows = 1; ordinary.sid = null;
        assertThrows(IllegalStateException.class, () -> c.verifyIsolation(roles, List.of(ordinary.source)));
        ordinary.sid = "";
        assertThrows(IllegalStateException.class, () -> c.verifyIsolation(roles, List.of(ordinary.source)));
        ordinary.sid = scripted.get("browser").sid;
        assertThrows(IllegalStateException.class, () -> c.verifyIsolation(roles, List.of(ordinary.source)));
        ordinary.sid = "ordinary-auth"; ordinary.database = "Other";
        assertThrows(IllegalStateException.class, () -> c.verifyIsolation(roles, List.of(ordinary.source)));
        ordinary.database = "Synthetic"; ordinary.server = "other.example";
        assertThrows(IllegalStateException.class, () -> c.verifyIsolation(roles, List.of(ordinary.source)));
        ordinary.server = "sql.example";
        assertDoesNotThrow(() -> c.verifyIsolation(roles, List.of(ordinary.source)));
        for (var opened : ordinary.opened) verify(opened).close();
    }

    @Test void installationSourcesHaveTheirOwnLoginAndSocketBudgetsWithoutChangingRuntimeSources() throws Exception {
        var env = eligible();
        var runtime = new CimdRuntimeConnections(env);
        var request = runtime.source("case").unwrap(SQLServerDataSource.class);
        var installation = CimdRuntimeConnections.installationSource(env, "shale.ai.cimd.runtime.case").unwrap(SQLServerDataSource.class);
        assertEquals(2, request.getLoginTimeout());
        assertEquals(5000, request.getSocketTimeout());
        assertEquals(30, installation.getLoginTimeout());
        assertEquals(com.shale.data.config.InstallationVerificationBudget.NETWORK_MILLIS, installation.getSocketTimeout());
        assertEquals(request.getURL(), installation.getURL());
        assertEquals(request.getUser(), installation.getUser());
        assertEquals("true", installation.getEncrypt());
        assertFalse(installation.getTrustServerCertificate());
    }

    @Test void startupIdentityUsesInstallationSourcesAndBudgetsWhileRetainingContainedIdentityChecks() throws Exception {
        var requests = scripted(); var installations = scripted();
        var requestMap = new HashMap<String, DataSource>(); requests.forEach((name, source) -> requestMap.put(name, source.source));
        var installMap = new HashMap<String, DataSource>(); installations.forEach((name, source) -> installMap.put(name, source.source));
        var c = new CimdRuntimeConnections(requestMap, installMap, "Synthetic");
        var forbidden = new ScriptedSource("predecessor", "unused");
        c.verifyIsolation(CimdRuntimeConnections.roles(eligible()), List.of(forbidden.source));
        for (var request : requests.values()) verifyNoInteractions(request.source);
        var checked = new ArrayList<>(installations.values()); checked.add(forbidden);
        for (var source : checked) {
            assertFalse(source.opened.isEmpty());
            for (var connection : source.opened) {
                verify(connection, atLeastOnce()).setNetworkTimeout(any(), intThat(t -> t > 5000 && t <= 180000));
                verify(connection).close();
            }
            for (var statement : source.statements) verify(statement).setQueryTimeout(180);
        }
        installations.get("browser").role = "AiExternalOAuthIssuerV2";
        var failure = assertThrows(IllegalStateException.class,
                () -> c.verifyIsolation(CimdRuntimeConnections.roles(eligible()), List.of(forbidden.source)));
        assertTrue(failure.getMessage().contains("capability=browser; failureKind=IDENTITY_MISMATCH"));
        assertNull(failure.getCause());
    }

    @Test void exhaustedStartupDeadlineDoesNotAcquireAConnection() throws Exception {
        var sources = scripted(); var c = connections(sources);
        var forbidden = new ScriptedSource("predecessor", "unused");
        var failure = assertThrows(IllegalStateException.class, () -> c.verifyIsolation(
                CimdRuntimeConnections.roles(eligible()), List.of(forbidden.source), System.nanoTime()-1));
        assertTrue(failure.getMessage().contains("capability=predecessor-case; failureKind=SQL_TIMEOUT"));
        verifyNoInteractions(forbidden.source);
        for (var source : sources.values()) verifyNoInteractions(source.source);
    }

    @Test void startupSqlFailuresNameTheExactSourceAndOnlyClosedSqlMetadata() throws Exception {
        var sources = scripted(); var c = connections(sources);
        var predecessor = new ScriptedSource("predecessor", "unused");
        var auth = mock(DataSource.class);
        doThrow(new SQLException("password=do-not-log case=private", "28000", 18456)).when(auth).getConnection();
        var failure = assertThrows(IllegalStateException.class, () -> c.verifyIsolation(
                CimdRuntimeConnections.roles(eligible()), List.of(predecessor.source, auth)));
        assertEquals("CIMD runtime identity verification failed; capability=ordinary-auth; failureKind=SQL_FAILURE; sqlCode=18456; sqlState=28000", failure.getMessage());
        assertNull(failure.getCause(), "Driver cause and chained payload must not reach startup logs");
        doThrow(new SQLTimeoutException("secret SQL text", "HYT00", 0)).when(auth).getConnection();
        failure = assertThrows(IllegalStateException.class, () -> c.verifyIsolation(
                CimdRuntimeConnections.roles(eligible()), List.of(predecessor.source, auth)));
        assertTrue(failure.getMessage().contains("failureKind=SQL_TIMEOUT; sqlCode=0; sqlState=HYT00"));
        doThrow(new SQLException("secret", "invalid-sensitive-state", 9)).when(auth).getConnection();
        failure = assertThrows(IllegalStateException.class, () -> c.verifyIsolation(
                CimdRuntimeConnections.roles(eligible()), List.of(predecessor.source, auth)));
        assertTrue(failure.getMessage().endsWith("sqlCode=9; sqlState=NONE"));
    }

    /** Prevents login's two-second socket clamp from leaking into OAuth procedures or context setup. */
    @Test void postLoginReadBudgetIsRestoredBeforeNeutralAndScopedSql() throws Exception {
        for(boolean scoped:List.of(false,true)) {
            var source=mock(DataSource.class);var connection=mock(Connection.class);
            var context=mock(PreparedStatement.class);
            when(source.getConnection()).thenReturn(connection);
            when(connection.getNetworkTimeout()).thenReturn(2000);
            when(connection.prepareStatement(anyString())).thenReturn(context);
            var wrapped=CimdRuntimeConnections.restoringReadBudget(source,5000);
            var runtime=new CimdRuntimeConnections(Map.of("issuer",wrapped),"Synthetic");
            var provider=scoped?runtime.scoped("issuer",new AiOAuthExchangeStore.Owner(7,71)):runtime.neutral("issuer");
            try(var actual=provider.requireConnection()) { assertSame(connection,actual); }
            var order=inOrder(source,connection);
            order.verify(source).getConnection();
            order.verify(connection).setNetworkTimeout(any(),eq(5000));
            if(scoped) {
                order.verify(connection).prepareStatement(contains("ShaleClientId"));
                verify(context).setInt(1,7);verify(context).setInt(1,71);
                verify(context,times(2)).setQueryTimeout(5);
            } else verify(connection,never()).prepareStatement(anyString());
            verify(connection).close();
            verify(source,never()).getConnection(anyString(),anyString());
        }
    }

    @Test void failedReadBudgetRestorationClosesTheLeaseBeforeAnySql() throws Exception {
        for(boolean sqlFailure:List.of(false,true)) {
            var source=mock(DataSource.class);var connection=mock(Connection.class);
            when(source.getConnection()).thenReturn(connection);
            if(sqlFailure)doThrow(new SQLException("synthetic")).when(connection).setNetworkTimeout(any(),anyInt());
            else doThrow(new IllegalStateException("synthetic")).when(connection).setNetworkTimeout(any(),anyInt());
            var wrapped=CimdRuntimeConnections.restoringReadBudget(source,5000);
            if(sqlFailure)assertThrows(SQLException.class,wrapped::getConnection);
            else assertThrows(IllegalStateException.class,wrapped::getConnection);
            verify(connection).close();verify(connection,never()).prepareStatement(anyString());
        }
    }

    @Test void explicitCredentialLeaseAndInstallationBudgetAreRestoredWithoutReplacingIdentity() throws Exception {
        var source=mock(DataSource.class);var connection=mock(Connection.class);
        when(source.getConnection("synthetic-user","synthetic-password")).thenReturn(connection);
        var wrapped=CimdRuntimeConnections.restoringReadBudget(source,180000);
        try(var actual=wrapped.getConnection("synthetic-user","synthetic-password")){assertSame(connection,actual);}
        verify(source).getConnection("synthetic-user","synthetic-password");
        verify(source,never()).getConnection();verify(connection).setNetworkTimeout(any(),eq(180000));verify(connection).close();
        assertFalse(wrapped.toString().contains("synthetic-password"));
        assertThrows(IllegalArgumentException.class,()->CimdRuntimeConnections.restoringReadBudget(source,0));
    }

}
