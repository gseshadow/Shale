package com.shale.desktop.session;

import com.shale.contracts.*;

import com.shale.contracts.RolePermission;
import com.shale.contracts.CaseProfile;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.shale.core.platform.AppPaths;
import com.shale.ui.services.UiAuthService;
import java.io.IOException;
import java.net.URI;
import com.shale.ui.services.UiRuntimeBridge;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/** Single login owner. Only the server authenticates, scopes and authorizes requests. */
public final class ApiSession implements UiAuthService {
    private final URI origin;
    private final DesktopSessionEnrollmentClient client;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final DesktopServerSession tokens = new DesktopServerSession();
    private final DesktopSessionEnrollmentLifecycle lifecycle;
    private final Gson gson = new com.google.gson.GsonBuilder()
            .registerTypeAdapter(java.time.LocalTime.class, (com.google.gson.JsonSerializer<java.time.LocalTime>)
                    (value,type,context) -> new com.google.gson.JsonPrimitive(value.format(java.time.format.DateTimeFormatter.ISO_LOCAL_TIME)))
            .registerTypeAdapterFactory(new OptionalValues())
            .registerTypeAdapter(java.time.LocalDateTime.class, (com.google.gson.JsonSerializer<java.time.LocalDateTime>)
                    (value, type, context) -> new com.google.gson.JsonPrimitive(value.toString()))
            .registerTypeAdapter(java.time.LocalDate.class, (com.google.gson.JsonDeserializer<java.time.LocalDate>)
                    (value, type, context) -> java.time.LocalDate.parse(value.getAsString()))
            .registerTypeAdapter(java.time.LocalDateTime.class, (com.google.gson.JsonDeserializer<java.time.LocalDateTime>)
                    (value, type, context) -> java.time.LocalDateTime.parse(value.getAsString()))
            .registerTypeAdapter(java.time.Instant.class, (com.google.gson.JsonDeserializer<java.time.Instant>)
                    (value, type, context) -> java.time.Instant.parse(value.getAsString()))
            .registerTypeAdapter(byte[].class, (com.google.gson.JsonDeserializer<byte[]>)
                    (value, type, context) -> java.util.Base64.getDecoder().decode(value.getAsString()))
            .registerTypeAdapter(java.time.LocalDate.class, (com.google.gson.JsonSerializer<java.time.LocalDate>)
                    (value,type,context) -> new com.google.gson.JsonPrimitive(value.toString()))
            .registerTypeAdapter(java.time.Instant.class, (com.google.gson.JsonSerializer<java.time.Instant>)
                    (value,type,context) -> new com.google.gson.JsonPrimitive(value.toString()))
            .registerTypeAdapter(byte[].class, (com.google.gson.JsonSerializer<byte[]>)
                    (value,type,context) -> new com.google.gson.JsonPrimitive(java.util.Base64.getEncoder().encodeToString(value)))
            .create();
    int directoryTenant() { return owner.shaleClientId(); }

    String directoryPayload(Object value) { return gson.toJson(value); }

    synchronized <T> T directory(String route,Object input,Class<T> type,
                                com.shale.contracts.Directory.Cursor cursor,int position) throws Exception {
        verifyOwner();
        var revision=new java.util.concurrent.atomic.AtomicReference<String>();
        var result = gson.fromJson(send("/api/workspace/directory/"+route,input!=null,input,null,revision::set),type);
        verifyOwner();
        if(cursor!=null) cursor.accept(position,revision.get());
        return result;
    }

    private boolean remembered;
    private boolean closed;
    private Result owner;
    private int pollSeconds = 10;
    private final UUID machine;
    private long instance;
    private final String version = com.shale.ui.services.AppVersionProvider.currentVersion();
    public static final class Denied extends IOException {}
    public record Identity(Integer organizationId, boolean admin, boolean attorney) {}
    public record Context(int tenant, int employee, Identity identity, java.util.Map<String,String> preferences,
                          java.util.Set<String> features) {}
    public record Notice(long id, String title, boolean read, int shaleClientId, int userId, String createdAt, String body, String entityType, Long entityId) {}
    public record Workspace(Snapshot session, Context context, WorkspacePolicy policy, java.util.List<Notice> notices,
            com.shale.contracts.DashboardSnapshot dashboard) {}
    public record BoardQuery(boolean created, boolean descending, boolean completed) {}
    public static final class BoardTooLarge extends IOException {}


