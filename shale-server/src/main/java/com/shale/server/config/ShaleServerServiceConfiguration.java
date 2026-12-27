package com.shale.server.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Primary;

import com.shale.data.runtime.DbSessionProvider;
import com.shale.server.auth.CurrentUserProfileService;
import com.shale.server.auth.UserDaoCurrentUserProfileService;
import com.shale.core.service.AuthServicePort;
import com.shale.core.service.CaseServicePort;
import com.shale.core.service.ContactServicePort;
import com.shale.core.service.NotificationServicePort;
import com.shale.core.service.OrganizationServicePort;
import com.shale.core.service.TaskServicePort;
import com.shale.core.service.TaskPolicyConfigurationServicePort;
import com.shale.core.service.UserServicePort;
import com.shale.data.auth.AuthService;
import com.shale.data.auth.AuthServiceImpl;
import com.shale.data.auth.BCryptPasswordVerifier;
import com.shale.data.config.Config;
import com.shale.data.config.DataSources;
import com.shale.data.dao.CaseDao;
import com.shale.data.dao.CaseSummaryDao;
import com.shale.data.dao.ContactDao;
import com.shale.data.dao.NotificationDao;
import com.shale.data.dao.OrganizationDao;
import com.shale.data.dao.TaskDao;
import com.shale.data.dao.TaskPolicyConfigurationDao;
import com.shale.data.dao.UserDao;
import com.shale.data.errors.AuthException;
import com.shale.data.service.adapter.AuthServiceAdapter;
import com.shale.data.service.adapter.CaseServiceAdapter;
import com.shale.data.service.adapter.ContactServiceAdapter;
import com.shale.data.service.adapter.NotificationServiceAdapter;
import com.shale.data.dao.ApplicationReleaseReadDao;
import com.shale.data.dao.ApplicationReleaseImportDao;
import com.shale.data.dao.ApplicationInstanceDao;
import com.shale.data.dao.ApplicationInstanceAdminReadDao;
import com.shale.data.service.adapter.ApplicationReleaseReadServiceAdapter;
import com.shale.data.service.adapter.ApplicationReleaseImportServiceAdapter;
import com.shale.data.service.adapter.ApplicationInstanceServiceAdapter;
import com.shale.data.service.adapter.ApplicationInstanceAdminReadServiceAdapter;
import com.shale.core.service.ApplicationReleaseReadServicePort;
import com.shale.core.service.ApplicationReleaseImportServicePort;
import com.shale.core.service.ApplicationInstanceServicePort;
import com.shale.core.service.ApplicationInstanceAdminReadServicePort;
import com.shale.data.service.adapter.OrganizationServiceAdapter;
import com.shale.data.service.adapter.TaskServiceAdapter;
import com.shale.data.service.adapter.TaskPolicyConfigurationServiceAdapter;
import com.shale.data.service.adapter.UserServiceAdapter;
import com.shale.server.health.AppDatabaseHealthCheck;
import com.shale.server.health.DataSourcesAppDatabaseHealthCheck;
import com.shale.server.runtime.BearerTokenServerSessionResolver;
import com.shale.server.runtime.CompositeServerSessionResolver;
import com.shale.server.runtime.DevelopmentHeaderServerSessionResolver;
import com.shale.server.runtime.GlobalControlPlaneDbSessionProvider;
import com.shale.server.runtime.RequestScopedDbSessionProvider;
import com.shale.server.runtime.RuntimeConnectionProvider;
import com.shale.server.runtime.RuntimeSessionServiceConnectionProvider;
import com.shale.server.runtime.ServerRuntimeSessionState;
import com.shale.server.runtime.ServerSessionResolver;
import com.shale.server.runtime.InMemoryTokenRevocationStore;
import com.shale.server.runtime.ShaleAuthTokenService;
import com.shale.server.runtime.TokenRevocationStore;
import com.shale.server.runtime.UnauthenticatedServerSessionResolver;
import com.shale.server.runtime.DurableSessionStore;
import com.shale.server.runtime.SqlDurableSessionStore;
import com.shale.server.runtime.DurableSessionTokenValidator;
import com.shale.server.runtime.LegacyTokenCompatibilityPolicy;
import com.shale.server.runtime.DesktopApplicationInstanceVerifier;
import com.shale.server.runtime.ServerAuthSessionService;
import com.shale.server.runtime.SessionManagementService;
import com.shale.server.runtime.RememberCredentialStore;
import com.shale.server.runtime.SqlRememberCredentialStore;
import com.shale.server.live.InvalidationPublisher;
import com.shale.server.live.HttpInvalidationPublisher;
import org.springframework.core.env.Environment;
import org.springframework.beans.factory.annotation.Qualifier;

import jakarta.servlet.http.HttpServletRequest;

