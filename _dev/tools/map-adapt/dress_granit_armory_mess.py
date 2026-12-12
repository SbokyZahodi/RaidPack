"""Add the approved Granit armory shelf and mess buffet crate, offline. Dry-run unless --apply.
Reuses the journalled Bunker writer (session lock, staged regions, SHA backups)."""
from __future__ import annotations
import argparse
import math
from collections import deque

from add_bunker_loot import run as loot_run
from dress_agroprom import AIR, HORIZONTAL, WorldView, unpacked_position
from dress_nii_offices import intersects
from nbtlib import get
from rework_military_bunker import WORLD, Bunker

PREFIX = 'projecty-granit-armory-mess-'
VALIDATION = 'Bunker decor checks plus upper-floor 0.8x1.9 swept-prism reachability: armory shelf use and mess buffet are reachable, and the connecting passage stays clear.'

FLOOR_Y = 73
X_MIN, X_MAX = -5496, -5446
Z_MIN, Z_MAX = 2122, 2147


class ArmoryMess(Bunker):
    def __init__(self, view):
        super().__init__(view)
        # Measure every live ZCraft anchor in the two upper rooms so new
        # models cannot overlap existing furniture (same seeding the old
        # Wings/Canteen plans did from their reports).
        self.live_anchors = []
        for x in range(-5496, -5446):
            for y in (73, 74, 75):
                for z in range(2122, 2148):
                    p = (x, y, z)
                    block = view.block(p)
                    name = get(block, 'Name')
                    if not name.startswith('zcraft_decorations:') or name.endswith(':collision_proxy'):
                        continue
                    facing = get(get(block, 'Properties', {}), 'facing', 'north')
                    name = name.split(':')[1]
                    self.live_anchors.append((name, p, facing))
        for name, p, facing in self.live_anchors:
            try:
                self.boxes.extend((b, name, p) for b in self.visual_boxes(name, p, facing))
            except Exception:
                pass  # legacy anchor without an installed model: no box to avoid

    def build(self):
        self.decor('sfz_huojia', (-5487, 73, 2133), 'north',
                   role='Стеллаж выдачи у южной стены', group='granit-armory-dressing',
                   use=(-5486.5, 73, 2132.0))
        self.decor('sfz_cangkuxiangzi', (-5448, 73, 2143), 'east',
                   role='Ящик буфета у восточной стены', group='granit-mess-dressing',
                   wall=(0, -5447.0, 'max'), use=(-5449.5, 73, 2143.5))
        self.validate_upper_access()
        return self

    def validate_upper_access(self):
        # Collision cells of the two new anchors.
        collision = {}
        for a in self.cards:
            shape = self.shapes[f"{a['id']}|{HORIZONTAL[a['facing']]}|FULL"]
            for key, boxes in shape['shapes'].items():
                d = unpacked_position(key)
                q = tuple(a['pos'][i] + d[i] for i in range(3))
                collision[q] = [tuple(b[i] + q[i % 3] for i in range(6)) for b in boxes]
        # Existing anchors as full cubes (conservative), unless already covered.
        static = {}
        for name, p, facing in self.live_anchors:
            try:
                shape = self.shapes[f"{name}|{HORIZONTAL[facing]}|FULL"]
            except Exception:
                continue
            cells = {unpacked_position(k) for k in shape['shapes']} | {(0, 0, 0)}
            for d in cells:
                q = tuple(p[i] + d[i] for i in range(3))
                if q not in collision and q not in static:
                    static[q] = [(float(q[0]), float(q[1]), float(q[2]),
                                  float(q[0] + 1), float(q[1] + 1), float(q[2] + 1))]

        def blocked(x, z):
            box = (x - .4, FLOOR_Y, z - .4, x + .4, FLOOR_Y + 1.9, z + .4)
            for xx in range(math.floor(x - .4 + 1e-5), math.ceil(x + .4 - 1e-5)):
                for zz in range(math.floor(z - .4 + 1e-5), math.ceil(z + .4 - 1e-5)):
                    floor_name = self.name((xx, FLOOR_Y - 1, zz))
                    # Rooms stand on smooth_stone; the shared corridor keeps its
                    # authored gravel/chiseled floor (walkable). Air below means
                    # no floor underfoot, so the prism cannot step there.
                    if floor_name == 'minecraft:air':
                        return True
                    for yy in (FLOOR_Y, FLOOR_Y + 1):
                        p = (xx, yy, zz)
                        if p in collision:
                            if any(intersects(box, b) for b in collision[p]):
                                return True
                        elif p in static:
                            if any(intersects(box, b) for b in static[p]):
                                return True
                        elif self.name(p) not in AIR:
                            return True
            return False

        targets = {label: (round(x * 2), round(z * 2)) for label, (x, y, z) in self.targets}
        # Honest start: centre of the armory doorway cell, proven open in probes.
        start = (round((-5486.5) * 2), round((2132.5) * 2))
        assert not blocked(start[0] / 2, start[1] / 2), 'Armory doorway obstructed'
        seen = {start}
        queue = deque([start])
        parent = {}
        while queue and not set(targets.values()) <= seen:
            cx, cz = queue.popleft()
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                n = (cx + dx, cz + dz)
                if X_MIN * 2 < n[0] <= X_MAX * 2 and Z_MIN * 2 < n[1] <= Z_MAX * 2 and n not in seen and not blocked(n[0] / 2, n[1] / 2):
                    seen.add(n)
                    parent[n] = (cx, cz)
                    queue.append(n)
        assert set(targets.values()) <= seen, ('No swept access', [label for label, q in targets.items() if q not in seen])
        for label, q in targets.items():
            path = [q]
            while path[-1] != start:
                path.append(parent[path[-1]])
            self.routes.append(dict(target=label, prism=[.8, 1.9],
                                    points=[(x / 2, FLOOR_Y, z / 2) for x, z in reversed(path)]))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    args = parser.parse_args()
    loot_run(args.apply, plan_factory=ArmoryMess, backup_prefix=PREFIX, validation=VALIDATION)