    public ApiSession(URI origin, UUID installation) {
        this(origin, installation, "127.0.0.1".equals(origin.getHost())
                ? new ProtectedRememberCredentialStore(AppPaths.appSupportDir("Shale").resolve("credentials")
                    .resolve("local-" + origin.getScheme() + "-" + origin.getPort() + ".dpapi"))
                : new ProtectedRememberCredentialStore());
    }

    ApiSession(URI origin, UUID installation, ProtectedRememberCredentialStore store) {
        this.origin = origin;
        this.machine = installation;
        client = new DesktopSessionEnrollmentClient(origin.toString());
        lifecycle = new DesktopSessionEnrollmentLifecycle(client, tokens, store, installation);
    }

    public boolean hasRememberedCredential() { return lifecycle.hasRememberedCredential(); }
    public Result login(String email, String password) throws Exception { return login(email, password, false); }

    public synchronized Result login(String email, String password, boolean remember) throws Exception {
        if (closed) return null;
        try {
            lifecycle.authenticate(email, password, remember);
            remembered = remember;
            return owner = profile();
        } catch (DesktopSessionEnrollmentClient.EnrollmentException e) {
            if (e.failure() == DesktopSessionEnrollmentClient.Failure.SECURITY_REJECTED) return null;
            throw new IOException("Server unavailable. Please retry.");
        } catch (Exception e) {
            if (tokens.current().isPresent()) lifecycle.logout();
            throw new IOException("Unable to start a secure session. Check connectivity and protected storage.");
        }
    }

    public synchronized Result restore() throws Exception {
        if (closed) return null;
        try {
            var saved = lifecycle.restore();
            if (saved == null) return null;
            lifecycle.commitRemembered();
            remembered = true;
            var current = profile();
            if (current.userId() != saved.userId() || current.shaleClientId() != saved.shaleClientId())
                throw new Ended();
            return owner = current;
        } catch (Ended e) {
            lifecycle.logout();
            return null;
        } catch (DesktopSessionEnrollmentClient.EnrollmentException e) {
            if (e.failure() == DesktopSessionEnrollmentClient.Failure.SECURITY_REJECTED) return null;
            throw e;
        } catch (Exception e) {
            lifecycle.shutdown();
            throw new DesktopSessionEnrollmentClient.EnrollmentException(
                    DesktopSessionEnrollmentClient.Failure.TRANSIENT);
        }
    }

    public static final class Ended extends IOException {}
    public record Snapshot(Result profile, int unread, String cursor, int pollSeconds) {}

    /** Pull subscription. Reconcile on every tick since reads can change without advancing high-water. */
    public synchronized Snapshot poll() throws Exception {
        if (closed || owner == null) throw new Ended();
        var current = verifyOwner();
        return counts(current);
    }

    private synchronized <T> T sessionAction(BooleanSupplier current, Supplier<T> operation, Runnable ended) {
        if (!current.getAsBoolean()) throw new IllegalStateException();
        try {
            verifyOwner();
        } catch (Ended e) {
            ended.run();
            throw new IllegalStateException();
        } catch (Exception unavailable) {
            throw new IllegalStateException("Session management unavailable.");
        }
        if (!current.getAsBoolean()) throw new IllegalStateException();
        return operation.get();
    }

