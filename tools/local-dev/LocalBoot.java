import java.security.Permission;
import java.sql.*;
import java.io.*;
import java.util.*;

// JDK 21 only. This classes directory is prepended only by the local launcher.
@SuppressWarnings("removal")
public final class LocalBoot extends SecurityManager {
    @Override public void checkPermission(Permission p) {
        if ("setSecurityManager".equals(p.getName())) throw new SecurityException("Guard locked");
    }
    @Override public void checkConnect(String host,int port) {
        if (!(host.equals("localhost") || host.equals("127.0.0.1") || host.equals("::1")
                || host.equals("[::1]") || host.equals("0:0:0:0:0:0:0:1"))
                || !(port==-1 || port==8080 || port==51433))
            throw new SecurityException("External connection disabled in DEVELOPMENT");
    }
    @Override public void checkConnect(String host,int port,Object context){checkConnect(host,port);}
    @Override public void checkListen(int port) {
        if (port!=8080 && port!=0) throw new SecurityException("Unexpected listener");
    }
    @Override public void checkExec(String path){throw new SecurityException("External programs disabled");}
    static void probe(String role) throws Exception {
        String prefix="SHALE_"+role+"_DB_";
        try(var c=DriverManager.getConnection(System.getenv(prefix+"URL"),System.getenv(prefix+"USER"),System.getenv(prefix+"PASSWORD"));
            var s=c.createStatement()){
            try(var r=s.executeQuery("SELECT DB_NAME(),USER_NAME(),IS_MEMBER('db_owner'),IS_SRVROLEMEMBER('sysadmin'),"+
                  "HAS_PERMS_BY_NAME('dbo.LookupAuthenticationCredentialV1','OBJECT','EXECUTE'),"+
                  "HAS_PERMS_BY_NAME('dbo.Users','OBJECT','SELECT','password_hash','COLUMN'),IS_MEMBER('ShaleAdmins'),"+
                  "HAS_PERMS_BY_NAME('dbo.ResolveDesktopRememberCredentialV2','OBJECT','EXECUTE')")){
                boolean app=role.equals("APP");
                if(!r.next()||!"ShaleDev".equals(r.getString(1))||!(app?"shale_app":"shale_runtime").equals(r.getString(2))
                       ||r.getInt(3)!=0||r.getInt(4)!=0||r.getInt(5)!=(app?1:0)||r.getInt(6)!=0||r.getInt(7)!=0||r.getInt(8)!=(app?1:0))
                    throw new IllegalStateException("Unexpected authority");
            }
            if(role.equals("RT")){
                String[] ids=System.getenv("DEV_TENANTS").split(",");
                if(ids.length!=2 || ids[0].equals(ids[1]))throw new IllegalStateException("Unexpected authority");
                for(String id:ids){
                    int tenant=Integer.parseInt(id);
                    s.execute("EXEC sys.sp_set_session_context N'ShaleClientId',"+tenant);
                    for(String table:List.of("Cases","Contacts","Organizations","Users","Tasks","CalendarEvents","MaterialItems")){
                        try(var r=s.executeQuery("SELECT COUNT(*),MIN(ShaleClientId),MAX(ShaleClientId) FROM dbo."+table)){
                            if(!r.next()||r.getInt(1)<1||r.getInt(2)!=tenant||r.getInt(3)!=tenant)
                                throw new IllegalStateException("RLS "+table);
                        }
                    }
                }
            }
        }
    }
    public static void main(String[] args) throws Exception {
        if(Runtime.version().feature()!=21)throw new IllegalStateException("Require JDK 21");
        System.setSecurityManager(new LocalBoot());
        if("Probe".equals(args[0])){
            try{
                for (int port : new int[]{-1, 443, 8080, 51433})
                    try{System.getSecurityManager().checkConnect("outside.invalid",port);throw new AssertionError();}
                    catch(SecurityException expected){}
                probe("APP");probe("RT");
                if(System.getenv("DEV_SMOKE")!=null)Class.forName("DevSmoke").getMethod("main",String[].class).invoke(null,(Object)new String[0]);
                System.out.println("JDBC and tenant isolation verified");
            }catch(SQLException e){System.out.println("SQL error "+e.getErrorCode());System.exit(1);}
            return;
        }
        if ("Api".equals(args[0])) {
            var service = Class.forName("com.shale.server.runtime.SessionManagementService", false, LocalBoot.class.getClassLoader());
            var actual = java.nio.file.Path.of(service.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (!java.nio.file.Files.isSameFile(actual, java.nio.file.Path.of(System.getenv("DEV_SERVER_CLASSES"))))
                throw new IllegalStateException("Session service must load from the selected worktree");
        }
        // Do not retain raw application logs or exception messages.
        var status=new PrintStream(new FileOutputStream(args[0]+".events",true),true);
        var sink=new PrintStream(new OutputStream(){
            StringBuilder line=new StringBuilder();
            public synchronized void write(int b){
                if(b==10){
                    String text=line.toString();
                    for(String code:List.of("Desktop renewal outcome=success","Desktop renewal attempt",
                         "Desktop renewal outcome=interrupted","Desktop validation interrupted","Remembered sign-in restore result=SUCCESS",
                         "Desktop durable session enrollment succeeded","Desktop lifecycle explicit logout requested",
                         "Desktop durable session enrollment response","Desktop durable session enrollment unavailable","Desktop sign-in remember requested","Login success","AUTH_FAILED","Login failed","Desktop durable session enrollment transport","Stay logged in unavailable","Machine identity","Desktop session","Started ShaleServerApplication","Application run failed","SecurityException","Login failed"))
                        if(text.contains(code))status.println(java.time.Instant.now()+" "+code);
                    var match=java.util.regex.Pattern.compile("(?:Caused by: |^)([a-zA-Z0-9.]+(?:Exception|Error)):").matcher(text);
                    if(match.find())status.println(match.group(1));
                    var info=java.util.regex.Pattern.compile("status=[0-9]{3}|[a-zA-Z]+Exception(?=[: ,.]|$)|[a-zA-Z]+Error:|at com[.]shale[.][A-Za-z0-9.$]+[(][A-Za-z]+.java:[0-9]+[)]").matcher(text);
                    if(info.find())status.println(info.group());
                    line.setLength(0);
                }else if(line.length()<2048)line.append((char)b);
            }
        },true);
        System.setOut(sink);System.setErr(sink);
        Class.forName(args[0].equals("Api")?"com.shale.server.ShaleServerApplication":"DevDesktop")
            .getMethod("main",String[].class).invoke(null,(Object)new String[0]);
    }
}
