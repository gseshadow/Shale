package com.shale.ui.services;

import com.shale.contracts.*;

import static org.junit.jupiter.api.Assertions.*;

import com.shale.data.runtime.DbSessionProvider;
import com.shale.core.service.UserServicePort.*;
import com.shale.contracts.CaseSummaryRecords;
import com.shale.contracts.TaskRecords;
import com.shale.contracts.UserRecords;
import com.shale.data.service.adapter.UserServiceAdapter;
import com.shale.ui.services.UserDetailService.RoleMembership;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.*;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Local-only service regression. Run with build/test-role-output.ps1. */
@EnabledIfEnvironmentVariable(named="ROLE_LAB", matches="ShaleDev")
class RoleAssignmentSqlServerIT {
    private final int tenant = Integer.parseInt(System.getenv("REV_CEDAR"));
    private final int actor = Integer.parseInt(System.getenv("REV_ADMIN"));
    private final int user = Integer.parseInt(System.getenv("REV_OWNER"));
    private final int foreign = Integer.parseInt(System.getenv("REV_FOREIGN"));
    private Connection db;
    private com.shale.data.dao.UserDao dao;
    private UserServiceAdapter service;
    private FirmWideRoleDefinition role;
    private boolean failAudit;
    private int commits, rollbacks;

    @BeforeEach void setup() throws Exception {
        db = DriverManager.getConnection("jdbc:sqlserver://127.0.0.1:51433;databaseName=ShaleDev;"
                + "encrypt=true;trustServerCertificate=true;loginTimeout=5", "ShaleDev_runtime", System.getenv("REV_DB_PASSWORD"));
        sql("EXEC sys.sp_set_session_context N'ShaleClientId'," + tenant);
        principal(actor);
        db.setAutoCommit(false);
        dao = new com.shale.data.dao.UserDao((DbSessionProvider)this::lease);
        service = new UserServiceAdapter(dao);
        role = service.createFirmWideRole(new CreateFirmWideRoleCommand(tenant, actor, "Synthetic " + UUID.randomUUID()));
    }

    @AfterEach void discardFixtures() throws Exception {
        if (db != null) try (Connection connection = db) { connection.rollback(); }
    }

