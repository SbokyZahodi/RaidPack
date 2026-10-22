<#
.SYNOPSIS
  Публикация неизменяемой версии карты StalWar: экспорт, commit, тег,
  зеркало Яндекс.Диска и GitHub Release.

Параметры:
  -MapId <id>           Обязательно. Идентификатор карты, например stalwar-1.20.1.
  -Version <X.Y.Z>      Обязательно. Семантическая версия снимка, например 0.1.0.
  -WorldPath <path>     Путь к папке мира (saves/StalWar-1.20.1). Обязателен,
                        если не указан -SkipExport.
  -SkipExport           Не запускать экспорт: использовать уже собранные
                        архивные части в maps/_releases/<MapId>/<Version>.
  -IncludeEntities      Передаётся экспорту: включить entities/ в снимок.
  -YandexPath <path>    Корень зеркала на Яндекс.Диске. Для каждой версии
                        создаётся отдельная папка v<Version> (append-only),
                        плюс файл latest.txt с номером последней версии.
  -Push                 После успешного создания Release отправить текущую
                        ветку в origin (тег отправляется всегда).
  -ReleaseNotes <text>  Дополнительный текст в описании GitHub Release.

Что делает скрипт:
  1. Проверяет, что Release с таким тегом ещё не существует (версии
     неизменяемы, перезапись запрещена).
  2. Запускает _dev/tools/export-map-version.ps1 (или использует готовые части).
  3. Проверяет соответствие SHA256SUMS.txt набору архивных частей.
  4. Создаёт commit (maps/) и тег map-<MapId>-v<Version>, отправляет тег в origin.
  5. Копирует части в зеркало Яндекс.Диска (если указан -YandexPath).
  6. Создаёт GitHub Release с частями архива и SHA256SUMS.txt.

Повторный запуск после сбоя: -SkipExport. Скрипт идемпотентен — уже
выполненные шаги (commit, тег, зеркало) пропускаются.
#>
param(
    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[a-z0-9][a-z0-9._-]{0,62}$')]
    [string]$MapId,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9]+\.[0-9]+\.[0-9]+$')]
    [string]$Version,

    [string]$WorldPath,

    [switch]$SkipExport,

    [switch]$IncludeEntities,

    [string]$YandexPath,

    [switch]$Push,

    [string]$ReleaseNotes,

    # Optional display name, independent of the immutable version tag.
    [string]$ReleaseTitle
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

function Assert-NativeExitCode {
    param(
        [Parameter(Mandatory = $true)][int]$Code,
        [Parameter(Mandatory = $true)][string]$Message
    )
    if ($Code -ne 0) { throw $Message }
}

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$mapRoot = Join-Path $repoRoot "maps\$MapId"
$manifestPath = Join-Path $mapRoot 'manifest.json'
if (-not (Test-Path -LiteralPath $manifestPath -PathType Leaf)) {
    throw "Не найден manifest.json: $manifestPath"
}

$tag = "map-$MapId-v$Version"
$assetBaseName = "$MapId-v$Version"
$outputDirectory = Join-Path $repoRoot "maps\_releases\$MapId\$Version"

if (-not $SkipExport -and [string]::IsNullOrWhiteSpace($WorldPath)) {
    throw 'Укажи -WorldPath либо -SkipExport, если архивные части уже собраны.'
}

if (-not (Get-Command gh.exe -ErrorAction SilentlyContinue)) {
    throw 'Не найден gh CLI. Установи GitHub CLI и выполни gh auth login.'
}

cmd /c "gh release view $tag >nul 2>&1"
$releaseExists = ($LASTEXITCODE -eq 0)
if ($releaseExists) {
    Write-Output "Release $tag уже существует. Версии неизменяемы — повторная публикация запрещена."
}

if (-not $SkipExport) {
    $exportArgs = @{
        WorldPath = $WorldPath
        MapId     = $MapId
        Version   = $Version
    }
    if ($IncludeEntities) { $exportArgs['IncludeEntities'] = $true }
    & (Join-Path $PSScriptRoot 'export-map-version.ps1') @exportArgs
}

