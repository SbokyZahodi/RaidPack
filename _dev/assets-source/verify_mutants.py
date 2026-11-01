"""Offline integration check of packaged mutant meshes, clips and resource references.

Run with Python 3: python _dev/assets-source/verify_mutants.py
Does not load Minecraft. Uses only the standard library.
"""
import gzip
import io
import json
import math
from pathlib import Path
import struct

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'mods/05-project-y-content/src/main/resources/assets'
BASE = ASSETS / 'projecty_mutants'


def world_positions(parents, transforms):
    """Compose the same local skeleton transforms used by the runtime renderer."""
    positions, rotations = [], []
    for parent, values in zip(parents, transforms):
        position = values[:3]
        norm = math.sqrt(sum(v * v for v in values[3:]))
        rotation = tuple(v / norm for v in values[3:])
        if parent >= 0:
            x, y, z, w = rotations[parent]
            px, py, pz = position
            tx, ty, tz = 2 * (y * pz - z * py), 2 * (z * px - x * pz), 2 * (x * py - y * px)
            position = (px + w * tx + y * tz - z * ty,
                        py + w * ty + z * tx - x * tz,
                        pz + w * tz + x * ty - y * tx)
            position = tuple(a + b for a, b in zip(positions[parent], position))
            qx, qy, qz, qw = rotation
            rotation = (w * qx + x * qw + y * qz - z * qy,
                        w * qy - x * qz + y * qw + z * qx,
                        w * qz + x * qy - y * qx + z * qw,
                        w * qw - x * qx - y * qy - z * qz)
        positions.append(position)
        rotations.append(rotation)
    return positions


