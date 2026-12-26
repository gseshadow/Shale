package com.shale.server.controller;

import com.shale.core.runtime.DbSessionProvider;
import com.shale.core.service.ContactServicePort.*;
import com.shale.core.service.OrganizationServicePort.*;
import com.shale.data.dao.*;
import com.shale.data.dao.Directory.*;
import com.shale.data.service.adapter.*;
import com.shale.server.runtime.*;
import java.sql.*;
import java.util.*;
import java.lang.reflect.InvocationTargetException;
import java.security.MessageDigest;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static com.shale.data.dao.DirectoryRanking.*;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/workspace/directory")
public final class DirectoryController {
    private final ServerRuntimeSessionState sessions;
    private final DbSessionProvider db;
    private final ObjectMapper json;

    public DirectoryController(ServerRuntimeSessionState sessions, DbSessionProvider db, ObjectMapper json) {
        this.sessions = sessions;
        this.db = db;
        this.json = json;
    }

    private static ResponseStatusException error(HttpStatus code) { return new ResponseStatusException(code); }
    static void bounds(int page, int size, String text) {
        if (page < 0 || size < 1 || size > 100 || (long)page * size > 1_000_000
                || (text != null && text.length() > 512)) throw error(HttpStatus.BAD_REQUEST);
    }

    @FunctionalInterface private interface Work<T> { T apply(Unit u) throws Exception; }

    private final DirectorySearchCache searchCache=new DirectorySearchCache();
    private final UUID generation=UUID.randomUUID();

    private static long version(Connection c) throws SQLException {
        try(var ps=c.prepareStatement("EXEC dbo.DirectoryCommitVersion");var rs=ps.executeQuery()) {
            if(!rs.next()) throw new SQLException("Missing directory version");
            long value=rs.getLong(1);
            if(rs.wasNull()) throw new SQLException("Missing directory version");
            return value;
        }
    }

    private <T> ResponseEntity<T> run(Work<T> work) { return run(false,work); }
    private <T> ResponseEntity<T> collection(Work<T> work) { return run(true,work); }