if (-not (Test-Path -LiteralPath $outputDirectory -PathType Container)) {
    throw "Не найден каталог экспорта: $outputDirectory"
}
$parts = @(Get-ChildItem -LiteralPath $outputDirectory -File -Filter "$assetBaseName.7z.*" |
    Sort-Object Name)
if ($parts.Count -eq 0) {
    throw "Не найдены архивные части $assetBaseName.7z.* в $outputDirectory"
}
$checksumsPath = Join-Path $outputDirectory 'SHA256SUMS.txt'
if (-not (Test-Path -LiteralPath $checksumsPath -PathType Leaf)) {
    throw "Не найден SHA256SUMS.txt: $checksumsPath"
}
$checksumNames = @(Get-Content -LiteralPath $checksumsPath |
    ForEach-Object { ($_ -split '\s+', 2)[1] } |
    Where-Object { -not [string]::IsNullOrWhiteSpace($_) })
$partNames = @($parts | ForEach-Object { $_.Name })
if (@(Compare-Object -ReferenceObject $partNames -DifferenceObject $checksumNames).Count -ne 0) {
    throw 'SHA256SUMS.txt не совпадает с набором архивных частей. Повтори экспорт.'
}

$manifest = Get-Content -Raw -LiteralPath $manifestPath | ConvertFrom-Json
$worldName = [string]$manifest.worldName
if ([string]::IsNullOrWhiteSpace($worldName)) {
    throw "В manifest.json не указано worldName: $manifestPath"
}
$minecraftVersion = [string]$manifest.minecraft
$forgeVersion = [string]$manifest.forge
$zoneHash = [string]$manifest.zones.sha256
$manifest.snapshot.releaseTag = $tag
$manifest.snapshot.assetPattern = "$assetBaseName.7z.???"
$manifest.snapshot.status = 'published'
$manifest | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath $manifestPath -Encoding utf8

if (-not $releaseExists) {
    git -C $repoRoot rev-parse --is-inside-work-tree > $null
    Assert-NativeExitCode $LASTEXITCODE 'Текущий проект не является git-репозиторием.'

    $existingStaged = @(git -C $repoRoot diff --cached --name-only)
    if ($existingStaged.Count -gt 0) {
        throw 'The Git index must be empty before publishing a map release.'
    }
    git -C $repoRoot add -- "maps/$MapId/"
    git -C $repoRoot diff --cached --check
    Assert-NativeExitCode $LASTEXITCODE 'В индексе есть проблемы форматирования.'

    $staged = @(git -C $repoRoot diff --cached --name-only)
    if ($staged.Count -gt 0) {
        git -C $repoRoot commit -m "feat: publish $MapId v$Version map snapshot"
        Assert-NativeExitCode $LASTEXITCODE 'Не удалось создать commit.'
    } else {
        Write-Output 'Изменений в maps/ нет — commit пропущен.'
    }

    $tagCommit = git -C $repoRoot rev-parse -q --verify "refs/tags/$tag^{commit}"
    if ($tagCommit) {
        $headCommit = git -C $repoRoot rev-parse HEAD
        if ($tagCommit -ne $headCommit) {
            throw "Тег $tag уже указывает на $tagCommit, а HEAD — $headCommit. Выбери новую версию."
        }
        Write-Output "Тег $tag уже существует и указывает на HEAD — переиспользую."
    } else {
        git -C $repoRoot tag $tag
        Assert-NativeExitCode $LASTEXITCODE "Не удалось создать тег $tag."
    }

    git -C $repoRoot push origin "refs/tags/$tag"
    Assert-NativeExitCode $LASTEXITCODE "Не удалось отправить тег $tag в origin."

    if ($Push) {
        git -C $repoRoot push origin HEAD
        Assert-NativeExitCode $LASTEXITCODE 'Не удалось отправить текущую ветку в origin.'
    }
}

