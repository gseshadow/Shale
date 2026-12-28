package com.shale.desktop;

import com.shale.core.update.InstalledVersionMetadata;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** Retire only byte-identical 139 payloads after the authenticated 140 shell opens. */
final class WindowsUpgradeResidue {
    private WindowsUpgradeResidue() {}

    // From the manifest-verified ShaleApp-1.1.139.zip. The desktop JAR contains application.properties.
    private static final Map<String, String> OLD = Map.of(
        "shale-desktop-1.1.139.jar", "9ddd58a12e05ade9e6ab28ce07f52439924aa143fdc5ca541aa25a6a27614a17",
        "lib/shale-core-1.1.139.jar", "2a8aa4538b8186dd52e9caa030b974eeb3ff4a301f6adf7909579bba3ae95c49",
        "lib/shale-ui-1.1.139.jar", "d5c9e608bd0c1e8ae76bb3c623f5fac52df34b79a9e9475e467cbf70865d7b13",
        // Only the desktop classpath copy. The installed updater owns app/updater.
        "lib/shale-updater-1.1.139.jar", "70d6982916be83a73878932017ef667207a9c5757cc020116acf5804bdc9d3a5",
        "lib/shale-data-1.1.139.jar", "62b5a0a287f32b8adbcad6f22faf7cafa71a44cccf4cc8557177eb89b573083f",
        "lib/mssql-jdbc-12.6.1.jre11.jar", "3b1a70145dbaff98daa70022791e15becfb2b9534cc9e8cfaa1bdba6a3edeb8e",
        "lib/HikariCP-5.1.0.jar", "a47a6ee62379694ee52c30036f0931b72f9aee2a801d590341ed82bd839e2134");

    static void afterLogin() {
        if (!System.getProperty("os.name", "").startsWith("Windows")) return;
        try {
            Path jar = Path.of(WindowsUpgradeResidue.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (!jar.endsWith("shale-desktop-1.1.140.jar")) return;
            Path root = jar.getParent().getParent();
            if (!root.endsWith("Shale") || !jar.equals(root.resolve("app").resolve(jar.getFileName()))) return;
            retire(root);
        } catch (Exception e) {
            System.err.println("Windows upgrade cleanup deferred.");
        }
    }

    private static boolean plain(Path path, boolean directory) throws IOException {
        var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        return !attributes.isOther() && !attributes.isSymbolicLink()
            && (directory ? attributes.isDirectory() : attributes.isRegularFile())
            && path.toRealPath().equals(path.toAbsolutePath().normalize());
    }

    static void retire(Path root) throws Exception {
        Path app = root.resolve("app");
        Path metadata = app.resolve(InstalledVersionMetadata.FILE_NAME);
        if (!plain(root, true) || !plain(app, true) || !plain(metadata, false)
                || !InstalledVersionMetadata.production("1.1.140").equals(InstalledVersionMetadata.read(metadata))
                || !plain(app.resolve("shale-desktop-1.1.140.jar"), false)
                || !plain(root.resolve("Shale.exe"), false)) return;
        if (!plain(app.resolve("Shale.cfg"), false)) return;
        String config = Files.readString(app.resolve("Shale.cfg"));
        if (!config.lines().anyMatch("app.classpath=$APPDIR\\shale-desktop-1.1.140.jar"::equals)
                || config.contains("*") || OLD.keySet().stream().anyMatch(k -> config.contains(Path.of(k).getFileName().toString()))) return;

        for (Path base : List.of(root, root.resolveSibling("Shale-backup"))) {
            if (Files.notExists(base, LinkOption.NOFOLLOW_LINKS) || !plain(base, true)) continue;
            Path dir = base.resolve("app");
            if (!plain(dir, true) || !plain(base.resolve("Shale.exe"), false)) continue;
            for (var item : OLD.entrySet()) {
                Path file = dir.resolve(item.getKey());
                if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) continue;
                try {
                    if (!plain(file.getParent(), true) || !plain(file, false)) throw new IOException();
                    var digest = MessageDigest.getInstance("SHA-256");
                    try (var in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                        byte[] buffer = new byte[32768];
                        for (int n; (n = in.read(buffer)) != -1;) digest.update(buffer, 0, n);
                    }
                    if (!HexFormat.of().formatHex(digest.digest()).equals(item.getValue())) throw new IOException();
                    Files.delete(file);
                } catch (IOException e) {
                    System.err.println("Legacy payload retained for manual review.");
                }
            }
        }
    }
}
