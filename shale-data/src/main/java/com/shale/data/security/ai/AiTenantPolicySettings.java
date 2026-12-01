package com.shale.data.security.ai;

import com.shale.core.runtime.DbSessionProvider;
import com.shale.data.security.ai.AiIntegrationSecurityService.Policy;
import com.shale.data.security.ai.AiIntegrationSecurityService.RowVersion;

import java.sql.SQLException;
import java.util.UUID;

/** Scoped Settings capability. The database rechecks the current WEB session and administrator. */
public final class AiTenantPolicySettings {
    private final DbSessionProvider tenant;

    public AiTenantPolicySettings(DbSessionProvider tenant) {
        this.tenant = tenant;
    }

    public Policy inspect(UUID webSession) {
        return apply(webSession, false, null);
    }

    public Policy enable(UUID webSession, RowVersion expected) {
        return apply(webSession, true, expected);
    }

    private Policy apply(UUID webSession, boolean enable, RowVersion expected) {
        try {
            return AiSql.one(AiSql.call(tenant, "AiTenantPolicySettingsV1", rows -> {
                byte[] version = rows.getBytes("RowVer");
                return new Policy(rows.getBoolean("Enabled"), version == null ? null : new RowVersion(version));
            }, webSession, enable, expected == null ? null : expected.bytes(), UUID.randomUUID()));
        } catch (IllegalStateException failure) {
            if (failure.getCause() instanceof SQLException sql) {
                switch (sql.getErrorCode()) {
                    case 58403, 59831 -> throw new SecurityException("Current tenant administrator required.");
                    case 58407 -> throw new Conflict();
                    default -> { }
                }
            }
            throw failure;
        }
    }

    public static final class Conflict extends RuntimeException {
        private Conflict() { super("Tenant AI policy changed."); }
    }
}
