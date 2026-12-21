package com.shale.data.dao;

import com.shale.core.dto.MaterialItemSummaryDto;
import com.shale.core.service.MaterialItemServicePort.*;
import com.shale.data.service.adapter.MaterialItemServiceAdapter;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MaterialInventoryTest {
    private final MaterialItemServiceAdapter service=new MaterialItemServiceAdapter(
        new MaterialItemDao(()->{throw new AssertionError("Invalid operation reached SQL");}));

    @Test void receiptDefaultsPreserveAuthenticatedActorAndUnknownSource(){
        for(String format:new String[]{"PAPER","ELECTRONIC_FILE"}){
            var c=new CreateMaterialItemCommand(1,7,3,null,5,format,"Title",null,null,null,null,0,null,
                null,null,null,null,null,null,null,null,null,null);
            assertEquals(7,c.receivedByUserId());
            assertEquals(1,c.quantityCount());
            assertEquals("IN_FIRM_CUSTODY",c.custodyStatus());
            assertEquals("Unknown",c.sourceText());
            assertNotNull(c.receivedAt());
        }
    }

    @Test void materialNumbersDoNotCollideBeyondSixDigits(){
        for(long id:new long[]{1,1000001,Long.MAX_VALUE}){
            var item=new MaterialItemSummaryDto(id,UUID.randomUUID(),1,3,null,5,null,null,null,null,
                null,null,null,null,null,null,null,null,null,null);
            assertEquals(id==1?"MAT-000001":"MAT-"+id,item.materialNumber());
        }
    }

    @Test void transferRejectsAmbiguousOrMissingHoldersBeforeSql(){
        assertThrows(IllegalArgumentException.class,()->service.transfer(new Transfer(1,2,3,4,
            "WITH_REVIEWER",null,1,2,null,null,null,new byte[8])));
        assertThrows(IllegalArgumentException.class,()->service.transfer(new Transfer(1,2,3,4,
            "CHECKED_OUT",null,null,null,null,null,null,new byte[8])));
    }

    @Test void sensitiveReadsRequireAnAuditSink(){
        assertThrows(IllegalStateException.class,()->service.history(3,4,1,0));
        assertThrows(IllegalStateException.class,()->service.identify(3,1,"MAT-000001"));
    }

    @Test void settingsRequireVersionForExistingLocation(){
        assertThrows(IllegalArgumentException.class,()->service.saveLocation(1,2,
            new Location(5,"Records",null,null,"BOTH",1,false,null)));
    }
}
