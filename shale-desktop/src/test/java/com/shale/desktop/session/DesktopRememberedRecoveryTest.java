package com.shale.desktop.session;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Real loopback HTTP client/lifecycle, synthetic server and protected store.
 * Prevents Retry losing a saved sign-in or falling back to password/legacy SQL.
 * Does not certify Windows DPAPI, deployed API SQL, or installed-artifact acceptance. */
class DesktopRememberedRecoveryTest {
    @Test void retryRecoversAnOutageBeforeRotation() throws Exception { retry(false); }
    @Test void retryRecoversAResponseLostAfterRotation() throws Exception { retry(true); }

    private void retry(boolean rotateBeforeFailure) throws Exception {
        try (var fixture = new Fixture()) {
            fixture.rotateBeforeFailure = rotateBeforeFailure;
            var failure = assertThrows(DesktopSessionEnrollmentClient.EnrollmentException.class,
                    fixture.lifecycle::restore);
            assertEquals(DesktopSessionEnrollmentClient.Failure.TRANSIENT, failure.failure());
            assertTrue(fixture.store.value.startsWith("v1\n"), "outage must retain the recovery journal");
            assertTrue(fixture.lifecycle.session().current().isEmpty(), "failed restore must not install authority");
            var restored = fixture.lifecycle.restore();
            assertEquals(11, restored.shaleClientId());
            assertEquals(1, restored.userId());
            fixture.lifecycle.commitRemembered();
            assertEquals(fixture.accepted, fixture.store.value, "Retry must persist the server's current credential");
            assertEquals(rotateBeforeFailure ? 3 : 2, fixture.requests.get(),
                    "one Retry may use only the journal's bounded fallback after a security rejection");
            fixture.lifecycle.shutdown();
            assertTrue(fixture.lifecycle.session().current().isEmpty());
            assertEquals(fixture.accepted, fixture.store.value, "ordinary close must retain the rotated credential");
        }
    }

