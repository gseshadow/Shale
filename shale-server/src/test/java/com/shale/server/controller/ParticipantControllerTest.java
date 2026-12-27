package com.shale.server.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.shale.data.runtime.DbSessionProvider;
import com.shale.contracts.Directory.*;
import com.shale.server.runtime.*;
import java.sql.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import com.shale.core.service.CaseServicePort.*;

class ParticipantControllerTest {
    @Test void roleReadsAndMutationsRequireCurrentAdmin() throws Exception {
        var state=mock(ServerRuntimeSessionState.class);
        var db=mock(DbSessionProvider.class);
        var c=mock(Connection.class);
        var ps=mock(PreparedStatement.class);
        var rs=mock(ResultSet.class);
        when(state.requirePrincipal()).thenReturn(new ServerPrincipal(3,7,null));
        when(db.requireConnection()).thenReturn(c);
        when(c.prepareStatement(contains("PrincipalUserId"))).thenReturn(ps);
        when(ps.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(true);
        var controller=new ParticipantController(new DirectoryController(state,db,new ObjectMapper()));
        assertEquals(403,assertThrows(ResponseStatusException.class,controller::roles).getStatusCode().value());
        assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.role(UUID.randomUUID(),
                new CaseTeamRoleCommand(null,1,1,"Test",null,"#123456",1,true,null))).getStatusCode().value());
        verify(ps,times(2)).setInt(1,7);
        verify(ps,times(2)).setInt(2,3);
        verify(c,times(2)).rollback();
        verify(c,never()).commit();
    }

    @Test void unchangedPayloadReplaysButDifferentPayloadConflicts() throws Exception {
        var state=mock(ServerRuntimeSessionState.class);
        var db=mock(DbSessionProvider.class);
        var c=mock(Connection.class);
        var ps=mock(PreparedStatement.class);
        var actor=mock(ResultSet.class);
        var receipt=mock(ResultSet.class);
        var request=UUID.randomUUID();
        var json=new ObjectMapper();
        var q=new PrimaryChange(7,3,4,PrimaryResponsibility.LEGAL_ASSISTANT,5,null);
        var hash=java.security.MessageDigest.getInstance("SHA-256").digest(
                json.writeValueAsBytes(java.util.List.of("case-primary",q)));
        when(state.requirePrincipal()).thenReturn(new ServerPrincipal(3,7,null));
        when(db.requireConnection()).thenReturn(c);
        when(c.prepareStatement(anyString())).thenReturn(ps);
        when(ps.executeQuery()).thenReturn(actor,receipt,actor,receipt);
        when(actor.next()).thenReturn(true);
        when(actor.getBoolean(1)).thenReturn(true);
        when(receipt.next()).thenReturn(true);
        when(receipt.getBytes(1)).thenReturn(hash);
        when(receipt.getInt(2)).thenReturn(4);
        var controller=new ParticipantController(new DirectoryController(state,db,json));
        assertEquals(new Receipt(4,true),controller.primary(request,q).getBody());
        assertEquals(409,assertThrows(ResponseStatusException.class,()->controller.primary(request,
                new PrimaryChange(7,3,4,PrimaryResponsibility.LEGAL_ASSISTANT,6,null))).getStatusCode().value());
        verify(c).commit();
        verify(c).rollback();
        verify(ps,never()).executeUpdate();
    }
}
