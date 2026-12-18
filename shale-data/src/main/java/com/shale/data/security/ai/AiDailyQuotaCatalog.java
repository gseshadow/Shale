package com.shale.data.security.ai;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.regex.Pattern;

/** Adds the exact, coherent quota variant to the existing Disconnect V2 catalog checks.
 * Original receipts and checks are retained. Only the six reviewed module bodies can be projected. */
final class AiDailyQuotaCatalog {
    private static final String CASE_GRAPH = "COALESCE(m.definition,N'')";
    private static final String EXTERNAL_GRAPH = "m.uses_quoted_identifier,N':',m.definition,N';'";
    private static final String BODY = "COALESCE((SELECT q.BaselineDefinition FROM @DailyQuotaProjection q"
            + " WHERE q.ObjectId=m.object_id AND q.ActualHash=HASHBYTES('SHA2_256',m.definition)),m.definition)";
    private static final Pattern ADMISSION_CHECK = Pattern.compile(
            "(?m)^IF NOT EXISTS\\([^\\r\\n]*OBJECT_ID\\(N'dbo\\.Ai(?:Remembered|PersistentRemembered)DataAdmitV1'\\)[^\\r\\n]*$");
    private static final Set<String> EXTENSIONS = Set.of(
            "/ai/registry-remembered-v1-catalog.sql", "/ai/registry-until-revoked-disconnect-v2-catalog.sql",
            "/ai/authorization-remembered-v1-catalog.sql", "/ai/authorization-until-revoked-disconnect-v2-catalog.sql");

    private AiDailyQuotaCatalog() {}

    static String batch(String path,String sql,AiExternalContract contract) {
        if(!contract.untilRevokedApproval())return sql;
        if(path.equals("/ai/confinement-v2-audit-lookup-catalog.sql")) {
            return prefix()+replaceOnce(sql,CASE_GRAPH,"COALESCE("+BODY+",N'')");
        }
        if(!EXTENSIONS.contains(path))throw refused();
        var match=ADMISSION_CHECK.matcher(sql);
        if(!match.find())throw refused();
        int start=match.start(),end=match.end();
        String check=match.group();
        if(!check.contains("HASHBYTES('SHA2_256',m.definition)")||match.find())throw refused();
        String projected=sql.substring(0,start)+check.replace("m.definition",BODY)+sql.substring(end);
        return prefix()+replaceOnce(projected,EXTERNAL_GRAPH,EXTERNAL_GRAPH.replace("m.definition",BODY));
    }

    static String moduleQuery(String sql) {
        return prefix()+replaceOnce(sql,"m.definition,",BODY+",");
    }

    private static String replaceOnce(String sql,String original,String updated) {
        int start=sql.indexOf(original);
        if(start<0 || start!=sql.lastIndexOf(original))throw refused();
        return sql.substring(0,start)+updated+sql.substring(start+original.length());
    }

    private static String prefix() {
        if(Prefix.SQL==null)throw refused();
        return Prefix.SQL;
    }

    private static IllegalStateException refused() {
        return new IllegalStateException("Unreviewed daily quota catalog batch.");
    }

    private static final class Prefix {
        static final String SQL=read();

        private static String read() {
            try(var input=AiDailyQuotaCatalog.class.getResourceAsStream("/ai/daily-quota-catalog.sql")) {
                return input==null?null:new String(input.readAllBytes(),StandardCharsets.UTF_8);
            } catch(IOException e) {
                return null;
            }
        }
    }
}
