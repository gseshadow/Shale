"""Create a path and digest inventory. No extraction of legacy file contents."""
import hashlib
import sys
import tempfile
import subprocess
import zipfile
from pathlib import Path
import xml.etree.ElementTree as ET
from collections import defaultdict

from credential_msi import inspect_msi

OLD_MSI = "91f05c15387fbe74c3635d8643f2185255065153543e3cd7d54aad6228795a87"
OLD_ZIP = "7059bc1dd76350bc115453a8bd909343b562ff19f369db56af20bc0c10aeed3a"


def need(ok, *args):
    if not ok:
        raise ValueError("invalid setup input")


def digest(data):
    return hashlib.sha256(data).hexdigest()


class Index:
    def __init__(self):
        self.names = defaultdict(set)

    def reserve(self, size):
        need(0 <= size <= 256 * 1024 * 1024)

    def content(self, name, data):
        self.names[name].add(digest(data))


def files(msi):
    index = Index()
    inspect_msi(msi, index, need, lambda _: None)
    with tempfile.TemporaryDirectory() as temp:
        xml = Path(temp) / "source.wxs"
        subprocess.run(["dark.exe", "-nologo", "-o", xml, msi.resolve()], check=True,
                       stdout=subprocess.DEVNULL)
        root = ET.parse(xml).getroot()
    directory, = root.findall(".//{*}Directory[@Id='INSTALLDIR']")
    need(len(directory.findall(".//{*}File")) == len(root.findall(".//{*}File")) > 0)

    def walk(node, prefix):
        for item in node.findall("./{*}Component/{*}File"):
            name = item.attrib["Name"]
            need(index.names[name])
            for sha in sorted(index.names[name]):
                yield sha + " " + prefix + name
        for child in node.findall("./{*}Directory"):
            yield from walk(child, prefix + child.attrib["Name"] + "\\")
    yield from walk(directory, "")


def main(msi, update, out, legacy=False):
    if legacy:
        need(digest(msi.read_bytes()) == OLD_MSI and digest(update.read_bytes()) == OLD_ZIP)
    rows = set(files(msi))
    with zipfile.ZipFile(update) as z:
        for item in z.infolist():
            if not item.is_dir():
                rows.add(digest(z.read(item)) + " " + item.filename.replace("/", "\\"))
    out.write_text("\n".join(sorted(rows)) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main(*map(Path, sys.argv[1:4]), legacy=sys.argv[4:] == ["legacy"])

