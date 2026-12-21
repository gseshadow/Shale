package com.shale.server.oauth;

import com.shale.data.config.AcceptanceVerificationBudget;
import com.shale.data.config.InstallationVerificationBudget;
import com.shale.server.mcp.CimdCaseConnections;

import com.microsoft.sqlserver.jdbc.SQLServerDataSource;
import com.shale.core.runtime.DbSessionProvider;
import com.shale.data.config.AiJdbcUrl;
import com.shale.data.runtime.RuntimeSessionService;
import com.shale.data.security.ai.AiOAuthExchangeStore;
import com.shale.server.mcp.McpPayloadLogFilter;
import java.sql.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.core.env.Environment;

/** Dedicated unpooled sources, following the existing bootstrap provider. No provisioning or fallback. */
final class CimdRuntimeConnections {
    static final Map<String, String> ROLES;
    static {
        var roles = new LinkedHashMap<String, String>();
        roles.put("case", "AiExternalCaseRuntimeV2");
        roles.put("reviewer", "AiCimdAuthorizationCatalogV1");
        roles.put("publisher", "AiApplicationPublisher");
        roles.put("approval", "AiApplicationTenant");
        roles.put("onboarding", "AiExternalOnboardingRuntimeV2");
        roles.put("browser", "AiExternalOAuthBrowserV2");
        roles.put("issuer", "AiExternalOAuthIssuerV2");
        roles.put("metadata", "AiExternalMetadataPublisherV2");
        roles.put("resolver", "AiExternalOAuthResolverV2");
        roles.put("neutral", "AiExternalOAuthNeutralV2");
        ROLES = Collections.unmodifiableMap(roles);
    }
    private final Map<String, DataSource> sources;
    private final Map<String, DataSource> installationSources;
    private final String database;
    private final com.shale.data.security.ai.AiExternalContract contract;
    com.shale.data.security.ai.AiExternalContract contract(){return contract;}

    CimdRuntimeConnections(Environment env) {
        this(configured(env, false), configured(env, true), env.getRequiredProperty("shale.ai.data.database"), CimdRuntimeEligibility.contract(env));
    }

    CimdRuntimeConnections(Map<String, DataSource> sources, String database) {
        this(sources, sources, database);
    }

    CimdRuntimeConnections(Map<String, DataSource> sources, Map<String, DataSource> installationSources, String database) {
        this(sources,installationSources,database,com.shale.data.security.ai.AiExternalContract.DCR_V3);
    }
    private CimdRuntimeConnections(Map<String,DataSource> sources,Map<String,DataSource> installationSources,String database,
            com.shale.data.security.ai.AiExternalContract contract) {
        this.contract=Objects.requireNonNull(contract);
        this.sources = Map.copyOf(sources);
        this.installationSources = Map.copyOf(installationSources);
        if (!this.sources.keySet().equals(this.installationSources.keySet())) throw unavailable();
        this.database = database;
    }

    static Map<String, String> roles(Environment env) {
        var roles = new LinkedHashMap<>(ROLES);
        if (env.getProperty("shale.ai.dcr.enabled", Boolean.class, false)) {
            roles.put("dcr-endpoint", "AiDcrEndpointV3");
            roles.put("dcr-metadata", "AiDcrMetadataReaderV2");
        }
        if(CimdRuntimeEligibility.contract(env).remembersConnections()) {
            roles.put("case","AiRememberedCaseRuntimeV1");roles.put("issuer","AiRememberedOAuthIssuerV1");
            roles.put("resolver","AiRememberedOAuthResolverV1");roles.put("connections","AiRememberedConnectionUserV1");
        }
        if(CimdRuntimeEligibility.contract(env).untilRevokedApproval()) {
            roles.put("case","AiPersistentCaseRuntimeV1");roles.put("issuer","AiPersistentOAuthIssuerV1");
            roles.put("resolver","AiPersistentOAuthResolverV1");roles.put("connections","AiPersistentConnectionUserV1");
            roles.put("browser","AiPersistentOAuthBrowserV1");roles.put("onboarding","AiPersistentOnboardingV1");
            roles.put("approval","AiPersistentApplicationTenantV1");
        }
        if (env.getProperty("shale.ai.tenant-policy-settings.enabled", Boolean.class, false)) {
            if (!CimdRuntimeEligibility.contract(env).untilRevokedApproval()) throw unavailable();
            roles.put("tenant-policy-settings", "AiTenantPolicySettingsRoleV1");
        }
        return roles;
    }

