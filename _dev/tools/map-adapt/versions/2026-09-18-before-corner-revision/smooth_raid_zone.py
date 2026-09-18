"""Raid-wide tiled smoothing: the approved control-sector fitter over every
eligible 16x16 tile of the raid polygon. Batches of tiles share one chunk
load, one verified backup and one verified region rewrite. Dry-run by default.
"""
import argparse
import copy
import json
import math
import shutil
from datetime import datetime
from pathlib import Path

import smooth_patch as p
import smooth_profile as r
import smooth_surface as s
import audit_agroprom as audit
from nbtlib import get, get_list

N = 16
CORE_OFFSET = 4
CORE_SIZE = 8
BAND_ROWS = 1
WORLD = p.WORLD
BACKUPS = p.BACKUPS
CACHE = Path(r'C:\Users\sboky\AppData\Local\Temp\opencode')/'zone-survey-cache-v2.json'


# ------------------------------------------------------------------ tiling

def region_digests():
    folder = WORLD/'region'
    return [s.digest(path) for path in sorted(folder.glob('*.mca'))]


def buffered_columns():
    """Read-only survey of the raid polygon; region digest guards the cache.

    Returns the natural surface grid (audit_agroprom.scan): every buffered
    polygon column with a natural top, no block entity, outside gameplay
    exclusions. Trunk/shrub columns simply are not in the grid."""
    cache_path = CACHE
    digests = region_digests()
    if cache_path.is_file():
        cached = json.loads(cache_path.read_text())
        if cached['region_digests'] == digests and cached.get('surface'):
            return {(x, z): None for x, z in cached['surface']}
    report, surface, safe, _ = audit.scan()
    cache_path.write_text(json.dumps({
        'region_digests': digests,
        'safe': [[x, z] for x, z in safe],
        'surface': [[x, z] for x, z in surface]}), encoding='utf-8')
    print('SURVEY_CACHE_WRITTEN', cache_path, len(safe), flush=True)
    return surface


def candidate_tiles(surface):
    """Tiles whose 16x16 body and 1-block ring are all buffered natural
    columns (natural top, no block entity, outside gameplay exclusions).
    2-D prefix sums keep this linear: a window of (N+2)x(N+2) columns is a
    tile exactly when it contains the full count of buffered columns."""
    xs = sorted({q[0] for q in surface})
    zs = sorted({q[1] for q in surface})
    width = xs[-1] - xs[0] + 3
    depth = zs[-1] - zs[0] + 3

    def local(x, z):
        return (x - xs[0] + 1) + (z - zs[0] + 1)*width

    counts = [0]*(width*depth)
    for (x, z) in surface:
        counts[local(x, z)] = 1
    pref = [0]*(width*depth)
    for z in range(depth):
        for x in range(width):
            above = pref[x + (z-1)*width] if z else 0
            left = pref[x-1 + z*width] if x else 0
            diag = pref[x-1 + (z-1)*width] if x and z else 0
            pref[x + z*width] = counts[x + z*width] + above + left - diag

    def P(i, j):
        return pref[i + j*width] if i >= 0 and j >= 0 else 0

    def rect(gx, gz):
        i1, j1, i2, j2 = gx, gz, gx+17, gz+17
        return (P(i2, j2) - P(i1-1, j2) - P(i2, j1-1) + P(i1-1, j1-1))

    need = 18*18
    windows = []
    for z0 in range(zs[0], zs[-1] - N + 2):
        gz = z0 - zs[0]
        for x0 in range(xs[0], xs[-1] - N + 2):
            if rect(x0 - xs[0], gz) == need:
                windows.append((x0, z0))
    # Only disjoint interiors are selected: every column is edited exactly once.
    # Windows are row-major (ascending z, then x); first fit in scan order.
    used = set()
    packed = []
    for x0, z0 in windows:
        body = [(x, z) for x in range(x0, x0+N) for z in range(z0, z0+N)]
        if any(q in used for q in body):
            continue
        used.update(body)
        packed.append((x0, z0))
    return packed


def tile_inside_raid(tile, polygon, exclusions):
    x0, z0 = tile
    for x in range(x0-1, x0+N+1):
        for z in range(z0-1, z0+N+1):
            if not audit.inside(x+.5, z+.5, polygon):
                raise ValueError('tile rim leaves the raid polygon')
            if any(audit.get(e, 'id') != 'raid_boundary' and audit.in_region(x+.5, z+.5, e)
                   for e in exclusions):
                raise ValueError('tile rim enters a protected region')


