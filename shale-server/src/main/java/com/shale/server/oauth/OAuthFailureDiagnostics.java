package com.shale.server.oauth;

import com.microsoft.sqlserver.jdbc.SQLServerException;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.LoggerFactory;

/** Closed operational metadata only. Never pass request values, exception text or a throwable to logging. */
final class OAuthFailureDiagnostics {
    enum Stage { HUMAN_AUTH, ONBOARDING, APPROVAL, CONSENT_VIEW, AUTHORIZE, CLIENT_AUTH, CODE_EXCHANGE, REFRESH, REVOCATION,
        CONNECTION_LIST, CONNECTION_DISCONNECT }
    enum ClientFlow { AUTHORIZATION_CODE, REFRESH_TOKEN, REVOCATION, OTHER }
    enum FailureStage { CONNECTION_ACQUIRE, SESSION_SETUP, SQL_CALL, APPLICATION }
    private record SqlDiagnostic(String reason, int code, String state, String procedure) {}
    private static final class LeaseFailure extends IllegalStateException {
        private final FailureStage stage;
        private final long leaseMillis;
        private final SqlDiagnostic sql;

        private LeaseFailure(FailureStage stage, long started, SQLException failure) {
            super("Dedicated contained runtime identity/configuration required.");
            this.stage = stage;
            this.leaseMillis = elapsedMillis(started);
            this.sql = sqlDiagnostic(failure);
        }
    }
    private static final Set<String> REVIEWED_PROCEDURES = Set.of(
            "AiLockV1", "AiActorV1", "AiEnabledV1",
            "AiPersistentLoadClientV1", "AiPersistentBeginOAuthV1", "AiBeginOAuthV1",
            "AiDcrPrepareMetadataV2", "AiExternalResolvePublicationV2", "AiExternalPublishMetadataV2",
            "AiPersistentOAuthAuthorityV1", "AiPersistentRememberedOAuthAuthorityV1",
            "AiPersistentRememberedRequireAuthorityV1", "AiPersistentRememberedRequireLifetimeV1",
            "AiPersistentRememberedResolveCodeV1", "AiPersistentRememberedResolveRefreshV1",
            "AiPersistentRememberedLoadClientProofV1",
            "AiRememberedResolveCodeV1", "AiRememberedResolveRefreshV1", "AiRememberedLoadClientProofV1",
            "AiRememberedRequireAuthorityV1", "AiRememberedRequireLifetimeV1",
            "AiPersistentRememberedListConnectionsV1", "AiPersistentRememberedDisconnectV1",
            "AiPersistentRememberedRevokeRootV1", "AiRememberedListConnectionsV1",
            "AiRememberedDisconnectV1", "AiRememberedRevokeRootV1");
    private OAuthFailureDiagnostics() {}
    static IllegalStateException leaseFailure(FailureStage stage, long started, SQLException failure) {
        return new LeaseFailure(stage, started, failure);
    }

    static void browserRejected(Stage stage, IllegalStateException failure, UUID correlation, long started) {
        var sql = sqlDiagnostic(failure);
        var lease = failure instanceof LeaseFailure recorded ? recorded : null;
        var failedStage = lease != null ? lease.stage :
                sql.state().equals("NONE") ? FailureStage.APPLICATION : FailureStage.SQL_CALL;
        LoggerFactory.getLogger(OAuthFailureDiagnostics.class).warn(
                "SHALE_MCP_OAUTH_FAILURE stage={} reason={} sqlCode={} sqlState={} sqlProcedure={} failedStage={} elapsedMillis={} leaseMillis={} correlation={}",
                stage, sql.reason(), sql.code(), sql.state(), sql.procedure(), failedStage, elapsedMillis(started),
                lease == null ? "NONE" : lease.leaseMillis, correlation);
    }

    private static long elapsedMillis(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    static void rejected(Stage stage, RuntimeException failure) {
        rejected(stage, null, failure);
    }
    static void clientRejected(ClientFlow flow, RuntimeException failure) {
        rejected(Stage.CLIENT_AUTH, flow, failure);
    }
    private static void rejected(Stage stage, ClientFlow flow, RuntimeException failure) {
        var sql = sqlDiagnostic(failure);
        var logger = LoggerFactory.getLogger(OAuthFailureDiagnostics.class);
        if (stage == Stage.CONNECTION_LIST || stage == Stage.CONNECTION_DISCONNECT) {
            logger.warn("SHALE_MCP_CONNECTION_FAILURE stage={} reason={} sqlCode={} sqlState={} sqlProcedure={}",
                    stage, sql.reason(), sql.code(), sql.state(), sql.procedure());
            return;
        }
        if (flow != null) {
            logger.atLevel(failure instanceof IllegalStateException ? org.slf4j.event.Level.WARN : org.slf4j.event.Level.DEBUG)
                    .log("SHALE_MCP_OAUTH_FAILURE stage={} reason={} sqlCode={} sqlState={} flow={} sqlProcedure={}",
                            stage, sql.reason(), sql.code(), sql.state(), flow, sql.procedure());
            return;
        }
        // Expected invalid requests remain debug-only, avoiding a warning for every rejected sign-in.
        logger.atLevel(failure instanceof IllegalStateException ? org.slf4j.event.Level.WARN : org.slf4j.event.Level.DEBUG)
                .log("SHALE_MCP_OAUTH_FAILURE stage={} reason={} sqlCode={} sqlState={}",
                        stage, sql.reason(), sql.code(), sql.state());
    }

    private static SqlDiagnostic sqlDiagnostic(Throwable failure) {
        String reason = failure instanceof SecurityException ? "SECURITY" :
                failure instanceof IllegalArgumentException ? "INVALID_INPUT" : "UNAVAILABLE";
        int sqlCode = 0;
        String sqlState = "NONE";
        String procedure = "NONE";
        var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        var pending = new ArrayDeque<Throwable>();
        pending.add(failure);
        for (int count = 0; !pending.isEmpty() && count < 16; count++) {
            var cause = pending.removeFirst();
            if (!seen.add(cause)) continue;
            if (cause instanceof LeaseFailure lease) return lease.sql;
            if (cause instanceof SQLException sql) {
                String state = sql.getSQLState();
                boolean timeout = sql instanceof SQLTimeoutException || "HYT00".equals(state) || "HYT01".equals(state);
                reason = timeout ? "SQL_TIMEOUT" : "SQL_REJECTED";
                sqlCode = sql.getErrorCode();
                sqlState = state != null && state.matches("[A-Z0-9]{5}") ? state : "UNKNOWN";
                procedure = procedure(sql);
                if (sqlCode != 0 || timeout) break;
                if (sql.getNextException() != null) pending.addLast(sql.getNextException());
            }
            if (cause.getCause() != null) pending.addLast(cause.getCause());
        }
        return new SqlDiagnostic(reason, sqlCode, sqlState, procedure);
    }

    private static String procedure(SQLException failure) {
        if (failure instanceof SQLServerException sql && sql.getSQLServerError() != null) {
            String name = sql.getSQLServerError().getProcedureName();
            if (name != null && name.startsWith("dbo.")) name = name.substring(4);
            if (name != null && REVIEWED_PROCEDURES.contains(name)) return name;
        }
        return "UNKNOWN";
    }
}
