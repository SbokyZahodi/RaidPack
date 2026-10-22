param([Parameter(Mandatory = $true)][string]$InstancePath)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$gameProcesses = @(Get-CimInstance Win32_Process -Filter "Name = 'javaw.exe' OR Name = 'java.exe'" | Where-Object {
    $_.CommandLine -match 'net\.minecraft\.client\.main\.Main|org\.prismlauncher\.EntryPoint|cpw\.mods\.bootstraplauncher\.BootstrapLauncher'
})
if ($gameProcesses.Count -gt 0) { throw 'Close Minecraft before installing the menu video runtime.' }
# Windows PowerShell may return every matching executable on PATH. Persist one executable, never an array joined with spaces.
$ffmpeg = Get-Command ffmpeg -CommandType Application -ErrorAction Stop | Select-Object -First 1
$decoderPath = [string]$ffmpeg.Source
if (-not [IO.File]::Exists($decoderPath)) { throw 'Resolved FFmpeg executable does not exist.' }
& $decoderPath -version | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Resolved FFmpeg executable cannot start.' }
$resources = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../mods/01-project-y-core/src/main/resources/assets/examplemod/video'))
$index = Get-Content -LiteralPath (Join-Path $resources 'title_rain.json') -Raw | ConvertFrom-Json
$sourceVideo = Join-Path $resources 'title_rain.mp4'
if ((Get-FileHash -LiteralPath $sourceVideo -Algorithm SHA256).Hash.ToLowerInvariant() -ne $index.sha256) { throw 'Menu video source checksum mismatch.' }
$minecraftPath = Join-Path $InstancePath 'minecraft'
if (-not (Test-Path -LiteralPath $minecraftPath -PathType Container)) { throw 'Minecraft instance folder does not exist.' }
$runtimePath = Join-Path $minecraftPath 'projecty/menu'
New-Item -ItemType Directory -Path $runtimePath -Force | Out-Null
$runtimeVideo = Join-Path $runtimePath 'title_rain.mp4'
Copy-Item -LiteralPath $sourceVideo -Destination $runtimeVideo -Force
if ((Get-FileHash -LiteralPath $runtimeVideo -Algorithm SHA256).Hash.ToLowerInvariant() -ne $index.sha256) { throw 'Installed menu video checksum mismatch.' }
$locator = Join-Path $runtimePath 'ffmpeg-path.txt'
[IO.File]::WriteAllText($locator, $decoderPath, [Text.UTF8Encoding]::new($false))
$installedDecoderPath = [IO.File]::ReadAllText($locator)
if ($installedDecoderPath -ne $decoderPath -or -not [IO.File]::Exists($installedDecoderPath)) { throw 'Installed FFmpeg locator must contain one existing executable path.' }
Write-Output 'Original menu MP4 installed and SHA-256 verified; local FFmpeg decoder configured.'
