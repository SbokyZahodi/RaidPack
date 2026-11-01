"""Bake a relaxed, forward arm carriage into active bloodsucker joint keys.

The source clips hold both hands behind the leaning torso. Advance the upper
arms and flex the elbows in the torso's lateral plane; retain the source swing,
finger poses, bone lengths and all root/leg keys. This runs only at import time.
"""
import math

import numpy as np

from snork_gait import compose, quaternion, rotation_matrix


def carry_arms(translations, rotations, bones, state):
    """Return corrected active XYZW keys without mutating the decoded source."""
    if state not in ('idle', 'walk', 'run', 'attack', 'attack_move'):
        return rotations
    result = rotations.copy()
    parents = [bone.parent_id for bone in bones]
    ids = {bone.name: bone.id for bone in bones}
    upper = (ids['bip01_l_upperarm'], ids['bip01_r_upperarm'])
    lower = (ids['bip01_l_forearm'], ids['bip01_r_forearm'])
    for frame in range(len(result)):
        weight = 1.0
        if state in ('attack', 'attack_move'):
            # Enter from and return to the new ready pose. The central strike
            # retains the source keys exactly, including reach and follow-through.
            edge = min(frame, len(result) - 1 - frame) / max(1, len(result) - 1)
            t = min(1.0, edge / .16)
            weight = 1.0 - t * t * (3.0 - 2.0 * t)
            if weight == 0:
                continue
        positions, matrices = compose(parents, translations[frame], result[frame])
        lateral = positions[upper[1]] - positions[upper[0]]
        lateral /= np.linalg.norm(lateral)
        for joints, degrees in ((upper, 35.0), (lower, 20.0)):
            half = -.5 * math.radians(degrees) * weight
            advance = rotation_matrix(np.array([*(lateral * math.sin(half)), math.cos(half)]))
            for joint in joints:
                result[frame, joint] = quaternion(matrices[parents[joint]].T @ advance @ matrices[joint])
            if joints == upper:
                _, matrices = compose(parents, translations[frame], result[frame])
    return result
