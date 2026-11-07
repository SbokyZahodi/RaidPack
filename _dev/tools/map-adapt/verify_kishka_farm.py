"""Verify the saved farm journal and the actual BlueMap ridge/materials, offline."""
import argparse
import gzip
import json
import math
from pathlib import Path
from nbtlib import read_nbt, write_nbt
from dress_agroprom import WorldView, INSTANCE
import verify_vehicle_cemetery as mesh
import verify_depot_surroundings as batches


def verify(backup):
    mesh.ROOT=Path(__file__).resolve().parents[1]/'bluemap/.local/web/maps/kishka'
    batches.ROOT=mesh.ROOT
    rows=json.loads(gzip.decompress((backup/'block-journal.json.gz').read_bytes()))
    v=WorldView(INSTANCE/'saves/projecty-world')
    for row in rows:
        q=tuple(row['pos']);b=read_nbt(write_nbt('',row['after']))[1]
        e=read_nbt(write_nbt('',row['after_entity']))[1] if row['after_entity'] else None
        assert v.block(q)==b and v.entities.get(q)==e, q
    expected={(x,70.5,z) for x in range(-2870,-2836) for z in (3628,3629)}
    tiles={(math.floor((x-2)/32),math.floor((z-2)/32)) for x,y,z in expected}
    actual=set();used={}
    for tx,tz in tiles:
        actual.update(mesh.positions(tx,tz))
        counts,_,_=batches.materials(mesh.tile_path(tx,tz),tx,tz)
        for k,n in counts.items():used[k]=used.get(k,0)+n
    assert expected<=actual, ('Missing ridge vertices',len(expected-actual),sorted(expected-actual)[:8])
    for token in ('nether_brick','spruce','hay_block','wheat','potatoes'):
        assert any(token in k and n>0 for k,n in used.items()), ('Missing authored material',token)
    config=json.loads((mesh.ROOT.parents[2]/'config/maps/kishka.conf').read_text(encoding='utf8'))
    assert config['ignore-missing-light-data'] is False
    receipt=dict(saved_cells=len(rows),ridge_vertices=len(expected),mesh_tiles=len(tiles),
                 material_vertices={k:n for k,n in used.items() if any(t in k for t in ('nether_brick','spruce','hay_block','wheat','potatoes'))},
                 approximate_offline_lighting=True,game_tested=False)
    (backup/'bluemap-verification.json').write_text(json.dumps(receipt,indent=2),encoding='utf8')
    print(json.dumps(receipt))


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('backup',type=Path)
    verify(parser.parse_args().backup)
