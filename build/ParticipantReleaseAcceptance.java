import com.shale.core.service.PartyAssignments.*;
import com.shale.data.config.ParticipantReadiness;
import com.shale.data.dao.*;
import com.shale.core.runtime.DbSessionProvider;
import java.sql.*;
import java.util.*;

public class ParticipantReleaseAcceptance {
    static Connection open() throws SQLException {
        var c=DriverManager.getConnection("jdbc:sqlserver://127.0.0.1:51433;databaseName=ShaleDev_Participants_Fix2037;encrypt=true;trustServerCertificate=true;loginTimeout=5",
            "ShaleDev_Participants_runtime",Objects.requireNonNull(System.getenv("PARTICIPANT_TEST_PASSWORD")));
        try (var s=c.createStatement()) {
            s.execute("""
              IF DB_NAME()<>'ShaleDev_Participants_Fix2037' OR USER_NAME()<>'shale_runtime'
              OR SERVERPROPERTY('InstanceName')<>'SQLEXPRESS' OR IS_MEMBER('db_owner')<>0
               THROW 51999,'Unexpected target',1;
              EXEC sys.sp_set_session_context N'ShaleClientId',1;
              EXEC sys.sp_set_session_context N'PrincipalUserId',1;
              """);
        }
        return c;
    }
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static Connection connection(){
        try {
            var c=open();
            try { ParticipantReadiness.requireVerified(c); return c; }
            catch(RuntimeException e){c.close();throw e;}
        } catch(SQLException e){throw new IllegalStateException(e);}
    }
    static final DbSessionProvider db=ParticipantReleaseAcceptance::connection;
    // Keep mutations local to a single rollback-only test transaction.
    static DbSessionProvider borrowed(Connection c) {
        return () -> (Connection)java.lang.reflect.Proxy.newProxyInstance(
                ParticipantReleaseAcceptance.class.getClassLoader(), new Class[]{Connection.class},
                (proxy,m,args) -> {
                    if (Set.of("commit","setAutoCommit","close").contains(m.getName())) return null;
                    try { return m.invoke(c,args); }
                    catch (java.lang.reflect.InvocationTargetException ex) { throw ex.getCause(); }
                });
    }

