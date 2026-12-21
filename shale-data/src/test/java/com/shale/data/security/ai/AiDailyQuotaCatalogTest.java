package com.shale.data.security.ai;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AiDailyQuotaCatalogTest {
    @Test void currentContractProjectsBothDirectAndGraphChecksWithoutDroppingReceipts() throws Exception {
        var contract=AiExternalContract.UNTIL_REVOKED_V1;
        var paths=new ArrayList<>(contract.registryResources());
        paths.addAll(contract.authorizationResources());
        paths.add("/ai/confinement-v2-audit-lookup-catalog.sql");
        for(String path:paths)try(var input=getClass().getResourceAsStream(path)) {
            assertNotNull(input,path);
            String original=new String(input.readAllBytes(),StandardCharsets.UTF_8);
            String sql=AiDailyQuotaCatalog.batch(path,original,contract);
            assertTrue(sql.contains("DAILY_QUOTA_CATALOG_STATE_REFUSED"),path);
            assertTrue(sql.contains("q.ObjectId=m.object_id AND q.ActualHash=HASHBYTES('SHA2_256',m.definition)"),path);
            assertTrue(sql.contains("FROM sys.extended_properties"),path);
            assertEquals(original,AiDailyQuotaCatalog.batch(path,original,AiExternalContract.REMEMBERED_V1),path);
            int expectedProjections=path.contains("confinement-v2-audit-lookup")?1:2;
            assertEquals(expectedProjections,sql.split("SELECT q\\.BaselineDefinition",-1).length-1,path);
        }
    }

    @Test void bothRememberedVerifiersRetainTheirEmbeddedCompatibilityChecks() throws Exception {
        var contract=AiExternalContract.UNTIL_REVOKED_V1;
        var encoded=Pattern.compile("SET @RememberedPredecessor=CONVERT\\(nvarchar\\(max\\),0x([a-f0-9]+)\\s*\\);");
        for(String path:java.util.List.of(AiExternalContract.REMEMBERED_V1.registryResource(),
                                           AiExternalContract.REMEMBERED_V1.authorizationResource())) {
            try(var input=getClass().getResourceAsStream(path)) {
                assertNotNull(input,path);
                var sql=AiDailyQuotaCatalog.batch(path,new String(input.readAllBytes(),StandardCharsets.UTF_8),contract);
                var match=encoded.matcher(sql);
                assertTrue(match.find(),path);
                var nested=new String(HexFormat.of().parseHex(match.group(1)),StandardCharsets.UTF_16LE);
                assertTrue(sql.contains("@QuotaHashExternalDataAdmitV2 binary(32)"),path);
                assertTrue(nested.contains("C1 catalog drift; never refresh receipts."),path);
                assertTrue(nested.contains("HASHBYTES('SHA2_256',m.definition)=@QuotaHashExternalDataAdmitV2"),path);
                if(path.contains("authorization"))assertTrue(nested.contains("CIMD proof module source/owner/context drift."),path);
            }
        }
    }

    @Test void rememberedRegistryKeepsEveryPredecessorCheckInBoundedBatches() throws Exception {
        var path=AiExternalContract.REMEMBERED_V1.registryResource();
        try(var input=getClass().getResourceAsStream(path)) {
            assertNotNull(input);
            String original=new String(input.readAllBytes(),StandardCharsets.UTF_8);
            var batches=AiDailyQuotaCatalog.registryBatches(path,original,AiExternalContract.UNTIL_REVOKED_V1);
            assertEquals(4,batches.size());
            assertTrue(batches.get(0).contains("Explicit C2 successor required"));
            assertTrue(batches.get(1).contains("C1 catalog drift; never refresh receipts."));
            assertTrue(batches.get(2).contains("Registry confinement catalog drift; never refresh receipts."));
            assertTrue(batches.get(3).contains("Remembered catalog drift; never refresh receipts."));
            assertEquals(java.util.List.of(original),
                    AiDailyQuotaCatalog.registryBatches(path,original,AiExternalContract.REMEMBERED_V1));
        }
    }

    @Test void changedOrUnknownVerifierShapeRefusesCompatibility() {
        var contract=AiExternalContract.UNTIL_REVOKED_V1;
        assertThrows(IllegalStateException.class,()->AiDailyQuotaCatalog.batch("/ai/unreviewed.sql","SELECT 1",contract));
        assertThrows(IllegalStateException.class,()->AiDailyQuotaCatalog.batch(contract.registryResource(),"SELECT 1",contract));
        assertThrows(IllegalStateException.class,()->AiDailyQuotaCatalog.batch(
                "/ai/confinement-v2-audit-lookup-catalog.sql","COALESCE(m.definition,N'')+COALESCE(m.definition,N'')",contract));
    }
}
