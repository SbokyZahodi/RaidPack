param(
    [Parameter(Mandatory = $true)]
    [string]$WorldPath,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[a-z0-9][a-z0-9._-]{0,62}$')]
    [string]$MapId,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9]+\.[0-9]+\.[0-9]+$')]
    [string]$Version,

    [switch]$IncludeEntities,

    [string]$OutputDirectory
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$world = (Resolve-Path -LiteralPath $WorldPath).Path
$mapRoot = Join-Path $repoRoot "maps\$MapId"
$zonesRoot = Join-Path $mapRoot 'zones'

if (-not (Test-Path -LiteralPath (Join-Path $world 'level.dat') -PathType Leaf)) {
    throw "Не найден level.dat: $world"
}

$sessionLock = Join-Path $world 'session.lock'
if (Test-Path -LiteralPath $sessionLock -PathType Leaf) {
    try {
        $lockStream = [System.IO.File]::Open(
            $sessionLock,
            [System.IO.FileMode]::Open,
            [System.IO.FileAccess]::Read,
            [System.IO.FileShare]::None)
        $lockStream.Dispose()
    } catch {
        throw 'Мир занят другим процессом. Полностью закрой Minecraft/Prism Launcher и повтори.'
    }
}

$zoneSource = Join-Path $world 'raidpack_zones.json'
if (-not (Test-Path -LiteralPath $zoneSource -PathType Leaf)) {
    $zoneSource = Join-Path $world 'project_y_zones.json'
}
if (-not (Test-Path -LiteralPath $zoneSource -PathType Leaf)) {
    throw "Не найден raidpack_zones.json: $world"
}

$zoneJson = Get-Content -Raw -LiteralPath $zoneSource | ConvertFrom-Json
if ($zoneJson.format -notin @('raidpack-zone-studio', 'project-y-zone-studio') -or [int]$zoneJson.version -ne 1) {
    throw 'Неизвестный формат raidpack_zones.json. Сначала обнови обработчик формата.'
}

New-Item -ItemType Directory -Force -Path $zonesRoot | Out-Null
$canonicalZones = Join-Path $zonesRoot 'raidpack_zones.json'
Copy-Item -LiteralPath $zoneSource -Destination $canonicalZones -Force
$zoneHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $canonicalZones).Hash.ToLowerInvariant()

$manifestPath = Join-Path $mapRoot 'manifest.json'
$manifest = Get-Content -Raw -LiteralPath $manifestPath | ConvertFrom-Json
$worldName = [string]$manifest.worldName
if ([string]::IsNullOrWhiteSpace($worldName)) {
    throw "В manifest.json не указано worldName: $manifestPath"
}
$manifest.zones.sha256 = $zoneHash
$assetBaseName = "$MapId-v$Version"
$manifest.snapshot.releaseTag = "map-$MapId-v$Version"
$manifest.snapshot.assetPattern = "$assetBaseName.7z.???"

if ([string]::IsNullOrWhiteSpace($OutputDirectory)) {
    $OutputDirectory = Join-Path $repoRoot "maps\_releases\$MapId\$Version"
}
$output = [System.IO.Path]::GetFullPath($OutputDirectory)
$staging = Join-Path ([System.IO.Path]::GetTempPath()) "project-y-map-$MapId-$Version-$([guid]::NewGuid().ToString('N'))"
$stagingWorld = Join-Path $staging $worldName