    // Preserve real statement execution, RLS and triggers. Nest DAO units in a rollback-only fixture.
    private Connection lease() {
        final Savepoint start;
        try { start = db.setSavepoint(); } catch (SQLException e) { throw new IllegalStateException(e); }
        return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "close": return null;
                        case "commit": commits++; return null;
                        case "rollback": db.rollback(start); rollbacks++; return null;
                        case "setAutoCommit": assertEquals(false, args[0]); return null;
                        case "prepareStatement":
                            if (failAudit && args[0].toString().contains("INSERT INTO dbo.EntityActionAuditLog"))
                                throw new SQLException("Injected audit failure");
                    }
                    try { return method.invoke(db, args); }
                    catch (InvocationTargetException e) { throw e.getCause(); }
                });
    }

    private void sql(String text) throws SQLException {
        try (Statement s = db.createStatement()) { s.execute(text); }
    }

    private void principal(int id) throws SQLException {
        sql("EXEC sys.sp_set_session_context N'PrincipalUserId'," + id);
    }

    private FirmWideRoleAssignmentCommand command() {
        return new FirmWideRoleAssignmentCommand(tenant, actor, user, role.id());
    }

    private FirmWideRoleAssignmentLifecycleCommand change(FirmWideRoleAssignment a) {
        return new FirmWideRoleAssignmentLifecycleCommand(tenant, actor, a.id(), a.rowVer());
    }

    private FirmWideRoleAssignment stored(boolean deleted) throws Exception {
        try (PreparedStatement p = db.prepareStatement("""
                SELECT a.Id,a.UserId,a.FirmWideRoleDefinitionId,d.Name,a.IsDeleted,a.RowVer,a.DeletedByUserId,a.DeletedAt
                FROM dbo.UserFirmWideRoleAssignments a JOIN dbo.FirmWideRoleDefinitions d
                  ON d.Id=a.FirmWideRoleDefinitionId AND d.ShaleClientId=a.ShaleClientId
                WHERE a.ShaleClientId=? AND a.UserId=? AND d.Id=?
                """)) {
            p.setInt(1, tenant); p.setInt(2, user); p.setInt(3, role.id());
            try (ResultSet r=p.executeQuery()) {
                assertTrue(r.next(), "Expected the synthetic assignment");
                assertEquals(deleted, r.getBoolean(5));
                assertEquals(deleted ? actor : null, r.getObject(7));
                assertEquals(deleted, r.getTimestamp(8) != null);
                var a = new FirmWideRoleAssignment(r.getLong(1), r.getInt(2), r.getInt(3), r.getString(4), deleted, r.getBytes(6));
                assertFalse(r.next(), "Restore must reuse the original row");
                return a;
            }
        }
    }

    private void checkReturned(FirmWideRoleAssignment a) throws Exception {
        var actual = stored(false);
        assertEquals(actual.id(), a.id());
        assertEquals(user, a.userId());
        assertEquals(role.id(), a.definitionId());
        assertEquals(role.name(), a.roleName());
        assertFalse(a.deleted());
        assertArrayEquals(actual.rowVer(), a.rowVer(), "Use persisted post-trigger RowVer");
    }

    private void audit(long id, String... actions) throws Exception {
        try (PreparedStatement p = db.prepareStatement("""
                SELECT Action,ActorUserId,ParentEntityType,ParentEntityId,Metadata FROM dbo.EntityActionAuditLog
                WHERE ShaleClientId=? AND EntityId=? AND EntityType='USER_FIRM_WIDE_ROLE' ORDER BY Id
                """)) {
            p.setInt(1, tenant); p.setLong(2, id);
            try (ResultSet r=p.executeQuery()) {
                for (String action : actions) {
                    assertTrue(r.next(), "Missing assignment audit " + action);
                    assertEquals(action, r.getString(1));
                    assertEquals(actor, r.getInt(2));
                    assertEquals("USER", r.getString(3));
                    assertEquals(user, r.getInt(4));
                    assertFalse(r.getString(5).contains(role.name()));
                }
                assertFalse(r.next(), "Failure must not append a success audit");
            }
        }
    }

    @Test void originalInsertAndUpdatesFailWith334() {
        for (String dml : new String[]{
                "INSERT dbo.UserFirmWideRoleAssignments(ShaleClientId,UserId,FirmWideRoleDefinitionId,CreatedByUserId) OUTPUT inserted.Id SELECT 1,1,1,1 WHERE 1=0",
                "UPDATE dbo.UserFirmWideRoleAssignments SET IsDeleted=1 OUTPUT inserted.Id WHERE 1=0",
                "UPDATE dbo.UserFirmWideRoleAssignments SET IsDeleted=0 OUTPUT inserted.Id WHERE 1=0"}) {
            assertEquals(334, assertThrows(SQLException.class, () -> sql(dml)).getErrorCode());
        }
    }

    @Test void persistedVersionsAndAuditSurviveLifecycleButNotDuplicatesOrStaleWrites() throws Exception {
        var a = service.assignFirmWideRole(command());
        checkReturned(a);
        assertThrows(IllegalArgumentException.class, () -> service.assignFirmWideRole(command()));
        service.removeFirmWideRoleAssignment(change(a));
        var removed = stored(true);
        assertFalse(Arrays.equals(a.rowVer(), removed.rowVer()));
        assertThrows(IllegalStateException.class, () -> service.restoreFirmWideRoleAssignment(change(a)));
        var restored = service.restoreFirmWideRoleAssignment(change(removed));
        checkReturned(restored);
        assertEquals(a.id(), restored.id());
        assertFalse(Arrays.equals(removed.rowVer(), restored.rowVer()));
        assertThrows(IllegalStateException.class, () -> service.removeFirmWideRoleAssignment(change(a)));
        checkReturned(restored);
        audit(a.id(), "ADDED", "REMOVED", "RESTORED");
        assertEquals(4, commits);
    }

    @Test void userManagementServiceRoutesAllThreeActions() throws Exception {
        var detail = new UserDetailService(dao, new com.shale.data.dao.CaseSummaryDao(this::lease), new com.shale.data.dao.TaskDao(this::lease), service);
        var target = dao.findById(user,tenant);
        detail.addRoleToUser(target, new RoleMembership(role,null), actor);
        var a = stored(false);
        detail.removeRoleFromUser(target, new RoleMembership(role,a), actor);
        detail.addRoleToUser(target, new RoleMembership(role,stored(true)), actor);
        assertEquals(a.id(), stored(false).id());
        audit(a.id(), "ADDED", "REMOVED", "RESTORED");
    }

    @Test void unauthorizedActorAndForeignTenantAreRejected() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> service.assignFirmWideRole(
                new FirmWideRoleAssignmentCommand(tenant,actor,foreign,role.id())));
        principal(user);
        assertThrows(SecurityException.class, () -> service.assignFirmWideRole(command()));
        assertThrows(SecurityException.class, () -> service.assignFirmWideRole(
                new FirmWideRoleAssignmentCommand(tenant,user,user,role.id())));
        assertEquals(1, commits);
    }

    @Test void builtInRolesStayFlagOnly() throws Exception {
        for (String key : new String[]{"ADMIN","ATTORNEY"}) {
            try (PreparedStatement p = db.prepareStatement("""
                    IF NOT EXISTS(SELECT 1 FROM dbo.FirmWideRoleDefinitions WHERE ShaleClientId=? AND SystemKey=?)
                    INSERT dbo.FirmWideRoleDefinitions(ShaleClientId,SystemKey,Name,CreatedByUserId) VALUES(?,?,?,?)
                    """)) {
                p.setInt(1,tenant); p.setString(2,key); p.setInt(3,tenant); p.setString(4,key);
                p.setString(5,key); p.setInt(6,actor); p.executeUpdate();
            }
            try (Statement s=db.createStatement(); ResultSet r=s.executeQuery(
                    "SELECT Id FROM dbo.FirmWideRoleDefinitions WHERE ShaleClientId="+tenant+" AND SystemKey='"+key+"'")) {
                assertTrue(r.next());
                int id=r.getInt(1);
                assertThrows(IllegalArgumentException.class, () -> service.assignFirmWideRole(
                        new FirmWideRoleAssignmentCommand(tenant,actor,user,id)));
            }
        }
        assertEquals(1, commits);
    }

    @Test void triggerIndependentlyBlocksFlagMembership() throws Exception {
        sql("IF NOT EXISTS(SELECT 1 FROM dbo.FirmWideRoleDefinitions WHERE ShaleClientId="+tenant+" AND SystemKey='ADMIN') "
                + "INSERT dbo.FirmWideRoleDefinitions(ShaleClientId,SystemKey,Name,CreatedByUserId) VALUES("
                + tenant + ",'ADMIN','ADMIN'," + actor + ")");
        var rejected=assertThrows(SQLException.class, () -> sql(
                "INSERT dbo.UserFirmWideRoleAssignments(ShaleClientId,UserId,FirmWideRoleDefinitionId,CreatedByUserId) "
                + "SELECT ShaleClientId," + user + ",Id," + actor + " FROM dbo.FirmWideRoleDefinitions "
                + "WHERE ShaleClientId=" + tenant + " AND SystemKey='ADMIN'"));
        assertEquals(56806, rejected.getErrorCode(), "The database must defend built-in roles without DAO checks");
    }

    @Test void failedAuditRollsBackSoftRemoval() throws Exception {
        var a=service.assignFirmWideRole(command());
        failAudit=true;
        var error=assertThrows(RuntimeException.class, () -> service.removeFirmWideRoleAssignment(change(a)));
        assertEquals("Injected audit failure", error.getCause().getMessage());
        assertEquals(1,rollbacks);
        checkReturned(a);
        audit(a.id(),"ADDED");
    }
}
