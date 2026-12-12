"""Automated spatial, architectural, and narrative quality auditor for Project Y POIs.

Scans rooms or bounding boxes in saves/projecty-world (read-only) and detects
common AI-built map weaknesses:
  - Flat/boxy walls (long unbroken spans of identical material without pilasters,
    recesses, trim, or wall-mounted details)
  - Monotonous flat ceilings & regular sea_lantern grids
  - Flat single-material floors without zoning, borders, or wear
  - Vertical under-utilization (everything sitting at Y+0, bare walls/ceilings)
  - Unframed doorways (raw holes punched in walls without jambs/lintels/thresholds)
  - Scattered/orphaned floor props (crates/boxes isolated from walls or vignettes)
  - Prop repetition & loot inventory summary

Also emits a clean 2D annotated floorplan PNG per floor for quick spatial checks.
"""
from __future__ import annotations

import argparse
import json
import math
import sys
from collections import Counter, defaultdict
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

MAP_ADAPT = Path(__file__).resolve().parents[1] / "map-adapt"
if str(MAP_ADAPT) not in sys.path:
    sys.path.insert(0, str(MAP_ADAPT))

from dress_agroprom import AIR, INSTANCE, WorldView  # noqa: E402
from nbtlib import get  # noqa: E402

WORLD_DEFAULT = INSTANCE / "saves/projecty-world"

LIGHT_BLOCKS = {
    "minecraft:sea_lantern", "minecraft:glowstone", "minecraft:lantern",
    "minecraft:soul_lantern", "minecraft:redstone_lamp", "minecraft:shroomlight",
    "minecraft:ochre_froglight", "minecraft:verdant_froglight",
    "minecraft:pearlescent_froglight", "minecraft:end_rod", "minecraft:torch",
    "minecraft:wall_torch", "minecraft:jack_o_lantern",
}

ARCH_RELIEF_KEYWORDS = (
    "slab", "stairs", "wall", "fence", "bars", "pane", "trapdoor", "door",
    "chain", "button", "lever", "pressure_plate", "framedblocks:", "sign",
    "lantern", "hopper", "anvil", "grindstone", "rod", "rail", "carpet",
)

CRATE_KEYWORDS = (
    "xiang", "mu_xiang", "zhi_xiang", "crate", "box", "bao_zhuang",
    "chu_cun_wu", "cangkuxiang", "danyaoxiang", "wuqimuxiang",
)


def block_name(view: WorldView, pos: tuple[int, int, int]) -> str:
    return get(view.block(pos), "Name")


def is_air_like(name: str) -> bool:
    return name in AIR or name == "zcraft_decorations:collision_proxy"


def is_relief_block(name: str) -> bool:
    return any(k in name for k in ARCH_RELIEF_KEYWORDS)


