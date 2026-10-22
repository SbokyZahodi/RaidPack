Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# Real plastic-container opening/closing, CC0; provenance is kept alongside the source.
$taskRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$taskSource = Join-Path $taskRoot '_dev\assets-source\audio\medical\plastic-container-522722.mp3'
$taskOutput = Join-Path $taskRoot 'mods\07-project-y-medical\src\main\resources\assets\examplemod\sounds\medical'
if (-not (Test-Path -LiteralPath $taskSource)) { throw "Missing source recording: $taskSource" }
New-Item -ItemType Directory -Path $taskOutput -Force | Out-Null

$taskCues = @(
    @{ Name = 'medkit_open'; Start = '0.175'; Duration = '0.36'; Gain = '0dB'; FadeOut = '0.28' },
    @{ Name = 'medkit_close'; Start = '1.765'; Duration = '0.28'; Gain = '-4dB'; FadeOut = '0.22' }
)
foreach ($taskCue in $taskCues) {
    # Keep the recorded pitch and lid movement; only trim, filter rumble/hiss,
    # match peak levels and fade the edges. Do not layer synthetic latch clicks.
    $taskFilter = "highpass=f=100,lowpass=f=10000,volume=$($taskCue.Gain),afade=t=in:d=0.004,afade=t=out:st=$($taskCue.FadeOut):d=0.06"
    & ffmpeg -hide_banner -loglevel error -y -ss $taskCue.Start -t $taskCue.Duration -i $taskSource `
        -af $taskFilter -ar 44100 -ac 1 -c:a libvorbis -q:a 5 `
        (Join-Path $taskOutput ($taskCue.Name + '.ogg'))
    if ($LASTEXITCODE -ne 0) { throw "Audio conversion failed: $($taskCue.Name)" }
}
Write-Output 'Medkit foley imported: recorded plastic-container opening and closing.'
