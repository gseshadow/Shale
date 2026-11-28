package com.shale.data.security.ai;

import com.shale.core.security.ai.AiScope;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A committed staging approval never counts as persistent trust when its required audit fails. */
class AiTenantApplicationServiceTest {
    final UUID approval=UUID.randomUUID();
    final AiIntegrationSecurityService.RowVersion version=new AiIntegrationSecurityService.RowVersion(new byte[8]);
    AiDcrApplicationStoreTest.Jdbc jdbc(boolean grant) {
        var db=new AiDcrApplicationStoreTest.Jdbc();db.values.put("ApprovalId",approval.toString());db.values.put("State","APPROVED");
        db.values.put("ExpiresAt",Timestamp.from(Instant.now().plusSeconds(90L*86400)));db.values.put("UntilRevoked",grant);return db;
    }
    @Test void persistentDecisionCommitsStagingBeforeIndependentRequiredGrant() {
        var stage=jdbc(false);var grant=jdbc(true);int[] leases={0};
        var service=new AiTenantApplicationService(()->++leases[0]==1?stage.requireConnection():grant.requireConnection(),AiExternalContract.UNTIL_REVOKED_V1);
        assertEquals(approval,service.decide(approval,version,AiTenantApplicationService.Decision.APPROVE,AiScope.fromMask(3),0).approvalId());
        assertEquals(2,leases[0]);assertEquals("{call dbo.AiPersistentDecideApplicationV1(?,?,?,?,?,?)}",stage.procedure);assertEquals(90,stage.bindings.get(5));
        assertEquals("{call dbo.AiGrantUntilRevokedApprovalV1(?,?,?)}",grant.procedure);assertEquals(approval,grant.bindings.get(1));
    }
    @Test void requiredGrantFailureStopsWithoutReplayOrSuccessfulReturn() {
        var stage=jdbc(false);var grant=jdbc(false);int[] leases={0};
        var service=new AiTenantApplicationService(()->++leases[0]==1?stage.requireConnection():grant.requireConnection(),AiExternalContract.UNTIL_REVOKED_V1);
        assertThrows(IllegalStateException.class,()->service.decide(approval,version,AiTenantApplicationService.Decision.APPROVE,AiScope.fromMask(3),0));assertEquals(2,leases[0]);
    }
    @Test void timedPredecessorKeepsItsOriginalSingleDecisionAndDayLimit() {
        var db=jdbc(false);int[] leases={0};var service=new AiTenantApplicationService(()->{leases[0]++;return db.requireConnection();});
        service.decide(approval,version,AiTenantApplicationService.Decision.APPROVE,AiScope.fromMask(3),1);
        assertEquals(1,leases[0]);assertEquals("{call dbo.AiDecideApplicationV1(?,?,?,?,?,?)}",db.procedure);assertEquals(1,db.bindings.get(5));
        assertThrows(IllegalArgumentException.class,()->service.decide(approval,version,AiTenantApplicationService.Decision.APPROVE,AiScope.fromMask(3),0));
        assertThrows(IllegalStateException.class,()->service.grantUntilRevoked(approval,version));assertEquals(1,leases[0]);
    }
}
