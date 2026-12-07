package com.shale.data.security.ai;

import java.time.Duration;
import java.util.function.LongSupplier;

/** Installation integrity only. Never stores a credential, principal, grant or tenant decision. */
public final class AiInstallationReadiness implements AutoCloseable {
    private final LongSupplier clock;
    private final long maximumAge;
    private boolean verified, closed;
    private long verifiedAt, generation;

    public AiInstallationReadiness() { this(System::nanoTime, Duration.ofMinutes(15).toNanos()); }
    AiInstallationReadiness(LongSupplier clock,long maximumAge) {
        if(maximumAge<=0)throw new IllegalArgumentException("Positive verification lifetime required.");
        this.clock=java.util.Objects.requireNonNull(clock);this.maximumAge=maximumAge;
    }
    public synchronized void requireOpen() { if(closed)throw new Unavailable(); }
    /** Publish only after a complete successful installation verification. */
    public synchronized void verified() {
        requireOpen();
        long now=clock.getAsLong();
        if(verified && now-verifiedAt>=maximumAge)generation++;
        verifiedAt=now;
        verified=true;
    }
    public synchronized void requireReady() {
        requireOpen();
        if(!verified || clock.getAsLong()-verifiedAt>=maximumAge)throw new Unavailable();
    }
    /** Capture the installation generation before acquiring a resource proof. */
    public synchronized long admissionGeneration() {
        requireReady();
        return generation;
    }
    synchronized void requireGeneration(long expected) {
        requireReady();
        if(expected!=generation)throw new Unavailable();
    }
    /** Bind a new proof to the verified installation that admitted it. */
    public AiCaseDataRequest confirm(long expected,AiCaseDataRequest request) {
        try {
            requireGeneration(expected);
            request.bindInstallation(this,expected);
            return request;
        } catch (Unavailable unavailable) {
            request.close();
            throw unavailable;
        }
    }
    /** Fail closed until another complete installation verification succeeds. */
    public synchronized void withdraw() { verified=false;generation++; }
    @Override public synchronized void close() { closed=true;verified=false; }
    public static final class Unavailable extends IllegalStateException {
        public Unavailable() { super("AI installation verification unavailable."); }
    }
}
