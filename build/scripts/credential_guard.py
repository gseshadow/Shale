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


MAX_NODES = 100000
MAX_DEPTH = 64
LABELS = {"name", "key", "id"}
VALUES = {"value", "data", "content", "text", "connectionstring"}


def normalized(key):
    # Fold compatibility characters, whitespace and invisible separators.
    return "".join(ch for ch in unicodedata.normalize("NFKC", key).casefold()
                   if not ch.isspace() and unicodedata.category(ch) != "Cf")


def binding(key, populated):
    if populated:
        inspect_text(normalized(key) + "=present")


def inspect_object(obj):
    """Return presence separately from truthiness. False and zero can be credentials."""
    remaining = MAX_NODES

    def walk(value, depth):
        nonlocal remaining
        remaining -= 1
        require(remaining >= 0 and depth <= MAX_DEPTH, "budget")
        if isinstance(value, dict):
            labels = []
            has_value = present = False
            for key, child in value.items():
                require(isinstance(key, str))
                field = normalized(key)
                filled = walk(child, depth+1)
                binding(key, filled)
                if field in LABELS and isinstance(child, str):
                    labels.append(child)
                if field in VALUES:
                    has_value |= filled
                present |= filled
            for label in labels:
                binding(label, has_value)
            return present
        if isinstance(value, list):
            present = False
            for child in value:
                present |= walk(child, depth+1)
            return present
        if isinstance(value, str):
            inspect_text(value)
            return bool(value)
        if isinstance(value, bytes):
            require(not BINARY.search(value), "credential")
            return bool(value)
        return value is not None

    walk(obj, 1)


def inspect_xml(text, plist=False):
    from xml.etree.ElementTree import TreeBuilder
    from xml.parsers import expat

    # Build only bounded trees. Never resolve DTDs, external references or custom entities.
    parser = expat.ParserCreate(namespace_separator="}")
    tree = TreeBuilder()
    depth = count = expanded = 0

    def begin(tag, attrs):
        nonlocal depth, count, expanded
        depth += 1
        count += 1 + len(attrs)
        require(depth <= MAX_DEPTH and count <= MAX_NODES, "budget")
        expanded += len(tag) + sum(map(len, attrs))
        require(expanded <= 16 * MIB, "budget")
        tree.start(tag, attrs)

    def end(tag):
        nonlocal depth
        tree.end(tag)
        depth -= 1

    def doctype(name, system, public, internal):
        require(plist and name == "plist" and not internal and
                system in ("http://www.apple.com/DTDs/PropertyList-1.0.dtd",
                           "https://www.apple.com/DTDs/PropertyList-1.0.dtd") and
                public == "-//Apple//DTD PLIST 1.0//EN")

    def declaration(version, encoding, standalone):
        # Expat receives Unicode. Reject legacy declarations rather than reinterpret bytes.
        if encoding:
            require(encoding.replace("-", "").lower() in
                    ("utf8", "utf16", "utf16le", "utf16be", "utf32", "utf32le", "utf32be", "usascii"))

    parser.XmlDeclHandler = declaration
    parser.StartDoctypeDeclHandler = doctype
    parser.StartElementHandler = begin
    parser.EndElementHandler = end
    parser.CharacterDataHandler = tree.data
    parser.Parse(text, True)
    root = tree.close()
    if plist:
        return  # plistlib checks the actual key/value pairs after this preflight.

    def local(tag):
        return normalized(tag.rsplit("}", 1)[-1])

    def visit(node):
        labels = []
        filled = False
        fragments = [node.text or ""]
        for key, value in node.attrib.items():
            field = local(key)
            inspect_text(value)
            binding(field, bool(value))
            if field in LABELS:
                labels.append(value)
            elif field not in ("type", "serializeas") and value.strip():
                filled = True
        for child in node:
            body, populated = visit(child)
            if local(child.tag) in LABELS:
                labels.append(body)
            else:
                filled |= populated
                fragments.append(body)
            fragments.append(child.tail or "")
        body = "".join(fragments)
        inspect_text(body)
        filled |= bool(body.strip())
        binding(local(node.tag), filled or bool(labels))
        for label in labels:
            binding(label, filled)
        return body, filled

    visit(root)


