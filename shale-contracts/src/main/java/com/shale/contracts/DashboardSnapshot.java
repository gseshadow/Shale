package com.shale.contracts;

import com.shale.core.dto.*;
import java.time.*;
import java.util.*;

/** One employee's My Shale projection. No bearer or database configuration. */
public record DashboardSnapshot(int tenant, int employee, boolean created, boolean descending, boolean completed,
        List<CaseTaskListItemDto> tasks, List<TaskRecords.TaskAssignedTaskUserRow> assignees,
        List<TaskPriorityOptionDto> priorities, List<TaskStatusOptionDto> statuses,
        List<CaseSummaryRecords.CaseBoardRow> cases, List<CaseRecords.StatusRow> caseStatuses,
        Map<Long,List<SelectedCaseDateOccurrenceDto>> dates, List<RecentCaseUpdateActivityDto> updates,
        Set<String> pinned, Set<String> collapsed, List<Event> events, int taskCount, String revision) {
    public record Page(int tenant, int employee, int offset, int total, List<CaseTaskListItemDto> tasks,
            List<TaskRecords.TaskAssignedTaskUserRow> assignees, Map<Long,List<SelectedCaseDateOccurrenceDto>> dates, String revision) {}

    public DashboardSnapshot append(Page page) {
        if (revision == null || !revision.equals(page.revision) || page.tenant != tenant || page.employee != employee || page.offset != tasks.size()
                || page.total != taskCount || page.tasks.isEmpty() || page.tasks.size() > 500
                || page.tasks.size() + tasks.size() > taskCount) throw new IllegalArgumentException();
        var joined = new ArrayList<>(tasks);
        joined.addAll(page.tasks);
        var ids = new HashSet<Long>();
        for (var row : joined) if (row.shaleClientId() != tenant || !ids.add(row.id())) throw new IllegalArgumentException();
        var people = new ArrayList<>(assignees);
        people.addAll(page.assignees);
        // The DAO orders by task ID then primary flag and employee name. Keep within-task order stable.
        people.sort(Comparator.comparingLong(TaskRecords.TaskAssignedTaskUserRow::taskId));
        var allDates = new HashMap<>(dates);
        allDates.putAll(page.dates);
        return new DashboardSnapshot(tenant, employee, created, descending, completed,
                List.copyOf(joined), List.copyOf(people), priorities, statuses, cases, caseStatuses,
                Map.copyOf(allDates), updates, pinned, collapsed, events, taskCount, revision);
    }

    public record Event(String title, LocalDateTime startsAt, boolean allDay) {}
}
