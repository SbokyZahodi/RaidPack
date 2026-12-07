param(
    [Parameter(Mandatory = $true)][string]$WorldPath,
    [string]$InstancePath,
    [ValidateSet('all', 'overworld')][string]$Dimension = 'all',
    [switch]$Apply
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if (-not $InstancePath) {
    $InstancePath = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Cannot resolve Prism instance.' }
}
$mcRoot = [IO.Path]::GetFullPath((Join-Path $InstancePath 'minecraft'))
$saves = [IO.Path]::GetFullPath((Join-Path $mcRoot 'saves')).TrimEnd('\') + '\'
$world = [IO.Path]::GetFullPath($WorldPath).TrimEnd('\')
if (-not $world.StartsWith($saves, [StringComparison]::OrdinalIgnoreCase) -or
    -not (Test-Path -LiteralPath (Join-Path $world 'level.dat') -PathType Leaf)) {
    throw 'Choose an existing world under this instance/minecraft/saves; protected templates are excluded.'
}
function Assert-GameClosed {
    $games = @(Get-CimInstance Win32_Process | Where-Object {
        $_.Name -match '^javaw?\.exe$' -and (-not $_.CommandLine -or
        $_.CommandLine -match 'net\.minecraft\.client\.main\.Main|bootstraplauncher|org\.prismlauncher\.EntryPoint')
    })
    if ($games.Count) { throw 'Close Minecraft before archiving its DH cache.' }
}
Assert-GameClosed
$files = @()
$databases = if ($Dimension -eq 'overworld') {
    @(Get-Item -LiteralPath (Join-Path $world 'data/DistantHorizons.sqlite') -ErrorAction SilentlyContinue)
} else { @(Get-ChildItem -LiteralPath $world -Recurse -File -Filter 'DistantHorizons.sqlite') }
foreach ($db in $databases) {
    # Exact DH cache filenames only. Never touch region files, level.dat or mod data.
    foreach ($suffix in @('', '-wal', '-shm', '-journal')) {
        $path = [IO.Path]::GetFullPath($db.FullName + $suffix)
        if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { continue }
        if (-not $path.StartsWith($world + '\', [StringComparison]::OrdinalIgnoreCase)) { throw 'Cache escaped world path.' }
        $handle = [IO.File]::Open($path, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::None)
        try {
            if (-not $suffix) {
                $header = New-Object byte[] 16
                if ($handle.Read($header, 0, 16) -ne 16 -or
                    [Text.Encoding]::ASCII.GetString($header) -ne "SQLite format 3`0") { throw "Unknown DH cache format: $path" }
            }
        } finally { $handle.Dispose() }
        $files += [pscustomobject]@{
            relativePath = $path.Substring($world.Length + 1)
            sha256 = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
        }
    }
}
if (-not $files.Count) { Write-Host 'No DH databases found; nothing to rebuild.'; return }
Write-Host "World: $world"
$files | ForEach-Object { Write-Host ('DH cache: ' + $_.relativePath) }
if (-not $Apply) { Write-Host 'Dry run; use -Apply to archive these caches for regeneration.'; return }
$backupRoot = [IO.Path]::GetFullPath((Join-Path $mcRoot 'project-y-dh-cache-backups'))
$backup = Join-Path $backupRoot ((Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [guid]::NewGuid().ToString('N'))
$backup = [IO.Path]::GetFullPath($backup)
if (-not $backup.StartsWith($backupRoot + '\', [StringComparison]::OrdinalIgnoreCase)) { throw 'Invalid backup path.' }
[IO.Directory]::CreateDirectory($backup) | Out-Null
$manifest = [pscustomobject]@{ world = $world; dimension = $Dimension; reason = 'Rebuild LODs after Project Y material or geometry changes'; files = $files }
[IO.File]::WriteAllText((Join-Path $backup 'manifest.json'), ($manifest | ConvertTo-Json -Depth 4), [Text.UTF8Encoding]::new($false))
Assert-GameClosed
$moved = @()
try {
    foreach ($file in $files) {
        $source = [IO.Path]::GetFullPath((Join-Path $world $file.relativePath))
        $target = [IO.Path]::GetFullPath((Join-Path $backup $file.relativePath))
        if (-not $source.StartsWith($world + '\', [StringComparison]::OrdinalIgnoreCase) -or
            -not $target.StartsWith($backup + '\', [StringComparison]::OrdinalIgnoreCase)) { throw 'Invalid cache move path.' }
        if ((Get-FileHash -LiteralPath $source).Hash -ne $file.sha256) { throw "DH cache changed: $source" }
        [IO.Directory]::CreateDirectory((Split-Path -Parent $target)) | Out-Null
        Move-Item -LiteralPath $source -Destination $target
        $moved += $file
        if ((Get-FileHash -LiteralPath $target).Hash -ne $file.sha256) { throw "Cache backup checksum mismatch: $target" }
    }
} catch {
    foreach ($file in $moved) {
        Move-Item -LiteralPath (Join-Path $backup $file.relativePath) -Destination (Join-Path $world $file.relativePath)
    }
    throw
}
Write-Host "DH cache archived with SHA-256 verification: $backup"
Write-Host 'DH will regenerate LODs on the next user launch. Terrain, buildings and player files were not changed.'
