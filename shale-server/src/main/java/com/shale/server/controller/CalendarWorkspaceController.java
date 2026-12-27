package com.shale.server.controller;

import com.shale.core.dto.*;
import com.shale.core.model.*;
import com.shale.core.service.CaseServicePort.*;
import com.shale.data.dao.*;
import com.shale.data.dao.CalendarWorkspace.*;
import com.shale.data.dao.Directory.Receipt;
import com.shale.data.service.adapter.CaseServiceAdapter;
import com.shale.server.controller.DirectoryController.Unit;
import java.sql.SQLException;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/workspace/directory/calendar")
public final class CalendarWorkspaceController {
    private final DirectoryController directory;

    public CalendarWorkspaceController(DirectoryController directory) {
        this.directory=directory;
    }

    private static CaseServiceAdapter dates(Unit u) {
        return new CaseServiceAdapter(new CaseDao(u.local));
    }

    private static void authorize(Unit u,long id) throws SQLException {
        if(id<=0 || id>Integer.MAX_VALUE) throw new IllegalArgumentException();
        CaseProfileController.authorize(u.c,(int)id,u.tenant,u.actor,false);
    }

    @PostMapping("/feed")
    public ResponseEntity<Rows<CalendarFeedItem>> feed(@RequestBody Range q) {
        return directory.run(u -> {
            if(q.start()==null || q.end()==null || !q.start().isBefore(q.end()) ||
                    q.start().plusYears(5).isBefore(q.end())) throw new IllegalArgumentException();
            var dao=new CalendarFeedDao(u.local);
            if(q.caseId()!=null) {
                authorize(u,q.caseId());
                new AuditLogDao(u.local).appendPhiWriteAudit(u.actor,1,q.caseId().longValue(),
                    "Case.Calendar.Read",4,"action=READ;screen=Case.Calendar",null);
                return new Rows<>(dao.listCalendarFeedForCase(u.tenant,q.start(),q.end(),q.caseId()));
            }
            if(q.employee()!=null) return new Rows<>(dao.listCalendarFeedForUserSchedule(
                    u.tenant,q.start(),q.end(),q.employee()));
            return new Rows<>(dao.listCalendarFeed(u.tenant,q.start(),q.end()));
        });
    }

    @GetMapping("/employees")
    public ResponseEntity<Rows<TaskWorkflow.AssignableUserOption>> employees() {
        return directory.run(u -> new Rows<>(new UserDao(u.local).listUsersForTenant(u.tenant).stream()
            .map(r->new TaskWorkflow.AssignableUserOption(r.id(),r.displayName(),r.color())).toList()));
    }

    @GetMapping("/cases")
    public ResponseEntity<Rows<CaseSummaryDao.CalendarCaseRow>> cases() {
        return directory.run(u -> new Rows<>(new CaseSummaryDao(u.local).listActiveForCalendar(u.tenant)));
    }

    @GetMapping("/case/{id}")
    public ResponseEntity<CaseSummaryDao.CalendarCaseRow> caseRow(@PathVariable("id") long id) {
        return directory.run(u -> {
            authorize(u,id);
            return new CaseSummaryDao(u.local).findActiveForCalendar(u.tenant,id);
        });
    }

    @GetMapping("/task/{id}")
    public ResponseEntity<Rows<CalendarFeedDao.CalendarTaskCardRow>> task(@PathVariable("id") int id) {
        return directory.run(u -> new Rows<>(new CalendarFeedDao(u.local).listTaskCardRows(u.tenant,List.of(id))));
    }

    @GetMapping("/types")
    public ResponseEntity<Rows<CalendarEventType>> types() {
        return directory.run(u -> new Rows<>(new CalendarEventTypeDao(u.local).listEffectiveEventTypes(u.tenant)
                .stream().filter(CalendarWorkspaceController::isSelectableManualType).toList()));
    }

    static boolean isSelectableManualType(CalendarEventType type) {
        if (type == null || !type.active()) return false;
        String key = type.systemKey() == null ? "" : type.systemKey().trim().toUpperCase();
        return !key.startsWith("PROJECTED_")
                && !"TASK_DUE_DATE".equals(key)
                && !"TASK_DUE".equals(key)
                && !"CASE_DEADLINE".equals(key)
                && !"STATUTE_OF_LIMITATIONS".equals(key)
                && !"TORT_NOTICE_DEADLINE".equals(key)
                && !"DISCOVERY_DEADLINE".equals(key)
                && !"CASE_DATE".equals(key);
    }