    /** Validate the entire settings set before creating sources or opening any connection. */
    static void validate(Environment env) {
        for (String name : roles(env).keySet()) settings(env, "shale.ai.cimd.runtime." + name);
        settings(env, "shale.ai.data.verifier");
        settings(env, "shale.ai.oauth.bootstrap");
        var config = new com.shale.data.config.Config(env::getProperty);
        AiJdbcUrl.validate(config.aiCaseDataJdbcUrl());
        config.aiCaseDataUser();
        config.aiCaseDataPassword();
    }

    private static Map<String, DataSource> configured(Environment env, boolean installation) {
        validate(env);
        var sources = new LinkedHashMap<String, DataSource>();
        for (String name : roles(env).keySet()) sources.put(name, source(env, "shale.ai.cimd.runtime." + name, installation));
        return sources;
    }

    static DataSource source(Environment env, String prefix) {
        return source(env, prefix, false);
    }

    static DataSource installationSource(Environment env, String prefix) {
        return source(env, prefix, true);
    }

    private static DataSource source(Environment env, String prefix, boolean installation) {
        var settings = settings(env, prefix);
        McpPayloadLogFilter.installSqlProtection();
        var source = new SQLServerDataSource();
        source.setURL(settings.url());
        source.setUser(settings.user());
        source.setPassword(settings.password());
        source.setEncrypt("true");
        source.setTrustServerCertificate(false);
        source.setLoginTimeout(installation ? 30 : AcceptanceVerificationBudget.loginSeconds(2));
        source.setSocketTimeout(installation ? InstallationVerificationBudget.NETWORK_MILLIS : AcceptanceVerificationBudget.networkMillis(5000));
        return restoringReadBudget(source, installation ? InstallationVerificationBudget.NETWORK_MILLIS : AcceptanceVerificationBudget.networkMillis(5000));
    }

    /** The pinned driver can retain its shorter login socket limit after connecting.
     * Restore the configured read budget before context setup or any security procedure. */
    static DataSource restoringReadBudget(DataSource source, int networkMillis) {
        Objects.requireNonNull(source);
        if (networkMillis <= 0) throw new IllegalArgumentException("Finite SQL read budget required.");
        return new ReadBudgetSource(source, networkMillis);
    }

    private record ReadBudgetSource(DataSource delegate, int networkMillis) implements DataSource {
        private Connection restore(Connection connection) throws SQLException {
            try {
                connection.setNetworkTimeout(Runnable::run, networkMillis);
                return connection;
            } catch (SQLException | RuntimeException failure) {
                try { connection.close(); } catch (SQLException closeFailure) { failure.addSuppressed(closeFailure); }
                throw failure;
            }
        }
        @Override public Connection getConnection() throws SQLException { return restore(delegate.getConnection()); }
        @Override public Connection getConnection(String user, String password) throws SQLException { return restore(delegate.getConnection(user, password)); }
        @Override public java.io.PrintWriter getLogWriter() throws SQLException { return delegate.getLogWriter(); }
        @Override public void setLogWriter(java.io.PrintWriter writer) throws SQLException { delegate.setLogWriter(writer); }
        @Override public int getLoginTimeout() throws SQLException { return delegate.getLoginTimeout(); }
        @Override public void setLoginTimeout(int seconds) throws SQLException { delegate.setLoginTimeout(seconds); }
        @Override public java.util.logging.Logger getParentLogger() throws SQLFeatureNotSupportedException { return delegate.getParentLogger(); }
        @Override public <T> T unwrap(Class<T> type) throws SQLException { return type.isInstance(this) ? type.cast(this) : delegate.unwrap(type); }
        @Override public boolean isWrapperFor(Class<?> type) throws SQLException { return type.isInstance(this) || delegate.isWrapperFor(type); }
        @Override public String toString() { return "CimdReadBudgetSource[redacted]"; }
    }

