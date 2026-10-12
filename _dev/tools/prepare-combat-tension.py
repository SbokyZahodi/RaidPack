"""Rebuild the Zone combat-tension beds from the user's Audio Expansion pack.

Python 3 + ffmpeg. The dark drone selection becomes short looping beds: the
loop seam is crossfaded so the bed can sit under the ambient music while the
danger meter is high. Conventions match prepare_blowout_audio.py.
"""
import array
import json
import math
from pathlib import Path
import shutil
import subprocess

RATE = 44100
HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
SOURCES = ROOT / "_dev/assets-source/audio/combat/tension"
SOURCES_JSON = ROOT / "_dev/assets-source/audio/combat/tension-sources.json"
OUTPUT = ROOT / "mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/zone"


def run(command, data=None):
    return subprocess.run(command, input=data, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, check=True).stdout


def main():
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise SystemExit("ffmpeg is required")
    manifest = json.loads(SOURCES_JSON.read_text(encoding="utf-8"))
    OUTPUT.mkdir(parents=True, exist_ok=True)
    for clip in manifest["clips"]:
        samples = array.array("f")
        samples.frombytes(run([ffmpeg, "-v", "error", "-i", str(SOURCES / f"{clip['source_file']}.ogg"),
                               "-af", "asetpts=PTS-STARTPTS,highpass=f=35,lowpass=f=6500",
                               "-ac", "1", "-ar", str(RATE), "-f", "f32le", "pipe:1"]))
        overlap = int(RATE * clip["crossfade"])
        tail = len(samples) - overlap
        result = samples[overlap:tail]
        for index in range(overlap):
            blend = index / (overlap - 1)
            result.append(samples[tail + index] * (1 - blend) + samples[index] * blend)
        samples = result
        rms = math.sqrt(sum(value * value for value in samples) / max(1, len(samples)))
        peak = max(abs(value) for value in samples)
        if rms < 0.0001:
            raise ValueError(f"Silent recording: {clip['source_file']}")
        gain = min(0.11 / rms, 0.65 / peak)
        encoded = array.array("f", (value * gain for value in samples))
        target = OUTPUT / f"{clip['name']}.ogg"
        run([ffmpeg, "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE), "-ac", "1",
             "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "5", "-map_metadata", "-1", str(target)],
            encoded.tobytes())
        decoded = array.array("f")
        decoded.frombytes(run([ffmpeg, "-v", "error", "-i", str(target), "-f", "f32le", "pipe:1"]))
        if not all(math.isfinite(value) for value in decoded) or max(abs(value) for value in decoded) >= 0.95:
            raise ValueError(f"Invalid/clipping output: {target.name}")
        print(f"{target.name}: {len(decoded)/RATE:.2f}s loop, peak {max(abs(v) for v in decoded):.3f}")


if __name__ == "__main__":
    main()