New-Item -ItemType Directory -Force -Path $stagingWorld, $output | Out-Null
try {
    $files = @('level.dat', 'project_y_raid_life.json')
    foreach ($file in $files) {
        if (-not (Test-Path -LiteralPath (Join-Path $world $file) -PathType Leaf)) { continue }
        Copy-Item -LiteralPath (Join-Path $world $file) -Destination (Join-Path $stagingWorld $file)
    }

    $directories = @('region', 'poi', 'datapacks', 'serverconfig')
    if ($IncludeEntities) { $directories += 'entities' }
    foreach ($directory in $directories) {
        $sourceDirectory = Join-Path $world $directory
        if (Test-Path -LiteralPath $sourceDirectory -PathType Container) {
            Copy-Item -LiteralPath $sourceDirectory -Destination $stagingWorld -Recurse -Force
        }
    }

    # Custom NPC definitions belong to the map; personal progress and backups do not.
    $npcSource = Join-Path $world 'customnpcs'
    if (Test-Path -LiteralPath $npcSource -PathType Container) {
        Get-ChildItem -LiteralPath $npcSource -Recurse -File | ForEach-Object {
            $relative = $_.FullName.Substring($npcSource.Length + 1)
            if ($relative -match '(^|[\\/])(playerdata|players)([\\/]|$)' -or
                $_.Name -match '(_old|\.bak)$') { return }
            $destination = Join-Path (Join-Path $stagingWorld 'customnpcs') $relative
            New-Item -ItemType Directory -Force -Path (Split-Path -Parent $destination) | Out-Null
            Copy-Item -LiteralPath $_.FullName -Destination $destination
        }
    }

    $dimensionDirectories = @('region', 'poi')
    if ($IncludeEntities) {
        $dimensionDirectories += 'entities'
    }
    foreach ($dimension in @('DIM-1', 'DIM1')) {
        $sourceDimension = Join-Path $world $dimension
        if (-not (Test-Path -LiteralPath $sourceDimension -PathType Container)) {
            continue
        }
        $destinationDimension = Join-Path $stagingWorld $dimension
        New-Item -ItemType Directory -Force -Path $destinationDimension | Out-Null
        foreach ($directory in $dimensionDirectories) {
            $sourceDirectory = Join-Path $sourceDimension $directory
            if (Test-Path -LiteralPath $sourceDirectory -PathType Container) {
                Copy-Item -LiteralPath $sourceDirectory -Destination $destinationDimension -Recurse -Force
            }
        }
    }

    $dataSource = Join-Path $world 'data'
    if (Test-Path -LiteralPath $dataSource -PathType Container) {
        $destinationData = Join-Path $stagingWorld 'data'
        New-Item -ItemType Directory -Force -Path $destinationData | Out-Null
        Get-ChildItem -LiteralPath $dataSource -File | ForEach-Object {
            if ($_.Name -notin @('project_y_regions.dat', 'project_y_zone_annotations.dat',
                    'JMPlayerSettings.dat', 'capabilities.dat', 'WorldUUID.dat')) {
                Copy-Item -LiteralPath $_.FullName -Destination $destinationData -Force
            }
        }
    }

    Copy-Item -LiteralPath $canonicalZones -Destination $stagingWorld -Force

    $sevenZipCandidates = @(
        (Join-Path $env:ProgramFiles '7-Zip\7z.exe'),
        (Join-Path ${env:ProgramFiles(x86)} '7-Zip\7z.exe')
    )
    $sevenZip = $sevenZipCandidates | Where-Object { Test-Path -LiteralPath $_ -PathType Leaf } | Select-Object -First 1
    if (-not $sevenZip) {
        $sevenZip = (Get-Command 7z.exe -ErrorAction SilentlyContinue).Source
    }
    if (-not $sevenZip) {
        throw 'Не найден 7-Zip (7z.exe). Установи 7-Zip и повтори экспорт.'
    }

    $archivePrefix = Join-Path $output "$assetBaseName.7z"
    & $sevenZip a -t7z '-mx=3' '-v1500m' $archivePrefix $stagingWorld
    if ($LASTEXITCODE -ne 0) {
        throw "7-Zip завершился с кодом $LASTEXITCODE"
    }

    $checksums = Join-Path $output 'SHA256SUMS.txt'
    Get-ChildItem -LiteralPath $output -File -Filter "$assetBaseName.7z.*" |
        Sort-Object Name |
        ForEach-Object {
            $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $_.FullName).Hash.ToLowerInvariant()
            "$hash  $($_.Name)"
        } | Set-Content -LiteralPath $checksums -Encoding ascii

    $manifest.snapshot.status = 'world-archive-exported'
    $manifest | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath $manifestPath -Encoding utf8

    Write-Output "Канонические зоны: $canonicalZones"
    Write-Output "Архивные части: $output"
    Write-Output "SHA-256 зон: $zoneHash"
} finally {
    if (Test-Path -LiteralPath $staging) {
        Remove-Item -LiteralPath $staging -Recurse -Force
    }
}
