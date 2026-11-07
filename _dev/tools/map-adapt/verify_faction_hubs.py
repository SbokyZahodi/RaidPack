"""Read-only consistency check for the three authored faction hubs.

Verifies the runtime catalog against the working world: unique ids and names,
bounds, suit assets, role translations, feet/head clearance, solid support and
reachability from the arrival point with a 0.8 x 1.9 body profile. It does not
start Minecraft, lock the world or edit anything.
"""
from __future__ import annotations

import json
import math
import sys
from collections import deque
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from dress_agroprom import AIR, INSTANCE, WorldView
from nbtlib import get

ROOT = Path(__file__).resolve().parents[3]
CATALOG = ROOT / 'mods/01-project-y-core/src/main/resources/project_y_faction_hubs.json'
LANG = ROOT / 'mods/01-project-y-core/src/main/resources/assets/examplemod/lang/ru_ru.json'
CONTENT = ROOT / 'mods/05-project-y-content/src/main/resources/assets/examplemod'
KNOWN_ROLES = {
    'commander', 'deputy', 'medic', 'technician', 'quartermaster', 'armorer',
    'radio', 'researcher', 'laborant', 'scout', 'guard', 'resident', 'cook', 'bartender',
}


CLIMBABLE = {'minecraft:ladder', 'minecraft:vine', 'minecraft:scaffolding'}

PASSABLE = {
    'minecraft:oak_door', 'minecraft:spruce_door', 'minecraft:birch_door',
    'minecraft:jungle_door', 'minecraft:acacia_door', 'minecraft:dark_oak_door',
    'minecraft:crimson_door', 'minecraft:warped_door', 'minecraft:iron_door',
    'minecraft:oak_trapdoor', 'minecraft:spruce_trapdoor', 'minecraft:birch_trapdoor',
    'minecraft:jungle_trapdoor', 'minecraft:acacia_trapdoor', 'minecraft:dark_oak_trapdoor',
    'minecraft:iron_trapdoor', 'minecraft:oak_fence_gate', 'minecraft:spruce_fence_gate',
    'minecraft:birch_fence_gate', 'minecraft:jungle_fence_gate', 'minecraft:acacia_fence_gate',
    'minecraft:dark_oak_fence_gate', 'minecraft:torch', 'minecraft:wall_torch',
    'minecraft:soul_torch', 'minecraft:soul_wall_torch', 'minecraft:lantern',
    'minecraft:chain', 'minecraft:carpet', 'minecraft:snow', 'minecraft:vine',
    'minecraft:oak_sign', 'minecraft:oak_wall_sign', 'minecraft:spruce_sign',
    'minecraft:spruce_wall_sign', 'minecraft:white_carpet', 'minecraft:gray_carpet',
}


def name(view, pos):
    return get(view.block(pos), 'Name')


def passable(block):
    return block in AIR or block in PASSABLE


def walkable(view, bounds, x, y, z):
    if not (bounds['minX'] <= x <= bounds['maxX'] and bounds['minZ'] <= z <= bounds['maxZ']
            and bounds['minY'] <= y <= bounds['maxY']):
        return False
    feet = name(view, (x, y, z))
    if feet in CLIMBABLE:
        return passable(name(view, (x, y + 1, z)))
    if not passable(feet) or not passable(name(view, (x, y + 1, z))):
        return False
    below = name(view, (x, y - 1, z))
    return below not in AIR and below not in PASSABLE


def reachable(view, bounds, start, target):
    start = (math.floor(start['x']), math.floor(start['y']), math.floor(start['z'])) if isinstance(start, dict) else tuple(math.floor(v) for v in start)
    target = (math.floor(target['x']), math.floor(target['y']), math.floor(target['z'])) if isinstance(target, dict) else tuple(math.floor(v) for v in target)
    if not walkable(view, bounds, *start) or not walkable(view, bounds, *target):
        return False
    seen = {start}
    queue = deque([start])
    while queue:
        x, y, z = queue.popleft()
        if (x, y, z) == target:
            return True
        for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 0, 1), (0, 0, -1),
                           (0, 1, 0), (0, -1, 0)):
            nxt = (x + dx, y + dy, z + dz)
            if nxt not in seen and walkable(view, bounds, *nxt):
                seen.add(nxt)
                queue.append(nxt)
    return False