def core_of(tile):
    x0, z0 = tile
    return (x0+CORE_OFFSET, x0+CORE_OFFSET+CORE_SIZE,
            z0+CORE_OFFSET, z0+CORE_OFFSET+CORE_SIZE)


def select_tiles(tiles, args):
    if args.tile:
        x0, z0 = (int(v) for v in args.tile.split(','))
        tiles = [t for t in tiles if t == (x0, z0)]
    if args.every is not None:
        tiles = tiles[::args.every]
    if args.limit is not None:
        tiles = tiles[:args.limit]
    return tiles


def plan_batches(tiles):
    """Snake z-rows, then cut into batches spanning at most BAND_ROWS rows."""
    by_z = {}
    for t in tiles:
        by_z.setdefault(t[1], []).append(t)
    ordered = []
    direction = 1
    for z in sorted(by_z):
        ordered.extend(sorted(by_z[z], key=lambda t: t[0], reverse=direction < 0))
        direction = -direction
    batches = []
    current = []
    active_z = set()
    for t in ordered:
        active_z.add(t[1])
        if current and len(active_z) > BAND_ROWS:
            batches.append(current)
            current = []
            active_z = {t[1]}
        current.append(t)
    if current:
        batches.append(current)
    return batches


# ------------------------------------------------------------------ fitting

