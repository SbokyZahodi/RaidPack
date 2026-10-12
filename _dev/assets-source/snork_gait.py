"""Bake a forward crawling gait into the legacy snork skeleton, offline only.

The source limb keys and the model's unrotated bind offsets disagree. Changing
quaternion signs independently hides one bad joint while twisting another.
Keep the source crouched torso pose and solve each two-bone limb against a planted
contact instead; runtime interpolation and skinning need no special cases.
"""
import math

import numpy as np


def rotation_matrix(quaternion):
    x, y, z, w = quaternion / np.linalg.norm(quaternion)
    return np.array([[1-2*(y*y+z*z), 2*(x*y-z*w), 2*(x*z+y*w)],
                     [2*(x*y+z*w), 1-2*(x*x+z*z), 2*(y*z-x*w)],
                     [2*(x*z-y*w), 2*(y*z+x*w), 1-2*(x*x+y*y)]])


def quaternion(matrix):
    """Convert an orthogonal rotation matrix to normalized XYZW."""
    trace = np.trace(matrix)
    if trace > 0:
        s = math.sqrt(trace + 1) * 2
        result = np.array([(matrix[2, 1]-matrix[1, 2])/s,
                           (matrix[0, 2]-matrix[2, 0])/s,
                           (matrix[1, 0]-matrix[0, 1])/s, s/4])
    else:
        i = int(np.argmax(np.diag(matrix)))
        j, k = (i+1) % 3, (i+2) % 3
        s = math.sqrt(1 + matrix[i, i]-matrix[j, j]-matrix[k, k]) * 2
        result = np.zeros(4)
        result[i] = s/4
        result[j] = (matrix[j, i]+matrix[i, j])/s
        result[k] = (matrix[k, i]+matrix[i, k])/s
        result[3] = (matrix[k, j]-matrix[j, k])/s
    return result / np.linalg.norm(result)


def swing(source, target):
    """Shortest rotation between directions, without a roll around the limb."""
    source = source / np.linalg.norm(source)
    target = target / np.linalg.norm(target)
    dot = float(np.clip(np.dot(source, target), -1, 1))
    if dot < -.999999:
        axis = np.cross(source, [0., 1., 0.])
        if np.linalg.norm(axis) < 1e-6:
            axis = np.cross(source, [1., 0., 0.])
        return rotation_matrix(np.array([*(axis/np.linalg.norm(axis)), 0.]))
    return rotation_matrix(np.array([*np.cross(source, target), 1+dot]))


def compose(parents, translations, rotations):
    positions, matrices = [], []
    for i, parent in enumerate(parents):
        local = rotation_matrix(rotations[i])
        if parent < 0:
            positions.append(translations[i].copy())
            matrices.append(local)
        else:
            positions.append(positions[parent] + matrices[parent] @ translations[i])
            matrices.append(matrices[parent] @ local)
    return np.array(positions), np.array(matrices)


def contact(phase, stride, lift):
    """Support travels backward; recovery lifts the contact and returns forward."""
    phase %= 1
    support = .62
    if phase < support:
        return stride * (.5-phase/support), 0.
    t = (phase-support) / (1-support)
    smooth = t*t*(3-2*t)
    return stride * (smooth-.5), lift * math.sin(math.pi*t)**2


