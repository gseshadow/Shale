import com.shale.core.runtime.DbSessionProvider;
import com.shale.data.dao.CaseDao;
import com.shale.data.dao.ContactDao;
import com.shale.data.dao.OrganizationDao;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;

/** Opt-in SQL Express smoke test against the disposable two-tenant fixture. */
public final class DirectoryIsolationAcceptance {
    private static Connection open(int tenant) {
        String url = "jdbc:sqlserver://127.0.0.1:51433;databaseName=ShaleDev_Participants_Isolation2037;"
                + "encrypt=true;trustServerCertificate=true;loginTimeout=5";
        try {
            var connection = DriverManager.getConnection(url, "ShaleDev_Participants_runtime",
                    Objects.requireNonNull(System.getenv("DIRECTORY_LAB_PASSWORD")));
            try (var statement = connection.createStatement()) {
                statement.execute("""
                        IF DB_NAME()<>'ShaleDev_Participants_Isolation2037' OR USER_NAME()<>'shale_runtime'
                         OR SERVERPROPERTY('EngineEdition')<>4 OR IS_MEMBER('db_owner')<>0 OR IS_MEMBER('ShaleAdmins')=1
                         THROW 52500,'Wrong fixture or principal',1;
                        EXEC sys.sp_set_session_context N'ShaleClientId',%d;
                        EXEC sys.sp_set_session_context N'PrincipalUserId',%d;
                        """.formatted(tenant, tenant == 1 ? 1 : 7));
            } catch (SQLException failure) {
                connection.close();
                throw failure;
            }
            return connection;
        } catch (SQLException failure) {
            throw new IllegalStateException(failure);
        }
    }

    public static void main(String[] args) {
        for (int tenant : new int[]{1,2}) {
            int other = 3 - tenant;
            DbSessionProvider db = () -> open(tenant);
            var cases = new CaseDao(db);
            var contacts = new ContactDao(db);
            var organizations = new OrganizationDao(db);
            if (contacts.findById(tenant) == null || contacts.findById(other) != null)
                throw new AssertionError("Contact detail");
            if (organizations.findById(tenant) == null || organizations.findById(other) != null)
                throw new AssertionError("Organization detail");
            if (cases.listCaseParties(tenant).isEmpty() || !cases.listCaseParties(other).isEmpty())
                throw new AssertionError("Case party list");
            var roles = cases.listPartyRoles();
            var sides = cases.listPartySides();
            String own = tenant == 1 ? "one" : "two";
            String foreign = tenant == 1 ? "two" : "one";
            if (roles.stream().noneMatch(r -> own.equals(r.systemKey()))
                    || roles.stream().noneMatch(r -> "caller".equals(r.systemKey()))
                    || roles.stream().anyMatch(r -> foreign.equals(r.systemKey())))
                throw new AssertionError("Role overlay");
            if (sides.stream().noneMatch(r -> own.equals(r.systemKey()))
                    || sides.stream().noneMatch(r -> "represented".equals(r.systemKey()))
                    || sides.stream().anyMatch(r -> foreign.equals(r.systemKey())))
                throw new AssertionError("Side overlay");
            System.out.println("Directory, party and lookup reads passed for synthetic tenant " + tenant);
        }
    }
}