def verify_snork_gait(name, poses):
    """Check facing, stable support, forward steps and continuous joints."""
    if name not in ('idle', 'walk', 'run'):
        return
    for frame, pose in enumerate(poses):
        forward = tuple(a-b for a, b in zip(pose[15], pose[0]))
        assert forward[2] > .3 and abs(forward[0]) < forward[2]*.2, ('snork faces sideways', name, frame)
    assert max(math.dist(a, b) for a, b in zip(poses[0], poses[-1])) < 1e-5, ('snork loop seam', name)
    support_speeds = []
    for bone in (3, 8, 23, 43):
        assert max(p[bone][0] for p in poses)-min(p[bone][0] for p in poses) < .001, ('snork limb drifts sideways', name, bone)
        heights = sorted(p[bone][1] for p in poses)
        support = [f for f in range(len(poses)-1)
                   if max(poses[f][bone][1], poses[f+1][bone][1]) <= heights[len(heights)//3]+1e-5]
        assert support, ('snork has no support', name, bone)
        if name == 'idle':
            assert max(math.dist(poses[0][bone], p[bone]) for p in poses) < 1e-5, ('snork idle contact drifts', bone)
        else:
            for frame in support:
                assert abs(poses[frame+1][bone][1]-poses[frame][bone][1]) < .001, ('snork support lifts', name, bone, frame)
                assert poses[frame+1][bone][2] < poses[frame][bone][2]-.001, ('snork steps backward', name, bone, frame)
            support_speeds.append(sum(poses[f+1][bone][2]-poses[f][bone][2] for f in support)/len(support))
    if support_speeds:
        assert max(support_speeds)-min(support_speeds) < .001, ('snork hands and feet skate at different speeds', name)
    for joint in (2, 7, 22, 42):
        assert max(math.dist(a[joint], b[joint]) for a, b in zip(poses, poses[1:])) < .2, ('snork joint flips', name, joint)
    buried = 0
    samples = 0
    for pose in poses:
        for hip, knee, foot in ((1, 2, 3), (6, 7, 8)):
            samples += 1
            if pose[knee][1] < pose[foot][1] - .12:
                buried += 1
    assert buried < samples * .2, ('snork knees fold through the feet', name, buried, samples)


def verify_boar_gait(name, poses):
    """Check physical support, not just a forward-facing head and valid quaternions."""
    hooves = (4, 9, 35, 40)
    if name == 'idle':
        for bone in hooves:
            heights = [pose[bone][1] for pose in poses]
            assert max(heights) - min(heights) < .01, ('boar idle hoof drifts', bone)
    elif name == 'walk':
        for bone in hooves:
            heights = sorted(pose[bone][1] for pose in poses)
            # Lowest third of the cycle is the planted part of the step.
            threshold = heights[len(heights) // 3]
            support = [frame for frame in range(len(poses) - 1)
                       if poses[frame][bone][1] <= threshold]
            planted = [poses[frame][bone][1] for frame in support]
            assert max(planted) - min(planted) < .06, ('boar support lifts', bone)
            dz = sum(poses[f + 1][bone][2] - poses[f][bone][2] for f in support) / len(support)
            assert dz < -.01, ('boar planted hoof does not move backward', bone, dz)
    elif name == 'run':
        for bone in (35, 40):
            assert max(pose[bone][1] for pose in poses) < .5, ('boar front hoof above body', bone)


def verify_krovosos_gait(name, poses):
    """Check facing, arm carriage, planted steps and seams of shipped clips."""
    if name not in ('idle', 'walk', 'run', 'attack', 'attack_move'):
        return
    for frame, pose in enumerate(poses):
        # The two facial tentacle roots lie in front of the head. Using the
        # face rather than pelvis tilt also covers the upright idle pose.
        face_z = (pose[15][2] + pose[16][2]) * .5 - pose[14][2]
        assert face_z > .1, ('krovosos faces backward', name, frame, face_z)
        if name in ('idle', 'walk', 'run'):
            # Judge the hands in the torso's forward plane, independent of
            # its lean/twist. A walking backswing is allowed; both arms must
            # not trail behind the chest throughout a run or idle loop.
            lateral = (pose[48][0] - pose[34][0], pose[48][2] - pose[34][2])
            length = math.hypot(*lateral)
            forward = (-lateral[1] / length, lateral[0] / length)
            minimum = {'idle': .03, 'walk': -.14, 'run': -.03}[name]
            for shoulder, elbow, hand in ((34, 35, 36), (48, 49, 50)):
                reach = ((pose[hand][0] - pose[shoulder][0]) * forward[0]
                         + (pose[hand][2] - pose[shoulder][2]) * forward[1])
                assert reach >= minimum, ('krovosos arm trails behind torso', name, frame, hand, reach)
                upper = tuple(a - b for a, b in zip(pose[shoulder], pose[elbow]))
                lower = tuple(a - b for a, b in zip(pose[hand], pose[elbow]))
                cosine = (sum(a * b for a, b in zip(upper, lower))
                          / math.dist(pose[shoulder], pose[elbow])
                          / math.dist(pose[hand], pose[elbow]))
                angle = math.degrees(math.acos(max(-1, min(1, cosine))))
                assert 80 <= angle <= 155, ('krovosos elbow overextended or folded', name, frame, elbow, angle)
    if name == 'idle':
        for foot in (3, 7):
            heights = [pose[foot][1] for pose in poses]
            assert max(heights) - min(heights) < .012, ('krovosos idle foot lifts', foot)
            assert max(math.dist(poses[0][foot], pose[foot]) for pose in poses) < .035, ('krovosos idle foot drifts', foot)
        for pose in poses:
            for shoulder, hand in ((34, 36), (48, 50)):
                assert pose[hand][1] < pose[shoulder][1] - .3, ('krovosos idle arm twisted', hand)
    if name in ('walk', 'run'):
        # Authored stance windows, excluding touchdown and toe-off. Height
        # percentiles cannot identify these: the toe also passes close to the
        # floor during recovery, while touchdown briefly has high vertical speed.
        windows = ({4: ((0, .24), (.90, 1)), 8: ((.44, .74),)} if name == 'walk'
                   else {4: ((.08, .28),), 8: ((.58, .78),)})
        for toe, spans in windows.items():
            support = [f for f in range(len(poses) - 1)
                       if any(start <= f / (len(poses) - 1) <= end for start, end in spans)]
            assert len(support) >= 4, ('krovosos has no planted stride', name, toe)
            for f in support:
                assert poses[f + 1][toe][2] < poses[f][toe][2] - .015, ('krovosos steps backward', name, toe, f)
                assert abs(poses[f + 1][toe][1] - poses[f][toe][1]) < .035, ('krovosos support lifts', name, toe, f)
    if name in ('idle', 'walk', 'run'):
        assert max(math.dist(a, b) for a, b in zip(poses[0], poses[-1])) < .012, ('krovosos loop seam', name)


def verify(path):
    data = io.BytesIO(gzip.decompress(path.read_bytes()))
    def read(fmt):
        return struct.unpack('>' + fmt, data.read(struct.calcsize('>' + fmt)))
    def integer():
        return read('i')[0]
    def string():
        return data.read(read('H')[0]).decode()
    assert data.read(4) == b'PYMT' and integer() == 1
    bones = integer()
    parents, bind = [], []
    for i in range(bones):
        parent = integer(); assert -1 <= parent < i
        matrix = read('16f')
        parents.append(parent)
        bind.append(tuple(-v for v in matrix[12:15]))
    for _ in range(integer()):
        namespace, texture = string().split(':')
        assert (ASSETS / namespace / texture).read_bytes()[:8] == b'\x89PNG\r\n\x1a\n'
        vertices = integer()
        for _ in range(vertices):
            assert all(math.isfinite(x) for x in read('8f'))
            total = 0
            for _ in range(4):
                bone, weight = read('if'); assert 0 <= bone < bones and 0 <= weight <= 1
                total += weight
            assert abs(total - 1) < .001
        indices = integer(); assert indices % 3 == 0
        assert all(0 <= index < vertices for index in read(str(indices) + 'i'))
    clips = set()
    boar_rig = None
    krovosos_rig = None
    snork = path.stem == 'snork'
    snork_rig = None
    if snork:
        snork_rig = json.loads((ROOT / 'mods/02-project-y-ai/src/main/resources/assets/examplemod/corpse/snork.json').read_text())
        assert len(snork_rig['bones']) == bones
    if path.stem == 'boar':
        boar_rig = json.loads((ROOT / 'mods/02-project-y-ai/src/main/resources/assets/examplemod/corpse/boar.json').read_text())
        assert len(boar_rig['bones']) == bones
    if path.stem == 'krovosos':
        krovosos_rig = json.loads((ROOT / 'mods/02-project-y-ai/src/main/resources/assets/examplemod/corpse/krovosos.json').read_text())
        assert len(krovosos_rig['bones']) == bones
    for _ in range(integer()):
        name = string(); clips.add(name)
        frames, rate = read('if'); assert frames > 0 and 0 < rate < 1
        matching, tested = 0, 0
        boar_poses = []
        snork_poses = []
        krovosos_poses = []
        for frame in range(frames):
            transforms = []
            for bone in range(bones):
                values = read('7f'); assert all(math.isfinite(x) for x in values)
                transforms.append(values)
                assert abs(sum(x*x for x in values[3:]) - 1) < .01
                if frame == 0 and parents[bone] >= 0:
                    rest = [bind[bone][j] - bind[parents[bone]][j] for j in range(3)]
                    tested += 1
                    matching += math.dist(rest, values[:3]) < .03
            if boar_rig is not None or snork or krovosos_rig is not None:
                positions = world_positions(parents, transforms)
            if krovosos_rig is not None:
                krovosos_poses.append(positions)
                if name == 'idle' and frame == 0:
                    for bone, values in zip(krovosos_rig['bones'], transforms):
                        assert math.dist(bone['position'], values[:3]) < 1e-6, 'krovosos corpse position differs'
                        assert math.dist(bone['rotation'], values[3:]) < 1e-6, 'krovosos corpse orientation differs'
            if snork and name in {'idle', 'walk', 'run'}:
                snork_poses.append(positions)
                if name == 'idle' and frame == 0:
                    for bone, values in zip(snork_rig['bones'], transforms):
                        assert math.dist(bone['position'], values[:3]) < 1e-6, 'snork corpse position differs'
                        assert math.dist(bone['rotation'], values[3:]) < 1e-6, 'snork corpse orientation differs'
            if boar_rig is not None:
                if name in {'idle', 'walk', 'run', 'attack', 'attack_move'}:
                    boar_poses.append(positions)
                    # PYMT boar bone 15 is the head, bone 0 the pelvis. Imported
                    # clips must face +Z, matching Minecraft yaw 0. Rotating only
                    # the root by 180 degrees reverses both the body and gait.
                    assert positions[15][2] > positions[0][2] + .5, (path.name, name, frame, 'backwards boar')
                if name == 'idle' and frame == 0:
                    for bone, values in zip(boar_rig['bones'], transforms):
                        assert math.dist(bone['position'], values[:3]) < 1e-6, 'boar corpse position differs'
                        assert math.dist(bone['rotation'], values[3:]) < 1e-6, 'boar corpse orientation differs'
        if boar_poses:
            verify_boar_gait(name, boar_poses)
        if snork_poses:
            verify_snork_gait(name, snork_poses)
        if krovosos_poses:
            verify_krovosos_gait(name, krovosos_poses)
        # Most non-root bones retain their local rest offsets. Adding the bind
        # positions a second time breaks this regression check on legacy clips.
        assert matching > tested * .6, (path.name, name, matching, tested)
    assert {'idle', 'walk', 'run', 'attack'} <= clips
    assert not data.read()


if __name__ == '__main__':
    models = sorted((BASE / 'models').glob('*.pymt'))
    assert len(models) == 10
    for model in models:
        verify(model)
        egg = ASSETS / 'examplemod/models/item' / f'mutant_{model.stem}_spawn_egg.json'
        assert json.loads(egg.read_text())['parent'] == 'minecraft:item/template_spawn_egg'
    for event in json.loads((BASE / 'sounds.json').read_text()).values():
        for sound in event['sounds']:
            namespace, name = sound.split(':')
            assert (ASSETS / namespace / 'sounds' / (name + '.ogg')).read_bytes()[:4] == b'OggS'
    print('Verified 10 mutant models: bone offsets, weights, clips, textures, eggs and sounds; boar facing, hoof support and corpse alignment; snork gait; krovosos facing, arm carriage, elbow limits, planted strides, loop seams and corpse alignment.')
