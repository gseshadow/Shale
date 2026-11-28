package com.shale.server.oauth;

import com.shale.core.security.ai.AiScope;
import com.shale.data.security.ai.*;
import com.shale.server.oauth.cimd.CimdMetadataService;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Explicit tenant trust must be reviewed by the current admin; personal consent stays separate. */
class CimdApplicationAccessTest {
    final String client="dcr."+"a".repeat(64);
    final UUID application=UUID.randomUUID(),approval=UUID.randomUUID(),integration=UUID.randomUUID(),web=UUID.randomUUID();
    final AiIntegrationSecurityService.RowVersion version=new AiIntegrationSecurityService.RowVersion(new byte[8]);
    final Set<AiScope> scopes=AiScope.fromMask(3);
    final AiTenantApplicationService approvals=mock(AiTenantApplicationService.class);
    final AiCimdOnboardingStore onboarding=mock(AiCimdOnboardingStore.class);
    final AiCimdOAuthStore metadata=mock(AiCimdOAuthStore.class);
    final CimdOAuthLifecycle lifecycle=mock(CimdOAuthLifecycle.class);
    CimdApplicationAccess access;
    @BeforeEach void setup() {
        SecurityContextHolder.getContext().setAuthentication(ShaleOAuthHuman.authentication(new ShaleOAuthHuman.Identity(7,71,web)));
        when(metadata.contract()).thenReturn(AiExternalContract.UNTIL_REVOKED_V1);
        when(lifecycle.inspect(any())).thenReturn(new OAuthApplicationMetadata("https://shale.test/oauth/mcp",new OAuthApplicationIdentifier(client),"Synthetic",List.of("http://127.0.0.1:27890/callback"),Set.of("none"),Set.of("authorization_code","refresh_token"),List.of(),"00".repeat(32),Instant.now().plusSeconds(60),scopes));
        var services=new CimdServices(mock(AiApplicationRegistryService.class),owner->{assertEquals(new AiOAuthExchangeStore.Owner(7,71),owner);return onboarding;},owner->approvals,owner->mock(AiCimdOAuthStore.class),owner->mock(AiCimdOAuthStore.class),metadata,mock(AiCimdOAuthStore.class),mock(AiCimdOAuthStore.class));
        access=new CimdApplicationAccess(services,mock(CimdMetadataService.class),lifecycle);
    }
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    AiCimdOnboardingStore.State state(String status,boolean admin,boolean trust,Instant expires) {
        return new AiCimdOnboardingStore.State(admin,new AiApplicationRegistryService.Application(application,1,false,version),new byte[32],1,new AiTenantApplicationService.Approval(approval,application,1,integration,status,scopes,expires,version),trust);
    }
    void state(AiCimdOnboardingStore.State value){when(onboarding.find(client,web)).thenReturn(value);}
    @Test void freshApprovalChoosesUntilRevokedAndDoesNotMintPersonalConsent() {
        state(state("PENDING",true,false,Instant.now().plusSeconds(60)));
        var result=access.decide(client,approval,new byte[8],"APPROVE",scopes);
        verify(approvals).decide(eq(approval),argThat(v->Arrays.equals(version.bytes(),v.bytes())),eq(AiTenantApplicationService.Decision.APPROVE),eq(scopes),eq(0));
        verify(approvals,never()).grantUntilRevoked(any(),any());
        assertEquals("UNTIL_REVOKED",result.get("approval_lifetime"));
    }
    @Test void partialApprovalRequiresExplicitExactScopeReviewBeforeGrant() {
        state(state("APPROVED",true,false,Instant.now().plusSeconds(60)));
        assertThrows(SecurityException.class,()->access.decide(client,approval,new byte[8],"APPROVE",AiScope.fromMask(1)));
        verifyNoInteractions(approvals);
        access.decide(client,approval,new byte[8],"APPROVE",scopes);
        verify(approvals).grantUntilRevoked(eq(approval),argThat(v->Arrays.equals(version.bytes(),v.bytes())));
        verify(approvals,never()).decide(any(),any(),any(),any(),anyInt());
    }
    @Test void grantFailureDoesNotClaimApprovalOrAutomaticallyRetry() {
        state(state("APPROVED",true,false,Instant.now().plusSeconds(60)));
        doThrow(new IllegalStateException("Required audit unavailable")).when(approvals).grantUntilRevoked(any(),any());
        assertThrows(IllegalStateException.class,()->access.decide(client,approval,new byte[8],"APPROVE",scopes));
        verify(approvals,times(1)).grantUntilRevoked(eq(approval),argThat(v->Arrays.equals(version.bytes(),v.bytes())));
    }
    @Test void currentAdminAndExactApprovalIdentityAreRequired() {
        state(state("PENDING",false,false,Instant.now().plusSeconds(60)));
        assertThrows(SecurityException.class,()->access.decide(client,approval,new byte[8],"APPROVE",scopes));
        state(state("PENDING",true,false,Instant.now().plusSeconds(60)));
        assertThrows(SecurityException.class,()->access.decide(client,UUID.randomUUID(),new byte[8],"APPROVE",scopes));
        verifyNoInteractions(approvals);
    }
    @Test void persistentProjectionStaysApprovedBeyondLegacyDateWithoutMutation() {
        state(state("APPROVED",true,true,Instant.now().minusSeconds(100L*86400)));
        var result=access.request(client,scopes);
        assertEquals("APPROVED",result.get("state"));assertEquals("UNTIL_REVOKED",result.get("approval_lifetime"));
        verifyNoInteractions(approvals);
    }
    @Test void expiredTimedApprovalNeedsReplacementAndNeverAutomaticallyPromotes() {
        state(state("APPROVED",true,false,Instant.now().minusSeconds(1)));
        assertEquals("APPROVAL_REVIEW_REQUIRED",access.request(client,scopes).get("state"));
        verifyNoInteractions(approvals);
    }
}
