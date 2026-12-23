package com.shale.data.dao;

import static com.shale.data.dao.EntityActionAuditEvent.Action.*;
import static com.shale.data.dao.EntityActionAuditEvent.EntityType.*;
import com.shale.core.runtime.DbSessionProvider;
import com.shale.core.service.PartyAssignments.*;
import java.sql.*;
import java.util.*;

/** Writes only migrated associations. All authorization and history checks run on the business connection. */
public final class PartyAssignmentDao {
    private final DbSessionProvider db;
    private final EntityActionAuditDao audit=new EntityActionAuditDao();

    public PartyAssignmentDao(DbSessionProvider db) { this.db=Objects.requireNonNull(db); }

    private interface Work<T> { T run(Connection c) throws SQLException; }

    private <T> T transact(int tenant,int actor,Work<T> work) {
        try(var c=db.requireConnection()) {
            c.setAutoCommit(false);
            try {
                try(var p=c.prepareStatement("""
                    SELECT 1 FROM dbo.Users WHERE id=? AND ShaleClientId=? AND ISNULL(is_deleted,0)=0
                    AND id=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId'))
                    AND ShaleClientId=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId'))""")) {
                    p.setInt(1,actor);
                    p.setInt(2,tenant);
                    try(var r=p.executeQuery()) {
                        if(!r.next()) throw new SecurityException("Authenticated tenant and actor required.");
                    }
                }
                T value=work.run(c);
                c.commit();
                return value;
            } catch(SQLException|RuntimeException e) {
                c.rollback();
                throw e;
            } finally { c.setAutoCommit(true); }
        } catch(SQLException e) {
            throw new IllegalStateException("Party data could not be saved or loaded. Refresh and retry.",e);
        }
    }

    private static void requireCase(Connection c,Context x,boolean write) throws SQLException {
        String lock=write ? " WITH(UPDLOCK,HOLDLOCK)" : "";
        try(var p=c.prepareStatement("SELECT 1 FROM dbo.Cases"+lock+" WHERE Id=? AND ShaleClientId=? AND ISNULL(IsDeleted,0)=0")) {
            p.setLong(1,x.caseId());
            p.setInt(2,x.tenant());
            try(var r=p.executeQuery()) {
                if(!r.next()) throw new SecurityException("Case unavailable.");
            }
        }
    }

    public Catalog catalog(int tenant,int actor) { return transact(tenant,actor,c->loadCatalog(c,tenant)); }

    private record Lookups(Catalog catalog,Map<Long,Integer> roleScopes,Map<Long,Integer> sideScopes) {}

    static Catalog loadCatalog(Connection c,int tenant) throws SQLException { return lookups(c,tenant).catalog(); }

    private static Lookups lookups(Connection c,int tenant) throws SQLException {
        Map<Long,Side> sides=new LinkedHashMap<>();
        Map<Long,Role> roles=new LinkedHashMap<>();
        Map<String,Long> sideKeys=new HashMap<>(), roleKeys=new HashMap<>();
        Map<Long,Integer> rs=new HashMap<>(), ss=new HashMap<>();
        for(boolean role:new boolean[]{false,true}) {
            String sql="SELECT Id,SystemKey,Name,ParticipantColor,ParticipantDescription,ParticipantOrder,ParticipantActive,ParticipantScope"
                +(role ? ",AllowsContact,AllowsOrganization,SuggestedSideKey FROM dbo.PartyRoles" : " FROM dbo.PartySides")
                +" WITH(HOLDLOCK) WHERE ShaleClientId IS NULL OR ShaleClientId=? ORDER BY ShaleClientId DESC,Id";
            try(var p=c.prepareStatement(sql)) {
                p.setInt(1,tenant);
                try(var r=p.executeQuery()) {
                    while(r.next()) {
                        long id=r.getLong(1);
                        String key=r.getString(2), name=r.getString(3), color=r.getString(4), description=r.getString(5);
                        int order=r.getInt(6);
                        boolean active=r.getBoolean(7);
                        (role ? rs : ss).put(id,r.getInt(8));
                        (role ? roleKeys : sideKeys).putIfAbsent(key==null || key.isBlank() ? "#"+id : key,id);
                        if(role) roles.put(id,new Role(id,key,name,color,description,order,active,r.getBoolean(9),r.getBoolean(10),sideKeys.get(r.getString(11))));
                        else sides.put(id,new Side(id,key,name,color,description,order,active));
                    }
                }
            }
        }
        return new Lookups(new Catalog(roles,sides,Set.copyOf(roleKeys.values()),Set.copyOf(sideKeys.values())),rs,ss);
    }