    private record Settings(String url, String user, String password) {
        @Override public String toString() { return "CimdSqlSettings[redacted]"; }
    }

    private static Settings settings(Environment env, String prefix) {
        String url = AiJdbcUrl.validate(required(env, prefix + ".jdbc-url"));
        String expected = required(env, "shale.ai.data.database");
        boolean database = Arrays.stream(url.split(";")).skip(1).anyMatch(part -> {
            int split = part.indexOf('=');
            return split > 0 && part.substring(0, split).trim().equalsIgnoreCase("databaseName")
                    && part.substring(split + 1).equals(expected);
        });
        if (!database) throw unavailable();
        return new Settings(url, required(env, prefix + ".username"), required(env, prefix + ".password"));
    }

    private static String required(Environment env, String key) {
        String value = env.getProperty(key);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing required runtime setting: " + key);
        return value;
    }

    DataSource source(String name) { return Objects.requireNonNull(sources.get(name)); }

    DbSessionProvider neutral(String name) {
        return () -> {
            long started = System.nanoTime();
            try { return source(name).getConnection(); }
            catch (SQLException failure) {
                throw OAuthFailureDiagnostics.leaseFailure(OAuthFailureDiagnostics.FailureStage.CONNECTION_ACQUIRE, started, failure);
            }
        };
    }

    DbSessionProvider scoped(String name, AiOAuthExchangeStore.Owner owner) {
        if (owner == null || owner.tenantId() <= 0 || owner.userId() <= 0) throw unavailable();
        return () -> {
            var session = new RuntimeSessionService(source(name));
            session.initialize(owner.tenantId(), owner.userId());
            long started = System.nanoTime();
            try {
                return session.getConnection(5, failure -> OAuthFailureDiagnostics.leaseFailure(
                        OAuthFailureDiagnostics.FailureStage.SESSION_SETUP, started, failure));
            } catch (SQLException failure) {
                throw OAuthFailureDiagnostics.leaseFailure(OAuthFailureDiagnostics.FailureStage.CONNECTION_ACQUIRE, started, failure);
            }
        };
    }

    /** Verify actual configured principals once at construction, before capability publication.
     * Existing Case startup/admission catalogs still verify every role/member/permission and source. */
    void verifyIsolation(Map<String, String> roles, List<DataSource> forbidden) {
        verifyIsolation(roles, forbidden, InstallationVerificationBudget.deadline());
    }

    void verifyIsolation(Map<String, String> roles, List<DataSource> forbidden, long deadline) {
        var sids = new HashSet<String>();
        Identity anchor = null, predecessor = null;
        String capability = "predecessor-case";
        try {
            var labels = List.of("predecessor-case", "ordinary-auth", "ordinary-runtime", "predecessor-reviewer", "oauth-bootstrap");
            for (int i = 0; i < forbidden.size(); i++) {
                capability = i < labels.size() ? labels.get(i) : "other-forbidden";
                var identity = identity(CimdCaseConnections.installationBounded(forbidden.get(i)).apply(deadline), null);
                sids.add(identity.sid());
                if (predecessor == null) predecessor = identity;
            }
            for (var entry : roles.entrySet()) {
                capability = ROLES.containsKey(entry.getKey()) || Set.of("dcr-endpoint", "dcr-metadata", "connections", "tenant-policy-settings").contains(entry.getKey())
                        ? entry.getKey() : "unknown-capability";
                var source = Objects.requireNonNull(installationSources.get(entry.getKey()));
                var identity = identity(CimdCaseConnections.installationBounded(source).apply(deadline), entry.getValue());
                if (!database.equals(identity.database()) || !sids.add(identity.sid())) throw unavailable();
                if (anchor == null) anchor = identity;
                else if (!anchor.server().equals(identity.server())) throw unavailable();
            }
            // The first forbidden source is the independently attested predecessor Case identity.
            capability = "predecessor-binding";
            if (anchor == null || predecessor == null || !database.equals(predecessor.database())
                    || !anchor.server().equals(predecessor.server())) throw unavailable();
        } catch (SQLException failure) {
            String state = failure.getSQLState();
            if (state == null || !state.matches("[A-Z0-9]{5}")) state = "NONE";
            String kind = failure instanceof SQLTimeoutException || Set.of("HYT00", "HYT01").contains(state)
                    ? "SQL_TIMEOUT" : "SQL_FAILURE";
            throw verificationFailure(capability, kind, failure.getErrorCode(), state);
        } catch (IllegalStateException failure) {
            throw verificationFailure(capability, "IDENTITY_MISMATCH", 0, "NONE");
        }
    }

