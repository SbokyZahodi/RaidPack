[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$localDirectory = Join-Path $PSScriptRoot '.local'
$distribution = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'distribution.json') -Raw | ConvertFrom-Json
New-Item -ItemType Directory -Path $localDirectory -Force | Out-Null

function Get-VerifiedDownload($Package, $Destination) {
    if (Test-Path -LiteralPath $Destination) {
        if ((Get-FileHash -LiteralPath $Destination -Algorithm SHA256).Hash.ToLowerInvariant() -eq $Package.sha256) { return }
        throw "Checksum mismatch for existing download: $Destination"
    }
    $partial = "$Destination.partial"
    try {
        Write-Host "Downloading $($Package.file)..."
        Invoke-WebRequest -Uri $Package.url -OutFile $partial -UseBasicParsing
        if ((Get-FileHash -LiteralPath $partial -Algorithm SHA256).Hash.ToLowerInvariant() -ne $Package.sha256) {
            throw "Checksum mismatch: $($Package.file)"
        }
        Move-Item -LiteralPath $partial -Destination $Destination
    } finally {
        if (Test-Path -LiteralPath $partial) { Remove-Item -LiteralPath $partial }
    }
}

Get-VerifiedDownload $distribution.bluemap (Join-Path $localDirectory $distribution.bluemap.file)
$javaDirectory = Join-Path $localDirectory 'java'
$javaExecutable = Join-Path (Join-Path $javaDirectory $distribution.java.directory) 'bin/java.exe'
if (-not (Test-Path -LiteralPath $javaExecutable)) {
    $archive = Join-Path $localDirectory $distribution.java.file
    Get-VerifiedDownload $distribution.java $archive
    try {
        Expand-Archive -LiteralPath $archive -DestinationPath $javaDirectory -Force
    } finally {
        if (Test-Path -LiteralPath $archive) { Remove-Item -LiteralPath $archive }
    }
}
if (-not (Test-Path -LiteralPath $javaExecutable)) { throw 'Portable Java was not installed.' }

$instanceDirectory = Join-Path $env:APPDATA 'PrismLauncher/instances/Project Y - TaCZ'
if ($env:RAIDPACK_PRISM_INSTANCE) { $instanceDirectory = $env:RAIDPACK_PRISM_INSTANCE } elseif ($env:PROJECT_Y_PRISM_INSTANCE) { $instanceDirectory = $env:PROJECT_Y_PRISM_INSTANCE }
$projectDirectory = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
& node (Join-Path $PSScriptRoot 'configure.mjs') $localDirectory $instanceDirectory $projectDirectory
if ($LASTEXITCODE -ne 0) { throw 'BlueMap configuration failed.' }
& (Join-Path $PSScriptRoot 'build-framedblocks.ps1')
$shell = New-Object -ComObject WScript.Shell
$shortcut = $shell.CreateShortcut((Join-Path $projectDirectory 'STALCRAFT Zone - BlueMap.lnk'))
$shortcut.TargetPath = Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe'
$shortcut.Arguments = '-NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File "' + (Join-Path $PSScriptRoot 'bluemap.ps1') + '" -Action Start -OpenBrowser'
$shortcut.WorkingDirectory = $projectDirectory
$shortcut.Description = 'Local 3D viewer for projecty-world'
$shortcut.Save()
Write-Host 'BlueMap is configured. Use start-bluemap.bat to open the viewer.'
