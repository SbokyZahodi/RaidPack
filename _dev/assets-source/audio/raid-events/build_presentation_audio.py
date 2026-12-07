"""Build event foley from real CC0 recordings. No synthesized noise/tone layers.

Original HQ previews, source pages, licenses and hashes: sources-recorded/.
Processing: excerpts, mono, DC removal, restrained gain and crossfaded loop
joins. Only a 25 Hz rumble filter and 12 kHz anti-hiss ceiling are applied;
no radio bandpass, distortion, added noise, modulation or artificial reverb.
"""
from pathlib import Path
import argparse
import hashlib
import json
import shutil
import subprocess
import numpy as np

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[3]
SOURCE=HERE/'sources-recorded'
OUT=ROOT/'mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/events'
RATE=44100
parser=argparse.ArgumentParser()
parser.add_argument('--ffmpeg',default=shutil.which('ffmpeg'))
args=parser.parse_args()
if not args.ffmpeg: raise SystemExit('Pass --ffmpeg <path to ffmpeg.exe>')
manifest={}
source_manifest={entry['file']:entry for entry in json.loads((SOURCE/'sources.json').read_text(encoding='utf-8'))}
cache={}

def load(name):
    if name not in cache:
        path=SOURCE/(name+'.mp3')
        expected=source_manifest[path.name]['sha256']
        assert hashlib.sha256(path.read_bytes()).hexdigest()==expected,(name,'source has changed')
        raw=subprocess.check_output([args.ffmpeg,'-v','error','-i',str(path),'-ac','1','-ar',str(RATE),
                                     '-af','highpass=f=25,lowpass=f=12000','-f','f32le','pipe:1'])
        cache[name]=np.frombuffer(raw,dtype='<f4').astype(np.float64)
    return cache[name]

def excerpt(name,start,duration):
    wave=load(name)[round(start*RATE):round((start+duration)*RATE)].copy()
    assert len(wave)==round(duration*RATE),(name,'excerpt exceeds the recording')
    return wave

def loop(wave,crossfade=.25):
    n=round(crossfade*RATE)
    angle=np.linspace(0,np.pi/2,n)
    join=wave[-n:]*np.cos(angle)+wave[:n]*np.sin(angle)
    return np.concatenate((wave[n:-n],join))

def gain(wave,db): return wave*10**(db/20)

def rms_match(wave,db,ceiling=.68):
    scale=10**(db/20)/max(np.sqrt(np.mean(wave*wave)),1e-9)
    return wave*min(scale,ceiling/max(abs(wave)))

def mix(layers,duration):
    result=np.zeros(round(duration*RATE))
    for wave,at in layers:
        start=round(at*RATE); count=min(len(wave),len(result)-start)
        result[start:start+count]+=wave[:count]
    return result

def fade(wave,attack=.004,release=.08):
    wave=wave.copy();a=round(attack*RATE);r=round(release*RATE)
    wave[:a]*=np.linspace(0,1,a);wave[-r:]*=np.linspace(1,0,r)
    return wave

def write(name,wave,sources,is_loop=False,peak=None,notes=''):
    wave=wave-np.mean(wave)
    if peak is not None: wave*=peak/max(np.max(abs(wave)),1e-9)
    if not is_loop: wave=fade(wave)
    assert np.isfinite(wave).all() and np.max(abs(wave))<=.81
    subprocess.run([args.ffmpeg,'-v','error','-y','-f','f32le','-ar',str(RATE),'-ac','1','-i','pipe:0',
                    '-c:a','libvorbis','-q:a','6',str(OUT/(name+'.ogg'))],input=wave.astype('<f4').tobytes(),check=True)
    manifest[name]={'duration':len(wave)/RATE,'mono':True,'loop':is_loop,'basis':'real recordings; no synthesis',
                    'sources':sources,'processing':notes,
                    'peak_dbfs':round(float(20*np.log10(max(abs(wave)))),2),
                    'rms_dbfs':round(float(20*np.log10(np.sqrt(np.mean(wave*wave)))),2)}
    print(name,manifest[name]['duration'],'s, RMS',manifest[name]['rms_dbfs'],'dBFS')

# Closely recorded rotor, retaining real blade pulses and engine harmonics.
# The moving game source supplies approach/departure, not a fake tremolo layer.
rotor=loop(excerpt('helicopter_hover',13,13),.35)
write('airdrop_rotor',rms_match(rotor,-19),['helicopter_hover.mp3'],True,
      notes='13.0–26.0 s; 350 ms loop crossfade; RMS -19 dBFS, peak ceiling .68')

# Sparse real fabric motion. Quiet in the mix, attached to the canopy, no continuous hiss bed.
fabric=loop(excerpt('fabric_flag',8,8),.30)
write('airdrop_canopy',rms_match(fabric,-28,ceiling=.45),['fabric_flag.mp3'],True,
      notes='8.0–16.0 s; 300 ms loop crossfade; RMS -28 dBFS')
fold=fade(excerpt('fabric_flag',.03,2.5),.006,.35)
write('airdrop_fabric_settle',fold,['fabric_flag.mp3'],peak=.38,
      notes='0.03–2.53 s; original cloth gesture, final 350 ms fade')

# One damped physical thud with a small recorded latch/body response. Neither
# an explosion nor a synth bass drop; the metal layer remains well below the load.
thud=excerpt('damped_thud',1.55,.47)
thud=thud*.63/max(abs(thud))
metal=excerpt('metal_drop',.03,.70)
metal=metal*.10/max(abs(metal))
impact=mix([(thud,0),(metal,.04)],1.20)
write('airdrop_land',impact,['damped_thud.mp3','metal_drop.mp3'],peak=.70,
      notes='Damped book/wood impact 1.55–2.02 s; sheet metal 0.03–0.73 s at low gain, delayed 40 ms')

# A real geared electric motor is the common physical source for both states.
# Idle and load differ in level, not in added oscillators or noise. Source is
# already pitched by its recorder; do not add another pitch/time alteration.
idle=loop(excerpt('geared_motor',8,12),.20)
running=loop(excerpt('geared_motor',20,12),.20)
write('rift_idle',rms_match(idle,-31),['geared_motor.mp3'],True,
      notes='8–20 s; 200 ms crossfade; RMS -31 dBFS')
write('rift_running',rms_match(running,-26),['geared_motor.mp3'],True,
      notes='20–32 s; 200 ms crossfade; RMS -26 dBFS')

breaker=excerpt('power_breaker',1.32,.8)
breaker=breaker*.45/max(abs(breaker))
motor_start=fade(excerpt('geared_motor',.02,2.0),.07,.30)
motor_start=rms_match(motor_start,-29)
write('rift_start',mix([(breaker,0),(motor_start,.07)],2.35),
      ['power_breaker.mp3','geared_motor.mp3'],peak=.48,
      notes='Real 50 A breaker 1.32–2.12 s and motor start 0.02–2.02 s; no pitch sweep')

relay=excerpt('circuit_breaker',0,.55)
write('rift_wave',relay,['circuit_breaker.mp3'],peak=.25,
      notes='Original brief circuit-breaker action; no warning drone or burst')

# The recording includes an actual slowing motor. It retains its own inertia.
coast=excerpt('geared_motor',48.8,3.85)
coast=rms_match(coast,-29,ceiling=.32)
relay=relay*.11/max(abs(relay))
write('rift_finish',mix([(coast,0),(relay,.03)],4.05),['geared_motor.mp3','circuit_breaker.mp3'],
      notes='48.8–52.65 s real motor coast-down; quiet disconnect click, no synthesized tail')

(HERE/'presentation-audio.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
