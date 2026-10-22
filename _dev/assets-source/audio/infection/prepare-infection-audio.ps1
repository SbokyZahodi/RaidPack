$ErrorActionPreference = 'Stop'
$runtime = Join-Path $PSScriptRoot '../../../../mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/infection'
New-Item -ItemType Directory -Force $runtime | Out-Null
$clips = @(
    @('cough.ogg', 'cough_1.ogg', 0.35, 0.85),
    @('cough.ogg', 'cough_2.ogg', 2.59, 0.92),
    @('cough.ogg', 'cough_3.ogg', 6.23, 0.48),
    @('groans.wav', 'groan_1.ogg', 0.43, 1.65),
    @('groans.wav', 'groan_2.ogg', 17.36, 1.45),
    @('groans.wav', 'groan_3.ogg', 20.27, 1.90)
)
foreach ($clip in $clips) {
    $fadeOut = ([double]$clip[3] - 0.08).ToString([Globalization.CultureInfo]::InvariantCulture)
    & ffmpeg -y -v error -ss $clip[2] -t $clip[3] -i (Join-Path $PSScriptRoot "sources/$($clip[0])") `
        -af "highpass=f=90,lowpass=f=8500,afade=t=in:d=0.015,afade=t=out:st=${fadeOut}:d=0.08,loudnorm=I=-20:TP=-3:LRA=7" `
        -ac 1 -ar 44100 -c:a libvorbis -q:a 5 (Join-Path $runtime $clip[1])
    if ($LASTEXITCODE -ne 0) { throw "Audio conversion failed: $($clip[1])" }
}