    public UiRuntimeBridge settingsBridge(BooleanSupplier current, Runnable ended) {
        var personal = new UserSessionManagementClient(origin.toString(), tokens);
        var admin = new AdminSessionManagementClient(origin.toString(), tokens);
        var preferences = com.shale.desktop.update.AutomaticUpdatePreferenceService.resolvePlatformDefault();
        return new UiRuntimeBridge() {
            public void onLoginSuccess(int user, int tenant, String email) { throw new UnsupportedOperationException(); }
            public void onLogout() { ended.run(); }

            public Optional<UserSessionManagement> userSessionManagement() {
                return Optional.of(new UserSessionManagement() {
                    public java.util.List<UserSessionView> list() {
                        return sessionAction(current, personal::list, ended);
                    }
                    public void revoke(UUID id) {
                        sessionAction(current, () -> { personal.revoke(id); return null; }, ended);
                    }
                    public void revokeOthers() {
                        sessionAction(current, () -> { personal.revokeOthers(); return null; }, ended);
                    }
                    public void revokeCurrent() {
                        sessionAction(current, () -> { personal.revokeCurrent(); ended.run(); return null; }, ended);
                    }
                });
            }

            public Optional<AdminSessionManagement> adminSessionManagement() {
                return Optional.of(new AdminSessionManagement() {
                    public AdminSessionPage list(AdminSessionFilter filter) {
                        return sessionAction(current, () -> admin.list(filter), ended);
                    }
                    public void revoke(UUID id) {
                        sessionAction(current, () -> { admin.revoke(id); return null; }, ended);
                    }
                });
            }

            public Optional<WorkstationAutomaticUpdates> workstationAutomaticUpdates() {
                return Optional.of(new WorkstationAutomaticUpdates() {
                    public com.shale.core.update.WorkstationUpdatePreference read() { return preferences.current(); }
                    public ChangeResult change(boolean enabled) {
                        if (!current.getAsBoolean()) return ChangeResult.UNAVAILABLE;
                        return ChangeResult.valueOf(preferences.change(enabled).name());
                    }
                });
            }
        };
    }

    synchronized <T> T announcement(String path, Object body, Class<T> type) {
        try {
            verifyOwner();
            var result = send(path, body != null, body);
            return gson.fromJson(type.isArray() ? result.get("result") : result, type);
        } catch (Exception failure) {
            throw new IllegalStateException("Release information unavailable.", failure);
        }
    }

    private Result verifyOwner() throws Exception {
        if (closed || owner == null) throw new Ended();
        var old = tokens.current().orElseThrow(Ended::new);
        var now = Instant.now();
        if (remembered) {
            if (!old.expiresAt().isAfter(now.plusSeconds(120)) || tokens.bearerToken().isEmpty())
                lifecycle.check(old, owner.shaleClientId(), owner.userId(), () -> {}, now);
            if (tokens.current().isEmpty()) throw new Ended();
        } else if (!old.expiresAt().isAfter(now)) {
            throw new Ended();
        } else if (!old.expiresAt().isAfter(now.plusSeconds(120))) {
            refresh(old);
        }
        var current = profile();
        if (owner.userId() != current.userId() || owner.shaleClientId() != current.shaleClientId())
            throw new Ended();
        return current;
    }

    public synchronized WorkspacePolicy currentPolicy() throws Exception {
        var channel = "127.0.0.1".equals(origin.getHost()) ? "DEVELOPMENT" : "PRODUCTION";
        return WorkspacePolicy.evaluate(request("/api/application-releases/policy/current?channel=" + channel,
                false), version, channel);
        }

