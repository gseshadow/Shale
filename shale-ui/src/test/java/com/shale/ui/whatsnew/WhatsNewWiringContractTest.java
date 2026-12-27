package com.shale.ui.whatsnew;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

final class WhatsNewWiringContractTest {
	@Test void authenticatedShellTriggersAfterInitialRouteAndLogoutResetsTheLaunchGuard() throws Exception {
		String source = Files.readString(Path.of("../shale-desktop/src/main/java/com/shale/desktop/ApiDesktop.java"));
        int shell = source.indexOf("stage.getScene().setRoot(root)");
        int route = source.indexOf("shell.focusInitialPage()", shell);
        int render = source.indexOf("render();", route);
        int trigger = source.indexOf("startAnnouncements(session)", render);
        assertTrue(shell >= 0 && route > shell && render > route && trigger > render);
        int teardown = source.indexOf("private void stopLifecycle()");
        assertTrue(teardown >= 0 && source.indexOf("stopAnnouncements();", teardown) > teardown);
        assertTrue(source.contains("if (announcements != null) announcements.close();"));
        assertTrue(source.contains("announcements = null;"));
        assertTrue(source.contains("new com.shale.desktop.session.ReleaseAnnouncements(session)"));
        assertTrue(source.contains("WhatsNewCoordinator(releases, releases,"));
        assertTrue(source.contains("announcements.start(data.context().tenant(), data.context().employee())"));
	}

	@Test void bothPrimaryActionAndOrdinaryWindowCloseCrossTheDismissalBoundary() throws Exception {
		String source = Files.readString(Path.of("src/main/java/com/shale/ui/whatsnew/WhatsNewDialog.java"));
		assertTrue(source.contains("stage.setOnCloseRequest"), "the ordinary window close must count as dismissal");
		assertTrue(source.contains("ActionButtonFactory.semantic(\"Got it\""), "the primary action must be explicit");
		assertTrue(source.contains("completed.compareAndSet(false, true)"), "either close path must acknowledge at most once");
	}
}
