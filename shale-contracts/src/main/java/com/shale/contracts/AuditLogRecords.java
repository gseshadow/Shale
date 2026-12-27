package com.shale.contracts;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public interface AuditLogRecords {
    public record AuditLogEntryRow(
            LocalDateTime entryDate,
            Integer userId,
            Integer objectTypeId,
            Long objectId,
            String fieldName,
            String fieldCode,
            String stringValue,
            LocalDate dateValue,
            Boolean booleanValue,
            Integer intValue) {
    }

    List<AuditLogEntryRow> listAuditLogEntries(
            Integer shaleClientId,
            Integer userId,
            Long objectId,
            String fieldName,
            Integer objectTypeId,
            LocalDate startDate,
            LocalDate endDateInclusive);

    List<AuditLogEntryRow> listAuditLogEntries(
            Integer shaleClientId,
            Integer userId,
            Long objectId,
            String fieldName,
            Integer objectTypeId,
            LocalDate startDate,
            LocalDate endDateInclusive,
            int limit);

    void appendPhiWriteAudit(
            Integer userId,
            Integer objectTypeId,
            Long objectId,
            String fieldName,
            Integer fieldCode,
            String stringValue,
            LocalDate dateValue);
}
