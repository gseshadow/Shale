package com.shale.data.security.ai;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Adds the exact, coherent quota variant to the existing Disconnect V2 catalog checks.
 * Original receipts and checks are retained. Only the six reviewed module bodies can be projected. */
final class AiDailyQuotaCatalog {
    private static final String CASE_GRAPH = "COALESCE(m.definition,N'')";
    private static final String EXTERNAL_GRAPH = "m.uses_quoted_identifier,N':',m.definition,N';'";
    private static final String NESTED_GRAPH = "ELSE m.definition END,N';')";
    private static final String MODULE_HASH = "HASHBYTES('SHA2_256',m.definition)";
    private static final Pattern REMEMBERED_PREDECESSOR = Pattern.compile(
            "(DECLARE @RememberedPredecessor nvarchar\\(max\\)=CONVERT\\(nvarchar\\(max\\),0x)"
            + "([0-9a-fA-F]+)(\\);EXEC sys\\.sp_executesql @RememberedPredecessor;)");
    private static final String BODY = "COALESCE((SELECT q.BaselineDefinition FROM @DailyQuotaProjection q"
            + " WHERE q.ObjectId=m.object_id AND q.ActualHash=HASHBYTES('SHA2_256',m.definition)),m.definition)";
    private static final Pattern ADMISSION_CHECK = Pattern.compile(
            "(?m)^IF NOT EXISTS\\([^\\r\\n]*OBJECT_ID\\(N'dbo\\.Ai(?:Remembered|PersistentRemembered)DataAdmitV1'\\)[^\\r\\n]*$");
    private static final Set<String> EXTENSIONS = Set.of(
            "/ai/registry-remembered-v1-catalog.sql", "/ai/registry-until-revoked-disconnect-v2-catalog.sql",
            "/ai/authorization-remembered-v1-catalog.sql", "/ai/authorization-until-revoked-disconnect-v2-catalog.sql");

    private AiDailyQuotaCatalog() {}

    static String batch(String path,String sql,AiExternalContract contract) {
        return batch(path,sql,contract,true);
    }

    static List<String> registryBatches(String path,String sql,AiExternalContract contract) {
        if(!contract.untilRevokedApproval()||!path.equals(AiExternalContract.REMEMBERED_V1.registryResource()))
            return List.of(batch(path,sql,contract));

        var match=REMEMBERED_PREDECESSOR.matcher(sql);
        if(!match.find())throw refused();
        int start=match.start(),end=match.end();
        String predecessor=new String(HexFormat.of().parseHex(match.group(2)),StandardCharsets.UTF_16LE);
        if(match.find())throw refused();
        int c1=predecessor.indexOf("/* Reviewed C1 registry successor;");
        int registry=predecessor.indexOf("/* Generated read-only registry confinement V1 extension;");
        int c1Pins=predecessor.indexOf("IF NOT EXISTS(SELECT 1 FROM sys.sql_modules",c1);
        if(c1<0||c1Pins<=c1||registry<=c1Pins)throw refused();

        // Keep the established per-statement timeout and the cumulative verification
        // deadline. These independent batches previously ran in one sp_executesql.
        var c2=predecessor.substring(0,c1);
        var c1Catalog=projectC1(predecessor.substring(c1,registry),BODY);
        var registryCatalog=replaceOnce(predecessor.substring(registry),CASE_GRAPH,CASE_GRAPH.replace("m.definition",BODY));
        return List.of(c2,prefix()+c1Catalog,prefix()+predecessor.substring(c1,c1Pins)+registryCatalog,
                batch(path,sql.substring(0,start)+sql.substring(end),contract,false));
    }

    private static String batch(String path,String sql,AiExternalContract contract,boolean embedPredecessor) {
        if(!contract.untilRevokedApproval())return sql;
        if(path.equals("/ai/confinement-v2-audit-lookup-catalog.sql")) {
            return prefix()+replaceOnce(sql,CASE_GRAPH,"COALESCE("+BODY+",N'')");
        }
        if(!EXTENSIONS.contains(path))throw refused();
        var match=ADMISSION_CHECK.matcher(sql);
        if(!match.find())throw refused();
        int start=match.start(),end=match.end();
        String check=match.group();
        if(!check.contains(MODULE_HASH)||match.find())throw refused();
        String projected=sql.substring(0,start)+check.replace("m.definition",BODY)+sql.substring(end);
        projected=replaceOnce(projected,EXTERNAL_GRAPH,EXTERNAL_GRAPH.replace("m.definition",BODY));
        if(embedPredecessor&&path.endsWith("-remembered-v1-catalog.sql"))projected=projectRememberedPredecessor(projected);
        return prefix()+projected;
    }

