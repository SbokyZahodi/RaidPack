"""Reproducible original mono foley for rare raid events.

Python 3 + NumPy + ffmpeg. No downloaded samples or intermediate WAV files.
The airdrop is a transport rotor pass with blade slap and parachute fabric;
the rift has two independent thunder cracks and rolling low rumble.
"""
from pathlib import Path
import subprocess
import numpy as np

ROOT = Path(__file__).resolve().parents[4]
OUT = ROOT / 'mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/events'
OUT.mkdir(parents=True, exist_ok=True)
RATE = 44100
RNG = np.random.default_rng(110826)

def noise(n, low, high, rng=RNG):
    bins = np.fft.rfftfreq(n, 1 / RATE)
    spectrum = np.fft.rfft(rng.normal(size=n))
    spectrum *= (1 - np.exp(-(bins / max(low, 1)) ** 4)) * np.exp(-(bins / high) ** 4)
    samples = np.fft.irfft(spectrum, n)
    return samples / max(np.std(samples), 1e-9)

def smoothstep(x):
    x = np.clip(x, 0, 1)
    return x * x * (3 - 2 * x)

def write(name, signal):
    # Headroom survives Vorbis encoding. Slow edges avoid clicks.
    signal = np.tanh(signal)
    signal *= .64 / max(np.max(np.abs(signal)), 1e-9)
    signal[:440] *= np.linspace(0, 1, 440)
    signal[-2205:] *= np.linspace(1, 0, 2205)
    subprocess.run(['ffmpeg', '-hide_banner', '-loglevel', 'error', '-y', '-f', 'f32le',
                    '-ar', str(RATE), '-ac', '1', '-i', 'pipe:0', '-c:a', 'libvorbis',
                    '-q:a', '5', str(OUT / (name + '.ogg'))],
                   input=signal.astype('<f4').tobytes(), check=True)
    print(name, f'{len(signal) / RATE:.2f}s mono, PCM peak {20 * np.log10(max(abs(signal))):.1f} dBFS')

# Transport helicopter: slow rotor note, dry blade slap through the pass,
# then a fading turbine and wash. The canopy snaps over the crate descent.
duration = 13.5
t = np.arange(int(RATE * duration)) / RATE
n = len(t)
doppler = 1.0 + .085 * np.tanh((4.2 - t) / 1.9)
rotor_phase = 2 * np.pi * np.cumsum(15.4 * doppler) / RATE
blade = (.5 + .5 * np.cos(rotor_phase)) ** 9
low_phase = 2 * np.pi * np.cumsum(61.0 * doppler) / RATE
low = (.50 * np.sin(low_phase) + .24 * np.sin(2 * low_phase + .7)
       + .12 * np.sin(3 * low_phase + 1.3))
wash = noise(n, 45, 1800) * (.42 + .58 * blade)
pass_by = smoothstep((t + 1.2) / 3.4) * np.exp(-((t - 4.2) / 4.2) ** 2)
engine = (.40 * low * (.38 + .62 * blade) + .30 * wash) * pass_by
slap = .19 * noise(n, 240, 4200) * blade * np.exp(-((t - 4.0) / 1.15) ** 2)
turbine = (.018 * np.sin(2 * np.pi * np.cumsum(940 * doppler) / RATE)
           + .012 * np.sin(2 * np.pi * np.cumsum(1430 * doppler) / RATE)) * pass_by
rattle = .03 * noise(n, 260, 1200) * (.55 + .45 * np.sin(2 * np.pi * 7.3 * t + .8)) * pass_by
canopy = .034 * noise(n, 150, 2400) * (1 - np.exp(-t * 2)) * np.clip((duration - t) / 2, 0, 1)
for at, strength in ((.55, .10), (1.35, .075), (4.65, .065), (8.2, .05), (11.1, .04)):
    canopy += strength * noise(n, 240, 3800) * np.exp(-((t - at) / .085) ** 2)
write('airdrop_descent', engine + slap + turbine + rattle + canopy)

# Crate impact: low body, short broadband crack and a few metallic knocks.
t = np.arange(int(RATE * 2.8)) / RATE
impact = .34 * noise(len(t), 25, 500) * np.exp(-t * 13)
impact += .22 * np.sin(2 * np.pi * (65 * t - 6 * t * t)) * np.exp(-t * 9)
impact += .10 * noise(len(t), 350, 4200) * np.exp(-t * 34)
for at, amp, frequency in ((.045, .06, 183), (.12, .045, 247), (.23, .035, 151)):
    dt = np.maximum(0, t - at)
    impact += amp * np.sin(2 * np.pi * frequency * dt) * np.exp(-dt * 12) * (t >= at)
impact += .021 * noise(len(t), 180, 2400) * np.exp(-((t - .55) / .35) ** 2)
write('airdrop_land', impact)

def thunder(seed, duration, strikes):
    """Sharp original cracks followed by irregular rolling low-frequency cells."""
    rng = np.random.default_rng(seed)
    t = np.arange(int(RATE * duration)) / RATE
    n = len(t)
    signal = np.zeros(n)
    for at, amp in strikes:
        dt = t - at
        active = dt >= 0
        warm = np.maximum(dt, 0)
        signal += amp * noise(n, 120, 7500, rng) * np.exp(-warm * 18) * active
        signal += amp * .85 * noise(n, 24, 220, rng) * np.exp(-warm * 2.6) * active
        for delay, gain, high in ((.16, .45, 500), (.38, .32, 320), (.72, .24, 260),
                                  (1.25, .17, 220), (2.0, .12, 180)):
            echo = dt - delay
            signal += amp * gain * noise(n, 24, high, rng) * np.exp(-np.maximum(echo, 0) * 3.2) * (echo >= 0)
    for _ in range(14):
        center = rng.uniform(.4, duration - .7)
        width = rng.uniform(.22, 1.0)
        signal += rng.uniform(.15, .55) * noise(n, 20, 170, rng) * np.exp(-((t - center) / width) ** 2)
    signal += .18 * noise(n, 18, 80, rng) * (1 - np.exp(-t * 3)) * np.clip((duration - t) / 2, 0, 1)
    return signal

write('rift_thunder_a', thunder(4401, 7.5, [(.18, 1.0)]))
write('rift_thunder_b', thunder(4402, 9.0, [(.16, .72), (.92, .85)]))