    public synchronized Workspace workspace(BoardQuery query, java.util.Optional<Instant> activity) throws Exception {
        var current = verifyOwner();
        var policy = currentPolicy();
        if (policy.blocked()) return new Workspace(null, null, policy, java.util.List.of(), null);
        if (machine == null) throw new IOException();
        if (instance == 0) {
            var result = send("/api/application-instances/current-session", true, java.util.Map.of("machineId", machine,
                    "clientType", "DESKTOP", "applicationVersion", version));
            long id = result.get("id").getAsLong();
            if (id <= 0 || !machine.toString().equalsIgnoreCase(result.get("machineId").getAsString()))
                throw new IOException();
            instance = id;
        } else {
            var heartbeat = new java.util.HashMap<String,String>();
            heartbeat.put("applicationVersion", version);
            activity.ifPresent(time -> heartbeat.put("lastHumanActivityAt", time.toString()));
            send("/api/application-instances/" + instance + "/heartbeat", true, heartbeat);
        }
        var context = gson.fromJson(request("/api/workspace/context", false), Context.class);
        if (context.employee() != current.userId() || context.tenant() != current.shaleClientId()) throw new Ended();
        if (context.identity() == null || context.preferences() == null || context.features() == null)
            throw new IOException();
        var snapshot = counts(current);
        var notices = new java.util.ArrayList<Notice>();
        if (context.features().contains("notifications")) {
            for (var item : request("/api/notifications?limit=25", false).getAsJsonArray("items")) {
                var notice = gson.fromJson(item, Notice.class);
                if (notice.userId() != current.userId() || notice.shaleClientId() != current.shaleClientId())
                    throw new Ended();
                notices.add(notice);
            }
        }
        if (tokens.bearerToken().isEmpty()) throw new IOException();
        if (query == null) query = new BoardQuery(false,
                "Due Date (Latest)".equals(context.preferences().get("my_shale_tasks.task_sort")),
                Boolean.parseBoolean(context.preferences().get("my_shale_tasks.show_completed")));
        var board = gson.fromJson(request("/api/workspace/dashboard?paged=true&today=" + java.time.LocalDate.now()
                + "&created=" + query.created() + "&descending=" + query.descending()
                + "&completed=" + query.completed(), false), com.shale.contracts.DashboardSnapshot.class);
        if (board.taskCount() < board.tasks().size() || board.taskCount() > 5000) throw new IOException();
        while (board.tasks().size() < board.taskCount()) {
            var page = request("/api/workspace/dashboard/tasks?offset=" + board.tasks().size()
                    + "&created=" + query.created() + "&descending=" + query.descending()
                    + "&completed=" + query.completed(), false);
            board = board.append(gson.fromJson(page, com.shale.contracts.DashboardSnapshot.Page.class));
        }
        if (board.employee() != current.userId() || board.tenant() != current.shaleClientId()
                || board.tasks().stream().anyMatch(row -> row.shaleClientId() != current.shaleClientId())
                || board.cases().stream().anyMatch(row -> row.summary().shaleClientId() != current.shaleClientId()))
            throw new Ended();
        if (board.created() != query.created() || board.descending() != query.descending()
                || board.completed() != query.completed() || tokens.bearerToken().isEmpty()) throw new IOException();
        // Do not present an in-flight projection after an administrative invalidation.
        var confirmed = profile();
        if (confirmed.userId() != current.userId() || confirmed.shaleClientId() != current.shaleClientId()) throw new Ended();
        return new Workspace(snapshot, context, policy, java.util.List.copyOf(notices), board);
    }

    public synchronized void lane(long id, boolean pinned, boolean collapsed) throws Exception {
        send("/api/workspace/dashboard/lane", true, java.util.Map.of("caseId", id, "pinned", pinned, "collapsed", collapsed));
    }

    public synchronized void save(String key, String value) throws Exception {
        send("/api/workspace/preferences", true, java.util.Map.of("key", key, "value", value));
    }

    public synchronized void notification(long id, boolean dismiss) throws Exception {
        request("/api/workspace/notifications/" + id + (dismiss ? "/dismiss" : "/read"), true);
    }

    private Snapshot counts(Result current) throws Exception {
        String cursor = request("/api/notifications/high-water", false).get("cursor").getAsString();
        int count = request("/api/notifications/unread-count", false).get("count").getAsInt();
        if (cursor.isBlank() || count < 0 || tokens.bearerToken().isEmpty()) throw new IOException();
        return new Snapshot(current, count, cursor, pollSeconds);
    }

    private Result profile() throws Exception {
        var p = request("/api/auth/me", false);
        int user = p.get("userId").getAsInt();
        int tenant = p.get("shaleClientId").getAsInt();
        if (!p.get("authenticated").getAsBoolean() || user <= 0 || tenant <= 0) throw new Ended();
        return new Result(user, tenant, p.get("email").getAsString(),
                p.get("isAdmin").getAsBoolean(), p.get("isAttorney").getAsBoolean());
    }