if (-not [string]::IsNullOrWhiteSpace($YandexPath)) {
    $mirrorRoot = Join-Path $YandexPath $MapId
    $mirrorVersionDir = Join-Path $mirrorRoot "v$Version"
    New-Item -ItemType Directory -Force -Path $mirrorRoot | Out-Null
    $existing = @()
    if (Test-Path -LiteralPath $mirrorVersionDir -PathType Container) {
        $existing = @(Get-ChildItem -LiteralPath $mirrorVersionDir -File)
    }
    if ($existing.Count -gt 0) {
        $alreadyMirrored = @($existing | Where-Object { $_.Name -like "$assetBaseName.7z.*" }).Count -gt 0
        if (-not $alreadyMirrored) {
            throw "Папка зеркала $mirrorVersionDir занята чужими файлами. Зеркало append-only — выбери новую версию."
        }
        Write-Output "Зеркало $mirrorVersionDir уже содержит версию — копирование пропущено."
    } else {
        New-Item -ItemType Directory -Force -Path $mirrorVersionDir | Out-Null
        foreach ($file in @($parts | ForEach-Object { $_.FullName }) + @($checksumsPath)) {
            Copy-Item -LiteralPath $file -Destination $mirrorVersionDir -Force
        }
        Write-Output "Зеркало обновлено: $mirrorVersionDir"
    }
    $latestPath = Join-Path $mirrorRoot 'latest.txt'
    "v$Version" | Set-Content -LiteralPath $latestPath -Encoding ascii
}

if (-not $releaseExists) {
    $notesPath = Join-Path ([System.IO.Path]::GetTempPath()) "project-y-release-$tag-$([guid]::NewGuid().ToString('N')).md"
    try {
        $lines = @(
            "$assetBaseName map snapshot (immutable release)",
            '',
            "MapId: $MapId",
            "World: $worldName",
            "Minecraft: $minecraftVersion",
            "Forge: $forgeVersion",
            "Code and zones commit: $(git -C $repoRoot rev-parse HEAD)",
            "Zones sha256: $zoneHash",
            '',
            "Archive parts ($($parts.Count)):"
        )
        foreach ($part in $parts) {
            $size = '{0:N1} MB' -f ($part.Length / 1MB)
            $lines += "- $($part.Name) ($size)"
        }
        $lines += @(
            '',
            'Verify SHA-256 with the attached SHA256SUMS.txt before unpacking.',
            'Restore: download every part, open .7z.001 in 7-Zip, unpack the world',
            'folder into minecraft/saves, install mods from the modpack catalog,',
            'run _dev/build-mod.bat, copy project_y_zones.json into the world and',
            'execute /projecty zones import.'
        )
        if (-not [string]::IsNullOrWhiteSpace($ReleaseNotes)) {
            $lines += @('', $ReleaseNotes)
        }
        $lines | Set-Content -LiteralPath $notesPath -Encoding ascii

        $fileArgs = @($parts | ForEach-Object { $_.FullName }) + @($checksumsPath)
        if ([string]::IsNullOrWhiteSpace($ReleaseTitle)) { $ReleaseTitle = "$worldName v$Version" }
        & gh release create $tag --title $ReleaseTitle --notes-file $notesPath @fileArgs
        Assert-NativeExitCode $LASTEXITCODE 'gh release create завершился с ошибкой.'
    } finally {
        if (Test-Path -LiteralPath $notesPath) {
            Remove-Item -LiteralPath $notesPath -Force
        }
    }
}

Write-Output ''
Write-Output "Опубликована версия $MapId v$Version"
Write-Output "  тег:            $tag"
Write-Output "  части архива:   $($parts.Count)"
Write-Output "  SHA-256 зон:    $zoneHash"
if (-not [string]::IsNullOrWhiteSpace($YandexPath)) {
    Write-Output "  зеркало:        $(Join-Path $YandexPath "$MapId\v$Version")"
}
