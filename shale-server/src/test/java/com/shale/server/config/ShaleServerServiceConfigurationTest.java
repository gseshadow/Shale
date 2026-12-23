package com.shale.server.config;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import com.shale.core.runtime.DbSessionProvider;
import com.shale.core.service.AuthServicePort;
import com.shale.core.service.ApplicationReleaseReadServicePort;
import com.shale.core.service.ApplicationReleaseImportServicePort;
import com.shale.core.service.CaseServicePort;
import com.shale.core.service.ContactServicePort;
import com.shale.core.service.NotificationServicePort;
import com.shale.core.service.TaskServicePort;
import com.shale.core.service.TaskPolicyConfigurationServicePort;
import com.shale.data.service.adapter.AuthServiceAdapter;
import com.shale.data.service.adapter.ApplicationReleaseReadServiceAdapter;
import com.shale.data.service.adapter.CaseServiceAdapter;
import com.shale.data.service.adapter.ContactServiceAdapter;
import com.shale.data.service.adapter.NotificationServiceAdapter;
import com.shale.data.service.adapter.TaskServiceAdapter;
import com.shale.data.service.adapter.TaskPolicyConfigurationServiceAdapter;
import com.shale.server.runtime.BearerTokenServerSessionResolver;
import com.shale.server.runtime.DevelopmentHeaderServerSessionResolver;
import com.shale.server.runtime.DesktopApplicationInstanceVerifier;
import com.shale.server.runtime.RequestScopedDbSessionProvider;
import com.shale.server.runtime.GlobalControlPlaneDbSessionProvider;
import com.shale.server.runtime.RuntimeConnectionProvider;
import com.shale.server.runtime.ServerRuntimeSessionState;
import org.springframework.test.util.ReflectionTestUtils;
import com.shale.server.runtime.ServerSessionResolver;
import com.shale.server.runtime.UnauthenticatedServerSessionResolver;

class ShaleServerServiceConfigurationTest {

