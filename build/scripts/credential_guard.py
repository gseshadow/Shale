"""Local release gate. Never emit content, input names, exceptions or match context."""
import hashlib
import io
import json
import os
from pathlib import Path
import plistlib
import re
import stat
import struct
import subprocess
import sys
import tempfile
import unicodedata
from urllib.parse import unquote
import zipfile
import zlib

MIB = 1024 * 1024
FILE = 384 * MIB
TOTAL = 3 * 1024 * MIB
COUNT = 180000
ORIGIN = "https://shale-api-hsd6hrcya0g4amhv.southcentralus-01.azurewebsites.net"
ARCHIVES = (".jar", ".zip", ".war", ".ear", ".jmod", ".whl", ".apk")
UNSUPPORTED = (".tar", ".gz", ".tgz", ".xz", ".bz2", ".rar", ".7z", ".cab",
               ".msi", ".dmg", ".pfx", ".p12", ".jks", ".key", ".kdbx")
CONFIG = (".properties", ".cfg", ".ini", ".env", ".conf", ".xml", ".json",
          ".wxf", ".wxs", ".yaml", ".yml", ".config", ".plist", ".toml", ".txt", ".url")
SECRET = re.compile(
    r"""(?ix)(?:password|passwd|pwd|pass|passphrase|secret|token|api[-_.]?key|
    private[-_.]?key|access[-_.]?key(?:id)?|accountkey|sharedaccesskey|
    sharedaccesssignature|signaturekey|clientsecret|authorization|sas|sig|
    signing[-_.]?key|connectionstring|credentials|auth[-_.]?key|sas[-_.]?key|storage[-_.]?key|access[-_.]?id)
    ["']?[ \t]*(?:[:=]|>)[ \t]*["']?(?![\s"',;}\]<]|$)""")
INLINE = re.compile(
    r"""(?ix)-----BEGIN[ A-Z0-9-]*PRIVATE[ ]KEY-----|
    jdbc:[^\s]{1,512}[;?&](?:uid|user|username)=[^\s;&]+|
    [a-z][a-z0-9+.-]{1,24}://[^\s/?#]{1,256}@|
    [?\x26](?:code|sig|key|access_token|client_secret|x-amz-signature)=[^&\s]+|
    \bBearer[ \t]+[a-z0-9._~+/=-]{8,}|\bAKIA[A-Z0-9]{16}\b|
    \beyJ[\w-]{8,}\.[\w-]{8,}\.[\w-]{8,}|
    \b(?:gh[pousr]_|github_pat_|sk-live-)[\w-]{12,}""")
BINARY = re.compile(rb"(?i)-----BEGIN [A-Z0-9 ]{0,32}PRIVATE KEY-----|"
                    rb"(?:password|passwd|pwd|_pass|secret|token|accountkey|sharedaccesskey|api[_-]?key)"
                    rb"[\"']?[ \t]{0,12}[:=][ \t]{0,12}[\"']?[a-z0-9_./+%$!-]+|"
                    rb"(?:jdbc:|https?://)[!-~]{1,256}(?::[!-~]+@|[?&](?:sig|code)=)")
ESCAPE = re.compile(r"\\(?:u([0-9A-Fa-f]{4})|(.))", re.S)


# Exact upstream bytes only. Re-review on dependency updates. No local config exemptions.
REVIEWED = {
    "334b0e0a6e65b9c649c3fe96739663a4410e1a9176653802e595493b86182f2c",  # Hikari test POM
    "084a5674d77c1d14900b16da5fc8afee9765af2f00a638552a8c7aa18f44ae81",  # public suffix comments
    "a67c51b7e0674a462a14e61c0ec17373497dada46c6b9e584120df18e37f89ca",  # XMLBeans NMTOKEN
    "2f9168972c1ed3276dfbbd2e6c7f9f5f652a7a0152fb804123ce54aafa6d20bd",  # XMLBeans SCM template
    "8d9b67fb146adc8ae39416da4f9adc43819db0fb8aecd2a18569303c2bcbe9b5",  # JDBC PEM parser
}


