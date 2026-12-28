// This test entry point is compiled separately. It never starts Windows Installer.
using System;
using System.IO;
using System.Reflection;

internal static class SetupTests {
    static bool Allow(string name, string body) {
        var f = Path.GetTempFileName();
        try {
            File.WriteAllText(f,body);
            return (bool)typeof(Setup).GetMethod("Restorable", BindingFlags.NonPublic | BindingFlags.Static)
                .Invoke(null,new object[] {name,f});
        } finally { File.Delete(f); }
    }

    static int Main() {
        foreach (var path in new[]{@"notes.txt", @"app\keep.txt", @"app\private\sample.bin", @"recent-searches\tenant-1-user-2.json"})
            if (!Allow(path, "synthetic")) return 1;
        foreach (var path in new[]{"Shale.exe", "app.config", "Shale.cfg", "database.properties", "settings.xml",
                @"app\lib\tool.jar", "payload.dll", "other.ps1", "demo.lnk", @"credentials\remember.dpapi"})
            if (Allow(path, "synthetic")) return 2;
        foreach (var text in new[]{"MZtest", "PKtest", "password=synthetic", "Token: synthetic", "a\0b", "jdbc:synthetic"})
            if (Allow("sample.txt", text)) return 3;
        return 0;
    }
}

internal static class Payload { public const string Hash="unused", Product="unused"; }
