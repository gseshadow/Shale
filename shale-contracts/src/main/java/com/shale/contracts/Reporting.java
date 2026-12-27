package com.shale.contracts;

import com.shale.core.dto.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public interface Reporting {
    enum Operation { STATUSES, SUMMARY, DETAILS, EXPORT }
    record ReportQuery(Operation operation, LocalDate start, LocalDate end, List<Integer> statuses) {}
    record ReportDetail(int status, ReportCaseDetailRowDto row) {}
    record ReportResult(List<CaseStatusDto> statuses, List<CaseStatusReportRowDto> summary, List<ReportDetail> details) {}
    enum ReportMode { ALL, PHI_AUDIT, ENTITY_ACTIVITY }
    record Filters(ReportMode mode, Integer userId, Integer objectTypeId, Long objectId,
                   String fieldName, LocalDate start, LocalDate end) {}
    record Field(LocalDateTime date, Integer userId, String name, Integer type, Long id,
                 String field, String action) {}
    record History(List<Field> fields, List<EntityActionAuditViewerRow> events) {}

    ReportResult report(ReportQuery query);
    History history(Filters filters);

    // Only the display action crosses the API boundary. Never return old/new values.
    static String action(AuditLogRecords.AuditLogEntryRow row) {
        String text = row == null ? null : row.stringValue();
        if (text == null || text.isBlank()) return "";
        String oldValue = token(text, "old=");
        String newValue = token(text, "new=");
        if (oldValue == null || newValue == null)
            return text.toLowerCase(java.util.Locale.ROOT).contains("action=read") ? "READ" : "";
        boolean before = !"null".equalsIgnoreCase(oldValue);
        boolean after = !"null".equalsIgnoreCase(newValue);
        if (!before && after) return "CREATE";
        if (before && !after) return "DELETE";
        return before && !oldValue.equals(newValue) ? "UPDATE" : "";
    }

    private static String token(String text, String key) {
        int start = text.indexOf(key);
        if (start < 0) return null;
        start += key.length();
        int end = text.indexOf(';', start);
        return text.substring(start, end < 0 ? text.length() : end).trim();
    }
}
