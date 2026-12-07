"""Synthesize custom audio cues for the DPA-02 Radar detector.

Outputs OGG Vorbis files to mods/01-project-y-core/.../sounds/radar/:
- radar_power_on.ogg: mechanical power slider click + soft OLED boot chirp
- radar_ping.ogg: restrained sonar ping for standard artefact contact
- radar_ping_rare.ogg: double-tone alert ping for rare/epic artefact contact
"""
from array import array
from pathlib import Path
import math
import random
import subprocess

ROOT = Path(__file__).resolve().parents[4]
OUT_DIR = ROOT / "mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/radar"
RATE = 44100


def clamp(v: float) -> float:
    return max(-0.98, min(0.98, v))


def generate_power_on(seed: int = 50101) -> list[float]:
    rng = random.Random(seed)
    dur = 0.26
    n = int(RATE * dur)
    samples = [0.0] * n
    phase = 0.0
    for i in range(n):
        t = i / RATE
        click = 0.0
        if t < 0.025:
            env = math.exp(-t / 0.004)
            body = math.sin(2.0 * math.pi * 510.0 * t) * 0.45 + math.sin(2.0 * math.pi * 1780.0 * t) * 0.30
            grit = (rng.random() * 2.0 - 1.0) * 0.30
            click = (body + grit) * env * 0.55

        chirp = 0.0
        if t >= 0.035:
            ct = t - 0.035
            freq = 920.0 + 780.0 * min(1.0, ct / 0.14)
            phase += 2.0 * math.pi * freq / RATE
            env = min(1.0, ct / 0.015) * math.exp(-ct / 0.085)
            chirp = (math.sin(phase) * 0.75 + math.sin(phase * 2.0) * 0.15) * env * 0.24

        samples[i] = clamp(click + chirp)
    return samples


def generate_ping() -> list[float]:
    dur = 0.14
    n = int(RATE * dur)
    samples = [0.0] * n
    for i in range(n):
        t = i / RATE
        env = min(1.0, t / 0.008) * math.exp(-t / 0.042)
        tone = math.sin(2.0 * math.pi * 1420.0 * t) * 0.80 + math.sin(2.0 * math.pi * 2840.0 * t) * 0.12
        samples[i] = clamp(tone * env * 0.34)
    return samples


def generate_ping_rare() -> list[float]:
    dur = 0.22
    n = int(RATE * dur)
    samples = [0.0] * n
    for i in range(n):
        t = i / RATE
        val = 0.0
        if t < 0.09:
            env = min(1.0, t / 0.006) * math.exp(-t / 0.030)
            val += math.sin(2.0 * math.pi * 1420.0 * t) * env * 0.32
        if t >= 0.075:
            rt = t - 0.075
            env = min(1.0, rt / 0.006) * math.exp(-rt / 0.048)
            val += (math.sin(2.0 * math.pi * 1960.0 * rt) * 0.82 +
                    math.sin(2.0 * math.pi * 3920.0 * rt) * 0.10) * env * 0.36
        samples[i] = clamp(val)
    return samples


def encode_ogg(samples: list[float], target: Path) -> None:
    target.parent.mkdir(parents=True, exist_ok=True)
    pcm = array("f", samples)
    cmd = [
        "ffmpeg", "-y",
        "-f", "f32le", "-ar", str(RATE), "-ac", "1", "-i", "pipe:0",
        "-af", "highpass=f=120,lowpass=f=7500",
        "-c:a", "libvorbis", "-q:a", "5",
        str(target),
    ]
    proc = subprocess.run(cmd, input=pcm.tobytes(), capture_output=True)
    if proc.returncode != 0:
        raise RuntimeError(f"ffmpeg failed for {target}: {proc.stderr.decode(errors='replace')}")


def main() -> None:
    encode_ogg(generate_power_on(), OUT_DIR / "radar_power_on.ogg")
    encode_ogg(generate_ping(), OUT_DIR / "radar_ping.ogg")
    encode_ogg(generate_ping_rare(), OUT_DIR / "radar_ping_rare.ogg")
    print("Generated radar audio cues in", OUT_DIR)


if __name__ == "__main__":
    main()
