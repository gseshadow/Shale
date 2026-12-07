package com.shale.data.security.ai;

import java.time.Duration;
import java.util.function.LongSupplier;

/** Installation integrity only. Never stores a credential, principal, grant or tenant decision. */
public final class AiInstallationReadiness implements AutoCloseable {
    private final LongSupplier clock;
    private final long maximumAge;
    private boolean verified, closed;
    private long verifiedAt;

    public AiInstallationReadiness() { this(System::nanoTime, Duration.ofMinutes(15).toNanos()); }
    AiInstallationReadiness(LongSupplier clock,long maximumAge) {
        if(maximumAge<=0)throw new IllegalArgumentException("Positive verification lifetime required.");
        this.clock=java.util.Objects.requireNonNull(clock);this.maximumAge=maximumAge;
    }
    public synchronized void requireOpen() { if(closed)throw new Unavailable(); }
    /** Publish only after a complete successful installation verification. */
    public synchronized void verified() {
        requireOpen();
        verifiedAt=clock.getAsLong();
        verified=true;
    }
    public synchronized void requireReady() {
        requireOpen();
        if(!verified || clock.getAsLong()-verifiedAt>=maximumAge)throw new Unavailable();
    }
    /** Recheck after JDBC so a concurrently withdrawn installation cannot admit a new proof. */
    public AiCaseDataRequest confirm(AiCaseDataRequest request) {
        try {
            requireReady();
            return request;
        } catch (Unavailable unavailable) {
            request.close();
            throw unavailable;
        }
    }
    /** Fail closed until another complete installation verification succeeds. */
    public synchronized void withdraw() { verified=false; }
    @Override public synchronized void close() { closed=true;verified=false; }
    public static final class Unavailable extends IllegalStateException {
        public Unavailable() { super("AI installation verification unavailable."); }
    }
}