    public List<Entry> list(Context x) {
        return transact(x.tenant(),x.actor(),c->{ requireCase(c,x,false); return read(c,x); });
    }

    private static List<Entry> read(Connection c,Context x) throws SQLException {
        List<Entry> entries=new ArrayList<>();
        try(var p=c.prepareStatement("""
            SELECT p.Id,p.ParticipationVersion,p.ContactId,p.OrganizationId,p.DefaultSideId,p.Notes,p.RemovedAtUtc,
                   a.PartyRoleId,a.OverrideSideId
            FROM dbo.CaseParties p LEFT JOIN dbo.CasePartyAssignments a
              ON a.CasePartyId=p.Id AND a.ShaleClientId=p.ParticipantTenant AND a.CaseId=p.CaseId AND a.RemovedAtUtc IS NULL
            WHERE p.ParticipantTenant=? AND p.CaseId=? ORDER BY p.Id,a.Id""")) {
            p.setInt(1,x.tenant());
            p.setLong(2,x.caseId());
            try(var r=p.executeQuery()) {
                boolean more=r.next();
                while(more) {
                    long id=r.getLong(1),version=r.getLong(2),side=r.getLong(5);
                    Entity entity=r.getObject(3)==null ? new Entity(Kind.ORGANIZATION,r.getLong(4)) : new Entity(Kind.CONTACT,r.getLong(3));
                    String notes=r.getString(6);
                    boolean removed=r.getObject(7)!=null;
                    List<Assignment> roles=new ArrayList<>();
                    do {
                        if(r.getObject(8)!=null) roles.add(new Assignment(r.getLong(8),r.getObject(9)==null ? null : r.getLong(9)));
                        more=r.next();
                    } while(more && r.getLong(1)==id);
                    entries.add(new Entry(id,version,new Participation(entity,side,roles,notes),removed));
                }
            }
        }
        return List.copyOf(entries);
    }

    private static void requireEntity(Connection c,Context x,Entity e,boolean checkDuplicate) throws SQLException {
        boolean contact=e.kind()==Kind.CONTACT;
        String table=contact ? "dbo.Contacts" : "dbo.Organizations";
        try(var p=c.prepareStatement("SELECT 1 FROM "+table+" WITH(HOLDLOCK) WHERE Id=? AND ShaleClientId=? AND ISNULL(IsDeleted,0)=0")) {
            p.setLong(1,e.id());
            p.setInt(2,x.tenant());
            try(var r=p.executeQuery()) {
                if(!r.next()) throw new IllegalArgumentException("The directory entry is unavailable.");
            }
        }
        if(checkDuplicate) try(var p=c.prepareStatement("SELECT 1 FROM dbo.CaseParties WITH(UPDLOCK,HOLDLOCK) WHERE CaseId=? AND "
                +(contact ? "ContactId" : "OrganizationId")+"=? AND MergedIntoPartyId IS NULL AND RemovedAtUtc IS NULL")) {
            p.setLong(1,x.caseId());
            p.setLong(2,e.id());
            try(var r=p.executeQuery()) {
                if(r.next()) throw new IllegalStateException("Already on case. Edit the existing assignment.");
            }
        }
    }

