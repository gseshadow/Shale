package com.shale.data.security.ai;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AiInstallationReadinessTest {
    @Test void unverifiedInstallationFailsClosedUntilVerificationPublishes() {
        var state=new AiInstallationReadiness(()->0,100);
        assertThrows(AiInstallationReadiness.Unavailable.class,state::requireReady);
        state.verified();
        state.requireReady();
    }
    @Test void successfulRefreshExtendsOnlyInstallationIntegrityLifetime() {
        var clock=new AtomicLong();var state=new AiInstallationReadiness(clock::get,100);
        state.verified();clock.set(90);state.requireReady();state.verified();
        clock.set(189);state.requireReady();clock.set(190);
        assertThrows(AiInstallationReadiness.Unavailable.class,state::requireReady);
        state.requireOpen();
        assertThrows(AiInstallationReadiness.Unavailable.class,state::requireReady);
        state.verified();
        state.requireReady();
    }
    @Test void withdrawalDoesNotRestoreReadinessWhenVerificationStarts() {
        var state=new AiInstallationReadiness(()->0,100);
        state.verified();state.withdraw();
        state.requireOpen();
        assertThrows(AiInstallationReadiness.Unavailable.class,state::requireReady);
        state.verified();
        state.requireReady();
    }
    @Test void proofReturnedDuringWithdrawalIsDisposedBeforeAdmission() {
        var state=new AiInstallationReadiness(()->0,100);
        var proof=new AiCaseDataRequest(IntegrationCaseReadTest.context(7,72),new ProofDigest(new byte[32]));
        state.verified();
        long previous=state.admissionGeneration();
        state.withdraw();
        state.verified();
        assertThrows(AiInstallationReadiness.Unavailable.class,()->state.confirm(previous,proof));
        assertThrows(SecurityException.class,proof::retain,"A withheld proof must already be closed");
    }
    @Test void proofSurvivesRoutineRenewalButCannotBeDeliveredAfterAnExpiredProofIsReplaced() {
        var clock=new AtomicLong();
        var state=new AiInstallationReadiness(clock::get,100);
        state.verified();
        try(var proof=state.confirm(state.admissionGeneration(),
                new AiCaseDataRequest(IntegrationCaseReadTest.context(7,72),new ProofDigest(new byte[32])))) {
            clock.set(90);state.verified();
            proof.requireInstallationReady();
            clock.set(190);state.verified();
            assertThrows(AiInstallationReadiness.Unavailable.class,proof::requireInstallationReady);
        }
    }
    @Test void closeDuringVerificationPermanentlyWithholdsReadiness() {
        var state=new AiInstallationReadiness(()->0,100);state.verified();state.close();
        assertThrows(AiInstallationReadiness.Unavailable.class,state::verified);
        assertThrows(AiInstallationReadiness.Unavailable.class,state::requireReady);
    }
    @Test void monotonicClockWrapDoesNotExtendOrPrematurelyExpireTheLease() {
        var clock=new AtomicLong(Long.MAX_VALUE-10);var state=new AiInstallationReadiness(clock::get,100);
        state.verified();clock.addAndGet(99);state.requireReady();clock.incrementAndGet();
        assertThrows(AiInstallationReadiness.Unavailable.class,state::requireReady);
    }
}
