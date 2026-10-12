"""Build gritty mono impacts from reference textures and broadband pressure bursts.

Python 3, ffmpeg (libvorbis). No downloads and no intermediate WAV files.
The fixed seeds keep both variants reproducible; source OGGs remain untouched.
"""
from pathlib import Path
from array import array
import argparse
import math
import random
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[4]
SOUNDS = ROOT / 'mods/09-project-y-anomalies/src/main/resources/assets/examplemod/sounds/anomalies'
RATE = 44100
CATALOG = {
    'electra': ('electra_hit', 0.85, 260),
    'kissel': ('kissel_hit', 0.95, 420),
    'carousel': ('carousel', 1.15, 180),
    'trampoline': ('trampoline_hit', 0.70, 210),
    'steam': ('steam_hit', 1.10, 620),
    'funnel': ('funnel_bolt', 1.20, 150),
    'lighter': ('lighter', 1.05, 240),
    'blackhole': ('blackhole_active', 1.35, 120),
}


def run(args, pcm=None):
    return subprocess.run(args, input=pcm, capture_output=True, check=True).stdout


def decode(ffmpeg, path):
    data = array('f')
    data.frombytes(run([ffmpeg, '-v', 'error', '-i', str(path), '-ac', '1', '-ar', str(RATE),
                        '-f', 'f32le', 'pipe:1']))
    if sys.byteorder != 'little':
        data.byteswap()
    return data


