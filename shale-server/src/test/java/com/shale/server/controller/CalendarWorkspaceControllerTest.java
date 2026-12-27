package com.shale.server.controller;

import com.shale.core.model.CalendarEventType;
import com.shale.data.runtime.DbSessionProvider;
import com.shale.server.runtime.ServerRuntimeSessionState;
import com.shale.contracts.CalendarWorkspace.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CalendarWorkspaceControllerTest {
    @Test void anonymousCallsFailBeforeOpeningTheDatabase() {
        var db=mock(DbSessionProvider.class);
        var calendar=new CalendarWorkspaceController(new DirectoryController(
                new ServerRuntimeSessionState(),db,new ObjectMapper()));
        var leap=LocalDateTime.of(2028,2,29,0,0);
        assertThrows(ResponseStatusException.class,()->calendar.feed(new Range(leap,leap.plusDays(1),null,null)));
        assertThrows(ResponseStatusException.class,()->calendar.event(7));
        assertThrows(ResponseStatusException.class,()->calendar.remove(UUID.randomUUID(),new Delete(7,new byte[8])));
        assertThrows(ResponseStatusException.class,()->calendar.listCaseDatesForCase(1));
        assertThrows(ResponseStatusException.class,()->calendar.listCaseDateTypesForAdministration());
        verifyNoInteractions(db);
    }

    @Test void inactiveOrProjectedTypesCannotBecomeManualEvents() {
        assertTrue(selectable("meeting",true));
        assertFalse(selectable("meeting",false));
        for(String key:new String[]{"projected_custom","task_due_date","task_due","case_deadline",
                "statute_of_limitations","tort_notice_deadline","discovery_deadline","case_date"})
            assertFalse(selectable(key,true),key);
    }

    private static boolean selectable(String key,boolean active) {
        return CalendarWorkspaceController.isSelectableManualType(
                new CalendarEventType(1,1,key,"Type",null,1,active,null,null));
    }
}
