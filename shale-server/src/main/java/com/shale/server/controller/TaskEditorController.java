package com.shale.server.controller;

import com.shale.contracts.*;

import com.shale.data.runtime.DbSessionProvider;
import com.shale.data.dao.*;
import com.shale.data.dao.EntityActionAuditEvent.*;
import com.shale.contracts.TaskEditor.*;
import com.shale.contracts.TaskOperations.*;
import com.shale.server.runtime.*;
import java.lang.reflect.*;
import java.security.MessageDigest;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/workspace/task-editor")
public final class TaskEditorController {
    private final ServerRuntimeSessionState sessions;
    private final DbSessionProvider db;
    private final ObjectMapper json;

    public TaskEditorController(ServerRuntimeSessionState sessions, DbSessionProvider db, ObjectMapper json) {
        this.sessions = sessions;
        this.db = db;
        this.json = json;
    }

    @GetMapping("/{id}")
    public ResponseEntity<Result> open(@PathVariable("id") long id) {
        return execute(id, false, null);
    }

    @GetMapping("/case/{id}")
    public ResponseEntity<Result> options(@PathVariable("id") long id) {
        return execute(id, true, null);
    }

    @PostMapping("/{id}")
    public ResponseEntity<Result> change(@PathVariable("id") long id, @RequestBody Command command) {
        return execute(id, false, command);
    }

    @PostMapping("/case/{id}")
    public ResponseEntity<Result> create(@PathVariable("id") long id, @RequestBody Command command) {
        return execute(id, true, command);
    }

    private ResponseEntity<Result> execute(long id, boolean creating, Command command) {
        var actor = sessions.requirePrincipal();
        if (id <= 0 || command != null && (command.operation() == null || command.requestId() == null
                || creating != (command.operation() == Operation.CREATE))) throw bad();
        try (var c = db.requireConnection()) {
            c.setAutoCommit(false);
            try {
                var tx = new EditorTransaction(c, actor);
                var result = tx.run(id, creating, command);
                c.commit();
                return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (IllegalArgumentException ex) {
            throw bad();
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    private static ResponseStatusException bad() { return new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }
    private static ResponseStatusException stale() { return new ResponseStatusException(HttpStatus.CONFLICT); }

    // Legacy DAOs own their connection handles. Only the outer transaction owns the physical lease.
    static Connection borrowed(Connection c) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "close": return null;
                        case "commit": case "rollback": case "setAutoCommit": throw new SQLException("Nested transaction");
                        default:
                            try { return method.invoke(c, args); }
                            catch (InvocationTargetException e) { throw e.getCause(); }
                    }
                });
    }

    private final class EditorTransaction {
        final Connection c;
        final int tenant, user;
        final TaskWorkflow tasks;
        final AuditLogDao reads;

        EditorTransaction(Connection c, ServerPrincipal principal) {
            this.c = c;
            tenant = principal.shaleClientId();
            user = principal.userId();
            DbSessionProvider provider = () -> borrowed(c);
            // Durable notification rows are committed with the edit. API clients reconcile by polling.
            tasks = new TaskWorkflow(new TaskDao(provider), new UserDao(provider),
                    (type, id, scope, actor, patch) -> {}, new NotificationDao(provider));
            reads = new AuditLogDao(provider);
        }

        long authorize(long id, boolean creating) throws SQLException {
            String sql = creating ? """
                    SELECT c.Id FROM dbo.Cases c JOIN dbo.Users u ON u.ShaleClientId=c.ShaleClientId
                    WHERE c.ShaleClientId=? AND u.Id=? AND c.Id=? AND ISNULL(c.IsDeleted,0)=0
                      AND ISNULL(u.is_deleted,0)=0 AND ISNULL(u.IsRemoved,0)=0
                      AND (u.is_admin=1 OR EXISTS (SELECT 1 FROM dbo.ActiveCaseUsers a WITH (HOLDLOCK)
                        WHERE a.ShaleClientId=c.ShaleClientId AND a.CaseId=c.Id AND a.UserId=u.Id))
                    """ : """
                    SELECT t.CaseId FROM dbo.Tasks t WITH (UPDLOCK,HOLDLOCK)
                    JOIN dbo.Cases c ON c.Id=t.CaseId AND c.ShaleClientId=t.ShaleClientId
                    JOIN dbo.Users u ON u.ShaleClientId=t.ShaleClientId
                    WHERE t.ShaleClientId=? AND u.Id=? AND t.Id=? AND ISNULL(t.IsDeleted,0)=0
                      AND ISNULL(c.IsDeleted,0)=0 AND ISNULL(u.is_deleted,0)=0 AND ISNULL(u.IsRemoved,0)=0
                      AND (u.is_admin=1 OR t.CreatedByUserId=u.Id OR EXISTS (
                        SELECT 1 FROM dbo.TaskAssignments a WITH (UPDLOCK,HOLDLOCK) WHERE a.TaskId=t.Id
                          AND a.ShaleClientId=t.ShaleClientId AND a.UserId=u.Id)
                        OR EXISTS (SELECT 1 FROM dbo.ActiveCaseUsers a WITH (HOLDLOCK)
                          WHERE a.ShaleClientId=c.ShaleClientId AND a.CaseId=c.Id AND a.UserId=u.Id))
                    """;
            try (var p = c.prepareStatement(sql)) {
                p.setInt(1, tenant);
                p.setInt(2, user);
                p.setLong(3, id);
                try (var rows = p.executeQuery()) {
                    if (!rows.next()) throw missing();
                    return rows.getLong(1);
                }
            }
        }

