package com.shale.desktop.session;

import com.shale.core.service.MaterialItemServicePort.*;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MaterialInventoryClientTest {
    @Test void staleWriteTokenAndReturnDateSurviveDesktopJson(){
        var command=new Transfer(1,2,3,4,"CHECKED_OUT",5,null,null,null,LocalDate.of(2030,1,1),null,new byte[]{1,2,3});
        var json=MaterialInventoryClient.JSON.toJson(command);
        assertTrue(json.contains("AQID"),"Server expects Base64 RowVer");
        assertTrue(json.contains("2030-01-01"));
        var decoded=MaterialInventoryClient.JSON.fromJson(json,Transfer.class);
        assertArrayEquals(command.version(),decoded.version());
        assertEquals(command.expectedReturn(),decoded.expectedReturn());
    }
}