def inspect_yaml(text):
    # Parse events only. No object construction, implicit type coercion or alias expansion.
    import yaml
    from yaml import events

    stream = yaml.parse(text, Loader=yaml.BaseLoader)
    remaining = MAX_NODES

    def read(event, depth):
        nonlocal remaining
        remaining -= 1
        require(remaining >= 0 and depth <= MAX_DEPTH, "budget")
        require(not isinstance(event, events.AliasEvent) and
                event.anchor is None and event.tag is None)
        if isinstance(event, events.ScalarEvent):
            return event.value
        if isinstance(event, events.SequenceStartEvent):
            result = []
            for item in stream:
                if isinstance(item, events.SequenceEndEvent):
                    return result
                result.append(read(item, depth+1))
        require(isinstance(event, events.MappingStartEvent))
        items = []
        for item in stream:
            if isinstance(item, events.MappingEndEvent):
                return pairs(items)
            key = read(item, depth+1)
            require(isinstance(key, str) and key != "<<")
            items.append((key, read(next(stream), depth+1)))
        raise Block("invalid")

    require(isinstance(next(stream), events.StreamStartEvent))
    for event in stream:
        if isinstance(event, events.StreamEndEvent):
            return
        require(isinstance(event, events.DocumentStartEvent))
        inspect_object(read(next(stream), 1))
        require(isinstance(next(stream), events.DocumentEndEvent))
    raise Block("invalid")


def inspect_properties(text):
    # Split logical lines and locate unescaped separators BEFORE decoding Java escapes.
    parts = []
    for line in io.StringIO(text, newline=None):
        line = line.rstrip("\n")
        line = line.lstrip(" \t\f")
        if not parts and (not line or line.startswith(("#", "!"))):
            continue
        if (len(line) - len(line.rstrip("\\"))) % 2:
            parts.append(line[:-1])
            continue
        parts.append(line)
        logical = "".join(parts)
        parts.clear()
        end = 0
        while end < len(logical) and logical[end] not in ":= \t\f":
            end += 2 if logical[end] == "\\" else 1
        key = logical[:end]
        value = logical[end:].lstrip(" \t\f")
        if value.startswith(("=", ":")):
            value = value[1:].lstrip(" \t\f")
        key = ESCAPE.sub(lambda m: chr(int(m[1], 16)) if m[1] else m[2], key)
        binding(key, bool(value))
    require(not parts, "invalid-config")


def inspect_lines(text):
    # Launcher CFG allows repeated java-options. Inspect each occurrence before overrides.
    labels = set()
    has_value = False
    pending = None
    for line in io.StringIO(text, newline=None):
        stripped = line.strip()
        if not stripped or stripped.startswith(("#", ";")):
            continue
        if stripped.startswith("[") and stripped.endswith("]"):
            labels = {stripped[1:-1]}
            has_value = False
            pending = None
            continue
        if pending and line[0].isspace():
            binding(pending, True)
            if normalized(pending) in VALUES:
                has_value = True
        pending = None
        match = re.match(r"(?:export\s+)?([^=:]+)[:=]\s*(.*)", stripped)
        if match:
            key, value = match.groups()
            if not value or value in ("''", '""'):
                pending = key
            else:
                binding(key, True)
                field = normalized(key)
                if field in LABELS:
                    labels.add(value.strip("\"'"))
                    require(len(labels) <= MAX_NODES, "budget")
                has_value |= field in VALUES
        if has_value:
            for label in labels:
                binding(label, True)
            labels.clear()


class PlistDict(dict):
    def __setitem__(self, key, value):
        require(key not in self, "duplicate")
        super().__setitem__(key, value)


def inspect_config(name, data):
    require(len(data) <= 16 * MIB, "budget")
    try:
        parse_config(name.casefold(), data)
    except Block:
        raise
    except Exception:
        # Parser errors commonly quote offending input, including in chained exceptions.
        raise Block("invalid-config") from None