    @Test void authoritativeRestoreRejectionClearsSavedCredential() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.reject = true;
            var failure = assertThrows(DesktopSessionEnrollmentClient.EnrollmentException.class,
                    fixture.lifecycle::restore);
            assertEquals(DesktopSessionEnrollmentClient.Failure.SECURITY_REJECTED, failure.failure());
            assertNull(fixture.store.value, "revoked/disabled/replayed HTTP rejection must require password login");
            assertTrue(fixture.lifecycle.session().current().isEmpty());
            assertEquals(1, fixture.requests.get(), "a plain rejected credential must not be replayed");
        }
    }

    @Test void unavailableProtectedReadFailsBeforeAnyHttpRequest() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.store.readFailure = true;
            assertThrows(IllegalStateException.class, fixture.lifecycle::restore);
            if (com.shale.core.platform.AppPaths.isMac()) {
                assertEquals(fixture.accepted, fixture.store.value, "a locked Keychain must preserve the saved login");
            } else {
                assertNull(fixture.store.value, "unreadable protected state must be removed");
            }
            assertEquals(0, fixture.requests.get());
            assertTrue(fixture.lifecycle.session().current().isEmpty());
        }
    }

    @Test void unavailableProtectedWriteFailsBeforeAnyHttpRequest() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.store.writeFailure = true;
            assertThrows(IllegalStateException.class, fixture.lifecycle::restore);
            assertEquals(0, fixture.requests.get(), "never rotate before a recovery journal can be protected");
            assertTrue(fixture.lifecycle.session().current().isEmpty());
        }
    }

    @Test void uncheckedPasswordLoginRemovesSavedStartupAuthority() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.lifecycle.stage(11, 1, "synthetic@test", "synthetic-password", false);
            fixture.lifecycle.shutdown();
            assertFalse(fixture.lifecycle.hasRememberedCredential());
            assertNull(fixture.lifecycle.restore(), "unchecked startup must not silently restore a previous user");
            assertEquals(0, fixture.requests.get());
        }
    }

    @Test void overnightRenewalKeepsIdentityAndRotatesProtectedSecret() throws Exception {
        try(var f=new Fixture()){
            f.requests.incrementAndGet();
            f.lifecycle.restore();
            f.lifecycle.commitRemembered();
            var old=f.lifecycle.session().current().orElseThrow();
            var now=old.expiresAt().minusSeconds(90);
            assertTrue(f.lifecycle.renewIfDue(old,11,1,now));
            var fresh=f.lifecycle.session().current().orElseThrow();
            assertNotEquals(old.currentJti(), fresh.currentJti());
            assertEquals(f.accepted,f.store.value);
            assertFalse(f.lifecycle.renewIfDue(old,11,1,now));
            assertEquals(3,f.requests.get());
        }
    }

    @Test void sleepAndOutagePreserveJournalAndBlockBearerUntilRecovered() throws Exception {
        for(int status:new int[]{200,401,403,404,408,429,500,501,502,503,504}){
            try(var f=new Fixture()){
                f.requests.incrementAndGet();
                f.lifecycle.restore();
                f.lifecycle.commitRemembered();
                var old=f.lifecycle.session().current().orElseThrow();
                var wake=old.expiresAt().plusSeconds(8*3600);
                f.forced=status;
                f.lifecycle.check(old,11,1,()->fail("temporary failure ended session"),wake);
                assertTrue(f.store.value.startsWith("v1\n"));
                assertTrue(f.lifecycle.session().bearerToken().isEmpty());
                f.lifecycle.check(old,11,1,()->fail(),wake.plusSeconds(1));
                assertEquals(3,f.requests.get(),"backoff must suppress reconnect bursts");
                f.forced=0;
                f.lifecycle.check(old,11,1,()->fail(),wake.plusSeconds(60));
                assertTrue(f.lifecycle.session().bearerToken().isPresent());
                assertEquals(f.accepted,f.store.value);
            }
        }
    }

    @Test void wrongUserOrTenantCannotResumeAndOnlyOneWarningIsIssued() throws Exception {
        for(int[] ids:new int[][]{{11,2},{12,1}}){
            try(var f=new Fixture()){
                f.requests.incrementAndGet();
                f.lifecycle.restore();
                f.lifecycle.commitRemembered();
                var old=f.lifecycle.session().current().orElseThrow();
                var ended=new AtomicInteger();
                for(int i=0;i<2;i++)f.lifecycle.check(old,ids[0],ids[1],ended::incrementAndGet,old.expiresAt());
                assertEquals(1,ended.get());
                assertTrue(f.lifecycle.session().current().isEmpty());
            }
        }
    }

    @Test void gatewaySuccessWithoutSessionHistoryCannotResumeAccess() throws Exception {
        try (var f = new Fixture()) {
            var client = new DesktopSessionEnrollmentClient("http://127.0.0.1:" + f.server.getAddress().getPort());
            var bodies = new java.util.concurrent.ConcurrentLinkedQueue<>(java.util.List.of(
                    "", "<html>maintenance</html>", "[]", "[{}]", "[null]", "[{\"sessionId\":\"bad\",\"userId\":1}]",
                    "[{\"sessionId\":\"00000000-0000-0000-0000-000000000001\",\"userId\":1}]"));
            f.server.createContext("/api/sessions", x -> {
                byte[] body = bodies.remove().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                x.sendResponseHeaders(200, body.length);
                try (var out = x.getResponseBody()) { out.write(body); }
            });
            for (int i = 0; i < 6; i++) {
                assertEquals(DesktopSessionEnrollmentClient.Validation.UNKNOWN, client.validate("synthetic"));
            }
            assertEquals(DesktopSessionEnrollmentClient.Validation.VALID, client.validate("synthetic"));
        }
    }

    @Test void genericHttpFailuresNeverProveRevocation() throws Exception {
        try(var f=new Fixture()){
            var client=new DesktopSessionEnrollmentClient("http://127.0.0.1:"+f.server.getAddress().getPort());
            f.server.createContext("/api/sessions",x->{x.sendResponseHeaders(f.forced,-1);x.close();});
            for(int status:new int[]{204,401,403,500,502,503,504}){
                f.forced=status;
                var expected=status==401?DesktopSessionEnrollmentClient.Validation.UNAUTHENTICATED:
                        status==403?DesktopSessionEnrollmentClient.Validation.DENIED:DesktopSessionEnrollmentClient.Validation.UNKNOWN;
                assertEquals(expected,client.validate("synthetic"));
                assertThrows(DesktopSessionEnrollmentClient.EnrollmentException.class,f.lifecycle::restore);
                assertNotNull(f.store.value);
            }
        }
    }

    @Test void repeatedOutagesKeepBothCandidatesUntilTheServerDecides() throws Exception {
        for(boolean rotated:new boolean[]{true,false}){
            try(var f=new Fixture()){
                f.rotateBeforeFailure=rotated;
                assertThrows(DesktopSessionEnrollmentClient.EnrollmentException.class,f.lifecycle::restore);
                var journal=f.store.value;
                f.forced=503;
                assertThrows(DesktopSessionEnrollmentClient.EnrollmentException.class,f.lifecycle::restore);
                assertEquals(journal,f.store.value);
                f.forced=0;
                f.lifecycle.restore();
                f.lifecycle.commitRemembered();
                assertEquals(f.accepted,f.store.value);
            }
        }
    }

    @Test void explicitLogoutDuringRotationDiscardsLateAuthority() throws Exception {
        try(var f=new Fixture()){
            f.requests.incrementAndGet();
            f.lifecycle.restore();
            f.lifecycle.commitRemembered();
            var old=f.lifecycle.session().current().orElseThrow();
            var entered=new java.util.concurrent.CountDownLatch(1);
            var resume=new java.util.concurrent.CountDownLatch(1);
            f.beforeResponse=()->{
                entered.countDown();
                try{resume.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}
            };
            var renewal=java.util.concurrent.CompletableFuture.runAsync(
                    ()->f.lifecycle.check(old,11,1,()->fail(),old.expiresAt().minusSeconds(90)));
            assertTrue(entered.await(5,java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(f.lifecycle.session().bearerToken().isPresent(),"proactive renewal must keep valid access available");
            try{f.lifecycle.logout();}finally{resume.countDown();}
            renewal.get(5,java.util.concurrent.TimeUnit.SECONDS);
            assertNull(f.store.value);
            assertTrue(f.lifecycle.session().current().isEmpty());
        }
    }

    @Test void confirmedRevocationBypassesRecoveryBackoff() throws Exception {
        try(var f=new Fixture()){
            f.requests.incrementAndGet();
            f.lifecycle.restore();
            f.lifecycle.commitRemembered();
            var old=f.lifecycle.session().current().orElseThrow();
            var now=old.expiresAt().minusSeconds(90);
            f.forced=503;
            f.lifecycle.check(old,11,1,()->fail(),now);
            f.server.createContext("/api/sessions",x->{
                x.getResponseHeaders().add("X-Shale-Session-State","security-revoked");
                x.sendResponseHeaders(401,-1);x.close();
            });
            var ended=new AtomicInteger();
            f.lifecycle.check(old,11,1,ended::incrementAndGet,now,true);
            assertEquals(1,ended.get());
            assertNull(f.store.value);
            assertTrue(f.lifecycle.session().current().isEmpty());
        }
    }

    @Test void queuedApiRequestUsesReplacementAndNeverReplaysMutation() throws Exception {
        var session=new DesktopServerSession();
        var sid=UUID.randomUUID();
        session.install(new DesktopServerSession.Credential("old",sid,UUID.randomUUID(),Instant.now().plusSeconds(60)));
        var calls=new AtomicInteger();
        var result=new java.util.concurrent.CompletableFuture<String>();
        session.rotate(()->{
            var started=new java.util.concurrent.CountDownLatch(1);
            Thread.ofVirtual().start(()->{
                started.countDown();
                result.complete(session.request(()->{
                    calls.incrementAndGet();
                    return session.bearerToken().orElseThrow();
                }));
            });
            try{assertTrue(started.await(5,java.util.concurrent.TimeUnit.SECONDS));}
            catch(InterruptedException e){throw new AssertionError(e);}
            assertEquals(0,calls.get());
            session.install(new DesktopServerSession.Credential("new",sid,UUID.randomUUID(),Instant.now().plusSeconds(60)));
        });
        assertEquals("new",result.get(5,java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(1,calls.get());
    }

    private static final class Store extends DesktopSessionEnrollmentLifecycleTest.Store {
        boolean readFailure, writeFailure;
        @Override public java.util.Optional<String> read() {
            if (readFailure) throw new IllegalStateException("synthetic protected-read failure");
            return super.read();
        }
        @Override public void write(String value) {
            if (writeFailure) throw new IllegalStateException("synthetic protected-write failure");
            super.write(value);
        }
    }

    private static final class Fixture implements AutoCloseable {
        final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        final Store store = new Store();
        final AtomicInteger requests = new AtomicInteger();
        final DesktopSessionEnrollmentLifecycle lifecycle;
        final UUID sid=UUID.randomUUID();
        volatile String accepted = "synthetic-initial-credential";
        volatile Runnable beforeResponse=()->{};
        volatile int forced;
        volatile boolean rotateBeforeFailure, reject;
        Fixture() throws Exception {
            store.value = accepted;
            server.createContext("/api/auth/desktop-session/restore", exchange -> {
                int attempt = requests.incrementAndGet();
                var request = new Gson().fromJson(new String(exchange.getRequestBody().readAllBytes(),
                        StandardCharsets.UTF_8), JsonObject.class);
                boolean valid = accepted.equals(request.get("credential").getAsString());
                int status = forced!=0 ? forced : reject || !valid ? 401 : attempt == 1 ? 503 : 200;
                if (valid && !reject && (status == 200 || rotateBeforeFailure))
                    accepted = request.get("replacementCredential").getAsString();
                byte[] body = ("{\"accessToken\":\"synthetic-bearer\",\"sessionId\":\"" + sid
                        + "\",\"currentJti\":\"" + UUID.randomUUID() + "\",\"expiresAt\":\""
                        + Instant.now().plusSeconds(3600) + "\",\"rememberCredential\":\"" + accepted
                        + "\",\"userId\":1,\"shaleClientId\":11,\"email\":\"synthetic@test\"}")
                        .getBytes(StandardCharsets.UTF_8);
                if(status==401 && forced==0) body="{\"error\":\"remembered_sign_in_invalid\"}".getBytes(StandardCharsets.UTF_8);
                if(forced==200)body="{}".getBytes(StandardCharsets.UTF_8);
                beforeResponse.run();
                exchange.sendResponseHeaders(status, body.length);
                try (var out = exchange.getResponseBody()) { out.write(body); }
                exchange.close();
            });
            server.setExecutor(java.util.concurrent.ForkJoinPool.commonPool());
            server.start();
            lifecycle = new DesktopSessionEnrollmentLifecycle(new DesktopSessionEnrollmentClient(
                    "http://127.0.0.1:" + server.getAddress().getPort()), new DesktopServerSession(), store, UUID.randomUUID());
        }
        @Override public void close() { server.stop(0); }
    }
}
