package com.shale.data.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;

/** Read the DBA-owned release latch on checkout, before handing out a pooled connection. */
public final class ParticipantReadiness {
    private ParticipantReadiness() {}

    public enum State { ORIGINAL, EXPANDED, VERIFIED, INCOMPLETE, MAINTENANCE }

    public static final class Unavailable extends RuntimeException {
        private final State state;
        public Unavailable(State state) {
            super(switch (state) {
                case ORIGINAL -> "This database needs the Shale participant update. Contact your administrator.";
                case EXPANDED -> "Participant conversion is pending. Try again after maintenance.";
                case MAINTENANCE -> "Shale is under maintenance. Please try again later.";
                default -> "Shale cannot verify the database update. Ask your administrator to check migration status.";
            });
            this.state = state;
        }
        public State state() { return state; }
    }

    static State decode(int revision, String phase, boolean signed) {
        if (revision != 2) return State.INCOMPLETE;
        if ("VERIFIED".equals(phase) && signed) return State.VERIFIED;
        if ("EXPANDED".equals(phase) && !signed) return State.EXPANDED;
        if ("MAINTENANCE".equals(phase)) return State.MAINTENANCE;
        return State.INCOMPLETE;
    }

    public static State inspect(Connection c) {
        try (var p = c.prepareStatement("""
                SELECT Revision, Phase, VerifiedAt FROM dbo.ParticipantRelease WHERE SingletonId=1
                """)) {
            p.setQueryTimeout(5);
            try (var rows = p.executeQuery()) {
                return rows.next() ? decode(rows.getInt(1), rows.getString(2), rows.getTimestamp(3) != null)
                                   : State.INCOMPLETE;
            }
        } catch (SQLException failure) {
            // Metadata is only needed to diagnose an installation predating the latch.
            if (failure.getErrorCode() == 208) {
                try (var s = c.createStatement();
                     var r = s.executeQuery("""
                         SELECT CASE WHEN OBJECT_ID('dbo.CaseUsers') IS NOT NULL
                           AND OBJECT_ID('dbo.ActiveCaseUsers') IS NULL
                           AND COL_LENGTH('dbo.CaseUsers','TeamRemovedAt') IS NULL
                           AND COL_LENGTH('dbo.PartyRoles','ParticipantScope') IS NULL
                           AND OBJECT_ID('dbo.CasePartyAssignments') IS NULL THEN 1 ELSE 0 END
                         """)) {
                    if (r.next() && r.getInt(1) == 1) return State.ORIGINAL;
                } catch (SQLException ignored) { /* fail closed */ }
            }
            return State.INCOMPLETE;
        }
    }

    public static void requireVerified(Connection c) {
        State state = inspect(c);
        if (state != State.VERIFIED) throw new Unavailable(state);
    }

    static final class Pool extends HikariDataSource {
        Pool(HikariConfig config) { super(config); }

        @Override public Connection getConnection() throws SQLException {
            Connection connection = super.getConnection();
            try {
                requireVerified(connection);
                return connection;
            } catch (RuntimeException failure) {
                try { connection.close(); } catch (SQLException ignored) { /* retain safe message */ }
                throw failure;
            }
        }
    }
}
