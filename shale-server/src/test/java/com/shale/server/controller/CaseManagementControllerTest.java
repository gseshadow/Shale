package com.shale.server.controller;

import com.shale.data.runtime.DbSessionProvider;
import com.shale.server.runtime.ServerRuntimeSessionState;
import com.shale.contracts.CaseManagement.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import java.util.List;
import com.shale.core.model.*;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CaseManagementControllerTest {
    @Test void noCaseDataOrChangesWithoutAnAuthenticatedEmployee() {
        var db=mock(DbSessionProvider.class);
        var api=new CaseManagementController(new DirectoryController(
                new ServerRuntimeSessionState(),db,new ObjectMapper()));
        var key=UUID.randomUUID();
        var deletion=new Delete(12,new byte[8]);
        assertThrows(ResponseStatusException.class,()->api.detail(12));
        assertThrows(ResponseStatusException.class,()->api.summary(12));
        assertThrows(ResponseStatusException.class,()->api.listCaseLinks(12));
        assertThrows(ResponseStatusException.class,()->api.duplicates(new Match("Example")));
        assertThrows(ResponseStatusException.class,()->api.submit(key,new Submit(null,null)));
        assertThrows(ResponseStatusException.class,()->api.delete(key,deletion));
        assertThrows(ResponseStatusException.class,()->api.restore(key,deletion));
        verifyNoInteractions(db);
    }

    @Test void desktopTransportRequiresJsonObjectsEvenForEmptyChoicesAndCounts() {
        var json=new ObjectMapper();
        assertTrue(json.valueToTree(new Rows<>(List.of())).path("items").isArray());
        assertEquals(12,json.valueToTree(new Total(12)).path("value").asInt());
    }

    @Test void missingUpdateValueCannotClearAnExistingDeadline() {
        var key=MigratedCaseDateKey.DATE_OF_INJURY;
        var version=new byte[8];
        var value=new CompatibilityCaseDateMutation.Value(java.time.LocalDate.of(2028,2,29).atStartOfDay(),null,true);
        var json=new ObjectMapper();
        for(var change:List.of(new DateChange(Intent.CREATE,null,version,value),
                new DateChange(Intent.UPDATE,1L,version,value),
                new DateChange(Intent.CLEAR,1L,version,null),
                new DateChange(Intent.UNCHANGED,null,null,null))) {
            var decoded=json.readValue(json.writeValueAsBytes(change),DateChange.class);
            var rebuilt=DateChange.from(decoded.mutation(key));
            assertEquals(change.intent(),rebuilt.intent());
            assertEquals(change.value(),rebuilt.value());
            assertEquals(change.occurrenceId(),rebuilt.occurrenceId());
            assertArrayEquals(change.version(),rebuilt.version());
        }
        assertThrows(IllegalArgumentException.class,()->new DateChange(Intent.UPDATE,1L,version,null).mutation(key));
    }
}
