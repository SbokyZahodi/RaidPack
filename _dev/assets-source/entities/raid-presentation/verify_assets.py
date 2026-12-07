"""Offline validation of exported geometry, material references and encoded spatial audio."""
from pathlib import Path
import argparse
import json
import subprocess
import numpy as np
from PIL import Image

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[3]
ASSETS=ROOT/'mods/02-project-y-ai/src/main/resources/assets/examplemod'
CORE=ROOT/'mods/01-project-y-core/src/main/resources/assets/examplemod'
parser=argparse.ArgumentParser()
parser.add_argument('--ffmpeg',required=True)
args=parser.parse_args()
counts={}
for name in ('air_cargo','rift_stabilizer','cargo_canopy'):
    runtime=ASSETS/f'models/events/{name}.mesh.json'
    assert runtime.read_bytes()==(HERE/f'{name}.mesh.json').read_bytes(),f'{name}: stale source/runtime export'
    data=json.loads(runtime.read_text())
    assert data['units']=='metres' and data['format']==1
    vertices=[]
    for face in data['faces']:
        assert len(face['v'])==4 and len(face['color'])==3
        for v in face['v']:
            assert len(v)==8 and np.isfinite(v).all()
            assert 0<=v[3]<=1 and 0<=v[4]<=1
            assert abs(np.linalg.norm(v[5:])-1)<1e-5
            vertices.append(v[:3])
    vertices=np.array(vertices)
    assert vertices[:,1].min()>=-.001,f'{name}: geometry below its support plane'
    lo,hi=vertices.min(axis=0),vertices.max(axis=0)
    if name=='rift_stabilizer':
        assert 2.2<=hi[1]<=2.23 and max(hi[0]-lo[0],hi[2]-lo[2])<1.8
    if name=='air_cargo': assert hi[1]<1.1 and hi[0]-lo[0]<1.7
    if name=='cargo_canopy': assert 4.8<hi[0]-lo[0]<5.0 and hi[1]<5.0
    counts[name]=len(data['faces'])
    print(name,len(data['faces']),'quads, bounds',lo.round(3).tolist(),hi.round(3).tolist())
assert Image.open(ASSETS/'textures/events/field_equipment.png').size==(1024,1024)
for texture in ('corona','smoke','dust','accretion'):
    im=Image.open(ASSETS/f'textures/events/{texture}.png')
    assert im.mode=='RGBA' and np.array(im)[:,:,3].min()==0

manifest=json.loads((ROOT/'_dev/assets-source/audio/raid-events/presentation-audio.json').read_text())
sound_json=json.loads((CORE/'sounds.json').read_text(encoding='utf-8'))
languages=[json.loads((CORE/f'lang/{lang}.json').read_text(encoding='utf-8')) for lang in ('ru_ru','en_us')]
for name,info in manifest.items():
    path=CORE/f'sounds/events/{name}.ogg'
    entry=sound_json[name]
    assert entry['sounds'][0]['name']=='examplemod:events/'+name
    assert entry['sounds'][0]['attenuation_distance']>0
    for language in languages: assert '?' not in language[entry['subtitle']]
    probe=Path(args.ffmpeg).with_name('ffprobe.exe' if Path(args.ffmpeg).suffix=='.exe' else 'ffprobe')
    metadata=json.loads(subprocess.check_output([str(probe),'-v','error','-select_streams','a:0','-show_entries',
                                               'stream=channels,sample_rate,codec_name','-of','json',str(path)]))['streams'][0]
    assert metadata=={'codec_name':'vorbis','sample_rate':'44100','channels':1},(name,metadata)
    raw=subprocess.check_output([args.ffmpeg,'-v','error','-i',str(path),'-f','f32le','-acodec','pcm_f32le','pipe:1'])
    pcm=np.frombuffer(raw,dtype='<f4')
    assert abs(len(pcm)/44100-info['duration'])<.02
    assert np.isfinite(pcm).all() and np.max(abs(pcm))<.96
    if info['loop']:
        seam=abs(float(pcm[0]-pcm[-1]))
        # A loop's join must remain within ordinary sample changes, not a click.
        assert seam<max(.03,float(np.quantile(abs(np.diff(pcm)),.999))*2),(name,seam)
    print(name,'encoded mono Vorbis, duration/peak/loop boundary verified')
print('All event exports, bounds, normals, UVs, masks, subtitles and nine spatial sound assets passed.')
