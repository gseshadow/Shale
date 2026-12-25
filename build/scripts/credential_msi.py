"""Windows Installer read-only API plus Windows FDI. No install or disk extraction."""
import ctypes as c
import io

U, H, P = c.c_uint, c.c_ssize_t, c.c_void_p


class Notice(c.Structure):
    _fields_ = [("size", c.c_long), ("name", c.c_char_p), ("path", P),
                ("disk", P), ("context", P), ("handle", H)]


def cabinet(data, expected, guard, require):
    require(data.startswith(b"MSCF") and int.from_bytes(data[8:12], "little") == len(data))
    lib = c.CDLL("cabinet.dll", winmode=0x800)
    crt = c.CDLL("msvcrt.dll", winmode=0x800)
    crt.malloc.restype = P
    crt.free.argtypes = [P]
    sources, output = {}, io.BytesIO()
    active, failed = [], []

    def callback(result, *types):
        def wrap(fn):
            @c.CFUNCTYPE(result, *types)
            def checked(*args):
                try:
                    return fn(*args)
                except BaseException:
                    failed.append(True)
                    return -1
            return checked
        return wrap

    @callback(H, c.c_char_p, c.c_int, c.c_int)
    def opener(name, flags, mode):
        require(name == b"input.cab")
        handle = 3
        while handle in sources:
            handle += 1
        require(handle < 16)
        sources[handle] = io.BytesIO(data)
        return handle

    @callback(U, H, P, U)
    def read(handle, buf, size):
        require(handle in sources and size <= 1024*1024)
        part = sources[handle].read(size)
        c.memmove(buf, part, len(part))
        return len(part)

    @callback(U, H, P, U)
    def write(handle, buf, size):
        require(handle == 2 and output.tell()+size <= active[0][1])
        return output.write(c.string_at(buf, size))

    @callback(c.c_long, H, c.c_long, c.c_int)
    def seek(handle, offset, origin):
        return sources[handle].seek(offset, origin)

    @callback(c.c_int, H)
    def close(handle):
        sources.pop(handle, None)
        return 0

    @callback(H, c.c_int, c.POINTER(Notice))
    def notify(kind, pointer):
        item = pointer.contents
        if kind in (0, 5):  # cabinet info or enumeration
            return 0
        if kind == 2:  # fdintCOPY_FILE
            require(not active)
            name, size = expected.pop(item.name.decode("ascii"))
            require(item.size == size)
            guard.reserve(size)
            active.append((name, size))
            output.seek(0)
            output.truncate()
            return 2
        if kind == 3:  # fdintCLOSE_FILE_INFO
            name, size = active.pop()
            require(item.handle == 2 and output.tell() == size)
            guard.content(name, output.getvalue())
            return 1
        require(False)  # No partial files or external cabinets.

    lib.FDICreate.restype = P
    error = (c.c_int * 3)()
    ctx = lib.FDICreate(crt.malloc, crt.free, opener, read, write, close, seek, -1, error)
    require(ctx)
    try:
        ok = lib.FDICopy(P(ctx), b"input.cab", b"", 0, notify, None, None)
        require(ok and not active and not failed, "cabinet")
    finally:
        lib.FDIDestroy(P(ctx))


def inspect_msi(path, guard, require, inspect_text):
    require(path.is_file() and path.stat().st_size <= 384*1024*1024)
    msi = c.WinDLL("msi.dll", winmode=0x800)
    db = U()
    require(msi.MsiOpenDatabaseW(str(path.absolute()), None, c.byref(db)) == 0)

    def rows(table, columns, binary=False):
        view = U()
        q = chr(96)
        sql = "SELECT " + ",".join(q+k+q for k in columns) + " FROM " + q+table+q
        require(msi.MsiDatabaseOpenViewW(db, sql, c.byref(view)) == 0)
        try:
            require(msi.MsiViewExecute(view, 0) == 0)
            for _ in range(200000):
                record = U()
                code = msi.MsiViewFetch(view, c.byref(record))
                if code == 259:
                    return
                require(code == 0)
                try:
                    values = []
                    for i in range(1, len(columns)+1):
                        if binary and i == 2:
                            size = msi.MsiRecordDataSize(record, i)
                            guard.reserve(size)
                            buf = c.create_string_buffer(size)
                            length = U(size)
                            require(msi.MsiRecordReadStream(record, i, buf, c.byref(length)) == 0)
                            require(length.value == size)
                            values.append(buf.raw)
                        else:
                            length = U(65536)
                            buf = c.create_unicode_buffer(length.value)
                            require(msi.MsiRecordGetStringW(record, i, buf, c.byref(length)) == 0)
                            values.append(buf.value)
                    yield values
                finally:
                    msi.MsiCloseHandle(record)
            require(False, "budget")
        finally:
            msi.MsiCloseHandle(view)

    try:
        expected = {}
        for key, filename, size in rows("File", ["File", "FileName", "FileSize"]):
            name = filename.split("|")[-1]
            require(key not in expected and "/" not in name and "\\" not in name)
            expected[key] = (name, int(size))
        require(expected)
        for key, value in rows("Property", ["Property", "Value"]):
            inspect_text(key + "=" + value)
        media = set()
        for (cab,) in rows("Media", ["Cabinet"]):
            require(cab.startswith("#") and cab[1:] not in media)
            media.add(cab[1:])
        require(media)
        for key, data in rows("_Streams", ["Name", "Data"], True):
            if key in media:
                media.remove(key)
                cabinet(data, expected, guard, require)
            else:
                guard.content(key, data)
        require(not media and not expected, "incomplete-msi")
    finally:
        msi.MsiCloseHandle(db)
