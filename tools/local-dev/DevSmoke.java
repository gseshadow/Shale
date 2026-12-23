import java.sql.*;
import com.shale.core.runtime.DbSessionProvider;
import com.shale.data.dao.*;

public final class DevSmoke {
    static void run(int tenant,int actor,int caseId) throws Exception {
        DbSessionProvider db=()->{
            try{
                var c=DriverManager.getConnection(System.getenv("SHALE_RT_DB_URL"),System.getenv("SHALE_RT_DB_USER"),System.getenv("SHALE_RT_DB_PASSWORD"));
                try(var s=c.createStatement()){
                    s.execute("EXEC sys.sp_set_session_context N'ShaleClientId',"+tenant);
                    s.execute("EXEC sys.sp_set_session_context N'PrincipalUserId',"+actor);
                }
                return c;
            }catch(SQLException e){throw new RuntimeException(e);}
        };
        var cases=new CaseDao(db);
        if(cases.getDetail(caseId)==null)throw new IllegalStateException("missing case");
        new CaseDateDao(db).listMigratedCompatibilityStateForCase(caseId,tenant,actor);
        if(new MaterialItemDao(db).listMaterialItems(caseId,tenant).isEmpty())throw new IllegalStateException("missing inventory");
        int before=count(db,"auditLog");
        cases.addCaseNote(caseId,tenant,"Local acceptance - verified synthetic chart review.",actor);
        if(count(db,"auditLog")<=before)throw new IllegalStateException("Audit row missing");
    }
    private static int count(DbSessionProvider db,String table)throws SQLException{
        try(var c=db.requireConnection();var stmt=c.createStatement();var rs=stmt.executeQuery("SELECT COUNT(*) FROM dbo."+table)){
            rs.next();return rs.getInt(1);
        }
    }
    public static void main(String[] args)throws Exception{
        String[] keys=System.getenv("DEV_SMOKE").split(",");
        int tenant=Integer.parseInt(keys[0]),actor=Integer.parseInt(keys[1]),caseId=Integer.parseInt(keys[2]);
        run(tenant,actor,caseId);
    }
}
