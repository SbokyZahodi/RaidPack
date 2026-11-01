"""Synthesize the hideout radio's receiver static from band-limited noise.

Three reproducible variants with fixed seeds, so sounds.json can pick one at
random. Python 3 and ffmpeg only: PCM f32le is piped into ffmpeg through stdin,
no downloads and no intermediate WAV files.

Receiver character comes from what the chain removes as much as from what it
keeps: rumble under ~320 Hz and air above ~4.8 kHz are cut, the 1-1.5 kHz band
is lifted, and only a faint 50 Hz mains hum survives below the passband. Each
clip holds three irregular interference bursts with a fast attack and a
0.25-0.6 s decay, non-periodic crackle spikes inside the bursts, slow +/-3 dB
fading, and short silences between bursts. No tones, sweeps, melodies or speech.

Levels: ffmpeg loudnorm is the measuring instrument (I=-20 LUFS, TP=-3 dB) for
the raw PCM; the script applies the resulting gain itself and shaves the last
peak decibels with a short lookahead limiter. The encoded Vorbis file is then
measured again and the script fails if the delivered loudness drifts from the
target or the true peak reaches the ceiling.
"""
from array import array
from pathlib import Path
import argparse
import json
import math
import random
import re
import subprocess
import sys
from collections import deque

ROOT = Path(__file__).resolve().parents[4]
SOUNDS = ROOT / 'mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/radio'
RATE = 44100
TARGET_I = -20.0
TARGET_TP = -3.0
EDGE_IN = 0.004
EDGE_OUT = 0.08
# The burst decays to roughly -14 dB over its nominal length. A long, gentle
# tail keeps the receiver hiss present between crackles, so the file loudness
# can sit near -20 LUFS without the first crackle spike forcing the gain down.
DECAY_DIVISOR = 3.4
# Mild receiver AGC: burst peaks would otherwise force the level well under the
# -20 LUFS target to respect the -3 dBTP ceiling.
AGC_KNEE = 0.36
AGC_CEILING = 0.70

# Every variant keeps the same receiver character; they differ in length,
# burst shape and the density/size of the crackle.
VARIANTS = (
    {
        'name': 'static_1',
        'seed': 310907,
        'start': (0.10, 0.16),
        'attack': (0.006, 0.013),
        'decay': (0.50, 0.58),
        'gap': (0.56, 0.64),
        'highpass': 320.0,
        'lowpass': 4800.0,
        'presence': 1600.0,
        'presence_gain': 1.0,
        'crackle_rate': 140.0,
        'crackle_span': (0.003, 0.008),
        'crackle_gain': 0.9,
        'fade_rate': 1.5,
        'hum_db': -33.0,
        'tail': None,
    },
    {
        'name': 'static_2',
        'seed': 310908,
        'start': (0.12, 0.18),
        'attack': (0.014, 0.026),
        'decay': (0.54, 0.60),
        'gap': (0.62, 0.74),
        'highpass': 330.0,
        'lowpass': 4500.0,
        'presence': 1300.0,
        'presence_gain': 0.85,
        'crackle_rate': 26.0,
        'crackle_span': (0.012, 0.030),
        'crackle_gain': 1.35,
        'fade_rate': 1.1,
        'hum_db': -31.0,
        'tail': None,
    },
    {
        'name': 'static_3',
        'seed': 310909,
        'start': (0.08, 0.14),
        'attack': (0.008, 0.018),
        'decay': (0.48, 0.56),
        'gap': (0.55, 0.66),
        'highpass': 315.0,
        'lowpass': 4200.0,
        'presence': 1150.0,
        'presence_gain': 0.95,
        'crackle_rate': 55.0,
        'crackle_span': (0.005, 0.018),
        'crackle_gain': 1.05,
        'fade_rate': 1.3,
        'hum_db': -32.0,
        'tail': (1.05, 1.20),
        'tail_gain': (0.44, 0.56),
        'tail_attack': 0.020,
    },
)


def smoothstep(value):
    value = min(1.0, max(0.0, value))
    return value * value * (3.0 - 2.0 * value)


def schedule(rng, spec):
    """Three interference bursts; the last one may be the longer, quieter tail."""
    cursor = rng.uniform(*spec['start'])
    bursts = []
    for index in range(3):
        if index == 2 and spec['tail']:
            attack = spec['tail_attack']
            decay = rng.uniform(*spec['tail'])
            gain = rng.uniform(*spec['tail_gain'])
        else:
            attack = rng.uniform(*spec['attack'])
            decay = rng.uniform(*spec['decay'])
            gain = rng.uniform(0.78, 1.0)
        bursts.append((cursor, attack, decay, gain))
        cursor += attack + decay + rng.uniform(*spec['gap'])
    return bursts


