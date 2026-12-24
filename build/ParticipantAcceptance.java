import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import com.shale.core.service.PartyAssignments.*;
import com.shale.core.service.CaseServicePort.*;
import com.shale.data.dao.CaseDao;
import com.shale.data.service.adapter.CaseServiceAdapter;

/** Opt-in test for the two synthetic acceptance tenants only. */
public class ParticipantAcceptance {
    private static final String DATABASE = "catalog".equals(System.getProperty("participant.fixture"))
            ? "ShaleDev_Participants_Catalog2037" : Boolean.getBoolean("participant.stage320")
            ? "ShaleDev_Participants_Stage320" : "ShaleDev_Participants";
    static final Context X=new Context(1,1,1);
    static Connection open(int tenant,int actor) {
        try {
            var c=DriverManager.getConnection("jdbc:sqlserver://127.0.0.1:51433;databaseName="+DATABASE+";encrypt=true;trustServerCertificate=true;loginTimeout=5",
                "ShaleDev_Participants_runtime",Objects.requireNonNull(System.getenv("PARTICIPANT_TEST_PASSWORD")));
            try(var p=c.createStatement()) {
                p.execute("IF DB_NAME()<>'"+DATABASE+"' OR USER_NAME()<>'shale_runtime' OR SERVERPROPERTY('InstanceName')<>'SQLEXPRESS' OR IS_MEMBER('db_owner')<>0 THROW 51999,'Unexpected identity',1;");
                p.execute("EXEC sys.sp_set_session_context N'ShaleClientId',"+tenant+";EXEC sys.sp_set_session_context N'PrincipalUserId',"+actor);
                try(var r=p.executeQuery("SELECT 1 FROM dbo.Cases WHERE Id="+tenant+" AND CaseNumber='DEV-"+(tenant==1?"cedar":"lumen")+"-001'")){
                    check(r.next(),"fixture");
                }
            }
            return c;
        } catch(SQLException e){throw new IllegalStateException(e);}
    }
    static CaseServiceAdapter service(int t,int a){return new CaseServiceAdapter(new CaseDao(()->open(t,a)));}
    static final CaseServiceAdapter api=service(1,1);
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    static void rejected(Runnable task){
        try{task.run();}catch(IllegalArgumentException|IllegalStateException|SecurityException e){return;}
        throw new AssertionError("Expected rejection");
    }
    static Entry contact(){return api.participants(X).stream().filter(e->e.value().entity().equals(new Entity(Kind.CONTACT,1))).findFirst().orElseThrow();}
    static void update(Entry e,Operation op,Participation v){api.changeParticipant(new Change(X,op,e.id(),e.version(),v));}
    static void primary(PrimaryResponsibility key,int a,int b) {
        var rows=api.listCaseTeamMemberships(1,1,1);
        int role=key==PrimaryResponsibility.RESPONSIBLE_ATTORNEY?4:11;
        int current=rows.stream().filter(m->role==4?m.holdsAttorney():m.holdsAssistant()).findFirst().orElseThrow().userId();
        int next=current==a?b:a;
        var change=new PrimaryChange(1,1,1,key,next,current);
        api.changePrimary(change);
        rejected(()->api.changePrimary(change));
        var after=api.listCaseTeamMemberships(1,1,1);
        for(int id:new int[]{current,next}) {
            var m=after.stream().filter(row->row.userId()==id).findFirst().orElseThrow();
            check((role==4?m.holdsAttorney():m.holdsAssistant())==(id==next),"designation");
            check(m.roles().stream().anyMatch(r->!r.assignmentDeleted()&&(role==4?"attorney":"legal_assistant").equals(r.systemKey())),"inheritance");
        }
        System.out.println(key+" passed");
    }
    static DefinitionChange definition(int actor,Lookup lookup,String name,Role old,boolean active){
        return new DefinitionChange(1,actor,lookup,old,null,name,"Synthetic","#2563EB",901,active,true,true,null);
    }
    static void race(Runnable one,Runnable two)throws Exception{
        var gate=new CyclicBarrier(2);
        try(var pool=Executors.newFixedThreadPool(2)){
            var attempts=List.of(one,two).stream().map(task->pool.submit(()->{
                gate.await(10,TimeUnit.SECONDS);
                try{task.run();return 1;}
                catch(IllegalStateException|IllegalArgumentException expected){
                    if(expected.getCause()!=null)throw expected;
                    return 0;
                }
            })).toList();
            check(attempts.getFirst().get()+attempts.getLast().get()==1,"exactly one concurrent writer");
        }
    }
    static void concurrency()throws Exception{
        var row=contact();
        var v=row.value();
        var replacement=new Participation(v.entity(),v.defaultId(),v.roles(),"race");
        race(()->update(row,Operation.EDIT,replacement),()->update(row,Operation.EDIT,replacement));
        update(contact(),Operation.EDIT,v);
        var org=new Participation(new Entity(Kind.ORGANIZATION,1),v.defaultId(),List.of(),"org");
        var removed=api.participants(X).stream().filter(e->e.value().entity().equals(org.entity())).findFirst();
        var add=new Change(X,Operation.ADD,0,0,org);
        if(removed.isPresent()){
            var old=removed.get();
            check(old.removed() && old.value().equals(org),"unrelated fixture");
            race(()->update(old,Operation.RESTORE,null),()->update(old,Operation.RESTORE,null));
        } else
            race(()->api.changeParticipant(add),()->api.changeParticipant(add));
        var matches=api.participants(X).stream().filter(e->e.value().entity().equals(org.entity())).toList();
        check(matches.size()==1,"duplicate prevented");
        var added=matches.getFirst();
        update(added,Operation.REMOVE,null);
        rejected(()->api.changeParticipant(add));
        System.out.println("concurrent edits and duplicate additions passed");
    }
    static void teamLifecycle(){
        var rows=api.listCaseTeamMemberships(1,1,1);
        var protectedMember=rows.stream().filter(m->m.primary()).findFirst().orElseThrow();
        rejected(()->api.removeCaseTeamMember(new CaseTeamMemberLifecycleCommand(1,1,1,
                protectedMember.membershipId(),protectedMember.rowVer())));
        var member=rows.stream().filter(m->!m.primary()&&!m.roles().isEmpty()).findFirst().orElseThrow();
        var command=new CaseTeamMemberLifecycleCommand(1,1,1,member.membershipId(),member.rowVer());
        api.removeCaseTeamMember(command);
        var removed=api.removedTeamMembers(1,1,1).stream().filter(m->m.membershipId()==member.membershipId()).findFirst().orElseThrow();
        rejected(()->api.restoreTeamMember(command));
        api.restoreTeamMember(new CaseTeamMemberLifecycleCommand(1,1,1,removed.membershipId(),removed.rowVer()));
        var current=api.listCaseTeamMemberships(1,1,1).stream().filter(m->m.userId()==member.userId()).toList();
        check(current.size()==1 && current.getFirst().membershipId()==member.membershipId(),"restore identity");
        check(member.roles().stream().map(r->r.roleDefinitionId()).toList().equals(
                current.getFirst().roles().stream().map(r->r.roleDefinitionId()).toList()),"restore assignments");
        System.out.println("team removal, stale restoration, primary protection and role retention passed");
    }
    static void primaryFailure(){
        var rows=api.listCaseTeamMemberships(1,1,1);
        var current=rows.stream().filter(m->m.holdsAttorney()).findFirst().orElseThrow();
        int next=current.userId()==2?3:2;
        try{
            api.changePrimary(new PrimaryChange(1,1,1,PrimaryResponsibility.RESPONSIBLE_ATTORNEY,next,current.userId()));
            throw new AssertionError("expected audit rejection");
        } catch(RuntimeException failure){
            Throwable cause=failure;
            while(cause.getCause()!=null)cause=cause.getCause();
            check(cause.getMessage().contains("acceptance audit failure"),"unexpected failure "+cause);
        }
        var after=api.listCaseTeamMemberships(1,1,1);
        check(rows.size()==after.size(),"team changed");
        for(var row:rows){
            var same=after.stream().filter(m->m.membershipId()==row.membershipId()).findFirst().orElseThrow();
            check(Arrays.equals(row.rowVer(),same.rowVer()) && row.primary()==same.primary() &&
                    row.roles().stream().map(r->r.roleDefinitionId()).toList().equals(same.roles().stream().map(r->r.roleDefinitionId()).toList()),"partial primary write");
        }
        System.out.println("primary audit rollback passed");
    }
    /** Optional full-volume replay fixture. Run before directory quick-create tests. */
    static void replay() {
        check(Boolean.getBoolean("participant.stage320"),"Use the dedicated synthetic staging database");
        var dao = new CaseDao(() -> open(1,1));
        var side = contact().value().defaultId();
        for (var kind : List.of(Kind.CONTACT, Kind.ORGANIZATION)) {
            int caseId = kind == Kind.CONTACT ? 4 : 3;
            var archived = new Entity(kind,3);
            var row = api.participants(new Context(1,1,caseId)).stream()
                    .filter(e -> e.value().entity().equals(archived)).findFirst().orElseThrow();
            check(!row.removed() && row.value().roles().size()==2,"archived links");
            check(dao.listCaseParties(caseId).stream().anyMatch(p -> p.getId()==row.id()
                    && p.getDisplayName()!=null && p.getDisplayName().toLowerCase(Locale.ROOT).contains("archived")),"archived identity");
            try {
                api.changeParticipant(new Change(X,Operation.ADD,0,0,
                        new Participation(archived,side,List.of(),null)));
                throw new AssertionError("Archived entry accepted");
            } catch (IllegalArgumentException expected) {
                check(expected.getMessage().contains("unavailable"),"unexpected archive rejection");
            }
        }
        var dual = api.listCaseTeamMemberships(1,1,3).stream()
                .filter(m -> m.holdsAttorney() && m.holdsAssistant()).findFirst().orElseThrow();
        var attorney = PrimaryResponsibility.RESPONSIBLE_ATTORNEY;
        api.changePrimary(new PrimaryChange(1,1,3,attorney,null,dual.userId()));
        try {
            var retained = api.listCaseTeamMemberships(1,1,3).stream()
                    .filter(m -> m.membershipId()==dual.membershipId()).findFirst().orElseThrow();
            check(!retained.holdsAttorney() && retained.holdsAssistant(),"independent attorney clear");
            for (String key : List.of("attorney","legal_assistant"))
                check(retained.roles().stream().anyMatch(r -> key.equals(r.systemKey())
                        && !r.assignmentDeleted()),"lost ordinary role "+key);
        } finally {
            api.changePrimary(new PrimaryChange(1,1,3,attorney,dual.userId(),null));
        }
        var callers = service(2,7).participants(new Context(2,7,2));
        check(callers.size()==1 && callers.getFirst().value().roles().size()==1
                && callers.getFirst().value().roles().getFirst().roleId()==3,"Caller consolidated");
        check(new CaseDao(() -> open(2,7)).listCaseParties(2,true).size()==1,"no restorable donor");
        var original=contact().value();
        var other=api.partyCatalog(1,1).sides().values().stream()
                .filter(s -> s.id()!=side && s.active()).findFirst().orElseThrow().id();
        var role=original.roles().getFirst().roleId();
        try {
            update(contact(),Operation.EDIT,new Participation(original.entity(),side,
                    List.of(new Assignment(role,side)),"explicit"));
            check(Objects.equals(contact().value().roles().getFirst().overrideId(),side),"equal override");
            update(contact(),Operation.EDIT,new Participation(original.entity(),other,
                    contact().value().roles(),"changed"));
            check(contact().value().roles().getFirst().effective(other)==side,"override retained");
        } finally {
            update(contact(),Operation.EDIT,original);
        }
        System.out.println("Archived directory, Caller, history and affiliation checks passed");
    }

