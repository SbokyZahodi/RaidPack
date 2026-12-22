Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# Shared guard: builds and instance updates are forbidden while the game is
# running. Exit codes: 0 = game closed, 1 = game running, 2 = state unknown
# (a Java process could not be inspected or the process list failed).
$clientPattern = 'net\.minecraft\.client\.main\.Main|bootstraplauncher|org\.prismlauncher\.EntryPoint'

try {
    $java = @(Get-CimInstance Win32_Process -Filter "Name = 'javaw.exe' OR Name = 'java.exe'")
} catch {
    Write-Output ("Не удалось проверить запущенные Java-процессы: {0}. Сборка запрещена, пока состояние игры неизвестно." -f $_.Exception.Message)
    exit 2
}

$games = @()
$unknown = @()
foreach ($process in $java) {
    if ([string]::IsNullOrWhiteSpace([string]$process.CommandLine)) {
        $unknown += $process
        continue
    }
    if ([string]$process.CommandLine -match $clientPattern) {
        $games += $process
    }
}

if ($games.Count -gt 0) {
    $details = @($games | ForEach-Object { "PID $($_.ProcessId)" }) -join ', '
    Write-Output ("Сборка запрещена: игра запущена ({0}). Закройте игру и повторите." -f $details)
    exit 1
}
if ($unknown.Count -gt 0) {
    $details = @($unknown | ForEach-Object { "PID $($_.ProcessId)" }) -join ', '
    Write-Output ("Не удалось проверить командную строку Java-процесса ({0}). Сборка отменена: закройте игру и повторите." -f $details)
    exit 2
}
exit 0
