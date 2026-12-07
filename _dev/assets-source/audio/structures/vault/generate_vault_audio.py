"""Procedural metal/wax foley for the Granit vault door.

No downloaded samples: every layer is synthesized here, written to sources/
as WAV, then encoded to the runtime OGG set with ffmpeg (the same toolchain as
the food and medical categories). Run from the project root:

    py -3 _dev/assets-source/audio/structures/vault/generate_vault_audio.py
"""
from __future__ import annotations

import json
import math
import random
import subprocess
import wave
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[4]
OUTPUT = ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod/sounds/structures/vault"
SOURCES = HERE / "sources"
SR = 44100
TAU = 2.0 * math.pi


def db(x):
    return 10.0 ** (x / 20.0)


def add_partial(buf, at, dur, freq, amp, decay, glide=0.0, vib=0.0, vib_hz=5.5):
    start = int(at * SR)
    count = min(int(dur * SR), len(buf) - start)
    phase = 0.0
    for i in range(count):
        t = i / SR
        f = freq * (1.0 + glide * t / max(dur, 1e-6)) * (1.0 + vib * math.sin(TAU * vib_hz * t))
        phase += TAU * f / SR
        buf[start + i] += amp * math.exp(-t / decay) * math.sin(phase)


def lowpass(values, cutoff):
    a = math.exp(-TAU * cutoff / SR)
    out = []
    y = 0.0
    for v in values:
        y = a * y + (1.0 - a) * v
        out.append(y)
    return out


def highpass(values, cutoff):
    low = lowpass(values, cutoff)
    return [v - l for v, l in zip(values, low)]


def add_noise(buf, at, dur, amp, decay, cutoff=1800.0, highpass_hz=0.0, seed=1):
    rng = random.Random(seed)
    count = int(dur * SR)
    noise = [rng.gauss(0.0, 1.0) for _ in range(count)]
    noise = lowpass(noise, cutoff)
    if highpass_hz:
        noise = highpass(noise, highpass_hz)
    start = int(at * SR)
    for i, v in enumerate(noise[: max(0, len(buf) - start)]):
        t = i / SR
        buf[start + i] += amp * math.exp(-t / decay) * v


def normalize(buf, peak=0.89):
    top = max(abs(v) for v in buf) or 1.0
    k = peak / top
    return [v * k for v in buf]


def save(name, buf, seconds):
    SOURCES.mkdir(parents=True, exist_ok=True)
    OUTPUT.mkdir(parents=True, exist_ok=True)
    size = int(seconds * SR)
    buf = (buf + [0.0] * size)[:size]
    buf = normalize(buf)
    wav_path = SOURCES / f"{name}.wav"
    with wave.open(str(wav_path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(b"".join(
            int(max(-32768, min(32767, v * 32767))).to_bytes(2, "little", signed=True)
            for v in buf))
    ogg_path = OUTPUT / f"{name}.ogg"
    subprocess.run([
        "ffmpeg", "-y", "-v", "error", "-i", str(wav_path),
        "-ac", "1", "-ar", "44100", "-c:a", "libvorbis", "-q:a", "5", str(ogg_path),
    ], check=True)
    print("wrote", ogg_path, f"{ogg_path.stat().st_size} bytes")


def unseal():
    seconds = 1.15
    buf = [0.0] * int(seconds * SR)
    # wax skin cracking under the thumb
    add_noise(buf, 0.0, 0.09, db(-8), 0.012, cutoff=4200, highpass_hz=900, seed=11)
    add_partial(buf, 0.0, 0.10, 2100, db(-14), 0.018)
    add_partial(buf, 0.0, 0.08, 3150, db(-20), 0.012)
    # tearing wax and dragging the leaf off the frame
    add_noise(buf, 0.04, 0.62, db(-10), 0.22, cutoff=1350, highpass_hz=180, seed=12)
    add_noise(buf, 0.12, 0.44, db(-16), 0.16, cutoff=3200, highpass_hz=1400, seed=13)
    # the bolts let go
    for k, (f, a, d) in enumerate(((415, -9, 0.20), (870, -15, 0.15), (1315, -22, 0.11), (1760, -27, 0.08))):
        add_partial(buf, 0.66 + 0.004 * k, 0.65, f, db(a), d)
    add_noise(buf, 0.655, 0.22, db(-13), 0.035, cutoff=5200, highpass_hz=700, seed=14)
    return buf, seconds


def open_door():
    seconds = 1.65
    buf = [0.0] * int(seconds * SR)
    # latch and first hinge knock
    for f, a, d in ((150, -10, 0.09), (232, -16, 0.06), (355, -22, 0.045)):
        add_partial(buf, 0.02, 0.30, f, db(a), d)
    add_noise(buf, 0.02, 0.10, db(-16), 0.018, cutoff=2600, highpass_hz=400, seed=21)
    # slow hinge squeal rising as the leaf swings
    add_partial(buf, 0.18, 1.05, 880, db(-20), 0.65, glide=0.55, vib=0.012, vib_hz=4.2)
    add_partial(buf, 0.18, 1.05, 1320, db(-30), 0.45, glide=0.40, vib=0.018, vib_hz=6.0)
    # low body groan
    add_partial(buf, 0.12, 1.25, 108, db(-13), 0.55, glide=0.10, vib=0.05, vib_hz=1.7)
    add_partial(buf, 0.12, 1.25, 162, db(-19), 0.45, glide=0.08, vib=0.04, vib_hz=2.3)
    # leaf settles against the stop
    for f, a, d in ((138, -12, 0.18), (207, -18, 0.12), (330, -25, 0.08)):
        add_partial(buf, 1.32, 0.50, f, db(a), d)
    add_noise(buf, 1.30, 0.20, db(-18), 0.045, cutoff=900, seed=22)
    return buf, seconds


def refuse():
    seconds = 0.52
    buf = [0.0] * int(seconds * SR)
    for at, amp in ((0.015, -6), (0.195, -10)):
        for f, a, d in ((164, 0, 0.055), (248, -7, 0.040), (392, -14, 0.028)):
            add_partial(buf, at, 0.20, f, db(amp + a), d)
        add_noise(buf, at, 0.05, db(amp - 8), 0.008, cutoff=3000, highpass_hz=500, seed=int(at * 1000))
    return buf, seconds


def main():
    sounds = {"vault_unseal": unseal(), "vault_open": open_door(), "vault_refuse": refuse()}
    for name, (buf, seconds) in sounds.items():
        save(name, buf, seconds)
    manifest = {
        "note": "Procedurally synthesized; no external samples. Generator: generate_vault_audio.py",
        "sounds": {name: {"duration": seconds} for name, (_, seconds) in sounds.items()},
    }
    (HERE / "sources.json").write_text(json.dumps(manifest, indent=2, ensure_ascii=False), encoding="utf-8")


if __name__ == "__main__":
    main()
