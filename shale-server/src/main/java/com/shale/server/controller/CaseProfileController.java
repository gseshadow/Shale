package com.shale.server.controller;

import com.shale.contracts.*;

import com.shale.core.dto.*;
import com.shale.core.model.CaseDatePresentationPurpose;
import com.shale.data.runtime.DbSessionProvider;
import com.shale.data.dao.*;
import com.shale.data.dao.EntityActionAuditEvent.*;
import com.shale.data.service.adapter.CaseServiceAdapter;
import com.shale.server.runtime.*;
import java.sql.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/workspace/cases")
public final class CaseProfileController {
    private final ServerRuntimeSessionState sessions;
    private final DbSessionProvider db;

    public CaseProfileController(ServerRuntimeSessionState sessions, DbSessionProvider db) {
        this.sessions = sessions;
        this.db = db;
    }

    @GetMapping("/{id}")
    public ResponseEntity<CaseProfile> read(@PathVariable("id") int id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(run(id, null));
    }

    @GetMapping("/{id}/tasks")
    public ResponseEntity<CaseProfile.TaskPage> tasks(@PathVariable("id") int id,
            @RequestParam(value="sort", defaultValue="DUE_DATE_ASC") TaskDao.CaseTaskSort sort,
            @RequestParam(value="offset", defaultValue="0") int offset,
            @RequestParam(value="completed", defaultValue="false") boolean completed) {
        if (offset < 0 || offset % 32 != 0) throw invalid();
        var p = sessions.requirePrincipal();
        int tenant = p.shaleClientId(), actor = p.userId();
        try (var c = db.requireConnection()) {
            c.setAutoCommit(false);
            try {
                if (!authorize(c, id, tenant, actor, false)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
                DbSessionProvider local = () -> TaskEditorController.borrowed(c);
                var dao = new TaskDao(local);
                int total, incomplete;
                try (var q = c.prepareStatement("""
                        SELECT COUNT(*), COUNT(*) - COUNT(CompletedAt)
                        FROM dbo.Tasks WITH (HOLDLOCK)
                        WHERE ShaleClientId=? AND CaseId=? AND ISNULL(IsDeleted,0)=0
                        """)) {
                    q.setInt(1, tenant);
                    q.setInt(2, id);
                    try (var r = q.executeQuery()) {
                        r.next();
                        total = r.getInt(1);
                        incomplete = r.getInt(2);
                    }
                }
                int start = Math.min(offset, Math.max(0, (completed ? total : incomplete) - 1) / 32 * 32);
                var rows = dao.listActiveTasksForCase(id, tenant, sort, start, completed);
                if (rows.stream().anyMatch(t -> t.caseId() != id || t.shaleClientId() != tenant)) throw absent();
                var workflow = new TaskWorkflow(dao, new UserDao(local), (type,key,scope,user,patch) -> {
                    throw new IllegalStateException("Read-only task projection");
                }, new NotificationDao(local));
                var service = new CaseServiceAdapter(new CaseDao(local));
                var page = new CaseProfile.TaskPage(id, tenant, actor, start, total, incomplete,
                        workflow.loadCaseTaskActivity(id, tenant, 50), rows,
                        dao.listAssignedUsersForTasks(rows.stream().map(CaseTaskListItemDto::id).toList(), tenant),
                        service.resolveCaseDatePresentation(id,tenant,actor,CaseDatePresentationPurpose.CASE_CARD));
                new AuditLogDao(local).appendPhiWriteAudit(actor, 1, (long) id, "Case.Tasks.Read", 4,
                        "action=READ;screen=Case.Tasks", null);
                c.commit();
                return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(page);
            } catch (Exception failure) {
                c.rollback();
                throw failure;
            }
        } catch (SQLException failure) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @GetMapping("/{id}/sections")
    public ResponseEntity<CaseProfile.Section> section(@PathVariable("id") int id,
            @RequestParam("section") CaseProfile.Part section, @RequestParam("offset") int offset) {
        if (offset < 0 || offset % 40 != 0) throw invalid();
        var principal = sessions.requirePrincipal();
        int tenant = principal.shaleClientId(), actor = principal.userId();
        try (var c = db.requireConnection()) {
            c.setAutoCommit(false);
            try {
                c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
                authorize(c, id, tenant, actor, false);
                var result = CaseSectionReader.read(c, tenant, id, section, offset);
                new AuditLogDao(() -> TaskEditorController.borrowed(c)).appendPhiWriteAudit(actor, 1, (long) id,
                        "Case.Overview.Read", 4, "action=READ;screen=Case.Overview", null);
                c.commit();
                return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
            } catch (Exception failure) {
                c.rollback();
                throw failure;
            }
        } catch (SQLException failure) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @PostMapping("/{id}/date-confirmations")
    public ResponseEntity<Void> confirm(@PathVariable("id") int id, @RequestBody CaseProfile.Confirmation input) {
        if (id <= 0 || input == null || input.date() <= 0 || input.requirement() <= 0 || input.revision() <= 0
                || input.dateVersion() == null || input.requirementVersion() == null) throw invalid();
        var principal = sessions.requirePrincipal();
        try {
            var dates = new FieldConfirmationDao(db);
            dates.confirmCaseDate(new com.shale.core.service.CaseServicePort.ConfirmCaseDateCommand(
                    principal.shaleClientId(), principal.userId(), id, input.date(), input.requirement(), input.revision(),
                    Base64.getDecoder().decode(input.dateVersion()), Base64.getDecoder().decode(input.requirementVersion())),
                    connection -> sessions.fenceDesktopWrite(connection, principal));
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException denied) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        } catch (IllegalStateException failure) {
            throw new ResponseStatusException(failure.getCause() == null ? HttpStatus.CONFLICT : HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @PostMapping("/{id}/overview")
    public ResponseEntity<Void> edit(@PathVariable("id") int id, @RequestBody CaseProfile.Edit change) {
        if (change == null || change.field() == null || change.version() == null) throw invalid();
        run(id, change);
        return ResponseEntity.noContent().build();
    }

    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    private static ResponseStatusException absent() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }

    static boolean authorize(Connection c, int id, int tenant, int actor, boolean write) throws SQLException {
        String sql = """
                SELECT CASE WHEN u.is_admin=1 OR EXISTS(
                    SELECT 1 FROM dbo.ActiveCaseUsers m WITH (HOLDLOCK)
                    WHERE m.CaseId=c.Id AND m.ShaleClientId=c.ShaleClientId AND m.UserId=u.Id)
                    THEN 1 ELSE 0 END
                FROM dbo.Cases c WITH (%s

                HOLDLOCK) JOIN dbo.Users u WITH (HOLDLOCK) ON u.ShaleClientId=c.ShaleClientId
                WHERE c.ShaleClientId=? AND c.Id=? AND u.Id=? AND ISNULL(c.IsDeleted,0)=0
                AND ISNULL(u.is_deleted,0)=0 AND ISNULL(u.IsRemoved,0)=0
                """.formatted(write ? "UPDLOCK," : "");
        try (var q = c.prepareStatement(sql)) {
            q.setInt(1, tenant);
            q.setInt(2, id);
            q.setInt(3, actor);
            try (var r = q.executeQuery()) {
                if (!r.next()) throw absent();
                return r.getBoolean(1);
            }
        }
    }

    private CaseProfile run(int id, CaseProfile.Edit change) {
        var p = sessions.requirePrincipal();
        int tenant = p.shaleClientId(), actor = p.userId();
        if (id <= 0) throw absent();
        try (var c = db.requireConnection()) {
            c.setAutoCommit(false);
            try {
                boolean memberOrAdmin = authorize(c, id, tenant, actor, change != null);
                boolean canEdit = UserDao.mayEditOverview(c, tenant, actor);
                if (change != null && !canEdit) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
                DbSessionProvider local = () -> TaskEditorController.borrowed(c);
                var cases = new CaseDao(local);
                var excluded = change == null ? oversized(c, id, tenant) : List.<String>of();
                var detail = cases.profileFields(c, id);
                var overview = cases.getOverview(id, change == null && !excluded.contains("team"),
                        change == null && !excluded.contains("parties"));
                if (detail == null || overview == null || overview.getCaseId() != id || detail.getRowVer() == null)
                    throw absent();
                String version = Base64.getEncoder().encodeToString(detail.getRowVer());
                if (change != null) {
                    if (!version.equals(change.version())) throw new ResponseStatusException(HttpStatus.CONFLICT);
                    mutate(c, cases, id, tenant, actor, overview, detail, change);
                    sessions.fenceDesktopWrite(c, p);
                    c.commit();
                    return null;
                }
                CaseProfile result = project(local, cases, id, tenant, actor, overview, detail, version, excluded, memberOrAdmin, canEdit);
                new AuditLogDao(local).appendPhiWriteAudit(actor, 1, (long) id, "Case.Overview.Read", 4,
                        "action=READ;screen=Case.Overview", null);
                c.commit();
                return result;
            } catch (Exception ex) {
                c.rollback();
                throw ex;
            }
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // Count before invoking legacy loaders, including the nested contacts and team in getOverview.
    private static List<String> oversized(Connection c, int id, int tenant) throws SQLException {
        try (var q = c.prepareStatement("""
                SELECT (SELECT COUNT_BIG(*) FROM dbo.ActiveCaseUsers WHERE CaseId=? AND ShaleClientId=?),
                       (SELECT COUNT_BIG(*) FROM dbo.ActiveCaseParties WHERE CaseId=?),
                       (SELECT COUNT_BIG(*) FROM dbo.CaseDates WHERE CaseId=? AND ShaleClientId=? AND IsDeleted=0),
                       (SELECT COUNT_BIG(*) FROM dbo.CaseStatuses WHERE CaseId=?),
                       (SELECT COUNT_BIG(*) FROM dbo.Statuses WHERE ShaleClientId=?),
                       (SELECT COUNT_BIG(*) FROM dbo.PracticeAreas WHERE ShaleClientId=?)
                """)) {
            int i = 0;
            for (int value : new int[]{id,tenant,id,id,tenant,id,tenant,tenant}) q.setInt(++i, value);
            try (var rows = q.executeQuery()) {
                if (!rows.next()) throw absent();
                var result = new ArrayList<String>();
                i = 0;
                for (String label : List.of("team","parties","dates","history","statuses","practice areas"))
                    if (rows.getLong(++i) > 1500) result.add(label);
                return List.copyOf(result);
            }
        }
    }

    static <T> List<T> bounded(List<T> values) {
        if (values.size() > 1500) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        return values;
    }

    private CaseProfile project(DbSessionProvider local, CaseDao cases, int id, int tenant, int actor,
            CaseOverviewDto overview, CaseDetailDto detail, String version, List<String> excluded, boolean memberOrAdmin, boolean canEdit) {
        var service = new CaseServiceAdapter(cases);
        List<CaseTeamMembershipDto> members = excluded.contains("team") ? List.of() : bounded(service.listCaseTeamMemberships(tenant, actor, id));
        List<CasePartyDto> parties = excluded.contains("parties") ? List.of() : bounded(cases.listCaseParties(id));
        List<CaseDateDto> dates = excluded.contains("dates") ? List.of() : bounded(service.listCaseDatesForCase(id, tenant, actor));
        var updates = service.searchCaseUpdates(CaseUpdateQuery.newest(id, tenant, actor, "", 25));
        if (members.stream().anyMatch(m -> m.caseId() != id)
                || parties.stream().anyMatch(m -> m.getCaseId() != id)
                || dates.stream().anyMatch(m -> m.caseId() != id)) throw absent();
        var confirmations = excluded.contains("dates") ? List.<CaseDateConfirmationDto>of()
                : bounded(service.listCaseDateConfirmationsForCase(id, tenant, actor));
        var names = new HashMap<Integer,String>();
        var eligible = new HashSet<Integer>();
        var required = confirmations.stream().map(CaseDateConfirmationDto::requiredFirmWideRoleDefinitionId)
                .filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        if (!required.isEmpty()) {
            for (var role : service.listConfirmationRoles(tenant, actor)) {
                if (!required.contains(role.id())) continue;
                names.put(role.id(), role.name());
                if (service.currentActorHasConfirmationRole(tenant, actor, role.id())) eligible.add(role.id());
            }
        }
        return new CaseProfile(id, tenant, actor, version, overview, detail.getIntakeTakenByUserId(),
                detail.getIntakeTakenByDisplayName(), detail.getNonEngagementLetterSent(), detail.getUpdatedAt(),
                members, parties, excluded.contains("history") ? List.of() : bounded(cases.listCaseStatusHistory(id)), excluded.contains("statuses") ? List.of() : bounded(cases.listStatusesForTenant(tenant)),
                excluded.contains("practice areas") ? List.of() : bounded(cases.listPracticeAreasForTenant(tenant)), service.getCaseOverviewDateConfiguration(id, tenant, actor),
                excluded.contains("dates") ? List.of() : service.resolveCaseDatePresentation(id, tenant, actor, CaseDatePresentationPurpose.CASE_OVERVIEW),
                dates, confirmations,
                cases.getPrimaryCaseLink(id, tenant).orElse(null), updates.items(), updates.next()!=null, excluded, memberOrAdmin, canEdit, names, eligible);
    }

    private void mutate(Connection c, CaseDao cases, int id, int tenant, int actor, CaseOverviewDto before,
                        CaseDetailDto detail, CaseProfile.Edit edit) throws SQLException {
        String value = edit.value();
        if (edit.field() != CaseProfile.Field.DESCRIPTION && value != null) value = value.trim();
        switch (edit.field()) {
            case NAME, NUMBER, DESCRIPTION -> {
                if (value == null || edit.field() == CaseProfile.Field.NAME && value.isBlank()) throw invalid();
                String current = switch (edit.field()) {
                    case NAME -> detail.getCaseName();
                    case NUMBER -> detail.getCaseNumber();
                    default -> detail.getDescription();
                };
                if (Objects.equals(current, value)) throw new ResponseStatusException(HttpStatus.CONFLICT);
                cases.updateCaseNonDate(c, id, tenant,
                        edit.field() == CaseProfile.Field.NAME ? value.trim() : detail.getCaseName(),
                        edit.field() == CaseProfile.Field.NUMBER ? value.trim() : detail.getCaseNumber(),
                        edit.field() == CaseProfile.Field.DESCRIPTION ? value : detail.getDescription(),
                        detail.getSummary(), detail.getRowVer(), actor);
            }
            case STATUS -> {
                var status = cases.listStatusesForTenant(tenant).stream()
                        .filter(r -> r.active() && !r.deleted() && Objects.equals(r.id(),edit.selection()))
                        .findFirst().orElseThrow(CaseProfileController::invalid);
                if (Objects.equals(status.id(),before.getPrimaryStatusId())) throw new ResponseStatusException(HttpStatus.CONFLICT);
                cases.setPrimaryStatus(id,status.id(),null);
                cases.addCaseTimelineEvent(id,tenant,CaseDao.CaseTimelineEventTypes.STATUS_CHANGED,
                        actor,"Status changed","from " + before.getCaseStatus() + " to " + status.name());
            }
            case PRACTICE -> {
                var area = cases.listPracticeAreasForTenant(tenant).stream()
                        .filter(r -> Objects.equals(r.id(),edit.selection()))
                        .findFirst().orElseThrow(CaseProfileController::invalid);
                if (Objects.equals(area.id(),before.getPracticeAreaId())) throw new ResponseStatusException(HttpStatus.CONFLICT);
                cases.setPracticeArea(id,tenant,area.id());
                cases.addCaseTimelineEvent(id,tenant,CaseDao.CaseTimelineEventTypes.PRACTICE_AREA_CHANGED,
                        actor,"Practice area changed","from " + before.getPracticeArea() + " to " + area.name());
            }
        }
        var after = cases.getOverview(id, false, false);
        boolean persisted = after != null && switch (edit.field()) {
            case NAME -> Objects.equals(after.getCaseName(), value);
            case NUMBER -> Objects.equals(after.getCaseNumber(), value);
            case DESCRIPTION -> Objects.equals(after.getDescription(), value);
            case STATUS -> Objects.equals(after.getPrimaryStatusId(), edit.selection());
            case PRACTICE -> Objects.equals(after.getPracticeAreaId(), edit.selection());
        };
        if (!persisted || Arrays.equals(detail.getRowVer(), cases.profileFields(c, id).getRowVer()))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        new EntityActionAuditDao().append(c, new EntityActionAuditEvent(0,tenant,actor,EntityType.CASE,id,
                Action.UPDATED,java.time.Instant.now(),null,null,null,"CASE_PROFILE",Map.of()));
    }
}
