package com.shale.contracts;

import com.shale.core.model.CalendarEvent;
import java.time.LocalDateTime;
import java.util.List;

public interface CalendarEventRecords {
    public record GlobalSearchCalendarEventRow(Integer calendarEventId, int shaleClientId, Integer caseId, String caseName, String title, String description, String location, LocalDateTime startsAt, LocalDateTime endsAt) { }

    Integer create(CalendarEvent event);

    void update(CalendarEvent event);

    List<CalendarEvent> listByDateRange(int shaleClientId, LocalDateTime startsAt, LocalDateTime endsAt);

    List<GlobalSearchCalendarEventRow> searchCalendarEvents(int shaleClientId, String query);

    CalendarEvent getById(int calendarEventId, int shaleClientId);

    void deleteCalendarEvent(int calendarEventId, int shaleClientId);
}