def burst_track(length, bursts):
    """Fast smooth attack, exponential decay, and a short clean release."""
    track = array('f', [0.0]) * length
    for start, attack, decay, gain in bursts:
        first = int(start * RATE)
        last = int((start + attack + decay) * RATE)
        tau = decay / DECAY_DIVISOR
        release = max(1, int(0.045 * RATE))
        for index in range(max(0, first), min(length, last + 1)):
            local = index / RATE - start
            if local < attack:
                level = smoothstep(local / attack)
            else:
                level = math.exp(-(local - attack) / tau)
            edge = (last - index) / release
            if edge < 1.0:
                level *= smoothstep(edge)
            track[index] += gain * level
    return track


def crackle_track(length, bursts, rng, spec):
    """Poisson crackle spikes, 3-30 ms each: irregular by construction."""
    track = array('f', [0.0]) * length
    rate = spec['crackle_rate']
    shortest, longest = spec['crackle_span']
    gain = spec['crackle_gain']
    ramp = max(1, int(0.0004 * RATE))
    for burst_start, attack, decay, _ in bursts:
        burst_end = burst_start + attack + decay
        moment = burst_start + attack
        while moment < burst_end:
            span = rng.uniform(shortest, longest)
            if moment + span > burst_end:
                span = burst_end - moment
            level = rng.uniform(0.3, 1.0) * gain
            if rng.random() < 0.12:
                level *= 1.6  # rare louder pops, still irregular
            first = int(moment * RATE)
            last = max(first + 2, int((moment + span) * RATE))
            for index in range(max(0, first), min(length, last)):
                local = index - first
                level_now = smoothstep(local / ramp) if local < ramp else 1.0
                level_now *= (1.0 - local / float(last - first)) ** 2
                track[index] += level_now * level
            moment += rng.expovariate(rate)
    return track


def fade_track(length, rng, rate):
    """Slow random walk scaled to exactly +/-3 dB of receiver fading."""
    raw = array('f', [0.0]) * length
    step = max(1, int(RATE / (rate * 4.0)))
    alpha = 1.0 - math.exp(-1.0 / (RATE * 0.35))
    value = 0.0
    target = 0.0
    lowest = highest = 0.0
    for index in range(length):
        if index % step == 0:
            target = rng.uniform(-1.0, 1.0)
        value += (target - value) * alpha
        raw[index] = value
        lowest = min(lowest, value)
        highest = max(highest, value)
    middle = (lowest + highest) / 2.0
    half = max(0.2, (highest - lowest) / 2.0)
    track = array('f', [0.0]) * length
    for index in range(length):
        track[index] = 10.0 ** (3.0 * (raw[index] - middle) / half / 20.0)
    return track