    private static Event event(Unit u,int id) throws SQLException {
        byte[] version;
        try(var p=u.c.prepareStatement("SELECT RowVer,CaseDateId FROM dbo.CalendarEvents WITH(UPDLOCK,HOLDLOCK) WHERE CalendarEventId=? AND ShaleClientId=?")) {
            p.setInt(1,id);
            p.setInt(2,u.tenant);
            try(var r=p.executeQuery()) {
                if(!r.next()) throw new IllegalArgumentException();
                if(r.getObject(2)!=null) throw new SecurityException();
                version=r.getBytes(1);
            }
        }
        var value=new CalendarEventDao(u.local).getById(id,u.tenant);
        if(value==null) throw new IllegalArgumentException();
        if(value.caseId()!=null) authorize(u,value.caseId());
        String source=Objects.toString(value.sourceType(),"").trim().toUpperCase(Locale.ROOT);
        if(!Set.of("MANUAL","CALENDAR_EVENT").contains(source)) throw new SecurityException();
        return new Event(value,version);
    }

    @GetMapping("/event/{id}")
    public ResponseEntity<Event> event(@PathVariable("id") int id) {
        return directory.run(u -> event(u,id));
    }

    private static CalendarEvent current(Unit u,int id,byte[] version) throws SQLException {
        var old=event(u,id);
        if(version==null || !Arrays.equals(version,old.version())) throw new IllegalStateException();
        return old.value();
    }

    @PostMapping("/save/{key}")
    public ResponseEntity<Receipt> save(@PathVariable("key") UUID key,@RequestBody Event input) {
        return directory.write(key,"calendar-save",input,false,u -> {
            CalendarEvent q=input.value();
            var old=q.calendarEventId()==null?null:current(u,q.calendarEventId(),input.version());
            if(q.caseId()!=null) authorize(u,q.caseId());
            if(q.assignedToUserId()!=null && new UserDao(u.local).listUsersForTenant(u.tenant).stream()
                    .noneMatch(r->Objects.equals(r.id(),q.assignedToUserId()))) throw new IllegalArgumentException();
            if(new CalendarEventTypeDao(u.local).listEffectiveEventTypes(u.tenant).stream()
                    .noneMatch(t->t.calendarEventTypeId()==q.calendarEventTypeId() && isSelectableManualType(t)))
                throw new IllegalArgumentException();
            var value=new CalendarEvent(q.calendarEventId(),u.tenant,q.calendarEventTypeId(),q.caseId(),
                    old==null?null:old.taskId(),q.title(),q.description(),q.startsAt(),q.endsAt(),q.allDay(),
                    old==null?"MANUAL":old.sourceType(),old==null?null:old.sourceField(),old==null?null:old.sourceId(),
                    q.assignedToUserId(),old!=null && old.completed(),old!=null && old.cancelled(),u.actor,
                    old==null?null:old.createdAt(),old==null?null:old.updatedAt());
            var dao=new CalendarEventDao(u.local);
            int id;
            if(old==null) id=dao.create(value);
            else { dao.update(value); id=old.calendarEventId(); }
            var assignee=value.assignedToUserId();
            if(assignee!=null && assignee!=u.actor && (old==null || !assignee.equals(old.assignedToUserId())))
                new NotificationDao(u.local).createCalendarEventAssignedNotification(u.tenant,assignee,
                    "Calendar event assigned","You were assigned to a calendar event.",id,u.actor,
                    "CALENDAR_EVENT_ASSIGNED","calendar-event-assigned:"+id+":"+assignee);
            return id;
        });
    }

    @PostMapping("/remove/{key}")
    public ResponseEntity<Receipt> remove(@PathVariable("key") UUID key,@RequestBody Delete q) {
        return directory.write(key,"calendar-delete",q,false,u -> {
            current(u,q.id(),q.version());
            new CalendarEventDao(u.local).deleteManualEvent(q.id(),u.tenant);
            return q.id();
        });
    }

    @GetMapping("/listConfirmationRoles")
    public ResponseEntity<Rows<ConfirmationRole>> listConfirmationRoles() {
        return directory.run(u -> {
            return new Rows<>(dates(u).listConfirmationRoles(u.tenant,u.actor));
        });
    }

    @GetMapping("/currentActorHasConfirmationRole/{filter}")
    public ResponseEntity<Flag> currentActorHasConfirmationRole(@PathVariable("filter") int filter) {
        return directory.run(u -> {
            return new Flag(dates(u).currentActorHasConfirmationRole(u.tenant,u.actor,filter));
        });
    }
    public record Flag(boolean value) {}

    @GetMapping("/listCaseDatesForCase/{id}")
    public ResponseEntity<Rows<CaseDateDto>> listCaseDatesForCase(@PathVariable("id") long id) {
        return directory.run(u -> {
            authorize(u,id);
            new AuditLogDao(u.local).appendPhiWriteAudit(u.actor,1,id,"Case.Dates.Read",4,"action=READ;screen=Case.Dates",null);
            return new Rows<>(dates(u).listCaseDatesForCase(id,u.tenant,u.actor));
        });
    }

