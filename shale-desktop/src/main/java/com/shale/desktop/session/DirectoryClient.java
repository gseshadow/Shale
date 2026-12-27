package com.shale.desktop.session;

import com.shale.core.dto.*;
import com.shale.core.model.CalendarEvent;
import com.shale.core.model.CaseDateAggregateResult;
import com.shale.core.model.CaseDateAggregateCommand;
import com.shale.core.model.CalendarEventType;
import com.shale.core.model.CalendarFeedItem;
import com.shale.core.service.CaseServicePort.*;
import com.shale.data.dao.CaseProfile;
import com.shale.core.model.Organization;
import com.shale.core.service.*;
import com.shale.core.service.ContactServicePort.*;
import com.shale.core.service.OrganizationServicePort.*;
import com.shale.data.dao.*;
import com.shale.core.dto.*;
import com.shale.core.service.*;
import com.shale.core.service.CaseServicePort.*;
import com.shale.core.service.ContactServicePort.*;
import com.shale.core.service.OrganizationServicePort.*;
import com.shale.core.service.TaskPolicyConfigurationServicePort.*;
import com.shale.core.service.UserDictionaryServicePort.UserDictionaryWord;

import com.shale.data.dao.ConfigurationWorkspace.*;
import com.shale.data.dao.Directory.Contacts;
import com.shale.data.dao.Directory.Organizations;
import com.shale.data.dao.Directory.*;
import com.shale.ui.component.UniversalSearchPopup;
import com.shale.ui.services.ContactDetailService;
import com.shale.ui.services.SearchService;
import com.shale.ui.services.SearchService.*;
import java.util.*;
import java.util.function.*;

/** Per-document bridge. Only the fixed REST contracts below can cross the network. */
public final class DirectoryClient implements CaseActivity.Remote, ParticipantView.Remote, UniversalSearchPopup.Source, OrganizationRecords, ContactDetailService.Remote {
    private final ApiSession session;
    private final Runnable ended;
    private final BooleanSupplier current;
    private Options options;
    private volatile Person person;
    private volatile Links displayedEmployer;

    public boolean changedSinceLoad(boolean contact,int id) {
        var p=person;
        var org=firm;
        var employer=displayedEmployer;
        if(contact ? p==null || employer==null : org==null) return false;
        Revision current=request("revision/"+(contact?"contacts/":"organizations/")+id,null,Revision.class);
        if(!contact) return !Arrays.equals(org.version(),current.version());
        String name=employer.entries().isEmpty() ? null : employer.entries().get(0).name();
        return !Objects.equals(name,current.organization()) || !Objects.equals(p.detail().updatedAt(),current.updated());
    }

    private volatile Firm firm;
    private volatile Organizations organizations;
    private volatile Related related;
    private final Consumer<Boolean> paging;
    private final int offset;
    private record RequestKey(String operation,long entity) {}
    private record Pending(UUID id,byte[] fingerprint) {}
    private final Map<RequestKey,Pending> pending=new HashMap<>();

    private static RequestKey key(String route,Object value) {
        long id=switch(value) {
            case CaseServicePort.AddCaseNoteCommand add -> add.caseId();
            case CaseServicePort.UpdateCaseNoteCommand edit -> edit.id();
            case CaseServicePort.DeleteCaseUpdateCommand remove -> remove.id();
            case Remove removal -> removal.id();
            case Affiliation link -> link.id();
            case OrganizationEdit organization -> organization.id();
            case UpdateContactProfileCommand contact -> contact.contactId();
            case CreateContactProfileCommand create -> 0;
            default -> throw new IllegalArgumentException("Unsupported directory command.");
        };
        return new RequestKey(route,id);
    }

    public DirectoryClient(ApiSession session, BooleanSupplier current, Runnable ended, int page, Consumer<Boolean> paging) {
        this.session = session;
        this.current = current;
        this.ended = ended;
        this.offset = page * 100;
        this.paging = paging;
    }

    private final Cursor listCursor=new Cursor(), choiceCursor=new Cursor(), membersCursor=new Cursor(), linksCursor=new Cursor();
    private Cursor documentCursor=new Cursor();
    private Runnable restart=()->{};

    public void continueDocument(Cursor cursor,Runnable restart) {
        this.documentCursor=cursor;
        this.restart=restart;
    }

    private <T> T request(String route,Object value,Class<T> type) {
        return request(route,value,type,null,0);
    }

    private <T> T request(String route,Object value,Class<T> type,Cursor cursor,int position) {
        if (!current.getAsBoolean()) throw new IllegalStateException("Document closed.");
        try {
            T result;
            try {
                result=session.directory(route,value,type,cursor,position);
            } catch(Changed stale) {
                if(cursor==null || position!=0 || !current.getAsBoolean())throw stale;
                result=session.directory(route,value,type,cursor,position);
            }
            if (!current.getAsBoolean()) throw new IllegalStateException();
            return result;
        } catch (Changed stale) {
            if(cursor==documentCursor && position>0) javafx.application.Platform.runLater(()->{
                if(current.getAsBoolean())restart.run();
            });
            throw stale;
        } catch (ApiSession.Ended e) {
            javafx.application.Platform.runLater(ended);
            throw new SecurityException("Session ended.");
        } catch (ApiSession.Denied e) {
            throw new SecurityException("Directory access denied.");
        } catch (IllegalArgumentException rejected) {
            throw new IllegalArgumentException("Check the submitted values and current record.");
        } catch (ApiSession.Conflict e) {
            throw new ConcurrentModificationException("Record changed. Reopen the record before saving.");
        } catch (Exception e) {
            throw new IllegalStateException("Directory request could not be confirmed. Check the connection and retry.");
        }
    }

    private static long calendarEntity(Object value) {
        return switch(value) {
            case CalendarWorkspace.Event e -> Objects.requireNonNullElse(e.value().calendarEventId(),0);
            case CalendarWorkspace.Delete d -> d.id();
            case CreateCaseDateCommand q -> q.caseId();
            case UpdateCaseDateCommand q -> q.caseDateId();
            case DeleteCaseDateCommand q -> q.caseDateId();
            case RestoreCaseDateCommand q -> q.caseDateId();
            case SetFieldConfirmationPolicyCommand q -> q.caseDateTypeId();
            case SetCaseDateTypeActiveCommand q -> q.id();
            case ResetCaseDateTypeOverrideCommand q -> q.id();
            case CaseDateTypeCommand q -> Objects.requireNonNullElse(q.id(),0);
            default -> 0L;
        };
    }

    private static long employeeTarget(Object command) {
        return switch(command) {
            case EmployeeWorkspace.Version v -> v.userId();
            case EmployeeWorkspace.Reset r -> r.target().userId();
            case EmployeeWorkspace.Edit e -> e.profile().userId();
            case UserDao.UserUpdateRequest u -> u.userId();
            case UserDao.UserProfileUpdateRequest u -> u.userId();
            case UserServicePort.FirmWideRoleLifecycleCommand r -> r.definitionId();
            case UserServicePort.RenameFirmWideRoleCommand r -> r.definitionId();
            case UserServicePort.FirmWideRoleAssignmentCommand a -> a.userId();
            case UserServicePort.FirmWideRoleAssignmentLifecycleCommand a -> a.assignmentId();
            default -> 0L;
        };
    }