    public void configure(DefinitionChange change) {
        transact(change.tenant(),change.actor(),c->{
            try(var p=c.prepareStatement("SELECT 1 FROM dbo.Users WITH(HOLDLOCK) WHERE id=? AND ShaleClientId=? AND is_admin=1 AND ISNULL(is_deleted,0)=0")) {
                p.setInt(1,change.actor());
                p.setInt(2,change.tenant());
                try(var r=p.executeQuery()) {
                    if(!r.next()) throw new SecurityException("Administrator authorization required.");
                }
            }
            try(var p=c.prepareStatement("""
                    DECLARE @result int;
                    EXEC @result=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=10000;
                    IF @result<0 THROW 51600,'Catalog busy.',1;""")) {
                p.setString(1,"PARTY_CATALOG:"+change.tenant());
                p.executeUpdate();
            }
            var lookup=lookups(c,change.tenant());
            Catalog catalog=lookup.catalog;
            boolean role=change.type()==Lookup.ROLE;
            Role beforeRole=change.previousRole();
            Side beforeSide=change.previousSide();
            long id=beforeRole!=null ? beforeRole.id() : beforeSide!=null ? beforeSide.id() : 0;
            if(beforeRole!=null && (!catalog.effectiveRoles().contains(id) || !beforeRole.equals(catalog.roles().get(id)))) throw stale();
            if(beforeSide!=null && (!catalog.effectiveSides().contains(id) || !beforeSide.equals(catalog.sides().get(id)))) throw stale();
            String key=beforeRole!=null ? beforeRole.key() : beforeSide!=null ? beforeSide.key() : null;
            boolean insert=id==0 || (role ? lookup.roleScopes : lookup.sideScopes).get(id)==0;
            if(insert && id!=0 && (key==null || key.isBlank()))
                throw new IllegalArgumentException("Review this unkeyed global definition first.");
            if(id==0) key="custom_"+UUID.randomUUID().toString().replace("-","");
            for(long other:(role ? catalog.effectiveRoles() : catalog.effectiveSides())) {
                String name=role ? catalog.roles().get(other).name() : catalog.sides().get(other).name();
                if(other!=id && name.strip().equalsIgnoreCase(change.name()))
                    throw new IllegalArgumentException("A definition already has that name.");
            }
            if(!role && !change.active() && ("unspecified".equals(key) || catalog.effectiveSides().stream()
                    .noneMatch(other->other!=id && catalog.sides().get(other).active())))
                throw new IllegalArgumentException("Keep Unspecified and at least one affiliation available.");
            String suggestion=null;
            if(change.suggestion()!=null) {
                Side suggested=catalog.sides().get(change.suggestion());
                if(suggested==null || !suggested.active() || !catalog.effectiveSides().contains(suggested.id()) || suggested.key()==null)
                    throw new IllegalArgumentException("Select an active affiliation.");
                suggestion=suggested.key();
            }
            String table=role ? "dbo.PartyRoles" : "dbo.PartySides";
            String sql=insert ? "INSERT "+table+"(Name,ParticipantDescription,ParticipantColor,ParticipantOrder,ParticipantActive,"
                    +(role ? "AllowsContact,AllowsOrganization,SuggestedSideKey," : "")+"ShaleClientId,SystemKey) OUTPUT inserted.Id VALUES(?,?,?,?,?,"
                    +(role ? "?,?,?," : "")+"?,?)"
                    : "UPDATE "+table+" SET Name=?,ParticipantDescription=?,ParticipantColor=?,ParticipantOrder=?,ParticipantActive=?"
                    +(role ? ",AllowsContact=?,AllowsOrganization=?,SuggestedSideKey=?" : "")+" OUTPUT inserted.Id WHERE ShaleClientId=? AND Id=?";
            long saved;
            try(var p=c.prepareStatement(sql)) {
                int i=1;
                p.setString(i++,change.name());
                p.setString(i++,change.description());
                p.setString(i++,change.color());
                p.setInt(i++,change.order());
                p.setBoolean(i++,change.active());
                if(role) {
                    p.setBoolean(i++,change.contacts());
                    p.setBoolean(i++,change.organizations());
                    p.setString(i++,suggestion);
                }
                p.setInt(i++,change.tenant());
                if(insert) p.setString(i,key); else p.setLong(i,id);
                try(var r=p.executeQuery()) {
                    if(!r.next()) throw stale();
                    saved=r.getLong(1);
                }
            }
            audit.append(c,EntityActionAuditEvent.now(change.tenant(),change.actor(),role ? CASE_PARTY_ROLE : CASE_AFFILIATION,
                    saved,insert ? (id==0 ? CREATED : OVERRIDE_CREATED) : UPDATED,null,null,Map.of()));
            return null;
        });
    }

