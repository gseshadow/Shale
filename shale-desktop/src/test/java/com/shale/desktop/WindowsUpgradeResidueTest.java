package com.shale.desktop;

import com.shale.core.update.InstalledVersionMetadata;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class WindowsUpgradeResidueTest {
    @Test void onlyKnownBytesAfterVersionValidation(@TempDir Path temp) throws Exception {
        Path root = temp.resolve("Shale");
        Path app = root.resolve("app");
        Path backup = temp.resolve("Shale-backup");
        for (var base : java.util.List.of(root, backup)) {
            Files.createDirectories(base.resolve("app/lib"));
            Files.createFile(base.resolve("Shale.exe"));
            Files.writeString(base.resolve("app/shale-desktop-1.1.139.jar"), "unknown");
            Files.writeString(base.resolve("app/lib/keep.jar"), "unrelated");
        }
        Files.createFile(app.resolve("shale-desktop-1.1.140.jar"));
        Files.writeString(app.resolve("Shale.cfg"), "app.classpath=$APPDIR\\shale-desktop-1.1.140.jar\n");
        Path metadata = app.resolve(InstalledVersionMetadata.FILE_NAME);
        InstalledVersionMetadata.production("1.1.139").writeAtomically(metadata);
        WindowsUpgradeResidue.retire(root);
        InstalledVersionMetadata.production("1.1.140").writeAtomically(metadata);
        WindowsUpgradeResidue.retire(root);
        WindowsUpgradeResidue.retire(root);
        for (var base : java.util.List.of(root, backup)) {
            assertEquals("unknown", Files.readString(base.resolve("app/shale-desktop-1.1.139.jar")));
            assertEquals("unrelated", Files.readString(base.resolve("app/lib/keep.jar")));
        }
    }
}
