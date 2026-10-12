"""Prepare human footfalls per material from the Audio Expansion Movement
selection (walk_dirt, walk_asphalt, walk_wood, walk_metal sources included
into assets-source/audio/footsteps/movement).

Each source file holds one or two steps; the loudest contact within a file
is isolated automatically, normalized and written as an .ogg one-shot for
the atmosphere pack. The slot plan keeps the result deterministic:
regenerating always rebuilds identical outputs. Requires Python 3 and ffmpeg.
"""

import argparse
import array
import json
import math
from pathlib import Path
import subprocess


SAMPLE_RATE = 44100
WINDOW = round(SAMPLE_RATE * 0.010)


def rms(samples):
    return math.sqrt(sum(x * x for x in samples) / len(samples))


def run_audio(command, data=None):
    result = subprocess.run(command, input=data, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    if result.returncode:
        raise RuntimeError(result.stderr.decode("utf-8", errors="replace"))
    return result.stdout


def envelope(samples):
    windows = len(samples) // WINDOW
    return array.array("f", (
        rms(samples[start * WINDOW:(start + 1) * WINDOW]) for start in range(windows)))


def pick_step(samples, output_name, whole_name):
    """Isolate the loudest footfall, including the natural ground tail.

    The forward edge keeps scanning while six consecutive 10 ms windows
    stay silent, which preserves heel-Toe double contacts and the shuffling
    decay of soft ground instead of cutting at the first dip.
    """
    env = envelope(samples)
    peak = max(range(len(env)), key=lambda index: env[index])
    floor = min(env) + (max(env) - min(env)) * 0.05
    start = peak
    while start > 0 and env[start] > floor:
        start -= 1
    start = max(0, start - 3)
    end = peak
    quiet = 0
    while end < len(env) - 1:
        end += 1
        quiet = quiet + 1 if env[end] <= floor else 0
        if quiet >= 6:
            break
    end = min(len(samples) // WINDOW - 1, end - quiet + 2)
    last = min((end + 1) * WINDOW, len(samples))
    first = start * WINDOW
    if last - first < SAMPLE_RATE * 0.15 or last - first > SAMPLE_RATE * 0.70:
        raise RuntimeError(f"{output_name}: isolating the step failed "
                           f"({(last - first) / SAMPLE_RATE:.2f}s span in {whole_name})")
    clip = samples[first:last]
    onset = round(0.010 * SAMPLE_RATE)
    fade_out = round(min(0.045, (last - first) / SAMPLE_RATE * 0.3) * SAMPLE_RATE)
    return array.array("f", (
        sample * (
            (offset / onset) if offset < onset else
            ((len(clip) - offset) / fade_out) if offset > len(clip) - fade_out else 1.0)
        for offset, sample in enumerate(clip)))


def encode(source, output_name, target_rms_db, peak_ceiling_db, temp_path):
    raw = array.array("f", run_audio([
        "ffmpeg", "-v", "error", "-i", str(source),
        "-af", f"aresample={SAMPLE_RATE},asetpts=N/SR/TB",
        "-ar", str(SAMPLE_RATE), "-ac", "1", "-f", "f32le", "pipe:1",
    ]))
    clip = pick_step(raw, output_name, source.name)
    gain = 10 ** (target_rms_db / 20) / rms(clip)
    peak = max(max(clip), -min(clip))
    if peak > 0:
        gain = min(gain, 10 ** (peak_ceiling_db / 20) / peak)
    run_audio([
        "ffmpeg", "-v", "error", "-y",
        "-f", "f32le", "-ar", str(SAMPLE_RATE), "-ac", "1", "-i", "pipe:0",
        "-c:a", "libvorbis", "-q:a", "5", str(temp_path),
    ], array.array("f", (x * gain for x in clip)).tobytes())
    decoded = array.array("f", run_audio([
        "ffmpeg", "-v", "error", "-i", str(temp_path), "-f", "f32le", "pipe:1",
    ]))
    if not decoded or not all(math.isfinite(x) for x in decoded) or max(map(abs, decoded)) >= 1:
        raise RuntimeError(f"Invalid or clipped output: {temp_path}")
    print(f"{output_name}: {len(decoded)/SAMPLE_RATE:.3f}s, mono, "
          f"RMS {20 * math.log10(rms(decoded)):.1f} dBFS, "
          f"peak {20 * math.log10(max(map(abs, decoded))):.1f} dBFS")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ffmpeg", default="ffmpeg")
    args = parser.parse_args()
    dev = Path(__file__).resolve().parents[1]
    sources = dev / "assets-source/audio/footsteps/movement"
    pack = dev / "assets-source/atmosphere/pack/assets/minecraft/sounds/project_y/step"
    plan = json.loads((dev / "tools/movement-footsteps-plan.json").read_text(encoding="utf-8"))
    pack.mkdir(parents=True, exist_ok=True)
    for surface in plan["surfaces"]:
        move_type = surface["moveType"]
        numbered = sorted(sources.glob(f"{move_type}_*.ogg"))
        if len(numbered) < len(surface["take"]):
            raise RuntimeError(f"{move_type}: not enough source files "
                               f"({len(numbered)} found)")
        taken = set(surface["take"])
        queue = list(surface["take"]) + [n for n in range(1, len(numbered) + 1) if n not in taken]
        for slot_index, slot in enumerate(surface["slots"]):
            output_name = f"{slot}.ogg"
            failure = None
            while queue:
                take = queue.pop(0)
                source = numbered[take - 1]
                try:
                    raw = array.array("f", run_audio([
                        args.ffmpeg, "-v", "error", "-i", str(source),
                        "-af", f"aresample={SAMPLE_RATE},asetpts=N/SR/TB",
                        "-ar", str(SAMPLE_RATE), "-ac", "1", "-f", "f32le", "pipe:1",
                    ]))
                    clip = pick_step(raw, output_name, source.name)
                    failure = None
                    break
                except RuntimeError as error:
                    failure = error
            if failure is not None:
                raise failure
            gain = 10 ** (surface["targetRms"] / 20) / rms(clip)
            peak = max(max(clip), -min(clip))
            if peak > 0:
                gain = min(gain, 10 ** (surface.get("peakCeiling", -10.0) / 20) / peak)
            temp = pack / f".{output_name}.tmp"
            run_audio([
                args.ffmpeg, "-v", "error", "-y",
                "-f", "f32le", "-ar", str(SAMPLE_RATE), "-ac", "1", "-i", "pipe:0",
                "-c:a", "libvorbis", "-q:a", "5", "-f", "ogg", str(temp),
            ], array.array("f", (x * gain for x in clip)).tobytes())
            decoded = array.array("f", run_audio([
                args.ffmpeg, "-v", "error", "-i", str(temp), "-f", "f32le", "pipe:1",
            ]))
            if not decoded or not all(math.isfinite(x) for x in decoded) or max(map(abs, decoded)) >= 1:
                temp.unlink(missing_ok=True)
                raise RuntimeError(f"Invalid or clipped output: {output_name}")
            temp.replace(pack / output_name)
            print(f"{output_name} <- {source.name}: {len(decoded)/SAMPLE_RATE:.3f}s, "
                  f"RMS {20 * math.log10(rms(decoded)):.1f} dBFS, "
                  f"peak {20 * math.log10(max(map(abs, decoded))):.1f} dBFS")


if __name__ == "__main__":
    main()
