package com.shale.contracts;

import com.shale.core.model.CalendarFeedItem;
import java.time.LocalDateTime;
import java.util.List;

public interface CalendarFeedRecords {
    public record CalendarTaskCardRow(long taskId, Integer caseId, String caseName, String caseResponsibleAttorney, String caseResponsibleAttorneyColor, Boolean caseNonEngagementLetterSent, String title, String description, LocalDateTime dueAt, LocalDateTime completedAt, String createdByDisplayName, String priorityColorHex) {}

    List<CalendarTaskCardRow> listTaskCardRows(int shaleClientId, List<Integer> taskIds);

    List<CalendarFeedItem> listCalendarFeed(int shaleClientId, LocalDateTime startInclusive, LocalDateTime endExclusive);

    List<CalendarFeedItem> listCalendarFeedForUserSchedule(int shaleClientId, LocalDateTime startInclusive, LocalDateTime endExclusive, int viewedUserId);

    List<CalendarFeedItem> listCalendarFeedForCase(int shaleClientId, LocalDateTime startInclusive, LocalDateTime endExclusive, int caseId);
}
