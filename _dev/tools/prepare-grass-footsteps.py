"""Prepare six grass footfalls from Fission9's CC0 hiking-boot recording.

Requires Python 3 and ffmpeg. The source recording, SHA-256 identifier and
cut recipe are retained under assets-source/audio/footsteps.
No game process is started and no temporary decoded files are written.
"""

import argparse
import array
import hashlib
import json
import math
from pathlib import Path
import subprocess


SAMPLE_RATE = 44100


def rms(samples):
    return math.sqrt(sum(x * x for x in samples) / len(samples))


def run_audio(command, data=None):
    result = subprocess.run(command, input=data, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    if result.returncode:
        raise RuntimeError(result.stderr.decode("utf-8", errors="replace"))
    return result.stdout


def decode_clip(ffmpeg, path, clip):
    start_sample = round(clip["start"] * SAMPLE_RATE)
    end_sample = start_sample + round(clip["duration"] * SAMPLE_RATE)
    # Keep the recording's boot contact and grass texture, with only light EQ.
    filters = (f"aresample={SAMPLE_RATE},atrim=start_sample={start_sample}:end_sample={end_sample},"
               f"asetpts=N/SR/TB,highpass=f=55,lowpass=f=8500:p=2,"
               f"afade=t=in:d=0.003,afade=t=out:st={clip['duration']-0.035:.3f}:d=0.035")
    samples = array.array("f", run_audio([
        ffmpeg, "-v", "error", "-i", str(path), "-af", filters,
        "-ar", str(SAMPLE_RATE), "-ac", "1", "-f", "f32le", "pipe:1",
    ]))
    if len(samples) != end_sample - start_sample:
        raise RuntimeError("Source recording does not cover the requested footfall")
    level = rms(samples)
    if level <= 0:
        raise RuntimeError("Silent footfall")
    gain = 10 ** (clip["rms_db"] / 20) / level
    # Use a linear ceiling to preserve the recorded transient.
    gain = min(gain, 10 ** (-20 / 20) / max(map(abs, samples)))
    return array.array("f", (x * gain for x in samples))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ffmpeg", default="ffmpeg")
    args = parser.parse_args()
    dev = Path(__file__).resolve().parents[1]
    sources = dev / "assets-source/audio/footsteps"
    recipe = json.loads((sources / "grass-sources.json").read_text(encoding="utf-8"))
    source = sources / recipe["source"]["file"]
    if hashlib.sha256(source.read_bytes()).hexdigest() != recipe["source"]["sha256"]:
        raise RuntimeError("Grass source SHA-256 mismatch")
    pack = dev / "assets-source/atmosphere/pack"
    output = pack / "assets/minecraft/sounds/project_y/step"
    output.mkdir(parents=True, exist_ok=True)
    for index, clip in enumerate(recipe["clips"], 1):
        samples = decode_clip(args.ffmpeg, source, clip)
        target = output / f"grass{index}.ogg"
        run_audio([args.ffmpeg, "-v", "error", "-y", "-f", "f32le", "-ar", str(SAMPLE_RATE),
                   "-ac", "1", "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "5", str(target)], samples.tobytes())
        # Check the actual encoded result, including Vorbis overshoot.
        decoded = array.array("f", run_audio([args.ffmpeg, "-v", "error", "-i", str(target),
                                               "-f", "f32le", "pipe:1"]))
        if not decoded or not all(math.isfinite(x) for x in decoded) or max(map(abs, decoded)) >= 1:
            raise RuntimeError(f"Invalid or clipped output: {target}")
        print(f"grass{index}: {len(decoded)/SAMPLE_RATE:.3f}s, mono, "
              f"RMS {20*math.log10(rms(decoded)):.1f} dBFS, "
              f"peak {20*math.log10(max(map(abs, decoded))):.1f} dBFS")


if __name__ == "__main__":
    main()
