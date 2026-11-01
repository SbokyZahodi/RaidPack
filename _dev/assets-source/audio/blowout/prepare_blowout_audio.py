"""Rebuild phase audio from the user's Audio Expansion pack. No temporary PCM files.

Python 3 + ffmpeg. Exact archive paths and processing recipes are in sources.json.
Loop beds overlap their head and tail by one second to remove seam clicks.
"""
import argparse
import array
import json
import math
from pathlib import Path
import shutil
import subprocess

RATE = 44100
HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
OUTPUT = ROOT / "mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/blowout"


def run(command, data=None):
    return subprocess.run(command, input=data, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, check=True).stdout


def decode(ffmpeg, source, start, duration, highpass, lowpass):
    samples = array.array("f")
    samples.frombytes(run([ffmpeg, "-v", "error", "-i", str(HERE / "sources" / source),
                          "-af", f"atrim=start={start}:duration={duration},"
                          f"asetpts=PTS-STARTPTS,highpass=f={highpass},lowpass=f={lowpass}",
                          "-ac", "1", "-ar", str(RATE), "-f", "f32le", "pipe:1"]))
    return samples


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("clips", nargs="*", help="Only rebuild these clip names; default: all")
    selected = parser.parse_args().clips
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise SystemExit("ffmpeg is required")
    manifest = json.loads((HERE / "sources.json").read_text(encoding="utf-8"))
    unknown = set(selected) - {clip["name"] for clip in manifest["clips"]}
    if unknown:
        parser.error(f"Unknown clips: {', '.join(sorted(unknown))}")
    OUTPUT.mkdir(parents=True, exist_ok=True)
    for clip in manifest["clips"]:
        if selected and clip["name"] not in selected:
            continue
        samples = decode(ffmpeg, clip["source"], clip["start"], clip["duration"],
                         clip.get("highpass", 35), clip["lowpass"])
        for layer in clip.get("layers", []):
            # A layer is placed inside the bed: "offset" is its start time on the
            # timeline, "start" stays a read position in the source recording.
            length = int(RATE * layer.get("duration", clip["duration"]))
            offset = int(RATE * layer.get("offset", 0.0))
            overlay = decode(ffmpeg, layer["source"], layer["start"], length / RATE,
                             layer.get("highpass", 35), layer["lowpass"])
            if len(overlay) != length:
                raise ValueError(f"Layer duration mismatch: {layer['source']}")
            if offset < 0 or offset + length > len(samples):
                raise ValueError(f"Layer outside the bed: {layer['source']}")
            fade_in = int(RATE * layer.get("fade_in", 0.0))
            fade_out = int(RATE * layer.get("fade_out", 0.0))
            for index, value in enumerate(overlay):
                fade = 1.0
                if fade_in > 0:
                    fade = min(fade, index / fade_in)
                if fade_out > 0:
                    fade = min(fade, (length - 1 - index) / fade_out)
                samples[offset + index] += value * layer["gain"] * max(0.0, fade)
        if clip.get("filters"):
            filtered = array.array("f")
            filtered.frombytes(run([ffmpeg, "-v", "error", "-f", "f32le", "-ar", str(RATE),
                                    "-ac", "1", "-i", "pipe:0", "-af", clip["filters"],
                                    "-f", "f32le", "pipe:1"], samples.tobytes()))
            samples = filtered
        if clip.get("loop"):
            overlap = RATE
            # Start at t=1s. Crossfade the final second into the first second,
            # then wrap to t=1s again. The splice preserves the source continuity.
            tail = len(samples) - overlap
            result = samples[overlap:tail]
            for index in range(overlap):
                blend = index / (overlap - 1)
                result.append(samples[tail + index] * (1 - blend) + samples[index] * blend)
            samples = result
        else:
            fade_in = int(RATE * clip.get("fade_in", 0.08))
            fade_out = int(RATE * clip.get("fade_out", 0.60))
            for index, value in enumerate(samples):
                fade = min(1.0, index / max(1, fade_in), (len(samples) - 1 - index) / max(1, fade_out))
                samples[index] = value * max(0.0, fade)
        rms = math.sqrt(sum(value * value for value in samples) / max(1, len(samples)))
        peak = max(abs(value) for value in samples)
        if rms < 0.0001:
            raise ValueError(f"Silent recording: {clip['source']}")
        gain = min(clip["rms"] / rms, clip.get("peak", 0.65) / peak)
        encoded = array.array("f", (value * gain for value in samples))
        target = OUTPUT / (clip["name"] + ".ogg")
        run([ffmpeg, "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE), "-ac", "1",
             "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "5", "-map_metadata", "-1", str(target)],
            encoded.tobytes())
        # Verify the encoded output, including Vorbis overshoot and finite samples.
        decoded = array.array("f")
        decoded.frombytes(run([ffmpeg, "-v", "error", "-i", str(target), "-f", "f32le", "pipe:1"]))
        if not all(math.isfinite(value) for value in decoded) or max(abs(value) for value in decoded) >= 0.95:
            raise ValueError(f"Invalid/clipping output: {target.name}")
        decoded_rms = math.sqrt(sum(value * value for value in decoded) / len(decoded))
        print(f"{target.name}: {len(decoded) / RATE:.2f}s, RMS {decoded_rms:.3f}, peak {max(abs(v) for v in decoded):.3f}")


if __name__ == "__main__":
    main()
