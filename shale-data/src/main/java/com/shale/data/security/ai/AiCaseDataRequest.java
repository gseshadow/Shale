package com.shale.data.security.ai;

/** Request-owned SQL proof, separate from the immutable credential-free identity snapshot.
 * The transport owner closes it in finally AFTER synchronous dispatch and bounded cleanup.
 * Cancellation alone does not close it. Never serialize or log this carrier. */
public final class AiCaseDataRequest implements AutoCloseable {
    private final VerifiedIntegrationContext authority;
    private final ProofDigest proof;
    private final AiCaseDataAccess.Namespace namespace;
    private final AiCaseRequestTiming timing;
    private AiInstallationReadiness installation;
    private long installationGeneration;
    private int users;
    private boolean ownerClosed;
    AiCaseDataRequest(VerifiedIntegrationContext authority, ProofDigest proof) {
        this(authority, proof, AiCaseDataAccess.Namespace.LEGACY_V1);
    }
    AiCaseDataRequest(VerifiedIntegrationContext authority, ProofDigest proof, AiCaseDataAccess.Namespace namespace) {
        this(authority,proof,namespace,new AiCaseRequestTiming(authority.correlationId()));
    }
    AiCaseDataRequest(VerifiedIntegrationContext authority, ProofDigest proof, AiCaseDataAccess.Namespace namespace, AiCaseRequestTiming timing) {
        this.timing=java.util.Objects.requireNonNull(timing);
        this.namespace = java.util.Objects.requireNonNull(namespace);
        this.authority = java.util.Objects.requireNonNull(authority);
        this.proof = java.util.Objects.requireNonNull(proof);
    }
    public VerifiedIntegrationContext authority() { return authority; }
    void bindInstallation(AiInstallationReadiness readiness,long generation) {
        installation=readiness;
        installationGeneration=generation;
    }
    /** Confirm that the proof still belongs to the admitted installation before dispatch and delivery. */
    public void requireInstallationReady() {
        if(installation!=null)installation.requireGeneration(installationGeneration);
    }
    AiCaseDataAccess.Namespace namespace() { return namespace; }
    ProofDigest proof() { return proof; }
    AiCaseRequestTiming timing() { return timing; }
    synchronized Use retain() {
        if(ownerClosed)throw new SecurityException("Integration request is closed.");
        users++;return new Use();
    }
    final class Use implements AutoCloseable {
        private boolean released;
        @Override public void close() {
            synchronized(AiCaseDataRequest.this) {
                if(released)return;released=true;users--;
                if(ownerClosed && users==0){proof.close();timing.emit();}
            }
        }
    }
    @Override public synchronized void close() {
        ownerClosed=true;
        if(users==0){proof.close();timing.emit();}
    }
    @Override public String toString() { return "AiCaseDataRequest[redacted]"; }
}
