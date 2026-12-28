// Windows x64, .NET Framework 4.8. No command-line overrides or external installer sources.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Security.AccessControl;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Security.Principal;
using System.Text;
using System.Text.RegularExpressions;
using System.Windows.Forms;
using Microsoft.Win32;

[assembly: AssemblyTitle("Shale Setup")]
[assembly: AssemblyVersion("1.1.140.0")]
internal static class Setup {
    const string Version = "1.1.140";
    const string Upgrade = "{E66C3164-CAC0-3DA4-BBF7-AD0299059575}";
    const string Legacy = "{149CECCC-A511-3598-9DFB-CC34901967FF}";
    const string Marker = "RM_RF48431AECBD69377EA800D62616352F20";
    static readonly string Local = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
    static readonly string Root = Path.Combine(Local, "Shale");
    static readonly string Vault = Path.Combine(Local, "ShaleSetupRecovery");
    static readonly string Pending = Path.Combine(Vault, "pending");
    static readonly SecurityIdentifier User = WindowsIdentity.GetCurrent().User;
    static readonly HashSet<string> Known = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
    static readonly HashSet<string> Current = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
    static string phase;
    static Label label;
    static bool heldForReview;
    [StructLayout(LayoutKind.Sequential)]
    struct FileDetails {
        public uint attributes, creationLow, creationHigh, accessLow, accessHigh, writeLow,
            writeHigh, serial, lengthHigh, lengthLow, links, indexHigh, indexLow;
    }
    [DllImport("kernel32.dll")]
    static extern bool GetFileInformationByHandle(Microsoft.Win32.SafeHandles.SafeFileHandle handle,
                                                 out FileDetails details);
    static void Status(string s) { phase = s; label.Invoke((Action)delegate {label.Text = s;}); }
    static void Require(bool ok) { if (!ok) throw new InvalidDataException(); }

