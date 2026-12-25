package com.shale.data.dao;

import com.shale.core.dto.*;
import java.time.*;
import java.util.*;

/** One employee's My Shale projection. No bearer or database configuration. */
public record DashboardSnapshot(int tenant, int employee, boolean created, boolean descending, boolean completed,
        List<CaseTaskListItemDto> tasks, List<TaskDao.TaskAssignedTaskUserRow> assignees,
        List<TaskPriorityOptionDto> priorities, List<TaskStatusOptionDto> statuses,
        List<CaseSummaryDao.CaseBoardRow> cases, List<CaseDao.StatusRow> caseStatuses,
        Map<Long,List<SelectedCaseDateOccurrenceDto>> dates, List<RecentCaseUpdateActivityDto> updates,
        Set<String> pinned, Set<String> collapsed, List<Event> events) {
    public record Event(String title, LocalDateTime startsAt, boolean allDay) {}
}