    /** Read-only checks against the isolated seven-mapping catalog replay. */
    static void catalogReplay() {
        var tenant = service(1,1).partyCatalog(1,1);
        var other = service(2,7).partyCatalog(2,7);
        var carrier = tenant.roles().values().stream().filter(r -> "Test B".equals(r.name()))
                .findFirst().orElseThrow();
        var provider = tenant.roles().values().stream().filter(r -> "Test A".equals(r.name()))
                .findFirst().orElseThrow();
        check("insurance_carrier".equals(carrier.key()) && carrier.active() && carrier.organizations()
                && !carrier.contacts() && "Insurer".equals(carrier.description()),"carrier scope and customization");
        check(provider.key()==null && provider.active() && "Custom service".equals(provider.description()),
                "custom role preserved");
        for (var kind : Kind.values()) {
            var choices=tenant.choices(kind,List.of(),"");
            check(choices.stream().anyMatch(r -> r.id()==provider.id()),"custom provider missing");
            check(choices.stream().anyMatch(r -> "treating_provider".equals(r.key())),
                    "separate treating provider missing");
            var carriers=choices.stream().filter(r -> "insurance_carrier".equals(r.key())).toList();
            check(carriers.equals(kind==Kind.ORGANIZATION ? List.of(carrier) : List.of()),"carrier duplication");
        }
        for (var key : List.of("judge","expert","employer","witness","court","other","insurance_carrier")) {
            check(tenant.effectiveRoles().stream().map(tenant.roles()::get)
                    .filter(r -> key.equals(r.key())).count()==1,"tenant overlay "+key);
            check(other.effectiveRoles().stream().map(other.roles()::get)
                    .filter(r -> key.equals(r.key())).count()==1,"global fallback "+key);
        }
        check(!other.roles().containsKey(carrier.id()) && !other.roles().containsKey(provider.id()),"foreign definitions");
        var legacy=new CaseDao(() -> open(1,1)).listPartyRoles();
        check(legacy.stream().filter(r -> "insurance_carrier".equals(r.systemKey())).count()==1
                && legacy.stream().anyMatch(r -> r.id()==carrier.id())
                && legacy.stream().anyMatch(r -> r.id()==provider.id() && r.systemKey()==null),"legacy role picker");
        System.out.println("Scoped carrier, custom provider and effective catalog checks passed");
    }