    private void refresh(DesktopServerSession.Credential previous) throws Exception {
        var result = request("/api/auth/refresh", true);
        if (!result.get("refreshed").getAsBoolean()) throw new Ended();
        String token = result.get("accessToken").getAsString();
        // Decode rotation metadata only. The API validates the bearer on every request.
        byte[] payload = Base64.getUrlDecoder().decode(token.split("[.]")[1]);
        var claims = gson.fromJson(new String(payload, StandardCharsets.UTF_8), JsonObject.class);
        var sid = UUID.fromString(claims.get("sid").getAsString());
        var jti = UUID.fromString(claims.get("jti").getAsString());
        if (!previous.sessionId().equals(sid) || previous.currentJti().equals(jti)) throw new Ended();
        tokens.install(new DesktopServerSession.Credential(token, sid, jti,
                Instant.ofEpochSecond(claims.get("exp").getAsLong())));
    }

    private JsonObject request(String path, boolean post) throws Exception {
        return send(path, post, null);
    }

    synchronized com.shale.contracts.SuggestionRecords.Result suggestions(com.shale.contracts.Directory.Query input,
            java.util.function.BooleanSupplier current, java.util.function.Consumer<Runnable> cancellation) throws Exception {
        if (!current.getAsBoolean()) throw new java.util.concurrent.CancellationException();
        verifyOwner();
        if (!current.getAsBoolean()) throw new java.util.concurrent.CancellationException();
        var result=send("/api/workspace/directory/suggestions",true,input,cancellation);
        if (!current.getAsBoolean()) throw new java.util.concurrent.CancellationException();
        verifyOwner();
        return gson.fromJson(result,com.shale.contracts.SuggestionRecords.Result.class);
    }

    private static boolean materialPath(String path) {
        return (path.startsWith("/api/cases/") && path.contains("/materials/"))
                || path.startsWith("/api/admin/material-locations");
    }

    synchronized <T> T inventory(String path,Object body,Class<T> type) throws Exception {
        var raw=send("/api/"+path,body!=null,body);
        if(type==Void.class) return null;
        if(!raw.has("result") && type!=com.shale.core.dto.MaterialItemDetailDto.class) throw new IOException();
        return gson.fromJson(raw.get("result"),type);
    }

    private JsonObject send(String path, boolean post, Object body) throws Exception {
        return send(path,post,body,null);
    }

    private JsonObject send(String path, boolean post, Object body,
            java.util.function.Consumer<Runnable> cancellation) throws Exception {
        return send(path,post,body,cancellation,null);
    }

