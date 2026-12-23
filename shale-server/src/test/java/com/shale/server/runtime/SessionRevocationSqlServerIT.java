package com.shale.server.runtime;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.*;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import com.shale.core.model.ClientType;
import com.shale.core.model.ReleaseChannel;
import com.shale.server.live.InvalidationPublisher;

/** Run via build/test-session-revocation.ps1 on synthetic ShaleDev only. */
@EnabledIfEnvironmentVariable(named = "REVOCATION_LAB", matches = "ShaleDev")
class SessionRevocationSqlServerIT {
    private static final String URL = "jdbc:sqlserver://127.0.0.1:51433;databaseName=ShaleDev;"
            + "encrypt=true;trustServerCertificate=true;loginTimeout=5";
    private final ServerPrincipal owner = actor("OWNER", "CEDAR");
    private final ServerPrincipal admin = actor("ADMIN", "CEDAR");
    private final ServerPrincipal foreign = actor("FOREIGN", "LUMEN");
    private final SqlDurableSessionStore store = new SqlDurableSessionStore(this::open);
    private final Map<UUID, ServerPrincipal> created = new HashMap<>();
    private final List<UUID> sent = new ArrayList<>();
    private final InvalidationPublisher publisher = new InvalidationPublisher() {
        public void applicationPolicyChanged(ReleaseChannel channel) { fail("Unexpected policy event"); }
        public void sessionInvalidated(int tenant, UUID sid) {
            assertEquals(owner.shaleClientId(), tenant);
            // A fresh connection must already see the commit when the hint arrives.
            assertNotNull(store.find(owner, sid).orElseThrow().revokedAt());
            sent.add(sid);
        }
    };
    private final SessionManagementService service = new SessionManagementService(this::open, publisher);

    private static ServerPrincipal actor(String user, String tenant) {
        return new ServerPrincipal(Integer.parseInt(System.getenv("REV_" + user)),
                Integer.parseInt(System.getenv("REV_" + tenant)), null);
    }

    private Connection open(ServerPrincipal actor) throws SQLException {
        Connection c = DriverManager.getConnection(URL, "ShaleDev_runtime", System.getenv("REV_DB_PASSWORD"));
        try (Statement s = c.createStatement()) {
            s.execute("SET LOCK_TIMEOUT 3000");
            s.execute("EXEC sys.sp_set_session_context N'ShaleClientId'," + actor.shaleClientId());
            s.execute("EXEC sys.sp_set_session_context N'PrincipalUserId'," + actor.userId());
            return c;
        } catch (SQLException failure) {
            c.close();
            throw failure;
        }
    }

    private UUID create(ServerPrincipal actor) {
        UUID id = store.create(actor, ClientType.WEB, null, UUID.randomUUID(), Instant.now().plusSeconds(600)).sessionId();
        created.put(id, actor);
        return id;
    }

    @AfterEach void retireTestSessions() {
        created.forEach((sid, actor) -> {
            if (store.find(actor, sid).orElseThrow().revokedAt() == null) store.revoke(actor, sid, "USER_LOGOUT");
        });
    }

    private int audits(ServerPrincipal actor, String event, UUID target, int count) throws SQLException {
        try (Connection c = open(actor); PreparedStatement p = c.prepareStatement(
                "SELECT COUNT(*) FROM dbo.SessionSecurityAuditLog WHERE ShaleClientId=? AND ActorUserId=? "
                + "AND EventType=? AND AffectedCount=? AND TargetSessionId " + (target == null ? "IS NULL" : "=?"))) {
            p.setInt(1, actor.shaleClientId());
            p.setInt(2, actor.userId());
            p.setString(3, event);
            p.setInt(4, count);
            if (target != null) p.setObject(5, target);
            try (ResultSet r = p.executeQuery()) { r.next(); return r.getInt(1); }
        }
    }

    @Test void enabledTriggerRejectsOriginalOutputEvenWithoutMatches() throws Exception {
        try (Connection c = open(owner); Statement s = c.createStatement()) {
            SQLException failure = assertThrows(SQLException.class, () -> s.executeQuery(
                    "UPDATE dbo.UserSessions SET UpdatedAt=SYSUTCDATETIME() OUTPUT INSERTED.SessionId WHERE 1=0"));
            assertEquals(334, failure.getErrorCode(), "Expected enabled UPDATE trigger to reject bare OUTPUT");
        }
    }

    @Test void adminAndRepeatPreserveOriginalRevocationAndAuditEachRequest() throws Exception {
        UUID sid = create(owner), current = create(admin);
        service.revokeTenantSessionAsAdmin(admin, current, sid);
        var first = store.find(owner, sid).orElseThrow();
        assertEquals("ADMIN_REVOKED", first.revocationReason());
        service.revokeOwnSession(owner, create(owner), sid);
        assertEquals(first, store.find(owner, sid).orElseThrow());
        assertEquals(1, audits(admin, "ADMIN_REVOKE", sid, 1));
        assertEquals(1, audits(owner, "SELF_REVOKE", sid, 1));
        assertEquals(List.of(sid, sid), sent);
    }