@Configuration
public class ShaleServerServiceConfiguration {

    @Bean
    @Profile({"prod", "azure"})
    ServerSessionResolver serverSessionResolver(ShaleAuthTokenService tokenService, ServerAuthSessionService authSessions) {
        return new BearerTokenServerSessionResolver(tokenService, authSessions);
    }

    @Bean
    @Profile("!dev & !local & !prod & !azure")
    ServerSessionResolver unauthenticatedServerSessionResolver() {
        return new UnauthenticatedServerSessionResolver();
    }

    /**
     * TEMPORARY development-only header resolver. This trusts request headers only
     * while the Spring dev profile is active and is not browser/mobile auth.
     */
    @Bean
    @Profile({"dev", "local"})
    ServerSessionResolver developmentServerSessionResolver(ShaleAuthTokenService tokenService, ServerAuthSessionService authSessions) {
        return new CompositeServerSessionResolver(java.util.List.of(
                new BearerTokenServerSessionResolver(tokenService, authSessions),
                new DevelopmentHeaderServerSessionResolver()));
    }

    @Bean
    ServerRuntimeSessionState serverRuntimeSessionState(
            ServerSessionResolver serverSessionResolver,
            ObjectProvider<HttpServletRequest> currentRequest) {
        return new ServerRuntimeSessionState(serverSessionResolver, currentRequest);
    }

    @Bean
    @Primary
    DbSessionProvider serverDbSessionProvider(
            ServerSessionResolver serverSessionResolver,
            ObjectProvider<HttpServletRequest> currentRequest,
            RuntimeConnectionProvider runtimeConnectionProvider) {
        return new RequestScopedDbSessionProvider(serverSessionResolver, currentRequest, runtimeConnectionProvider);
    }

    @Bean
    DbSessionProvider globalControlPlaneDbSessionProvider(ObjectProvider<DataSources> serverDataSources) {
        return new GlobalControlPlaneDbSessionProvider(
                () -> serverDataSources.getObject().runtime().getConnection());
    }

    @Bean
    @Profile("!dev & !local & !prod & !azure")
    RuntimeConnectionProvider disabledRuntimeConnectionProvider() {
        return principal -> {
            throw new IllegalStateException(
                    "Runtime DB connections are disabled until the dev request-context simulation or real server auth is active.");
        };
    }

    @Bean
    @Profile({"dev", "local", "prod", "azure"})
    DataSources serverDataSources(org.springframework.core.env.Environment environment) {
        return new DataSources(new Config(environment::getProperty));
    }

    @Bean
    @Profile({"dev", "local", "prod", "azure"})
    AppDatabaseHealthCheck appDatabaseHealthCheck(DataSources serverDataSources) {
        return new DataSourcesAppDatabaseHealthCheck(serverDataSources);
    }

    @Bean
    @Profile({"dev", "local", "prod", "azure"})
	RuntimeConnectionProvider runtimeConnectionProvider(DataSources serverDataSources) {
        return new RuntimeSessionServiceConnectionProvider(serverDataSources.runtime());
    }

    @Bean
    TokenRevocationStore tokenRevocationStore() {
        return new InMemoryTokenRevocationStore();
    }

	@Bean
	@Profile({"dev", "local", "prod", "azure"})
	DurableSessionStore durableSessionStore(RuntimeConnectionProvider connections){return new SqlDurableSessionStore(connections);}

	@Bean
	@Profile({"dev", "local", "prod", "azure"})
	RememberCredentialStore rememberCredentialStore(DataSources sources,RuntimeConnectionProvider connections){return new SqlRememberCredentialStore(sources.auth(),connections);}

	@Bean
	@Profile({"dev", "local", "prod", "azure"})
	DurableSessionTokenValidator durableSessionTokenValidator(DurableSessionStore store){return new DurableSessionTokenValidator(store);}

	@Bean
	@Profile({"dev", "local", "prod", "azure"})
	LegacyTokenCompatibilityPolicy legacyTokenCompatibilityPolicy(ShaleAuthTokenService tokens){return LegacyTokenCompatibilityPolicy.fromEnvironment(tokens.ttlSeconds());}

	@Bean
	@Profile({"dev", "local", "prod", "azure"})
	ServerAuthSessionService serverAuthSessionService(ShaleAuthTokenService tokens,DurableSessionStore store,
			DurableSessionTokenValidator validator,LegacyTokenCompatibilityPolicy legacy,TokenRevocationStore revocations){
		return new ServerAuthSessionService(tokens,store,validator,legacy,revocations);
	}

	@Bean
	@Profile({"dev", "local", "prod", "azure"})
	DesktopApplicationInstanceVerifier desktopApplicationInstanceVerifier(RuntimeConnectionProvider connections){return new DesktopApplicationInstanceVerifier(connections);}

