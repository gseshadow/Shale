package com.shale.data.dao;

import com.shale.core.runtime.DbSessionProvider;
import java.sql.SQLException;
import java.util.Optional;

/** Minimal current-employee context, scoped again on the authenticated runtime connection. */
public final class WorkspaceIdentityDao {
    private final DbSessionProvider db;
    public WorkspaceIdentityDao(DbSessionProvider db) { this.db = db; }

    public record Identity(Integer organizationId, boolean admin, boolean attorney) {}

    public Optional<Identity> current(int tenant, int user) {
        try (var connection = db.requireConnection();
             var query = connection.prepareStatement("""
                     SELECT organization_id, is_admin, is_attorney FROM dbo.Users
                     WHERE ShaleClientId=? AND Id=? AND is_deleted=0 AND IsRemoved=0
                     """)) {
            query.setInt(1, tenant);
            query.setInt(2, user);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) return Optional.empty();
                return Optional.of(new Identity(rows.getObject(1, Integer.class),
                        rows.getBoolean(2), rows.getBoolean(3)));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Workspace context unavailable.");
        }
    }
}