class Block(Exception):
    pass


def require(ok, code="invalid"):
    if not ok:
        raise Block(code)


def inspect_text(value):
    for _ in range(3):
        require(not SECRET.search(value) and not INLINE.search(value), "credential")
        decoded = unquote(value) if "%" in value else value
        if "\\" in decoded:
            decoded = ESCAPE.sub(lambda m: chr(int(m[1], 16)) if m[1] else m[2], decoded)
        if decoded == value:
            return
        value = decoded
    require(not SECRET.search(value) and not INLINE.search(value), "credential")


def pairs(items):
    result = {}
    for key, value in items:
        require(key.casefold() not in result, "duplicate")
        result[key.casefold()] = value
    return result


def inspect_object(obj):
    if isinstance(obj, dict):
        for key, value in obj.items():
            if value:
                inspect_text(key + "=present")
            inspect_object(value)
    elif isinstance(obj, list):
        for value in obj:
            inspect_object(value)
    elif isinstance(obj, str):
        inspect_text(obj)
    elif isinstance(obj, bytes):
        require(not BINARY.search(obj), "credential")


def inspect_config(name, data):
    require(len(data) <= 16 * MIB, "budget")
    if name.endswith(".plist"):
        inspect_object(plistlib.loads(data))
        return
    if data.startswith((b"\xff\xfe", b"\xfe\xff")):
        text = data.decode("utf-16")
    else:
        try:
            text = data.decode("utf-8-sig")
        except UnicodeError:
            text = data.decode("latin1")
    require("\0" not in text)
    if name.endswith(".json"):
        obj = json.loads(text, object_pairs_hook=pairs)
        if name == "shale-signing.json":
            # ExcludeCredentials lists provider types. Only the reviewed CLI-only profile is valid.
            canonical = json.dumps(json.loads(text), sort_keys=True).encode()
            require(hashlib.sha256(canonical).hexdigest() ==
                    "2435806defd8785bb060c12e4bd3b872538cc988b6f605f9bd0791b9480385e9", "signing-profile")
            return
        if name in ("shale-stable.json", "shale-mac-release.json"):
            require(isinstance(obj, dict) and "version" in obj and obj["version"])
        inspect_object(obj)
    if name.endswith((".properties", ".properties.example", ".env")):
        # Java continuations remove leading whitespace on the following line.
        text = re.sub(r"\\(?:\r\n?|\n)[ \t\f]*", "", text)
        require(not re.search(r"\\u(?![0-9a-fA-F]{4})", text))
        text = ESCAPE.sub(lambda m: chr(int(m[1], 16)) if m[1] else m[2], text)
        lines = [line.strip() for line in text.splitlines()
                 if line.strip() and not line.lstrip().startswith(("#", "!"))]
        if name == "desktop-production.properties":
            require(lines == ["SHALE_PACKAGED_SERVER_API_BASE_URL=" + ORIGIN], "origin")
        for line in lines:
            require(not re.match(r"(?i)^(?:SHALE_(?:APP|RT|AI_DATA)_(?:DB_)?(?:PASS(?:WORD)?|USER(?:NAME)?|(?:JDBC_)?URL)|(?:LIVE_)?(?:NEGOTIATE|PUBLISH)_ENDPOINT_URL)\s*(?:[=:]|\s)\s*\S", line), "runtime-setting")
            inspect_text(re.sub(r"^([^\s=:]+)\s+(?![:=])", r"\1=", line))
    inspect_text(text)
    if name.endswith((".xml", ".config", ".wxf", ".wxs")):
        import html
        inspect_text(html.unescape(text))
        for key, val in re.findall(r"""(?i)(?:name|key)=["']([^"']+)["']\s+value=["']([^"']+)""", text):
            inspect_text(key + "=" + val)