    private <T> ResponseEntity<T> run(boolean paged,Work<T> work) {
        var actor = sessions.requirePrincipal();
        try (var c = db.requireConnection()) {
            c.setAutoCommit(false);
            try {
                long stamp=paged ? version(c) : 0;
                var u = new Unit(c, actor);
                u.version=stamp;
                var result = work.apply(u);
                if (u.failed) throw error(HttpStatus.CONFLICT);
                sessions.fenceDesktopWrite(c, actor);
                var response=ResponseEntity.ok().cacheControl(CacheControl.noStore());
                if(paged) {
                    if(version(c)!=stamp) throw error(HttpStatus.PRECONDITION_FAILED);
                    String key=generation+"/"+u.tenant+"/"+u.actor+"/"+u.admin+"/"+stamp;
                    response.header("X-Shale-Directory-Revision",HexFormat.of().formatHex(
                            MessageDigest.getInstance("SHA-256").digest(key.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
                }
                c.commit();
                return response.body(result);
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        } catch (ResponseStatusException e) { throw e; }
        catch (SecurityException e) { throw error(HttpStatus.FORBIDDEN); }
        catch (IllegalArgumentException e) { throw error(HttpStatus.BAD_REQUEST); }
        catch (IllegalStateException e) {
            throw error(e.getCause()==null ? HttpStatus.CONFLICT : HttpStatus.INTERNAL_SERVER_ERROR);
        } catch (Exception e) { throw error(HttpStatus.INTERNAL_SERVER_ERROR); }
    }

    // Existing aggregate DAOs own their transaction when called alone. Enlist their
    // connections here so the audit, receipt and session check share one commit.
    private static final class Unit {
        final Connection c;
        final int tenant, actor;
        final boolean admin;
        final DbSessionProvider local;
        final ContactDao people;
        final OrganizationDao firms;
        final CaseSummaryDao cases;
        final ContactServiceAdapter contacts;
        final OrganizationServiceAdapter organizations;
        boolean failed;
        long version;

        Unit(Connection c, ServerPrincipal p) throws SQLException {
            this.c = c;
            tenant = p.shaleClientId();
            actor = p.userId();
            try (var ps = c.prepareStatement("""
                    SELECT is_admin FROM dbo.Users WITH(HOLDLOCK)
                    WHERE ShaleClientId=? AND Id=? AND ISNULL(is_deleted,0)=0 AND ISNULL(IsRemoved,0)=0
                      AND Id=CAST(SESSION_CONTEXT(N'PrincipalUserId') AS int)
                      AND ShaleClientId=CAST(SESSION_CONTEXT(N'ShaleClientId') AS int)
                    """)) {
                ps.setInt(1,tenant); ps.setInt(2,actor);
                try (var rs = ps.executeQuery()) {
                    if (!rs.next()) throw error(HttpStatus.FORBIDDEN);
                    admin = rs.getBoolean(1);
                }
            }
            local = () -> (Connection) java.lang.reflect.Proxy.newProxyInstance(
                    Connection.class.getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "close", "commit", "setAutoCommit" -> { return null; }
                    case "rollback" -> { failed = true; return null; }
                    default -> {
                        try { return method.invoke(c,args); }
                        catch (InvocationTargetException e) { throw e.getCause(); }
                    }
                }
            });
            people = new ContactDao(local);
            firms = new OrganizationDao(local);
            cases = new CaseSummaryDao(local);
            contacts = new ContactServiceAdapter(people);
            organizations = new OrganizationServiceAdapter(firms,cases);
        }

        Related related(List<CaseSummaryDao.RelatedCaseRow> rows) {
            boolean more = rows.size()>100;
            if (more) rows = rows.subList(0,100);
            return new Related(rows,cases.resolveCardDates(rows.stream().map(r -> r.summary().caseId()).toList(),tenant,actor),more);
        }
    }

    @GetMapping("/contact-options")
    public ResponseEntity<Options> options() {
        return run(u -> new Options(u.contacts.getEffectiveContactTypes(u.tenant),
                u.contacts.getEffectiveSpecialties(u.tenant),u.contacts.getEffectiveCredentialDefinitions(u.tenant)));
    }

    @PostMapping("/contacts")
    public ResponseEntity<DirectoryPage> contacts(@RequestBody Contacts q) {
        bounds(q.page(),q.size(),q.text());
        var f = Objects.requireNonNullElse(q.filters(),DirectoryFilters.EMPTY);
        if (f.contactTypeIds().size()+f.specialtyIds().size()+f.credentialIds().size()>300)
            throw error(HttpStatus.BAD_REQUEST);
        return collection(u -> u.contacts.getContactDirectoryPage(u.tenant,u.actor,q.page(),q.size(),q.text(),f));
    }

    @GetMapping("/related/{kind}/{id}/{offset}")
    public ResponseEntity<Related> related(@PathVariable("kind") String kind,@PathVariable("id") int id,
            @PathVariable("offset") int offset) {
        if (id<=0 || offset<0 || offset%100!=0 || !Set.of("contacts","organizations").contains(kind))
            throw error(HttpStatus.BAD_REQUEST);
        return collection(u -> u.related(u.cases.relatedPage(u.tenant,id,kind.equals("contacts"),offset)));
    }

    @GetMapping("/contacts/{id}")
    public ResponseEntity<Person> contact(@PathVariable("id") int id) {
        return collection(u -> {
            var detail = u.people.findById(id,u.tenant);
            if (detail == null || detail.deleted() || detail.shaleClientId()!=u.tenant) throw error(HttpStatus.NOT_FOUND);
            var related = u.related(u.cases.relatedPage(u.tenant,id,true,0));

            new AuditLogDao(u.local).appendPhiWriteAudit(u.actor,4,(long)id,"Contact.View.Read",4,
                    "action=READ;screen=Contact.View",null);
            return new Person(detail,u.contacts.getClassificationProfile(id,u.tenant).orElseThrow(
                    () -> error(HttpStatus.NOT_FOUND)),related);
        });
    }

    @GetMapping("/contacts/{id}/shared-links/{page}")
    public ResponseEntity<SharedLinks> sharedLinks(@PathVariable("id") int id,@PathVariable("page") int page) {
        bounds(page,50,null);
        return collection(u -> new SharedLinks(new CaseDao(u.local).sharedLinks(id,u.tenant,page*50)));
    }

    @GetMapping("/organization-types")
    public ResponseEntity<Directory.Types> types() {
        return run(u -> new Directory.Types(u.firms.listEffectiveOrganizationTypeDefinitions(u.tenant)));
    }

    @GetMapping("/organization-options")
    public ResponseEntity<Definitions> definitions() {
        return run(u -> new Definitions(u.organizations.listEffectiveOrganizationTypes(u.tenant)));
    }

    @PostMapping("/organizations")
    public ResponseEntity<Organizations> organizations(@RequestBody OrganizationDao.OrganizationSearchCriteria q) {
        if (q.pageSize()<=0 || q.offset()<0 || q.offset()%q.pageSize()!=0 || q.organizationTypeIds().size()>300)
            throw error(HttpStatus.BAD_REQUEST);
        bounds(q.offset()/q.pageSize(),q.pageSize(),q.searchText());
        return collection(u -> {
            if (q.lifecycleMode()==OrganizationDao.OrganizationLifecycleMode.REMOVED_ONLY && !u.admin)
                throw error(HttpStatus.FORBIDDEN);
            var page = u.firms.findDirectoryPage(new OrganizationDao.OrganizationSearchCriteria(u.tenant,
                    q.searchText(),q.organizationTypeIds(),q.sortField(),q.sortDirection(),q.lifecycleMode(),q.offset(),q.pageSize()));
            return new Organizations(page,u.firms.findCardPresentations(u.tenant,page.items().stream()
                    .map(OrganizationDao.DirectoryOrganizationRow::id).toList()));
        });
    }

    @GetMapping("/organizations/{id}")
    public ResponseEntity<Firm> organization(@PathVariable("id") int id) {
        return collection(u -> {
            var org = u.firms.findById(id);
            if (org==null || org.isDeleted() || !Objects.equals(org.getShaleClientId(),u.tenant))
                throw error(HttpStatus.NOT_FOUND);
            return new Firm(org,u.firms.findOrganizationRowVer(id,u.tenant),
                    u.organizations.getOrganizationTypeProfile(id,u.tenant).orElse(null),
                    u.organizations.findStructuredContactProfile(u.tenant,id).orElse(null),
                    u.related(u.cases.relatedPage(u.tenant,id,false,0)));
        });
    }

    @PostMapping("/suggestions")
    public ResponseEntity<SuggestionDao.Result> suggestions(@RequestBody Query q) {
        bounds(q.page(),5,q.text());
        return run(u -> new SuggestionDao(u.local).search(u.tenant,q.text(),u.admin,3,18,q.category(),q.id(),
                () -> !Thread.currentThread().isInterrupted(),ignored -> {}));
    }

    private static <T> List<T> page(List<T> values) { return values.subList(0,Math.min(4,values.size())); }

    @PostMapping("/search")
    public ResponseEntity<Matches> search(@RequestBody Query q) {
        bounds(q.page(),5,q.text());
        if (q.text()==null || q.text().isBlank()) throw error(HttpStatus.BAD_REQUEST);
        return collection(u -> {

            String term = q.text().strip();
            var query=SearchQuery.from(term);
            int offset=q.page()*4;
            var scope=new DirectorySearchCache.Scope(u.tenant,u.actor,u.admin,u.version,
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
                            term.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
            List<CaseSummaryDao.SearchCaseRow> cases=searchCache.page(scope,"cases",offset, limit -> u.cases.searchActiveByName(u.tenant,term,limit),
                    r -> scoreCase(r,query),r -> r.summary().caseName(),r -> Long.toString(r.summary().caseId()));
            List<CaseSummaryDao.DeletedCaseRow> deleted=u.admin ? searchCache.page(scope,"deleted",offset,limit -> u.cases.searchDeletedByName(u.tenant,term,limit),
                    r -> scoreDeletedCase(r,query),r -> r.summary().caseName(),r -> Long.toString(r.summary().caseId())) : List.of();
            List<ContactDao.DirectoryContactRow> people=searchCache.page(scope,"contacts",offset,limit -> u.people.searchContacts(u.tenant,term,limit),
                    r -> scoreContact(r,query),r -> credentialAware(r).displayName(),r -> Integer.toString(r.id()));
            List<com.shale.core.model.Organization> firms=searchCache.page(scope,"orgs",offset,limit -> u.firms.searchOrganizations(term,limit),
                    r -> scoreOrganization(r,query),r -> r.getName(),r -> Integer.toString(r.getId()));
            List<UserDao.DirectoryUserRow> users=searchCache.page(scope,"users",offset,limit -> new UserDao(u.local).searchUsers(u.tenant,term,limit),
                    r -> scoreUser(r,query),r -> r.displayName(),r -> Integer.toString(r.id()));
            List<TaskDao.GlobalSearchTaskRow> tasks=searchCache.page(scope,"tasks",offset,limit -> new TaskDao(u.local).searchTasks(u.tenant,term,limit),
                    r -> weightedTextScore(query,r.title(),CASE_NAME_WEIGHT),r -> r.title(),r -> Long.toString(r.taskId()));
            List<CalendarEventDao.GlobalSearchCalendarEventRow> events=searchCache.page(scope,"events",offset,limit -> new CalendarEventDao(u.local).searchCalendarEvents(u.tenant,term,limit),
                    r -> weightedTextScore(query,r.title(),CASE_NAME_WEIGHT),r -> r.title(),r -> Integer.toString(r.calendarEventId()));
            var ids = java.util.stream.Stream.of(cases.stream().map(r->r.summary().caseId()),
                    deleted.stream().map(r->r.summary().caseId()),tasks.stream().map(TaskDao.GlobalSearchTaskRow::caseId))
                    .flatMap(java.util.function.Function.identity()).filter(id->id>0).distinct().toList();
            return new Matches(page(cases),page(deleted),u.cases.resolveCardDates(ids,u.tenant,u.actor),
                    page(people),page(firms),page(users),page(tasks),page(events),
                    List.of(cases,deleted,people,firms,users,tasks,events).stream().anyMatch(v->v.size()>4));
        });
    }

    @FunctionalInterface private interface Mutation { int apply(Unit u) throws Exception; }

    private ResponseEntity<Receipt> write(UUID request, String operation, Object command, boolean admin, Mutation mutation) {
        return run(u -> {
            if (admin && !u.admin) throw error(HttpStatus.FORBIDDEN);
            var payload = json.writeValueAsBytes(List.of(operation,command));
            if (payload.length>512_000) throw error(HttpStatus.PAYLOAD_TOO_LARGE);
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(payload);
            try (var q = u.c.prepareStatement("""
                    SELECT PayloadHash,EntityId FROM dbo.DirectoryReceipts WITH(UPDLOCK,HOLDLOCK)
                    WHERE ShaleClientId=? AND ActorId=? AND RequestId=?
                    """)) {
                q.setInt(1,u.tenant); q.setInt(2,u.actor); q.setObject(3,request);
                try (var r = q.executeQuery()) {
                    if (r.next()) {
                        if (!MessageDigest.isEqual(hash,r.getBytes(1))) throw error(HttpStatus.CONFLICT);
                        return new Receipt(r.getInt(2),true);
                    }
                }
            }
            int id = mutation.apply(u);
            if (id<=0) throw error(HttpStatus.CONFLICT);
            try (var q = u.c.prepareStatement("""
                    INSERT dbo.DirectoryReceipts(ShaleClientId,ActorId,RequestId,PayloadHash,EntityId)
                    VALUES(?,?,?,?,?)
                    """)) {
                q.setInt(1,u.tenant); q.setInt(2,u.actor); q.setObject(3,request);
                q.setBytes(4,hash); q.setInt(5,id);
                if (q.executeUpdate()!=1) throw error(HttpStatus.CONFLICT);
            }
            return new Receipt(id,false);
        });
    }

    @GetMapping("/revision/{kind}/{id}")
    public ResponseEntity<Revision> revision(@PathVariable("kind") String kind,@PathVariable("id") int id) {
        if(id<=0 || !Set.of("contacts","organizations").contains(kind)) throw error(HttpStatus.BAD_REQUEST);
        return run(u -> {
            boolean person="contacts".equals(kind);
            String sql=person ? """
                    SELECT p.UpdatedAt,o.Name FROM dbo.Contacts p
                    LEFT JOIN dbo.Organizations o ON o.Id=p.OrganizationId AND o.ShaleClientId=p.ShaleClientId
                        AND ISNULL(o.IsDeleted,0)=0
                    WHERE p.ShaleClientId=? AND p.Id=? AND ISNULL(p.IsDeleted,0)=0
                    """ : """
                    SELECT RowVer FROM dbo.Organizations
                    WHERE ShaleClientId=? AND Id=? AND ISNULL(IsDeleted,0)=0
                    """;
            try(var q=u.c.prepareStatement(sql)){
                q.setInt(1,u.tenant);
                q.setInt(2,id);
                try(var row=q.executeQuery()){
                    if(!row.next()) return new Revision(null,null,null);
                    if(!person) return new Revision(null,row.getBytes(1),null);
                    var stamp=row.getTimestamp(1);
                    return new Revision(stamp==null?null:stamp.toInstant(),null,row.getString(2));
                }
            }
        });
    }

    @GetMapping("/contacts/{id}/organization")
    public ResponseEntity<Links> employer(@PathVariable("id") int id) {
        return run(u -> {
            try (var q=u.c.prepareStatement("""
                    SELECT o.Id,o.Name FROM dbo.Contacts p JOIN dbo.Organizations o
                      ON p.OrganizationId=o.Id AND p.ShaleClientId=o.ShaleClientId
                    WHERE p.ShaleClientId=? AND p.Id=? AND ISNULL(p.IsDeleted,0)=0 AND ISNULL(o.IsDeleted,0)=0
                    """)) {
                q.setInt(1,u.tenant); q.setInt(2,id);
                try(var r=q.executeQuery()) {
                    return new Links(r.next() ? List.of(new Entry(r.getInt(1),r.getString(2))) : List.of(),false);
                }
            }
        });
    }

    @GetMapping("/organizations/{id}/contacts/{offset}")
    public ResponseEntity<Links> members(@PathVariable("id") int id,@PathVariable("offset") int offset) {
        if (offset<0 || offset>1000000 || offset%20!=0) throw error(HttpStatus.BAD_REQUEST);
        return collection(u -> {
            var result=new ArrayList<Entry>();
            try (var q=u.c.prepareStatement("""
                    SELECT p.Id,COALESCE(NULLIF(p.Name,''),CONCAT(p.FirstName,' ',p.LastName))
                    FROM dbo.Contacts p JOIN dbo.Organizations o
                      ON p.OrganizationId=o.Id AND p.ShaleClientId=o.ShaleClientId
                    WHERE p.ShaleClientId=? AND o.Id=? AND ISNULL(p.IsDeleted,0)=0 AND ISNULL(o.IsDeleted,0)=0
                    ORDER BY p.LastName,p.FirstName,p.Id OFFSET ? ROWS FETCH NEXT 21 ROWS ONLY
                    """)) {
                q.setInt(1,u.tenant); q.setInt(2,id); q.setInt(3,offset);
                try(var r=q.executeQuery()) {
                    while(r.next()) result.add(new Entry(r.getInt(1),r.getString(2)));
                }
            }
            boolean more=result.size()>20;
            if(more) result.removeLast();
            return new Links(result,more);
        });
    }

    @PostMapping("/contacts/organization/{request}")
    public ResponseEntity<Receipt> affiliation(@PathVariable("request") UUID request,@RequestBody Affiliation change) {
        if (change.updated()==null || change.id()<=0) throw error(HttpStatus.BAD_REQUEST);
        return write(request,"contact-organization",change,false,u -> {
            if (change.organization()!=null) {
                try(var check=u.c.prepareStatement("""
                        SELECT Id FROM dbo.Organizations WITH(HOLDLOCK)
                        WHERE ShaleClientId=? AND Id=? AND ISNULL(IsDeleted,0)=0
                        """)) {
                    check.setInt(1,u.tenant); check.setInt(2,change.organization());
                    try(var r=check.executeQuery()) {
                        if (!r.next()) throw error(HttpStatus.NOT_FOUND);
                    }
                }
            }
            try (var q=u.c.prepareStatement("""
                    UPDATE dbo.Contacts SET OrganizationId=?,UpdatedAt=SYSUTCDATETIME()
                    WHERE ShaleClientId=? AND Id=? AND ISNULL(IsDeleted,0)=0 AND UpdatedAt=?
                      AND ISNULL(OrganizationId,0)<>?
                    """)) {
                q.setObject(1,change.organization(),java.sql.Types.INTEGER);
                q.setInt(2,u.tenant); q.setInt(3,change.id());
                q.setTimestamp(4,Timestamp.from(change.updated()));
                q.setInt(5,Objects.requireNonNullElse(change.organization(),0));
                if(q.executeUpdate()!=1) throw error(HttpStatus.CONFLICT);
            }
            new EntityActionAuditDao().append(u.c,EntityActionAuditEvent.now(u.tenant,u.actor,
                    EntityActionAuditEvent.EntityType.CONTACT,change.id(),EntityActionAuditEvent.Action.UPDATED,null,null,
                    Map.of(EntityActionAuditEvent.MetadataKey.CONTACT_ID,change.id())));
            return change.id();
        });
    }

    @PostMapping("/contacts/create/{request}")
    public ResponseEntity<Receipt> create(@PathVariable("request") UUID request,@RequestBody CreateContactProfileCommand q) {
        return write(request,"create-contact",q,false,u -> u.contacts.createContactProfile(
                new CreateContactProfileCommand(u.tenant,u.actor,q.displayName(),q.structuredName(),q.dateOfBirth(),
                    q.condition(),q.notes(),q.deceased(),q.contactTypes(),q.specialties(),q.credentials(),
                    q.phoneNumbers(),q.emailAddresses(),q.addresses())).profile().contactId());
    }

    @PostMapping("/contacts/edit/{request}")
    public ResponseEntity<Receipt> edit(@PathVariable("request") UUID request,@RequestBody UpdateContactProfileCommand q) {
        if (q.contactId()<=0 || q.expectedContactUpdatedAt()==null) throw error(HttpStatus.BAD_REQUEST);
        return write(request,"edit-contact",q,false,u -> u.contacts.updateContactProfile(
                new UpdateContactProfileCommand(q.contactId(),u.tenant,u.actor,q.displayName(),q.structuredName(),
                    q.dateOfBirth(),q.condition(),q.notes(),q.deceased(),q.expectedContactUpdatedAt(),
                    q.contactTypes(),q.specialties(),q.credentials(),q.phoneNumbers(),q.emailAddresses(),q.addresses()))
                .profile().contactId());
    }

    @PostMapping("/contacts/remove/{request}")
    public ResponseEntity<Receipt> remove(@PathVariable("request") UUID request,@RequestBody Remove q) {
        return write(request,"remove-contact",q,true,u -> {
            if (q.updated()==null) throw error(HttpStatus.BAD_REQUEST);
            try (var check=u.c.prepareStatement("""
                    SELECT UpdatedAt FROM dbo.Contacts WITH(UPDLOCK,HOLDLOCK)
                    WHERE Id=? AND ShaleClientId=? AND ISNULL(IsDeleted,0)=0
                    """)) {
                check.setInt(1,q.id()); check.setInt(2,u.tenant);
                try (var row=check.executeQuery()) {
                    if (!row.next()) throw error(HttpStatus.NOT_FOUND);
                    if (!q.updated().equals(row.getTimestamp(1).toInstant())) throw error(HttpStatus.CONFLICT);
                }
            }
            return u.people.softDeleteContact(q.id(),u.tenant) ? q.id() : 0;
        });
    }

    @PostMapping("/organizations/save/{request}")
    public ResponseEntity<Receipt> save(@PathVariable("request") UUID request,@RequestBody OrganizationEdit q) {
        if (q.id()<0 || q.methods()==null || q.assignments()==null || (q.id()>0 && q.version()==null))
            throw error(HttpStatus.BAD_REQUEST);
        return write(request,"save-organization",q,false,u -> q.id()==0
                ? u.organizations.createOrganizationAggregate(new CreateOrganizationAggregateCommand(
                    u.tenant,u.actor,q.fields(),q.assignments(),q.methods())).organizationId()
                : u.organizations.updateOrganizationAggregate(new UpdateOrganizationAggregateCommand(
                    q.id(),u.tenant,u.actor,q.version(),q.fields(),q.assignments(),q.methods())).organizationId());
    }

    @PostMapping("/organizations/remove/{request}")
    public ResponseEntity<Receipt> removeOrganization(@PathVariable("request") UUID request,@RequestBody Remove q) {
        return write(request,"remove-organization",q,true,u -> {
            try (var check=u.c.prepareStatement("""
                    SELECT RowVer FROM dbo.Organizations WITH(UPDLOCK,HOLDLOCK)
                    WHERE Id=? AND ShaleClientId=? AND ISNULL(IsDeleted,0)=0
                    """)) {
                check.setInt(1,q.id()); check.setInt(2,u.tenant);
                try (var row=check.executeQuery()) {
                    if (!row.next()) throw error(HttpStatus.NOT_FOUND);
                    if (!Arrays.equals(q.version(),row.getBytes(1))) throw error(HttpStatus.CONFLICT);
                }
            }
            return u.firms.softDeleteOrganization(q.id(),u.tenant) ? q.id() : 0;
        });
    }

    @PostMapping("/organizations/restore/{request}")
    public ResponseEntity<Receipt> restore(@PathVariable("request") UUID request,@RequestBody Remove q) {
        return write(request,"restore-organization",q,true,u -> u.firms.restoreOrganization(
                new RestoreOrganizationCommand(u.tenant,u.actor,q.id(),q.version())).organizationId());
    }
}
