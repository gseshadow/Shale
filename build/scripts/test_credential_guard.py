import io
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
import warnings
import zlib
import zipfile

if __package__:
    from . import credential_guard as gate
else:
    import credential_guard as gate

HERE = Path(__file__).resolve().parent
MARK = b"synthetic-marker-884"
ORIGIN = ("SHALE_PACKAGED_SERVER_API_BASE_URL=" + gate.ORIGIN).encode()


def archive(*entries):
    buf = io.BytesIO()
    with warnings.catch_warnings(), zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as z:
        warnings.simplefilter("ignore", UserWarning)
        for name, data in entries:
            z.writestr(name, data)
    return buf.getvalue()


def payload(*entries):
    return archive(("desktop-production.properties", ORIGIN), *entries)


class CredentialTest(unittest.TestCase):
    def setUp(self):
        d = tempfile.TemporaryDirectory()
        self.addCleanup(d.cleanup)
        self.root = Path(d.name)

    def run_guard(self, path, success=False, mode="scan"):
        result = subprocess.run([sys.executable, str(HERE/"credential_guard.py"), mode, str(path)],
                                capture_output=True, timeout=30)
        self.assertNotIn(MARK, result.stdout + result.stderr)
        self.assertNotIn(b"Traceback", result.stderr)
        self.assertEqual(result.returncode, 0 if success else 1)

    def test_sensitive_formats(self):
        for name, value in [
            ("app.properties", b"SHALE_RT_PASS="), ("a.env", b"DB_PASSWORD "),
            ("a.cfg", b"java-options=-Dclient.secret="),
            ("a.ini", b"jdbc:sqlserver://localhost;password="),
            ("a.txt", b"https://tester:"), ("a.txt", b"https://example.invalid/?sig="),
            ("a.ini", b"DefaultEndpointsProtocol=https;AccountKey="),
            ("x.txt", b"-----BEGIN PRIVATE KEY-----\n"),
            ("x.yml", b"refresh_token: "), ("x.properties", br"SHALE_APP_P\u0041SS="),
            ("x.properties", b"pass\\\r\n  word = "), ("x.properties", br"api\u002ekey\:"),
            ("x.cfg", b"https://example.invalid/?code%3D"),
            ("x.config", b'<add key="password" value="'),
        ]:
            with self.subTest(name=name, prefix=value):
                with self.assertRaises(gate.Block):
                    gate.Guard().content(name, value + MARK + b'@example.invalid"')
        with self.assertRaises(gate.Block):
            gate.Guard().content("a.json", b'{"client_secret":"' + MARK + b'"}')

    def test_recursive_and_redacted(self):
        file = self.root / (MARK.decode()+".zip")
        file.write_bytes(archive(("Shale.app/Contents/app/shale-desktop-1.jar",
                                  payload(("hidden", archive(("x.env", b"PWD="+MARK)))))))
        self.run_guard(file, mode="release")
        file.write_bytes(archive(("app/shale-desktop-1.jar", payload())))
        self.run_guard(file, True, "release")
        self.run_guard(self.root/"missing")

    def test_corrupt_crc_and_hidden_members(self):
        good = payload()
        corrupt = bytearray(good)
        corrupt[good.index(b"desktop-production.properties")+len("desktop-production.properties")] ^= 1
        for data in (bytes(corrupt), good + good, good + b"trailing"):
            with self.assertRaises((gate.Block, zipfile.BadZipFile, zlib.error)):
                gate.Guard().content("sample.zip", data)

    def test_exposure_summary(self):
        tool = HERE.parents[1]/"tools/credential-review/exposure.py"
        header = b"kind,label,identity,public,downloads,history_start,first_release\n"
        desktop = b"desktop,D1,I1,,,,\n"
        service = b"server,S1,I2,,,,\n"
        item = b"artifact,A1,,no,1,2025-01-01,2025-01-03\n"
        for data, code in [(desktop+service+item, 0), (desktop+service.replace(b"I2", b"I1")+item, 2),
                           (desktop+service+item.replace(b"no", b"?"), 2), (MARK, 1)]:
            result = subprocess.run([sys.executable, str(tool)], input=header+data, capture_output=True)
            self.assertNotIn(MARK, result.stdout+result.stderr)
            self.assertEqual(result.returncode, code)

    def test_signing_profile_and_unapproved_bindings(self):
        data = (HERE/"shale-signing.json").read_bytes()
        gate.Guard().content("shale-signing.json", data)
        with self.assertRaises(gate.Block):
            gate.Guard().content("shale-signing.json", data.replace(b"ShaleProduction", MARK))
        for value in (b"SHALE_APP_USER=", b"NEGOTIATE_ENDPOINT_URL=", b"jdbc:sqlserver://test;uid="):
            with self.assertRaises(gate.Block):
                gate.Guard().content("custom.properties", value+MARK)

    def test_configuration(self):
        gate.Guard().content("example.properties", b"password=\nchannel=PRODUCTION\n")
        gate.Guard().content("manifest.json", b'{"version":"1.2.3","sha256":"abc"}')
        for name, data in [("application.properties", b""), ("desktop-production.properties", ORIGIN+b"/bad"),
                           ("desktop-production.properties", ORIGIN+b"\n"+ORIGIN),
                           ("x.properties", br"x=\u000z"), ("x.json", b'{"a":1,"a":2}')]:
            with self.assertRaises((ValueError, gate.Block)):
                gate.Guard().content(name, data)

    def test_invalid_inputs(self):
        nested = payload()
        for _ in range(8):
            nested = archive(("next.jar", nested))
        for data in [nested, b"not a zip", payload()[:-3], archive(("../test", b"x")),
                     archive(("A", b"x"), ("a", b"y")), archive(("x", b""), ("x", b"")),
                     archive(("x.jar", b"bad")), archive(("x", b"a"*2000000))]:
            with self.assertRaises((gate.Block, zipfile.BadZipFile)):
                gate.Guard().content("x.zip", data)
        guard = gate.Guard()
        guard.left = 3
        with self.assertRaises(gate.Block):
            guard.content("x.zip", payload())

    def test_publication_and_platform_order(self):
        def order(file, *markers):
            text = (HERE/file).read_text()
            indexes = [text.index(m) for m in markers]
            self.assertEqual(indexes, sorted(indexes))
        order("build-shale-release.bat", "credential_guard.py", "call mvn", "credential_guard.py\" release \"%DIST_APP%", "sign-windows-artifact", "Compress-Archive")
        order("build-shale-windows-msi.bat", 'release "%PRELIMINARY_MSI%"', " sign-source ",
              'release "%FINAL_MSI%"', "sign-windows-artifact")
        order("verify-shale-release.ps1", "if ($ForPublication)", "python $guard release", "python $guard scan", "ConvertFrom-Json")
        order("publish-update.bat", "-ForPublication || exit /b 1", "az storage blob upload")
        for file in ["build-shale-mac-release.sh", "prepare-shale-mac-release.sh"]:
            order(file, "ditto -c", 'release "$MAC_ZIP_PATH"', 'scan "$META_PATH"')

    @unittest.skipUnless(sys.platform == "win32" and shutil.which("candle") and shutil.which("light"),
                         "Windows and WiX 3 required")
    def test_native_msi(self):
        source = self.root/"app.wxs"
        source.write_text("""<Wix xmlns="http://schemas.microsoft.com/wix/2006/wi">
<Product Id="*" Name="GuardFixture" Language="1033" Version="1.0.0" Manufacturer="Synthetic"
 UpgradeCode="83A53C30-FB9E-4D91-B367-F1F275339885">
<Package InstallerVersion="500" Compressed="yes"/><MediaTemplate EmbedCab="yes"/>
<Directory Id="TARGETDIR" Name="SourceDir"><Directory Id="LocalAppDataFolder">
<Directory Id="APP" Name="GuardFixture"><Component Id="Test" Guid="74C35EFF-D843-4424-BB3A-629A110A22EB">
<File Id="Second" Source="other.bin"/>
<File Id="TestJar" Source="shale-desktop-1.jar" KeyPath="yes"/>
</Component></Directory></Directory></Directory>
<Feature Id="All" Level="1"><ComponentRef Id="Test"/></Feature></Product></Wix>""")
        (self.root/"other.bin").write_bytes(bytes(range(256))*400)
        for dirty in (False, True):
            (self.root/"shale-desktop-1.jar").write_bytes(
                payload(("sample.properties", b"password="+MARK if dirty else b"enabled=true")))
            for command in [["candle","-nologo","app.wxs"], ["light","-nologo","-sval","app.wixobj"]]:
                subprocess.run(command, cwd=self.root, check=True, capture_output=True)
            self.run_guard(self.root/"app.msi", not dirty, "release")


if __name__ == "__main__":
    unittest.main()