    @Test void otherPersonalSessionAndCurrentLogoutAreDistinct() throws Exception {
        UUID current = create(owner), other = create(owner);
        service.revokeOwnSession(owner, current, other);
        assertEquals("USER_REVOKED", store.find(owner, other).orElseThrow().revocationReason());
        assertNull(store.find(owner, current).orElseThrow().revokedAt());
        service.revokeCurrentSession(owner, current);
        assertEquals("USER_LOGOUT", store.find(owner, current).orElseThrow().revocationReason());
        assertEquals(1, audits(owner, "SELF_LOGOUT", current, 1));
        assertEquals(List.of(other), sent);
    }

    @Test void boundBearerLogoutUsesSeparateDurableStore() {
        var clock = Clock.systemUTC();
        var tokens = new ShaleAuthTokenService(UUID.randomUUID().toString(), 3600, clock);
        var auth = new ServerAuthSessionService(tokens, store, new DurableSessionTokenValidator(store),
                new LegacyTokenCompatibilityPolicy(Instant.now(), 3600, clock), new InMemoryTokenRevocationStore());
        var bearer = tokens.verifyToken(auth.issue(owner)).orElseThrow();
        UUID sid = UUID.fromString(bearer.sessionId());
        created.put(sid, owner);
        auth.logout(bearer);
        assertFalse(auth.validate(bearer));
        assertEquals("USER_LOGOUT", store.find(owner, sid).orElseThrow().revocationReason());
    }

    @Test void bulkPublishesOnlyNewlyRevokedSessionsAndHandlesZeroRows() throws Exception {
        UUID current = create(owner), first = create(owner), second = create(owner), old = create(owner);
        store.revoke(owner, old, "USER_LOGOUT");
        // Refuse to revoke other work on this synthetic account, including concurrent logins.
        var bulk = new SessionManagementService(actor -> {
            Connection c = open(actor);
            try {
                c.setAutoCommit(false);
                try (PreparedStatement p = c.prepareStatement("SELECT SessionId FROM dbo.UserSessions WITH (UPDLOCK,HOLDLOCK) "
                        + "WHERE ShaleClientId=? AND UserId=? AND RevokedAt IS NULL")) {
                    p.setInt(1, actor.shaleClientId());
                    p.setInt(2, actor.userId());
                    try (ResultSet r = p.executeQuery()) {
                        while (r.next()) if (!created.containsKey(UUID.fromString(r.getString(1))))
                            throw new SQLException("Sign out Cedar assistant2 before running this test");
                    }
                }
                return c;
            } catch (SQLException failure) {
                c.rollback();
                c.close();
                throw failure;
            }
        }, publisher);
        int before = audits(owner, "SELF_REVOKE_OTHERS", null, 2);
        assertEquals(2, bulk.revokeOtherOwnSessions(owner, current));
        assertEquals(before + 1, audits(owner, "SELF_REVOKE_OTHERS", null, 2));
        assertEquals(0, bulk.revokeOtherOwnSessions(owner, current));
        assertEquals(2, sent.size());
        assertEquals(Set.of(first, second), Set.copyOf(sent));
        assertNull(store.find(owner, current).orElseThrow().revokedAt());
        assertEquals("USER_LOGOUT", store.find(owner, old).orElseThrow().revocationReason());
    }

    @Test void forbiddenAndForeignTargetsRemainActive() throws Exception {
        UUID local = create(owner), other = create(admin), outside = create(foreign);
        assertThrows(SecurityException.class, () -> service.revokeTenantSessionAsAdmin(owner, local, other));
        assertThrows(NoSuchElementException.class, () -> service.revokeOwnSession(owner, local, other));
        assertThrows(NoSuchElementException.class, () -> service.revokeTenantSessionAsAdmin(admin, other, outside));
        assertNull(store.find(admin, other).orElseThrow().revokedAt());
        assertNull(store.find(foreign, outside).orElseThrow().revokedAt());
        assertEquals(0, audits(admin, "ADMIN_REVOKE", outside, 1));
        assertTrue(sent.isEmpty());
    }

    @Test void failureAfterAuditRollsBackBothWritesAndPublishesNothing() throws Exception {
        UUID current = create(owner), target = create(owner);
        var failing = new SessionManagementService(actor -> {
            Connection c = open(actor);
            return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class},
                    (proxy, method, args) -> {
                        if (method.getName().equals("commit")) throw new SQLException("Injected before commit");
                        try { return method.invoke(c, args); }
                        catch (InvocationTargetException e) { throw e.getCause(); }
                    });
        }, publisher);
        var failure = assertThrows(IllegalStateException.class, () -> failing.revokeOwnSession(owner, current, target));
        assertEquals("Injected before commit", failure.getCause().getMessage());
        assertNull(store.find(owner, target).orElseThrow().revokedAt());
        assertEquals(0, audits(owner, "SELF_REVOKE", target, 1));
        assertTrue(sent.isEmpty());
    }
}
