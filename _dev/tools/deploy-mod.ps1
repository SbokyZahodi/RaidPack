param(
    [string]$InstancePath,
    [string]$BuildDirectory,
    [switch]$CheckOnly
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# A running Minecraft keeps the mod JAR open. Replacing the file under it leaves
# the client reading classes and resources through the ZIP index it built at
# startup: later lookups fail with ClassNotFoundException/NoClassDefFoundError
# and messages like "Missing bundled simulation resource", and the integrated
# server can crash while the world is closing. Builds are forbidden while the
# game is running (agent_build.py, build-mod.bat and gradlew.bat refuse to
# start via assert-game-closed.ps1); this check remains the last line of
# defence against copying the JAR into a running instance.

$clientPattern = 'net\.minecraft\.client\.main\.Main|bootstraplauncher|org\.prismlauncher\.EntryPoint'

function Assert-JarNotHeld {
    param([string]$Path)
    if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) { return }
    try {
        $handle = [IO.File]::Open($Path, [IO.FileMode]::Open, [IO.FileAccess]::ReadWrite, [IO.FileShare]::None)
        $handle.Dispose()
    } catch {
        throw (("Файл {0} занят другим процессом — вероятно, запущена игра. " +
            "Закройте игру и повторите сборку.") -f [IO.Path]::GetFileName($Path))
    }
}

# Forge loads mod bytecode with SRG member names (f_/m_), while the JAR produced by
# the `jar` task still carries official Mojang names until `reobfJar` rewrites it.
# A JAR captured before or instead of that rewrite keeps loading its classes but
# fails on the first vanilla member lookup (NoSuchFieldError: CREATIVE_MODE_TAB,
# M_* methods and so on). Deploy only bytecode that really is reobfuscated.
function Test-JarReobfuscated {
    param([Parameter(Mandatory = $true)][string]$Path)
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($Path)
    try {
        $entry = $zip.GetEntry('com/raidpack/ExampleMod.class')
        if ($null -eq $entry) { return $false }
        $stream = $entry.Open()
        try {
            $buffer = New-Object IO.MemoryStream
            $stream.CopyTo($buffer)
        } finally {
            $stream.Dispose()
        }
        $text = [Text.Encoding]::ASCII.GetString($buffer.ToArray())
        return [regex]::IsMatch($text, '[fm]_\d{3,}_')
    } finally {
        $zip.Dispose()
    }
}

if (-not $InstancePath) {
    $InstancePath = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
    if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace([string]$InstancePath)) {
        throw 'Не удалось определить путь к Prism instance.'
    }
}

$instance = [IO.Path]::GetFullPath([string]$InstancePath).TrimEnd('\', '/')
$modsPath = Join-Path $instance 'minecraft\mods'

$clients = @(Get-CimInstance Win32_Process -Filter "Name = 'javaw.exe' OR Name = 'java.exe'")
$forThisInstance = @()
$unknown = @()
foreach ($client in $clients) {
    if ([string]::IsNullOrWhiteSpace([string]$client.CommandLine)) { $unknown += $client; continue }
    if ([string]$client.CommandLine -notmatch $clientPattern) { continue }
    $command = ([string]$client.CommandLine).Replace('/', '\')
    if ($command.IndexOf($instance, [StringComparison]::OrdinalIgnoreCase) -ge 0) { $forThisInstance += $client }
}

if ($unknown.Count -gt 0) {
    throw (("Не удалось проверить командную строку запущенного Java-процесса (PID {0}). " +
        "Сборка отменена: закройте игру, чтобы исключить замену JAR под работающим клиентом.") -f (@($unknown | ForEach-Object { $_.ProcessId }) -join ', '))
}

if ($forThisInstance.Count -gt 0) {
    $details = @($forThisInstance | ForEach-Object { "PID $($_.ProcessId) с $($_.CreationDate)" }) -join ', '
    throw (("Игра запущена ({0}). Сборка и обновление JAR запрещены: клиент держит файл открытым, " +
        "и после подмены читает классы и ресурсы по прежней таблице ZIP — это даёт " +
        "ClassNotFoundException/NoClassDefFoundError и ошибки вида 'Missing bundled ... resource', " +
        "вплоть до падения мира при выходе. Закройте игру и повторите сборку.") -f $details)
}

if (Test-Path -LiteralPath $modsPath -PathType Container) {
    foreach ($installed in @(Get-ChildItem -LiteralPath $modsPath -Filter 'raidpack*.jar' -File -ErrorAction SilentlyContinue)) {
        Assert-JarNotHeld $installed.FullName
    }
}

if ($CheckOnly) {
    Write-Output "Игра не запущена ($instance): обновление instance разрешено."
    return
}

# Pre-rename builds shipped as examplemod-*.jar. Leaving one in place makes
# Forge load two copies of the mod, so it is removed before the new JAR lands.
if (Test-Path -LiteralPath $modsPath -PathType Container) {
    foreach ($legacy in @(Get-ChildItem -LiteralPath $modsPath -Filter 'examplemod*.jar' -File -ErrorAction SilentlyContinue)) {
        Assert-JarNotHeld $legacy.FullName
        Remove-Item -LiteralPath $legacy.FullName -Force
        Write-Output ("Removed pre-rename mod JAR: {0}" -f $legacy.Name)
    }
}
$buildRoot = if ($BuildDirectory) { [IO.Path]::GetFullPath($BuildDirectory) } else {
    Join-Path (Split-Path -Parent $PSScriptRoot) 'build'
}
$sourceDir = Join-Path $buildRoot 'libs'
$built = @(Get-ChildItem -LiteralPath $sourceDir -Filter '*.jar' -File -ErrorAction SilentlyContinue)
if ($built.Count -eq 0) {
    throw "Собранный JAR не найден: $sourceDir"
}

if (-not (Test-Path -LiteralPath $modsPath -PathType Container)) {
    New-Item -ItemType Directory -Path $modsPath -Force | Out-Null
}

foreach ($jar in $built) {
    if (-not (Test-JarReobfuscated $jar.FullName)) {
        throw (("JAR {0} не реобфусцирован: в его классах остались official-имена Minecraft. " +
            "Forge загружает мод с SRG-именами, поэтому такой JAR падает при первом обращении " +
            "к ванильному члену (NoSuchFieldError: CREATIVE_MODE_TAB и подобные). " +
            "Это промежуточный dev-артефакт build/libs без результата reobfJar — обычно он " +
            "появляется, когда две сборки пишут в один каталог build, или когда JAR скопирован " +
            "посреди сборки. Пересоберите мод в одиночку: _dev\build-mod.bat либо " +
            "_dev\gradlew.bat build, затем повторите установку.") -f $jar.Name)
    }
    $target = Join-Path $modsPath $jar.Name
    Assert-JarNotHeld $target
    Copy-Item -LiteralPath $jar.FullName -Destination $target -Force
    $sourceHash = (Get-FileHash -LiteralPath $jar.FullName -Algorithm SHA256).Hash
    $targetHash = (Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash
    if ($sourceHash -ne $targetHash) {
        throw "Копия $($jar.Name) не совпадает с собранным JAR по SHA-256."
    }
    Write-Output ("Мод обновлён: {0} ({1:n1} МБ, SRG-байткод), SHA-256 {2}" -f $jar.Name, ($jar.Length / 1MB), $sourceHash)
}
