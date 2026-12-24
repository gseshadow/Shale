package com.shale.data.dao;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import static com.shale.data.dao.EntityActionAuditEvent.*;

public final class DirectoryDeletion {
    private DirectoryDeletion() {}

    public static final class Linked extends IllegalStateException {
        private final List<Integer> cases;
        private final int tenant;
        private final int actor;

        private Linked(int tenant, int actor, List<Integer> cases) {
            super("This entry still has active case associations. Review them in Parties before deleting it.");
            this.tenant = tenant;
            this.actor = actor;
            this.cases = cases;
        }

        public List<Integer> visibleCases(Integer currentTenant, Integer currentActor) {
            return Integer.valueOf(tenant).equals(currentTenant) && Integer.valueOf(actor).equals(currentActor)
                    ? cases : List.of();
        }
    }

    // PartyAssignmentDao.requireEntity holds a shared lock through every add/restore.
    // Take the incompatible lock first, then inspect even unmanaged associations.
    static int lock(Connection c, int tenant, int id, boolean contact) throws SQLException {
        if (c.getAutoCommit()) throw new IllegalStateException("Directory deletion requires a transaction.");
        int actor;
        try (var p = c.prepareStatement("""
                SELECT id FROM dbo.Users WITH(HOLDLOCK)
                WHERE id=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId'))
                AND ShaleClientId=? AND ShaleClientId=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId'))
                AND is_admin=1 AND ISNULL(is_deleted,0)=0 AND ISNULL(IsRemoved,0)=0
                """)) {
            p.setInt(1, tenant);
            try (var r = p.executeQuery()) {
                if (!r.next()) throw new SecurityException("An active administrator is required.");
                actor = r.getInt(1);
            }
        }
        String table = contact ? "dbo.Contacts" : "dbo.Organizations";
        try (var p = c.prepareStatement("SELECT IsDeleted FROM " + table +
                " WITH(XLOCK,HOLDLOCK) WHERE Id=? AND ShaleClientId=?")) {
            p.setInt(1, id);
            p.setInt(2, tenant);
            try (var r = p.executeQuery()) {
                if (!r.next() || r.getBoolean(1)) return actor;
            }
        }
        String column = contact ? "ContactId" : "OrganizationId";
        try (var p = c.prepareStatement("""
                SELECT c.Id FROM dbo.CaseParties cp WITH(HOLDLOCK)
                LEFT JOIN dbo.Cases c ON c.Id=cp.CaseId AND c.ShaleClientId=? AND ISNULL(c.IsDeleted,0)=0
                WHERE cp.%s=? AND cp.RemovedAtUtc IS NULL AND cp.MergedIntoPartyId IS NULL
                ORDER BY c.Id
                """.formatted(column))) {
            p.setInt(1, tenant);
            p.setInt(2, id);
            try (var r = p.executeQuery()) {
                if (r.next()) {
                    var ids = new LinkedHashSet<Integer>();
                    do {
                        long key = r.getLong(1);
                        if (key > 0 && key <= Integer.MAX_VALUE) ids.add((int)key);
                    } while (r.next());
                    throw new Linked(tenant, actor, List.copyOf(ids));
                }
            }
        }
        return actor;
    }

    static void audit(Connection c, int tenant, int actor, int id, boolean contact) throws SQLException {
        new EntityActionAuditDao().append(c, EntityActionAuditEvent.now(tenant, actor,
                contact ? EntityType.CONTACT : EntityType.ORGANIZATION, id, Action.DELETED, null, null,
                Map.of(contact ? MetadataKey.CONTACT_ID : MetadataKey.ORGANIZATION_ID, id)));
    }
}