    @Test
    void constructsSharedServicePortAdaptersWithoutDatabaseConnection() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(
                ShaleServerServiceConfiguration.class)) {
            assertInstanceOf(AuthServiceAdapter.class, context.getBean(AuthServicePort.class));
            assertInstanceOf(CaseServiceAdapter.class, context.getBean(CaseServicePort.class));
            assertInstanceOf(TaskServiceAdapter.class, context.getBean(TaskServicePort.class));
            assertInstanceOf(TaskPolicyConfigurationServiceAdapter.class,
                    context.getBean(TaskPolicyConfigurationServicePort.class));
            assertInstanceOf(ContactServiceAdapter.class, context.getBean(ContactServicePort.class));
            assertInstanceOf(NotificationServiceAdapter.class, context.getBean(NotificationServicePort.class));
            assertInstanceOf(ApplicationReleaseReadServiceAdapter.class,
                    context.getBean(ApplicationReleaseReadServicePort.class));
            assertNotNull(context.getBean(ServerRuntimeSessionState.class));
            assertInstanceOf(UnauthenticatedServerSessionResolver.class, context.getBean(ServerSessionResolver.class));
            assertInstanceOf(RequestScopedDbSessionProvider.class, context.getBean(DbSessionProvider.class));
            assertInstanceOf(GlobalControlPlaneDbSessionProvider.class,
                    context.getBean("globalControlPlaneDbSessionProvider", DbSessionProvider.class));

            Object importAdapter = context.getBean(ApplicationReleaseImportServicePort.class);
            Object importDao = ReflectionTestUtils.getField(importAdapter, "dao");
            assertSame(context.getBean("globalControlPlaneDbSessionProvider", DbSessionProvider.class),
                    ReflectionTestUtils.getField(importDao, "db"),
                    "Only the global release importer must bypass tenant request session resolution.");

            Object readAdapter = context.getBean(ApplicationReleaseReadServicePort.class);
            Object readGateway = ReflectionTestUtils.getField(readAdapter, "gateway");
            Object readDao = ReflectionTestUtils.getField(readGateway, "dao");
            assertSame(context.getBean(DbSessionProvider.class), ReflectionTestUtils.getField(readDao, "db"),
                    "Ordinary authenticated services must retain the request-scoped provider.");
        }
    }

    @Test
    void localProfileEnablesDevelopmentHeaderResolver() {
        withDatabaseProperties(() -> {
            try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
                context.getEnvironment().setActiveProfiles("local");
                context.register(ShaleServerServiceConfiguration.class);
                context.refresh();

                assertInstanceOf(com.shale.server.runtime.CompositeServerSessionResolver.class, context.getBean(ServerSessionResolver.class));
				assertNotNull(context.getBean(DesktopApplicationInstanceVerifier.class));
            }
        });
    }

    @Test
    void azureProfileDisablesDevelopmentHeaderResolverAndEnablesRuntimeConnections() {
        withDatabaseProperties(() -> {
            try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
                context.getEnvironment().setActiveProfiles("azure");
                context.register(ShaleServerServiceConfiguration.class);
                context.refresh();

                assertInstanceOf(BearerTokenServerSessionResolver.class, context.getBean(ServerSessionResolver.class));
                assertInstanceOf(com.shale.server.runtime.RuntimeSessionServiceConnectionProvider.class, context.getBean(com.shale.server.runtime.RuntimeConnectionProvider.class));
            }
        });
    }

    @Test
    void requestSessionPlaceholderDoesNotOpenDbConnectionWithoutContext() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(
                ShaleServerServiceConfiguration.class)) {
            DbSessionProvider provider = context.getBean(DbSessionProvider.class);

            assertThrows(ResponseStatusException.class, provider::requireConnection);
        }
    }

    @Test
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void productionCompositionStartsEmbeddedServerKeepingShaleAuthorityAndIssuanceOff(
            org.springframework.boot.test.system.CapturedOutput output) {
        withDatabaseProperties(() -> {
            try (var context = new org.springframework.boot.builder.SpringApplicationBuilder(
                    com.shale.server.ShaleServerApplication.class)
                    .profiles("prod").run("--server.port=0", "--server.address=127.0.0.1",
                            "--shale.ai.oauth.public-origin=https://shale.example", "--shale.ai.oauth.composition-enabled=true")) {
                assertInstanceOf(BearerTokenServerSessionResolver.class, context.getBean(ServerSessionResolver.class));
                assertInstanceOf(com.shale.server.runtime.SqlDurableSessionStore.class,
                        context.getBean(com.shale.server.runtime.DurableSessionStore.class));
                assertInstanceOf(com.shale.server.runtime.SqlRememberCredentialStore.class,
                        context.getBean(com.shale.server.runtime.RememberCredentialStore.class));
                assertInstanceOf(RequestScopedDbSessionProvider.class, context.getBean(DbSessionProvider.class));
                org.junit.jupiter.api.Assertions.assertTrue(context.containsBean("springSecurityFilterChain"));
                org.junit.jupiter.api.Assertions.assertFalse(context.containsBean("userDetailsService"));
                org.junit.jupiter.api.Assertions.assertEquals("https://shale.example/oauth/mcp",
                        context.getBean(com.shale.server.oauth.McpOAuthProperties.class).issuer());
                int port = ((org.springframework.boot.web.server.context.WebServerApplicationContext) context).getWebServer().getPort();
                try (var client = java.net.http.HttpClient.newHttpClient()) {
                    for (String path : java.util.List.of("/oauth/mcp/token", "/oauth/mcp/authorize",
                            com.shale.server.oauth.OAuthMetadataContract.AUTHORIZATION_SERVER_PATH)) {
                        var response = client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + port + path))
                                .timeout(java.time.Duration.ofSeconds(5)).GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                        boolean metadata = path.equals(com.shale.server.oauth.OAuthMetadataContract.AUTHORIZATION_SERVER_PATH);
                        org.junit.jupiter.api.Assertions.assertEquals(metadata ? 200 : 404, response.statusCode(), path);
                        if (metadata) {
                            var claims = tools.jackson.databind.json.JsonMapper.builder().build().readTree(response.body());
                            org.junit.jupiter.api.Assertions.assertEquals("https://shale.example/oauth/mcp", claims.path("issuer").asText());
                            org.junit.jupiter.api.Assertions.assertFalse(claims.has("token_endpoint"));
                            org.junit.jupiter.api.Assertions.assertTrue(claims.path("grant_types_supported").isEmpty());
                        } else org.junit.jupiter.api.Assertions.assertTrue(response.body().isEmpty());
                        org.junit.jupiter.api.Assertions.assertTrue(response.headers().firstValue("WWW-Authenticate").isEmpty());
                        org.junit.jupiter.api.Assertions.assertTrue(response.headers().allValues("Set-Cookie").isEmpty());
                    }
                } catch (Exception failure) { throw new AssertionError("Embedded OAuth gate must remain closed", failure); }
            }
        });
        org.junit.jupiter.api.Assertions.assertFalse(output.getAll().contains("Using generated security password"));
    }

    private static void withDatabaseProperties(Runnable test) {
        // These context tests may construct pools, but must never inherit a real database destination.
        for (String key : java.util.List.of("SHALE_APP_DB_URL", "SHALE_APP_JDBC_URL", "SHALE_APP_DB_USER",
                "SHALE_APP_USER", "SHALE_APP_DB_PASSWORD", "SHALE_APP_PASS", "SHALE_RT_DB_URL", "SHALE_RT_JDBC_URL",
                "SHALE_RT_DB_USER", "SHALE_RT_USER", "SHALE_RT_DB_PASSWORD", "SHALE_RT_PASS")) {
            org.junit.jupiter.api.Assertions.assertTrue(System.getenv(key)==null, "Context tests require isolated DB settings: " + key);
        }
        System.setProperty("SHALE_APP_DB_URL", "jdbc:sqlserver://127.0.0.1:9;databaseName=ShaleApp;loginTimeout=1");
        System.setProperty("SHALE_APP_DB_USER", "app_user");
        System.setProperty("SHALE_APP_DB_PASSWORD", "app_password");
        System.setProperty("SHALE_RT_DB_URL", "jdbc:sqlserver://127.0.0.1:9;databaseName=ShaleRuntime;loginTimeout=1");
        System.setProperty("SHALE_RT_DB_USER", "rt_user");
        System.setProperty("SHALE_RT_DB_PASSWORD", "rt_password");
        System.setProperty("SHALE_AUTH_TOKEN_SECRET", "test-auth-token-secret-that-is-long-enough");
        System.setProperty("SHALE_AUTH_SESSION_BINDING_CUTOVER_AT", "2026-09-29T18:00:00Z");
        try {
            test.run();
        } finally {
            System.clearProperty("SHALE_APP_DB_URL");
            System.clearProperty("SHALE_APP_DB_USER");
            System.clearProperty("SHALE_APP_DB_PASSWORD");
            System.clearProperty("SHALE_RT_DB_URL");
            System.clearProperty("SHALE_RT_DB_USER");
            System.clearProperty("SHALE_RT_DB_PASSWORD");
            System.clearProperty("SHALE_AUTH_TOKEN_SECRET");
            System.clearProperty("SHALE_AUTH_SESSION_BINDING_CUTOVER_AT");
        }
    }
}
