package com.shale.server.controller;

import com.shale.data.runtime.DbSessionProvider;
import com.shale.core.service.NotificationServicePort;
import com.shale.server.runtime.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkspaceControllerTest {
    private final NotificationServicePort notifications = mock(NotificationServicePort.class);
    private final DbSessionProvider db = mock(DbSessionProvider.class);
    private final ServerRuntimeSessionState state = mock(ServerRuntimeSessionState.class);
    private final WorkspaceController controller = new WorkspaceController(state, db, notifications);

    @Test void onlyCurrentPrincipalMayMutateOwnedNotifications() {
        when(state.requirePrincipal()).thenReturn(new ServerPrincipal(17, 23, "fixture@example.test"));
        controller.read(5);
        controller.dismiss(6);
        verify(notifications).markRead(23, 17, 5);
        verify(notifications).dismiss(23, 17, 6);
        assertThrows(ResponseStatusException.class, () -> controller.read(-1));
        verifyNoMoreInteractions(notifications);
    }

    @Test void rejectsUnscopedRequestsBeforeDataAccess() {
        var anonymous = new WorkspaceController(new ServerRuntimeSessionState(), db, notifications);
        assertThrows(ResponseStatusException.class, anonymous::context);
        assertThrows(ResponseStatusException.class, () -> anonymous.dismiss(1));
        assertThrows(ResponseStatusException.class, () -> anonymous.save(
                new WorkspaceController.Preference("appearance.theme", "LIGHT")));
        verifyNoInteractions(db, notifications);
    }

    @Test void settingsAreAllowlistedByNameAndValue() {
        assertTrue(WorkspaceController.allowed("calendar.layer.case_dates.visible","true"));
        assertTrue(WorkspaceController.allowed("calendar.layer.case_dates.visible","false"));
        assertFalse(WorkspaceController.allowed("calendar.layer.case_dates.visible","1"));
        assertTrue(WorkspaceController.allowed("appearance.theme", "DARK"));
        assertTrue(WorkspaceController.allowed("my_shale_tasks.task_sort", "Due Date (Latest)"));
        assertFalse(WorkspaceController.allowed("appearance.theme", "custom"));
        assertFalse(WorkspaceController.allowed("is_admin", "true"));
        assertThrows(ResponseStatusException.class, () -> controller.save(
                new WorkspaceController.Preference("employee", "17")));
        verifyNoInteractions(db);
    }
}