    private static IllegalStateException verificationFailure(String capability, String kind, int code, String state) {
        // Never retain a JDBC cause: driver messages may contain credentials or SQL payloads.
        return new IllegalStateException("CIMD runtime identity verification failed; capability=" + capability
                + "; failureKind=" + kind + "; sqlCode=" + code + "; sqlState=" + state);
    }

    private record Identity(String database, String server, String sid) { }

    private static Identity identity(DataSource source, String role) throws SQLException {
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            connection.setNetworkTimeout(Runnable::run, AcceptanceVerificationBudget.networkMillis(5000));
            statement.setQueryTimeout(AcceptanceVerificationBudget.querySeconds(5));
            // Existing ordinary pools need no catalog visibility merely to compare their SID.
            // The current database principal's token is authoritative even when its catalog row
            // is hidden. Capability callers retain the complete contained-user/session checks.
            String identitySql = role == null ? """
                    SELECT DB_NAME(), CONVERT(nvarchar(128),SERVERPROPERTY('ServerName')), sid
                    FROM sys.user_token WHERE principal_id=USER_ID()
                    """ : """
                    SELECT DB_NAME(), CONVERT(nvarchar(128),SERVERPROPERTY('ServerName')), p.sid,
                      USER_NAME(), USER_ID(), ORIGINAL_LOGIN(), p.type, p.authentication_type,
                      CONVERT(int,SERVERPROPERTY('EngineEdition')), @@TRANCOUNT, @@OPTIONS,
                      SESSION_CONTEXT(N'ShaleClientId'), SESSION_CONTEXT(N'PrincipalUserId'),
                      (SELECT COUNT(*) FROM sys.dm_exec_sessions WHERE session_id=@@SPID
                        AND authenticating_database_id=DB_ID() AND original_security_id=p.sid)
                    FROM sys.database_principals p WHERE principal_id=USER_ID()
                    """;
            try (var rows = statement.executeQuery(identitySql)) {
                if (!rows.next() || rows.getBytes(3) == null || rows.getBytes(3).length == 0
                        || rows.getString(1) == null || rows.getString(2) == null) throw unavailable();
                var identity = new Identity(rows.getString(1), rows.getString(2), Base64.getEncoder().encodeToString(rows.getBytes(3)));
                if (role != null) {
                    if (rows.getInt(5) <= 4 || !Objects.equals(rows.getString(4), rows.getString(6))
                            || !"S".equals(rows.getString(7)) || rows.getInt(8) != 2 || rows.getInt(9) != 5
                            || rows.getInt(10) != 0 || (rows.getInt(11) & 2) != 0
                            || rows.getObject(12) != null || rows.getObject(13) != null || rows.getInt(14) != 1)
                        throw unavailable();
                    String user = rows.getString(4);
                    try (var tokens = connection.createStatement()) {
                        tokens.setQueryTimeout(AcceptanceVerificationBudget.querySeconds(5));
                        try (var tokenRows = tokens.executeQuery("SELECT name FROM sys.user_token")) {
                            var names = new HashSet<String>();
                            while (tokenRows.next()) names.add(tokenRows.getString(1));
                            if (!names.equals(Set.of(user, "public", role))) throw unavailable();
                        }
                    }
                }
                if (rows.next()) throw unavailable();
                return identity;
            }
        }
    }

    @Override public String toString() { return "CimdRuntimeConnections[redacted]"; }
    private static IllegalStateException unavailable() {
        return new IllegalStateException("Dedicated contained runtime identity/configuration required.");
    }
}
