"""Cut recorded bottle foley on the SyntheticUseSequence markers. No generated hiss.

Only writes synthetic*.ogg and its source manifest; temporary PCM stays in memory.
The full 5.4 s montage is retained for the existing food_synthetic sound resource.
Normal use plays the five individual cues so cancellation/reuse can skip a cap
that is already open rather than replaying the whole opening soundtrack.
"""
from pathlib import Path
import hashlib
import json
import subprocess
import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
OUT = ROOT / 'mods/05-project-y-content/src/main/resources/assets/examplemod/sounds/food'
SOURCE = HERE / 'sources/new_drink_flask.ogg'
RATE = 44100
# Source in/out, use marker (ticks), gain (dB). The can tab/chewing are not used.
CUES = {
    'twist_one': (.58, .91, 13, 0),
    'twist_two': (.96, 1.28, 22, 0),
    'cap_lift': (1.39, 1.60, 30, -4),
    'sip_one': (2.35, 2.79, 56, -1.5),
    'sip_two': (3.68, 4.16, 75, -2.5),
}


def encode(path, samples):
    subprocess.run(['ffmpeg', '-y', '-v', 'error', '-f', 'f32le', '-ar', str(RATE),
                    '-ac', '1', '-i', '-', '-c:a', 'libvorbis', '-q:a', '5', str(path)],
                   input=samples.astype('<f4').tobytes(), check=True)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', str(SOURCE), '-ac', '1',
                          '-ar', str(RATE), '-af', 'highpass=f=100,lowpass=f=6500',
                          '-f', 'f32le', '-'], check=True, capture_output=True).stdout
    source = np.frombuffer(raw, dtype='<f4')
    track = np.zeros(round(5.4*RATE), dtype=np.float64)
    manifest = {
        'archive': 'Audio_Expansion.8.7z',
        'path': 'Audio Expansion/Selections/Miscellaneous/ItemUsage/gamedata/sounds/interface/item_usage/new_drink_flask.ogg',
        'usage': 'Same private-project usage as the existing Audio Expansion food recordings.',
        'sha256': hashlib.sha256(SOURCE.read_bytes()).hexdigest(),
        'processing': 'Recorded flask only; mono 44100 Hz, HP 100 Hz, LP 6500 Hz, short fades, no noise synthesis or normalization boost.',
        'cues': {},
    }
    for name, (start, end, tick, gain) in CUES.items():
        clip = source[round(start*RATE):round(end*RATE)].copy()
        clip *= 10**(gain/20)
        fade = round(.008*RATE)
        clip[:fade] *= np.linspace(0, 1, fade)
        tail = round(.025*RATE)
        clip[-tail:] *= np.linspace(1, 0, tail)
        assert np.isfinite(clip).all() and np.max(np.abs(clip)) < .9
        encode(OUT / f'synthetic_{name}.ogg', clip)
        at = round(tick/20*RATE)
        track[at:at+len(clip)] += clip
        manifest['cues'][name] = {'source': [start, end], 'tick': tick, 'gain_db': gain,
                                  'duration': len(clip)/RATE}
        print(f'{name}: tick {tick}, {len(clip)/RATE:.2f}s, peak {20*np.log10(np.max(np.abs(clip))):.1f} dBFS')
    encode(OUT / 'synthetic.ogg', track)
    (HERE / 'sources.json').write_text(json.dumps(manifest, indent=2)+'\n', encoding='utf-8')


if __name__ == '__main__':
    main()