    @GetMapping("/listDeletedCaseDatesForCase/{id}")
    public ResponseEntity<Rows<CaseDateDto>> listDeletedCaseDatesForCase(@PathVariable("id") long id) {
        return directory.run(u -> {
            authorize(u,id);
            return new Rows<>(dates(u).listDeletedCaseDatesForCase(id,u.tenant,u.actor));
        });
    }

    @GetMapping("/listCaseDateConfirmationsForCase/{id}")
    public ResponseEntity<Rows<CaseDateConfirmationDto>> listCaseDateConfirmationsForCase(@PathVariable("id") long id) {
        return directory.run(u -> {
            authorize(u,id);
            return new Rows<>(dates(u).listCaseDateConfirmationsForCase(id,u.tenant,u.actor));
        });
    }

    @GetMapping("/listEffectiveCaseDateTypes")
    public ResponseEntity<Rows<EffectiveCaseDateTypeDto>> listEffectiveCaseDateTypes() {
        return directory.run(u -> {
            return new Rows<>(dates(u).listEffectiveCaseDateTypes(u.tenant,u.actor));
        });
    }

    @GetMapping("/listCaseDateTypesForAdministration")
    public ResponseEntity<Rows<EffectiveCaseDateTypeDto>> listCaseDateTypesForAdministration() {
        return directory.run(u -> {
            if(!u.admin) throw new SecurityException();
            return new Rows<>(dates(u).listCaseDateTypesForAdministration(u.tenant,u.actor));
        });
    }

    @GetMapping("/listFieldConfirmationPolicies")
    public ResponseEntity<Rows<FieldConfirmationPolicyDto>> listFieldConfirmationPolicies() {
        return directory.run(u -> {
            if(!u.admin) throw new SecurityException();
            return new Rows<>(dates(u).listFieldConfirmationPolicies(u.tenant,u.actor));
        });
    }

    @GetMapping("/getCaseOverview/{id}")
    public ResponseEntity<CaseOverviewDto> getCaseOverview(@PathVariable("id") long id) {
        return directory.run(u -> {
            authorize(u,id);
            return new CaseDao(u.local).getOverview(id,false,false);
        });
    }

    @GetMapping("/getCaseDate/{id}")
    public ResponseEntity<CaseDateDto> getCaseDate(@PathVariable("id") long id) {
        return directory.run(u -> {
            var date=dates(u).getCaseDate(id,u.tenant,u.actor).orElseThrow(IllegalArgumentException::new);
            authorize(u,date.caseId());
            return date;
        });
    }

    @GetMapping("/getCaseDatePresentationConfiguration/{filter}")
    public ResponseEntity<CaseDatePresentationConfigurationDto> getCaseDatePresentationConfiguration(@PathVariable("filter") CaseDatePresentationPurpose filter) {
        return directory.run(u -> {
            if(!u.admin) throw new SecurityException();
            return dates(u).getCaseDatePresentationConfiguration(u.tenant,u.actor,filter);
        });
    }

    @GetMapping("/resolveCaseDatePresentation/{id}/{filter}")
    public ResponseEntity<Rows<SelectedCaseDateOccurrenceDto>> resolveCaseDatePresentation(@PathVariable("id") long id,@PathVariable("filter") CaseDatePresentationPurpose filter) {
        return directory.run(u -> {
            authorize(u,id);
            return new Rows<>(dates(u).resolveCaseDatePresentation(id,u.tenant,u.actor,filter));
        });
    }

    @PostMapping("/createCaseDate/{key}")
    public ResponseEntity<Receipt> createCaseDate(@PathVariable("key") UUID key,@RequestBody CreateCaseDateCommand q) {
        return directory.write(key,"createCaseDate",q,false,u -> {
            authorize(u,q.caseId());
            return Math.toIntExact(dates(u).createCaseDate(new CreateCaseDateCommand(
                u.tenant,u.actor,q.caseId(),q.caseDateTypeId(),
                q.title(),q.startsAt(),q.endsAt(),q.allDay(),
                q.notes())).id());
        });
    }

    @PostMapping("/updateCaseDate/{key}")
    public ResponseEntity<Receipt> updateCaseDate(@PathVariable("key") UUID key,@RequestBody UpdateCaseDateCommand q) {
        return directory.write(key,"updateCaseDate",q,false,u -> {
            authorize(u,q.caseId());
            return Math.toIntExact(dates(u).updateCaseDate(new UpdateCaseDateCommand(
                u.tenant,u.actor,q.caseId(),q.caseDateId(),
                q.caseDateTypeId(),q.title(),q.startsAt(),q.endsAt(),
                q.allDay(),q.notes(),q.expectedRowVer())).id());
        });
    }

