package com.shale.data.security.ai;

import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AiAuditLookupCatalogTest {
    private String text(String name)throws Exception{return Files.readString(Path.of("src/main/resources/ai/"+name)).replace("\r\n","\n");}
    @Test void extensionChangesOnlyReviewedIndexSerializationAndKeepsFrozenCatalogChecks()throws Exception {
        String base=text("confinement-v2-catalog.sql"),extended=text("confinement-v2-audit-lookup-catalog.sql");
        String guard=Files.readString(Path.of("../build/sql-confinement/audit-lookup-index-v1-guard.sql")).replace("\r\n","\n");
        String original="WHERE OBJECT_NAME(i.object_id) IN(SELECT Name FROM @caseObjects) ORDER BY";
        String replacement="WHERE OBJECT_NAME(i.object_id) IN(SELECT Name FROM @caseObjects) AND (@ShaleAuditLookupIndex IS NULL OR i.object_id<>@ShaleAuditLookupObject OR i.index_id<>@ShaleAuditLookupIndex) ORDER BY";
        assertEquals(2,base.split(java.util.regex.Pattern.quote(original),-1).length);
        assertEquals(guard+"\n"+base.replace(original,replacement),extended,"Only one explicitly validated physical index may be omitted; every original hash and authority check must remain identical");
        assertTrue(guard.contains("Latin1_General_100_BIN2"));assertTrue(guard.contains("ic.is_included_column=0 AND ic.is_descending_key=0"));
        assertTrue(guard.contains("filter_definition IS NULL"));assertTrue(guard.contains("is_unique=0 AND is_disabled=0"));
    }
    @Test void v2SelectsExtensionWhileV1RetainsItsOriginalVerifierAndManifest()throws Exception {
        DataSource ds=(DataSource)Proxy.newProxyInstance(DataSource.class.getClassLoader(),new Class<?>[]{DataSource.class},(p,m,a)->{throw new AssertionError("Selecting a verifier must not access a database");});
        var field=AiCaseDataAttestation.class.getDeclaredField("catalog");field.setAccessible(true);
        for(var version:AiCaseDataAttestation.Contract.values()){
            var attestation=new AiCaseDataAttestation(ds,ds,List.of(),"Shale","https://test/oauth/mcp","https://test/mcp",false,version);
            String expected=text(version==AiCaseDataAttestation.Contract.V2?"confinement-v2-audit-lookup-catalog.sql":"confinement-catalog.sql");
            assertEquals(expected,((String)field.get(attestation)).replace("\r\n","\n"));
        }
    }
}
