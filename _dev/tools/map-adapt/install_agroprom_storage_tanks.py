"""Replace the two surveyed safezone tanks with the authored Project Y fixture.

Dry-run by default. First install/inspect the west tank as a full-scale sample,
then install the east one. Reuses the guarded, journaled safezone transaction.
"""
import argparse
import hashlib
import json
import math
from pathlib import Path
import zipfile

import rebuild_agroprom_safezone as core
from dress_agroprom import AIR,PLANTS,INSTANCE,state
from nbtlib import get

SOURCE=Path(__file__).resolve().parents[2]/'assets-source/structures/agroprom-tanks'
MESH='assets/examplemod/structures/agroprom_storage_tank.mesh.json'
TEXTURE='assets/examplemod/textures/block/agroprom_storage_tank.png'
ANCHOR='examplemod:agroprom_storage_tank'
PART='examplemod:agroprom_storage_tank_part'


def has_collision(x,y,z):
    # Same physical profile as StorageTankGeometry; each strip is 1/16 m.
    for strip in range(16):
        dz=z+(strip+.5)/16-7
        for radius in ((6.8,6.9) if y==0 else (6.8,)):
            if abs(dz)>=radius:continue
            reach=math.sqrt(radius*radius-dz*dz)
            xa,xb=max(0,7-x-reach),min(1,7-x+reach)
            if xb-xa<1e-7:continue
            dx=x+(xa+xb)/2-7
            surface=.18 if radius>6.8 else 6.75+.5*(1-min(1,math.hypot(dx,dz)/6.8))
            if min(1,surface-y)>1e-7:return True
    return False


def installed_asset():
    mesh=(SOURCE/'agroprom_storage_tank.mesh.json').read_bytes()
    texture=(SOURCE/'agroprom_storage_tank.png').read_bytes()
    for path in (INSTANCE/'mods').glob('*.jar'):
        with zipfile.ZipFile(path) as jar:
            if MESH not in jar.namelist():continue
            assert jar.read(MESH)==mesh and jar.read(TEXTURE)==texture,('Installed assets differ',path)
            assert 'com/example/examplemod/content/structures/StorageTankBlockEntity.class' in jar.namelist()
            return {'jar':str(path),'mesh_sha256':hashlib.sha256(mesh).hexdigest(),
                    'texture_sha256':hashlib.sha256(texture).hexdigest()}
    raise RuntimeError('Build and deploy the authored tank fixture before placing its blocks')


class Tanks(core.Safezone):
    def tank(self,cx,turn):
        cz=2752
        expected={(cx-7+x,71+y,cz-7+z) for x in range(14) for y in range(7) for z in range(14)
                  if get(self.view.block((cx-7+x,71+y,cz-7+z)),'Name')=='minecraft:netherrack'}
        assert len(expected)==1092,('Original tank has changed or already replaced',cx,len(expected))
        for q in expected:self.b(*q,'air')
        count=0
        for x in range(14):
            for y in range(8):
                for z in range(14):
                    if not has_collision(x,y,z):continue
                    q=cx-7+x,71+y,cz-7+z
                    old=get(self.view.block(q),'Name')
                    assert old in AIR|PLANTS|{'minecraft:netherrack'},('Tank would overwrite scenery',q,old)
                    assert q not in self.view.entities,('Tank would overwrite entity',q)
                    if y==0:
                        support=get(self.view.block((q[0],70,q[2])),'Name')
                        assert support not in AIR and not support.startswith('framedblocks:'),('Tank foot has no full foundation',q,support)
                    self.b(*q,PART,part_x=x,part_y=y,part_z=z)
                    count+=1
        anchor=cx,71,cz
        self.put(anchor,state(ANCHOR),{'id':(8,ANCHOR),'x':(3,cx),'y':(3,71),'z':(3,cz),
                                       'turn':(3,turn),'keepPacked':(1,0)})
        self.features.update(authored_tanks_installed=1,native_tank_parts=count,original_tank_cells_replaced=len(expected),
                             circumference_segments=96)
        self.roofs=json.loads(max(core.BACKUPS.glob('agroprom-safezone-refine-*/report.json'),
                                  key=lambda p:p.stat().st_mtime).read_text(encoding='utf8'))['roofs']
        return self.finish()

    def tanks_sample(self):
        self.check_revision()
        return self.tank(-5405,0)

    def tanks_finish(self):
        self.check_revision()
        assert get(self.view.block((-5405,71,2752)),'Name')==ANCHOR,'Inspect/install the west sample first'
        return self.tank(-5390,2)


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--mode',choices=['tanks_sample','tanks_finish'],default='tanks_sample')
    p.add_argument('--apply',action='store_true')
    args=p.parse_args()
    receipt=installed_asset() if args.apply else None
    core.Safezone=Tanks
    result=core.run(args.mode,args.apply)
    if args.apply:
        (Path(result['backup'])/'asset-verification.json').write_text(json.dumps(receipt,indent=2),encoding='utf8')
