package com.shale.server.oauth;

import com.shale.data.config.DataSources;
import com.shale.data.security.ai.*;
import com.shale.server.mcp.CimdCaseConnections;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;
import java.util.function.Function;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;

/** Production adapter composition over existing sources, stores and verifiers. All-OFF creates nothing. */
@Configuration(proxyBeanMethods = false)
@Profile({"azure", "prod"})
@ConditionalOnProperty(name = "shale.ai.cimd.enabled", havingValue = "true")
class CimdRuntimeConfiguration {
    @Bean static org.springframework.beans.factory.config.BeanFactoryPostProcessor cimdRuntimeSettings(Environment env) {
        return factory -> {
            CimdRuntimeEligibility.require(env, env.getProperty("shale.ai.dcr.enabled", Boolean.class, false));
            CimdRuntimeConnections.validate(env);
        };
    }

    @Bean CimdRuntimeConnections cimdRuntimeConnections(Environment env, DataSources ordinary) {
        var connections = new CimdRuntimeConnections(env);
        connections.verifyIsolation(CimdRuntimeConnections.roles(env), List.of(ordinary.aiCaseData(), ordinary.auth(),
                ordinary.runtime(), CimdRuntimeConnections.installationSource(env, "shale.ai.data.verifier"),
                CimdRuntimeConnections.installationSource(env, "shale.ai.oauth.bootstrap")));
        if (env.getProperty("shale.ai.tenant-policy-settings.enabled", Boolean.class, false)) {
            verifyTenantPolicySettings(connections);
        }
        return connections;
    }

    static void verifyTenantPolicySettings(CimdRuntimeConnections connections) {
        try (var resource = AiTenantPolicySettings.class.getResourceAsStream("/ai/tenant-policy-settings-v1-verify.sql");
             var connection = CimdCaseConnections.installationBounded(connections.source("reviewer"))
                     .apply(com.shale.data.config.InstallationVerificationBudget.deadline()).getConnection();
             var statement = connection.createStatement()) {
            if (resource == null) throw new IllegalStateException("Tenant policy Settings verification resource required.");
            statement.setQueryTimeout(15);
            boolean result = statement.execute(new String(resource.readAllBytes(), StandardCharsets.UTF_8) + """
                    IF (SELECT COUNT(*) FROM @SettingsMembers)<>2
                     THROW 59832,'Exactly one dedicated Settings member is required.',1;
                    """);
            while (result || statement.getUpdateCount() != -1) {
                result = statement.getMoreResults(java.sql.Statement.CLOSE_CURRENT_RESULT);
            }
        } catch (IOException | SQLException failure) {
            throw new IllegalStateException("Tenant policy Settings installation could not be verified.");
        }
    }

    @Bean(name = "tenantAiPolicySettings")
    @ConditionalOnProperty(name = "shale.ai.tenant-policy-settings.enabled", havingValue = "true")
    Function<AiOAuthExchangeStore.Owner, AiTenantPolicySettings> tenantAiPolicySettings(CimdRuntimeConnections connections) {
        return owner -> new AiTenantPolicySettings(connections.scoped("tenant-policy-settings", owner));
    }

    @Bean CimdCaseConnections cimdCaseConnections(CimdRuntimeConnections connections) {
        return new CimdCaseConnections(CimdCaseConnections.bounded(connections.source("case")),
                CimdCaseConnections.bounded(connections.source("reviewer")),
                CimdCaseConnections.installationBounded(connections.source("case")),
                CimdCaseConnections.installationBounded(connections.source("reviewer")));
    }

    @Bean CimdServices cimdServices(CimdRuntimeConnections c, McpOAuthProperties identity) {
        String issuer = identity.issuer(), resource = identity.resource();
        var contract = c.contract();
        return new CimdServices(new AiApplicationRegistryService(c.neutral("publisher"), issuer, resource),
                owner -> new AiCimdOnboardingStore(c.scoped("onboarding", owner), issuer, resource, contract),
                owner -> new AiTenantApplicationService(c.scoped("approval", owner),contract),
                owner -> new AiCimdOAuthStore(c.scoped("browser", owner), issuer, resource, contract),
                owner -> new AiCimdOAuthStore(c.scoped("issuer", owner), issuer, resource, contract),
                new AiCimdOAuthStore(c.neutral("metadata"), issuer, resource, contract),
                new AiCimdOAuthStore(c.neutral("resolver"), issuer, resource, contract),
                new AiCimdOAuthStore(c.neutral("neutral"), issuer, resource, contract));
    }

    @Bean(name="rememberedConnections")
    @Conditional(RememberedConnectionCondition.class)
    java.util.function.Function<AiOAuthExchangeStore.Owner,AiRememberedConnectionStore> rememberedConnections(CimdRuntimeConnections c) {
        return owner->new AiRememberedConnectionStore(c.scoped("connections",owner),c.contract());
    }

    @Bean @ConditionalOnProperty(name = "shale.ai.dcr.enabled", havingValue = "true")
    DcrCapabilities dcrCapabilities(CimdRuntimeConnections c, McpOAuthProperties identity) {
        return new DcrCapabilities(new AiDcrApplicationStore(c.neutral("dcr-endpoint"), identity.issuer(), identity.resource(), c.contract()),
                new AiDcrApplicationStore(c.neutral("dcr-metadata"), identity.issuer(), identity.resource(), c.contract()),
                new AiDcrAdmissionStore(c.neutral("dcr-endpoint")));
    }
}
