package com.shale.desktop.session;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

final class DesktopServerOriginWiringTest {
    @Test void desktopCannotComposeLegacySqlOrShipItsConfiguration() throws Exception {
        Path desktop = Path.of("src/main/java/com/shale/desktop");
        try (var files = Files.walk(desktop)) {
            for (var file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                for (String marker : java.util.List.of("shale.desktop.legacySql", "com.shale.data.auth.",
                        "com.shale.data.config.DataSources", "java.sql.DriverManager", "javax.sql.DataSource",
                        "DesktopRuntimeSessionProvider", "new SceneManager(", "application.properties"))
                    assertFalse(source.contains(marker), file + " uses " + marker);
            }
        }
        for (String resource : java.util.List.of("application.properties", "application.properties.example"))
            assertFalse(Files.exists(Path.of("src/main/resources", resource)));
    }

    @Test void compositionPassesOneResolvedOriginWithoutIndependentReads() throws Exception {
		Path desktop = Path.of("src/main/java/com/shale/desktop");
		String main = Files.readString(desktop.resolve("MainApp.java"));
		String shell = Files.readString(desktop.resolve("ApiDesktop.java"));
		String session = Files.readString(desktop.resolve("session/ApiSession.java"));
		assertTrue(main.contains("DesktopApiOrigin.startup(packaged, System.getenv())"));
		assertTrue(main.contains("new ApiDesktop(primaryStage, origin,"));
		assertTrue(shell.contains("new ApiSession(origin, installation)"));
		for (String source : java.util.List.of(shell, session)) {
			assertFalse(source.contains("System.getenv"));
			assertFalse(source.contains("SHALE_SERVER_API_BASE_URL"));
		}
		assertFalse(main.contains("legacySql"));
		assertFalse(main.contains("DesktopConfig"));
		assertFalse(Files.exists(desktop.resolve("runtime/DesktopRuntimeSessionProvider.java")));
		assertFalse(Files.exists(desktop.resolve("navigation/SceneRouter.java")));
	}
}
