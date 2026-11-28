package com.shale.server.oauth;

import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import org.slf4j.LoggerFactory;

/** Closed operational metadata only. Never pass request values, exception text or a throwable to logging. */
final class OAuthFailureDiagnostics {
    enum Stage { HUMAN_AUTH, ONBOARDING, APPROVAL, CONSENT_VIEW, AUTHORIZE, CLIENT_AUTH, CODE_EXCHANGE, REFRESH, REVOCATION }
    private OAuthFailureDiagnostics() {}
    static void rejected(Stage stage, RuntimeException failure) {
        String reason = failure instanceof SecurityException ? "SECURITY" :
                failure instanceof IllegalArgumentException ? "INVALID_INPUT" : "UNAVAILABLE";
        int sqlCode = 0;
        String sqlState = "NONE";
        var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        var pending = new ArrayDeque<Throwable>();
        pending.add(failure);
        for (int count = 0; !pending.isEmpty() && count < 16; count++) {
            var cause = pending.removeFirst();
            if (!seen.add(cause)) continue;
            if (cause instanceof SQLException sql) {
                reason = sql instanceof SQLTimeoutException ? "SQL_TIMEOUT" : "SQL_REJECTED";
                sqlCode = sql.getErrorCode();
                String state = sql.getSQLState();
                sqlState = state != null && state.matches("[A-Za-z0-9]{1,16}") ? state : "UNKNOWN";
                if (sqlCode != 0 || sql instanceof SQLTimeoutException) break;
                if (sql.getNextException() != null) pending.addLast(sql.getNextException());
            }
            if (cause.getCause() != null) pending.addLast(cause.getCause());
        }
        var logger = LoggerFactory.getLogger(OAuthFailureDiagnostics.class);
        // Expected invalid requests remain debug-only, avoiding a warning for every rejected sign-in.
        if (failure instanceof IllegalStateException)
            logger.warn("SHALE_MCP_OAUTH_FAILURE stage={} reason={} sqlCode={} sqlState={}", stage, reason, sqlCode, sqlState);
        else
            logger.debug("SHALE_MCP_OAUTH_FAILURE stage={} reason={} sqlCode={} sqlState={}", stage, reason, sqlCode, sqlState);
    }
}
