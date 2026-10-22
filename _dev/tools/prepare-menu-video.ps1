param([Parameter(Mandatory = $true)][string]$SourcePath)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$culture = [Globalization.CultureInfo]::InvariantCulture
$sourceFile = Get-Item -LiteralPath $SourcePath
$metadata = (& ffprobe -v error -show_entries format=duration:stream=codec_type,width,height,r_frame_rate -of json $sourceFile.FullName) | ConvertFrom-Json
if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect the source video.' }
if (-not @($metadata.streams | Where-Object codec_type -eq 'audio').Count) { throw 'This preparation recipe expects a source soundtrack.' }
$video = @($metadata.streams | Where-Object codec_type -eq 'video')[0]
$rate = $video.r_frame_rate.Split('/')
$fps = [double]::Parse($rate[0], $culture) / [double]::Parse($rate[1], $culture)
if ($fps -lt 1 -or $fps -gt 240 -or $video.width -gt 3840 -or $video.height -gt 2160) { throw 'Unsupported source video dimensions or frame rate.' }
$timing = (& ffprobe -v error -select_streams v:0 -show_frames -show_entries frame=best_effort_timestamp_time -of json $sourceFile.FullName) | ConvertFrom-Json
if ($LASTEXITCODE -ne 0) { throw 'Cannot read source frame timestamps.' }
$firstTime = [double]::Parse($timing.frames[0].best_effort_timestamp_time, $culture)
$timestamps = @($timing.frames | ForEach-Object {
    [long][Math]::Round(([double]::Parse($_.best_effort_timestamp_time, $culture) - $firstTime) * 1000000000)
})
$durationNanos = [long][Math]::Round([double]::Parse($metadata.format.duration, $culture) * 1000000000)
if ($durationNanos -le $timestamps[-1] -or $durationNanos -gt 60000000000) { throw 'Expected a complete video up to 60 seconds.' }
$resources = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../mods/01-project-y-core/src/main/resources/assets/examplemod'))
$videoDirectory = Join-Path $resources 'video'
$soundDirectory = Join-Path $resources 'sounds/menu'
New-Item -ItemType Directory -Path $videoDirectory, $soundDirectory -Force | Out-Null
$videoPath = Join-Path $videoDirectory 'title_rain.mp4'
$audioPath = Join-Path $soundDirectory 'title_rain.ogg'
# Preserve every original video byte. No scaling, FPS filter, fade, trimming or video encoding.
Copy-Item -LiteralPath $sourceFile.FullName -Destination $videoPath -Force
$audioLength = [long][Math]::Round($durationNanos / 1000000000.0 * 48000)
$audioFilter = "aresample=48000,asetpts=N/SR/TB,apad=whole_len=$audioLength,atrim=end_sample=$audioLength"
& ffmpeg -hide_banner -loglevel warning -y -i $sourceFile.FullName -map 0:a:0 -vn -af $audioFilter -c:a libvorbis -q:a 8 $audioPath
if ($LASTEXITCODE -ne 0) { throw 'Cannot prepare the menu soundtrack.' }
$sourceHash = (Get-FileHash -LiteralPath $sourceFile.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
if ((Get-FileHash -LiteralPath $videoPath -Algorithm SHA256).Hash.ToLowerInvariant() -ne $sourceHash) { throw 'Video copy differs from the source.' }
$index = [ordered]@{
    format = 2; width = [int]$video.width; height = [int]$video.height
    fpsNumerator = [int]$rate[0]; fpsDenominator = [int]$rate[1]
    durationNanos = $durationNanos; frameTimesNanos = $timestamps
    bytes = $sourceFile.Length; sha256 = $sourceHash
}
[IO.File]::WriteAllText((Join-Path $videoDirectory 'title_rain.json'), ($index | ConvertTo-Json -Depth 5 -Compress), [Text.UTF8Encoding]::new($false))
Write-Output ("Prepared original MP4: {0} frames, {1}x{2} at {3} FPS; SHA-256 verified." -f $timestamps.Count, $video.width, $video.height, $fps)
Get-Item -LiteralPath $videoPath, $audioPath | Select-Object Name, Length
