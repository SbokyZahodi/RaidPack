"""Synthesize tactile NVG power-on and power-off sound cues for Project Y.

Python 3 + ffmpeg only (PCM f32le piped to Vorbis).
- nvg_on.ogg: crisp toggle switch click followed by a brief 1st-gen tube
  high-voltage whine sweeping gently from ~1.3 kHz up to ~3.4 kHz and fading out.
- nvg_off.ogg: crisp toggle switch click followed by a short capacitor drop.
"""
from array import array
from pathlib import Path
import math
import random
import subprocess

ROOT = Path(__file__).resolve().parents[4]
OUT_DIR = ROOT / 'mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/ui'
RATE = 44100


def clamp(v: float) -> float:
    return max(-0.98, min(0.98, v))


def generate_nvg_on(seed: int = 40901) -> list[float]:
    rng = random.Random(seed)
    dur = 0.44
    n = int(RATE * dur)
    samples = [0.0] * n
    phase = 0.0
    sub_phase = 0.0
    for i in range(n):
        t = i / RATE
        # Tactile mechanical toggle snap (0..28 ms)
        click = 0.0
        if t < 0.028:
            env = math.exp(-t / 0.0045)
            body = math.sin(2.0 * math.pi * 420.0 * t) * 0.45 + math.sin(2.0 * math.pi * 1650.0 * t) * 0.30
            grit = (rng.random() * 2.0 - 1.0) * 0.40
            click = (body + grit) * env * 0.65

        # 1st-gen image intensifier HV whine (starts at 16 ms)
        whine = 0.0
        if t >= 0.016:
            wt = t - 0.016
            # Smooth exponential spin-up from 1280 Hz to 3350 Hz
            progress = 1.0 - math.exp(-wt / 0.11)
            freq = 1280.0 + 2070.0 * progress
            phase += 2.0 * math.pi * freq / RATE
            sub_phase += 2.0 * math.pi * (freq * 0.5) / RATE
            attack = min(1.0, wt / 0.035)
            decay = math.exp(-max(0.0, wt - 0.04) / 0.14)
            tone = math.sin(phase) * 0.68 + math.sin(phase * 2.0) * 0.18 + math.sin(sub_phase) * 0.14
            hiss = (rng.random() * 2.0 - 1.0) * 0.04
            whine = (tone + hiss) * attack * decay * 0.28

        samples[i] = clamp(click + whine)
    return samples


def generate_nvg_off(seed: int = 40902) -> list[float]:
    rng = random.Random(seed)
    dur = 0.22
    n = int(RATE * dur)
    samples = [0.0] * n
    phase = 0.0
    for i in range(n):
        t = i / RATE
        click = 0.0
        if t < 0.024:
            env = math.exp(-t / 0.004)
            body = math.sin(2.0 * math.pi * 340.0 * t) * 0.50 + math.sin(2.0 * math.pi * 1320.0 * t) * 0.26
            grit = (rng.random() * 2.0 - 1.0) * 0.35
            click = (body + grit) * env * 0.60

        drop = 0.0
        if t >= 0.008:
            dt = t - 0.008
            freq = 1900.0 * math.exp(-dt / 0.06) + 260.0
            phase += 2.0 * math.pi * freq / RATE
            env = math.exp(-dt / 0.045)
            drop = math.sin(phase) * env * 0.18

        samples[i] = clamp(click + drop)
    return samples


def encode_ogg(samples: list[float], target: Path) -> None:
    target.parent.mkdir(parents=True, exist_ok=True)
    pcm = array('f', samples)
    cmd = [
        'ffmpeg', '-y',
        '-f', 'f32le', '-ar', str(RATE), '-ac', '1', '-i', 'pipe:0',
        '-af', 'highpass=f=120,lowpass=f=7500',
        '-c:a', 'libvorbis', '-q:a', '5',
        str(target),
    ]
    proc = subprocess.run(cmd, input=pcm.tobytes(), capture_output=True)
    if proc.returncode != 0:
        raise RuntimeError(f'ffmpeg failed for {target}: {proc.stderr.decode(errors="replace")}')


def main() -> None:
    encode_ogg(generate_nvg_on(), OUT_DIR / 'nvg_on.ogg')
    encode_ogg(generate_nvg_off(), OUT_DIR / 'nvg_off.ogg')
    print('Generated nvg_on.ogg and nvg_off.ogg')


if __name__ == '__main__':
    main()
