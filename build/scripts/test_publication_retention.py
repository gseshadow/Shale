"""Exercise the shipped retention block with an offline Azure-shaped inventory."""
import json
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]

class PublicationRetentionTest(unittest.TestCase):
    def run_retention(self, current_old=False, failure=""):
        source = (ROOT / "build/scripts/publish-update.bat").read_text()
        block = source.split("echo Pruning old installers", 1)[1].split("echo Prune complete.", 1)[0]
        command = "".join(re.findall(r'^\s*"(.*)"(?: \^| \|\| exit /b 1)?$', block, re.M))
        self.assertIn("$blobs", command, "The test must execute the real batch retention command")
        command = command.replace("%STORAGE_ACCOUNT%", "offline").replace("%CONTAINER%", "$web").replace("%VERSION%", "1.1.139")
        blobs = []
        for pattern in ("Shale-{}.msi", "ShaleApp-{}.zip", "ShaleApp-{}-mac.zip"):
            for version, day in (("1.0.137", 2), ("1.0.138", 3), ("1.1.139", 1 if current_old else 4), ("1.0.136", 1)):
                blobs.append({"name": pattern.format(version), "properties": {"lastModified": f"2026-11-{day:02}T00:00:00Z"}})
        with tempfile.TemporaryDirectory() as temp:
            fixture = Path(temp) / "blobs.json"
            fixture.write_text(json.dumps(blobs))
            script = Path(temp) / "retention.ps1"
            prelude = """$script:deleted=@(); $script:failure='FAILURE'
function az {
 if ($args[2] -eq 'list') {
  if ($script:failure -eq 'list') {$global:LASTEXITCODE=1; return}
  $global:LASTEXITCODE=0; Get-Content -LiteralPath 'FIXTURE' -Raw; return
 }
 if ($args[2] -ne 'delete') {throw 'Unexpected Azure action'}
 if ($script:failure -eq 'delete') {$global:LASTEXITCODE=1; return}
 $script:deleted += $args[[Array]::IndexOf($args,'--name')+1]
 $global:LASTEXITCODE=0
}
""".replace("FAILURE", failure).replace("FIXTURE", str(fixture).replace("'", "''"))
            script.write_text(prelude + command + '\nWrite-Output ("DELETED=" + (ConvertTo-Json -Compress -InputObject @($script:deleted)))')
            result = subprocess.run([shutil.which("pwsh") or "powershell", "-NoProfile", "-File", str(script)], capture_output=True, text=True)
        return result

    def test_newest_two_survive_real_azure_nested_dates(self):
        result = self.run_retention()
        self.assertEqual(0, result.returncode, result.stderr)
        deleted = json.loads(result.stdout.split("DELETED=", 1)[1])
        self.assertEqual(6, len(deleted), result.stdout)
        self.assertTrue(all("1.0.136" in name or "1.0.137" in name for name in deleted), deleted)

    def test_current_release_is_protected_even_when_its_timestamp_is_old(self):
        result = self.run_retention(current_old=True)
        self.assertEqual(0, result.returncode, result.stderr)
        deleted = json.loads(result.stdout.split("DELETED=", 1)[1])
        self.assertFalse(any("1.1.139" in name for name in deleted), deleted)

    def test_inventory_failure_stops_without_delete(self):
        result = self.run_retention(failure="list")
        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertIn("Release inventory failed", result.stderr)

    def test_delete_failure_is_not_reported_as_success(self):
        result = self.run_retention(failure="delete")
        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertIn("Release artifact deletion failed", result.stderr)

if __name__ == "__main__":
    unittest.main()
