"""Derive server-side collision skeletons from the packaged PYMT bind/idle data.

Run: py -3 _dev/assets-source/build_corpse_skeletons.py
Uses the numpy dependency already used by import_mutants.py. Does not run Minecraft.
"""
import gzip
import io
import json
import struct
from pathlib import Path
import numpy as np

ROOT = Path(__file__).resolve().parents[2]
MODELS = ROOT / 'mods/05-project-y-content/src/main/resources/assets/projecty_mutants/models'
OUT = ROOT / 'mods/02-project-y-ai/src/main/resources/assets/examplemod/corpse'
LOCKED = {
    'flesh': {11, 13, 14},
}

def convert(path):
    stream = io.BytesIO(gzip.decompress(path.read_bytes()))
    def read(fmt):
        return struct.unpack('>' + fmt, stream.read(struct.calcsize('>' + fmt)))
    def integer():
        return read('i')[0]
    def string():
        return stream.read(read('H')[0]).decode()
    assert read('ii') == (0x50594D54, 1)
    count = integer()
    parents, inverse = [], []
    for _ in range(count):
        parents.append(integer())
        inverse.append(np.array(read('16f')).reshape(4, 4).T)
    bind_world = [np.linalg.inv(m) for m in inverse]
    # Keep full skinning data: bind pose floats above the origin for some
    # assets (snork bind feet +0.74 while idle crouches to -0.10). Grounding
    # and collision boxes must come from the posed idle mesh, not the bind.
    verts = []  # (bind xyz, [(bone, weight) x4])
    for _ in range(integer()):
        string()
        for _ in range(integer()):
            vertex = read('8f')
            links = [read('if') for _ in range(4)]
            verts.append(((vertex[0], vertex[1], vertex[2]), links))
        stream.read(integer() * 4)
    idle = None
    for _ in range(integer()):
        name = string()
        frames, _ = read('if')
        clip = np.array(read(str(frames * count * 7) + 'f')).reshape(frames, count, 7)
        if name == 'idle':
            idle = clip[0]
    assert idle is not None
    world = []
    for i in range(count):
        x, y, z, w = idle[i, 3:]
        matrix = np.array([[1-2*(y*y+z*z), 2*(x*y-z*w), 2*(x*z+y*w), idle[i, 0]],
                           [2*(x*y+z*w), 1-2*(x*x+z*z), 2*(y*z-x*w), idle[i, 1]],
                           [2*(x*z-y*w), 2*(y*z+x*w), 1-2*(x*x+y*y), idle[i, 2]],
                           [0, 0, 0, 1]])
        world.append(world[parents[i]] @ matrix if parents[i] >= 0 else matrix)
    skin = [world[i] @ inverse[i] for i in range(count)]
    inv_world = [np.linalg.inv(m) for m in world]
    points = [[] for _ in range(count)]
    min_y, max_y = float('inf'), -float('inf')
    for (bx, by, bz), links in verts:
        homo = np.array([bx, by, bz, 1.0])
        posed = np.zeros(3)
        for bone, weight in links:
            if weight == 0:
                continue
            posed += weight * (skin[bone] @ homo)[:3]
        min_y, max_y = min(min_y, posed[1]), max(max_y, posed[1])
        bone = max(links, key=lambda link: link[1])[0]
        local = (inv_world[bone] @ np.array([*posed, 1.0]))[:3]
        points[bone].append(local)
    # Animation skeletons contain fingers, facial features and helper bones.
    # Keep them for skinning, but combine small shapes with the nearest physical
    # ancestor so tiny masses do not fight the larger limb at every contact.
    height = max_y - min_y
    active = []
    for i in range(count):
        bounds = np.array(points[i]) if points[i] else np.zeros((1, 3))
        size = bounds.max(axis=0) - bounds.min(axis=0)
        active.append(bool(len(points[i]) >= 8 and max(size) > height * .12
                           and np.prod(size) > height ** 3 * .00015))
    assert any(active), path
    root = active.index(True)
    for i in range(count):
        if active[i] or not points[i]:
            continue
        parent = parents[i]
        while parent >= 0 and not active[parent]:
            parent = parents[parent]
        parent = root if parent < 0 else parent
        transform = np.linalg.inv(world[parent]) @ world[i]
        points[parent].extend((transform @ np.array([*point, 1]))[:3] for point in points[i])
    bones = []
    for i in range(count):
        bounds = np.array(points[i]) if active[i] else np.zeros((1, 3))
        low, high = bounds.min(axis=0), bounds.max(axis=0)
        half = np.maximum((high - low) * .5, .012)
        bone = dict(parent=parents[i], position=idle[i, :3].tolist(),
                    rotation=idle[i, 3:].tolist(), center=((low + high) * .5).tolist(),
                    half=half.tolist(), active=active[i])
        if i in LOCKED.get(path.stem, ()):
            bone['limit'] = [0.0, 0.0, 0.0]
        bones.append(bone)
    result = dict(minY=min_y, height=max_y-min_y, bones=bones)
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / (path.stem + '.json')).write_text(json.dumps(result, separators=(',', ':')) + '\n')
    print(path.stem, count, 'bones,', sum(b['active'] for b in bones), 'rigid bodies')


if __name__ == '__main__':
    for path in sorted(MODELS.glob('*.pymt')):
        convert(path)
