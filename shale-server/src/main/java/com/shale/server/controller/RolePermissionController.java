package com.shale.server.controller;

import com.shale.contracts.*;

import com.shale.data.runtime.DbSessionProvider;
import com.shale.data.dao.*;
import com.shale.data.dao.EntityActionAuditEvent.*;
import com.shale.server.runtime.ServerRuntimeSessionState;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/workspace/role-permissions")
public final class RolePermissionController {
    private final DbSessionProvider db;
    private final ServerRuntimeSessionState sessions;

    public RolePermissionController(DbSessionProvider db, ServerRuntimeSessionState sessions) {
        this.db = db;
        this.sessions = sessions;
    }

    @GetMapping
    public ResponseEntity<RolePermission.Settings> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(run(null, null));
    }

    @PostMapping("/{role}/overview")
    public ResponseEntity<Void> change(@PathVariable("role") int role, @RequestBody RolePermission.Change input) {
        if (role <= 0 || input == null || input.enabled() == null || input.version() == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        run(role, input);
        return ResponseEntity.noContent().build();
    }

    private RolePermission.Settings run(Integer role, RolePermission.Change input) {
        var principal = sessions.requirePrincipal();
        int tenant = principal.shaleClientId(), actor = principal.userId();
        try (var c = db.requireConnection()) {
            c.setAutoCommit(false);
            try {
                requireAdmin(c, tenant, actor);
                var rows = load(c, tenant, role);
                if (role != null) {
                    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                    save(c, tenant, actor, rows.getFirst(), input);
                    sessions.fenceDesktopWrite(c, principal);
                }
                c.commit();
                return new RolePermission.Settings(rows);
            } catch (Exception error) {
                c.rollback();
                throw error;
            }
        } catch (ResponseStatusException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    private static void requireAdmin(Connection c, int tenant, int actor) throws SQLException {
        try (var q = c.prepareStatement("""
                SELECT 1 FROM dbo.Users WITH (HOLDLOCK)
                WHERE ShaleClientId=? AND Id=? AND is_admin=1 AND ISNULL(is_deleted,0)=0 AND ISNULL(IsRemoved,0)=0
                AND Id=CAST(SESSION_CONTEXT(N'PrincipalUserId') AS int)
                AND ShaleClientId=CAST(SESSION_CONTEXT(N'ShaleClientId') AS int)
                """)) {
            q.setInt(1, tenant);
            q.setInt(2, actor);
            try (var r = q.executeQuery()) {
                if (!r.next()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            }
        }
    }

    private static List<RolePermission> load(Connection c, int tenant, Integer role) throws SQLException {
        var roles = new ArrayList<RolePermission>();
        String lock = role == null ? "" : "WITH (UPDLOCK,HOLDLOCK)";
        try (var q = c.prepareStatement("""
                SELECT d.Id,d.Name,d.SystemKey,d.IsActive,d.RowVer,g.Enabled,g.RowVer
                FROM dbo.FirmWideRoleDefinitions d %s
                LEFT JOIN dbo.FirmRolePermissions g %s ON g.ShaleClientId=d.ShaleClientId
                  AND g.RoleId=d.Id AND g.PermissionKey=?
                WHERE d.ShaleClientId=? AND d.IsDeleted=0 %s
                ORDER BY d.SortOrder,d.Name,d.Id
                """.formatted(lock,lock,role == null ? "" : "AND d.Id=?"))) {
            q.setString(1, RolePermission.OVERVIEW);
            q.setInt(2, tenant);
            if (role != null) q.setInt(3, role);
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    String key = r.getString(3);
                    var grant = r.getBytes(7);
                    var version = HexFormat.of().formatHex(r.getBytes(5)) + "."
                            + (grant == null ? "" : HexFormat.of().formatHex(grant));
                    roles.add(new RolePermission(r.getInt(1), r.getString(2), key,
                            r.getBoolean(4), "ADMIN".equals(key) || r.getBoolean(6), version));
                }
            }
        }
        return List.copyOf(roles);
    }

    private static void save(Connection c, int tenant, int actor, RolePermission role,
                             RolePermission.Change change) throws SQLException {
        if (role.permanent()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (!role.version().equals(change.version()) || role.enabled() == change.enabled())
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        String sql = role.version().endsWith(".")
                ? "INSERT dbo.FirmRolePermissions(Enabled,ShaleClientId,RoleId,PermissionKey) VALUES(?,?,?,?)"
                : "UPDATE dbo.FirmRolePermissions SET Enabled=? WHERE ShaleClientId=? AND RoleId=? AND PermissionKey=?";
        try (var q = c.prepareStatement(sql)) {
            q.setBoolean(1, change.enabled());
            q.setInt(2, tenant);
            q.setInt(3, role.roleId());
            q.setString(4, RolePermission.OVERVIEW);
            if (q.executeUpdate() != 1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        new EntityActionAuditDao().append(c, new EntityActionAuditEvent(0,tenant,actor,
                EntityType.FIRM_WIDE_ROLE, role.roleId(), Action.UPDATED, Instant.now(),
                null,null,null,RolePermission.OVERVIEW,Map.of(MetadataKey.ACTIVE, change.enabled().toString())));
    }
}
