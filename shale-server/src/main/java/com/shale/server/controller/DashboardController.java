package com.shale.server.controller;

import com.shale.contracts.*;

import com.shale.core.dto.CaseTaskListItemDto;
import com.shale.data.runtime.DbSessionProvider;
import com.shale.data.dao.*;
import com.shale.server.runtime.ServerRuntimeSessionState;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Stream;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/workspace/dashboard")
public final class DashboardController {
    private final ServerRuntimeSessionState state;
    private final TaskDao tasks;
    private final CaseSummaryDao summaries;
    private final CaseDao cases;
    private final CalendarFeedDao calendar;
    private final UserBoardLanePreferencesDao lanes;
    private static final int LIMIT = 1000;

    public DashboardController(ServerRuntimeSessionState state, DbSessionProvider db) {
        this.state = state;
        tasks = new TaskDao(db);
        summaries = new CaseSummaryDao(db);
        cases = new CaseDao(db);
        calendar = new CalendarFeedDao(db);
        lanes = new UserBoardLanePreferencesDao(db);
    }

    // Counts and local filters require complete boards. Never label a truncated board complete.
    static <T> List<T> caseStatusDictionary(List<T> rows) {
        // This lookup dictionary is independent of the number of cards on the board.
        if (rows.size() > 5000) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        return rows;
    }

    public static <T> List<T> bounded(List<T> rows) {
        if (rows.size() > LIMIT) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        return rows;
    }

    private DashboardSnapshot.Page page(boolean created, boolean descending, boolean completed, int offset, int size) {
        var p = state.requirePrincipal();
        int tenant = p.shaleClientId(), employee = p.userId();
        int count = tasks.countBoardTasks(tenant, employee, created, completed);
        if (count > 5000) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        String revision = count > size || offset > 0
                ? tasks.boardRevision(tenant, employee, created, completed) : null;
        var sort = descending ? TaskDao.MyTaskSort.DUE_DATE_DESC : TaskDao.MyTaskSort.DUE_DATE_ASC;
        var rows = created
                ? tasks.listTasksCreatedByUserForBoard(tenant, employee, sort, completed, size, offset)
                : tasks.listActiveTasksAssignedToUser(tenant, employee, sort, completed, size, offset);
        if (rows.size() != Math.min(size, count - offset))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        var people = tasks.listAssignedUsersForTasks(rows.stream().map(CaseTaskListItemDto::id).toList(), tenant);
        if (revision != null && !revision.equals(tasks.boardRevision(tenant, employee, created, completed)))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        return new DashboardSnapshot.Page(tenant, employee, offset, count, rows, people,
                offset == 0 ? Map.of() : summaries.resolveCardDates(rows.stream().map(CaseTaskListItemDto::caseId)
                        .distinct().toList(), tenant, employee), revision);
    }

    @GetMapping("/tasks")
    public ResponseEntity<DashboardSnapshot.Page> more(@RequestParam("offset") int offset,
            @RequestParam("created") boolean created, @RequestParam("descending") boolean descending,
            @RequestParam("completed") boolean completed) {
        if (offset <= 0 || offset >= 5000 || offset % 500 != 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(page(created, descending, completed, offset, 500));
    }

    @GetMapping
    public ResponseEntity<DashboardSnapshot> dashboard(@RequestParam("today") LocalDate today,
            @RequestParam(value = "paged", defaultValue = "false") boolean paged,
            @RequestParam("created") boolean created, @RequestParam("descending") boolean descending,
            @RequestParam("completed") boolean completed) {
        var principal = state.requirePrincipal();
        int tenant = principal.shaleClientId(), employee = principal.userId();
        var first = page(created, descending, completed, 0, paged ? 500 : LIMIT + 1);
        var rows = bounded(first.tasks());
        var board = bounded(summaries.listActiveAssignedBoard(tenant, employee, LIMIT + 1));
        var ids = Stream.concat(rows.stream().map(CaseTaskListItemDto::caseId),
                board.stream().map(r -> r.summary().caseId())).filter(id -> id > 0).distinct().toList();
        var events = bounded(calendar.dashboardSchedule(tenant, today.atStartOfDay(),
                today.plusDays(31).atStartOfDay(), employee, LIMIT + 1)).stream()
                .filter(e -> e.key().startsWith("EVENT:") && e.startsAt() != null)
                .map(e -> new DashboardSnapshot.Event(e.title(), e.startsAt(), e.allDay())).toList();
        var snapshot = new DashboardSnapshot(tenant, employee, created, descending, completed, rows,
                first.assignees(),
                bounded(tasks.listActivePriorities(tenant)), bounded(tasks.listActiveTaskStatuses(tenant)),
                board, caseStatusDictionary(cases.listStatusesForTenant(tenant)), summaries.resolveCardDates(ids, tenant, employee),
                board.isEmpty() ? List.of() : cases.listRecentCaseUpdatesForAssignedCases(employee, tenant, 10),
                lanes.listPinnedLaneKeys(tenant, employee, "my_shale_tasks", "CASE"),
                lanes.listCollapsedLaneKeys(tenant, employee, "my_shale_tasks", "CASE"), events, first.total(), first.revision());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(snapshot);
    }

    public record Lane(long caseId, boolean pinned, boolean collapsed) {}

    @PostMapping("/lane")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void lane(@RequestBody Lane lane) {
        var p = state.requirePrincipal();
        if (lane.caseId() <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        lanes.upsertLanePreference(p.shaleClientId(), p.userId(), "my_shale_tasks", "CASE",
                Long.toString(lane.caseId()), lane.pinned(), null, lane.collapsed(), p.userId());
    }
}