    @PostMapping("/deleteCaseDate/{key}")
    public ResponseEntity<Receipt> deleteCaseDate(@PathVariable("key") UUID key,@RequestBody DeleteCaseDateCommand q) {
        return directory.write(key,"deleteCaseDate",q,false,u -> {
            authorize(u,q.caseId());
            dates(u).deleteCaseDate(new DeleteCaseDateCommand(
                u.tenant,u.actor,q.caseId(),q.caseDateId(),
                q.expectedRowVer()));
            return Math.toIntExact(q.caseDateId());
        });
    }

    @PostMapping("/restoreCaseDate/{key}")
    public ResponseEntity<Receipt> restoreCaseDate(@PathVariable("key") UUID key,@RequestBody RestoreCaseDateCommand q) {
        return directory.write(key,"restoreCaseDate",q,false,u -> {
            authorize(u,q.caseId());
            return Math.toIntExact(dates(u).restoreCaseDate(new RestoreCaseDateCommand(
                u.tenant,u.actor,q.caseId(),q.caseDateId(),
                q.expectedRowVer())).id());
        });
    }

    @PostMapping("/createCaseDateType/{key}")
    public ResponseEntity<Receipt> createCaseDateType(@PathVariable("key") UUID key,@RequestBody CaseDateTypeCommand q) {
        return directory.write(key,"createCaseDateType",q,true,u -> {
            return Math.toIntExact(dates(u).createCaseDateType(new CaseDateTypeCommand(
                q.id(),u.tenant,u.actor,q.systemKey(),
                q.name(),q.description(),q.calendarCategory(),q.color(),
                q.supportsTime(),q.sortOrder(),q.active(),q.expectedRowVer())).id());
        });
    }

    @PostMapping("/updateCaseDateType/{key}")
    public ResponseEntity<Receipt> updateCaseDateType(@PathVariable("key") UUID key,@RequestBody CaseDateTypeCommand q) {
        return directory.write(key,"updateCaseDateType",q,true,u -> {
            return Math.toIntExact(dates(u).updateCaseDateType(new CaseDateTypeCommand(
                q.id(),u.tenant,u.actor,q.systemKey(),
                q.name(),q.description(),q.calendarCategory(),q.color(),
                q.supportsTime(),q.sortOrder(),q.active(),q.expectedRowVer())).id());
        });
    }

    @PostMapping("/setCaseDateTypeActive/{key}")
    public ResponseEntity<Receipt> setCaseDateTypeActive(@PathVariable("key") UUID key,@RequestBody SetCaseDateTypeActiveCommand q) {
        return directory.write(key,"setCaseDateTypeActive",q,true,u -> {
            return Math.toIntExact(dates(u).setCaseDateTypeActive(new SetCaseDateTypeActiveCommand(
                u.tenant,u.actor,q.id(),q.active(),
                q.expectedRowVer())).id());
        });
    }

    @PostMapping("/resetCaseDateTypeOverride/{key}")
    public ResponseEntity<Receipt> resetCaseDateTypeOverride(@PathVariable("key") UUID key,@RequestBody ResetCaseDateTypeOverrideCommand q) {
        return directory.write(key,"resetCaseDateTypeOverride",q,true,u -> {
            dates(u).resetCaseDateTypeOverride(new ResetCaseDateTypeOverrideCommand(
                u.tenant,u.actor,q.id(),q.expectedRowVer()));
            return Math.toIntExact(q.id());
        });
    }

    @PostMapping("/setFieldConfirmationPolicy/{key}")
    public ResponseEntity<Receipt> setFieldConfirmationPolicy(@PathVariable("key") UUID key,@RequestBody SetFieldConfirmationPolicyCommand q) {
        return directory.write(key,"setFieldConfirmationPolicy",q,true,u -> {
            return Math.toIntExact(dates(u).setFieldConfirmationPolicy(new SetFieldConfirmationPolicyCommand(
                u.tenant,u.actor,q.caseDateTypeId(),q.requiresConfirmation(),
                q.requiredFirmWideRoleDefinitionId(),q.expectedPolicyId(),q.expectedPolicyRowVer())).id());
        });
    }

    @PostMapping("/replaceCaseDatePresentationConfiguration/{key}")
    public ResponseEntity<Receipt> replaceCaseDatePresentationConfiguration(@PathVariable("key") UUID key,@RequestBody ReplaceCaseDatePresentationConfigurationCommand q) {
        return directory.write(key,"replaceCaseDatePresentationConfiguration",q,true,u -> {
            new CaseDatePresentationConfigurationDao(u.local).replaceFromWorkspace(new ReplaceCaseDatePresentationConfigurationCommand(
                u.tenant,u.actor,q.purpose(),q.orderedSelectionIdentities(),
                q.expectedRowVer()));
            return u.tenant;
        });
    }
}
