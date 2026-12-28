"""Derive the two SSMS reference values offline from pinned, reviewed source."""
import hashlib
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
REVISION = "278d06c41cf67e837ca8821cc4c0a5d4c471adb3"
MODULES = "docs/sql/2026-10-14_pretenant_authentication_modules.sql"
NAMES = ("LookupAuthenticationCredentialV1", "ResolveDesktopRememberCredentialV2")


def source_hashes():
    def read(revision):
        raw = subprocess.check_output(["git", "show", revision + ":" + MODULES], cwd=ROOT)
        return raw.decode("utf-8-sig").replace("\r\n", "\n")

    source = read(REVISION)
    if source != read("HEAD"):
        raise ValueError("Review source drift before approving new module digests")
    batches = re.split(r"(?im)^GO[ \t]*\n", source)
    result = []
    for name in NAMES:
        matches = [b for b in batches if b.startswith("CREATE PROCEDURE dbo." + name + "\n")]
        if len(matches) != 1 or not matches[0].endswith("END;\n"):
            raise ValueError("Unexpected procedure batch boundaries")
        # Exact deployment representation, including one final CRLF before GO.
        definition = matches[0].replace("\n", "\r\n").encode("utf-16le")
        result.append("0x" + hashlib.sha256(definition).hexdigest().upper())
    return result


if __name__ == "__main__":
    lookup, remember = source_hashes()
    print(f"DECLARE @lookup varchar(66)='{lookup}', @remember varchar(66)='{remember}';")
