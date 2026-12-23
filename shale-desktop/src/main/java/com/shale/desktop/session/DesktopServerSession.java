package com.shale.desktop.session;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** Process-local bearer authority. Phase 7C intentionally provides no restart/remember-me persistence. */
public final class DesktopServerSession {
    public record Credential(String accessToken,UUID sessionId,UUID currentJti,Instant expiresAt){
        public Credential{if(accessToken==null||accessToken.isBlank())throw new IllegalArgumentException("accessToken");java.util.Objects.requireNonNull(sessionId);java.util.Objects.requireNonNull(currentJti);java.util.Objects.requireNonNull(expiresAt);}
    }
    private final AtomicReference<Credential> current=new AtomicReference<>();
    public Optional<Credential> current(){return Optional.ofNullable(current.get());}
    public void install(Credential credential){current.set(java.util.Objects.requireNonNull(credential));paused=false;}
    public void clear(){current.set(null);interruptions.incrementAndGet();}
	public boolean clearIf(UUID sessionId){for(;;){Credential value=current.get();if(value==null||!value.sessionId().equals(sessionId))return false;if(current.compareAndSet(value,null)){interruptions.incrementAndGet();return true;}}}
    // API calls may run concurrently. A rotation must not invalidate their JTI mid-request.
    private final java.util.concurrent.locks.ReentrantReadWriteLock exchange =
            new java.util.concurrent.locks.ReentrantReadWriteLock(true);

    <T> T request(java.util.function.Supplier<T> action) {
        var before=current.get();
        var lock=exchange.readLock();
        lock.lock();
        try {
            var after=current.get();
            if(before!=null && after!=null && !before.sessionId().equals(after.sessionId()))
                throw new IllegalStateException("Login changed while waiting for authentication");
            if(before==null && after!=null)throw new IllegalStateException("No active login at request start");
            return action.get();
        } finally {
            lock.unlock();
        }
    }

    void rotate(Runnable action) {
        var lock=exchange.writeLock();
        lock.lock();
        try { action.run(); }
        finally { lock.unlock(); }
    }

    private volatile boolean paused;
    private final java.util.concurrent.atomic.AtomicLong interruptions=new java.util.concurrent.atomic.AtomicLong();
    public long interruptionCount(){return interruptions.get();}
    public void pause(){paused=true;interruptions.incrementAndGet();}
    public void resume(){paused=false;}
    public Optional<String> bearerToken(){return current().filter(c->!paused && c.expiresAt().isAfter(Instant.now())).map(Credential::accessToken);}
}
