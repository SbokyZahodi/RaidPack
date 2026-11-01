param(
    [string]$Jdk = "$env:ProgramFiles\Java\jdk-17",
    [string]$Bootstrap
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$launcherRoot = [IO.Path]::GetFullPath($PSScriptRoot)
$projectRoot = Split-Path -Parent $launcherRoot
& (Join-Path $projectRoot '_dev\gradlew.bat') -p $launcherRoot build installDist prepareElectron electronAssets "-Dorg.gradle.java.home=$Jdk" --console=plain
if ($LASTEXITCODE -ne 0) { throw 'Launcher core build failed.' }
& (Join-Path $launcherRoot 'electron\scripts\icon.ps1') -Output (Join-Path $launcherRoot 'electron\renderer\assets\app.ico')
if ($Bootstrap) {
    $publisherConfig = [IO.Path]::GetFullPath($Bootstrap)
    $config = Get-Content -LiteralPath $publisherConfig -Raw | ConvertFrom-Json
    if (-not $config.PSObject.Properties['channels'] -or -not $config.PSObject.Properties['publicKey']) { throw 'Invalid bootstrap configuration.' }
    Copy-Item -LiteralPath $publisherConfig -Destination (Join-Path $launcherRoot 'electron\backend\bootstrap.json')
}
Push-Location (Join-Path $launcherRoot 'electron')
try {
    & npm.cmd ci --no-audit --no-fund
    if ($LASTEXITCODE -ne 0) { throw 'Electron dependency installation failed.' }
    & npm.cmd test
    if ($LASTEXITCODE -ne 0) { throw 'Electron transport checks failed.' }
    if (-not $Bootstrap) {
        & npm.cmd run test:core
        if ($LASTEXITCODE -ne 0) { throw 'Bundled core pipe check failed.' }
    }
    & npm.cmd run package
    if ($LASTEXITCODE -ne 0) { throw 'Electron packaging failed.' }
} finally { Pop-Location }
$outputRoot = Join-Path $launcherRoot 'build\electron'
$appImage = Join-Path $outputRoot 'Project Y Launcher-win32-x64'
if (-not $Bootstrap) {
    & node.exe (Join-Path $launcherRoot 'electron\scripts\check-core.mjs') (Join-Path $appImage 'resources\backend')
    if ($LASTEXITCODE -ne 0) { throw 'Packaged backend check failed.' }
}
$zipPath = Join-Path $outputRoot 'ProjectYLauncher-0.2.0-windows-x64.zip'
if (Test-Path -LiteralPath $zipPath) { [IO.File]::Delete($zipPath) }
Add-Type -AssemblyName System.IO.Compression.FileSystem
[IO.Compression.ZipFile]::CreateFromDirectory($appImage, $zipPath, [IO.Compression.CompressionLevel]::Optimal, $true)
Write-Host "Electron application: $appImage\Project Y Launcher.exe"
Write-Host "Download bundle: $zipPath"
Get-FileHash -LiteralPath $zipPath -Algorithm SHA256
