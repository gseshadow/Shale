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
    public void clear(){current.set(null);}
	public boolean clearIf(UUID sessionId){for(;;){Credential value=current.get();if(value==null||!value.sessionId().equals(sessionId))return false;if(current.compareAndSet(value,null))return true;}}
    private volatile boolean paused;
    public void pause(){paused=true;}
    public void resume(){paused=false;}
    public Optional<String> bearerToken(){return current().filter(c->!paused && c.expiresAt().isAfter(Instant.now())).map(Credential::accessToken);}
}
