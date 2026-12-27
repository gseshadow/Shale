package com.shale.server.controller;

import com.shale.core.dto.*;
import com.shale.core.service.CaseServicePort.AddCaseNoteCommand;
import com.shale.contracts.CaseActivity;
import com.shale.contracts.Directory.Receipt;
import com.shale.server.live.InvalidationPublisher;
import com.shale.server.runtime.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CaseActivityControllerTest {
    @Test void queryUsesAuthorizedScopeAndDesktopMidnights() {
        var filter=new CaseActivity.Filter(42,"literal %",CaseUpdateQuery.Sort.OLDEST,
                LocalDate.of(2026,3,8),LocalDate.of(2026,3,8),Set.of(1,2),
                CaseUpdateQuery.Visibility.ACTIVE,null,50,"America/Denver");
        var query=filter.query(9,8);
        assertEquals(9,query.shaleClientId());
        assertEquals(8,query.actorUserId());
        assertEquals(23,Duration.between(query.fromUtc(),query.throughExclusiveUtc()).toHours());
        assertEquals(filter,new CaseActivity.Filter(query));
    }

    @Test void transportPreservesDeletedStateCursorAndVersion() {
        var now=LocalDateTime.of(2026,1,1,12,0,0,123456700);
        var row=new CaseUpdateDto(4,42,"fixture",now,now,8,"Author",new byte[]{1,2,3,4,5,6,7,8},true);
        var page=new CaseUpdatePage(List.of(row),new CaseUpdateQuery.Cursor(now,4));
        var mapper=new tools.jackson.databind.ObjectMapper();
        var bytes=mapper.writeValueAsBytes(new CaseActivity.Page(page));
        var decoded=mapper.readValue(bytes,CaseActivity.Page.class).dto();
        assertEquals(page.next(),decoded.next());
        assertTrue(decoded.items().getFirst().deleted());
        assertArrayEquals(row.rowVersion(),decoded.items().getFirst().rowVersion());
    }

    @Test void onlyCommittedNewUpdatesPublishAndTransportFailureCannotUndoSave() {
        var directory=mock(DirectoryController.class);
        var sessions=mock(ServerRuntimeSessionState.class);
        var live=mock(InvalidationPublisher.class);
        when(sessions.requirePrincipal()).thenReturn(new ServerPrincipal(3,7,null));
        var api=new CaseActivityController(directory,live,sessions);
        var id=UUID.randomUUID();
        var command=new AddCaseNoteCommand(42,81,92,"fixture");
        when(directory.write(eq(id),eq("case-update-add"),eq(command),eq(false),any()))
                .thenThrow(new IllegalStateException())
                .thenReturn(ResponseEntity.ok(new Receipt(42,false)))
                .thenReturn(ResponseEntity.ok(new Receipt(42,true)));
        assertThrows(IllegalStateException.class,()->api.add(id,command));
        verifyNoInteractions(live);
        doThrow(new IllegalStateException()).when(live).caseUpdateAdded(7,3,42);
        assertFalse(api.add(id,command).getBody().replayed());
        assertTrue(api.add(id,command).getBody().replayed());
        verify(live).caseUpdateAdded(7,3,42);
    }
}
