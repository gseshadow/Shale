package com.shale.desktop.session;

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
        var command = new com.shale.data.dao.TaskEditor.Command(key,
                com.shale.data.dao.TaskEditor.Operation.CREATE, null, "Synthetic", null, null,
                null, null, false, List.of(4), null, null, null);
        assertEquals(91, client.task(11, true, command).taskId());
        assertEquals(2, requests.size());
        assertEquals(requests.getFirst(), requests.getLast());
        assertTrue(requests.getFirst().contains(key.toString()));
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
