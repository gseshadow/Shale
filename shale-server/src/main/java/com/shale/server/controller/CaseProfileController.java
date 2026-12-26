package com.shale.server.controller;

import com.shale.core.dto.*;
import com.shale.core.model.CaseDatePresentationPurpose;
import com.shale.core.runtime.DbSessionProvider;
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
    public ResponseEntity<CaseProfile> read(@PathVariable("id") int id,
            @RequestParam(value="tasks", defaultValue="false") boolean tasks,
            @RequestParam(value="sort", defaultValue="DUE_DATE_ASC") TaskDao.CaseTaskSort sort) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(run(id, tasks, sort, null));
    }

    @PostMapping("/{id}/overview")
    public ResponseEntity<Void> edit(@PathVariable("id") int id, @RequestBody CaseProfile.Edit change) {
        if (change == null || change.field() == null || change.version() == null) throw invalid();
        run(id, false, null, change);
        return ResponseEntity.noContent().build();
    }

    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    private static ResponseStatusException absent() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }

    static void authorize(Connection c, int id, int tenant, int actor, boolean write) throws SQLException {
        String sql = "SELECT c.Id FROM dbo.Cases c WITH (" + (write ? "UPDLOCK," : "") + """
                HOLDLOCK) JOIN dbo.Users u WITH (HOLDLOCK) ON u.ShaleClientId=c.ShaleClientId
                WHERE c.ShaleClientId=? AND c.Id=? AND u.Id=? AND ISNULL(c.IsDeleted,0)=0
                AND ISNULL(u.is_deleted,0)=0 AND ISNULL(u.IsRemoved,0)=0
                AND (u.is_admin=1 OR EXISTS(SELECT 1 FROM dbo.ActiveCaseUsers m WITH (HOLDLOCK)
                    WHERE m.CaseId=c.Id AND m.ShaleClientId=c.ShaleClientId AND m.UserId=u.Id))
                """;
        try (var q = c.prepareStatement(sql)) {
            q.setInt(1, tenant);
            q.setInt(2, id);
            q.setInt(3, actor);
            try (var r = q.executeQuery()) { if (!r.next()) throw absent(); }
        }
    }

    private CaseProfile run(int id, boolean withTasks, TaskDao.CaseTaskSort sort, CaseProfile.Edit change) {
        var p = sessions.requirePrincipal();
        int tenant = p.shaleClientId(), actor = p.userId();
        if (id <= 0) throw absent();
        try (var c = db.requireConnection()) {
            c.setAutoCommit(false);
            try {
                authorize(c, id, tenant, actor, change != null);
                DbSessionProvider local = () -> TaskEditorController.borrowed(c);
                var cases = new CaseDao(local);
                var detail = cases.getDetail(id);
                var overview = cases.getOverview(id);
                if (detail == null || overview == null || overview.getCaseId() != id || detail.getRowVer() == null)
                    throw absent();
                String version = Base64.getEncoder().encodeToString(detail.getRowVer());
                if (change != null) {
                    if (!version.equals(change.version())) throw new ResponseStatusException(HttpStatus.CONFLICT);
                    mutate(c, cases, id, tenant, actor, overview, detail, change);
                    c.commit();
                    return null;
                }
                CaseProfile result = project(local, cases, id, tenant, actor, overview, detail, version, withTasks, sort);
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

    static <T> List<T> bounded(List<T> values) {
        if (values.size() > 1500) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        return values;
    }

    private CaseProfile project(DbSessionProvider local, CaseDao cases, int id, int tenant, int actor,
            CaseOverviewDto overview, CaseDetailDto detail, String version, boolean withTasks, TaskDao.CaseTaskSort sort) {
        var service = new CaseServiceAdapter(cases);
        var tasks = new TaskDao(local);
        var workflow = new TaskWorkflow(tasks, new UserDao(local), (type,key,scope,user,patch) -> {
            throw new IllegalStateException("Read-only task projection");
        }, new NotificationDao(local));
        var rows = withTasks ? bounded(tasks.listActiveTasksForCase(id, tenant, sort, 1501)) : List.<CaseTaskListItemDto>of();
        var members = bounded(service.listCaseTeamMemberships(tenant, actor, id));
        var parties = bounded(cases.listCaseParties(id));
        var dates = bounded(service.listCaseDatesForCase(id, tenant, actor));
        var updates = service.searchCaseUpdates(CaseUpdateQuery.newest(id, tenant, actor, "", 25));
        if (rows.stream().anyMatch(t -> t.caseId() != id || t.shaleClientId() != tenant)
                || members.stream().anyMatch(m -> m.caseId() != id)
                || parties.stream().anyMatch(m -> m.getCaseId() != id)
                || dates.stream().anyMatch(m -> m.caseId() != id)) throw absent();
        return new CaseProfile(id, tenant, actor, version, overview, detail.getIntakeTakenByUserId(),
                detail.getIntakeTakenByDisplayName(), detail.getNonEngagementLetterSent(), detail.getUpdatedAt(),
                members, parties, bounded(cases.listCaseStatusHistory(id)), bounded(cases.listStatusesForTenant(tenant)),
                bounded(cases.listPracticeAreasForTenant(tenant)), service.getCaseOverviewDateConfiguration(id, tenant, actor),
                service.resolveCaseDatePresentation(id, tenant, actor, CaseDatePresentationPurpose.CASE_OVERVIEW),
                dates, bounded(service.listCaseDateConfirmationsForCase(id, tenant, actor)),
                cases.getPrimaryCaseLink(id, tenant).orElse(null), updates.items(), updates.next()!=null,
                bounded(workflow.loadCaseTaskActivity(id,tenant)), withTasks, rows,
                tasks.listAssignedUsersForTasks(rows.stream().map(CaseTaskListItemDto::id).toList(), tenant),
                withTasks ? service.resolveCaseDatePresentation(id,tenant,actor,CaseDatePresentationPurpose.CASE_CARD) : List.of());
    }

    private void mutate(Connection c, CaseDao cases, int id, int tenant, int actor, CaseOverviewDto before,
                        CaseDetailDto detail, CaseProfile.Edit edit) throws SQLException {
        String value = edit.value();
        switch (edit.field()) {
            case NAME, NUMBER, DESCRIPTION -> {
                if (value == null || edit.field() == CaseProfile.Field.NAME && value.isBlank()) throw invalid();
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
                if (Objects.equals(status.id(),before.getPrimaryStatusId())) return;
                cases.setPrimaryStatus(id,status.id(),null);
                cases.addCaseTimelineEvent(id,tenant,CaseDao.CaseTimelineEventTypes.STATUS_CHANGED,
                        actor,"Status changed","from " + before.getCaseStatus() + " to " + status.name());
            }
            case PRACTICE -> {
                var area = cases.listPracticeAreasForTenant(tenant).stream()
                        .filter(r -> Objects.equals(r.id(),edit.selection()))
                        .findFirst().orElseThrow(CaseProfileController::invalid);
                if (Objects.equals(area.id(),before.getPracticeAreaId())) return;
                cases.setPracticeArea(id,tenant,area.id());
                cases.addCaseTimelineEvent(id,tenant,CaseDao.CaseTimelineEventTypes.PRACTICE_AREA_CHANGED,
                        actor,"Practice area changed","from " + before.getPracticeArea() + " to " + area.name());
            }
        }
        new EntityActionAuditDao().append(c, new EntityActionAuditEvent(0,tenant,actor,EntityType.CASE,id,
                Action.UPDATED,java.time.Instant.now(),null,null,null,"CASE_PROFILE",Map.of()));
    }
}