    private synchronized int save(String route,Object value) {
        var key=route.startsWith("calendar/") ? new RequestKey(route,calendarEntity(value)) : route.startsWith("employees/") ? new RequestKey(route,employeeTarget(value)) : route.startsWith("config/") || route.startsWith("management/") || route.startsWith("requests/") || route.startsWith("participants/") ? new RequestKey(route,0) : key(route,value);
        byte[] digest;
        try {
            digest=java.security.MessageDigest.getInstance("SHA-256").digest(
                    session.directoryPayload(value).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch(java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        var attempt=pending.computeIfAbsent(key,ignored -> new Pending(UUID.randomUUID(),digest));
        if(!Arrays.equals(attempt.fingerprint(),digest)) {
            throw new IllegalStateException("Previous save uncertain. Verify the directory before changing this request.");
        }
        try {
            var receipt=request(route+"/"+attempt.id(),value,Receipt.class);
            if(route.equals("calendar/save") || route.equals("calendar/remove") || route.startsWith("activity/") || route.startsWith("participants/") || route.endsWith("/remove") || route.endsWith("/organization")) pending.remove(key);
            return receipt.id();
        } catch(ConcurrentModificationException | IllegalArgumentException rejected) {
            pending.remove(key);
            throw rejected;
        }
    }


    // A failed follow-up read must retain the same durable request on retry.
    private synchronized <T> T saveAndRead(String route,Object command,IntFunction<T> read) {
        int id=save(route,command);
        T value=read.apply(id);
        confirmed(route,route.startsWith("employees/") ? employeeTarget(command) : route.startsWith("calendar/") ? calendarEntity(command) : 0);
        return value;
    }


    private record StringRows(List<String> items) {}
    private record LinkTypeDtoRows(List<LinkTypeDto> items) {}
    private record IntakeDuplicateCaseRows(List<CaseDao.IntakeDuplicateCase> items) {}
    private record SelectableContactRowRows(List<CaseDao.SelectableContactRow> items) {}
    private record CaseLinkDtoRows(List<CaseLinkDto> items) {}
    private record SelectableOrganizationRowRows(List<CaseDao.SelectableOrganizationRow> items) {}
    private record StatusRowRows(List<CaseDao.StatusRow> items) {}
    private record CaseGridRowRows(List<CaseSummaryDao.CaseGridRow> items) {}
    private record CaseLinkContactOptionDtoRows(List<CaseLinkContactOptionDto> items) {}
    public CaseManagement management() {
        return new CaseManagement() {
            public List<CaseDao.UserRow> intakeUsers(long id) {
                record Users(List<CaseDao.UserRow> items) {}
                return request("management/intake-users/"+id,null,Users.class).items();
            }
            public boolean restore(Delete q) { return saveAndRead("management/restore",q,id->id==q.id()); }
            public Set<String> confirmations() { return Set.copyOf(request("management/confirmations",null,StringRows.class).items()); }
            public Summary summary(int id) { return request("management/summary/"+id,null,Summary.class); }
            public Detail detail(long id) { return request("management/detail/"+id,null,Detail.class); }
            public Detail edit(Edit q) { return saveAndRead("management/edit",q,this::detail); }
            public void delete(Delete q) { saveAndRead("management/delete",q,id->null); }
            public CaseSummaryDao.GridPage grid(Query q) {
                return request("management/grid",q,CaseSummaryDao.GridPage.class);
            }
            public long count(Query q) { return request("management/count",q,CaseManagement.Total.class).value(); }
            public List<CaseSummaryDao.CaseGridRow> export(Query q) {
                return request("management/export",q,CaseGridRowRows.class).items();
            }
            public Dates dates(Cards q) { return request("management/dates",q,Dates.class); }
            public String number(long id) { return request("management/number/"+id,null,CaseManagement.Number.class).value(); }
            public void note(Note q) { saveAndRead("management/note",q,id->null); }
            public List<CaseDao.StatusRow> statuses() {
                return request("management/statuses",null,StatusRowRows.class).items();
            }
            public Defaults defaults() { return request("management/defaults",null,Defaults.class); }
            public List<CaseDao.SelectableContactRow> contacts() {
                return request("management/contacts",null,SelectableContactRowRows.class).items();
            }
            public List<CaseDao.SelectableOrganizationRow> organizations() {
                return request("management/organizations",null,SelectableOrganizationRowRows.class).items();
            }
            public List<CaseDao.IntakeDuplicateCase> duplicates(String name) {
                return request("management/duplicates",new Match(name),IntakeDuplicateCaseRows.class).items();
            }
            public long submit(Submit q) { return saveAndRead("management/submit",q,id->id); }
            public FormConfigurationDto load(int tenant,int actor,String key) {
                return request("management/form",null,FormConfigurationDto.class);
            }
            public FormConfigurationDto replace(ReplaceCommand command) {
                return saveAndRead("management/form",command,id->load(0,0,"NEW_INTAKE"));
            }
        };
    }

    public CalendarWorkspace calendar() {
        return new CalendarWorkspace() {
            private final Map<Integer,byte[]> versions=new java.util.concurrent.ConcurrentHashMap<>();
            public CalendarEvent event(int id) {
                var result=request("calendar/event/"+id,null,Event.class);
                versions.put(id,result.version());
                return result.value();
            }
            public int create(CalendarEvent value) {
                return save("calendar/save",new Event(value,null));
            }
            public void edit(CalendarEvent value) {
                save("calendar/save",new Event(value,versions.get(value.calendarEventId())));
            }
            public void remove(int id) {
                save("calendar/remove",new Delete(id,versions.get(id)));
            }
            public CaseSummaryDao.CalendarCaseRow caseRow(long id) {
                return request("calendar/case/"+id,null,CaseSummaryDao.CalendarCaseRow.class);
            }

            public List<CalendarFeedItem> feed(Range range) {
                record Page(List<CalendarFeedItem> items) {}
                return request("calendar/"+"feed",range,Page.class).items();
            }

            public List<TaskWorkflow.AssignableUserOption> employees() {
                record Page(List<TaskWorkflow.AssignableUserOption> items) {}
                return request("calendar/"+"employees",null,Page.class).items();
            }

            public List<CalendarFeedDao.CalendarTaskCardRow> tasks(int id) {
                record Page(List<CalendarFeedDao.CalendarTaskCardRow> items) {}
                return request("calendar/"+"task/"+id,null,Page.class).items();
            }

            public List<CalendarEventType> types() {
                record Page(List<CalendarEventType> items) {}
                return request("calendar/"+"types",null,Page.class).items();
            }

            public List<CaseSummaryDao.CalendarCaseRow> cases() {
                record Page(List<CaseSummaryDao.CalendarCaseRow> items) {}
                return request("calendar/"+"cases",null,Page.class).items();
            }

            public CaseServicePort dates() { return calendarDates(); }
        };
    }

    private CaseServicePort calendarDates() {
        return (CaseServicePort) java.lang.reflect.Proxy.newProxyInstance(CaseServicePort.class.getClassLoader(),
                new Class<?>[]{CaseServicePort.class},(proxy,method,args)->switch(method.getName()) {
            case "listCaseLinks" -> request("management/listCaseLinks/"+args[0],null,CaseLinkDtoRows.class).items();
            case "listCaseLinkShareCaseContacts" -> request("management/listCaseLinkShareCaseContacts/"+args[0],null,CaseLinkContactOptionDtoRows.class).items();
            case "listCaseLinkShareContacts" -> request("management/listCaseLinkShareContacts",null,CaseLinkContactOptionDtoRows.class).items();
            case "listLinkTypes" -> request("management/listLinkTypes",null,LinkTypeDtoRows.class).items();
            case "listLinkTypesForAdministration" -> request("management/listLinkTypesForAdministration",null,LinkTypeDtoRows.class).items();
            case "loadMigratedCompatibilityDateSnapshot" -> request("management/loadMigratedCompatibilityDateSnapshot/"+args[0],null,CaseDateAggregateResult.class);
            case "getPrimaryCaseLink" -> ((CaseServicePort)proxy).listCaseLinks((long)args[0],0)
                    .stream().filter(CaseLinkDto::primary).findFirst();
            case "createCaseLinkWithShares" -> {
                var svc=(CaseServicePort)proxy;
                var q=(CreateCaseLinkWithSharesCommand)args[0];
                yield saveAndRead("management/createCaseLinkWithShares",q,id->svc.listCaseLinks(q.caseId(),0).stream().filter(t->t.caseLinkId()==id).findFirst().orElseThrow());
            }
            case "updateCaseLinkWithShares" -> {
                var svc=(CaseServicePort)proxy;
                var q=(UpdateCaseLinkWithSharesCommand)args[0];
                yield saveAndRead("management/updateCaseLinkWithShares",q,id->svc.listCaseLinks(q.caseId(),0).stream().filter(t->t.caseLinkId()==id).findFirst().orElseThrow());
            }
            case "setPrimaryCaseLink" -> {
                var svc=(CaseServicePort)proxy;
                var q=(SetPrimaryCaseLinkCommand)args[0];
                yield saveAndRead("management/setPrimaryCaseLink",q,id->svc.listCaseLinks(q.caseId(),0).stream().filter(t->t.caseLinkId()==id).findFirst().orElseThrow());
            }
            case "deleteCaseLink" -> {
                var svc=(CaseServicePort)proxy;
                var q=(DeleteCaseLinkCommand)args[0];
                yield saveAndRead("management/deleteCaseLink",q,id->null);
            }
            case "reorderCaseLinks" -> {
                var svc=(CaseServicePort)proxy;
                var q=(ReorderCaseLinksCommand)args[0];
                yield saveAndRead("management/reorderCaseLinks",q,id->svc.listCaseLinks(q.caseId(),0));
            }
            case "mutateMigratedCompatibilityDates" -> {
                var svc=(CaseServicePort)proxy;
                var q=(CaseDateAggregateCommand)args[0];
                yield saveAndRead("management/mutateMigratedCompatibilityDates",CaseManagement.DateEdit.from(q),id->svc.loadMigratedCompatibilityDateSnapshot(q.caseId(),0,0));
            }
            case "createLinkType" -> {
                var svc=(CaseServicePort)proxy;
                var q=(LinkTypeCommand)args[0];
                yield saveAndRead("management/createLinkType",q,id->svc.listLinkTypesForAdministration(0,0).stream().filter(t->t.id()==id).findFirst().orElseThrow());
            }
            case "updateLinkType" -> {
                var svc=(CaseServicePort)proxy;
                var q=(LinkTypeCommand)args[0];
                yield saveAndRead("management/updateLinkType",q,id->svc.listLinkTypesForAdministration(0,0).stream().filter(t->t.id()==id).findFirst().orElseThrow());
            }
            case "setLinkTypeActive" -> {
                var svc=(CaseServicePort)proxy;
                var q=(SetLinkTypeActiveCommand)args[0];
                yield saveAndRead("management/setLinkTypeActive",q,id->svc.listLinkTypesForAdministration(0,0).stream().filter(t->t.id()==id).findFirst().orElseThrow());
            }
            case "resetLinkTypeOverride" -> {
                var svc=(CaseServicePort)proxy;
                var q=(ResetLinkTypeOverrideCommand)args[0];
                yield saveAndRead("management/resetLinkTypeOverride",q,id->null);
            }
            case "getCaseOverviewAdministration" ->
                request("management/presentation/"+args[0],null,CaseOverviewAdministrationDto.class);
            case "updateCaseOverview" -> {
                var q=(UpdateCaseOverviewCommand)args[0];
                yield saveAndRead("management/presentation",q,id->new CaseOverviewMutationResult(
                        request("management/presentation/"+id,null,CaseOverviewAdministrationDto.class),
                        q.layoutChanged() || q.intakeTakenByChanged(),q.layoutChanged(),q.intakeTakenByChanged()));
            }
            case "listConfirmationRoles" -> {
                record Page(List<ConfirmationRole> items) {}
                yield request("calendar/listConfirmationRoles",null,Page.class).items();
            }
            case "currentActorHasConfirmationRole" -> {
                record Flag(boolean value) {}
                yield request("calendar/currentActorHasConfirmationRole"+"/"+args[2],null,Flag.class).value();
            }
            case "listCaseDatesForCase" -> {
                record Page(List<CaseDateDto> items) {}
                yield request("calendar/listCaseDatesForCase"+"/"+args[0],null,Page.class).items();
            }
            case "listDeletedCaseDatesForCase" -> {
                record Page(List<CaseDateDto> items) {}
                yield request("calendar/listDeletedCaseDatesForCase"+"/"+args[0],null,Page.class).items();
            }
            case "listCaseDateConfirmationsForCase" -> {
                record Page(List<CaseDateConfirmationDto> items) {}
                yield request("calendar/listCaseDateConfirmationsForCase"+"/"+args[0],null,Page.class).items();
            }
            case "listEffectiveCaseDateTypes" -> {
                record Page(List<EffectiveCaseDateTypeDto> items) {}
                yield request("calendar/listEffectiveCaseDateTypes",null,Page.class).items();
            }
            case "listCaseDateSemanticRoleMappings" -> request("config/mappings",null,Mappings.class).items();
            case "saveCaseDateSemanticRoleMapping" -> {
                var q=(SaveCaseDateSemanticRoleMappingCommand)args[0];
                yield saveAndRead("config/map",q,id->request("config/mappings",null,Mappings.class).items()
                        .stream().filter(x->x.roleKey().equals(q.roleKey())).findFirst().orElseThrow());
            }
            case "resetCaseDateSemanticRoleMapping" -> saveAndRead("config/reset",args[0],id->null);
            case "listCaseDateTypesForAdministration" -> {
                record Page(List<EffectiveCaseDateTypeDto> items) {}
                yield request("calendar/listCaseDateTypesForAdministration",null,Page.class).items();
            }
            case "listFieldConfirmationPolicies" -> {
                record Page(List<FieldConfirmationPolicyDto> items) {}
                yield request("calendar/listFieldConfirmationPolicies",null,Page.class).items();
            }
            case "getCaseOverview" -> {
                yield Optional.of(request("calendar/getCaseOverview"+"/"+args[0],null,CaseOverviewDto.class));
            }
            case "getCaseDate" -> {
                yield Optional.of(request("calendar/getCaseDate"+"/"+args[0],null,CaseDateDto.class));
            }
            case "getCaseDatePresentationConfiguration" -> {
                yield request("calendar/getCaseDatePresentationConfiguration"+"/"+args[2],null,CaseDatePresentationConfigurationDto.class);
            }
            case "resolveCaseDatePresentation" -> {
                record Page(List<SelectedCaseDateOccurrenceDto> items) {}
                yield request("calendar/resolveCaseDatePresentation"+"/"+args[0]+"/"+args[3],null,Page.class).items();
            }

            case "createCaseDate" -> {
                var svc=(CaseServicePort)proxy;
                yield saveAndRead("calendar/createCaseDate",args[0],id->svc.getCaseDate(id,0,0).orElseThrow());
            }

            case "updateCaseDate" -> {
                var svc=(CaseServicePort)proxy;
                yield saveAndRead("calendar/updateCaseDate",args[0],id->svc.getCaseDate(id,0,0).orElseThrow());
            }

            case "deleteCaseDate" -> {
                var svc=(CaseServicePort)proxy;
                yield saveAndRead("calendar/deleteCaseDate",args[0],id->null);
            }

            case "restoreCaseDate" -> {
                var svc=(CaseServicePort)proxy;
                yield saveAndRead("calendar/restoreCaseDate",args[0],id->svc.getCaseDate(id,0,0).orElseThrow());
            }

            case "createCaseDateType" -> {
                var svc=(CaseServicePort)proxy;
                yield saveAndRead("calendar/createCaseDateType",args[0],id->svc.listCaseDateTypesForAdministration(0,0).stream().filter(t->t.id()==id).findFirst().orElseThrow());
            }

            case "updateCaseDateType" -> {
                var svc=(CaseServicePort)proxy;
                yield saveAndRead("calendar/updateCaseDateType",args[0],id->svc.listCaseDateTypesForAdministration(0,0).stream().filter(t->t.id()==id).findFirst().orElseThrow());
            }

            case "setCaseDateTypeActive" -> {
                var svc=(CaseServicePort)proxy;
                yield saveAndRead("calendar/setCaseDateTypeActive",args[0],id->svc.listCaseDateTypesForAdministration(0,0).stream().filter(t->t.id()==id).findFirst().orElseThrow());
            }

            case "resetCaseDateTypeOverride" -> {
                var svc=(CaseServicePort)proxy;
                yield saveAndRead("calendar/resetCaseDateTypeOverride",args[0],id->null);
            }

            case "setFieldConfirmationPolicy" -> {
                var svc=(CaseServicePort)proxy;
                yield saveAndRead("calendar/setFieldConfirmationPolicy",args[0],id->svc.listFieldConfirmationPolicies(0,0).stream().filter(p->p.id()==id).findFirst().orElseThrow());
            }

            case "replaceCaseDatePresentationConfiguration" -> {
                var svc=(CaseServicePort)proxy;
                yield saveAndRead("calendar/replaceCaseDatePresentationConfiguration",args[0],id->svc.getCaseDatePresentationConfiguration(0,0,((ReplaceCaseDatePresentationConfigurationCommand)args[0]).purpose()));
            }

            case "confirmCaseDate" -> {
                var q=(ConfirmCaseDateCommand)args[0];
                if(!current.getAsBoolean()) throw new IllegalStateException("Document closed.");
                var encoder=Base64.getEncoder();
                session.confirmDate(Math.toIntExact(q.caseId()),new CaseProfile.Confirmation(q.caseDateId(),
                        q.requirementId(),q.expectedBusinessValueRevision(),
                        encoder.encodeToString(q.expectedCaseDateRowVer()),encoder.encodeToString(q.expectedRequirementRowVer())));
                yield null;
            }
            case "toString" -> "Calendar date service";
            case "equals" -> proxy==args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    public MaterialWorkspace materials(long owner) {
        return new MaterialWorkspace() {

            public List<MaterialTypeDto> listMaterialTypesForAdministration(int tenant,int actor) {
                record Page(List<MaterialTypeDto> rows) {}
                return request("requests/settings/listMaterialTypesForAdministration",null,Page.class).rows();
            }

            public MaterialTypeDto createMaterialType(MaterialTypeCommand q) {
                return saveAndRead("requests/settings/createMaterialType",q,result -> listMaterialTypesForAdministration(0,0).stream().filter(v->v.id()==result).findFirst().orElseThrow());
            }

            public MaterialTypeDto updateMaterialType(MaterialTypeCommand q) {
                return saveAndRead("requests/settings/updateMaterialType",q,result -> listMaterialTypesForAdministration(0,0).stream().filter(v->v.id()==result).findFirst().orElseThrow());
            }

            public MaterialTypeDto setMaterialTypeActive(SetLookupActiveCommand q) {
                return saveAndRead("requests/settings/setMaterialTypeActive",q,result -> listMaterialTypesForAdministration(0,0).stream().filter(v->v.id()==result).findFirst().orElseThrow());
            }

            public void resetMaterialTypeOverride(ResetLookupOverrideCommand q) {
                saveAndRead("requests/settings/resetMaterialTypeOverride",q,id -> id);
            }

            public List<RequestMethodDto> listRequestMethodsForAdministration(int tenant,int actor) {
                record Page(List<RequestMethodDto> rows) {}
                return request("requests/settings/listRequestMethodsForAdministration",null,Page.class).rows();
            }

            public RequestMethodDto createRequestMethod(RequestMethodCommand q) {
                return saveAndRead("requests/settings/createRequestMethod",q,result -> listRequestMethodsForAdministration(0,0).stream().filter(v->v.id()==result).findFirst().orElseThrow());
            }

            public RequestMethodDto updateRequestMethod(RequestMethodCommand q) {
                return saveAndRead("requests/settings/updateRequestMethod",q,result -> listRequestMethodsForAdministration(0,0).stream().filter(v->v.id()==result).findFirst().orElseThrow());
            }

            public RequestMethodDto setRequestMethodActive(SetLookupActiveCommand q) {
                return saveAndRead("requests/settings/setRequestMethodActive",q,result -> listRequestMethodsForAdministration(0,0).stream().filter(v->v.id()==result).findFirst().orElseThrow());
            }

            public void resetRequestMethodOverride(ResetLookupOverrideCommand q) {
                saveAndRead("requests/settings/resetRequestMethodOverride",q,id -> id);
            }

            public List<RequestStatusDto> listRequestStatusesForAdministration(int tenant,int actor) {
                record Page(List<RequestStatusDto> rows) {}
                return request("requests/settings/listRequestStatusesForAdministration",null,Page.class).rows();
            }

            public RequestStatusDto createRequestStatus(RequestStatusCommand q) {
                return saveAndRead("requests/settings/createRequestStatus",q,result -> listRequestStatusesForAdministration(0,0).stream().filter(v->v.id()==result).findFirst().orElseThrow());
            }

            public RequestStatusDto updateRequestStatus(RequestStatusCommand q) {
                return saveAndRead("requests/settings/updateRequestStatus",q,result -> listRequestStatusesForAdministration(0,0).stream().filter(v->v.id()==result).findFirst().orElseThrow());
            }

            public RequestStatusDto setRequestStatusActive(SetLookupActiveCommand q) {
                return saveAndRead("requests/settings/setRequestStatusActive",q,result -> listRequestStatusesForAdministration(0,0).stream().filter(v->v.id()==result).findFirst().orElseThrow());
            }

            public void resetRequestStatusOverride(ResetLookupOverrideCommand q) {
                saveAndRead("requests/settings/resetRequestStatusOverride",q,id -> id);
            }
            private String path(long id) {
                if(id!=owner) throw new IllegalArgumentException();
                return "requests/"+id+"/";
            }
            public Choices choices(long id) { return request(path(id)+"choices",null,Choices.class); }
            public int source(long id,Source q) { return saveAndRead(path(id)+"source",q,idValue -> idValue); }
            public Optional<MaterialRequestDetailDto> getMaterialRequest(long id,long item,int tenant,int actor) {
                return Optional.of(request(path(id)+"detail/"+item,null,MaterialRequestDetailDto.class));
            }
            public List<MaterialRequestSummaryDto> listMaterialRequests(long id,int tenant) {
                return listMaterialRequests(id,tenant,false);
            }

            public List<TaskWorkflow.AssignableUserOption> employees(long id) {
                record Page(List<TaskWorkflow.AssignableUserOption> rows) {}
                return request(path(id)+"employees",null,Page.class).rows();
            }

            public List<CaseLinkDto> links(long id) {
                record Page(List<CaseLinkDto> rows) {}
                return request(path(id)+"links",null,Page.class).rows();
            }

            public List<MaterialTypeDto> listEffectiveMaterialTypes(int tenant) {
                record Page(List<MaterialTypeDto> rows) {}
                return request(path(owner)+"listEffectiveMaterialTypes",null,Page.class).rows();
            }

            public List<RequestMethodDto> listEffectiveRequestMethods(int tenant) {
                record Page(List<RequestMethodDto> rows) {}
                return request(path(owner)+"listEffectiveRequestMethods",null,Page.class).rows();
            }

            public List<RequestStatusDto> listEffectiveRequestStatuses(int tenant) {
                record Page(List<RequestStatusDto> rows) {}
                return request(path(owner)+"listEffectiveRequestStatuses",null,Page.class).rows();
            }

            public List<MaterialRequestSummaryDto> listMaterialRequests(long id,int tenant,boolean deleted) {
                record Page(List<MaterialRequestSummaryDto> rows) {}
                return request(path(id)+"listMaterialRequests/"+deleted,null,Page.class).rows();
            }

            public List<MaterialRequestUpdateDto> listUpdates(long id,long item,int tenant,int actor) {
                record Page(List<MaterialRequestUpdateDto> rows) {}
                return request(path(id)+"listUpdates/"+item,null,Page.class).rows();
            }

            public List<MaterialRequestFollowUpDto> listFollowUps(long id,long item,int tenant,int actor) {
                record Page(List<MaterialRequestFollowUpDto> rows) {}
                return request(path(id)+"listFollowUps/"+item,null,Page.class).rows();
            }

            public List<MaterialRequestStatusHistoryDto> listStatusHistory(long id,List<Long> ids,int tenant) {
                record Page(List<MaterialRequestStatusHistoryDto> rows) {}
                return request(path(id)+"listStatusHistory",ids,Page.class).rows();
            }

            public MaterialRequestDetailDto createMaterialRequest(CreateMaterialRequestCommand q) {
                return saveAndRead(path(q.caseId())+"create",q,result -> getMaterialRequest(owner,result,0,0).orElseThrow());
            }

            public MaterialRequestDetailDto updateMaterialRequest(UpdateMaterialRequestCommand q) {
                return saveAndRead(path(q.caseId())+"edit",q,result -> getMaterialRequest(owner,result,0,0).orElseThrow());
            }

            public void deleteMaterialRequest(DeleteMaterialRequestCommand q) {
                saveAndRead(path(q.caseId())+"delete",q,id -> id);
            }

            public MaterialRequestUpdateDto addNote(AddMaterialRequestNoteCommand q) {
                return saveAndRead(path(q.caseId())+"note",q,result -> listUpdates(owner,q.materialRequestId(),0,0).stream().filter(row->row.id()==result).findFirst().orElseThrow());
            }
        };
    }

    private synchronized void confirmed(String route,long id) {
        pending.remove(new RequestKey(route,id));
    }

    private Options options() {
        if (options==null) options=request("contact-options",null,Options.class);
        return options;
    }

    private Related related(String kind,int id,Related first) {
        var result=offset==0 ? first : request("related/"+kind+"/"+id+"/"+offset,null,Related.class,documentCursor,offset);
        paging.accept(result.more());
        return result;
    }

    @Override public ContactDetailService.ContactDetailSnapshot load(int id) {
        person=request("contacts/"+id,null,Person.class,documentCursor,offset);
        related=related("contacts",id,person.related());
        return new ContactDetailService.ContactDetailSnapshot(person.detail(),related.cases());
    }

    @Override public boolean remove(int id) {
        return save("contacts/remove",new Remove(id,null,person.detail().updatedAt()))==id;
    }

    private ContactProfileMutationResult changed(String operation,Object command) {
        int id=save(operation,command);
        person=request("contacts/"+id,null,Person.class);
        confirmed(operation,key(operation,command).entity());
        return new ContactProfileMutationResult(person.profile(),person.detail().updatedAt());
    }

    // Existing editors depend on wide service ports. Restrict the local bridge to
    // screen operations and fail explicitly on any unmounted administration flow.


    public ConfigurationWorkspace configuration(){
        return new ConfigurationWorkspace(){
            public TaskPolicyConfigurationServicePort policy(){
                return new TaskPolicyConfigurationServicePort(){
                    public TaskPolicyConfiguration load(int tenant,int actor){
                        return request("config/policy",null,TaskPolicyConfiguration.class);
                    }
                    public TaskPolicyConfiguration update(UpdateTaskPolicyCommand q){
                        return saveAndRead("config/policy",q,id->load(0,0));
                    }
                };
            }
            public UserDictionaryServicePort dictionary(){
                return new UserDictionaryServicePort(){
                    private volatile List<UserDictionaryWord> words=List.of();
                    public List<UserDictionaryWord> listWords(int tenant,int user,int actor){
                        words=request("config/words",null,Words.class).items();
                        return words;
                    }
                    public UserDictionaryWord addWord(int t,int user,String word,int actor){
                        return saveAndRead("config/addWord",new Word(word,0),id->
                                listWords(t,user,actor).stream().filter(w->w.id()==id).findFirst().orElseThrow());
                    }
                    public void removeWord(int t,int user,String word,int actor){
                        var item=words.stream().filter(w->w.normalizedWord().equals(word)).findFirst().orElseThrow();
                        saveAndRead("config/removeWord",new Word(word,item.id()),id->null);
                    }
                };
            }

            public ContactServicePort classifications(){
                return port(ContactServicePort.class,(method,args)->switch(method){
                    case "listDefinitionsForAdministration" -> request("config/contacts/"+args[0],null,Contacts.class).items();
                    case "createDefinition" -> {
                        var q=(CreateDefinitionCommand)args[0];
                        yield saveAndRead("config/createDefinition",q,id->{
                            var r=request("config/contacts/"+q.category(),null,Contacts.class).items()
                                    .stream().filter(x->x.id()==id).findFirst().orElseThrow();
                            return new DefinitionMutationResult(r.category(),r.id(),r.systemKey(),r.color(),r.active(),r.deleted(),r.rowVer());
                        });
                    }
                    case "updateDefinition" -> {
                        var q=(UpdateDefinitionCommand)args[0];
                        yield saveAndRead("config/updateDefinition",q,id->{
                            var r=request("config/contacts/"+q.category(),null,Contacts.class).items()
                                    .stream().filter(x->x.id()==id).findFirst().orElseThrow();
                            return new DefinitionMutationResult(r.category(),r.id(),r.systemKey(),r.color(),r.active(),r.deleted(),r.rowVer());
                        });
                    }
                    case "setDefinitionActive" -> {
                        var q=(DefinitionLifecycleCommand)args[0];
                        yield saveAndRead("config/setDefinitionActive",q,id->{
                            var r=request("config/contacts/"+q.category(),null,Contacts.class).items()
                                    .stream().filter(x->x.id()==id).findFirst().orElseThrow();
                            return new DefinitionMutationResult(r.category(),r.id(),r.systemKey(),r.color(),r.active(),r.deleted(),r.rowVer());
                        });
                    }
                    case "removeDefinition" -> {
                        var q=(DefinitionLifecycleCommand)args[0];
                        yield saveAndRead("config/removeDefinition",q,id->{
                            var r=request("config/contacts/"+q.category(),null,Contacts.class).items()
                                    .stream().filter(x->x.id()==id).findFirst().orElseThrow();
                            return new DefinitionMutationResult(r.category(),r.id(),r.systemKey(),r.color(),r.active(),r.deleted(),r.rowVer());
                        });
                    }
                    case "restoreDefinition" -> {
                        var q=(DefinitionLifecycleCommand)args[0];
                        yield saveAndRead("config/restoreDefinition",q,id->{
                            var r=request("config/contacts/"+q.category(),null,Contacts.class).items()
                                    .stream().filter(x->x.id()==id).findFirst().orElseThrow();
                            return new DefinitionMutationResult(r.category(),r.id(),r.systemKey(),r.color(),r.active(),r.deleted(),r.rowVer());
                        });
                    }
                    default -> throw new UnsupportedOperationException(method);
                });
            }

            public OrganizationServicePort types(){
                return port(OrganizationServicePort.class,(method,args)->switch(method){
                    case "listOrganizationTypesForAdministration" -> request("config/organizations",null,Organizations.class).items();
                    case "createOrganizationType" -> {
                        var q=(CreateOrganizationTypeCommand)args[0];
                        yield saveAndRead("config/createOrganizationType",q,id->{
                            var r=request("config/organizations",null,Organizations.class).items()
                                    .stream().filter(x->x.organizationTypeId()==id).findFirst().orElseThrow();
                            return new OrganizationTypeMutationResult(r.organizationTypeId(),r.systemKey(),r.active(),r.deleted(),r.rowVer());
                        });
                    }
                    case "updateOrganizationType" -> {
                        var q=(UpdateOrganizationTypeCommand)args[0];
                        yield saveAndRead("config/updateOrganizationType",q,id->{
                            var r=request("config/organizations",null,Organizations.class).items()
                                    .stream().filter(x->x.organizationTypeId()==id).findFirst().orElseThrow();
                            return new OrganizationTypeMutationResult(r.organizationTypeId(),r.systemKey(),r.active(),r.deleted(),r.rowVer());
                        });
                    }
                    case "setOrganizationTypeActive" -> {
                        var q=(OrganizationTypeLifecycleCommand)args[0];
                        yield saveAndRead("config/setOrganizationTypeActive",q,id->{
                            var r=request("config/organizations",null,Organizations.class).items()
                                    .stream().filter(x->x.organizationTypeId()==id).findFirst().orElseThrow();
                            return new OrganizationTypeMutationResult(r.organizationTypeId(),r.systemKey(),r.active(),r.deleted(),r.rowVer());
                        });
                    }
                    case "removeOrganizationType" -> {
                        var q=(OrganizationTypeLifecycleCommand)args[0];
                        yield saveAndRead("config/removeOrganizationType",q,id->{
                            var r=request("config/organizations",null,Organizations.class).items()
                                    .stream().filter(x->x.organizationTypeId()==id).findFirst().orElseThrow();
                            return new OrganizationTypeMutationResult(r.organizationTypeId(),r.systemKey(),r.active(),r.deleted(),r.rowVer());
                        });
                    }
                    case "restoreOrganizationType" -> {
                        var q=(OrganizationTypeLifecycleCommand)args[0];
                        yield saveAndRead("config/restoreOrganizationType",q,id->{
                            var r=request("config/organizations",null,Organizations.class).items()
                                    .stream().filter(x->x.organizationTypeId()==id).findFirst().orElseThrow();
                            return new OrganizationTypeMutationResult(r.organizationTypeId(),r.systemKey(),r.active(),r.deleted(),r.rowVer());
                        });
                    }
                    default -> throw new UnsupportedOperationException(method);
                });
            }

            private volatile StatusesPage statuses;
            private volatile AreasPage areas;
            public CaseServicePort lookups(){
                return port(CaseServicePort.class,(method,args)->switch(method){
                    case "listCaseStatuses" -> {
                        statuses=request("config/statuses",null,StatusesPage.class);
                        yield statuses.effective();
                    }
                    case "listTenantCaseStatuses" -> Objects.requireNonNull(statuses).tenant();
                    case "createCaseStatus" -> saveAndRead("config/createCaseStatus",
                            new Change<>(statuses.version(),(CaseStatusCommand)args[0]),id->request("config/statuses",null,StatusesPage.class).tenant().stream().filter(x->x.id()==id).findFirst().orElseThrow());
                    case "updateCaseStatus" -> saveAndRead("config/updateCaseStatus",
                            new Change<>(statuses.version(),(CaseStatusCommand)args[0]),id->request("config/statuses",null,StatusesPage.class).tenant().stream().filter(x->x.id()==id).findFirst().orElseThrow());
                    case "restoreCaseStatus" -> saveAndRead("config/restoreCaseStatus",
                            new Change<>(statuses.version(),(StatusLifecycleCommand)args[0]),id->request("config/statuses",null,StatusesPage.class).tenant().stream().filter(x->x.id()==id).findFirst().orElseThrow());
                    case "removeCaseStatus" -> saveAndRead("config/removeCaseStatus",
                            new Change<>(statuses.version(),(StatusLifecycleCommand)args[0]),id->null);
                    case "reorderCaseStatuses" -> saveAndRead("config/reorderCaseStatuses",
                            new Change<>(statuses.version(),new Order((int)args[1],(int)args[2])),id->null);
                    case "listPracticeAreas" -> {
                        areas=request("config/areas",null,AreasPage.class);
                        yield areas.effective();
                    }
                    case "listTenantPracticeAreas" -> Objects.requireNonNull(areas).tenant();
                    case "createPracticeArea" -> saveAndRead("config/createPracticeArea",
                            new Change<>(areas.version(),(PracticeAreaCommand)args[0]),id->request("config/areas",null,AreasPage.class).tenant().stream().filter(x->x.id()==id).findFirst().orElseThrow());
                    case "updatePracticeArea" -> saveAndRead("config/updatePracticeArea",
                            new Change<>(areas.version(),(PracticeAreaCommand)args[0]),id->request("config/areas",null,AreasPage.class).tenant().stream().filter(x->x.id()==id).findFirst().orElseThrow());
                    case "deactivatePracticeArea" -> saveAndRead("config/deactivatePracticeArea",
                            new Change<>(areas.version(),(Integer)args[1]),id->null);

                    default -> throw new UnsupportedOperationException(method);
                });
            }
            public Notifications notifications(){return request("config/notifications",null,Notifications.class);}
            public Notifications save(Notifications q){return saveAndRead("config/notifications",q,id->notifications());}
        };
    }
    public EmployeeWorkspace employees() {
        return new EmployeeWorkspace() {
            private final byte[] nonce=new java.security.SecureRandom().generateSeed(32);
            public List<UserDao.DirectoryUserRow> team(){ return request("employees/team",null,Team.class).items(); }
            public UserDao.UserDetailRow detail(int id){ return request("employees/detail/"+id,null,UserDao.UserDetailRow.class); }
            public Managed managed(boolean inactive){ return request("employees/management/"+inactive,null,Managed.class); }
            public List<CaseSummaryDao.CaseGridRow> cases(int id){ return request("employees/cases/"+id,null,Cases.class).items(); }
            public Tasks tasks(int id){ return request("employees/tasks/"+id,null,Tasks.class); }
            public CaseManagement.Dates dates(List<Long> ids){
                var result=new java.util.LinkedHashMap<Long,List<com.shale.core.dto.SelectedCaseDateOccurrenceDto>>();
                for(int i=0;i<ids.size();i+=100)
                    result.putAll(request("management/dates",new CaseManagement.Cards(ids.subList(i,Math.min(i+100,ids.size()))),CaseManagement.Dates.class).entries());
                return new CaseManagement.Dates(result);
            }
            public void create(UserDao.UserCreateRequest q){ saveAndRead("employees/create",new Creation(q,nonce),id->null); }
            public void profile(UserDao.UserProfileUpdateRequest q){ saveAndRead("employees/profile",q,id->null); }
            public void edit(Edit q){ saveAndRead("employees/edit",q,id->null); }
            public void flags(UserDao.UserUpdateRequest q){ saveAndRead("employees/flags",q,id->null); }
            public void reset(Version q,String password){ saveAndRead("employees/reset",new Reset(q,password,nonce),id->null); }
            public void deactivate(Version q){ saveAndRead("employees/deactivate",q,id->null); }
            public void reactivate(Version q){ saveAndRead("employees/reactivate",q,id->null); }
            public void remove(Version q){ saveAndRead("employees/remove",q,id->null); }

            public UserServicePort roles(){
                return port(UserServicePort.class,(method,args)->switch(method){
                    case "listFirmWideRolesForAdministration" -> request("employees/definitions",null,Definitions.class).items();
                    case "listFirmWideRolesForUserView" -> request("employees/roles",null,Definitions.class).items();
                    case "listUserFirmWideRoleAssignmentsForView" -> request("employees/assignments/"+args[2],null,Assignments.class).items();
                    case "createFirmWideRole" -> saveAndRead("employees/role-add",args[0],id->request("employees/definitions",null,Definitions.class).items().stream().filter(x->x.id()==id).findFirst().orElseThrow());
                    case "renameFirmWideRole" -> saveAndRead("employees/role-rename",args[0],id->request("employees/definitions",null,Definitions.class).items().stream().filter(x->x.id()==id).findFirst().orElseThrow());
                    case "setFirmWideRoleActive" -> saveAndRead((Boolean.TRUE.equals(args[1])?"employees/role-enable":"employees/role-disable"),args[0],id->request("employees/definitions",null,Definitions.class).items().stream().filter(x->x.id()==id).findFirst().orElseThrow());
                    case "deleteFirmWideRole" -> saveAndRead("employees/role-delete",args[0],id->null);
                    case "assignFirmWideRole" -> saveAndRead("employees/role-assign",args[0],id->managed(true).assignments().values().stream().flatMap(List::stream).filter(x->x.id()==id).findFirst().orElseThrow());
                    case "removeFirmWideRoleAssignment" -> saveAndRead("employees/role-unassign",args[0],id->null);
                    case "restoreFirmWideRoleAssignment" -> saveAndRead("employees/role-restore",args[0],id->managed(true).assignments().values().stream().flatMap(List::stream).filter(x->x.id()==id).findFirst().orElseThrow());

                    default -> throw new UnsupportedOperationException(method);
                });
            }
        };
    }
    private static <T> T port(Class<T> type,BiFunction<String,Object[],Object> invoke) {
        return type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},
                (proxy,method,args) -> switch(method.getName()) {
                    case "toString" -> type.getSimpleName();
                    case "equals" -> proxy==args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> invoke.apply(method.getName(),args);
                }));
    }

    public ContactServicePort contacts() {
        return port(ContactServicePort.class,(method,args) -> switch(method) {
            case "getContactDirectoryPage" -> request("contacts",new Contacts((int)args[2],(int)args[3],
                    (String)args[4],(DirectoryFilters)args[5]),DirectoryPage.class,listCursor,(int)args[2]);
            case "getEffectiveContactTypes" -> options().types();
            case "getEffectiveSpecialties" -> options().specialties();
            case "getEffectiveCredentialDefinitions" -> options().credentials();
            case "getClassificationProfile" -> Optional.of(person.profile());
            case "createContactProfile" -> changed("contacts/create",args[0]);
            case "updateContactProfile" -> changed("contacts/edit",args[0]);
            default -> throw new UnsupportedOperationException("Classification administration is unavailable.");
        });
    }

    public Links employer(int id) { return displayedEmployer=request("contacts/"+id+"/organization",null,Links.class); }
    public Links members(int id,int offset) { return request("organizations/"+id+"/contacts/"+offset,null,Links.class,membersCursor,offset); }

    public Links choices(String text,int index,boolean firms) {
        if (!firms) {
            var people=request("contacts",new Contacts(index,20,text,DirectoryFilters.EMPTY),DirectoryPage.class,choiceCursor,index);
            return new Links(people.items().stream().map(r->new Entry(r.id(),r.displayName())).toList(),
                    (index+1)*20L<people.total());
        }
        var query=new OrganizationDao.OrganizationSearchCriteria(session.directoryTenant(),text,List.of(),OrganizationDao.DirectorySort.NAME,
                OrganizationDao.SortDirection.ASC,index*20,20);
        var page=request("organizations",query,Organizations.class,choiceCursor,index).page();
        return new Links(page.items().stream().map(r->new Entry(r.id(),r.name(),r.phone(),r.email())).toList(),(index+1)*20L<page.total());
    }

    public void affiliate(int id,Integer org) {
        var snapshot=person;
        if(snapshot==null || snapshot.detail().id()!=id) throw new IllegalStateException("Contact unavailable.");
        save("contacts/organization",new Affiliation(id,org,snapshot.detail().updatedAt()));
    }

    public List<com.shale.core.dto.ContactSharedCaseLinkDto> sharedLinks(int id,int page) {
        return request("contacts/"+id+"/shared-links/"+page,null,SharedLinks.class,linksCursor,page).rows();
    }

    public CaseServicePort cases() {
        return port(CaseServicePort.class,(method,args) -> switch(method) {
            case "resolveCaseDatePresentations" -> related.dates();

            default -> throw new UnsupportedOperationException("Case operation unavailable.");
        });
    }

    @Override public Organization findById(int id) {
        firm=request("organizations/"+id,null,Firm.class,documentCursor,offset);
        related=related("organizations",id,firm.related());
        return firm.detail();
    }

    public Related related() { return Objects.requireNonNull(related); }
    @Override public byte[] findOrganizationRowVer(int id,int tenant) { return firm.version(); }
    @Override public boolean softDeleteOrganization(int id,Integer tenant) {
        return save("organizations/remove",new Remove(id,firm.version(),null))==id;
    }
    @Override public RestoreOrganizationResult restoreOrganization(RestoreOrganizationCommand q) {
        int id=save("organizations/restore",new Remove(q.organizationId(),q.expectedOrganizationRowVer(),null));
        findById(id);
        confirmed("organizations/restore",id);
        return new RestoreOrganizationResult(id,firm.detail().getShaleClientId(),firm.detail().getName(),firm.version());
    }
    @Override public List<OrganizationDao.OrganizationTypeDefinitionRow> listEffectiveOrganizationTypeDefinitions(int tenant) {
        return request("organization-types",null,Directory.Types.class).items();
    }
    @Override public OrganizationDao.PagedResult<OrganizationDao.DirectoryOrganizationRow> findDirectoryPage(OrganizationDao.OrganizationSearchCriteria q) {
        organizations=request("organizations",q,Organizations.class,listCursor,q.offset());
        return organizations.page();
    }
    @Override public OrganizationDao.PagedResult<OrganizationDao.DirectoryOrganizationRow> findDirectoryPage(int page,int size,String text) {
        throw new IllegalStateException("Authenticated organization criteria required.");
    }
    @Override public Map<Integer,OrganizationDao.OrganizationCardPresentation> findCardPresentations(int tenant,List<Integer> ids) {
        return organizations.cards();
    }

    public OrganizationServicePort organizations() {
        return port(OrganizationServicePort.class,(method,args) -> switch(method) {
            case "listEffectiveOrganizationTypes" -> request("organization-options",null,Definitions.class).items();
            case "findStructuredContactProfile" -> Optional.ofNullable(firm.methods());
            case "getOrganizationTypeProfile" -> Optional.ofNullable(firm.types());
            case "createOrganizationAggregate" -> {
                var q=(CreateOrganizationAggregateCommand)args[0];
                int id=save("organizations/save",new OrganizationEdit(0,null,q.fields(),q.assignments(),
                        (StructuredContactMutation)q.contactMutation()));
                findById(id);
                confirmed("organizations/save",0);
                yield new OrganizationAggregateResult(id,firm.version(),firm.types(),q.fields(),firm.methods());
            }
            case "updateOrganizationAggregate" -> {
                var q=(UpdateOrganizationAggregateCommand)args[0];
                int id=save("organizations/save",new OrganizationEdit(q.organizationId(),q.expectedOrganizationRowVer(),
                        q.fields(),q.assignments(),(StructuredContactMutation)q.contactMutation()));
                findById(id);
                confirmed("organizations/save",id);
                yield new OrganizationAggregateResult(id,firm.version(),firm.types(),q.fields(),firm.methods());
            }
            default -> throw new UnsupportedOperationException("Organization type administration is unavailable.");
        });
    }

    @Override public List<com.shale.core.dto.CaseTimelineEventDto> timeline(int caseId) {
        return request("activity/"+caseId+"/timeline",null,CaseActivity.Timeline.class).items();
    }

    @Override public CaseServicePort updates() {
        return (CaseServicePort) java.lang.reflect.Proxy.newProxyInstance(CaseServicePort.class.getClassLoader(),
                new Class<?>[]{CaseServicePort.class}, (proxy,method,args) -> switch(method.getName()) {
            case "searchCaseUpdates" -> request("activity/updates",
                    new CaseActivity.Filter((com.shale.core.dto.CaseUpdateQuery)args[0]),CaseActivity.Page.class).dto();
            case "listCaseUpdateAuthors" -> request("activity/"+args[0]+"/authors",null,CaseActivity.Authors.class).items();
            case "addCaseNote" -> { save("activity/add",args[0]); yield null; }
            case "updateCaseNote","deleteCaseUpdate" -> {
                try {
                    save(method.getName().equals("updateCaseNote") ? "activity/edit" : "activity/delete",args[0]);
                    yield true;
                } catch(ConcurrentModificationException conflict) {
                    yield false;
                }
            }
            default -> throw new UnsupportedOperationException("Not a case update operation.");
        });
    }

    public ParticipantView participants(int id) {
        return request("participants/"+id,null,ParticipantView.class);
    }

    public Directory.Links participantChoices(String text, boolean firms) {
        return request("participants/choices",new ParticipantView.Lookup(text,firms),Links.class);
    }

    public int createParticipantContact(ContactDao.CreateContactRequest command) {
        return save("participants/contact",command);
    }

    private ParticipantView.Definitions definitions() {
        return request("participants/roles",null,ParticipantView.Definitions.class);
    }

    public CaseServicePort participantService() {
        return (CaseServicePort) java.lang.reflect.Proxy.newProxyInstance(CaseServicePort.class.getClassLoader(),
                new Class<?>[]{CaseServicePort.class}, (proxy,method,args) -> switch(method.getName()) {
            case "partyCatalog" -> request("participants/catalog",null,PartyAssignments.Catalog.class);
            case "listCaseTeamRolesForAdministration" -> definitions().roles();
            case "configurePartyLookup" -> { save("participants/lookup",args[0]); yield null; }
            case "createCaseTeamRole","updateCaseTeamRole" -> {
                int id=save("participants/role",args[0]);
                yield definitions().roles().stream().filter(r -> r.id()==id).findFirst().orElseThrow();
            }
            case "removeCaseTeamRole" -> { save("participants/role/REMOVE",args[0]); yield null; }
            case "restoreCaseTeamRole" -> { save("participants/role/RESTORE",args[0]); yield null; }
            case "resetCaseTeamRoleOverride" -> { save("participants/role/RESET",args[0]); yield null; }
            case "changeParticipant" -> { save("participants/party",args[0]); yield null; }
            case "changePrimary" -> { save("participants/primary",args[0]); yield null; }
            case "restoreTeamMember" -> { save("participants/restore",args[0]); yield null; }
            case "updateCaseTeam" -> participants(save("participants/team",args[0])).team();
            default -> throw new UnsupportedOperationException("Not a participant operation.");
        });
    }

    public SearchResults search(String query,int page) {
        var r=request("search",new Query(query,page,null,null),Matches.class,documentCursor,page);
        paging.accept(r.more());
        return new SearchResults(query,r.cases(),r.deletedCases(),r.caseCardDates(),r.contacts().stream()
                .map(SearchService::credentialAware).toList(),r.organizations(),r.users(),r.tasks(),r.calendarEvents(),List.of());
    }

    @Override public Suggestions suggest(int tenant,String query,boolean deleted,BooleanSupplier valid) {
        return suggest(tenant,query,deleted,valid,ignored -> {});
    }

    @Override public Suggestions suggest(int tenant,String query,boolean deleted,BooleanSupplier valid,
            Consumer<Runnable> cancellation) {
        try {
            var result=session.suggestions(new Query(query,0,null,null),
                    () -> current.getAsBoolean() && valid.getAsBoolean(),cancellation);
            return new Suggestions(result.rows().stream().map(SearchService::suggestionRow).toList(),result.failed());
        } catch (ApiSession.Ended e) {
            javafx.application.Platform.runLater(ended);
            throw new SecurityException("Session ended.");
        } catch (Exception e) {
            return new Suggestions(List.of(),true);
        }
    }

    @Override public boolean available(int tenant,String query,Suggestion row,boolean deleted) {
        var q=new Query(query,0,SuggestionDao.Category.valueOf(row.type().name()),row.id());
        var result=request("suggestions",q,SuggestionDao.Result.class);
        return !result.failed() && result.rows().stream().anyMatch(r->r.id()==row.id() && r.category()==q.category());
    }
}
