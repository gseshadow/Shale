package com.shale.desktop.session;

import com.shale.core.model.Organization;
import com.shale.core.service.*;
import com.shale.core.service.ContactServicePort.*;
import com.shale.core.service.OrganizationServicePort.*;
import com.shale.data.dao.*;
import com.shale.data.dao.Directory.*;
import com.shale.ui.component.UniversalSearchPopup;
import com.shale.ui.services.ContactDetailService;
import com.shale.ui.services.SearchService;
import com.shale.ui.services.SearchService.*;
import java.util.*;
import java.util.function.*;

/** Per-document bridge. Only the fixed REST contracts below can cross the network. */
public final class DirectoryClient implements UniversalSearchPopup.Source, OrganizationRecords, ContactDetailService.Remote {
    private final ApiSession session;
    private final Runnable ended;
    private final BooleanSupplier current;
    private Options options;
    private volatile Person person;
    private volatile Firm firm;
    private volatile Organizations organizations;
    private volatile Related related;
    private final Consumer<Boolean> paging;
    private final int offset;
    private UUID pending;
    private Object command;
    private String operation;

    public DirectoryClient(ApiSession session, BooleanSupplier current, Runnable ended, int page, Consumer<Boolean> paging) {
        this.session = session;
        this.current = current;
        this.ended = ended;
        this.offset = page * 100;
        this.paging = paging;
    }

    private <T> T request(String route,Object value,Class<T> type) {
        if (!current.getAsBoolean()) throw new IllegalStateException("Document closed.");
        try {
            var result = session.directory(route,value,type);
            if (!current.getAsBoolean()) throw new IllegalStateException();
            return result;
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

    private synchronized int save(String route,Object value) {
        String payload=session.directoryPayload(value);
        if (pending==null) {
            pending=UUID.randomUUID();
            operation=route;
            command=payload;
        } else if (!operation.equals(route) || !payload.equals(command)) {
            throw new IllegalStateException("Previous save uncertain. Verify the directory before changing this request.");
        }
        try {
            var receipt=request(route+"/"+pending,value,Receipt.class);
            if (route.endsWith("/remove") || route.endsWith("/organization")) confirmed();
            return receipt.id();
        } catch (SecurityException | ConcurrentModificationException | IllegalArgumentException e) {
            pending=null;
            command=null;
            throw e;
        }
    }

    private synchronized void confirmed() {
        pending=null;
        command=null;
    }

    private Options options() {
        if (options==null) options=request("contact-options",null,Options.class);
        return options;
    }

    private Related related(String kind,int id,Related first) {
        var result=offset==0 ? first : request("related/"+kind+"/"+id+"/"+offset,null,Related.class);
        paging.accept(result.more());
        return result;
    }

    @Override public ContactDetailService.ContactDetailSnapshot load(int id) {
        person=request("contacts/"+id,null,Person.class);
        related=related("contacts",id,person.related());
        return new ContactDetailService.ContactDetailSnapshot(person.detail(),related.cases());
    }

    @Override public boolean remove(int id) {
        return save("contacts/remove",new Remove(id,null,person.detail().updatedAt()))==id;
    }

    private ContactProfileMutationResult changed(String operation,Object command) {
        int id=save(operation,command);
        person=request("contacts/"+id,null,Person.class);
        confirmed();
        return new ContactProfileMutationResult(person.profile(),person.detail().updatedAt());
    }

    // Existing editors depend on wide service ports. Restrict the local bridge to
    // screen operations and fail explicitly on any unmounted administration flow.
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
                    (String)args[4],(DirectoryFilters)args[5]),DirectoryPage.class);
            case "getEffectiveContactTypes" -> options().types();
            case "getEffectiveSpecialties" -> options().specialties();
            case "getEffectiveCredentialDefinitions" -> options().credentials();
            case "getClassificationProfile" -> Optional.of(person.profile());
            case "createContactProfile" -> changed("contacts/create",args[0]);
            case "updateContactProfile" -> changed("contacts/edit",args[0]);
            default -> throw new UnsupportedOperationException("Classification administration is unavailable.");
        });
    }

    public Links employer(int id) { return request("contacts/"+id+"/organization",null,Links.class); }
    public Links members(int id,int offset) { return request("organizations/"+id+"/contacts/"+offset,null,Links.class); }

    public Links choices(String text,int index,boolean firms) {
        if (!firms) {
            var people=request("contacts",new Contacts(index,20,text,DirectoryFilters.EMPTY),DirectoryPage.class);
            return new Links(people.items().stream().map(r->new Entry(r.id(),r.displayName())).toList(),
                    (index+1)*20L<people.total());
        }
        var query=new OrganizationDao.OrganizationSearchCriteria(session.directoryTenant(),text,List.of(),OrganizationDao.DirectorySort.NAME,
                OrganizationDao.SortDirection.ASC,index*20,20);
        var page=request("organizations",query,Organizations.class).page();
        return new Links(page.items().stream().map(r->new Entry(r.id(),r.name(),r.phone(),r.email())).toList(),(index+1)*20L<page.total());
    }

    public void affiliate(int id,Integer org) {
        var snapshot=person;
        if(snapshot==null || snapshot.detail().id()!=id) throw new IllegalStateException("Contact unavailable.");
        save("contacts/organization",new Affiliation(id,org,snapshot.detail().updatedAt()));
    }

    public CaseServicePort cases() {
        return port(CaseServicePort.class,(method,args) -> switch(method) {
            case "resolveCaseDatePresentations" -> related.dates();
            case "listCaseLinksSharedWithContact" -> person.links();
            default -> throw new UnsupportedOperationException("Case operation unavailable.");
        });
    }

    @Override public Organization findById(int id) {
        firm=request("organizations/"+id,null,Firm.class);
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
        confirmed();
        return new RestoreOrganizationResult(id,firm.detail().getShaleClientId(),firm.detail().getName(),firm.version());
    }
    @Override public List<OrganizationDao.OrganizationTypeDefinitionRow> listEffectiveOrganizationTypeDefinitions(int tenant) {
        return request("organization-types",null,Directory.Types.class).items();
    }
    @Override public OrganizationDao.PagedResult<OrganizationDao.DirectoryOrganizationRow> findDirectoryPage(OrganizationDao.OrganizationSearchCriteria q) {
        organizations=request("organizations",q,Organizations.class);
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
                confirmed();
                yield new OrganizationAggregateResult(id,firm.version(),firm.types(),q.fields(),firm.methods());
            }
            case "updateOrganizationAggregate" -> {
                var q=(UpdateOrganizationAggregateCommand)args[0];
                int id=save("organizations/save",new OrganizationEdit(q.organizationId(),q.expectedOrganizationRowVer(),
                        q.fields(),q.assignments(),(StructuredContactMutation)q.contactMutation()));
                findById(id);
                confirmed();
                yield new OrganizationAggregateResult(id,firm.version(),firm.types(),q.fields(),firm.methods());
            }
            default -> throw new UnsupportedOperationException("Organization type administration is unavailable.");
        });
    }

    public SearchResults search(String query,int page) {
        var r=request("search",new Query(query,page,null,null),Matches.class);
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
