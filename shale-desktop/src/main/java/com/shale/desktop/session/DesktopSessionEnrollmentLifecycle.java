package com.shale.desktop.session;

import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;import org.slf4j.LoggerFactory;

/** Coordinates the one post-JDBC exchange per authenticated desktop generation. */
public final class DesktopSessionEnrollmentLifecycle {
    public enum State { NOT_CONFIGURED, PENDING, ENROLLED, COMPATIBILITY, SECURITY_REJECTED }
    private static final Logger log=LoggerFactory.getLogger(DesktopSessionEnrollmentLifecycle.class);
    private final DesktopSessionEnrollmentClient client;private final DesktopServerSession session;private final AtomicLong generation=new AtomicLong();
    private volatile Pending pending;private volatile State state;
	private final ProtectedRememberCredentialStore protectedStore;private final java.util.UUID installationId;
	private volatile String pendingRememberCredential;
    private volatile String activeSecret;
    private String proposed;
    private volatile String endReason;
    public String endReason(){return endReason;}
    private java.time.Instant retryAt=java.time.Instant.MIN;
    private int failures;
    private synchronized boolean matches(DesktopServerSession.Credential old){
        return session.current().orElse(null)==old && state==State.ENROLLED;
    }
    boolean renewIfDue(DesktopServerSession.Credential old,int tenant,int user,java.time.Instant now){
        if(!matches(old) || activeSecret==null || old.expiresAt().isAfter(now.plusSeconds(120)))return false;
        recover(old,tenant,user,now);
        return true;
    }
    void check(DesktopServerSession.Credential old,int tenant,int user,Runnable ended,java.time.Instant now){
        if(!matches(old)||now.isBefore(retryAt))return;
        if(!renewIfDue(old,tenant,user,now)){
            var result=client.validate(old.accessToken());
            synchronized(this){
                if(!matches(old))return;
                if(result==DesktopSessionEnrollmentClient.Validation.VALID && old.expiresAt().isAfter(now)){
                    session.resume();return;
                }
                session.pause();
                if(result==DesktopSessionEnrollmentClient.Validation.UNKNOWN){
                    retryAt=now.plusSeconds(30);
                    log.warn("Desktop validation interrupted retryAt={}",retryAt);
                    return;
                }
                if(result==DesktopSessionEnrollmentClient.Validation.DENIED)endReason="Access denied. Please sign in again.";
                else if(activeSecret==null)endReason="Your session has expired or is no longer valid. Please sign in again.";
            }
            if(endReason==null)recover(old,tenant,user,now);
        }
        synchronized(this){
            if(!matches(old)||endReason==null)return;
            stopAcceleration();session.clear();activeSecret=null;state=State.SECURITY_REJECTED;
        }
        ended.run();
    }
    private void recover(DesktopServerSession.Credential old,int tenant,int user,java.time.Instant now){
        String secret,next;
        boolean uncertain;
        try{
            synchronized(this){
                if(!matches(old)||activeSecret==null)return;
                session.pause();
                secret=activeSecret;
                uncertain=proposed!=null;
                next=uncertain?proposed:ServerAuthSessionServiceSecret.newSecret();
                protectedStore.write("v1\n"+secret+"\n"+next);
                proposed=next;
            }
            log.info("Desktop renewal attempt remainingSeconds={} retry={}",old.expiresAt().getEpochSecond()-now.getEpochSecond(),failures);
            DesktopSessionEnrollmentClient.EnrollmentResult result;
            try{result=client.restore(secret,next,installationId);}
            catch(DesktopSessionEnrollmentClient.EnrollmentException e){
                if(!uncertain||e.failure()!=DesktopSessionEnrollmentClient.Failure.SECURITY_REJECTED)throw e;
                synchronized(this){
                    if(!matches(old))return;
                    activeSecret=secret=next;
                    next=ServerAuthSessionServiceSecret.newSecret();
                    proposed=null;
                    protectedStore.write("v1\n"+secret+"\n"+next);
                    proposed=next;
                }
                result=client.restore(secret,next,installationId);
            }
            if(old.currentJti().equals(loggedOut) && old.sessionId().equals(result.credential().sessionId())){
                client.logout(result.credential().accessToken());
                return;
            }
            synchronized(this){
                if(!matches(old))return;
                var fresh=result.credential();
                if(!old.sessionId().equals(fresh.sessionId())||!Integer.valueOf(user).equals(result.userId())
                        ||!Integer.valueOf(tenant).equals(result.shaleClientId())||!next.equals(result.rememberCredential())
                        ||!fresh.expiresAt().isAfter(java.time.Instant.now())){
                    endReason="Saved sign-in could not be verified. Please sign in again.";return;
                }
                protectedStore.write(next);
                activeSecret=next;proposed=null;failures=0;retryAt=java.time.Instant.MIN;
                session.install(fresh);
                log.info("Desktop renewal outcome=success");
            }
        }catch(Exception e){
            synchronized(this){
                if(!matches(old))return;
                if(e instanceof DesktopSessionEnrollmentClient.EnrollmentException ex &&
                        (ex.failure()==DesktopSessionEnrollmentClient.Failure.SECURITY_REJECTED ||
                        ex.failure()==DesktopSessionEnrollmentClient.Failure.ENDPOINT_UNAVAILABLE)){
                    if(ex.failure()==DesktopSessionEnrollmentClient.Failure.SECURITY_REJECTED)deleteRemembered("SAVED_SIGN_IN_INVALID");
                    endReason="Saved sign-in has expired or could not be verified. Please sign in again.";return;
                }
                retryAt=now.plusSeconds(30L<<Math.min(3,failures++));
                log.warn("Desktop renewal outcome=interrupted retryAt={} category={}",retryAt,e.getClass().getSimpleName());
            }
        }
    }
	private volatile boolean rememberRequested;
	private volatile boolean localRememberUnavailable;
	private volatile DesktopSessionEnrollmentClient.Failure rememberEnrollmentFailure;
	private volatile SessionPolicyInvalidationCoordinator acceleration;
    public DesktopSessionEnrollmentLifecycle(DesktopSessionEnrollmentClient client,DesktopServerSession session){this(client,session,new ProtectedRememberCredentialStore(),null);}
    public DesktopSessionEnrollmentLifecycle(DesktopSessionEnrollmentClient client,DesktopServerSession session,ProtectedRememberCredentialStore store,java.util.UUID installationId){this.client=client;this.session=java.util.Objects.requireNonNull(session);this.protectedStore=java.util.Objects.requireNonNull(store);this.installationId=installationId;state=client==null?State.NOT_CONFIGURED:State.COMPATIBILITY;}
    public void stage(int tenant,int user,String email,String password){stage(tenant,user,email,password,false);}
    public synchronized void stage(int tenant,int user,String email,String password,boolean remember){stopAcceleration();activeSecret=null;proposed=null;endReason=null;failures=0;retryAt=java.time.Instant.MIN;long g=generation.incrementAndGet();session.clear();pendingRememberCredential=null;rememberEnrollmentFailure=null;rememberRequested=remember;log.info("Desktop sign-in remember requested={}.",remember);if(!remember)deleteRemembered("PASSWORD_LOGIN_NOT_REQUESTED");boolean protectedRemember=remember&&protectedStore.available()&&installationId!=null&&client!=null;localRememberUnavailable=remember&&!protectedRemember;if(localRememberUnavailable)log.warn("Stay logged in unavailable because protected storage, installation identity, or server configuration is unavailable.");pending=client==null?null:new Pending(g,tenant,user,email,password,protectedRemember);state=client==null?State.NOT_CONFIGURED:State.PENDING;}
    public void enroll(Long instanceId){Pending value=pending;if(value==null||client==null)return;try{var result=value.remember?client.enrollRemembered(value.email,value.password,instanceId,requiredInstallation()):new DesktopSessionEnrollmentClient.EnrollmentResult(client.enroll(value.email,value.password,instanceId),null,null,null,null,false,false);if(value.generation==generation.get()){session.install(result.credential());pendingRememberCredential=result.rememberCredential();state=State.ENROLLED;log.info("Desktop durable session enrollment succeeded; rememberRequested={} serverRememberCredentialPresent={}.",value.remember,result.rememberCredential()!=null&&!result.rememberCredential().isBlank());}}
        catch(DesktopSessionEnrollmentClient.EnrollmentException e){if(value.generation==generation.get()){if(value.remember)rememberEnrollmentFailure=e.failure();state=(e.failure()==DesktopSessionEnrollmentClient.Failure.ENDPOINT_UNAVAILABLE||e.failure()==DesktopSessionEnrollmentClient.Failure.TRANSIENT)?State.COMPATIBILITY:State.SECURITY_REJECTED;log.warn("Desktop durable session enrollment unavailable: {}",e.failure());}}
        finally{if(pending==value)pending=null;}}
    public UiRestore restore()throws DesktopSessionEnrollmentClient.EnrollmentException{if(client==null||installationId==null){log.info("Remembered sign-in restore skipped category=CONFIGURATION_UNAVAILABLE.");return null;}String saved;try{var value=protectedStore.read();if(value.isEmpty()){log.info("Remembered sign-in restore skipped category=NO_CREDENTIAL.");return null;}saved=value.get();log.info("Remembered sign-in restore attempt started.");}catch(Exception e){deleteRemembered("PROTECTED_READ_FAILURE");log.warn("Remembered sign-in restore result=FAILED category=PROTECTED_READ_FAILURE exceptionClass={}.",e.getClass().getSimpleName());throw new IllegalStateException("Saved sign-in could not be read. Please sign in again.");}
        String presented=saved,replacement=ServerAuthSessionServiceSecret.newSecret();boolean interrupted=saved.startsWith("v1\n");
        if(interrupted){String[] parts=saved.split("\\n",3);if(parts.length!=3){protectedStore.clear();throw new IllegalStateException("Saved sign-in could not be read. Please sign in again.");}presented=parts[2];}
        try{protectedStore.write("v1\n"+presented+"\n"+replacement);}catch(Exception e){log.warn("Remembered sign-in protected save outcome=FAILED category={}.",e.getClass().getSimpleName());throw new IllegalStateException("Stay logged in protected storage is unavailable.");}
        DesktopSessionEnrollmentClient.EnrollmentResult result;
        try{result=client.restore(presented,replacement,installationId);}catch(DesktopSessionEnrollmentClient.EnrollmentException first){
            if(!interrupted||first.failure()!=DesktopSessionEnrollmentClient.Failure.SECURITY_REJECTED){if(first.failure()==DesktopSessionEnrollmentClient.Failure.SECURITY_REJECTED)deleteRemembered("RESTORE_"+first.failure());log.warn("Remembered sign-in restore result=FAILED category={}.",first.failure());throw first;}
            String[] parts=saved.split("\\n",3);replacement=parts[2];result=client.restore(parts[1],replacement,installationId);
        }
        endReason=null;proposed=null;retryAt=java.time.Instant.MIN;failures=0;session.install(result.credential());pendingRememberCredential=result.rememberCredential();state=State.ENROLLED;log.info("Remembered sign-in restore result=SUCCESS.");return new UiRestore(result.userId(),result.shaleClientId(),result.email(),result.admin(),result.attorney());}
    public boolean hasRememberedCredential(){try{return protectedStore.read().isPresent();}catch(Exception e){deleteRemembered("STARTUP_READ_FAILURE");log.warn("Remembered sign-in startup read outcome=FAILED category={}.",e.getClass().getSimpleName());return false;}}
    public synchronized void commitRemembered()throws Exception{String value=pendingRememberCredential;if(value!=null&&!value.isBlank()){try{protectedStore.write(value);activeSecret=value;pendingRememberCredential=null;rememberEnrollmentFailure=null;rememberRequested=false;localRememberUnavailable=false;log.info("Remembered sign-in protected save outcome=SUCCESS.");}catch(Exception failure){log.warn("Remembered sign-in protected save outcome=FAILED category={}.",failure.getClass().getSimpleName());throw failure;}}else if(rememberRequested){if(localRememberUnavailable)throw new IllegalStateException("Stay logged in requires Windows protected storage, a stable installation identity, and a configured server.");if(rememberEnrollmentFailure!=null){var failure=rememberEnrollmentFailure;log.warn("Remembered sign-in protected save skipped because enrollment failed category={}.",failure);throw new DesktopSessionEnrollmentClient.EnrollmentException(failure);}log.warn("Remembered sign-in protected save skipped: successful server response omitted the credential.");throw new IllegalStateException("Stay logged in is not supported by the running server. Deploy the matching Shale server, then sign in again.");}}
    public synchronized void clearRemembered(){activeSecret=null;proposed=null;pendingRememberCredential=null;rememberEnrollmentFailure=null;rememberRequested=false;localRememberUnavailable=false;deleteRemembered("EXPLICIT_LOGOUT");}
    public void logout(){
        DesktopServerSession.Credential old;
        synchronized(this){
            old=session.current().orElse(null);
            loggedOut=old==null?null:old.currentJti();
            generation.incrementAndGet();
            pending=null;
            stopAcceleration();
            session.clear();
            state=State.COMPATIBILITY;
            clearRemembered();
        }
        if(old!=null && client!=null)client.logout(old.accessToken());
    }
    private volatile java.util.UUID loggedOut;
	public synchronized void startAcceleration(com.shale.desktop.live.LiveEventDispatcher dispatcher,int tenant,int user,long loginGeneration,java.util.function.LongSupplier currentGeneration,Runnable policyRefresh,Runnable confirmedRevocation){stopAcceleration();if(client!=null&&state==State.ENROLLED){var sid=session.current().orElseThrow().sessionId();acceleration=new SessionPolicyInvalidationCoordinator(dispatcher,client,session,tenant,loginGeneration,currentGeneration,java.util.concurrent.ForkJoinPool.commonPool(),policyRefresh,()->{confirmedRevocation(sid);confirmedRevocation.run();});acceleration.check=c->{if(loginGeneration==currentGeneration.getAsLong())check(c,tenant,user,confirmedRevocation,java.time.Instant.now());};}}
	public synchronized void stopAcceleration(){if(acceleration!=null){acceleration.close();acceleration=null;}}
    public synchronized void confirmedRevocation(java.util.UUID sessionId){if(session.current().filter(c->c.sessionId().equals(sessionId)).isEmpty())return;activeSecret=null;generation.incrementAndGet();pending=null;pendingRememberCredential=null;rememberEnrollmentFailure=null;rememberRequested=false;localRememberUnavailable=false;deleteRemembered("AUTHORITATIVE_REVOCATION");stopAcceleration();session.clearIf(sessionId);state=State.SECURITY_REJECTED;}
    public synchronized void shutdown(){activeSecret=null;state=State.COMPATIBILITY;generation.incrementAndGet();pending=null;pendingRememberCredential=null;rememberEnrollmentFailure=null;rememberRequested=false;localRememberUnavailable=false;stopAcceleration();session.clear();log.info("Desktop session ordinary shutdown; remembered credential preserved and server logout skipped.");}
    public State state(){return state;} public DesktopServerSession session(){return session;}
    private java.util.UUID requiredInstallation(){if(installationId==null)throw new IllegalStateException("Protected installation identity is unavailable.");return installationId;}
    private void deleteRemembered(String reason){log.info("Remembered sign-in credential deletion requested reason={}.",reason);protectedStore.clear();}
    public record UiRestore(int userId,int shaleClientId,String email,boolean admin,boolean attorney){}
    private record Pending(long generation,int tenant,int user,String email,String password,boolean remember){}
	private static final class ServerAuthSessionServiceSecret{static String newSecret(){byte[] b=new byte[32];new java.security.SecureRandom().nextBytes(b);return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b);}}
}
