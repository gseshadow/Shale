"""Exercise the installer logic on macOS without root or system-volume writes."""
from pathlib import Path
import os
import subprocess
import sys
import tempfile
import unittest
import uuid


@unittest.skipUnless(sys.platform == "darwin", "BSD stat and uuidgen")
class MacIdentityPackage(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.base = Path(temp.name).resolve()
        self.folder = self.base / "Shale"
        self.file = self.folder / "machine-id"
        source = Path(__file__).with_name("mac-identity") / "postinstall"
        text = source.read_text()
        self.assertEqual(text.count("/Library/Application Support"), 3)
        self.script = text.replace("/Library/Application Support", str(self.base))
        self.script = self.script.replace('$(id -u)" = 0', '$(id -u)" = %d' % os.getuid())
        self.script = self.script.replace("= 0:755", "= %d:755" % os.getuid())

    def install(self, ok=True, volume="/"):
        result = subprocess.run(["/bin/sh", "-c", self.script, "test", "", "", volume])
        self.assertEqual(result.returncode == 0, ok)

    def test_provision_and_repeat(self):
        self.install(False, "/Volumes/Other")
        self.assertFalse(self.folder.exists())
        self.install()
        saved = self.file.read_bytes()
        self.assertEqual(uuid.UUID(saved.decode().strip()).version, 4)
        self.assertEqual(self.file.stat().st_mode & 0o777, 0o644)
        self.install()
        self.assertEqual(saved, self.file.read_bytes())

    def test_existing(self):
        self.folder.mkdir()
        for suffix in ("", "\n", "\r\n"):
            legacy = (str(uuid.uuid4()) + suffix).encode()
            self.file.write_bytes(legacy)
            self.install()
            self.assertEqual(legacy, self.file.read_bytes())
        self.file.write_bytes(b"broken")
        self.install(False)
        self.assertEqual(b"broken", self.file.read_bytes())

    def test_links(self):
        other = self.base / "other"
        other.mkdir()
        self.folder.symlink_to(other)
        self.install(False)
        self.folder.unlink()
        self.folder.mkdir()
        self.file.symlink_to(other / "id")
        self.install(False)
        self.assertFalse((other / "id").exists())
