# Some JDK launchers retain a stale WIN_CERTIFICATE pointer inside .rsrc.
# Only repair the known overlap in unsigned, overlay-free AMD64 Shale images.
function Repair-ShaleLauncher([string]$File) {
    $bytes = [IO.File]::ReadAllBytes($File)
    $pe = [BitConverter]::ToInt32($bytes,60)
    if ([BitConverter]::ToUInt16($bytes,0) -ne 0x5a4d -or
        [BitConverter]::ToUInt32($bytes,$pe) -ne 0x4550 -or
        [BitConverter]::ToUInt16($bytes,$pe+4) -ne 0x8664 -or
        [BitConverter]::ToUInt16($bytes,$pe+20) -ne 240 -or
        [BitConverter]::ToUInt16($bytes,$pe+24) -ne 0x20b -or
        [BitConverter]::ToUInt32($bytes,$pe+132) -lt 5) { throw 'Unsupported launcher format.' }
    $directory = $pe + 168
    $offset = [BitConverter]::ToUInt32($bytes,$directory)
    $size = [BitConverter]::ToUInt32($bytes,$directory+4)
    if (!$offset -and !$size) { return }
    $end = 0
    $overlap = $false
    $count = [BitConverter]::ToUInt16($bytes,$pe+6)
    for ($i=0; $i -lt $count; $i++) {
        $section = $pe + 264 + 40*$i
        $start = [BitConverter]::ToUInt32($bytes,$section+20)
        $limit = $start + [BitConverter]::ToUInt32($bytes,$section+16)
        if ($limit -gt $end) { $end = $limit }
        if ([Text.Encoding]::ASCII.GetString($bytes,$section,8).Trim([char]0) -eq '.rsrc' -and
            $offset -ge $start -and $offset -lt $limit) { $overlap = $true }
    }
    if (!$overlap -or !$size -or $end -ne $bytes.Length) { throw 'Unexpected launcher certificate directory.' }
    [Array]::Clear($bytes,$directory,8)
    [IO.File]::WriteAllBytes($File,$bytes)
}
