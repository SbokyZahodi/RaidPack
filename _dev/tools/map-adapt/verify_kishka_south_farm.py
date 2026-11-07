"""Reread southern farm cells and inspect actual BlueMap ridge/material batches."""
import gzip,json,math,argparse
from pathlib import Path
from dress_agroprom import WorldView,INSTANCE
from nbtlib import read_nbt,write_nbt
import verify_vehicle_cemetery as mesh
import verify_depot_surroundings as batches

def verify(backup):
    rows=json.loads(gzip.decompress((backup/'block-journal.json.gz').read_bytes()))
    v=WorldView(INSTANCE/'saves/projecty-world')
    for row in rows:
        q=tuple(row['pos']);b=read_nbt(write_nbt('',row['after']))[1]
        be=read_nbt(write_nbt('',row['after_entity']))[1] if row['after_entity'] else None
        assert v.block(q)==b and v.entities.get(q)==be,('world mismatch',q)
    mesh.ROOT=Path(__file__).resolve().parents[1]/'bluemap/.local/web/maps/kishka';batches.ROOT=mesh.ROOT
    expected={(x,68,z) for x in range(-2896,-2862) for z in (3877,3878)}
    tiles={(math.floor((x-2)/32),math.floor((z-2)/32)) for x,y,z in expected}
    actual=set();materials={}
    for tx,tz in tiles:
        actual.update(mesh.positions(tx,tz))
        counts,_,_=batches.materials(mesh.tile_path(tx,tz),tx,tz)
        for k,n in counts.items():materials[k]=materials.get(k,0)+n
    assert expected<=actual,('missing ridge',len(expected-actual),sorted(expected-actual)[:5])
    for token in ('deepslate_tiles','spruce','hay_block','bricks'):
        assert any(token in k and n>0 for k,n in materials.items()),('material missing',token)
    receipt=dict(saved_cells=len(rows),ridge_vertices=len(expected),tiles=len(tiles),materials={k:n for k,n in materials.items() if any(t in k for t in ('deepslate','spruce','hay','bricks'))},game_tested=False,lighting='approximate offline')
    (backup/'bluemap-verification.json').write_text(json.dumps(receipt,indent=2),encoding='utf8');print(json.dumps(receipt))
if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('backup',type=Path);verify(p.parse_args().backup)