        // The signed-in caller has EXECUTE only. SQL verifies the catalog and locks this actor's request key.
        private long requireReplayProtection(UUID requestId, byte[] digest) {
            try (var q = c.prepareStatement("EXEC dbo.CheckTaskReplay @RequestId=?, @Digest=?")) {
                q.setString(1, requestId.toString());
                q.setBytes(2, digest);
                try (var r = q.executeQuery()) {
                    if (!r.next()) throw new SQLException();
                    long prior = r.getLong("PriorTask");
                    if (r.wasNull() || r.next()) throw new SQLException();
                    if (prior < 0) throw stale();
                    return prior;
                }
            } catch (SQLException unavailable) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
            }
        }

        private void eligible(int member) throws SQLException {
            try (var q = c.prepareStatement("""
                    SELECT 1 FROM dbo.Users WITH (HOLDLOCK) WHERE ShaleClientId=? AND Id=?
                      AND ISNULL(is_deleted,0)=0 AND ISNULL(IsRemoved,0)=0
                    """)) {
                q.setInt(1, tenant);
                q.setInt(2, member);
                try (var rows = q.executeQuery()) { if (!rows.next()) throw missing(); }
            }
        }

        TaskEditor load(long id, long caseId) throws Exception {
            // These legacy methods return complete lists. Bound them before materializing the editor.
            try (var q = c.prepareStatement("""
                    SELECT (SELECT COUNT_BIG(*) FROM dbo.TaskUpdates WHERE ShaleClientId=? AND TaskId=?),
                           (SELECT COUNT_BIG(*) FROM dbo.TaskTimelineEvents WHERE ShaleClientId=? AND TaskId=?),
                           (SELECT COUNT_BIG(*) FROM dbo.Users WHERE ShaleClientId=?)
                    """)) {
                q.setInt(1, tenant);
                q.setLong(2, id);
                q.setInt(3, tenant);
                q.setLong(4, id);
                q.setInt(5, tenant);
                try (var rows = q.executeQuery()) {
                    if (!rows.next() || rows.getLong(1) > 5000 || rows.getLong(2) > 5000 || rows.getLong(3) > 5000)
                        throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
                }
            }
            var detail = id == 0 ? null : tasks.loadTaskDetail(id, tenant);
            if (id != 0 && (detail == null || detail.caseId() != caseId || detail.shaleClientId() != tenant))
                throw missing();
            List<AssignedTaskUserOption> members = id == 0 ? List.of() : tasks.loadAssignedUsersForTask(id, tenant);
            List<TaskNoteItem> notes = id == 0 ? List.of() : tasks.loadTaskNotes(id, tenant);
            List<TaskActivityItem> history = id == 0 ? List.of() : tasks.loadTaskActivity(id, tenant);
            String revision = id == 0 ? null : HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsBytes(List.of(detail, members, notes, history))));
            return new TaskEditor(caseId, detail, revision, tasks.loadActiveTaskStatuses(tenant),
                    tasks.loadActivePriorities(tenant), id == 0 ? tasks.loadAssignableUsers(tenant)
                    : tasks.loadAssignableUsersForTask(id, tenant), members, history, notes,
                    tasks.resolveTaskDueDatePolicy(tenant));
        }

        Result run(long id, boolean creating, Command cmd) throws Exception {
            byte[] digest = null;
            if (cmd != null) {
                // JDBC implicit transactions start on the first table access, not on EXEC.
                // Lock the active actor before consulting receipts, even for a replay.
                eligible(user);
                digest = MessageDigest.getInstance("SHA-256")
                        .digest(json.writeValueAsBytes(List.of("task-v1", tenant, user, creating, id, cmd)));
                long prior = requireReplayProtection(cmd.requestId(), digest);
                if (prior > 0) {
                    // Return a receipt after deletion or access loss, never a stale privileged snapshot.
                    if (cmd.operation() == Operation.DELETE || creating) return new Result(prior, null);
                    try {
                        long parent = authorize(prior, false);
                        return new Result(prior, load(prior, parent));
                    } catch (ResponseStatusException lost) {
                        if (lost.getStatusCode().value() != 404) throw lost;
                        return new Result(prior, null);
                    }
                }
            }
            long caseId = authorize(id, creating);
            if (creating) id = 0;
            var editor = load(id, caseId);
            if (cmd == null) {
                if (!creating) for (String screen : List.of("Task.Detail", "Task.Activity"))
                    reads.appendPhiWriteAudit(user, 5, id, screen + ".Read", 4, "action=READ;screen=" + screen, null);
                return new Result(id, editor);
            }
            if (!creating && !editor.revision().equals(cmd.revision())) throw stale();
            if (cmd.operation() == Operation.SAVE || creating) {
                if (cmd.title() == null || cmd.title().isBlank()
                        || cmd.priorityId() != null && editor.priorities().stream().noneMatch(p -> p.id() == cmd.priorityId())
                        || cmd.statusId() != null && editor.statuses().stream().noneMatch(p -> p.id() == cmd.statusId()))
                    throw bad();
            }
            Action action;
            switch (cmd.operation()) {
                case CREATE -> {
                    List<Integer> ids = cmd.assignees() == null ? List.of() : cmd.assignees();
                    if (ids.size() > editor.choices().size() || new HashSet<>(ids).size() != ids.size()
                            || !editor.choices().stream().map(AssignableUserOption::id).toList().containsAll(ids))
                        throw missing();
                    for (int member : ids) eligible(member);
                    id = tasks.createTask(new CreateTaskRequest(tenant, caseId, cmd.title(), cmd.description(),
                            cmd.dueAt(), cmd.priorityId(), ids, user));
                    action = Action.CREATED;
                }
                case SAVE -> {
                    tasks.updateTask(new UpdateTaskRequest(id, tenant, cmd.title(), cmd.description(), cmd.dueAt(),
                            cmd.statusId(), cmd.priorityId(), cmd.completed(), user));
                    action = Action.UPDATED;
                }
                case COMPLETE, REOPEN -> {
                    if ((editor.detail().completedAt() == null) != (cmd.operation() == Operation.COMPLETE)) throw stale();
                    if (cmd.operation() == Operation.COMPLETE) tasks.completeTask(id, tenant, user);
                    else tasks.uncompleteTask(id, tenant, user);
                    action = Action.STATUS_CHANGED;
                }
                case DELETE -> { tasks.deleteTask(id, tenant, user); action = Action.DELETED; }
                case ASSIGN -> {
                    if (cmd.member() == null || editor.choices().stream().noneMatch(x -> x.id() == cmd.member())
                            || editor.assigned().stream().anyMatch(x -> x.userId() == cmd.member())) throw missing();
                    eligible(cmd.member());
                    tasks.addTaskAssignment(id, tenant, cmd.member(), user);
                    action = Action.LINKED;
                }
                case REMOVE -> {
                    if (cmd.member() == null || editor.assigned().stream().noneMatch(x -> x.userId() == cmd.member()))
                        throw missing();
                    tasks.removeTaskAssignment(id, tenant, cmd.member(), user);
                    action = Action.UNLINKED;
                }
                case NOTE, EDIT_NOTE -> {
                    if (cmd.body() == null || cmd.body().isBlank()) throw bad();
                    if (cmd.operation() == Operation.NOTE) tasks.addTaskNote(id, tenant, user, cmd.body());
                    else if (cmd.noteId() == null || editor.notes().stream().noneMatch(n ->
                            n.id() == cmd.noteId() && n.userId() == user)
                            || !tasks.updateTaskNote(cmd.noteId(), tenant, user, cmd.body())) throw missing();
                    action = cmd.operation() == Operation.NOTE ? Action.ADDED : Action.UPDATED;
                }
                default -> throw bad();
            }
            // The filtered unique key makes replay roll back even after a lost HTTP response.
            try {
                new EntityActionAuditDao().append(c, new EntityActionAuditEvent(0, tenant, user, EntityType.TASK,
                        id, action, Instant.now(), EntityType.CASE, caseId, cmd.requestId().toString(),
                        "TASK_EDITOR", Map.of()), digest);
            } catch (SQLException ex) {
                if (ex.getErrorCode() == 2601 || ex.getErrorCode() == 2627) throw stale();
                throw ex;
            }
            if (action == Action.DELETED) return new Result(id, null);
            try { authorize(id, false); }
            catch (ResponseStatusException lost) {
                if (action != Action.UNLINKED) throw lost;
                return new Result(id, null);
            }
            return new Result(id, load(id, caseId));
        }
    }
}