    public static void main(String[] args)throws Exception{
        if ("catalog".equals(System.getProperty("participant.fixture"))) { catalogReplay(); return; }
        if(args.length>0 && args[0].equals("replay")){replay();return;}
        if(args.length>0 && args[0].equals("race")){concurrency();return;}
        var before=contact();
        if(args.length>0 && args[0].equals("rollback")){
            try{update(before,Operation.REMOVE,null);throw new AssertionError("expected audit failure");}
            catch(RuntimeException e){Throwable cause=e;while(cause.getCause()!=null)cause=cause.getCause();check(cause.getMessage().contains("acceptance audit failure"),"wrong failure "+cause);}
            primaryFailure();
            check(contact().equals(before),"audit rollback");
            System.out.println("audit rollback passed");return;
        }
        check(api.listCaseTeamMemberships(1,1,1).stream().anyMatch(m->m.userId()==1&&m.roles().isEmpty()),"roleless");
        var team=api.listCaseTeamMemberships(1,1,1);
        int lawyer=team.stream().filter(m->m.holdsAttorney()).findFirst().orElseThrow().userId();
        int assistant=team.stream().filter(m->m.holdsAssistant()).findFirst().orElseThrow().userId();
        var designation=PrimaryResponsibility.LEGAL_ASSISTANT;
        api.changePrimary(new PrimaryChange(1,1,1,designation,lawyer,assistant));
        check(api.listCaseTeamMemberships(1,1,1).stream().filter(m->m.holdsAttorney()&&m.holdsAssistant()).count()==1,"dual");
        api.changePrimary(new PrimaryChange(1,1,1,designation,null,lawyer));
        check(api.listCaseTeamMemberships(1,1,1).stream().anyMatch(m->m.holdsAttorney()&&!m.holdsAssistant()
                && m.roles().stream().anyMatch(r->"legal_assistant".equals(r.systemKey())&&!r.assignmentDeleted())),"independent clear");
        api.changePrimary(new PrimaryChange(1,1,1,designation,assistant,null));
        primary(PrimaryResponsibility.RESPONSIBLE_ATTORNEY,2,3);
        primary(PrimaryResponsibility.LEGAL_ASSISTANT,4,5);
        teamLifecycle();
        rejected(()->service(2,7).participants(new Context(2,7,1)));
        rejected(()->service(1,6).configurePartyLookup(definition(6,Lookup.ROLE,"Denied",null,true)));
        String name="Test "+UUID.randomUUID().toString().substring(0,8);
        api.configurePartyLookup(definition(1,Lookup.AFFILIATION,name,null,true));
        api.configurePartyLookup(definition(1,Lookup.ROLE,name,null,true));
        var cat=api.partyCatalog(1,1);
        var role=cat.roles().values().stream().filter(r->name.equals(r.name())).findFirst().orElseThrow();
        long side=cat.sides().values().stream().filter(s->name.equals(s.name())).findFirst().orElseThrow().id();
        long neutral=cat.sides().values().stream().filter(s->"neutral".equals(s.key())).findFirst().orElseThrow().id();
        check(service(2,7).partyCatalog(2,7).roles().get(role.id())==null,"tenant leakage");
        var original=before.value();
        check(!before.removed()&&!original.roles().isEmpty(),"active fixture required");
        var value=new Participation(original.entity(),side,java.util.stream.Stream.concat(original.roles().stream(),java.util.stream.Stream.of(new Assignment(role.id(),neutral))).toList(),"synthetic notes");
        update(before,Operation.EDIT,value);
        check(contact().value().equals(value),"roundtrip");
        rejected(()->update(before,Operation.EDIT,value));
        api.configurePartyLookup(definition(1,Lookup.ROLE,name,role,false));
        update(contact(),Operation.REMOVE,null);
        check(contact().removed(),"removed");
        update(contact(),Operation.RESTORE,null);
        check(contact().value().equals(value)&&!contact().removed(),"restore inactive");
        update(contact(),Operation.EDIT,original);
        System.out.println("external lifecycle passed");
    }
}
