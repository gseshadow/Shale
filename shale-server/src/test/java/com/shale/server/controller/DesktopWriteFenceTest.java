package com.shale.server.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.shale.server.runtime.*;
import java.sql.*;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.server.ResponseStatusException;

class DesktopWriteFenceTest {
    @Test void missingRotatedAndExpiredSessionsFailClosed() throws Exception {
        @SuppressWarnings("unchecked")
        ObjectProvider<HttpServletRequest> requests = mock(ObjectProvider.class);
        var request = mock(HttpServletRequest.class);
        when(requests.getIfAvailable()).thenReturn(request);
        var state = new ServerRuntimeSessionState(mock(ServerSessionResolver.class), requests);
        var actor = new ServerPrincipal(2, 7, null);
        var connection = mock(Connection.class);
        var sql = mock(PreparedStatement.class);
        var rows = mock(ResultSet.class);
        when(connection.prepareStatement(contains("HOLDLOCK"))).thenReturn(sql);
        when(sql.executeQuery()).thenReturn(rows);
        assertThrows(ResponseStatusException.class, () -> state.fenceDesktopWrite(connection, actor));
        var sid = java.util.UUID.randomUUID();
        var jti = java.util.UUID.randomUUID();
        var token = new VerifiedAuthToken(actor,jti.toString(),1,Long.MAX_VALUE,sid.toString());
        when(request.getAttribute(VerifiedAuthToken.class.getName())).thenReturn(token);
        assertEquals(401, assertThrows(ResponseStatusException.class,
                () -> state.fenceDesktopWrite(connection,actor)).getStatusCode().value());
        when(rows.next()).thenReturn(true);
        state.fenceDesktopWrite(connection, actor);
        verify(sql,times(2)).setObject(3,sid);
        verify(sql,times(2)).setObject(4,jti);
        assertThrows(ResponseStatusException.class,
                () -> state.fenceDesktopWrite(connection,new ServerPrincipal(2,8,null)));
        when(request.getAttribute(VerifiedAuthToken.class.getName())).thenReturn(
                new VerifiedAuthToken(actor,jti.toString(),1,2,sid.toString()));
        assertThrows(ResponseStatusException.class, () -> state.fenceDesktopWrite(connection,actor));
        verify(connection,never()).commit();
    }
}