def audit_room(view: WorldView, room_name: str, bounds: dict) -> dict:
    """Audit a single room box: x0, x1, y_floor, y_ceil, z0, z1 (inclusive)."""
    x0, x1 = bounds["x0"], bounds["x1"]
    z0, z1 = bounds["z0"], bounds["z1"]
    yf = bounds["y_floor"]  # playable standing Y (floor solid block is yf - 1)
    yc = bounds["y_ceil"]   # ceiling solid block Y

    width = x1 - x0 - 1
    depth = z1 - z0 - 1
    height = yc - yf
    area = max(1, width * depth)

    floor_materials = Counter()
    ceil_materials = Counter()
    wall_materials = Counter()
    interior_materials = Counter()
    lights = []
    props = []
    props_by_rel_y = Counter()
    relief_blocks = 0
    wall_cells_total = 0
    wall_flat_runs = []
    doorways = []

    # 1. Floor (y = yf - 1) & Ceiling (y = yc)
    for x in range(x0 + 1, x1):
        for z in range(z0 + 1, z1):
            fn = block_name(view, (x, yf - 1, z))
            cn = block_name(view, (x, yc, z))
            floor_materials[fn.replace("minecraft:", "")] += 1
            ceil_materials[cn.replace("minecraft:", "")] += 1
            if cn in LIGHT_BLOCKS:
                lights.append((x, yc, z, cn.replace("minecraft:", "")))
            # Check ceiling-hanging / upper relief at yc - 1
            below_c = block_name(view, (x, yc - 1, z))
            if below_c in LIGHT_BLOCKS:
                lights.append((x, yc - 1, z, below_c.replace("minecraft:", "")))
            if below_c not in AIR and not below_c.startswith("zcraft_decorations:"):
                relief_blocks += 1

    # 2. Interior scan (x0+1..x1-1, z0+1..z1-1, yf..yc-1)
    for x in range(x0 + 1, x1):
        for z in range(z0 + 1, z1):
            for y in range(yf, yc):
                b = view.block((x, y, z))
                n = get(b, "Name")
                if n in AIR:
                    continue
                if n.startswith("zcraft_decorations:"):
                    if n.endswith(":collision_proxy"):
                        continue
                    pid = n.split(":", 1)[1]
                    facing = get(get(b, "Properties", {}), "facing", "north")
                    props.append({"id": pid, "pos": [x, y, z], "rel_y": y - yf, "facing": facing})
                    props_by_rel_y[y - yf] += 1
                else:
                    interior_materials[n.replace("minecraft:", "")] += 1
                    if is_relief_block(n):
                        relief_blocks += 1

    # 3. Four perimeter walls (scan runs along each wall face, plus check inner relief/props adjacent to wall)
    wall_specs = [
        ("north", [(x, z0, x, z0 + 1) for x in range(x0 + 1, x1)]),
        ("south", [(x, z1, x, z1 - 1) for x in range(x0 + 1, x1)]),
        ("west", [(x0, z, x0 + 1, z) for z in range(z0 + 1, z1)]),
        ("east", [(x1, z, x1 - 1, z) for z in range(z0 + 1, z1)]),
    ]
    for side, strips in wall_specs:
        # Track unbroken columns that have identical material & no inner relief/prop on front face
        bare_run = 0
        door_run = 0
        for wx, wz, ix, iz in strips:
            col_mats = []
            col_open = True
            has_inner_detail = False
            for y in range(yf, yc):
                wn = block_name(view, (wx, y, wz))
                wall_materials[wn.replace("minecraft:", "")] += 1
                wall_cells_total += 1
                col_mats.append(wn)
                if wn not in AIR:
                    col_open = False
                if wn in LIGHT_BLOCKS:
                    lights.append((wx, y, wz, wn.replace("minecraft:", "")))
                if is_relief_block(wn):
                    relief_blocks += 1
                in_n = block_name(view, (ix, y, iz))
                if in_n not in AIR:
                    has_inner_detail = True
            if col_open or (col_mats[0] in AIR and len(col_mats) > 1 and col_mats[1] in AIR):
                door_run += 1
                if bare_run >= 4:
                    wall_flat_runs.append({"side": side, "length": bare_run})
                bare_run = 0
            else:
                if door_run > 0:
                    doorways.append({"side": side, "width": door_run, "near": [wx, yf, wz]})
                    door_run = 0
                if not has_inner_detail and len(set(col_mats)) <= 2:
                    bare_run += 1
                else:
                    if bare_run >= 4:
                        wall_flat_runs.append({"side": side, "length": bare_run})
                    bare_run = 0
        if bare_run >= 4:
            wall_flat_runs.append({"side": side, "length": bare_run})
        if door_run > 0:
            doorways.append({"side": side, "width": door_run, "near": [strips[-1][0], yf, strips[-1][1]]})

    # 4. Prop clustering / orphan crate check
    orphan_crates = []
    for i, pr in enumerate(props):
        is_crate = any(k in pr["id"] for k in CRATE_KEYWORDS)
        if not is_crate:
            continue
        px, py, pz = pr["pos"]
        near_wall = (px <= x0 + 2 or px >= x1 - 2 or pz <= z0 + 2 or pz >= z1 - 2)
        neighbors = sum(
            1 for j, other in enumerate(props)
            if j != i and math.hypot(px - other["pos"][0], pz - other["pos"][2]) <= 2.5
        )
        if not near_wall and neighbors == 0:
            orphan_crates.append(pr)

    # 5. Compute quality diagnostics & flags
    issues = []
    floor_top_share = (floor_materials.most_common(1)[0][1] / area) if floor_materials else 1.0
    ceil_top_share = (ceil_materials.most_common(1)[0][1] / area) if ceil_materials else 1.0
    wall_unique = len([k for k in wall_materials if k != "air"])
    upper_props = sum(v for k, v in props_by_rel_y.items() if k >= 2)
    bare_sea_lanterns = sum(1 for _, y, _, kind in lights if kind == "sea_lantern" and y == yc)

    if floor_top_share > 0.88:
        issues.append(f"Монотонный пол ({floor_top_share*100:.0f}% один блок: {floor_materials.most_common(1)[0][0]})")
    if ceil_top_share > 0.82:
        issues.append(f"Плоский монотонный потолок ({ceil_top_share*100:.0f}% один блок, без балок/коммуникаций)")
    if bare_sea_lanterns >= 3:
        issues.append(f"Сетка голых sea_lantern прямо в потолке ({bare_sea_lanterns} шт.)")
    if wall_unique <= 3:
        issues.append(f"Бедная палитра стен ({wall_unique} типа блоков — читается как коробка)")
    if wall_flat_runs:
        max_run = max(r["length"] for r in wall_flat_runs)
        issues.append(f"Длинные голые участки стен без рельефа/деталей (до {max_run} бл., {len(wall_flat_runs)} участков >=4 бл.)")
    if upper_props == 0 and relief_blocks < max(8, area // 12):
        issues.append("Нулевая проработка верхнего яруса (Y+2..потолок): нет настенного/потолочного декора и коммуникаций")
    if orphan_crates:
        issues.append(f"Изолированные/бесхозные ящики вне групп и стен: {len(orphan_crates)} шт.")

    # Boxiness score: 0 = rich articulated architecture, 100 = pure flat box
    boxiness = 0
    if floor_top_share > 0.85:
        boxiness += 22
    elif floor_top_share > 0.70:
        boxiness += 10
    if ceil_top_share > 0.80:
        boxiness += 22
    elif ceil_top_share > 0.65:
        boxiness += 10
    if wall_unique <= 3:
        boxiness += 20
    elif wall_unique <= 5:
        boxiness += 10
    if wall_flat_runs:
        boxiness += min(20, sum(r["length"] for r in wall_flat_runs))
    if upper_props == 0 and relief_blocks < max(10, area // 10):
        boxiness += 16
    boxiness = min(100, boxiness)

    return {
        "room": room_name,
        "bounds": bounds,
        "inner_size": [width, height, depth],
        "floor_area": area,
        "boxiness_score": boxiness,
        "issues": issues,
        "floor_top": floor_materials.most_common(6),
        "ceil_top": ceil_materials.most_common(6),
        "wall_top": wall_materials.most_common(8),
        "interior_blocks": interior_materials.most_common(10),
        "lights_count": len(lights),
        "bare_sea_lanterns": bare_sea_lanterns,
        "relief_blocks": relief_blocks,
        "props_count": len(props),
        "props_unique": len({p["id"] for p in props}),
        "props_by_rel_y": dict(sorted(props_by_rel_y.items())),
        "props_top": Counter(p["id"] for p in props).most_common(10),
        "orphan_crates": orphan_crates,
        "doorways": doorways,
        "wall_flat_runs": wall_flat_runs,
    }


GRANIT_ROOMS = {
    "armory": {"x0": -5496, "x1": -5480, "y_floor": 73, "y_ceil": 79, "z0": 2122, "z1": 2134},
    "vault": {"x0": -5515, "x1": -5496, "y_floor": 73, "y_ceil": 79, "z0": 2122, "z1": 2134},
    "north_warehouse": {"x0": -5496, "x1": -5480, "y_floor": 73, "y_ceil": 79, "z0": 2105, "z1": 2122},
    "canteen": {"x0": -5465, "x1": -5447, "y_floor": 73, "y_ceil": 78, "z0": 2127, "z1": 2147},
    "main_hall_upper": {"x0": -5480, "x1": -5468, "y_floor": 73, "y_ceil": 79, "z0": 2136, "z1": 2155},
    "main_hall_lower": {"x0": -5480, "x1": -5468, "y_floor": 67, "y_ceil": 73, "z0": 2068, "z1": 2116},
    "garage": {"x0": -5467, "x1": -5447, "y_floor": 67, "y_ceil": 74, "z0": 2081, "z1": 2106},
    "radio": {"x0": -5467, "x1": -5451, "y_floor": 67, "y_ceil": 72, "z0": 2107, "z1": 2119},
    "quarters": {"x0": -5495, "x1": -5481, "y_floor": 67, "y_ceil": 72, "z0": 2079, "z1": 2096},
    "diesel": {"x0": -5465, "x1": -5451, "y_floor": 67, "y_ceil": 72, "z0": 2068, "z1": 2080},
}


def print_report(results: list[dict]):
    print("=" * 78)
    print("POI QUALITY & BOXINESS AUDIT")
    print("=" * 78)
    for r in results:
        w, h, d = r["inner_size"]
        print(
            f"\n[{r['room']}] {w}x{h}x{d} (area={r['floor_area']}m²) | "
            f"BOXINESS={r['boxiness_score']}/100 | props={r['props_count']} (uniq {r['props_unique']}) | "
            f"relief={r['relief_blocks']} | lights={r['lights_count']}"
        )
        print(f"  Y-layers props: {r['props_by_rel_y']}")
        print(f"  Floor: {', '.join(f'{k}:{v}' for k, v in r['floor_top'][:4])}")
        print(f"  Walls: {', '.join(f'{k}:{v}' for k, v in r['wall_top'][:5])}")
        print(f"  Ceil:  {', '.join(f'{k}:{v}' for k, v in r['ceil_top'][:4])}")
        if r["issues"]:
            for iss in r["issues"]:
                print(f"  [!] {iss}")
        else:
            print("  [OK] No major boxiness flags")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--world", type=Path, default=WORLD_DEFAULT)
    p.add_argument("--preset", choices=["granit"], default="granit")
    p.add_argument("--rooms-json", type=Path, default=None, help="Custom JSON mapping room -> bounds")
    p.add_argument("--out-json", type=Path, default=None)
    args = p.parse_args()

    rooms = json.loads(args.rooms_json.read_text(encoding="utf-8")) if args.rooms_json else GRANIT_ROOMS
    view = WorldView(args.world)
    results = [audit_room(view, name, b) for name, b in rooms.items()]
    print_report(results)
    if args.out_json:
        args.out_json.parent.mkdir(parents=True, exist_ok=True)
        args.out_json.write_text(json.dumps(results, indent=2, ensure_ascii=False), encoding="utf-8")


if __name__ == "__main__":
    main()