def synthesize(spec):
    rng = random.Random(spec['seed'])
    bursts = schedule(rng, spec)
    end = bursts[-1][0] + bursts[-1][1] + bursts[-1][2]
    duration = end + 0.12
    if not 2.8 <= duration <= 4.2:
        raise ValueError(f"{spec['name']}: {duration:.2f}s outside the 2.8-4.2 s range")
    length = int(round(duration * RATE))
    envelope = burst_track(length, bursts)
    crackle = crackle_track(length, bursts, rng, spec)
    fading = fade_track(length, rng, spec['fade_rate'])

    hp_alpha = 1.0 / (1.0 + math.tau * spec['highpass'] / RATE)
    lp_beta = 1.0 - math.exp(-math.tau * spec['lowpass'] / RATE)
    presence_hi = 1.0 - math.exp(-math.tau * spec['presence'] / RATE)
    presence_lo = 1.0 - math.exp(-math.tau * spec['presence'] * 0.62 / RATE)
    bright_beta = 1.0 - math.exp(-math.tau * 1800.0 / RATE)

    samples = array('f', [0.0]) * length
    hp1 = hp2 = prev1 = prev2 = 0.0
    lp1 = lp2 = lp3 = lp4 = 0.0
    mid_hi = mid_lo = bright_lp = 0.0
    presence_gain = spec['presence_gain']
    for index in range(length):
        white = rng.uniform(-1.0, 1.0)
        # Receiver passband: two one-pole high passes, then four one-pole low
        # passes (24 dB/oct), which is what removes the air above ~4.8 kHz.
        hp1 = hp_alpha * (hp1 + white - prev1)
        prev1 = white
        hp2 = hp_alpha * (hp2 + hp1 - prev2)
        prev2 = hp1
        lp1 += lp_beta * (hp2 - lp1)
        lp2 += lp_beta * (lp1 - lp2)
        lp3 += lp_beta * (lp2 - lp3)
        lp4 += lp_beta * (lp3 - lp4)
        banded = lp4
        # Narrow presence lift around 1-1.5 kHz: a band difference, not an oscillator.
        mid_hi += presence_hi * (banded - mid_hi)
        mid_lo += presence_lo * (banded - mid_lo)
        # Crackle borrows the bright part of the same passband, so it stays band-limited.
        bright_lp += bright_beta * (banded - bright_lp)
        level = envelope[index] * fading[index]
        value = (banded + (mid_hi - mid_lo) * presence_gain) * level
        value += (banded - bright_lp) * crackle[index] * envelope[index] * fading[index]
        samples[index] = value

    # Normalize before the AGC so its knee sits on a fixed level. The soft knee
    # rounds the loudest crackle peaks the way an IF stage does, instead of just
    # clipping them; without it the -3 dBTP ceiling would push the level below
    # the -20 LUFS target.
    scale = 0.70 / max(map(abs, samples))
    for index in range(length):
        samples[index] *= scale
    span = AGC_CEILING - AGC_KNEE
    for index, value in enumerate(samples):
        magnitude = abs(value)
        if magnitude > AGC_KNEE:
            magnitude = AGC_KNEE + span * math.tanh((magnitude - AGC_KNEE) / span)
            samples[index] = math.copysign(magnitude, value)
    # The nonlinearity adds harmonics above the passband; restore the receiver band.
    band1 = band2 = 0.0
    for index in range(length):
        band1 += lp_beta * (samples[index] - band1)
        band2 += lp_beta * (band1 - band2)
        samples[index] = band2
    scale = 0.70 / max(map(abs, samples))
    for index in range(length):
        samples[index] *= scale

    # Faint mains hum: constant while the receiver is on, as on a real set.
    content_rms = math.sqrt(sum(value * value for value in samples) / length)
    phase = rng.uniform(0.0, math.tau)
    hum = array('f', [0.0]) * length
    for index in range(length):
        local = index / RATE
        hum[index] = (math.sin(math.tau * 50.0 * local + phase)
                      + 0.35 * math.sin(math.tau * 100.0 * local + phase * 0.5))
    hum_rms = math.sqrt(sum(value * value for value in hum) / length)
    hum_scale = content_rms * 10.0 ** (spec['hum_db'] / 20.0) / hum_rms
    for index in range(length):
        samples[index] += hum[index] * hum_scale
    hum_level = 20.0 * math.log10(hum_scale * hum_rms / content_rms)
    if not -35.0 <= hum_level <= -29.0:
        raise ValueError(f"{spec['name']}: hum at {hum_level:.1f} dB is outside -35..-29 dB")

    # Edge fades, then DC removal and peak normalization for codec headroom.
    fade_in = max(1, int(EDGE_IN * RATE))
    fade_out = max(1, int(EDGE_OUT * RATE))
    for index in range(length):
        samples[index] *= min(1.0, index / fade_in, (length - index - 1) / fade_out)
    mean = sum(samples) / length
    for index in range(length):
        samples[index] -= mean
    scale = 0.70 / max(map(abs, samples))
    for index in range(length):
        samples[index] *= scale
    return samples, bursts, duration, hum_level


def run(args, pcm=None):
    result = subprocess.run(args, input=pcm, capture_output=True)
    if result.returncode:
        raise RuntimeError(f"ffmpeg failed ({result.returncode}): "
                           f"{result.stderr.decode('utf-8', 'replace')[-1600:]}")
    return result.stdout


def decode(ffmpeg, source):
    data = array('f')
    data.frombytes(run([ffmpeg, '-v', 'error', '-i', str(source), '-ac', '1', '-ar', str(RATE),
                        '-f', 'f32le', 'pipe:1']))
    if sys.byteorder != 'little':
        data.byteswap()
    return data


def loudness(ffmpeg, source=None, pcm=None):
    """Measured integrated loudness and true peak, from PCM or from a finished file."""
    args = [ffmpeg, '-hide_banner', '-nostats']
    if pcm is None:
        args += ['-i', str(source)]
    else:
        args += ['-f', 'f32le', '-ar', str(RATE), '-ac', '1', '-i', 'pipe:0']
    args += ['-af', f'loudnorm=I={TARGET_I}:TP={TARGET_TP}:print_format=json',
             '-f', 'null', '-']
    result = subprocess.run(args, input=pcm, capture_output=True)
    text = result.stderr.decode('utf-8', 'replace')
    match = re.search(r'\{[^{}]*"input_i".*?\}', text, re.S)
    if result.returncode or not match:
        raise RuntimeError(f'loudnorm report missing ({result.returncode}): {text[-1200:]}')
    report = json.loads(match.group(0))
    return {key: float(report[key])
            for key in ('input_i', 'input_tp', 'input_lra', 'input_thresh', 'target_offset')}


