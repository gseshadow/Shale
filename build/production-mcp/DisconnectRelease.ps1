# Offline release contracts. All live adapters are supplied by the operator entry point.
Set-StrictMode -Version Latest

function Assert-DisconnectReleaseHash([string]$Path, [string]$Expected) {
    $file = Get-Item -LiteralPath $Path
    if ($file.PSIsContainer -or ($file.Attributes -band [IO.FileAttributes]::ReparsePoint) -or
        $Expected -cnotmatch '^[A-F0-9]{64}$' -or (Get-FileHash -LiteralPath $Path).Hash -cne $Expected) {
        throw 'REVIEWED_RELEASE_ARTIFACT_REQUIRED'
    }
}

function Get-DisconnectReleaseWebManifest([string]$Archive, [string]$Hash) {
    Assert-DisconnectReleaseHash $Archive $Hash
    $zip = [IO.Compression.ZipFile]::OpenRead($Archive)
    try {
        $files = [Collections.Hashtable]::new([StringComparer]::OrdinalIgnoreCase)
        $expanded = 0L
        if ($zip.Entries.Count -gt 1024) { throw 'WEB_ARCHIVE_BOUND' }
        foreach ($entry in $zip.Entries) {
            $name = $entry.FullName
            $relative = $name.TrimEnd('/')
            # A retained rollout archive must contain the site root and ordinary files.
            if ($relative -cnotmatch '^[a-zA-Z0-9_-][a-zA-Z0-9._-]*(?:/[a-zA-Z0-9_-][a-zA-Z0-9._-]*)*$' -or
                $relative -imatch '(^|/)(?:con|prn|aux|nul|com[0-9]|lpt[0-9])(?:[./]|$)|\.(?:/|$)|\.(?:map|exe|cmd|ps1|env)$' -or
                $files.ContainsKey($name) -or (($entry.ExternalAttributes -shr 16) -band 0xF000) -eq 0xA000) {
                throw 'WEB_ARCHIVE_PATH_REJECTED'
            }
            if ($name.EndsWith('/')) {
                if ($entry.Length -ne 0) { throw 'WEB_ARCHIVE_PATH_REJECTED' }
                continue
            }
            $expanded += $entry.Length
            if ($entry.Length -gt 20MB -or $expanded -gt 100MB) { throw 'WEB_ARCHIVE_BOUND' }
            $stream = $entry.Open()
            try { $files.Add($name, [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($stream))) }
            finally { $stream.Dispose() }
        }
        if (-not $files.ContainsKey('index.html') -or -not $files.ContainsKey('staticwebapp.config.json') -or
            -not @($files.Keys | Where-Object { $_ -cmatch '^assets/.+\.js$' }).Count) {
            throw 'WEB_ARCHIVE_ROOT_REQUIRED'
        }
        return $files
    } finally { $zip.Dispose() }
}

function Invoke-ApprovedDisconnectReleaseStep([string]$Stage, [string]$Approval,
    [scriptblock]$Precheck, [scriptblock]$Intent, [scriptblock]$Write, [scriptblock]$Readback) {
    if ($Approval -cne "SHALE_PR2025_$Stage") { throw 'EXPLICIT_RELEASE_STAGE_APPROVAL_REQUIRED' }
    & $Precheck
    & $Intent
    try {
        & $Write
        & $Readback
    } catch { throw 'RELEASE_OUTCOME_REQUIRES_INDEPENDENT_READBACK' }
}
