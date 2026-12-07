[CmdletBinding()]
param(
    [ValidateSet('Start', 'Stop', 'Status', 'RenderFocus', 'RefreshMarkers')]
    [string]$Action = 'Start',
    [string]$MapId,
    [switch]$OpenBrowser,
    [switch]$ForceRender
)

$ErrorActionPreference = 'Stop'
$localDirectory = Join-Path $PSScriptRoot '.local'
$stateFile = Join-Path $localDirectory 'process.json'
$distribution = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'distribution.json') -Raw | ConvertFrom-Json
$jar = Join-Path $localDirectory $distribution.bluemap.file
$javaExecutable = Join-Path (Join-Path $localDirectory ('java/' + $distribution.java.directory)) 'bin/java.exe'
$setupFile = Join-Path $localDirectory 'setup.json'
if (-not (Test-Path -LiteralPath $setupFile)) {
    if ($Action -ne 'Start') { throw 'Run setup-bluemap.ps1 first.' }
    & (Join-Path $PSScriptRoot 'setup-bluemap.ps1')
}
$setup = Get-Content -LiteralPath $setupFile -Raw | ConvertFrom-Json
$running = $null
if (Test-Path -LiteralPath $stateFile) {
    $state = Get-Content -LiteralPath $stateFile -Raw | ConvertFrom-Json
    $candidate = Get-CimInstance Win32_Process -Filter "ProcessId = $($state.processId)" -ErrorAction SilentlyContinue
    if ($candidate -and $candidate.ExecutablePath -eq $javaExecutable -and $candidate.CommandLine.Contains($jar)) {
        $running = $candidate
    }
}

if ($Action -eq 'Status') {
    if ($running) {
        Write-Host "BlueMap is running (PID $($running.ProcessId)): $($setup.url)"
        Get-Content -LiteralPath (Join-Path $localDirectory 'service.log') -Tail 12 -ErrorAction SilentlyContinue
    } else { Write-Host 'BlueMap is stopped.' }
    return
}
if ($Action -eq 'Stop') {
    if ($running) { Stop-Process -Id $running.ProcessId; Write-Host 'BlueMap stopped.' }
    if (Test-Path -LiteralPath $stateFile) { Remove-Item -LiteralPath $stateFile }
    return
}
if ($Action -in @('Start', 'RenderFocus', 'RefreshMarkers')) {
    & node (Join-Path $PSScriptRoot 'update-markers.mjs') $localDirectory
    if ($LASTEXITCODE -ne 0) { throw 'Static anomaly marker update failed.' }
    $setup = Get-Content -LiteralPath $setupFile -Raw -Encoding UTF8 | ConvertFrom-Json
}
$raidMapIds = $setup.maps -join ','
if ($MapId) {
    if ($MapId -notin $setup.maps) { throw "Unknown BlueMap map: $MapId" }
    $raidMapIds = $MapId
}
function Export-BlueMapMarkers {
    # This CLI operation writes only marker files; no terrain render or game launch.
    Push-Location $localDirectory
    try {
        & $javaExecutable '-Xmx4G' '-jar' $jar '-c' 'config' '-m' $raidMapIds '--markers' '-s'
        if ($LASTEXITCODE -ne 0) { throw "BlueMap marker export failed (exit $LASTEXITCODE)." }
    } finally { Pop-Location }
}
if ($Action -eq 'RefreshMarkers') {
    Export-BlueMapMarkers
    return
}
if ($Action -eq 'RenderFocus') {
    if ($running) { throw 'Stop BlueMap before running the initial focused render.' }
    Push-Location $localDirectory
    try {
        & $javaExecutable '-Xmx4G' '-jar' $jar '-c' 'config' '-v' '1.20.1' '-n' $setup.mods '-m' $raidMapIds '-r' '-g' '-s' '--markers'
        if ($LASTEXITCODE -ne 0) { throw "BlueMap render failed (exit $LASTEXITCODE)." }
    } finally { Pop-Location }
    return
}
if (-not $running) {
    $listener = Get-NetTCPConnection -State Listen -LocalPort 8100 -ErrorAction SilentlyContinue
    if ($listener) { throw "Port 8100 is already in use by PID $($listener.OwningProcess)." }
    $arguments = @('-Xmx4G', '-jar', ('"' + $jar + '"'), '-c', 'config', '-v', '1.20.1', '-n', ('"' + $setup.mods + '"'), '-m', $raidMapIds, '-r', '-u', '-w', '-g', '-s', '--markers')
    if ($ForceRender) { $arguments += '-f' }
    $process = Start-Process -FilePath $javaExecutable -ArgumentList $arguments -WorkingDirectory $localDirectory -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $localDirectory 'service.log') -RedirectStandardError (Join-Path $localDirectory 'service-errors.log')
    @{ processId = $process.Id; startedAt = [DateTime]::UtcNow.ToString('o') } | ConvertTo-Json | Set-Content -LiteralPath $stateFile -Encoding UTF8
    Write-Host "BlueMap started (PID $($process.Id)). Only the configured raid areas are rendered and watched."
} else {
    Export-BlueMapMarkers
    Write-Host 'BlueMap is already running. Markers refreshed.'
}
if ($OpenBrowser) {
    $ready = $false
    $deadline = [DateTime]::UtcNow.AddSeconds(45)
    do {
        try {
            $response = Invoke-WebRequest -Uri ($setup.url + 'settings.json') -UseBasicParsing -TimeoutSec 2
            $ready = $response.StatusCode -eq 200
        } catch { Start-Sleep -Milliseconds 500 }
    } while (-not $ready -and [DateTime]::UtcNow -lt $deadline)
    if ($ready) { Start-Process $setup.url }
    else { Write-Warning 'The viewer is still starting. Open the URL below in a moment.' }
}
Write-Host $setup.url
