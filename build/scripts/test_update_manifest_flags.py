import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

SOURCE = Path(__file__).with_name("update-manifest.bat")

@unittest.skipUnless(os.name == "nt" and shutil.which("pwsh.exe"), "Windows and PowerShell 7 required")
class ManifestFlagTest(unittest.TestCase):
    def run_case(self, args, expected):
        with tempfile.TemporaryDirectory(prefix="shale manifest tests ") as temp:
            root = Path(temp)
            scripts = root / "build/scripts"
            scripts.mkdir(parents=True)
            (root / "build/assets").mkdir()
            (root / "dist").mkdir()
            shutil.copyfile(SOURCE, scripts / SOURCE.name)
            (root / "pom.xml").write_text('<project><version>1.2.3</version></project>', encoding="utf-8")
            payload = b"synthetic update payload"
            (root / "dist/ShaleApp-1.2.3.zip").write_bytes(payload)
            env = dict(os.environ)
            env["PATH"] = str(Path(shutil.which("pwsh.exe")).parent) + os.pathsep + env.get("PATH", "")
            runner = root / "run.cmd"
            runner.write_text('@echo off\ncall "%~dp0build\\scripts\\update-manifest.bat" ' + args + '\nexit /b %ERRORLEVEL%\n', encoding="utf-8")
            result = subprocess.run([os.environ.get("ComSpec", "cmd.exe"), "/d", "/c", str(runner)], cwd=root, env=env, capture_output=True, text=True)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            manifest = json.loads((root / "build/assets/shale-stable.json").read_text(encoding="utf-8-sig"))
            self.assertIs(manifest["mandatory"], expected)
            self.assertEqual(manifest["version"], "1.2.3")
            self.assertEqual(manifest["sha256"], hashlib.sha256(payload).hexdigest())

    def test_false_equals(self): self.run_case("--mandatory=false", False)
    def test_false_separate(self): self.run_case("--mandatory false", False)
    def test_true_equals(self): self.run_case("--mandatory=true", True)
    def test_true_separate(self): self.run_case("--mandatory true", True)
    def test_bare_mandatory(self): self.run_case("--mandatory", True)
    def test_legacy_mandatory(self): self.run_case("mandatory", True)
