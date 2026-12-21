package com.shale.data.security.ai;

import com.shale.core.runtime.DbSessionProvider;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.*;

/** Authenticated owner's connection metadata and revocation only. No business-data access. */
public final class AiRememberedConnectionStore {
    private final DbSessionProvider db;
    private final AiExternalContract contract;
    public AiRememberedConnectionStore(DbSessionProvider db) { this(db,AiExternalContract.REMEMBERED_V1); }
    public AiRememberedConnectionStore(DbSessionProvider db,AiExternalContract contract) { this.db=Objects.requireNonNull(db);this.contract=Objects.requireNonNull(contract);if(!contract.remembersConnections())throw new IllegalArgumentException("Remembered management contract required."); }
    public record ConnectionInfo(UUID connectionId,String clientName,int scopeMask,Instant consentedAt,
            Instant lastUsedAt,Instant idleExpiresAt,String state) { }
    public List<ConnectionInfo> list(UUID webSession) {
        Objects.requireNonNull(webSession);
        var rows=AiSql.call(db,contract.untilRevokedApproval()?"AiPersistentRememberedListConnectionsV1":"AiRememberedListConnectionsV1",r->{
            String state=r.getString("ConnectionState");int mask=r.getInt("ScopeMask");
            if(!Set.of("CONNECTED","DISCONNECTED","EXPIRED","UNAVAILABLE").contains(state) || mask<1 || mask>3)
                throw new java.sql.SQLException("Invalid connection state.");
            Timestamp last=r.getTimestamp("LastUsedAt",java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")));
            return new ConnectionInfo(AiSql.uuid(r,"ConnectionId"),r.getString("ClientName"),mask,
                    AiSql.instant(r,"ConsentedAt"),last==null?null:last.toInstant(),AiSql.instant(r,"IdleExpiresAt"),state);
        },webSession);
        if(rows.size()>100)throw new SecurityException("Bounded connection inventory required.");
        return rows;
    }
    public void disconnect(UUID webSession,UUID connectionId) {
        AiSql.call(db,contract.untilRevokedApproval()?"AiPersistentRememberedDisconnectV1":"AiRememberedDisconnectV1",r->true,Objects.requireNonNull(webSession),Objects.requireNonNull(connectionId),UUID.randomUUID());
    }
    @Override public String toString(){return "RememberedConnectionStore[redacted]";}
}
