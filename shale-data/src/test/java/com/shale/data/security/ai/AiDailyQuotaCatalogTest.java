package com.shale.data.security.ai;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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

    @Test void changedOrUnknownVerifierShapeRefusesCompatibility() {
        var contract=AiExternalContract.UNTIL_REVOKED_V1;
        assertThrows(IllegalStateException.class,()->AiDailyQuotaCatalog.batch("/ai/unreviewed.sql","SELECT 1",contract));
        assertThrows(IllegalStateException.class,()->AiDailyQuotaCatalog.batch(contract.registryResource(),"SELECT 1",contract));
        assertThrows(IllegalStateException.class,()->AiDailyQuotaCatalog.batch(
                "/ai/confinement-v2-audit-lookup-catalog.sql","COALESCE(m.definition,N'')+COALESCE(m.definition,N'')",contract));
    }
}