    private JsonObject send(String path,boolean post,Object body,
            java.util.function.Consumer<Runnable> cancellation,
            java.util.function.Consumer<String> revision) throws Exception {
        String bearer = tokens.bearerToken().orElseThrow(IOException::new);
        var builder = HttpRequest.newBuilder(origin.resolve(path)).timeout(Duration.ofSeconds(6))
                .header("Authorization", "Bearer " + bearer);
        if (post) builder.header("Content-Type", "application/json").POST(body == null
                ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(gson.toJson(body)));
        var outgoing = builder.build();
        HttpResponse<String> response;
        try {
            if (cancellation==null) response = http.send(outgoing, HttpResponse.BodyHandlers.ofString());
            else {
                var pending=http.sendAsync(outgoing,HttpResponse.BodyHandlers.ofString());
                cancellation.accept(() -> pending.cancel(true));
                response=pending.get();
            }
        } catch (IOException transport) {
            // Retry only contracts with durable receipts, preserving the exact request.
            if (!path.matches("/api/workspace/directory/(contacts|organizations)/(save|edit|create|remove|restore|organization)/[0-9a-f-]{36}")
                    && !path.matches("/api/workspace/directory/requests/[0-9]+/(create|edit|delete|note|source)/[0-9a-f-]{36}")
                    && !path.matches("/api/workspace/directory/calendar/[a-zA-Z]+/[0-9a-f-]{36}")
                    && !path.matches("/api/workspace/directory/activity/(add|edit|delete)/[0-9a-f-]{36}")
                    && !path.matches("/api/workspace/directory/participants/(party|team|primary|restore|contact|lookup|role(/(REMOVE|RESTORE|RESET))?)/[0-9a-f-]{36}")
                    && (!(body instanceof com.shale.contracts.TaskEditor.Command cmd) || cmd.requestId() == null))
                throw transport;
            response = http.send(outgoing, HttpResponse.BodyHandlers.ofString());
        }
        if (response.statusCode() == 401 && response.headers().firstValue("X-Shale-Session-State")
                .filter("security-revoked"::equals).isPresent()) throw new Ended();
        if (response.statusCode() == 401 && !path.startsWith("/api/auth/")) throw new Denied();
        if (response.statusCode() == 401 && remembered) {
            // A proxy 401 is not proof of revocation. Use the existing authoritative
            // validation and journalled recovery path before discarding a credential.
            var current = tokens.current().orElseThrow(Ended::new);
            if (owner != null) {
                switch (client.validate(bearer)) {
                    case REVOKED -> throw new Ended();
                    case UNAUTHENTICATED -> lifecycle.recoverRemembered(current, owner.shaleClientId(), owner.userId());
                    case VALID, UNKNOWN, DENIED -> throw new Denied();
                }
                if (tokens.current().isEmpty()) throw new Ended();
            }
            throw new IOException();
        }
        if (materialPath(path)) {
            if(response.statusCode()==409) throw new Conflict();
            if(response.statusCode()==404 && !post) return new JsonObject();
        }
        if (path.endsWith("/heartbeat") && (response.statusCode() == 404 || response.statusCode() == 409)) {
            instance = 0;
            throw new IOException();
        }
        if (path.startsWith("/api/workspace/task-editor/")
                && (response.statusCode() == 400 || response.statusCode() == 404)) throw new RejectedTask();
        if (path.startsWith("/api/workspace/directory/")) {
            if(response.statusCode()==412) throw new com.shale.contracts.Directory.Changed();
            if(revision!=null)revision.accept(response.headers().firstValue("X-Shale-Directory-Revision").orElse(null));
            if (response.statusCode()==409) throw new Conflict();
            if (response.statusCode()==400 || response.statusCode()==404 || response.statusCode()==413)
                throw new IllegalArgumentException("Check the submitted directory values and current record.");
        }
        if (path.startsWith("/api/workspace/task-editor/") && response.statusCode() == 409) throw new Conflict();
        if (path.startsWith("/api/workspace/role-permissions/") && response.statusCode() == 409)
            throw new Conflict();
        if (path.startsWith("/api/workspace/cases/")) {
            if (response.statusCode() == 404) throw new CaseFailure("Case not found.");
            if (response.statusCode() == 413) throw new CaseFailure("Case results exceed the supported size.");
            if (response.statusCode() == 403) throw new Denied();
            if (response.statusCode() >= 400 && response.statusCode() < 500 && response.statusCode() != 409
                    && response.statusCode() != 429 && response.statusCode() != 408)
                throw new CaseFailure("Case request rejected.");
            if (response.statusCode() == 409) throw new Conflict();
        }
        if (response.statusCode() == 413) throw new BoardTooLarge();
        if (response.statusCode() == 403) throw new Denied();
        if (response.statusCode() == 401) {
            if (path.equals("/api/auth/refresh") || path.equals("/api/auth/me")) throw new Ended();
            throw new Denied();
        }
        if (post && response.statusCode() == 204) return new JsonObject();
        if (response.statusCode() != 200) throw new IOException();
        if (path.equals("/api/notifications/high-water")) {
            // Older APIs expose only the cursor. Bound the server hint for load and revocation latency.
            long hint = response.headers().firstValueAsLong("Shale-Notification-Poll-Seconds").orElse(10);
            pollSeconds = (int) Math.max(5, Math.min(30, hint));
        }
        if(materialPath(path) || path.startsWith("/api/application-releases?")) {
            var wrapped=new JsonObject();
            wrapped.add("result",com.google.gson.JsonParser.parseString(response.body()));
            return wrapped;
        }
        return gson.fromJson(response.body(), JsonObject.class);
    }

