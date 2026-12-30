import io
import os
import hashlib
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
    def test_signed_mac_launcher_requires_exact_path_size_and_digest(self):
        from unittest.mock import patch
        for folder, size, digest in (
            ("Home/lib", 97280, "b626e6a1eccc64591741574585d6b66f6815dd96e33279dfe73feaa285cecfd8"),
            ("MacOS", 97376, "443ac4b59bb9dc6f91a44ae93fd8841b8e59c848b60eccc1cc0412bc44ea4019"),
        ):
            path = "Shale.app/Contents/runtime/Contents/" + folder + "/libjli.dylib"
            data = b"X" * (size - 22) + b"PK\x05\x06" + bytes(18)
            with self.assertRaises(gate.Block):
                gate.Guard().content(path, data)
            # Stand in for these specific Apple timestamped files without shipping binaries.
            with patch.object(gate.hashlib, "sha256") as sha:
                sha.return_value.hexdigest.return_value = digest
                gate.Guard().content(path, data)
                sha.assert_called_once_with(data)
                gate.Guard().content("/tmp/" + path, data)
                for wrong in ("Not" + path, "libjli.dylib", path.replace(folder, "other")):
                    with self.assertRaises(gate.Block):
                        gate.Guard().content(wrong, data)
                with self.assertRaises(gate.Block):
                    gate.Guard().content(path, b"X" + data)
                marker = b"\0password=synthetic-test-only\n"
                with self.assertRaises(gate.Block):
                    gate.Guard().content(path, marker + data[len(marker):])
                with self.assertRaises(gate.Block):
                    gate.Guard().content(path, b"PK\x03\x04" + data[4:])

    def test_mac_launcher_false_zip_is_not_a_filename_exemption(self):
        for folder, size in (("Home/lib", 97152), ("MacOS", 97184)):
            path = "Shale.app/Contents/runtime/Contents/" + folder + "/libjli.dylib"
            for prefix in (b"", b"password=synthetic-test-only\n"):
                data = prefix.ljust(size - 22, b"X") + b"PK\x05\x06" + bytes(18)
                self.assertTrue(zipfile.is_zipfile(io.BytesIO(data)))
                with self.assertRaises(gate.Block):
                    gate.Guard().content(path, data)

    def test_jpackage_https_plist(self):
        import plistlib
        clean = plistlib.dumps({"theme": "dark"}).replace(b"http:", b"https:")
        gate.inspect_config("info.plist", clean)
        for bad in (clean.replace(b"theme", b"password"),
                    clean.replace(b"www.apple.com", b"invalid.test"),
                    clean.replace(b'.dtd">', b'.dtd" [<!ENTITY x "test">]>')):
            with self.assertRaises(gate.Block):
                gate.inspect_config("info.plist", bad)

    def test_database_dependencies(self):
        for entry, body in (
            ("lib/shale-data-1.jar", archive(("x", b""))),
            ("lib/HikariCP.jar", archive(("x", b""))),
            ("lib/mssql-jdbc.jar", archive(("x", b""))),
            ("META-INF/services/java.sql.Driver", b"x"),
            ("com/shale/data/X.class", b"x"),
            ("com/zaxxer/hikari/X.class", b"x"),
            ("com/microsoft/sqlserver/X.class", b"x"),
            ("com/shale/ui/X.class", b"java/sql/Connection"),
            ("com/shale/contracts/X.class", b"javax/sql/DataSource"),
            ("config/application.properties.example", b""),
        ):
            with self.subTest(entry=entry), self.assertRaises(gate.Block):
                gate.Guard().content("release.zip", archive(("inner.jar", archive((entry, body)))))
        gate.Guard().content("shale-desktop-test.jar", archive(("desktop-production.properties", ORIGIN)))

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

    def test_confirmed_config_gaps(self):
        cases = [
            ("reverse.config", b'<add value="'+MARK+b'" key="password"/>'),
            ("plain.yaml", b"db:\n  password:\n    "+MARK+b"\n"),
            ("element.xml", b"<password>\n  "+MARK+b"\n</password>"),
        ]
        for name, data in cases:
            with self.subTest(name=name):
                with self.assertRaises(gate.Block):
                    gate.inspect_config(name, data)

    def test_xml_structure_and_encodings(self):
        cases = [
            '<setting VALUE = "fixture" other="on"\n NAME = "db.pass&#119;ord"/>',
            '<x xmlns:s="urn:settings"><s:password>\n<![CDATA[fixture]]></s:password></x>',
            '<x xmlns:s="urn:settings" s:key="password" s:value="fixture"/>',
            '<option><value><data>fixture</data></value><key>pass<!--split-->word</key></option>',
            '<entry key="pass word"><value>\nfixture\n</value></entry>',
            '<node><apiKey><nested value="fixture"/></apiKey></node>',
            '<section><field name="clientSecret">fi&#120;ture</field></section>',
            '<Property Id="DB_PASSWORD" Value="fixture"/>',
            '<node password="&#x0a;fixture"/>',
        ]
        for index, xml in enumerate(cases):
            for encoding in ("utf-8-sig", "utf-16", "utf-32"):
                with self.subTest(index=index, encoding=encoding), self.assertRaises(gate.Block):
                    gate.inspect_config("settings.xml", xml.encode(encoding))
        for ext in ("config", "xml", "wxs", "wxf"):
            gate.inspect_config("clean."+ext, b'<settings><add value="dark" key="theme"/>'
                                b'<password/><add key="password" value="" type="string"/></settings>')

    def test_yaml_structure(self):
        cases = [
            'config:\n  - password:\n      fixture',
            'data: {password: ["fixture"]}',
            'password: |\n  fixture',
            'password: >-\n  first\n  second',
            '"pass\\u0077ord":\n  fixture',
            '---\nmode: safe\n---\npassword:\n  fixture',
            'key: password\nvalue:\n  nested: fixture',
            'items:\n  - value: false\n    name: auth_token',
            'secret:\n  - nested: 0',
        ]
        for index, yaml in enumerate(cases):
            with self.subTest(index=index), self.assertRaises(gate.Block):
                gate.inspect_config("settings.yml", yaml.encode("utf-16"))
        gate.inspect_config("clean.yaml", b'ui:\n  theme: dark\n  labels: [one, two]\n'
                            b'  description: |\n    first\n    second\npassword: ""\n')

    def test_structured_bindings_and_empty_settings(self):
        import plistlib
        for name, data in [
            ("a.json", br'{"pass\u0077ord":false}'),
            ("a.json", b'{"outer":[{"value":0,"name":"password"}]}'),
            ("a.json", b'{"api_key":{"nested":"fixture"}}'),
            ("a.toml", b'[auth]\n"pass\\u0077ord" = """\nfixture"""'),
            ("a.ini", b'[record]\nvalue = fixture\nkey = password'),
            ("a.ini", b'[auth]\npassword =\n   fixture'),
            ("a.cfg", b'password =\n   fixture'),
            ("a.env", b'export password="\nfixture"'),
            ("a.conf", b'password:\n  fixture'),
            ("a.properties", br'pass\u0077ord=\u000afixture'),
        ]:
            with self.subTest(name=name), self.assertRaises(gate.Block):
                gate.inspect_config(name, data)
        for fmt in (plistlib.FMT_BINARY, plistlib.FMT_XML):
            with self.assertRaises(gate.Block):
                gate.inspect_config("a.plist", plistlib.dumps({"password": 0}, fmt=fmt))
            gate.inspect_config("clean.plist", plistlib.dumps({"theme": "dark"}, fmt=fmt))
        gate.inspect_config("clean.toml", b'[ui]\ntheme = "dark"\n')
        gate.inspect_config("clean.json", b'{"password":"","enabled":false,"items":[0]}')
        gate.inspect_config("clean.ini", b'[ui]\npassword=\ntheme=dark\n')

    def test_reject_unsafe_or_ambiguous_input(self):
        for name, data in [
            ("a.xml", b'<!DOCTYPE x [<!ENTITY x "fixture">]><x>&x;</x>'),
            ("a.xml", b'<a>'*65 + b'</a>'*65),
            ("a.xml", b'<x value="fixture">'),
            ("a.yaml", b'x: &a [one]\ny: *a'),
            ("a.yaml", b'option: !!python/object:invalid {}'),
            ("a.yaml", b'a: one\na: two'),
            ("a.yaml", b'['*65 + b']'*65),
            ("a.json", b'{"config":'),
            ("a.toml", b'broken = ['),
        ]:
            with self.subTest(name=name), self.assertRaises(gate.Block):
                gate.inspect_config(name, data)

    def test_parser_failure_and_nested_redaction(self):
        outside = self.root/"payload.jar"
        for name, data in [("a.yml", b"password:\n  "+MARK),
                           ("a.xml", b'<entry value="'+MARK+b'" key="password"/>'),
                           ("a.yaml", b"config: ["+MARK),
                           ("a.xml", b"<broken>"+MARK)]:
            outside.write_bytes(archive(("nested.jar", archive((name, data)))))
            self.run_guard(outside)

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
    def test_jaas_binary_is_content_bound(self):
        fake = bytearray(28328)
        fake[:2] = b"MZ"
        fake[10626:10636] = b"token = %s"
        for data in (bytes(fake), bytes(fake) + b"password=" + MARK):
            with self.assertRaises(gate.Block):
                gate.Guard().content("jaas.dll", data)

    def test_reviewed_temurin_binary_when_installed(self):
        path = Path(os.environ.get("JAVA_HOME", "")) / "bin" / "jaas.dll"
        if not path.is_file():
            self.skipTest("Temurin Windows fixture unavailable")
        original = path.read_bytes()
        if hashlib.sha256(original).hexdigest() != "0d1b1c3accc44a37aed23c2e7cab4fdf9a1b5c1d69cb04d08f2c3dc280521ac1":
            self.skipTest("Different JDK build")
        gate.Guard().content("jaas.dll", original)
        for name, data in (("renamed.dll", original), ("jaas.dll", original[:-1] + bytes([original[-1] ^ 1])),
                           ("jaas.dll", original + b"password=" + MARK)):
            with self.assertRaises(gate.Block):
                gate.Guard().content(name, data)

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