	@Bean @Profile({"dev", "local", "prod", "azure"})
	SessionManagementService sessionManagementService(RuntimeConnectionProvider connections,InvalidationPublisher invalidations){return new SessionManagementService(connections,invalidations);}

	@Bean
	InvalidationPublisher invalidationPublisher(Environment environment){
		String endpoint=environment.getProperty("LIVE_PUBLISH_ENDPOINT_URL");
		if(endpoint==null||endpoint.isBlank())return InvalidationPublisher.disabled();
		return new HttpInvalidationPublisher(endpoint,environment.getProperty("FUNCTION_KEY"));
	}

    @Bean
    @Profile({"dev", "local", "prod", "azure"})
    ShaleAuthTokenService shaleAuthTokenService() {
        return ShaleAuthTokenService.fromEnvironment();
    }

    @Bean
    @Profile("!dev & !local & !prod & !azure")
    ShaleAuthTokenService disabledShaleAuthTokenService() {
        return ShaleAuthTokenService.disabled();
    }

    @Bean
    @Profile({"dev", "local", "prod", "azure"})
    AuthService serverAuthService(DataSources serverDataSources) {
        return new AuthServiceImpl(serverDataSources, new BCryptPasswordVerifier());
    }

    @Bean
    @Profile("!dev & !local & !prod & !azure")
    AuthService disabledServerAuthService() {
        return (email, password) -> {
            throw new AuthException(ServerRuntimeSessionState.NOT_IMPLEMENTED_MESSAGE);
        };
    }

    @Bean
    AuthServicePort authServicePort(AuthService serverAuthService) {
        return new AuthServiceAdapter(serverAuthService);
    }

    @Bean
    CurrentUserProfileService currentUserProfileService(DbSessionProvider serverDbSessionProvider) {
        return new UserDaoCurrentUserProfileService(new UserDao(serverDbSessionProvider));
    }

    @Bean
    UserServicePort userServicePort(DbSessionProvider serverDbSessionProvider) {
        return new UserServiceAdapter(new UserDao(serverDbSessionProvider));
    }

    @Bean
    com.shale.data.service.JdbcCaseServicePort caseServicePort(DbSessionProvider serverDbSessionProvider) {
        return new CaseServiceAdapter(new CaseDao(serverDbSessionProvider));
    }

    @Bean
    TaskServicePort taskServicePort(DbSessionProvider serverDbSessionProvider) {
        return new TaskServiceAdapter(new TaskDao(serverDbSessionProvider));
    }

    @Bean
    TaskPolicyConfigurationServicePort taskPolicyConfigurationServicePort(DbSessionProvider serverDbSessionProvider) {
        return new TaskPolicyConfigurationServiceAdapter(new TaskPolicyConfigurationDao(serverDbSessionProvider));
    }

    @Bean
    ContactServicePort contactServicePort(DbSessionProvider serverDbSessionProvider) {
        return new ContactServiceAdapter(new ContactDao(serverDbSessionProvider));
    }

    @Bean
    OrganizationServicePort organizationServicePort(DbSessionProvider serverDbSessionProvider) {
        return new OrganizationServiceAdapter(new OrganizationDao(serverDbSessionProvider), new CaseSummaryDao(serverDbSessionProvider));
    }

    @Bean
    NotificationServicePort notificationServicePort(DbSessionProvider serverDbSessionProvider) {
        return new NotificationServiceAdapter(new NotificationDao(serverDbSessionProvider));
    }

    @Bean
    ApplicationReleaseReadServicePort applicationReleaseReadServicePort(DbSessionProvider serverDbSessionProvider) {
        return new ApplicationReleaseReadServiceAdapter(new ApplicationReleaseReadDao(serverDbSessionProvider));
    }

    @Bean
    ApplicationReleaseImportServicePort applicationReleaseImportServicePort(
            @Qualifier("globalControlPlaneDbSessionProvider") DbSessionProvider globalControlPlaneDbSessionProvider) {
        return new ApplicationReleaseImportServiceAdapter(
                new ApplicationReleaseImportDao(globalControlPlaneDbSessionProvider));
    }

    @Bean
    ApplicationInstanceServicePort applicationInstanceServicePort(DbSessionProvider serverDbSessionProvider) {
        return new ApplicationInstanceServiceAdapter(new ApplicationInstanceDao(serverDbSessionProvider));
    }

    @Bean
    ApplicationInstanceAdminReadServicePort applicationInstanceAdminReadServicePort(DbSessionProvider serverDbSessionProvider) {
        return new ApplicationInstanceAdminReadServiceAdapter(new ApplicationInstanceAdminReadDao(serverDbSessionProvider));
    }
}