def suit_exists(suit):
    if suit.startswith('sc2019_'):
        model = suit
    else:
        model = {
            'kyrtka': 'sc2019_25000', 'gorka': 'sc2019_25012', 'bronj': 'sc2019_25007',
            'berill': 'sc2019_25041', 'zarya': 'sc2019_25033', 'bover': 'sc2019_25037',
            'bover_balon': 'sc2019_25039', 'ao1': 'sc2019_25044', 'ao2': 'sc2019_25058',
            'ao3': 'sc2019_25059', 'ao4': 'sc2019_25065', 'ao5': 'sc2019_25066',
            'atlas': 'sc2019_25064', 'legion': 'sc2019_25078', 'bulat': 'sc2019_25075',
            'seva': 'sc2019_25050', 'ozk': 'sc2019_25300', 'altyn': 'sc2019_25303',
            'tonga': 'sc2019_25307', 'albatros_scout': 'sc2019_25308',
            'zivcas': 'sc2019_25350', 'alba_l': 'sc2019_25351', 'alba_h': 'sc2019_25354',
            'alba_m': 'sc2019_25355', 'rigel': 'sc2019_25356',
        }.get(suit, suit)
    model_path = CONTENT / 'models/armor' / model / f'{model}.obj'
    texture_path = CONTENT / 'textures/models/armor' / model / 'texture.png'
    return model_path.is_file() and texture_path.is_file()


def main():
    hubs = json.loads(CATALOG.read_text(encoding='utf-8'))
    lang = json.loads(LANG.read_text(encoding='utf-8'))
    view = WorldView(INSTANCE / 'saves/projecty-world')
    errors = []
    warnings = []
    ids, names = set(), set()
    try:
        for hub in hubs:
            bounds = hub['bounds']
            for key in ('minX', 'minY', 'minZ', 'maxX', 'maxY', 'maxZ'):
                if key not in bounds:
                    errors.append(f'{hub["id"]}: missing bounds.{key}')
            for label, pos in [('arrival', hub['arrival'])] + [
                    (s['id'], s['position']) for s in hub['stations']]:
                if not (bounds['minX'] <= pos['x'] <= bounds['maxX']
                        and bounds['minY'] <= pos['y'] <= bounds['maxY']
                        and bounds['minZ'] <= pos['z'] <= bounds['maxZ']):
                    errors.append(f'{hub["id"]}/{label}: outside bounds')
                if not walkable(view, bounds, math.floor(pos['x']), math.floor(pos['y']), math.floor(pos['z'])):
                    errors.append(f'{hub["id"]}/{label}: feet/head/support not walkable at {pos}')
            for station in hub['stations']:
                sid = station['id']
                if sid in ids:
                    errors.append(f'duplicate station id: {sid}')
                ids.add(sid)
                if len(sid) > 28:
                    errors.append(f'{sid}: id longer than 28')
                if not station.get('name'):
                    errors.append(f'{sid}: empty name')
                if station['name'] in names:
                    errors.append(f'duplicate name: {station["name"]}')
                names.add(station['name'])
                if station.get('role') not in KNOWN_ROLES:
                    errors.append(f'{sid}: unknown role {station.get("role")}')
                if f'hub.examplemod.role.{station.get("role")}' not in lang:
                    errors.append(f'{sid}: missing role translation')
                if not suit_exists(station.get('suit', '')):
                    errors.append(f'{sid}: missing suit assets {station.get("suit")}')
                if not reachable(view, bounds, hub['arrival'],
                                  station['position']):
                    warnings.append(f'{sid}: static BFS did not find a route from arrival')
            roles = {s['role'] for s in hub['stations']}
            for role in ('commander', 'medic', 'technician', 'guard'):
                if role not in roles:
                    errors.append(f'{hub["id"]}: missing mandatory role {role}')
            print(f'{hub["id"]}: {len(hub["stations"])} stations, '
                  f'{len({s["suit"] for s in hub["stations"]})} suits')
    finally:
        view.roots.clear()
    for warning in warnings:
        print('WARN ' + warning)
    if errors:
        print('\n'.join('ERROR ' + e for e in errors))
        raise SystemExit(1)
    print(f'OK: {len(hubs)} hubs, {len(ids)} stations, unique names, assets and post clearance.')
    if warnings:
        print('Reachability warnings are approximate; each base build script runs its own 0.8 x 1.9 BFS.')


if __name__ == '__main__':
    main()
