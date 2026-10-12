Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# Source recordings and their CC0 provenance are kept under assets-source.
# Rebuild the three short mono cues without touching any Minecraft audio.
$taskRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$taskSources = Join-Path $taskRoot '_dev\assets-source\audio\medical'
$taskOutput = Join-Path $taskRoot 'mods\07-project-y-medical\src\main\resources\assets\examplemod\sounds\medical'
New-Item -ItemType Directory -Path $taskOutput -Force | Out-Null
$taskCues = @(
    @{ Source = 'blister-430299.mp3'; Name = 'tablets_handle'; Start = '0.22'; Duration = '0.57' },
    @{ Source = 'blister-430299.mp3'; Name = 'tablets_pop'; Start = '0.94'; Duration = '0.23' },
    @{ Source = 'swallow-368711.mp3'; Name = 'tablets_swallow'; Start = '0.23'; Duration = '0.47' }
)
foreach ($taskCue in $taskCues) {
    $taskInput = Join-Path $taskSources $taskCue.Source
    if (-not (Test-Path -LiteralPath $taskInput)) { throw "Missing source recording: $taskInput" }
    $taskFadeOut = ([double]::Parse($taskCue.Duration, [Globalization.CultureInfo]::InvariantCulture) - 0.025).ToString('0.000', [Globalization.CultureInfo]::InvariantCulture)
    $taskFilters = "highpass=f=100,lowpass=f=9500,loudnorm=I=-24:TP=-9:LRA=7,afade=t=in:d=0.008,afade=t=out:st=${taskFadeOut}:d=0.025"
    & ffmpeg -hide_banner -loglevel error -y -ss $taskCue.Start -t $taskCue.Duration -i $taskInput `
        -af $taskFilters -ar 44100 -ac 1 -c:a libvorbis -q:a 5 (Join-Path $taskOutput ($taskCue.Name + '.ogg'))
    if ($LASTEXITCODE -ne 0) { throw "Audio conversion failed: $($taskCue.Name)" }
}
Write-Output 'Caffeine foley imported: handling, foil pop, swallow.'
