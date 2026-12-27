package com.shale.desktop.session;

import com.shale.contracts.*;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class ApiSessionTest {
    private HttpServer api;
    private ApiSession client;
    private final AtomicBoolean invalid = new AtomicBoolean();
    private volatile int tenant = 3;
    private volatile int status = 200;
    private volatile int logout;

    @BeforeEach void start() throws Exception {
        api = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        api.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (exchange.getRequestURI().getQuery() != null) invalid.set(true);
            if (!path.endsWith("desktop-session")
                    && !"Bearer synthetic".equals(exchange.getRequestHeaders().getFirst("Authorization")))
                invalid.set(true);
            Object body = switch (path) {
                case "/api/auth/desktop-session" -> Map.of("accessToken", "synthetic", "sessionId", UUID.randomUUID(),
                        "currentJti", UUID.randomUUID(), "expiresAt", Instant.now().plusSeconds(600).toString());
                case "/api/auth/me" -> Map.of("authenticated", true, "userId", 4, "shaleClientId", tenant,
                        "email", "pilot@example.test", "isAdmin", false, "isAttorney", true);
                case "/api/sessions" -> java.util.List.of();
                case "/api/notifications/high-water" -> Map.of("cursor", "position");
                case "/api/notifications/unread-count" -> Map.of("count", 7);
                case "/api/auth/logout" -> { logout++; yield Map.of(); }
                default -> { invalid.set(true); yield Map.of(); }
            };
            byte[] bytes = new Gson().toJson(body).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Shale-Notification-Poll-Seconds", "1");
            exchange.sendResponseHeaders(status, bytes.length);
            try (var stream = exchange.getResponseBody()) { stream.write(bytes); }
        });
        api.start();
        client = new ApiSession(URI.create("http://127.0.0.1:" + api.getAddress().getPort()), UUID.randomUUID(),
                new ProtectedRememberCredentialStore() {
                    @Override public void clear() {}
                });
    }

    @AfterEach void stop() {
        client.close();
        api.stop(0);
        assertFalse(invalid.get());
    }

    @Test void scopesReadsAndRecoversWithoutLocalData() throws Exception {
        assertTrue(client.login("pilot@example.test", "synthetic").attorney());
        var snapshot = client.poll();
        assertEquals(7, snapshot.unread());
        assertEquals(5, snapshot.pollSeconds());
        status = 503;
        assertThrows(IOException.class, client::poll);
        status = 200;
        assertEquals(7, client.poll().unread());
        tenant++;
        assertThrows(ApiSession.Ended.class, client::poll);
        client.logout();
        assertEquals(1, logout);
        assertThrows(ApiSession.Ended.class, client::poll);
    }

    @Test void interruptedConfigurationSaveRetainsRequestAndRejectsChangedPayload() throws Exception {
        client.login("pilot@example.test","synthetic");
        var attempts=new java.util.concurrent.CopyOnWriteArrayList<String>();
        var command=new com.shale.contracts.ConfigurationWorkspace.Notifications(
                Map.of("TASK_ASSIGNED_TO_ME",true),"baseline");
        var expected=new com.shale.contracts.ConfigurationWorkspace.Notifications(command.values(),"updated");
        api.createContext("/api/workspace/directory/config/notifications",exchange->{
            try(exchange){
                Object value=expected;
                if("POST".equals(exchange.getRequestMethod())){
                    attempts.add(exchange.getRequestURI().getPath()+" "+new String(
                            exchange.getRequestBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
                    if(attempts.size()==1)return;
                    value=Map.of("id",7,"replayed",true);
                }
                byte[] response=new Gson().toJson(value).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200,response.length);
                exchange.getResponseBody().write(response);
            }
        });
        var configuration=new DirectoryClient(client,()->true,()->fail("unexpected logout"),0,b->{}).configuration();
        assertThrows(IllegalStateException.class,()->configuration.save(command));
        var changed=new com.shale.contracts.ConfigurationWorkspace.Notifications(
                Map.of("TASK_ASSIGNED_TO_ME",false),"baseline");
        assertThrows(IllegalStateException.class,()->configuration.save(changed));
        assertEquals(expected,configuration.save(command));
        assertEquals(2,attempts.size());
        assertEquals(attempts.get(0),attempts.get(1));
    }

    @Test void lostTaskResponseResendsOnlyTheIdenticalCommand() throws Exception {
        client.login("pilot@example.test", "synthetic");
        var requests = new java.util.concurrent.CopyOnWriteArrayList<String>();
        api.createContext("/api/workspace/task-editor/case/11", exchange -> {
            requests.add(new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            if (requests.size() > 1) {
                var response = new Gson().toJson(Map.of("taskId", 91)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
            exchange.close();
        });
        UUID key = UUID.randomUUID();
        var command = new com.shale.contracts.TaskEditor.Command(key,
                com.shale.contracts.TaskEditor.Operation.CREATE, null, "Synthetic", null, null,
                null, null, false, List.of(4), null, null, null);
        assertEquals(91, client.task(11, true, command).taskId());
        assertEquals(2, requests.size());
        assertEquals(requests.getFirst(), requests.getLast());
        assertTrue(requests.getFirst().contains(key.toString()));
    }

    @Test void releaseStateIsBoundToTheSessionAndUsesOptimisticVersion() throws Exception {
        client.login("pilot@example.test","synthetic");
        var requests = new java.util.concurrent.atomic.AtomicInteger();
        api.createContext("/api/workspace/release-state", exchange -> {
            if (!"Bearer synthetic".equals(exchange.getRequestHeaders().getFirst("Authorization"))
                    || exchange.getRequestURI().getQuery() != null) invalid.set(true);
            if ("POST".equals(exchange.getRequestMethod())) {
                var payload = com.google.gson.JsonParser.parseString(
                        new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                        .getAsJsonObject();
                if (!payload.keySet().equals(Set.of("releaseId","expectedRowVersion"))
                        || payload.get("releaseId").getAsLong() != 42
                        || !"AAAAAAAAAAA=".equals(payload.get("expectedRowVersion").getAsString()))
                    invalid.set(true);
            }
            requests.incrementAndGet();
            var bytes = new Gson().toJson(Map.of("current",Map.of("releaseId",42,"rowVersion","AAAAAAAAAAA=")))
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,bytes.length);
            try (var stream = exchange.getResponseBody()) { stream.write(bytes); }
        });
        var releases = new ReleaseAnnouncements(client);
        var type = com.shale.core.model.ClientType.DESKTOP;
        var channel = com.shale.core.model.ReleaseChannel.PRODUCTION;
        var prior = releases.findCurrent(99, 88, type, channel).orElseThrow();
        assertEquals(42, releases.acknowledge(99, 88, type, channel, 42, prior.rowVersion()).releaseId());
        client.logout();
        assertThrows(IllegalStateException.class, () -> releases.findCurrent(99, 88, type, channel));
        assertEquals(2, requests.get());
    }

    @Test void settingsUseOwnerBearerAndRejectDisposedActions() throws Exception {
        client.login("pilot@example.test", "synthetic");
        var current = new AtomicBoolean(true);
        var ended = new AtomicBoolean();
        var bridge = client.settingsBridge(current::get, () -> ended.set(true));
        var personal = bridge.userSessionManagement().orElseThrow();
        assertTrue(personal.list().isEmpty());
        assertFalse(invalid.get());
        current.set(false);
        assertThrows(IllegalStateException.class, personal::revokeOthers);
        assertThrows(IllegalStateException.class, () ->
                bridge.adminSessionManagement().orElseThrow().revoke(UUID.randomUUID()));
        assertFalse(ended.get());
    }

    @Test void forbiddenReadLeavesBearerUsable() throws Exception {
        client.login("pilot@example.test", "synthetic");
        status = 403;
        assertThrows(ApiSession.Denied.class, client::poll);
        assertEquals(0, logout);
        status = 200;
        assertEquals(7, client.poll().unread());
    }

    @Test void rejectionAndOutageNeverFallBack() {
        status = 401;
        assertNull(assertDoesNotThrow(() -> client.login("pilot@example.test", "synthetic")));
        status = 503;
        assertThrows(IOException.class, () -> client.login("pilot@example.test", "synthetic"));
        assertThrows(ApiSession.Ended.class, client::poll);
    }
}
