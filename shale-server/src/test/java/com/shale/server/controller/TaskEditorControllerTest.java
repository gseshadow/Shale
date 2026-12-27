package com.shale.server.controller;

import com.shale.contracts.*;

import com.shale.data.dao.*;
import com.shale.data.dao.EntityActionAuditEvent.*;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TaskEditorControllerTest {
    @Test void onlyOuterScopeCanEndTheTransaction() throws Exception {
        var calls = new AtomicInteger();
        var lease = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class}, (p,m,a) -> { calls.incrementAndGet(); return null; });
        var borrowed = TaskEditorController.borrowed(lease);
        borrowed.close();
        assertThrows(SQLException.class, borrowed::commit);
        assertThrows(SQLException.class, borrowed::rollback);
        assertThrows(SQLException.class, () -> borrowed.setAutoCommit(true));
        assertEquals(0, calls.get());
        borrowed.prepareStatement("SELECT 1");
        assertEquals(1, calls.get());
    }

    @Test void taskAuditCarriesCaseAndActorWithoutDomainValues() {
        for (var action : List.of(Action.CREATED, Action.UPDATED, Action.STATUS_CHANGED, Action.ADDED,
                Action.DELETED, Action.LINKED, Action.UNLINKED)) {
            var event = EntityActionAuditEvent.now(1,2,EntityType.TASK,3,action,EntityType.CASE,4L,Map.of());
            assertEquals(2, event.actorUserId());
            assertEquals(4L, event.parentEntityId());
            assertTrue(event.metadata().isEmpty());
        }
        assertThrows(IllegalArgumentException.class, () ->
                EntityActionAuditEvent.now(1,2,EntityType.TASK,3,Action.RELEASED,EntityType.CASE,4L,Map.of()));
    }

    @Test void partialPagesCannotCrossOwnersOrChangeTotals() {
        var board = new DashboardSnapshot(1,2,false,false,false,List.of(),List.of(),List.of(),
                List.of(),List.of(),List.of(),Map.of(),List.of(),Set.of(),Set.of(),List.of(),501,"initial");
        for (var page : List.of(new DashboardSnapshot.Page(2,2,0,501,null,null,null,"initial"),
                new DashboardSnapshot.Page(1,3,0,501,null,null,null,"initial"),
                new DashboardSnapshot.Page(1,2,500,501,null,null,null,"initial"),
                new DashboardSnapshot.Page(1,2,0,500,null,null,null,"initial"),
                new DashboardSnapshot.Page(1,2,0,501,List.of(),List.of(),Map.of(),"initial"),
                new DashboardSnapshot.Page(1,2,0,501,null,null,null,"changed")))
            assertThrows(IllegalArgumentException.class, () -> board.append(page));
    }
}
