"""Protect production signing gates and generated launcher byte integrity."""
import json
from pathlib import Path
import shutil
import struct
import subprocess
import tempfile
import unittest

HERE = Path(__file__).parent


class SigningTests(unittest.TestCase):
    def test_cli_only_production_metadata(self):
        data = json.loads((HERE / "shale-signing.json").read_text())
        self.assertEqual(data["Endpoint"], "https://wus2.codesigning.azure.net")
        self.assertEqual(data["CodeSigningAccountName"], "shalesigning")
        self.assertEqual(data["CertificateProfileName"], "ShaleProduction")
        self.assertNotIn("AzureCliCredential", data["ExcludeCredentials"])
        self.assertIn("EnvironmentCredential", data["ExcludeCredentials"])

    def test_no_handoff_still_builds_windows_manifest_without_stale_mac(self):
        release = (HERE / "release.bat").read_text()
        stage = release.split("Step 4:", 1)[1].split("Step 5:", 1)[0]
        self.assertIn("if defined MAC_ZIP_NAME (", stage)
        self.assertIn("if not defined MAC_SHA256 goto :fail", stage)
        self.assertIn('update-manifest.bat" --mandatory=', stage.split(") else (", 1)[1])
        update = (HERE / "update-manifest.bat").read_text()
        self.assertNotIn("$existing.macZipUrl", update)
        self.assertNotIn("$existing.macSha256", update)

    def test_publication_checks_packages_before_upload(self):
        script = (HERE / "publish-update.bat").read_text()
        self.assertLess(script.index("-ForPublication || exit /b 1"), script.index("az storage blob upload"))

    @unittest.skipUnless(shutil.which("pwsh"), "PowerShell 7 required")
    def test_resource_overlap_only_and_no_truncation(self):
        image = bytearray(1024)
        struct.pack_into("<H", image, 0, 0x5A4D)
        struct.pack_into("<I", image, 60, 128)
        struct.pack_into("<IHH", image, 128, 0x4550, 0x8664, 1)
        struct.pack_into("<HxxH", image, 148, 240, 0x20B)
        struct.pack_into("<I", image, 260, 16)
        struct.pack_into("<8s8xII", image, 392, b".rsrc", 512, 512)
        with tempfile.TemporaryDirectory() as folder:
            target = Path(folder) / "Shale.exe"
            for offset, success in [(900, True), (1024, False), (300, False)]:
                with self.subTest(offset=offset):
                    before = image.copy()
                    struct.pack_into("<II", before, 296, offset, 400)
                    target.write_bytes(before)
                    result = subprocess.run(["pwsh", "-NoProfile", "-Command",
                        ". ./repair-shale-launcher.ps1; Repair-ShaleLauncher $args[0]".replace(
                            "$args[0]", "'" + str(target).replace("'", "''") + "'")],
                        cwd=HERE, capture_output=True)
                    self.assertEqual(result.returncode == 0, success)
                    self.assertEqual(target.read_bytes(), image if success else before)
