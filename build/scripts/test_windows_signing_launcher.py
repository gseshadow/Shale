import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

SCRIPTS = Path(__file__).resolve().parent

class SigningLaunchContractTest(unittest.TestCase):
    def test_every_signing_call_uses_call_and_no_policy_override(self):
        for name, count in (("build-updater.bat", 1), ("build-shale-release.bat", 3), ("build-shale-windows-msi.bat", 1)):
            text = (SCRIPTS / name).read_text(encoding="utf-8")
            self.assertEqual(text.count('call "%ROOT%\\build\\scripts\\sign-windows-artifact.bat"'), count, name)
            self.assertNotIn('powershell -NoProfile -File "%ROOT%\\build\\scripts\\sign-windows-artifact.ps1"', text)
        wrapper = (SCRIPTS / "sign-windows-artifact.bat").read_text(encoding="utf-8")
        self.assertNotIn("ExecutionPolicy", wrapper)
        self.assertNotIn("Set-ExecutionPolicy", wrapper)
        self.assertIn('-NoProfile -File "%~dp0sign-windows-artifact.ps1" -Path "%~1"', wrapper)

@unittest.skipUnless(os.name == "nt", "Windows batch execution")
class SigningLaunchRuntimeTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="shale signer tests ")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        shutil.copyfile(SCRIPTS / "sign-windows-artifact.bat", self.root / "sign.bat")
        self.env = dict(os.environ)
        self.env.pop("SHALE_SIGN_PROVIDER", None)
        self.env["SHALE_WINDOWS_SIGNING_REQUIRED"] = "false"
        (self.root / "sign-windows-artifact.ps1").write_text('throw "MUST_NOT_EXECUTE"', encoding="utf-8")

    def run_batch(self, mode):
        self.env["SHALE_WINDOWS_SIGNING_REQUIRED"] = mode
        (self.root / "caller.cmd").write_text('@echo off\ncall "%~dp0sign.bat" "artifact with spaces (and apostrophe\'s).exe"\nset "RESULT=%ERRORLEVEL%"\necho CALLER_CONTINUED:%RESULT%\nexit /b %RESULT%\n', encoding="utf-8")
        return subprocess.run([os.environ.get("ComSpec", "cmd.exe"), "/d", "/c", str(self.root / "caller.cmd")], cwd=self.root, env=self.env, capture_output=True, text=True)

    def test_unsigned_mode_needs_no_powershell_and_returns_to_caller(self):
        self.env["PATH"] = ""
        result = self.run_batch("false")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("Signing disabled", result.stdout)
        self.assertIn("CALLER_CONTINUED:0", result.stdout)
        self.assertNotIn("MUST_NOT_EXECUTE", result.stdout + result.stderr)

    def test_production_profile_cannot_be_disabled(self):
        self.env["SHALE_SIGN_PROVIDER"] = "ShaleProduction"
        result = self.run_batch("false")
        self.assertEqual(result.returncode, 4)
        self.assertNotIn("Signing disabled", result.stdout)

    def test_required_mode_without_host_fails_closed(self):
        self.env["PATH"] = ""
        result = self.run_batch("true")
        self.assertEqual(result.returncode, 3, result.stdout + result.stderr)
        self.assertIn("CALLER_CONTINUED:3", result.stdout)
        self.assertNotIn("Signing disabled", result.stdout)

    @unittest.skipUnless(shutil.which("pwsh.exe"), "PowerShell 7 is required for this host integration check")
    def test_required_mode_preserves_path_and_exit_code(self):
        host = Path(shutil.which("pwsh.exe"))
        self.env["PATH"] = str(host.parent) + os.pathsep + os.environ.get("PATH", "")
        (self.root / "sign-windows-artifact.ps1").write_text('param([string]$Path)\nWrite-Output ("PATH_SEEN="+$Path)\nexit 19\n', encoding="utf-8")
        result = self.run_batch("TRUE")
        self.assertEqual(result.returncode, 19, result.stdout + result.stderr)
        self.assertIn("PATH_SEEN=artifact with spaces (and apostrophe's).exe", result.stdout)
        self.assertIn("CALLER_CONTINUED:19", result.stdout)
        self.assertNotIn("Signing disabled", result.stdout)

if __name__ == "__main__":
    unittest.main()