    [StructLayout(LayoutKind.Sequential, CharSet=CharSet.Unicode)]
    struct TrustFile { public int size; public string path; public IntPtr handle, subject; }
    [StructLayout(LayoutKind.Sequential)]
    struct TrustData {
        public int size;
        public IntPtr policy, client;
        public int ui, revocation, choice;
        public IntPtr file;
        public int action;
        public IntPtr state, url;
        public int flags, context;
        public IntPtr settings;
    }
    [DllImport("wintrust.dll", ExactSpelling=true)]
    static extern int WinVerifyTrust(IntPtr window, ref Guid action, ref TrustData data);
    [DllImport("msi.dll", CharSet=CharSet.Unicode)]
    static extern uint MsiEnumRelatedProducts(string upgrade, int reserved, int index, StringBuilder result);
    [DllImport("kernel32.dll", CharSet=CharSet.Unicode)]
    static extern bool SetDefaultDllDirectories(uint flags);
    static void Trusted(string path) {
        var action = new Guid("00AAC56B-CD44-11d0-8CC2-00C04FC295EE");
        var f = new TrustFile {size = Marshal.SizeOf(typeof(TrustFile)), path = path};
        var ptr = Marshal.AllocHGlobal(f.size);
        Marshal.StructureToPtr(f, ptr, false);
        try {
            var data = new TrustData {size = Marshal.SizeOf(typeof(TrustData)), ui=2, choice=1, file=ptr,
                flags=0x1000 | 0x2000}; // cache-only chain retrieval, disable MD2/MD4
            Require(WinVerifyTrust(new IntPtr(-1), ref action, ref data) == 0);
            using (var cert = new X509Certificate2(X509Certificate.CreateFromSignedFile(path)))
                Require(cert.GetNameInfo(X509NameType.SimpleName, false) == "Brian Downing");
        } finally {
            Marshal.DestroyStructure(ptr, typeof(TrustFile));
            Marshal.FreeHGlobal(ptr);
        }
    }
    static Stream Resource(string key) { return typeof(Setup).Assembly.GetManifestResourceStream(key); }
    static string Digest(Stream src) {
        using (var hash = SHA256.Create()) return BitConverter.ToString(hash.ComputeHash(src)).Replace("-", "");
    }
    static string Hash(string path) {
        using (var f = File.Open(path, FileMode.Open, FileAccess.Read, FileShare.Read)) {
            FileDetails info;
            Require(GetFileInformationByHandle(f.SafeFileHandle, out info) && info.links == 1);
            return Digest(f);
        }
    }
    static void Index(string key, HashSet<string> dest) {
        using (var r = new StreamReader(Resource(key))) {
            string line;
            while ((line = r.ReadLine()) != null) dest.Add(line);
        }
        Require(dest.Count > 100);
    }
    [StructLayout(LayoutKind.Sequential, CharSet=CharSet.Unicode)]
    struct StreamDetails {
        public long length;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst=296)] public string name;
    }
    [DllImport("kernel32.dll", CharSet=CharSet.Unicode, SetLastError=true)]
    static extern IntPtr FindFirstStreamW(string path, int level, out StreamDetails result, int flags);
    [DllImport("kernel32.dll", CharSet=CharSet.Unicode, SetLastError=true)]
    static extern bool FindNextStreamW(IntPtr handle, out StreamDetails result);
    [DllImport("kernel32.dll")]
    static extern bool FindClose(IntPtr handle);
    static void OnlyDefaultStream(string file) {
        StreamDetails stream;
        var handle=FindFirstStreamW(file,0,out stream,0);
        Require(handle!=new IntPtr(-1));
        try {
            Require(stream.name=="::$DATA");
            Require(!FindNextStreamW(handle,out stream) && Marshal.GetLastWin32Error()==38);
        } finally { FindClose(handle); }
    }
    static void Plain(string path, bool dir) {
        var a = File.GetAttributes(path);
        Require((a & (FileAttributes.ReparsePoint | FileAttributes.Directory | FileAttributes.Offline))
            == (dir ? FileAttributes.Directory : 0));
        FileSystemSecurity acl = dir ? (FileSystemSecurity)Directory.GetAccessControl(path) : File.GetAccessControl(path);
        Require(User.Equals(acl.GetOwner(typeof(SecurityIdentifier))));
    }
    static void PrivateDirectory(string path) {
        if (!Directory.Exists(path)) {
            var acl = new DirectorySecurity();
            acl.SetAccessRuleProtection(true, false);
            foreach (var sid in new[]{User, new SecurityIdentifier(WellKnownSidType.LocalSystemSid, null)})
                acl.AddAccessRule(new FileSystemAccessRule(sid, FileSystemRights.FullControl,
                    InheritanceFlags.ContainerInherit | InheritanceFlags.ObjectInherit,
                    PropagationFlags.None, AccessControlType.Allow));
            Directory.CreateDirectory(path, acl);
        }
        Plain(path,true);
        var permissions = Directory.GetAccessControl(path);
        Require(permissions.AreAccessRulesProtected);
        foreach (FileSystemAccessRule rule in permissions.GetAccessRules(true,true,typeof(SecurityIdentifier)))
            Require(rule.IdentityReference.Equals(User) || rule.IdentityReference.Value == "S-1-5-18");
    }
    static bool AtRoot(object value) {
        return value is string && Root.Equals(((string)value).TrimEnd('\\'), StringComparison.OrdinalIgnoreCase);
    }
    static bool Installed139() {
        var id = new StringBuilder(39);
        uint code = MsiEnumRelatedProducts(Upgrade,0,0,id);
        using (var key = Registry.CurrentUser.OpenSubKey(@"SOFTWARE\Shale\Desktop")) {
            if (code == 259) { Require(key == null); return false; }
            Require(code == 0 && key != null && key.GetValue("scope") as string == "perUser"
                && User.Value == key.GetValue("ownerSid") as string && AtRoot(key.GetValue("installRoot"))
                && Upgrade.Equals(key.GetValue("upgradeCode") as string, StringComparison.OrdinalIgnoreCase));
            Require(MsiEnumRelatedProducts(Upgrade,0,1,new StringBuilder(39)) == 259);
            if (Legacy.Equals(id.ToString(),StringComparison.OrdinalIgnoreCase)) {
                using (var old = Registry.CurrentUser.OpenSubKey(@"Software\Get Downing\Shale\1.1.139"))
                    Require(old != null && AtRoot(old.GetValue(Marker, null, RegistryValueOptions.DoNotExpandEnvironmentNames)));
                return true;
            }
            Require(id.ToString().Equals(Payload.Product, StringComparison.OrdinalIgnoreCase));
            return false;
        }
    }

    static IEnumerable<string> Walk(string dir) {
        Plain(dir, true);
        foreach (string name in Directory.EnumerateFileSystemEntries(dir)) {
            string part = Path.GetFileName(name);
            Require(part.TrimEnd(' ','.') == part && part.Length > 0 && name.Length < 245);
            if (Directory.Exists(name)) {
                foreach (string file in Walk(name)) yield return file;
            } else {
                Plain(name,false);
                OnlyDefaultStream(name);
                yield return name;
            }
        }
    }
    static string Fingerprint(string dir) {
        // The entire tree moves on the same volume. No credential or user-content log.
        using (var bytes = new MemoryStream()) {
            int count=0;
            foreach (string file in Walk(dir).OrderBy(p => p,StringComparer.Ordinal)) {
                Require(++count <= 50000);
                byte[] row = Encoding.UTF8.GetBytes(file.Substring(dir.Length) + "\0" + Hash(file) + "\n");
                bytes.Write(row,0,row.Length);
            }
            bytes.Position=0;
            return Digest(bytes);
        }
    }
    static void Save(string path, string value) {
        string temp = Path.Combine(Pending,Guid.NewGuid().ToString("N"));
        using (var s = File.Open(temp,FileMode.CreateNew,FileAccess.Write,FileShare.None)) {
            byte[] bytes = Encoding.ASCII.GetBytes(value);
            s.Write(bytes,0,bytes.Length); s.Flush(true);
        }
        File.Move(temp,path);
    }
    static string Stage(string source, string slot) {
        string saved = Path.Combine(Pending,slot), stamp = saved + ".sha";
        if (!Directory.Exists(saved) && !Directory.Exists(source)) {
            Require(!File.Exists(stamp) && !File.Exists(source)); return null;
        }
        if (!Directory.Exists(saved)) {
            string before = Fingerprint(source);
            if (!File.Exists(stamp)) Save(stamp,before);
            Require(File.ReadAllText(stamp) == before);
            Directory.Move(source,saved);
        }
        Require(!Directory.Exists(source) && File.ReadAllText(stamp) == Fingerprint(saved));
        return saved;
    }
    static bool Restorable(string relative, string file) {
        if (relative == @"credentials\remember.dpapi")
            return new FileInfo(file).Length <= 65536 && File.ReadAllBytes(file).Take(20)
                .SequenceEqual(new byte[]{1,0,0,0,208,140,157,223,1,21,209,17,140,122,0,192,79,194,151,235});
        bool history = Regex.IsMatch(relative, @"^(recent-searches\\tenant-\d+-user-\d+|drafts\\new-intake-\d+-\d+)\.json$");
        if (!history && !Regex.IsMatch(relative,@"\.(txt|md|csv|bin)$",RegexOptions.IgnoreCase)) return false;
        if (new FileInfo(file).Length > 4194304) return false;
        string text;
        try { text = new UTF8Encoding(false,true).GetString(File.ReadAllBytes(file)); }
        catch (DecoderFallbackException) { return false; }
        if (text.StartsWith("MZ") || text.StartsWith("PK") || text.Any(c=>char.IsControl(c) && c!='\n' && c!='\r' && c!='\t')) return false;
        return !Regex.IsMatch(text, @"password|passwd|pwd|credential|secret|token|private.key|connectionstring|jdbc:|accountkey|sharedaccess|api.?key|bearer |://|[?&]sig=", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);
    }
    static void Parents(string dir) {
        if (!Directory.Exists(dir)) {
            Parents(Path.GetDirectoryName(dir));
            Directory.CreateDirectory(dir);
        }
        Plain(dir,true);
    }
    static int Restore(string slot, string target) {
        string saved = Path.Combine(Pending,slot);
        if (!Directory.Exists(saved)) return 0;
        int retained=0;
        foreach (string file in Walk(saved).ToList()) {
            string relative = file.Substring(saved.Length+1);
            string sha = Hash(file);
            if (!Known.Contains(sha+" "+relative)) {
                if (!Restorable(relative,file)) { retained++; continue; }
                string dest = Path.Combine(target,relative);
                Parents(Path.GetDirectoryName(dest));
                if (!File.Exists(dest)) {
                    string temp = Path.Combine(Pending,Guid.NewGuid().ToString("N"));
                    // Copy the verified default stream only. Never propagate hidden alternate streams.
                    using (var src=File.OpenRead(file))
                    using (var dst=File.Open(temp,FileMode.CreateNew,FileAccess.Write,FileShare.None)) {
                        src.CopyTo(dst);
                        dst.Flush(true);
                    }
                    Require(Hash(temp) == sha);
                    File.Move(temp,dest);
                }
                Plain(dest,false);
                if (Hash(dest)!=sha) { retained++; continue; }
            }
            // Only a verified application file or a byte-verified restored copy.
            Require(Hash(file)==sha);
            if ((File.GetAttributes(file) & FileAttributes.ReadOnly)!=0)
                File.SetAttributes(file, File.GetAttributes(file) & ~FileAttributes.ReadOnly);
            File.Delete(file);
        }
        return retained;
    }
    static bool Complete() {
        if (!Directory.Exists(Root)) return false;
        Plain(Root,true);
        foreach (string name in new[]{"Shale.exe", @"app\Shale.cfg", @"app\shale-desktop-1.1.140.jar",
                @"app\updater\ShaleUpdater.exe", @"app\updater\app\shale-updater-1.1.140.jar"}) {
            string path=Path.Combine(Root,name);
            if (!File.Exists(path)) return false;
            Plain(path,false);
            if (!Current.Contains(Hash(path)+" "+name)) return false;
        }
        return true;
    }
    static void Install(string msi) {
        string backup = Root+"-backup";
        Status("Checking your Shale installation. Please close Shale before continuing.");
        Require(!new[]{"Shale","ShaleUpdater","ShaleRegistrationDiagnostic"}.Any(n=>Process.GetProcessesByName(n).Length!=0));
        bool legacy=Installed139();
        bool resume=Directory.Exists(Pending);
        if (!legacy && !resume && Complete()) return;
        // An unregistered app tree cannot be assumed to belong to this installation.
        Require(legacy || resume || !Directory.Exists(Root));
        PrivateDirectory(Pending);
        string done=Path.Combine(Pending,"installed");
        if (!File.Exists(done)) {
            Status("Protecting and verifying your files…");
            if (legacy || !Complete()) {
                if (legacy) Require(Directory.Exists(Root) || Directory.Exists(Path.Combine(Pending,"active")));
                if (!legacy && Directory.Exists(Root)) throw new InvalidDataException();
                if (Directory.Exists(backup)) {
                    // Never claim an unrelated sibling just because its name ends in -backup.
                    Plain(backup,true);
                    var launcher = Path.Combine(backup,"Shale.exe");
                    Plain(launcher,false);
                    Require((legacy || resume) && Known.Contains(Hash(launcher)+" Shale.exe"));
                }
                Stage(Root,"active");
                Stage(backup,"backup");
                Require(!Directory.Exists(Root) && Installed139()==legacy);
                Status("Installing Shale 1.1.140. Please wait…");
                var start=new ProcessStartInfo(Path.Combine(Environment.SystemDirectory,"msiexec.exe"),
                    "/i \"" + msi + "\" /qn /norestart") {UseShellExecute=false, WorkingDirectory=Environment.SystemDirectory};
                using (var p=Process.Start(start)) { p.WaitForExit(); Require(p.ExitCode==0); }
            }
            Require(!Installed139() && Complete());
            Save(done,Version);
        }
        Status("Verifying Shale and restoring your files…");
        Require(!Installed139() && Complete());
        int held=Restore("active",Root)+Restore("backup",backup);
        Directory.Move(Pending, Path.Combine(Vault,"completed-"+Guid.NewGuid().ToString("N")));
        heldForReview = held > 0;
    }
    static void Run() {
        Status("Checking the installer and Windows account…");
        Require(SetDefaultDllDirectories(0x800) && Environment.Is64BitProcess &&
                !new WindowsPrincipal(WindowsIdentity.GetCurrent()).IsInRole(WindowsBuiltInRole.Administrator));
        Trusted(Application.ExecutablePath);
        Plain(Local,true);
        PrivateDirectory(Vault);
        using (var held=File.Open(Path.Combine(Vault,"setup.lock"),FileMode.OpenOrCreate,FileAccess.ReadWrite,FileShare.None)) {
            Index("current",Current);
            Index("legacy",Known);
            Known.UnionWith(Current);
            string path=Path.Combine(Vault,"Shale-"+Payload.Hash+".msi");
            if (File.Exists(path)) {
                Plain(path,false);
                Require(Hash(path)==Payload.Hash);
                File.Delete(path);
            }
            try {
                string temp=Path.Combine(Vault,Guid.NewGuid().ToString("N")+".partial");
                using (var src=Resource("package"))
                using (var dst=File.Open(temp,FileMode.CreateNew,FileAccess.Write,FileShare.None)) {
                    src.CopyTo(dst); dst.Flush(true);
                }
                File.Move(temp,path);
                using (var check=File.OpenRead(path)) {
                    Require(Digest(check)==Payload.Hash);
                    Trusted(path);
                    Install(path);
                }
            } finally { if(File.Exists(path)) File.Delete(path); }
        }
    }
    [STAThread]
    static int Main() {
        Application.EnableVisualStyles();
        using (var window=new Form {Text="Shale Setup", Width=490, Height=125, ControlBox=false,
                    FormBorderStyle=FormBorderStyle.FixedDialog,StartPosition=FormStartPosition.CenterScreen}) {
            label=new Label {Dock=DockStyle.Fill,TextAlign=System.Drawing.ContentAlignment.MiddleCenter};
            window.Controls.Add(label);
            int exit=1;
            window.Shown += async delegate {
            try {
                await System.Threading.Tasks.Task.Run((Action)Run);
                string message = "Shale 1.1.140 is ready. Open Shale from the Start menu.";
                if (heldForReview) message += "\n\nAdditional files were kept for review in " + Vault;
                MessageBox.Show(window,message,"Shale Setup");
                exit=0;
            } catch (Exception) {
                MessageBox.Show(window,"Setup stopped during this step:\n"+phase+
                    "\n\nClose Shale and retry this installer. Keep any files in "+Vault+
                    ". If setup stops again, contact support.","Shale Setup",MessageBoxButtons.OK,MessageBoxIcon.Warning);
            }
            window.Close();
            };
            Application.Run(window);
            return exit;
        }
    }
}
