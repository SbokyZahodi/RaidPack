param(
    [string]$InstancePath,
    [switch]$CheckOnly
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# A running Minecraft keeps the mod JAR open. Replacing the file under it leaves
# the client reading classes and resources through the ZIP index it built at
# startup: later lookups fail with ClassNotFoundException/NoClassDefFoundError
# and messages like "Missing bundled simulation resource", and the integrated
# server can crash while the world is closing. Building is harmless, so the
# build itself stays available; only the copy into the instance is guarded.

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
        "Закройте игру, чтобы исключить замену JAR под работающим клиентом.") -f (@($unknown | ForEach-Object { $_.ProcessId }) -join ', '))
}

if ($forThisInstance.Count -gt 0) {
    $details = @($forThisInstance | ForEach-Object { "PID $($_.ProcessId) с $($_.CreationDate)" }) -join ', '
    throw (("Игра Project Y запущена ({0}). JAR мода обновлять нельзя: клиент держит файл открытым, " +
        "и после подмены читает классы и ресурсы по прежней таблице ZIP — это даёт " +
        "ClassNotFoundException/NoClassDefFoundError и ошибки вида 'Missing bundled ... resource', " +
        "вплоть до падения мира при выходе. Закройте игру и повторите сборку.") -f $details)
}

if (Test-Path -LiteralPath $modsPath -PathType Container) {
    foreach ($installed in @(Get-ChildItem -LiteralPath $modsPath -Filter 'examplemod*.jar' -File -ErrorAction SilentlyContinue)) {
        Assert-JarNotHeld $installed.FullName
    }
}

if ($CheckOnly) {
    Write-Output "Игра Project Y не запущена ($instance): обновление instance разрешено."
    return
}

$sourceDir = Join-Path (Split-Path -Parent $PSScriptRoot) 'build\libs'
$built = @(Get-ChildItem -LiteralPath $sourceDir -Filter '*.jar' -File -ErrorAction SilentlyContinue)
if ($built.Count -eq 0) {
    throw "Собранный JAR не найден: $sourceDir"
}

if (-not (Test-Path -LiteralPath $modsPath -PathType Container)) {
    New-Item -ItemType Directory -Path $modsPath -Force | Out-Null
}

foreach ($jar in $built) {
    $target = Join-Path $modsPath $jar.Name
    Assert-JarNotHeld $target
    Copy-Item -LiteralPath $jar.FullName -Destination $target -Force
    $sourceHash = (Get-FileHash -LiteralPath $jar.FullName -Algorithm SHA256).Hash
    $targetHash = (Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash
    if ($sourceHash -ne $targetHash) {
        throw "Копия $($jar.Name) не совпадает с собранным JAR по SHA-256."
    }
    Write-Output ("Мод обновлён: {0} ({1:n1} МБ), SHA-256 {2}" -f $jar.Name, ($jar.Length / 1MB), $sourceHash)
}
