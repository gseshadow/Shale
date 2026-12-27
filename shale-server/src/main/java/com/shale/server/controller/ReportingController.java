package com.shale.server.controller;

import com.shale.contracts.*;

import com.shale.data.dao.*;
import com.shale.contracts.Reporting.*;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/workspace/directory/report")
public final class ReportingController {
    private final DirectoryController directory;

    public ReportingController(DirectoryController directory) {
        this.directory = directory;
    }

    @PostMapping("/cases")
    public ResponseEntity<ReportResult> cases(@RequestBody ReportQuery q) {
        return directory.run(u -> {
            var available = new CaseDao(u.local).listCaseStatuses(u.tenant, true);
            if (q.operation() == Operation.STATUSES)
                return new ReportResult(available, List.of(), List.of());
            var allowed = new HashSet<Integer>();
            available.forEach(status -> allowed.add(status.id()));
            validate(q, allowed);
            if (q.operation() == Operation.SUMMARY)
                return new ReportResult(List.of(), u.cases.listActiveStatusReport(
                        u.tenant, q.start(), q.end(), q.statuses()), List.of());

            var details = new ArrayList<ReportDetail>();
            for (int status : q.statuses())
                for (var row : u.cases.listActiveStatusReportCases(u.tenant, status, q.start(), q.end()))
                    details.add(new ReportDetail(status, row.toDetailRow()));
            if (q.operation() == Operation.EXPORT)
                new AuditLogDao(u.local).appendPhiWriteAudit(u.actor, 1, null, "Case.Report.Export", 4,
                        "action=READ;screen=Reports.Export", null);
            return new ReportResult(List.of(), List.of(), details);
        });
    }

    static void validate(ReportQuery q, Set<Integer> allowed) {
        if (q.operation() == null || q.statuses() == null || q.statuses().isEmpty()
                || q.statuses().size() > allowed.size() || !allowed.containsAll(q.statuses())
                || new HashSet<>(q.statuses()).size() != q.statuses().size()
                || (q.operation() == Operation.DETAILS && q.statuses().size() != 1))
            throw new IllegalArgumentException();
    }

    @PostMapping("/history")
    public ResponseEntity<History> history(@RequestBody Filters f) {
        return directory.run(u -> {
            if (!u.admin) throw new SecurityException();
            if (f.mode() == null) throw new IllegalArgumentException();
            var fields = new ArrayList<Field>();
            if (f.mode() != ReportMode.ENTITY_ACTIVITY) {
                var names = new HashMap<Integer,String>();
                for (var user : new UserDao(u.local).listUsersForTenant(u.tenant))
                    if (user.displayName() != null && !user.displayName().isBlank())
                        names.put(user.id(), user.displayName().trim());
                for (var row : new AuditLogDao(u.local).listAuditLogEntries(u.tenant, f.userId(),
                        f.objectId(), f.fieldName(), f.objectTypeId(), f.start(), f.end(), 500))
                    fields.add(new Field(row.entryDate(), row.userId(), names.get(row.userId()),
                            row.objectTypeId(), row.objectId(), row.fieldName(), Reporting.action(row)));
            }
            return new History(fields, f.mode() == ReportMode.PHI_AUDIT ? List.of() :
                    new EntityActionAuditDao().listViewerRows(u.local, u.tenant, f.userId(), f.start(), f.end(), 500));
        });
    }
}