    public static final class CaseFailure extends IOException {
        CaseFailure(String message) { super(message); }
    }

    public synchronized RolePermission.Settings rolePermissions() throws Exception {
        verifyOwner();
        return gson.fromJson(send("/api/workspace/role-permissions", false, null), RolePermission.Settings.class);
    }

    public synchronized void setOverviewPermission(RolePermission role) throws Exception {
        verifyOwner();
        send("/api/workspace/role-permissions/" + role.roleId() + "/overview", true,
                new RolePermission.Change(!role.enabled(), role.version()));
    }

    public synchronized CaseProfile.Section caseSection(int id, CaseProfile.Part part, int offset) throws Exception {
        verifyOwner();
        var raw = send("/api/workspace/cases/" + id + "/sections?section=" + part + "&offset=" + offset, false, null);
        var result = gson.fromJson(raw, CaseProfile.Section.class);
        verifyOwner();
        if (result.id() != id || result.part() != part || result.offset() != offset) throw new Denied();
        return result;
    }

    public synchronized void confirmDate(int id, CaseProfile.Confirmation confirmation) throws Exception {
        verifyOwner();
        send("/api/workspace/cases/" + id + "/date-confirmations", true, confirmation);
    }

    public synchronized CaseProfile.TaskPage caseTasks(int id, String sort, int offset, boolean completed) throws Exception {
        verifyOwner();
        var raw = send("/api/workspace/cases/" + id + "/tasks?sort=" + sort
                + "&offset=" + offset + "&completed=" + completed, false, null);
        var page = gson.fromJson(raw, CaseProfile.TaskPage.class);
        verifyOwner();
        if (page.id() != id) throw new Denied();
        return page;
    }

    public synchronized CaseProfile caseProfile(int id) throws Exception {
        verifyOwner();
        var raw = send("/api/workspace/cases/" + id, false, null);
        var value = gson.fromJson(raw, CaseProfile.class);
        // A previous request may have crossed a revocation while waiting for the case lock.
        verifyOwner();
        if (value.id() != id || value.overview().getCaseId() != id) throw new Denied();
        return value;
    }

    public synchronized void editCase(int id, CaseProfile.Edit edit) throws Exception {
        verifyOwner();
        send("/api/workspace/cases/" + id + "/overview", true, edit);
    }

    public static final class Conflict extends IOException {}
    public static final class RejectedTask extends IOException {}

    public synchronized com.shale.contracts.TaskEditor.Result task(long id, boolean create,
            com.shale.contracts.TaskEditor.Command command) throws Exception {
        var actor = verifyOwner();
        var raw = send("/api/workspace/task-editor/" + (create ? "case/" : "") + id, command != null, command);
        var result = gson.fromJson(raw, com.shale.contracts.TaskEditor.Result.class);
        if (result == null || !create && result.taskId() != id
                || result.editor() != null && (create && result.editor().caseId() != id
                || result.editor().detail() != null && (result.editor().detail().shaleClientId() != actor.shaleClientId()
                || result.editor().detail().id() != result.taskId()))) throw new Ended();
        var confirmed = profile();
        if (actor.userId() != confirmed.userId() || actor.shaleClientId() != confirmed.shaleClientId()) throw new Ended();
        return result;
    }

    private void endInstance() {
        if (instance == 0) return;
        try { request("/api/application-instances/" + instance + "/end", true); }
        catch (Exception unavailable) { /* Server liveness timeout handles interrupted exits. */ }
        finally { instance = 0; }
    }

    public synchronized void logout() { closed = true; endInstance(); lifecycle.logout(); }
    public synchronized void close() { closed = true; endInstance(); lifecycle.shutdown(); }
}