def synthesize(kind, variant, source, duration, cutoff):
    rng = random.Random(1907 + list(CATALOG).index(kind) * 101 + variant * 31)
    samples = array('f')
    sub = low = mid = top = source_low = 0.0
    cutoff *= 0.94 + variant * 0.035
    low_alpha = 1 - math.exp(-math.tau * cutoff / RATE)
    sub_alpha = 1 - math.exp(-math.tau * 45 / RATE)
    mid_alpha = 1 - math.exp(-math.tau * 1900 / RATE)
    top_alpha = 1 - math.exp(-math.tau * 6500 / RATE)
    source_peak = max(max(map(abs, source), default=1), 0.001)
    # Remove source silence, preserving the reference transient rather than its long tail.
    start = next((i for i, s in enumerate(source) if abs(s) > source_peak * 0.08), 0)
    # Irregular crackles, never periodic bubbling or pitched oscillators.
    cracks = [(0.0, 1.0, 90.0)] + [
        (rng.uniform(0.018, 0.21), rng.uniform(0.25, 0.65), rng.uniform(80, 160))
        for _ in range(5)]
    grit = [(rng.uniform(0.03, 0.65), rng.uniform(0.1, 0.3), rng.uniform(35, 75))
            for _ in range(14)]
    source_speed = 0.84 + variant * 0.035
    for i in range(int(duration * RATE)):
        t = i / RATE
        white = rng.uniform(-1, 1)
        low += (white - low) * low_alpha
        sub += (white - sub) * sub_alpha
        mid += (white - mid) * mid_alpha
        top += (white - top) * top_alpha
        pressure = (low - sub) * 4.0
        grit_band = mid - low
        high = top - mid
        attack = min(1, t / 0.0015)
        tail = max(0, 1 - t / duration) ** 1.2
        body = pressure * math.exp(-t * 11) * 0.65
        layer = 0.0
        if kind == 'electra':
            crack = sum(gain * math.exp(-(t - at) * decay)
                        for at, gain, decay in cracks if t >= at)
            layer = (high * 0.75 + grit_band * 0.55) * crack
            layer += grit_band * math.exp(-t * 9) * 0.35
        elif kind == 'kissel':
            tearing = sum(gain * math.exp(-(t - at) * decay)
                          for at, gain, decay in grit if t >= at)
            layer = grit_band * (0.5 * math.exp(-t * 5) + tearing)
            layer += high * math.exp(-t * 4) * 0.16
            body *= 0.55
        elif kind in ('carousel', 'funnel'):
            intake = math.exp(-((t - 0.09) / 0.065) ** 2)
            layer = (pressure * 0.85 + grit_band * 0.4) * (intake + math.exp(-t * 4))
            layer += high * math.exp(-t * 12) * 0.18
            body *= 1.15 if kind == 'funnel' else 0.85
        elif kind == 'trampoline':
            layer = high * math.exp(-t * 80) * 0.5 + grit_band * math.exp(-t * 15) * 0.7
            body *= 1.7
        elif kind == 'steam':
            layer = (high * 0.45 + grit_band * 0.75) * math.exp(-t * 3.8)
            body *= 0.4
        elif kind == 'lighter':
            crackle = sum(gain * math.exp(-(t - at) * decay)
                          for at, gain, decay in grit if t >= at)
            layer = (pressure * 0.75 + grit_band * 0.65) * math.exp(-t * 4.5)
            layer += high * (math.exp(-t * 25) * 0.35 + crackle * 0.4)
        else:
            layer = pressure * math.exp(-t * 3.5) * 1.1
            layer += grit_band * math.exp(-((t - 0.055) / 0.04) ** 2) * 0.65
        source_index = start + i * source_speed
        index = int(source_index)
        fraction = source_index - index
        original = ((source[index] * (1 - fraction) + source[index + 1] * fraction)
                    / source_peak if index + 1 < len(source) else 0)
        source_low += (original - source_low) * low_alpha
        # Keep only a short textured transient; do not reintroduce pitched reference tails.
        original = (original - source_low) * math.exp(-t * 12) * 0.16
        value = (body + layer + original) * attack * tail
        samples.append(value)
    # Short, diffuse reflections add weight without a rhythmic echo or a ringing tone.
    dry = array('f', samples)
    for delay, gain in ((0.027, 0.12), (0.043, -0.08), (0.071, 0.055)):
        offset = int(delay * RATE)
        for i in range(offset, len(samples)):
            samples[i] += dry[i - offset] * gain
    # Remove DC before peak normalization; leave sufficient codec headroom.
    mean = sum(samples) / len(samples)
    for i in range(len(samples)):
        samples[i] -= mean
    peak = max(map(abs, samples))
    # Leave headroom for codec overshoot; the game supplies the final spatial gain.
    gain = 0.72 / peak
    for i in range(len(samples)):
        # Edge fades remove clicks after DC removal and reflections.
        samples[i] *= gain * min(1, i / (RATE * 0.0015),
                                 (len(samples) - i - 1) / (RATE * 0.04))
    return samples


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--ffmpeg', default='ffmpeg')
    args = parser.parse_args()
    target = SOUNDS / 'impacts'
    target.mkdir(exist_ok=True)
    for kind, (filename, duration, cutoff) in CATALOG.items():
        source = decode(args.ffmpeg, SOUNDS / (filename + '.ogg'))
        for variant in (1, 2):
            samples = synthesize(kind, variant, source, duration, cutoff)
            if sys.byteorder != 'little':
                samples.byteswap()
            path = target / f'{kind}_{variant}.ogg'
            run([args.ffmpeg, '-v', 'error', '-y', '-f', 'f32le', '-ar', str(RATE), '-ac', '1',
                 '-i', 'pipe:0', '-c:a', 'libvorbis', '-q:a', '5', str(path)], samples.tobytes())
            # Validate the delivered codec output, including overshoot after Vorbis encoding.
            decoded = decode(args.ffmpeg, path)
            peak = max(map(abs, decoded))
            rms = math.sqrt(sum(s * s for s in decoded) / len(decoded))
            if not 0.01 < rms < 0.4 or peak >= 0.98:
                raise ValueError(f'Audio level out of bounds: {path.name}, peak={peak}, rms={rms}')
            print(f'{path.name}: mono 44100 Hz, {len(decoded)/RATE:.2f}s, peak={peak:.3f}, rms={rms:.3f}')


if __name__ == '__main__':
    main()
