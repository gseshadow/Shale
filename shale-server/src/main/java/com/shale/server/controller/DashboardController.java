package com.shale.server.controller;

import com.shale.core.dto.CaseTaskListItemDto;
import com.shale.core.runtime.DbSessionProvider;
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
    public static <T> List<T> bounded(List<T> rows) {
        if (rows.size() > LIMIT) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        return rows;
    }

    @GetMapping
    public ResponseEntity<DashboardSnapshot> dashboard(@RequestParam("today") LocalDate today,
            @RequestParam("created") boolean created, @RequestParam("descending") boolean descending,
            @RequestParam("completed") boolean completed) {
        var principal = state.requirePrincipal();
        int tenant = principal.shaleClientId(), employee = principal.userId();
        var sort = descending ? TaskDao.MyTaskSort.DUE_DATE_DESC : TaskDao.MyTaskSort.DUE_DATE_ASC;
        var rows = bounded(created
                ? tasks.listTasksCreatedByUserForBoard(tenant, employee, sort, completed, LIMIT + 1)
                : tasks.listActiveTasksAssignedToUser(tenant, employee, sort, completed, LIMIT + 1));
        var board = bounded(summaries.listActiveAssignedBoard(tenant, employee, LIMIT + 1));
        var ids = Stream.concat(rows.stream().map(CaseTaskListItemDto::caseId),
                board.stream().map(r -> r.summary().caseId())).filter(id -> id > 0).distinct().toList();
        var events = bounded(calendar.dashboardSchedule(tenant, today.atStartOfDay(),
                today.plusDays(31).atStartOfDay(), employee, LIMIT + 1)).stream()
                .filter(e -> e.key().startsWith("EVENT:") && e.startsAt() != null)
                .map(e -> new DashboardSnapshot.Event(e.title(), e.startsAt(), e.allDay())).toList();
        var snapshot = new DashboardSnapshot(tenant, employee, created, descending, completed, rows,
                rows.isEmpty() ? List.of() : tasks.listAssignedUsersForTasks(rows.stream().map(CaseTaskListItemDto::id).toList(), tenant),
                bounded(tasks.listActivePriorities(tenant)), bounded(tasks.listActiveTaskStatuses(tenant)),
                board, bounded(cases.listStatusesForTenant(tenant)), summaries.resolveCardDates(ids, tenant, employee),
                board.isEmpty() ? List.of() : cases.listRecentCaseUpdatesForAssignedCases(employee, tenant, 10),
                lanes.listPinnedLaneKeys(tenant, employee, "my_shale_tasks", "CASE"),
                lanes.listCollapsedLaneKeys(tenant, employee, "my_shale_tasks", "CASE"), events);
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