def limiter(samples, gain_db, ceiling_db):
    """Global gain plus a lookahead limiter: loudness target wins over the peak.

    A burst-structured static cannot be both -20 LUFS and -3 dBTP by plain
    scaling, because the ceiling would push the body a couple of dB down. The
    body is therefore raised to the loudness target and only the few samples
    above the ceiling are trimmed with a smooth gain envelope (4 ms lookahead,
    0.8 ms attack, 25 ms release), which keeps the signal band-limited and the
    crackle character intact.
    """
    gain = 10.0 ** (gain_db / 20.0)
    ceiling = 10.0 ** (ceiling_db / 20.0)
    length = len(samples)
    needed = array('f', [1.0]) * length
    trimmed = 0
    for index, value in enumerate(samples):
        magnitude = abs(value) * gain
        if magnitude > ceiling:
            needed[index] = ceiling / magnitude
            trimmed += 1
    look = max(1, int(0.004 * RATE))
    ahead = array('f', [1.0]) * length
    window = deque()
    for index in range(length - 1, -1, -1):
        while window and needed[window[-1]] >= needed[index]:
            window.pop()
        window.append(index)
        while window[0] > index + look:
            window.popleft()
        ahead[index] = needed[window[0]]
    attack = math.exp(-1.0 / (0.0008 * RATE))
    release = math.exp(-1.0 / (0.025 * RATE))
    out = array('f', [0.0]) * length
    current = 1.0
    lowest = 1.0
    for index in range(length):
        target = ahead[index]
        if target < current:
            current = target + (current - target) * attack
        else:
            current = target + (current - target) * release
        lowest = min(lowest, current)
        out[index] = samples[index] * gain * current
    return out, 20.0 * math.log10(lowest), trimmed


def encode(ffmpeg, pcm, path):
    # +bitexact pins the Ogg stream serial, so reruns are byte-identical.
    run([ffmpeg, '-y', '-v', 'error', '-f', 'f32le', '-ar', str(RATE), '-ac', '1',
         '-i', 'pipe:0', '-ac', '1', '-ar', str(RATE), '-fflags', '+bitexact',
         '-c:a', 'libvorbis', '-q:a', '5', str(path)], pcm)


def audit(ffmpeg, path):
    samples = decode(ffmpeg, path)
    measured = loudness(ffmpeg, source=path)
    return {
        'seconds': len(samples) / RATE,
        'peak': max(map(abs, samples)),
        'dc': sum(samples) / len(samples),
        'integrated': measured['input_i'],
        'true_peak': measured['input_tp'],
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--ffmpeg', default='ffmpeg')
    args = parser.parse_args()
    if sys.byteorder != 'little':
        raise SystemExit('this script pipes little-endian f32le PCM; big-endian hosts are not supported')
    SOUNDS.mkdir(parents=True, exist_ok=True)
    for spec in VARIANTS:
        samples, bursts, duration, hum = synthesize(spec)
        path = SOUNDS / f"{spec['name']}.ogg"
        source = loudness(args.ffmpeg, pcm=samples.tobytes())
        gain = TARGET_I - source['input_i']
        ceiling = min(TARGET_TP - 0.3, source['input_tp'] + gain)
        for _ in range(6):
            rendered, reduction, trimmed = limiter(samples, gain, ceiling)
            encode(args.ffmpeg, rendered.tobytes(), path)
            report = audit(args.ffmpeg, path)
            settled = (abs(report['integrated'] - TARGET_I) <= 0.3
                       and TARGET_TP - 1.5 <= report['true_peak'] <= TARGET_TP - 0.15
                       and report['peak'] <= 0.98
                       and abs(report['dc']) <= 0.001
                       and 2.8 <= report['seconds'] <= 4.2)
            if settled:
                break
            gain += TARGET_I - report['integrated']
            ceiling += (TARGET_TP - 0.3) - report['true_peak']
        else:
            raise ValueError(f"{path.name}: levels did not settle: {report}")
        starts = '/'.join(f'{burst[0]:.2f}' for burst in bursts)
        print(f"{path.name}: {report['seconds']:.2f}s mono {RATE} Hz Vorbis, "
              f"integrated {report['integrated']:.1f} LUFS, true peak {report['true_peak']:.1f} dBTP, "
              f"sample peak {20.0 * math.log10(report['peak']):.1f} dBFS, "
              f"DC {report['dc'] * 1000.0:+.3f} mdB, hum {hum:.1f} dB, "
              f"bursts {len(bursts)} @ {starts}s, gain {gain:+.2f} dB, "
              f"limiter {reduction:.2f} dB on {trimmed} samples")

if __name__ == '__main__':
    main()