    static void associationRace() throws Exception {
        var context = new Context(1,1,1);
        var assignments = new PartyAssignmentDao(db);
        var current = assignments.list(context);
        var org = new Entity(Kind.ORGANIZATION,1);
        var previous = current.stream().filter(e->e.value().entity().equals(org)).findFirst();
        var value = new Participation(org,current.getFirst().value().defaultId(),List.of(),"org");
        var change = previous.map(e->new Change(context,Operation.RESTORE,e.id(),e.version(),null))
                .orElseGet(()->new Change(context,Operation.ADD,0,0,value));
        try(var archive=connection(); var writer=connection()){
            archive.setAutoCommit(false);
            writer.setAutoCommit(false);
            try {
                check(new OrganizationDao(borrowed(archive)).softDeleteOrganization(1,1),"archive lock");
                try(var s=writer.createStatement()){s.execute("SET LOCK_TIMEOUT 1000");}
                try{
                    new PartyAssignmentDao(borrowed(writer)).change(change);
                    throw new AssertionError("Concurrent writer crossed deletion lock");
                } catch (IllegalStateException failure) {
                    check(failure.getCause() instanceof SQLException sql && sql.getErrorCode()==1222,
                            "expected SQL Server lock timeout");
                }
                archive.rollback();
                new PartyAssignmentDao(borrowed(writer)).change(change);
                try{
                    new OrganizationDao(borrowed(writer)).softDeleteOrganization(1,1);
                    throw new AssertionError("Linked organization archived");
                } catch (DirectoryDeletion.Linked e) {
                    check(e.visibleCases(1,1).equals(List.of(1)), "organization link missing");
                }
            } finally { archive.rollback(); writer.rollback(); }
        }
        System.out.println("association race and linked organization passed");
    }
    static void deletion() throws Exception {
        try(var c=connection();var s=c.createStatement()){
            c.setAutoCommit(false);
            try {
                var test=borrowed(c);
                check(new OrganizationDao(test).softDeleteOrganization(1,1),"unlinked or historical organization");
                try(var rs=s.executeQuery("SELECT COUNT(*) FROM dbo.EntityActionAuditLog WHERE EntityType='ORGANIZATION' AND EntityId=1 AND Action='DELETED'")){
                    check(rs.next() && rs.getInt(1)>0,"missing organization audit");
                }
                c.rollback();
                s.executeUpdate("UPDATE dbo.CaseParties SET RemovedAtUtc=SYSUTCDATETIME(),RemovedByUserId=1 WHERE ContactId=1 AND CaseId=1");
                check(new ContactDao(test).softDeleteContact(1,1),"historical contact");
                try(var rs=s.executeQuery("SELECT COUNT(*) FROM dbo.CaseParties p JOIN dbo.Contacts d ON d.Id=p.ContactId WHERE p.CaseId=1 AND d.Id=1 AND d.IsDeleted=1 AND p.RemovedAtUtc IS NOT NULL")){
                    check(rs.next() && rs.getInt(1)==1,"lost historical identity");
                }
                c.rollback();
                s.executeUpdate("UPDATE dbo.CaseUsers SET IsPrimary=0, TeamRemovedAt=SYSUTCDATETIME(), TeamRemovedByUserId=1 WHERE CaseId=1 AND RoleId=4 AND IsPrimary=1");
                var row=new CaseDao(test).listCaseSelectionOptions(1).getFirst();
                check(row.responsibleAttorneyName()==null || row.responsibleAttorneyName().isBlank(),"removed member shown");
                c.rollback();
                s.execute("EXEC sys.sp_set_session_context N'PrincipalUserId',2");
                try{new OrganizationDao(test).softDeleteOrganization(1,1);throw new AssertionError("non-admin deletion");}
                catch(SecurityException expected){}
            } finally { c.rollback(); }
        }
        System.out.println("archive, audit, history, removed membership and administrator checks passed");
    }
    public static void main(String[] args)throws Exception{
        var expected=ParticipantReadiness.State.valueOf(args[0]);
        try(var c=open()){var actual=ParticipantReadiness.inspect(c); System.out.println(actual);check(actual==expected,"unexpected status");}
        if(expected!=ParticipantReadiness.State.VERIFIED){
            try(var c=connection()){throw new AssertionError("unguarded");}
            catch(ParticipantReadiness.Unavailable e){check(e.state()==expected,"wrong diagnosis");}
            return;
        }
        var cases=new CaseDao(db).listCaseSelectionOptions(1);
        check(cases.size()==1 && cases.get(0).caseId()==1 && !cases.get(0).responsibleAttorneyName().isBlank(),"primary on active tenant case");
        try{new ContactDao(db).softDeleteContact(1,1);throw new AssertionError("linked");}
        catch(DirectoryDeletion.Linked e){
            check(e.visibleCases(1,1).equals(List.of(1)) && e.visibleCases(2,7).isEmpty(),"navigation isolation");
        }
        if(args.length>1 && args[1].equals("fault")){
            try{new OrganizationDao(db).softDeleteOrganization(1,1);throw new AssertionError("expected audit failure");}
            catch(RuntimeException failure){
                Throwable cause=failure;
                while(cause.getCause()!=null) cause=cause.getCause();
                check(cause instanceof SQLException sql && sql.getErrorCode()==51990,"wrong fault");
            }
            try(var c=connection();var s=c.createStatement();var r=s.executeQuery("SELECT IsDeleted FROM dbo.Organizations WHERE Id=1 AND ShaleClientId=1")){
                check(r.next() && !r.getBoolean(1),"archive committed without audit");
            }
            System.out.println("directory audit rollback passed");
            return;
        }
        deletion();
        associationRace();
        System.out.println("selection and linked contact passed");
    }
}
