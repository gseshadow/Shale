package com.shale.ui.controller;

import com.shale.contracts.*;

import static com.shale.ui.testutil.JavaFxTestSupport.runAndWait;
import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;
import javafx.application.Platform;
import org.junit.jupiter.api.Test;

import com.shale.contracts.UserRecords;
import com.shale.ui.component.CommittedChangeTracker;

class FirmWideRoleDefinitionRefreshTest {
    private static final int TENANT = 812345;

    @Test void reopeningPanesLoadsOncePerMatchingTenantAndNeverAfterClose() {
        runAndWait(() -> {
            AtomicInteger loads = new AtomicInteger();
            UserRecords dao = NoAccess.port(UserRecords.class);
            for (int i = 0; i < 3; i++) {
                var pane = new UserManagementPane(NoAccess.employees(), task -> loads.incrementAndGet(),
                        new CommittedChangeTracker(), TENANT, 11);
                try {
                    FirmWideRoleDefinitionRefresh.publish(TENANT + 1);
                    assertEquals(i, loads.get(), "Foreign tenant triggered a reload");
                    FirmWideRoleDefinitionRefresh.publish(TENANT);
                    assertEquals(i + 1, loads.get(), "Expected one reload per live pane");
                } finally {
                    pane.dispose();
                    pane.dispose();
                }
                FirmWideRoleDefinitionRefresh.publish(TENANT);
                assertEquals(i + 1, loads.get(), "Closed pane reloaded");
            }
        });
    }

    @Test void userDetailReleasesAndReacquiresItsHandleWithTheWindow() {
        runAndWait(() -> {
            var loader = new javafx.fxml.FXMLLoader(UserController.class.getResource("/fxml/user.fxml"));
            javafx.scene.Parent root = loader.load();
            UserController controller = loader.getController();
            var handle = UserController.class.getDeclaredField("roleRefreshSubscription");
            handle.setAccessible(true);
            var stage = new javafx.stage.Stage();
            stage.setScene(new javafx.scene.Scene(root));
            try {
                for (int i = 0; i < 3; i++) {
                    stage.show();
                    assertNotNull(handle.get(controller), "Visible detail needs a live subscription");
                    stage.hide();
                    assertNull(handle.get(controller), "Hidden detail must release its subscription");
                }
            } finally {
                stage.close();
            }
        });
    }

    @Test void queuedPublicationSkipsClosedHandleAndRunsSurvivorOnFxThread() {
        AtomicInteger closed = new AtomicInteger();
        AtomicInteger live = new AtomicInteger();
        try (var survivor = FirmWideRoleDefinitionRefresh.subscribe(tenant ->
                live.addAndGet(Platform.isFxApplicationThread() && tenant == TENANT ? 1 : -1))) {
            runAndWait(() -> {
                try (var first = FirmWideRoleDefinitionRefresh.subscribe(tenant -> closed.incrementAndGet())) {
                    Thread worker = Thread.startVirtualThread(() -> FirmWideRoleDefinitionRefresh.publish(TENANT));
                    worker.join();
                }
            });
            runAndWait(() -> {
                assertEquals(0, closed.get(), "Queued work reached a disposed view");
                assertEquals(1, live.get(), "Surviving view must receive one FX delivery");
            });
        }
    }
}