def parse_config(name, data):
    plist = name.endswith(".plist")
    if plist and data.startswith(b"bplist00"):
        inspect_object(plistlib.loads(data, dict_type=PlistDict))
        return
    if data.startswith((b"\xff\xfe\0\0", b"\0\0\xfe\xff")):
        text = data.decode("utf-32")
    elif data.startswith((b"\xff\xfe", b"\xfe\xff")):
        text = data.decode("utf-16")
    else:
        try:
            text = data.decode("utf-8-sig")
        except UnicodeError:
            require(name.endswith((".properties", ".properties.example", ".txt")))
            text = data.decode("latin1")
    require("\0" not in text)
    if plist or name.endswith((".xml", ".config", ".wxf", ".wxs")):
        inspect_xml(text, plist)
        if plist:
            inspect_object(plistlib.loads(data, dict_type=PlistDict))
            return
    elif name.endswith((".yml", ".yaml")):
        inspect_yaml(text)
    elif name.endswith(".toml"):
        if sys.version_info >= (3, 11):
            import tomllib
        else:
            import tomli as tomllib
        inspect_object(tomllib.loads(text))
    elif name.endswith((".ini", ".cfg", ".env", ".conf", ".url", ".txt")):
        inspect_lines(text)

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
        if not name.endswith(".env"):
            inspect_properties(text)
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
        path = name.replace("\\", "/").casefold()
        name = path.rsplit("/", 1)[-1]
        require(name not in ("application.properties", "application.properties.example"), "desktop-resource")
        forbidden = ("com/shale/data/", "com/microsoft/sqlserver/", "com/zaxxer/hikari/")
        require(not (name.endswith(".jar") and name.startswith(("shale-data", "mssql-jdbc", "hikaricp"))),
                "database-library")
        require(not path.endswith("meta-inf/services/java.sql.driver"), "database-driver")
        if name.endswith(".class"):
            require(not any(prefix in path for prefix in forbidden), "database-class")
            if "com/shale/" in path or b"com/shale/" in data:
                require(not any(prefix.encode() in data for prefix in (*forbidden, "java/sql/", "javax/sql/")),
                        "database-linkage")
        require(not name.endswith(UNSUPPORTED), "unsupported")
        require(data[257:262] != b"ustar", "unsupported")
        require(not data.startswith((b"MSCF", b"7z\xbc\xaf", b"Rar!", b"\x1f\x8b",
                                     b"\xd0\xcf\x11\xe0", b"\xfd7zXZ", b"BZh")), "unsupported")
        if name in ("pom.xml", "effective_tld_names.dat", "message.properties", "sqlservercertificateutils.class"):
            if hashlib.sha256(data).hexdigest() in REVIEWED:
                return
        # Liberica 21.0.10+10 macOS x64 jpackage ad hoc image. The launcher
        # implements ZIP parsing and embeds EOCD magic. Still inspect as binary.
        # Rebuilt byte-for-byte from Apple-anchored Team 8LBATW8FZA.
        # Only disambiguate zipfile's EOCD heuristic at these bundle paths.
        reviewed_jli = name == "libjli.dylib" and (
            (path.endswith("shale.app/contents/runtime/contents/home/lib/libjli.dylib")
             and len(data) == 97152 and hashlib.sha256(data).hexdigest() ==
             "703199d17bc332bfd42ce55f178675e751bbe9be7450c8eb5960a4ab6f96a5a6")
            or (path.endswith("shale.app/contents/runtime/contents/macos/libjli.dylib")
                and len(data) == 97184 and hashlib.sha256(data).hexdigest() ==
                "7e6f81efb12414c367cce3b82287418a65ee4e5611362980a485d8198a0ad8c2"))
        # RC140 only. Verified Developer ID signatures, unsigned bytes identical to
        # reviewed Liberica image. Disambiguate EOCD only, keep full binary inspection.
        if name == "libjli.dylib" and not reviewed_jli:
            for suffix, size, digest in (
                ("shale.app/contents/runtime/contents/home/lib/libjli.dylib", 97280,
                 "b626e6a1eccc64591741574585d6b66f6815dd96e33279dfe73feaa285cecfd8"),
                ("shale.app/contents/runtime/contents/macos/libjli.dylib", 97376,
                 "443ac4b59bb9dc6f91a44ae93fd8841b8e59c848b60eccc1cc0412bc44ea4019"),
            ):
                if (path == suffix or path.endswith("/" + suffix)) and len(data) == size:
                    reviewed_jli = hashlib.sha256(data).hexdigest() == digest
                    break
        if name.endswith(ARCHIVES) or data.startswith((b"PK\x03\x04", b"PK\x05\x06")) or (not reviewed_jli and zipfile.is_zipfile(io.BytesIO(data))):
            require(depth < 7, "depth")
            self.archive(data, depth + 1, name)
        elif name.endswith(CONFIG + (".properties.example",)):
            inspect_config(name, data)
        else:
            # Temurin 21.0.8+9 Windows x64, verified Eclipse Foundation signature.
            # Only the reviewed printf field at this offset is a non-secret.
            if (name == "jaas.dll" and len(data) == 28328 and
                    hashlib.sha256(data).hexdigest() ==
                    "0d1b1c3accc44a37aed23c2e7cab4fdf9a1b5c1d69cb04d08f2c3dc280521ac1"):
                data = data[:10626] + b" " * 10 + data[10636:]
            if data.startswith(b"MZ"):
                data = data.replace(b'publicKeyToken="', b'"')
            if name == "modules":
                for label in (b"InvalidElementSchemeToken =", b"InvalidXPointerToken ="):
                    data = data.replace(label, b"=")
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
                    self.content(key, body, depth)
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
            self.content(path.as_posix(), data)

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
