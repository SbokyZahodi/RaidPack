"""Build anomaly cues from Audio Expansion 1.1.6 recordings, without synthetic tones.

Sources: Audio Expansion/Selections/Anomalies/gamedata/sounds/anomaly/.
Use the same private-project asset policy as the existing blowout/UI imports.
Python 3 + ffmpeg. Processing stays in memory; sources.json records provenance.
"""
from array import array
import hashlib
import json
import math
from pathlib import Path
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[4]
HERE = Path(__file__).resolve().parent
OUT = ROOT / 'mods/09-project-y-anomalies/src/main/resources/assets/examplemod/sounds/anomalies'
RATE = 44100
# output, source, start, duration, lowpass, RMS. Whole natural transient + short tail.
CLIPS = [
    ('impacts/electra_1', 'electra_blast', 0, 1.5, 10500, .18),
    ('impacts/electra_2', 'electra_blast1', 0, 1.5, 10500, .18),
    ('impacts/kissel_1', 'buzz_hit', 0, .8, 7800, .13),
    ('impacts/kissel_2', 'bfuzz_hit', 0, .8, 7800, .13),
    ('impacts/carousel_1', 'anomaly_mincer_blowout', 0, 2.2, 6500, .17),
    ('impacts/carousel_2', 'gravity_whirlgig', 0, 2.2, 6500, .17),
    ('impacts/trampoline_1', 'anomaly_gravy_blast', 0, 1.3, 8000, .18),
    ('impacts/trampoline_2', 'gravity_springboard', 0, 1.3, 8000, .18),
    ('impacts/steam_1', 'steam_blowout', 0, .8, 9500, .14),
    ('impacts/steam_2', 'steam_hit', 0, .8, 9500, .14),
    ('impacts/funnel_1', 'gravi_blowout', 0, 2.0, 5800, .19),
    ('impacts/funnel_2', 'gravi_blowout1', 0, 2.0, 5800, .19),
    ('impacts/lighter_1', 'zhar_blow', 0, 2.3, 10000, .18),
    ('impacts/lighter_2', 'fireball_blow', 0, 2.3, 10000, .18),
    ('impacts/blackhole_1', 'teleport_work_1', 0, 2.6, 7500, .17),
    ('impacts/blackhole_2', 'teleport_work_2', 0, 2.6, 7500, .17),
    ('field/electra', 'electra_idle', 0, 3.5, 8000, .065),
    ('field/kissel', 'buzz_idle', 0, 4.5, 7000, .065),
    ('field/carousel', 'gravi_idle00', 0, 4, 5500, .065),
    ('field/trampoline', 'gravi_rumble1', 0, 2, 6000, .065),
    ('field/steam', 'steam_idle', 0, 2.8, 8500, .065),
    ('field/funnel', 'gravi_idle00', 4, 3.5, 5000, .075),
    ('field/lighter', 'fire_idle', 0, 2.3, 8000, .065),
    ('field/blackhole', 'teleport_idle', 0, 3.5, 7000, .065),
]


def run(command, data=None):
    return subprocess.run(command, input=data, capture_output=True, check=True).stdout


def main():
    ffmpeg = shutil.which('ffmpeg')
    if not ffmpeg:
        raise SystemExit('ffmpeg required')
    originals = []
    for source in sorted({clip[1] for clip in CLIPS}):
        path = HERE / 'sources' / (source + '.ogg')
        originals.append({'file': path.name,
                          'archive_path': 'Audio Expansion/Selections/Anomalies/gamedata/sounds/anomaly/' + path.name,
                          'sha256': hashlib.sha256(path.read_bytes()).hexdigest()})
    for name, source, start, duration, cutoff, target in CLIPS:
        pcm = array('f')
        pcm.frombytes(run([ffmpeg, '-v', 'error', '-i', str(HERE / 'sources' / (source + '.ogg')),
                           '-af', f'atrim=start={start},asetpts=PTS-STARTPTS,highpass=f=35,lowpass=f={cutoff}',
                           '-ac', '1', '-ar', str(RATE), '-f', 'f32le', 'pipe:1']))
        peak = max(map(abs, pcm), default=0)
        if peak < .001:
            raise ValueError('Silent recording: ' + source)
        if name.startswith('impacts/'):
            # Remove recording lead-in so the impact starts with server contact.
            first = next(i for i, sample in enumerate(pcm) if abs(sample) >= peak * .04)
            pcm = pcm[max(0, first - int(.004 * RATE)):]
        pcm = pcm[:int(duration * RATE)]
        rms = math.sqrt(sum(sample * sample for sample in pcm) / len(pcm))
        if rms < .001:
            raise ValueError('Silent crop: ' + name)
        gain = min(target / rms, .78 / max(map(abs, pcm)))
        fade_in = .004 if name.startswith('impacts/') else .10
        fade_out = .12 if name.startswith('impacts/') else .25
        for i in range(len(pcm)):
            envelope = min(1, i / (RATE * fade_in), (len(pcm) - 1 - i) / (RATE * fade_out))
            pcm[i] *= gain * max(0, envelope)
        output = OUT / (name + '.ogg')
        output.parent.mkdir(parents=True, exist_ok=True)
        run([ffmpeg, '-v', 'error', '-y', '-f', 'f32le', '-ar', str(RATE), '-ac', '1', '-i', 'pipe:0',
             '-c:a', 'libvorbis', '-q:a', '5', str(output)], pcm.tobytes())
        print(name, f'{len(pcm) / RATE:.2f}s')
    manifest = {'archive': 'Audio_Expansion.8.7z', 'pack': 'Audio Expansion 1.1.6',
                'author_from_fomod': 'Ani HVX - GSC',
                'usage': 'Same private-project usage as existing Audio Expansion assets; no standalone redistribution.',
                'processing': 'Mono 44100 Hz Vorbis q5. 35 Hz highpass, per-clip lowpass, RMS matching, peak <= 0.78, fades. No synthesized layers.',
                'originals': originals,
                'clips': [dict(zip(('output', 'source', 'start', 'duration', 'lowpass', 'rms'), clip)) for clip in CLIPS]}
    (HERE / 'sources.json').write_text(json.dumps(manifest, indent=2) + '\n', encoding='utf-8')


if __name__ == '__main__':
    main()
