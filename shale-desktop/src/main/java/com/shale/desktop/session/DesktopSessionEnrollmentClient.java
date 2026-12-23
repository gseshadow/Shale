package com.shale.desktop.session;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import javax.net.ssl.SSLException;
import com.google.gson.Gson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Narrow HTTP client for enrollment/logout; response bodies and bearer values are never logged. */
public class DesktopSessionEnrollmentClient {
	private static final Logger log=LoggerFactory.getLogger(DesktopSessionEnrollmentClient.class);
	public enum Validation { VALID, REVOKED, UNKNOWN, UNAUTHENTICATED, DENIED }
    public enum Failure { ENDPOINT_UNAVAILABLE, TRANSIENT, SECURITY_REJECTED, MALFORMED_RESPONSE }
    public static final class EnrollmentException extends Exception {private final Failure failure;public EnrollmentException(Failure f){super(f.name());failure=f;}public EnrollmentException(Failure f,Throwable cause){super(f.name(),cause);failure=f;}public Failure failure(){return failure;}}
    private final URI endpoint;private final HttpClient http;private final Gson gson=new Gson();
    public DesktopSessionEnrollmentClient(String apiBaseUrl){this(URI.create(trim(apiBaseUrl)+"/api/auth/desktop-session"),HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build());}
    DesktopSessionEnrollmentClient(URI endpoint,HttpClient http){this.endpoint=endpoint;this.http=http;}
    public DesktopServerSession.Credential enroll(String email,String password,Long instanceId)throws EnrollmentException{
        return exchange(gson.toJson(new Request(email,password,instanceId,false,null)),endpoint).credential();
    }
    public EnrollmentResult enrollRemembered(String email,String password,Long instanceId,java.util.UUID installationId)throws EnrollmentException{
        return exchange(gson.toJson(new Request(email,password,instanceId,true,installationId)),endpoint);
    }
    public EnrollmentResult restore(String credential,String replacement,java.util.UUID installationId)throws EnrollmentException{
        return exchange(gson.toJson(new RestoreRequest(credential,replacement,installationId)),endpoint.resolve("/api/auth/desktop-session/restore"));
    }
    private EnrollmentResult exchange(String body,URI target)throws EnrollmentException{
        HttpRequest request=HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(8)).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body,StandardCharsets.UTF_8)).build();
        long started=System.nanoTime();
        try{
            HttpResponse<String> response=http.send(request,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));int status=response.statusCode();
            log.info("Desktop durable session enrollment response status={} elapsedMs={}.",status,elapsedMillis(started));
            if((status==401||status==403) && request.uri().getPath().endsWith("/restore")){
                try {
                    var error=gson.fromJson(response.body(),com.google.gson.JsonObject.class);
                    if(status==401 && error!=null && error.has("error") && "remembered_sign_in_invalid".equals(error.get("error").getAsString()))
                        throw new EnrollmentException(Failure.SECURITY_REJECTED);
                } catch(RuntimeException ignored) {}
                throw new EnrollmentException(Failure.ENDPOINT_UNAVAILABLE);
            }
            if(status==408||status==429)throw new EnrollmentException(Failure.TRANSIENT);
            if(status==404||status==501)throw new EnrollmentException(Failure.ENDPOINT_UNAVAILABLE);
            if(status==401||status==403)throw new EnrollmentException(Failure.SECURITY_REJECTED);
            if(status<200||status>=300)throw new EnrollmentException(status>=500?Failure.TRANSIENT:
                    target.getPath().endsWith("/restore")?Failure.ENDPOINT_UNAVAILABLE:Failure.SECURITY_REJECTED);
            try{Response value=gson.fromJson(response.body(),Response.class);
                if(target.getPath().endsWith("/restore") && (value.userId==null || value.shaleClientId==null ||
                        value.rememberCredential==null || value.rememberCredential.isBlank()))
                    throw new EnrollmentException(Failure.MALFORMED_RESPONSE);
                var c=new DesktopServerSession.Credential(value.accessToken,java.util.UUID.fromString(value.sessionId),java.util.UUID.fromString(value.currentJti),effectiveExpiry(value));return new EnrollmentResult(c,value.rememberCredential,value.userId,value.shaleClientId,value.email,Boolean.TRUE.equals(value.admin),Boolean.TRUE.equals(value.attorney));}
            catch(RuntimeException bad){throw new EnrollmentException(Failure.MALFORMED_RESPONSE,bad);}
        }catch(EnrollmentException e){throw e;}catch(IOException | SecurityException e){logTransportFailure(e,started);throw new EnrollmentException(Failure.TRANSIENT,e);}catch(InterruptedException e){Thread.currentThread().interrupt();logTransportFailure(e,started);throw new EnrollmentException(Failure.TRANSIENT,e);}
    }
    public void logout(String token){
        if(token==null||token.isBlank())return;
        long started=System.nanoTime();
        try{
            var response=http.send(HttpRequest.newBuilder(endpoint.resolve("/api/auth/logout")).timeout(Duration.ofSeconds(4)).header("Authorization","Bearer "+token).POST(HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.discarding());
            log.info("Desktop durable session logout response status={} elapsedMs={}.",response.statusCode(),elapsedMillis(started));
        }catch(IOException | SecurityException e){logLogoutTransportFailure(e,started);}
        catch(InterruptedException e){Thread.currentThread().interrupt();logLogoutTransportFailure(e,started);}
    }
	public Validation validate(String token) {
        if (token == null || token.isBlank()) return Validation.UNAUTHENTICATED;
        try {
            var request = HttpRequest.newBuilder(endpoint.resolve("/api/sessions"))
                    .timeout(Duration.ofSeconds(6)).header("Authorization", "Bearer " + token).GET().build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) log.warn("session validation status={}", response.statusCode());
            if (response.statusCode() == 401) return response.headers().firstValue("X-Shale-Session-State")
                    .filter("security-revoked"::equals).isPresent() ? Validation.REVOKED : Validation.UNAUTHENTICATED;
            if (response.statusCode() == 403) return Validation.DENIED;
            if (response.statusCode() != 200) return Validation.UNKNOWN;

            // A gateway can return a successful status with an empty or unrelated body.
            // Personal history is capped at 100 rows, so the current row can be outside the page.
            var rows = gson.fromJson(response.body(), SessionRow[].class);
            if (rows == null || rows.length == 0) return Validation.UNKNOWN;
            for (var row : rows) {
                if (row == null || row.sessionId() == null || row.userId() <= 0) return Validation.UNKNOWN;
            }
            return Validation.VALID;
        } catch (IOException | SecurityException | com.google.gson.JsonParseException e) {
            return Validation.UNKNOWN;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Validation.UNKNOWN;
        }
    }

    private record SessionRow(java.util.UUID sessionId, int userId) {}
    private static String trim(String value){if(value==null||value.isBlank())throw new IllegalArgumentException("apiBaseUrl");return value.trim().replaceAll("/+$","");}
    static String transportFailureKind(Throwable failure){if(hasCause(failure,HttpTimeoutException.class))return "REQUEST_TIMEOUT";if(hasCause(failure,SSLException.class))return "TLS_FAILURE";if(hasCause(failure,ConnectException.class))return "CONNECTION_FAILURE";return "TRANSPORT_FAILURE";}
    private static void logTransportFailure(Throwable failure,long started){log.warn("Desktop durable session enrollment transport failure kind={} exceptionClass={} elapsedMs={}.",transportFailureKind(failure),failure.getClass().getSimpleName(),elapsedMillis(started));}
    private static void logLogoutTransportFailure(Throwable failure,long started){log.warn("Desktop durable session logout transport failure kind={} exceptionClass={} elapsedMs={}.",transportFailureKind(failure),failure.getClass().getSimpleName(),elapsedMillis(started));}
    private static boolean hasCause(Throwable failure,Class<? extends Throwable> type){for(Throwable current=failure;current!=null;current=current.getCause())if(type.isInstance(current))return true;return false;}
    private static long elapsedMillis(long started){return Math.max(0L,java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started));}
    public record EnrollmentResult(DesktopServerSession.Credential credential,String rememberCredential,Integer userId,Integer shaleClientId,String email,boolean admin,boolean attorney){}
    private record Request(String email,String password,Long applicationInstanceId,Boolean remember,java.util.UUID installationId){}
    private record RestoreRequest(String credential,String replacementCredential,java.util.UUID installationId){}
    private static java.time.Instant effectiveExpiry(Response value){
        var expiry=java.time.Instant.parse(value.expiresAt);
        if(value.rememberExpiresAt==null)return expiry;
        var deadline=java.time.Instant.parse(value.rememberExpiresAt);
        return deadline.isBefore(expiry)?deadline:expiry;
    }
    private record Response(String accessToken,String sessionId,String currentJti,String expiresAt,String rememberExpiresAt,String rememberCredential,Integer userId,Integer shaleClientId,String email,Boolean admin,Boolean attorney){}
}