    private static String projectRememberedPredecessor(String sql) {
        var match=REMEMBERED_PREDECESSOR.matcher(sql);
        if(!match.find())throw refused();
        int execute=match.end(2)+2,end=match.end();
        String predecessor=new String(HexFormat.of().parseHex(match.group(2)),StandardCharsets.UTF_16LE);
        if(match.find())throw refused();

        // Only the C1 admission hash and graph, plus the nested Case or C4a
        // catalog, depend on updated admission bodies. Use scalar parameters in
        // those exact expressions to preserve the existing catalog query budget.
        String external=nestedBody("ExternalDataAdmitV2");
        String compatible=projectC1(predecessor,external);

        boolean caseGraph=compatible.contains(CASE_GRAPH);
        String[] modules;
        if(caseGraph) {
            String body=nestedBody("DataAdmitV1","ReserveQuotaV1");
            compatible=replaceOnce(compatible,CASE_GRAPH,CASE_GRAPH.replace("m.definition",body));
            modules=new String[]{"ExternalDataAdmitV2","DataAdmitV1","ReserveQuotaV1"};
        } else {
            String body=nestedBody("CimdDataAdmitV1");
            compatible=projectLine(compatible,"IF EXISTS(SELECT 1 FROM @C4aModules e",MODULE_HASH,body);
            compatible=projectLine(compatible,"SET @C4aCatalog=@C4aCatalog+(SELECT CONCAT(o.name",EXTERNAL_GRAPH,body);
            modules=new String[]{"ExternalDataAdmitV2","CimdDataAdmitV1"};
        }
        var declarations=new java.util.StringJoiner("\n");
        var signature=new java.util.StringJoiner(",");
        var arguments=new java.util.StringJoiner(",");
        for(String name:modules) {
            String hash="@QuotaHash"+name,body="@QuotaBody"+name;
            declarations.add("DECLARE "+hash+" binary(32),"+body+" nvarchar(max);")
                    .add("SELECT "+hash+"=ActualHash,"+body+"=BaselineDefinition FROM @DailyQuotaProjection"
                            +" WHERE ObjectId=OBJECT_ID(N'dbo.Ai"+name+"',N'P');");
            signature.add(hash+" binary(32)").add(body+" nvarchar(max)");
            arguments.add(hash+"="+hash).add(body+"="+body);
        }

        // Keep the baseline on the original embedded statement.
        String encoded=HexFormat.of().formatHex(compatible.getBytes(StandardCharsets.UTF_16LE));
        return sql.substring(0,execute)+"\nIF EXISTS(SELECT 1 FROM @DailyQuotaProjection)\nBEGIN\n"+declarations
                +"\n SET @RememberedPredecessor=CONVERT(nvarchar(max),0x"+encoded+");"
                +"\n EXEC sys.sp_executesql @RememberedPredecessor,N'"+signature+"',"+arguments+";"
                +"\nEND\nELSE EXEC sys.sp_executesql @RememberedPredecessor;\n"+sql.substring(end);
    }

    private static String projectC1(String sql,String body) {
        String projected=projectLine(sql,"WHERE o.object_id=OBJECT_ID(N'dbo.AiExternalDataAdmitV2')",MODULE_HASH,body);
        String c1="THROW 59600,''DCR revision metadata is immutable.'',1;' "+NESTED_GRAPH;
        return replaceOnce(projected,c1,c1.replace("m.definition",body));
    }

    private static String nestedBody(String... modules) {
        var body=new StringBuilder("CASE m.object_id");
        for(String name:modules) {
            body.append(" WHEN OBJECT_ID(N'dbo.Ai").append(name).append("',N'P') THEN CASE WHEN ")
                    .append(MODULE_HASH).append("=@QuotaHash").append(name)
                    .append(" THEN @QuotaBody").append(name).append(" ELSE m.definition END");
        }
        return body.append(" ELSE m.definition END").toString();
    }

    private static String projectLine(String sql,String marker,String expression,String body) {
        int markerAt=sql.indexOf(marker);
        if(markerAt<0 || markerAt!=sql.lastIndexOf(marker))throw refused();
        int start=sql.lastIndexOf('\n',markerAt)+1,end=sql.indexOf('\n',markerAt);
        if(end<0)throw refused();
        String line=sql.substring(start,end);
        return sql.substring(0,start)+replaceOnce(line,expression,expression.replace("m.definition",body))+sql.substring(end);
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