def solve_limb(parents, translations, rotations, upper, lower, tip, target, pole):
    positions, matrices = compose(parents, translations, rotations)
    origin = positions[upper]
    a, b = np.linalg.norm(translations[lower]), np.linalg.norm(translations[tip])
    direction = target-origin
    distance = np.linalg.norm(direction)
    direction /= distance
    distance = float(np.clip(distance, abs(a-b)+1e-5, a+b-1e-5))
    pole = np.asarray(pole, dtype=float)
    bend = pole - direction*np.dot(pole, direction)
    bend /= np.linalg.norm(bend)
    along = (a*a-b*b+distance*distance)/(2*distance)
    joint = origin + direction*along + bend*math.sqrt(max(0., a*a-along*along))
    target = origin + direction*distance
    parent_matrix = matrices[parents[upper]]
    world_upper = swing(translations[lower], joint-origin)
    world_lower = swing(translations[tip], target-joint)
    rotations[upper] = quaternion(parent_matrix.T @ world_upper)
    rotations[lower] = quaternion(world_upper.T @ world_lower)
    # Level the feet and palms. Child offsets define the bind contact direction.
    children = [i for i, parent in enumerate(parents) if parent == tip]
    forward = np.mean(translations[children], axis=0)
    rotations[tip] = quaternion(world_lower.T @ swing(forward, np.array([0., 0., 1.])))


def bake(clip, bones, running, idle=False, rest=None):
    rest = rest if rest is not None else clip
    translations = np.repeat(rest.translations[:1], clip.frames, axis=0)
    rotations = np.repeat(rest.rotations[:1], clip.frames, axis=0)
    ids = {bone.name: bone.id for bone in bones}
    parents = [bone.parent_id for bone in bones]
    pelvis, head = ids['bip01_pelvis'], ids['bip01_head']
    # Preserve the crouch pitch while removing the legacy sideways torso roll.
    for name in ('pelvis', 'spine', 'spine1', 'spine2', 'neck', 'head'):
        bone = ids['bip01_'+name]
        translations[:, bone, 0] = 0.
        rotations[:, bone, 1:3] = 0.
        rotations[:, bone] /= np.linalg.norm(rotations[:, bone], axis=1, keepdims=True)
    # Native loops duplicate their first frame at the end.
    for frame in range(clip.frames):
        phase = frame / (clip.frames-1)
        t, r = translations[frame], rotations[frame]
        positions, matrices = compose(parents, t, r)
        forward = positions[head]-positions[pelvis]
        yaw = -math.atan2(forward[0], forward[2])
        c, s = math.cos(yaw), math.sin(yaw)
        heading = np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])
        r[pelvis] = quaternion(heading @ matrices[pelvis])
        t[pelvis] = [0., .44
                    + (0. if idle else .025 if running else .012)*math.cos(phase*4*math.pi), 0.]
        # Fingers/toes use the neutral bind shape; forearm helpers must follow
        # the solved elbow rather than retaining incompatible source twists.
        for bone in bones:
            if 'finger' in bone.name or 'toe' in bone.name:
                t[bone.id] = bone.position
                r[bone.id] = [0., 0., 0., 1.]
        for side in ('l', 'r'):
            clavicle = ids[f'bip01_{side}_clavicle']
            t[clavicle] = bones[clavicle].position
            _, matrices = compose(parents, t, r)
            r[clavicle] = quaternion(matrices[parents[clavicle]].T)
        for side, offset, sign in (('l', 0., -1), ('r', .5, 1)):
            z, lift = contact(phase+offset, .65 if running else .48,
                              .16 if running else .10)
            if idle: z, lift = 0., 0.
            solve_limb(parents, t, r, ids[f'bip01_{side}_thigh'],
                       ids[f'bip01_{side}_calf'], ids[f'bip01_{side}_foot'],
                       np.array([sign*.25, .14+lift, -.30+z]), [0., 0., 1.])
            z, lift = contact(phase+offset+.5, .65 if running else .48,
                              .12 if running else .07)
            if idle: z, lift = 0., 0.
            solve_limb(parents, t, r, ids[f'bip01_{side}_upperarm'],
                       ids[f'bip01_{side}_forearm'], ids[f'bip01_{side}_hand'],
                       np.array([sign*.36, .12+lift, .52+z]), [sign, 0., 0.])
            helper, forearm = ids[f'bip01_{side}_foretwist'], ids[f'bip01_{side}_forearm']
            t[helper], r[helper] = t[forearm], r[forearm]
    translations[-1], rotations[-1] = translations[0], rotations[0]
    return translations, rotations