    public void change(Change change) {
        Context x=change.context();
        transact(x.tenant(),x.actor(),c->{
            persist(c,change);
            return null;
        });
    }

    private long persist(Connection c,Change change) throws SQLException {
        var x=change.context();
            requireCase(c,x,true);
            var lookup=lookups(c,x.tenant());
            var rows=read(c,x);
            Entry old=null;
            if(change.operation()!=Operation.ADD) {
                old=rows.stream().filter(row->row.id()==change.id()).findFirst().orElseThrow(PartyAssignmentDao::stale);
                if(old.version()!=change.expectedVersion() || old.removed()!=(change.operation()==Operation.RESTORE)) throw stale();
            }
            Participation previous=old==null ? null : old.value();
            boolean lifecycle=change.operation()==Operation.REMOVE || change.operation()==Operation.RESTORE;
            Participation value=lifecycle ? previous : change.value();
            if(old==null && rows.stream().anyMatch(row->row.removed() && row.value().entity().equals(value.entity())))
                throw new IllegalStateException("Restore the removed participant instead.");
            if(change.operation()!=Operation.REMOVE) {
                requireEntity(c,x,value.entity(),old==null || old.removed());
                lookup.catalog.validate(previous,value);
            }
            long id=writeParent(c,change,value,lookup);
            if(!lifecycle) reconcile(c,x,id,previous,value,lookup);
            var action=switch(change.operation()){case ADD->ADDED;case EDIT->UPDATED;case REMOVE->REMOVED;case RESTORE->RESTORED;};
            audit.append(c,EntityActionAuditEvent.now(x.tenant(),x.actor(),CASE_PARTY,id,action,CASE,x.caseId(),
                    Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID,x.caseId(),
                           EntityActionAuditEvent.MetadataKey.DEFINITION_ID,value.defaultId())));
            try(var p=c.prepareStatement("UPDATE dbo.Cases SET UpdatedAt=SYSUTCDATETIME() WHERE Id=? AND ShaleClientId=?")) {
                p.setLong(1,x.caseId());
                p.setInt(2,x.tenant());
                if(p.executeUpdate()!=1) throw stale();
            }
        return id;
    }

    // Upgrade only unambiguous legacy associations during an authorized case write.
    // Multiple legacy relationships retain their original primary flags and are left for review.
    void adoptUnique(Connection c,Context x) throws SQLException {
        requireCase(c,x,true);
        var lookup=lookups(c,x.tenant());
        record Candidate(long id,long role,long side) {}
        List<Candidate> candidates=new ArrayList<>();
        try(var p=c.prepareStatement("""
                WITH candidates AS (
                    SELECT p.Id,p.CaseId,p.PartyRoleId,p.Side,p.ContactId,p.OrganizationId,p.ParticipantTenant,
                           COUNT_BIG(*) OVER(PARTITION BY p.ContactId,p.OrganizationId) AS MatchingCount
                    FROM dbo.ActiveCaseParties p WHERE p.CaseId=?
                )
                SELECT p.Id,p.PartyRoleId,p.Side FROM candidates p
                WHERE p.ParticipantTenant IS NULL AND p.MatchingCount=1
                AND ((p.ContactId IS NULL AND EXISTS(SELECT 1 FROM dbo.Organizations o WHERE o.Id=p.OrganizationId AND o.ShaleClientId=?))
                 OR (p.OrganizationId IS NULL AND EXISTS(SELECT 1 FROM dbo.Contacts d WHERE d.Id=p.ContactId AND d.ShaleClientId=?)))""")) {
            p.setLong(1,x.caseId());
            p.setInt(2,x.tenant());
            p.setInt(3,x.tenant());
            try(var r=p.executeQuery()) {
                while(r.next()) {
                    long role=r.getLong(2);
                    if(!lookup.catalog.roles().containsKey(role))continue;
                    String text=Objects.toString(r.getString(3),"").strip();
                    String key=text.isEmpty()?"unspecified":text;
                    Side side=lookup.catalog.effectiveSides().stream().map(lookup.catalog.sides()::get)
                            .filter(d->key.equalsIgnoreCase(d.key())).findFirst().orElse(null);
                    if(side!=null)candidates.add(new Candidate(r.getLong(1),role,side.id()));
                }
            }
        }
        for(var candidate:candidates) {
            try(var p=c.prepareStatement("""
                    UPDATE dbo.CaseParties SET ParticipantTenant=?,DefaultSideId=?,DefaultSideScope=?,ParticipationVersion=1
                    WHERE Id=? AND CaseId=? AND ParticipantTenant IS NULL AND MergedIntoPartyId IS NULL AND RemovedAtUtc IS NULL""")) {
                p.setInt(1,x.tenant());
                p.setLong(2,candidate.side);
                p.setInt(3,lookup.sideScopes.get(candidate.side));
                p.setLong(4,candidate.id);
                p.setLong(5,x.caseId());
                if(p.executeUpdate()!=1)throw stale();
            }
            insertRole(c,x,candidate.id,new Assignment(candidate.role,null),lookup);
            event(c,x,CASE_PARTY,candidate.id,ADDED);
        }
    }

    // Intake and the older Overview contact pickers must share the typed association.
    static Participation withRole(Participation previous, Entity entity, Role role, Side side, String notes, Catalog catalog) {
        if (previous == null)
            return new Participation(entity, side.id(), List.of(new Assignment(role.id(), null)), notes);
        if (notes != null && !notes.isBlank() && previous.notes() != null && !previous.notes().isBlank()
                && !previous.notes().equals(notes))
            throw new IllegalArgumentException("Review conflicting participant notes before combining roles.");
        var roles = new ArrayList<>(previous.roles());
        boolean exists = false;
        for (var assigned : roles) {
            if (!Objects.equals(catalog.roles().get(assigned.roleId()).key(), role.key()) && assigned.roleId()!=role.id()) continue;
            if (assigned.roleId()!=role.id() && (role.key()==null || role.key().isBlank())) continue;
            if (assigned.effective(previous.defaultId()) != side.id())
                throw new IllegalArgumentException("Edit the existing role affiliation in Parties first.");
            exists = true;
        }
        if (!exists) roles.add(new Assignment(role.id(), previous.defaultId()==side.id() ? null : side.id()));
        return new Participation(entity, previous.defaultId(), roles,
                notes == null || notes.isBlank() ? previous.notes() : notes);
    }

    long attach(Connection c, Context x, Entity entity, long roleId, String sideKey, String notes, boolean initialFlag) throws SQLException {
        adoptUnique(c,x);
        var catalog = loadCatalog(c,x.tenant());
        var role = catalog.roles().get(roleId);
        var old = read(c,x).stream().filter(e -> !e.removed() && e.value().entity().equals(entity)).findFirst().orElse(null);
        var side = sideKey == null && old != null ? catalog.sides().get(old.value().defaultId())
                : catalog.effectiveSides().stream().map(catalog.sides()::get)
                    .filter(d -> (sideKey == null ? "unspecified" : sideKey).equalsIgnoreCase(d.key()))
                    .findFirst().orElseThrow(() -> new IllegalArgumentException("Unknown affiliation."));
        var value = withRole(old == null ? null : old.value(),entity,role,side,notes,catalog);
        if (old != null) return persist(c,new Change(x,Operation.EDIT,old.id(),old.version(),value));
        long id = persist(c,new Change(x,Operation.ADD,0,0,value));
        if (initialFlag) {
            try (var p=c.prepareStatement("UPDATE dbo.CaseParties SET IsPrimary=1 WHERE ParticipantTenant=? AND CaseId=? AND Id=?")) {
                p.setInt(1,x.tenant());
                p.setLong(2,x.caseId());
                p.setLong(3,id);
                if (p.executeUpdate()!=1) throw stale();
            }
        }
        return id;
    }

    void selectLegacyContact(Context x, int contact, String key, String side, String notes) {
        transact(x.tenant(),x.actor(),c -> {
            requireCase(c,x,true);
            var catalog=loadCatalog(c,x.tenant());
            var role=catalog.effectiveRoles().stream().map(catalog.roles()::get)
                    .filter(r -> key.equals(r.key())).findFirst().orElseThrow();
            long id=attach(c,x,new Entity(Kind.CONTACT,contact),role.id(),side,notes,false);
            // Keep the original flag on a conflicting legacy bucket. Never overwrite another designation.
            try (var p=c.prepareStatement("""
                    UPDATE dbo.CaseParties SET PartyRoleId=?,IsPrimary=1
                    WHERE ParticipantTenant=? AND CaseId=? AND Id=? AND (ISNULL(IsPrimary,0)=0 OR PartyRoleId=?)""")) {
                p.setLong(1,role.id());
                p.setInt(2,x.tenant());
                p.setLong(3,x.caseId());
                p.setLong(4,id);
                p.setLong(5,role.id());
                if (p.executeUpdate()!=1) throw new IllegalStateException("This participant already holds another legacy designation. Review the case before changing it.");
            }
            try (var p=c.prepareStatement("""
                    UPDATE p SET IsPrimary=0,ParticipationVersion=ParticipationVersion+1,UpdatedAt=SYSUTCDATETIME()
                    OUTPUT inserted.Id
                    FROM dbo.CaseParties p JOIN dbo.EffectiveCasePartyRoles e ON e.Id=p.Id
                    JOIN dbo.PartyRoles r ON r.Id=e.PartyRoleId
                    WHERE p.ParticipantTenant=? AND p.CaseId=? AND p.Id<>? AND e.IsPrimary=1
                    AND r.SystemKey=? AND (? IS NULL OR e.Side=?)""")) {
                p.setInt(1,x.tenant());
                p.setLong(2,x.caseId());
                p.setLong(3,id);
                p.setString(4,key);
                p.setString(5,side);
                p.setString(6,side);
                var changed=new ArrayList<Long>();
                try (var rows=p.executeQuery()) { while(rows.next()) changed.add(rows.getLong(1)); }
                for (long previous:changed) event(c,x,CASE_PARTY,previous,UPDATED);
            }
            return null;
        });
    }

    void syncRepresented(Context x,List<Integer> desired) {
        transact(x.tenant(),x.actor(),c->{
            adoptUnique(c,x);
            var catalog=loadCatalog(c,x.tenant());
            var role=catalog.effectiveRoles().stream().map(catalog.roles()::get).filter(r->"party".equals(r.key())).findFirst().orElseThrow();
            var represented=catalog.effectiveSides().stream().map(catalog.sides()::get).filter(s->"represented".equals(s.key())).findFirst().orElseThrow();
            var pending=new LinkedHashSet<>(desired);
            var rows=read(c,x);
            for(var row:rows) {
                var value=row.value();
                if(row.removed() || value.entity().kind()!=Kind.CONTACT)continue;
                int user=Math.toIntExact(value.entity().id());
                boolean wanted=pending.remove(user);
                var assignments=new ArrayList<>(value.roles());
                boolean matched=assignments.removeIf(a->"party".equals(catalog.roles().get(a.roleId()).key())
                        && "represented".equals(catalog.sides().get(a.effective(value.defaultId())).key()));
                if(matched==wanted)continue;
                if(wanted)assignments.add(new Assignment(role.id(),value.defaultId()==represented.id()?null:represented.id()));
                var next=new Participation(value.entity(),value.defaultId(),assignments,value.notes());
                persist(c,new Change(x,Operation.EDIT,row.id(),row.version(),next));
            }
            for(int id:pending) {
                var value=new Participation(new Entity(Kind.CONTACT,id),represented.id(),List.of(new Assignment(role.id(),null)),null);
                persist(c,new Change(x,Operation.ADD,0,0,value));
            }
            return null;
        });
    }

    private static IllegalStateException stale() { return new IllegalStateException("Participation changed. Reload the case."); }

    private void event(Connection c,Context x,EntityActionAuditEvent.EntityType type,long id,EntityActionAuditEvent.Action action) throws SQLException {
        audit.append(c,EntityActionAuditEvent.now(x.tenant(),x.actor(),type,id,action,CASE,x.caseId(),
                Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID,x.caseId())));
    }

    // The original CK_CaseParties_Side permits only these values or NULL.
    // DefaultSideId remains authoritative for every managed affiliation.
    static String legacySide(Side side) {
        return switch (Objects.toString(side.key(), "").toLowerCase(Locale.ROOT)) {
            case "represented", "opposing", "neutral" -> side.key().toLowerCase(Locale.ROOT);
            default -> null;
        };
    }

    private static long writeParent(Connection c,Change change,Participation value,Lookups lookup) throws SQLException {
        var x=change.context();
        var side=lookup.catalog.sides().get(value.defaultId());
        if(change.operation()==Operation.ADD) {
            try(var p=c.prepareStatement("""
                    INSERT dbo.CaseParties(CaseId,ContactId,OrganizationId,PartyRoleId,Side,IsPrimary,Notes,
                        CreatedAt,UpdatedAt,ParticipantTenant,DefaultSideId,DefaultSideScope,ParticipationVersion)
                    OUTPUT inserted.Id VALUES(?,?,?,?,?,0,?,SYSUTCDATETIME(),SYSUTCDATETIME(),?,?,?,1)""")) {
                p.setLong(1,x.caseId());
                boolean contact=value.entity().kind()==Kind.CONTACT;
                p.setObject(2,contact ? value.entity().id() : null,Types.BIGINT);
                p.setObject(3,contact ? null : value.entity().id(),Types.BIGINT);
                p.setObject(4,value.roles().isEmpty() ? null : value.roles().get(0).roleId(),Types.BIGINT);
                p.setString(5,legacySide(side));
                p.setString(6,value.notes());
                p.setInt(7,x.tenant());
                p.setLong(8,value.defaultId());
                p.setInt(9,lookup.sideScopes.get(value.defaultId()));
                try(var r=p.executeQuery()) {
                    if(!r.next()) throw stale();
                    return r.getLong(1);
                }
            }
        }
        try(var p=c.prepareStatement("""
                INSERT dbo.CasePartyHistory(ShaleClientId,CaseId,CasePartyId,ParticipationVersion,DefaultSideId,
                    Notes,RemovedAtUtc,RemovedByUserId,ArchivedByUserId)
                SELECT ParticipantTenant,CaseId,Id,ParticipationVersion,DefaultSideId,Notes,RemovedAtUtc,RemovedByUserId,?
                FROM dbo.CaseParties WHERE ParticipantTenant=? AND CaseId=? AND Id=? AND ParticipationVersion=?""")) {
            p.setInt(1,x.actor());
            p.setInt(2,x.tenant());
            p.setLong(3,x.caseId());
            p.setLong(4,change.id());
            p.setLong(5,change.expectedVersion());
            if(p.executeUpdate()!=1) throw stale();
        }
        String fields=switch(change.operation()) {
            case EDIT -> "DefaultSideId=?,DefaultSideScope=?,Side=?,Notes=?";
            case REMOVE -> "RemovedAtUtc=SYSUTCDATETIME(),RemovedByUserId=?";
            case RESTORE -> "RemovedAtUtc=NULL,RemovedByUserId=NULL";
            default -> throw stale();
        };
        try(var p=c.prepareStatement("UPDATE dbo.CaseParties SET "+fields+
                ",ParticipationVersion=ParticipationVersion+1,UpdatedAt=SYSUTCDATETIME() WHERE Id=? AND ParticipantTenant=? AND CaseId=? AND ParticipationVersion=?")) {
            int i=1;
            if(change.operation()==Operation.EDIT) {
                p.setLong(i++,value.defaultId());
                p.setInt(i++,lookup.sideScopes.get(value.defaultId()));
                p.setString(i++,legacySide(side));
                p.setString(i++,value.notes());
            } else if(change.operation()==Operation.REMOVE) p.setInt(i++,x.actor());
            p.setLong(i++,change.id());
            p.setInt(i++,x.tenant());
            p.setLong(i++,x.caseId());
            p.setLong(i,change.expectedVersion());
            if(p.executeUpdate()!=1) throw stale();
            return change.id();
        }
    }

    private void reconcile(Connection c,Context x,long id,Participation previous,Participation next,Lookups lookup) throws SQLException {
        List<Assignment> before=previous==null ? List.of() : previous.roles();
        // Close old intervals first so an explicit override change preserves the former value.
        for(var role:before) if(!next.roles().contains(role)) {
            long assignment;
            try(var p=c.prepareStatement("""
                    UPDATE dbo.CasePartyAssignments SET RemovedAtUtc=SYSUTCDATETIME(),RemovedByUserId=?
                    OUTPUT inserted.Id WHERE ShaleClientId=? AND CaseId=? AND CasePartyId=? AND PartyRoleId=? AND RemovedAtUtc IS NULL""")) {
                p.setInt(1,x.actor());
                p.setInt(2,x.tenant());
                p.setLong(3,x.caseId());
                p.setLong(4,id);
                p.setLong(5,role.roleId());
                try(var r=p.executeQuery()) {
                    if(!r.next()) throw stale();
                    assignment=r.getLong(1);
                }
            }
            event(c,x,CASE_PARTY_ASSIGNMENT,assignment,REMOVED);
        }
        for(var role:next.roles()) if(!before.contains(role)) insertRole(c,x,id,role,lookup);
    }

    private void insertRole(Connection c,Context x,long id,Assignment role,Lookups lookup) throws SQLException {
            long assignment;
            try(var p=c.prepareStatement("""
                    INSERT dbo.CasePartyAssignments(ShaleClientId,CaseId,CasePartyId,PartyRoleId,RoleScope,
                        OverrideSideId,OverrideScope,AssignedLabel,CreatedByUserId)
                    OUTPUT inserted.Id VALUES(?,?,?,?,?,?,?,?,?)""")) {
                p.setInt(1,x.tenant());
                p.setLong(2,x.caseId());
                p.setLong(3,id);
                p.setLong(4,role.roleId());
                p.setInt(5,lookup.roleScopes.get(role.roleId()));
                p.setObject(6,role.overrideId(),Types.BIGINT);
                p.setObject(7,role.overrideId()==null ? null : lookup.sideScopes.get(role.overrideId()),Types.INTEGER);
                p.setString(8,lookup.catalog.roles().get(role.roleId()).name());
                p.setInt(9,x.actor());
                try(var r=p.executeQuery()) {
                    if(!r.next()) throw stale();
                    assignment=r.getLong(1);
                }
            }
            event(c,x,CASE_PARTY_ASSIGNMENT,assignment,ADDED);
    }
}