class Guard:
    def __init__(self):
        self.left = TOTAL
        self.entries = COUNT
        self.files = 0
        self.desktop = 0

    def reserve(self, size):
        require(0 <= size <= min(self.left, FILE) and self.entries > 0, "budget")
        self.left -= size
        self.entries -= 1

    def content(self, name, data, depth=0):
        self.files += 1
        name = name.casefold()
        require(name != "application.properties", "desktop-resource")
        require(not name.endswith(UNSUPPORTED), "unsupported")
        require(data[257:262] != b"ustar", "unsupported")
        require(not data.startswith((b"MSCF", b"7z\xbc\xaf", b"Rar!", b"\x1f\x8b",
                                     b"\xd0\xcf\x11\xe0", b"\xfd7zXZ", b"BZh")), "unsupported")
        if name in ("pom.xml", "effective_tld_names.dat", "message.properties", "sqlservercertificateutils.class"):
            if hashlib.sha256(data).hexdigest() in REVIEWED:
                return
        if name.endswith(ARCHIVES) or data.startswith((b"PK\x03\x04", b"PK\x05\x06")) or zipfile.is_zipfile(io.BytesIO(data)):
            require(depth < 7, "depth")
            self.archive(data, depth + 1, name)
        elif name.endswith(CONFIG + (".properties.example",)):
            inspect_config(name, data)
        else:
            if data.startswith(b"MZ"):
                data = data.replace(b'publicKeyToken="', b'"')
            if name == "modules":
                for label in (b"InvalidElementSchemeToken =", b"InvalidXPointerToken ="):
                    data = data.replace(label, b"=")
            if name == "materialitemdao.class":
                data = data.replace(b"ReceiptToken=CONVERT(", b"(")
            require(not BINARY.search(data), "credential")
            if b"\x00" in data and len(data) <= 16*MIB and data[:2] in (b"\xff\xfe", b"\xfe\xff"):
                inspect_text(data.decode("utf-16", errors="replace"))
            if len(data) <= 2 * MIB and b"\0" not in data:
                inspect_text(data.decode("latin1"))

    def archive(self, data, depth, name):
        # Bound central directory allocation before ZipFile creates ZipInfo objects.
        pos = data.rfind(b"PK\x05\x06", max(0, len(data)-65557))
        require(0 <= pos <= len(data)-22 and data.startswith(b"PK\x03\x04"))
        disk, start, count, total, size, offset, comment = struct.unpack_from("<4H2IH", data, pos+4)
        require(not disk and not start and 0 < count == total < 65535 and
                count <= self.entries and size <= 32*MIB and offset+size == pos and
                pos+22+comment == len(data) and data.count(b"PK\x05\x06", pos) == 1)
        require(data.count(b"PK\x01\x02", offset, pos) == count)
        seen = set()
        end = 0
        with zipfile.ZipFile(io.BytesIO(data)) as z:
            require(len(z.infolist()) == count)
            inspect_text(z.comment.decode("latin1"))
            for item in sorted(z.infolist(), key=lambda entry: entry.header_offset):
                require(item.header_offset == end)
                flags, method = struct.unpack_from("<HH", data, end+6)
                crc, packed, plain, filename_len, extra_len = struct.unpack_from("<IIIHH", data, end+14)
                require(flags == item.flag_bits and method == item.compress_type)
                start_data = end+30+filename_len+extra_len
                end = start_data+item.compress_size
                require(end <= offset)
                if flags & 8:
                    if data.startswith(b"PK\x07\x08", end):
                        end += 4
                    crc, packed, plain = struct.unpack_from("<III", data, end)
                    end += 12
                require((crc, packed, plain) == (item.CRC, item.compress_size, item.file_size))
                path = item.orig_filename.replace("\\", "/").rstrip("/")
                key = unicodedata.normalize("NFC", path).casefold()
                require(key not in seen, "duplicate")
                seen.add(key)
                require(not item.flag_bits & 1 and "\0" not in path and ":" not in path and
                        all(p and p not in (".", "..") and not p.endswith((" ", "."))
                            for p in path.split("/")))
                require((name.endswith(".jar") and item.external_attr >> 16 == 65535) or
                        stat.S_IFMT(item.external_attr >> 16) in (0, stat.S_IFREG, stat.S_IFDIR))
                require(item.compress_type in (0, 8) and item.file_size <= max(MIB, 500*item.compress_size))
                self.reserve(item.file_size)
                inspect_text(path)
                inspect_text(item.comment.decode("latin1"))
                with z.open(item):  # validate local header, filename and overlap
                    compressed = memoryview(data)[start_data:start_data+packed]
                    if method == 8:
                        inflater = zlib.decompressobj(-15)
                        body = inflater.decompress(compressed, plain+1)
                        require(inflater.eof and not inflater.unused_data and not inflater.unconsumed_tail)
                    else:
                        body = bytes(compressed)
                    require(len(body) == plain and zlib.crc32(body) == crc)
                if item.is_dir():
                    require(not body)
                else:
                    self.content(key.split("/")[-1], body, depth)
        require(end == offset)
        if name.startswith("shale-desktop-") and name.endswith(".jar"):
            require("desktop-production.properties" in seen, "origin")
            self.desktop += 1

    def visit(self, path, level=0):
        require(level <= 64, "depth")
        info = path.lstat()
        require(not getattr(info, "st_file_attributes", 0) & stat.FILE_ATTRIBUTE_REPARSE_POINT)
        if stat.S_ISDIR(info.st_mode):
            self.reserve(0)
            with os.scandir(path) as entries:
                for entry in entries:
                    self.visit(Path(entry.path), level+1)
        else:
            require(stat.S_ISREG(info.st_mode))
            self.reserve(info.st_size)
            with path.open("rb") as stream:
                data = stream.read(info.st_size+1)
            require(len(data) == info.st_size)
            inspect_text(path.name)
            self.content(path.name, data)

    def dmg(self, path):
        require(sys.platform == "darwin" and path.is_file() and path.stat().st_size <= FILE)
        with tempfile.TemporaryDirectory() as tmp:
            mount = Path(tmp) / "image"
            def run(*args):
                subprocess.run(["/usr/bin/hdiutil", *args], check=True, timeout=90,
                               stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            run("attach", "-readonly", "-nobrowse", "-noautoopen", "-mountpoint", str(mount), str(path.absolute()))
            try:
                require((mount/"Shale.app").is_dir())
                for entry in mount.iterdir():
                    if entry.name == "Applications" and entry.is_symlink() and os.readlink(entry) == "/Applications":
                        continue
                    self.visit(entry)
            finally:
                run("detach", str(mount))

    def check(self, path, release=False):
        before = self.files
        jars = self.desktop
        require(not path.is_symlink())
        if path.suffix.lower() in (".zip", ".jar", ".json", ".msi", ".dmg"):
            require(path.is_file())
        if path.suffix.lower() == ".msi":
            if __package__:
                from .credential_msi import inspect_msi
            else:
                from credential_msi import inspect_msi
            inspect_msi(path, self, require, inspect_text)
        elif path.suffix.lower() == ".dmg":
            self.dmg(path)
        else:
            self.visit(path)
        require(self.files > before, "empty")
        if release:
            require(self.desktop == jars + 1, "missing-desktop")


def main(args):
    try:
        require(len(args) >= 2 and args[0] in ("scan", "release"))
        for name in args[1:]:
            Guard().check(Path(name), args[0] == "release")
    except Block as error:
        print("Release blocked:", error.args[0], file=sys.stderr)
        return 1
    except Exception:
        print("Release blocked: unreadable or malformed input", file=sys.stderr)
        return 1
    print("Release credential inspection passed")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
