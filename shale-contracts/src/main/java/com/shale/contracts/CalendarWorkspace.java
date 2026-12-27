package com.shale.contracts;

import com.shale.core.model.*;
import com.shale.core.service.CaseServicePort;
import java.time.LocalDateTime;
import java.util.List;

/** Local times and half-open windows use the existing calendar contract. */
public interface CalendarWorkspace {
    record Range(LocalDateTime start,LocalDateTime end,Integer caseId,Integer employee) {}
    record Event(CalendarEvent value,byte[] version) {}
    record Rows<T>(List<T> items) {}
    record Delete(int id,byte[] version) {}
    CaseServicePort dates();
    List<CalendarFeedItem> feed(Range range);
    List<CalendarEventType> types();
    List<TaskOperations.AssignableUserOption> employees();
    List<CaseSummaryRecords.CalendarCaseRow> cases();
    CaseSummaryRecords.CalendarCaseRow caseRow(long id);
    List<CalendarFeedRecords.CalendarTaskCardRow> tasks(int id);
    CalendarEvent event(int id);
    int create(CalendarEvent event);
    void edit(CalendarEvent event);
    void remove(int id);
}