def relaxed_perimeter(ground, chunks, area):
    """smooth_profile.perimeter, but tolerant to native relief steps.

    When two neighbouring ring columns claim different heights for one seam
    vertex (a natural step), the lower value wins: the patch sits flush with
    the low side and the rise stays on the high side, exactly like vanilla
    terrain. The step is counted for reporting, not an error."""
    x0, z0, n = area
    cells = set()
    for i in range(n):
        cells.update(((x0-1, z0+i), (x0+n, z0+i), (x0+i, z0-1), (x0+i, z0+n)))
    from smooth_profile import decode as profile_decode
    fixed = {}
    steps = 0
    for x, z in sorted(cells):
        for y in range(ground[x, z]+2, ground[x, z]-3, -1):
            state = p.read_state(chunks, (x, y, z))
            if p.s.old.name(state) in p.s.old.AIR:
                continue
            root = chunks[x//16, z//16]
            entity = next((b for b in get_list(root, 'block_entities')
                           if tuple(get(b, k) for k in ('x', 'y', 'z')) == (x, y, z)), {})
            heights = profile_decode(state, entity, y)
            for (dx, dz), h in zip(p.CORNERS, heights):
                q = (x+dx, z+dz)
                if not (x0 <= q[0] <= x0+n and z0 <= q[1] <= z0+n):
                    continue
                if q in fixed and fixed[q] != h:
                    steps += 1
                    fixed[q] = min(fixed[q], h)
                    continue
                fixed[q] = h
            break
        else:
            raise ValueError('No exterior ground')
    relaxed_perimeter.last_steps = steps
    return fixed


def sector_choose_profiles(ground, core):
    """The approved automatic direction/slope selector from the control sector."""
    from smooth_agroprom_sector import choose_profiles
    return choose_profiles(ground, core)


def fit_tile(ground, chunks, tile, polygon, exclusions):
    """Approved sector fitter with a step-tolerant rim; planar automatic core."""
    tile_inside_raid(tile, polygon, exclusions)
    core = core_of(tile)
    failures = []
    for _, ramp in sector_choose_profiles(ground, core):
        try:
            area = (tile[0], tile[1], N)
            layers, vertices = r.fit(ground, chunks, area, core, ramp)
            return layers, vertices, ramp
        except (ValueError, AssertionError) as exc:
            failures.append(str(exc)[:96])
    raise ValueError('no safe local ramp: ' + '; '.join(failures[:3]))


# -------------------------------------------------------------- tile edits

def apply_layers(layers, vertices, ground, chunks, initial, history, journal=None):
    """The smooth_patch.run edit loop for one tile; history carries prior sessions."""
    edits = []
    surface = []
    for (x, z), layer in sorted(layers.items()):
        oldtop = ground[x, z]
        if abs(layer - oldtop) > 2:
            raise ValueError('Excessive terrain displacement')
        camo = p.read_state(initial, (x, oldtop, z))
        heights = [vertices[x+dx, z+dz] for dx, dz in p.CORNERS]
        newtop = math.ceil(max(heights)/16) - 1
        previous_top = history['previous_tops'].get((x, z), oldtop)
        for y in range(min(layer, oldtop)-1, max(layer, oldtop, previous_top)+2):
            pos = (x, y, z)
            cur = p.read_state(chunks, pos)
            root = chunks[x//16, z//16]
            bes = [be for be in get_list(root, 'block_entities')
                   if tuple(get(be, k) for k in ('x', 'y', 'z')) == pos]
            prior = history['previous'].get(pos)
            if prior:
                grass_growth = (prior['after'] == {'Name': [8, 'minecraft:dirt']} and
                                cur == {'Name': (8, 'minecraft:grass_block'),
                                        'Properties': (10, {'snowy': (8, 'false')})})
                canonical = copy.deepcopy(cur)
                if s.old.name(cur) == 'framedblocks:framed_collapsible_block':
                    props = get(canonical, 'Properties')
                    for key in ('propagates_skylight', 'glowing', 'rot_split_line'):
                        if get(props, key) == 'false':
                            props.pop(key)
                if json.loads(json.dumps(canonical)) != prior['after'] and not grass_growth:
                    raise ValueError(f'User changed previous patch at {pos}')
                expected = prior.get('entity')
                if expected:
                    if len(bes) != 1:
                        raise ValueError(f'Missing patch entity at {pos}')
                    for key in ('id', 'face', 'offsets', 'camo'):
                        if json.loads(json.dumps(bes[0].get(key))) != expected.get(key):
                            raise ValueError(f'Changed patch entity {key} at {pos}')
                elif bes:
                    raise ValueError(f'Unexpected entity at {pos}')
            elif s.old.name(cur).startswith('framedblocks:'):
                record = history['known'].get(pos)
                if not record or s.old.name(cur) != record['state']['Name'][1] or len(bes) != 1:
                    raise ValueError(f'Unknown framed block at {pos}')
                for key, value in record['state']['Properties'][1].items():
                    if get(get(cur, 'Properties'), key) != value[1]:
                        raise ValueError(f'Changed framed state at {pos}')
                if get(get(get(bes[0], 'camo'), 'state'), 'Name') != record['material']:
                    raise ValueError(f'Changed camo at {pos}')
            elif s.old.name(cur) not in s.NATURAL | s.old.AIR or bes:
                raise ValueError(f'Protected block at {pos}: {s.old.name(cur)}')
            be = None
            if y > newtop:
                state = {'Name': (8, 'minecraft:air')}
            elif y == layer and min(heights) < 16*(layer+1):
                state, be = p.deform(pos, camo, heights)
                surface.append((pos, heights))
                if journal is not None:
                    journal['surface'].append((pos, heights))
            else:
                state = copy.deepcopy(camo)
                if y < newtop and s.old.name(state) == 'minecraft:grass_block':
                    state = {'Name': (8, 'minecraft:dirt')}
                if y < newtop and s.old.name(cur) in s.NATURAL:
                    state = cur  # Preserve existing subsurface and natural grass growth.
            if cur != state or bes or be:
                before = s.replace(chunks, pos, state, be)
                edits.append({'pos': pos, 'before': before,
                              'before_entities': copy.deepcopy(bes),
                              'after': state, 'entity': be})
                if journal is not None:
                    journal['edits'].append(edits[-1])
        p.heightmaps(chunks[x//16, z//16], x, z, max(oldtop, previous_top), newtop)
    return edits, surface


def verify_tile(layers, vertices, chunks):
    """Decode the written surface back and re-check local geometry, like p.run."""
    actual = {}
    for x, z in layers:
        root = chunks[x//16, z//16]
        top = max(layers[x, z],
                  math.ceil(max(vertices[x+dx, z+dz] for dx, dz in p.CORNERS)/16) - 1)
        for y in range(top, layers[x, z]-3, -1):
            state = p.read_state(chunks, (x, y, z))
            if s.old.name(state) in s.old.AIR:
                continue
            if s.old.name(state) == 'framedblocks:framed_collapsible_block':
                be = next(be for be in get_list(root, 'block_entities')
                          if tuple(get(be, k) for k in ('x', 'y', 'z')) == (x, y, z))
                assert get(be, 'id') == 'framedblocks:framed_collapsible_block'
                assert get(be, 'face') == 1
                packed = get(be, 'offsets')
                actual[x, z] = [16*(y+1) - ((packed >> (5*i)) & 31) for i in range(4)]
            else:
                assert s.old.name(state) in s.NATURAL
                actual[x, z] = [16*(y+1)]*4
            break
        assert actual[x, z] == [vertices[x+dx, z+dz] for dx, dz in p.CORNERS]
    for x, z in layers:
        h = actual[x, z]
        for dx, dz, ours, theirs in ((1, 0, (3, 2), (0, 1)), (0, 1, (1, 2), (0, 3))):
            if (x+dx, z+dz) not in actual:
                continue
            n = actual[x+dx, z+dz]
            assert [h[i] for i in ours] == [n[i] for i in theirs]
        for dx, dz in ((1, 0), (0, 1)):
            if (x+dx, z+dz) in layers:
                assert abs(layers[x+dx, z+dz] - layers[x, z]) <= 1


# ---------------------------------------------------------------- batches

def run_batch(batch_tiles, polygon, exclusions, *, apply, history, batch_index):
    x0 = min(t[0] for t in batch_tiles) - 3
    x1 = max(t[0] for t in batch_tiles) + N + 2
    z0 = min(t[1] for t in batch_tiles) - 3
    z1 = max(t[1] for t in batch_tiles) + N + 2
    bounds = (x0, x1, z0, z1)
    initial, _, _ = s.old.load_chunks(str(p.BASE), *bounds)
    chunks, originals, regions = s.old.load_chunks(str(WORLD), *bounds)
    _, cols, _, _, _, _ = s.old.build_view(initial, *bounds)
    ground = {(x, z): max(y for y, n in col.items() if n in s.NATURAL)
              for (x, z), col in cols.items() if any(n in s.NATURAL for n in col.values())}
    del cols
    fitted = 0
    batch_edits = 0
    batch_deformed = 0
    journal = {'batch': batch_index, 'tiles': [list(t) for t in batch_tiles],
               'edits': [], 'surface': []}
    failed = []
    for tile in batch_tiles:
        # A rejected tile must not leak its partial edits into a later successful
        # region write. All chunks touched by this tile are restored on failure.
        touched={(x//16,z//16) for x in (tile[0],tile[0]+N-1)
                 for z in (tile[1],tile[1]+N-1)}
        before_chunks={key:copy.deepcopy(chunks[key]) for key in touched}
        edit_start=len(journal['edits'])
        surface_start=len(journal['surface'])
        try:
            old_perimeter=r.perimeter
            try:
                r.perimeter=relaxed_perimeter
                layers, vertices, ramp = fit_tile(ground, chunks, tile, polygon, exclusions)
            finally:
                r.perimeter=old_perimeter
            edits, positions = apply_layers(layers, vertices, ground, chunks,
                                            initial, history, journal if apply else None)
            verify_tile(layers, vertices, chunks)
            fitted += 1
            batch_edits += len(edits)
            batch_deformed += len(positions)
            print('TILE_FIT', tile, 'ramp', ramp, 'steps', relaxed_perimeter.last_steps,
                  'edits', len(edits), 'deformed', len(positions), flush=True)
        except (ValueError, AssertionError) as exc:
            chunks.update(before_chunks)
            del journal['edits'][edit_start:]
            del journal['surface'][surface_start:]
            failed.append({'tile': [tile[0], tile[1]], 'reason': str(exc)[:160]})
            print('TILE_SKIPPED', tile, str(exc)[:160], flush=True)
    result = {'tiles': len(batch_tiles), 'fitted': fitted, 'failed': failed,
              'edits': batch_edits, 'deformed': batch_deformed}
    if not apply or not fitted:
        return result
    if history.get('backup') is None:
        backup = BACKUPS/('STALCRAFT Zone-'+datetime.now().strftime('%Y%m%d-%H%M%S')
                          + '-before-full-zone-smooth')
        shutil.copytree(WORLD, backup, ignore=shutil.ignore_patterns('session.lock'))
        files = [q for q in WORLD.rglob('*') if q.is_file() and q.name != 'session.lock']
        bad = [str(q) for q in files if s.digest(q) != s.digest(backup/q.relative_to(WORLD))]
        assert not bad, bad
        history['backup'] = str(backup)
        print('VERIFIED_BACKUP', backup, len(files), flush=True)
    for path, data in regions.items():
        if Path(path).read_bytes() != data:
            raise RuntimeError('World changed mid-run')
    report = BACKUPS/((Path(history['backup']).name) + '-batch-%03d.json' % batch_index)
    journal['backup'] = history['backup']
    journal['bounds'] = [bounds[0], bounds[1], bounds[2], bounds[3]]
    report.write_text(json.dumps(journal, indent=2), encoding='utf-8')
    changed = {(e['pos'][0]//16, e['pos'][2]//16) for e in journal['edits']}
    s.old.rewrite_regions(str(WORLD), chunks, originals, regions, changed)
    check, _, _ = s.old.load_chunks(str(WORLD), *bounds)
    assert check == chunks
    result['report'] = str(report)
    result['applied'] = True
    return result


def load_history():
    """All journal reports: previous patch edits, tops and known framed blocks."""
    previous = {}
    tops = {}
    reports=set(BACKUPS.glob('STALCRAFT Zone-*-report.json'))
    reports.update(BACKUPS.glob('STALCRAFT Zone-*-batch-*.json'))
    for report in sorted(reports):
        parsed = json.loads(report.read_text())
        if parsed.get('status')=='prepared':
            continue
        if 'edits' not in parsed:
            continue
        for e in parsed['edits']:
            pos = tuple(e['pos'])
            previous[pos] = e
    # Compute tops after replay, so removals in later journals take effect.
    for (x,y,z),e in previous.items():
        if e['after']['Name'][1] not in s.old.AIR:
            tops[x,z]=max(y,tops.get((x,z),y))
    known = {tuple(rec['pos']): rec
             for rec in json.loads(p.REPORT.read_text())['positions']}
    return {'previous': previous, 'previous_tops': tops, 'known': known,
            'last_edits': [], 'backup': None}


# ----------------------------------------------------------------- driver

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    parser.add_argument('--limit', type=int, help='only the first K tiles')
    parser.add_argument('--every', type=int, help='only every Kth tile (spatial sample)')
    parser.add_argument('--tile', help='a single tile, "x0,z0"')
    args = parser.parse_args()
    polygon, zones = audit.regions()
    exclusions = [e for e in zones if audit.get(e, 'id') != 'raid_boundary']
    surface_grid = buffered_columns()
    tiles = candidate_tiles(surface_grid)
    ok_tiles = []
    for t in tiles:
        try:
            tile_inside_raid(t, polygon, exclusions)
        except ValueError:
            continue
        ok_tiles.append(t)
    tiles = select_tiles(ok_tiles, args)
    print('TILES', len(tiles), flush=True)
    if len(tiles) <= 40:
        print('TILE_LIST', [list(t) for t in tiles], flush=True)
    if not tiles:
        raise SystemExit('no tiles selected')
    history = load_history()
    batches = plan_batches(tiles)

    def run_all():
        summary = {'zone_tiles': len(tiles), 'batches': len(batches),
                   'applied': bool(args.apply),
                   'total': {'fitted': 0, 'failed': 0, 'edits': 0, 'deformed': 0},
                   'skipped': []}
        for index, batch in enumerate(batches):
            result = run_batch(batch, polygon, exclusions, apply=args.apply,
                               history=history, batch_index=index)
            for key in ('fitted', 'edits', 'deformed'):
                summary['total'][key] += result[key]
            summary['total']['failed'] += len(result['failed'])
            summary['skipped'].extend(result['failed'])
        stamp = 'applied' if args.apply else 'dryrun'
        (BACKUPS/('full-zone-smoothing-'+stamp+'-summary.json')).write_text(
            json.dumps(summary, indent=2), encoding='utf-8')
        print(json.dumps(summary, indent=2), flush=True)

    if args.apply:
        import msvcrt
        with open(WORLD/'session.lock', 'r+b') as lock:
            msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
            try:
                run_all()
            finally:
                lock.seek(0)
                msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)
    else:
        run_all()


if __name__ == '__main__':
    main()
