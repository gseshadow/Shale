package com.shale.server.controller;

import com.shale.contracts.AuditLogRecords.AuditLogEntryRow;
import com.shale.contracts.Reporting;
import com.shale.contracts.Reporting.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReportingControllerTest {
    @Test void onlyTenantStatusesAndSingleDrillDown() {
        var allowed = Set.of(1, 2);
        for (var op : List.of(Operation.DETAILS, Operation.SUMMARY, Operation.EXPORT)) {
            for (var ids : List.of(List.<Integer>of(), List.of(3), List.of(1, 1)))
                assertThrows(IllegalArgumentException.class, () ->
                        ReportingController.validate(new ReportQuery(op, null, null, ids), allowed));
            ReportingController.validate(new ReportQuery(op, null, null, List.of(1)), allowed);
        }
        assertThrows(IllegalArgumentException.class, () -> ReportingController.validate(
                new ReportQuery(Operation.DETAILS, null, null, List.of(1, 2)), allowed));
        ReportingController.validate(new ReportQuery(Operation.EXPORT, null, null, List.of(2, 1)), allowed);
    }

    @Test void noRawValuesInAuditProjection() {
        Map.of("action=READ;screen=Reports.Export","READ","old=null;new=test","CREATE",
                "old=test;new=null","DELETE","old=test;new=changed","UPDATE","unknown","")
                .forEach((text, action) -> assertEquals(action, Reporting.action(new AuditLogEntryRow(
                        null, 1, 1, null, "Field", "4", text, null, null, null))));
    }
}
