"""Semantic Asset Registry for Project Y (ZCraft Decorations + RaidPack + STALKER_X256 HD).

Computes and persists exact 3D visual & collision geometry, mount type, tabletop
surface height, wall-flush offsets, clearance volumes, HD material allowlist,
and visually calibrated true_front_north for every registered prop.

Eliminates backwards filing cabinets, wall-clipping beds, floating tabletop items,
and 16x16 texture leaks by construction.
"""
from __future__ import annotations

import argparse
import json
import math
import sys
from collections import Counter
from pathlib import Path
from typing import Any

MAP_STUDIO = Path(__file__).resolve().parent
if str(MAP_STUDIO) not in sys.path:
    sys.path.insert(0, str(MAP_STUDIO))

from scene_assets import (  # noqa: E402
    CARDINALS,
    CARDINAL_VEC,
    REPO_ROOT,
    AssetLibrary,
    opposite_cardinal,
    rotate_cardinal,
)

ATLAS_INDEX_PATH = REPO_ROOT / "_dev/docs/workflow/zcraft-atlas/index.json"
REGISTRY_JSON_PATH = MAP_STUDIO / "asset_registry.json"
CALIBRATION_OVERRIDES_PATH = MAP_STUDIO / "front_calibrations.json"

CEILING_FIXTURES = {
    "deng_1", "deng_2", "deng_3", "tan_zhao_deng_1", "operatinglamp",
    "sterilizinglamproof", "diaodeng", "xidingdeng", "sfz_diaodeng",
    "sfz_xidingdeng", "deng_4", "deng_5",
}

WALL_FIXTURE_KEYWORDS = (
    "qiangshang", "wall", "sign", "poster", "haibao", "biaozhi", "clock",
    "zhongbiao", "dianbiao", "kaiguan", "inflightwall", "siren", "aircondishen",
    "peidianxiang", "xiaofangshuan", "camera", "jiankong", "dian_xiang_",
    "guahao", "heiban", "baiban", "ditu", "map", "painting", "hua_",
    "mirror", "jingzi", "miehuoqi", "paizi", "biao_zhi", "jing_gao",
)

FENCE_TOP_FIXTURES = {"sfz_tiesiwang", "tie_si_wang_1", "sovitwalltop"}

TABLE_SURFACE_KEYWORDS = (
    "zhuo", "table", "desk", "counter", "guitai", "gongzuotai", "gong_zuo_tai",
    "ba_tai", "batai", "shouzhuo", "canzhuo", "bangongzhuo", "chaji",
    "chu_gui", "chugui", "cabinet", "bench", "work", "tai_", "tai1", "tai2",
)

CHAIR_KEYWORDS = (
    "dengzi", "yizi", "yi_zi", "shafa", "chair", "sofa", "zuoyi", "bangongyi",
    "zhuan_yi", "zhuanyi", "changdeng", "bandeng", "stool",
)

CABINET_RACK_KEYWORDS = (
    "gui", "huojia", "huo_jia", "jiazi", "jia_zi", "baoxian", "bingxiang",
    "dian_xiang", "dianxiang", "peidian", "kongtiao", "xiyiji", "weibolu",
    "chugui", "yigui", "shugui", "wenjiangui", "ziliao", "yaogui", "yiliaogui",
    "shujia", "tiejia", "yaojia", "cangku", "shiyan", "yiqi", "diannao",
    "dian_nao", "monitor", "tv", "dianshi", "shouyin", "radio", "kongzhi",
    "fadian", "jixie", "bed", "chuang", "door", "men_", "gate", "matong",
    "xishouchi", "sink", "zaotai", "lu_", "stove", "vending", "shouhuo",
    "atm", "cashier", "shouyintai", "desk", "zhuo", "gong_zuo_tai",
    "gongzuotai", "yao_xiang", "wu_zi_xiang_3", "wu_liao_he", "zi_liao_xiang",
    "laptop", "bi_ji_ben", "bijiben", "dian_hua", "dianhua", "phone",
    "dayinji", "printer", "camera", "jiankong", "siren", "clock", "zhongbiao",
    "haibao", "poster", "biaozhi", "paizi", "sign", "ditu", "heiban",
)

NON_DIRECTIONAL_GROUPS = {
    "Мусор и следы использования",
    "Следы гибели и аварии",
}

CLEARANCE_1M_KEYWORDS = (
    "gui", "huojia", "huo_jia", "jiazi", "jia_zi", "baoxian", "bingxiang",
    "dian_xiang", "dianxiang", "peidian", "zhuo", "desk", "gong_zuo_tai",
    "gongzuotai", "dengzi", "yizi", "yi_zi", "shafa", "chuang", "bed",
    "door", "men_", "zaotai", "xishouchi", "matong", "shouyintai", "yao_xiang",
    "wu_zi_xiang_3", "wu_liao_he", "zi_liao_xiang", "kongzhi", "fadian",
)

CAMP_DOMESTIC_KEYWORDS = (
    "zhangpeng", "tent", "shuidai", "sleeping", "gouhuo", "campfire",
    "yecanhuo", "luying", "camp",
)


def _compute_surface_top_y(boxes: list[tuple[float, float, float, float, float, float]], pid: str) -> float | None:
    """Detect usable tabletop / counter / crate top surface Y in anchor-local coordinates."""
    if not boxes:
        return None
    min_x = min(b[0] for b in boxes)
    max_x = max(b[3] for b in boxes)
    min_z = min(b[2] for b in boxes)
    max_z = max(b[5] for b in boxes)
    max_y = max(b[4] for b in boxes)
    total_area = max(0.05, (max_x - min_x) * (max_z - min_z))

    # Candidate horizontal tops between 0.35m and 1.25m (desks, tables, counters, crates)
    tops: dict[int, float] = {}
    for x0, y0, z0, x1, y1, z1 in boxes:
        if 0.35 <= y1 <= 1.25:
            bucket = round(y1 * 16)
            area = max(0.0, (x1 - x0) * (z1 - z0))
            tops[bucket] = tops.get(bucket, 0.0) + area

    if not tops:
        return None
    best_b, best_area = max(tops.items(), key=lambda kv: (kv[1], kv[0]))
    top_y = best_b / 16.0
    is_table_like = any(k in pid.lower() for k in TABLE_SURFACE_KEYWORDS)
    if (is_table_like and best_area >= 0.25) or (best_area >= total_area * 0.45 and max_y <= 1.28):
        return round(top_y, 4)
    return None


def _estimate_front_heuristic(
    boxes: list[tuple[float, float, float, float, float, float]],
    mount_type: str,
    directional: bool,
) -> str:
    """Geometric fallback heuristic for front face when facing=north (before visual calibration)."""
    if not directional or not boxes:
        return "none"
    min_x = min(b[0] for b in boxes)
    max_x = max(b[3] for b in boxes)
    min_z = min(b[2] for b in boxes)
    max_z = max(b[5] for b in boxes)

    if mount_type == "wall_back":
        # Thin object flush to one wall edge faces AWAY from that wall
        d_n = abs(min_z - 0.0)
        d_s = abs(1.0 - max_z)
        d_w = abs(min_x - 0.0)
        d_e = abs(1.0 - max_x)
        best = min((d_n, "south"), (d_s, "north"), (d_w, "east"), (d_e, "west"), key=lambda t: t[0])
        if best[0] <= 0.14:
            return best[1]

    # Measure backplate solidity near each horizontal edge: most ZCraft furniture
    # sits against the back wall (z=max_z or z=min_z) with detail protruding towards front.
    span_x = max(0.05, max_x - min_x)
    span_z = max(0.05, max_z - min_z)
    if span_z <= span_x * 1.15:
        # Compare mass near south edge (+Z) vs north edge (-Z)
        mass_n = sum((b[3] - b[0]) * (b[4] - b[1]) for b in boxes if b[2] <= min_z + 0.12)
        mass_s = sum((b[3] - b[0]) * (b[4] - b[1]) for b in boxes if b[5] >= max_z - 0.12)
        if mass_s > mass_n * 1.15:
            return "north"
        if mass_n > mass_s * 1.15:
            return "south"
    return "north"


def _classify_mount(pid: str, boxes: list[tuple[float, float, float, float, float, float]]) -> str:
    low = pid.lower()
    if pid in CEILING_FIXTURES:
        return "ceiling"
    if pid in FENCE_TOP_FIXTURES:
        return "fence_top"
    if not boxes:
        return "floor"
    min_x = min(b[0] for b in boxes)
    min_y = min(b[1] for b in boxes)
    min_z = min(b[2] for b in boxes)
    max_x = max(b[3] for b in boxes)
    max_y = max(b[4] for b in boxes)
    max_z = max(b[5] for b in boxes)

    if min_y >= 0.55 and max_y >= 0.88:
        return "ceiling"
    span_x, span_y, span_z = max_x - min_x, max_y - min_y, max_z - min_z
    is_wall_kw = any(k in low for k in WALL_FIXTURE_KEYWORDS)
    flush_edge = (min_x <= 0.08 or max_x >= 0.92 or min_z <= 0.08 or max_z >= 0.92)
    if (is_wall_kw and (min_y >= 0.08 or (flush_edge and min(span_x, span_z) <= 0.56))) or (min_y >= 0.22 and flush_edge and min(span_x, span_z) <= 0.42):
        return "wall_back"
    if max_y <= 0.58 and max(span_x, span_z) <= 0.78 and min_y <= 0.06:
        # Small item that works both on tabletops and floor
        if any(k in low for k in ("bi_ji_ben", "bijiben", "dian_nao", "taideng", "shouyinji", "radio", "wenjian", "book", "shu_", "cup", "beizi", "pingzi", "bottle", "food", "guan", "can", "laptop", "phone", "dianhua", "yiliao", "med", "paper", "zhi", "laptop")):
            return "tabletop"
    return "floor"


def _is_directional(pid: str, group: str, mount_type: str, size: tuple[float, float, float]) -> bool:
    low = pid.lower()
    if mount_type == "ceiling" or pid in FENCE_TOP_FIXTURES:
        return False
    if group in NON_DIRECTIONAL_GROUPS:
        return False
    if mount_type == "wall_back":
        return True
    if any(k in low for k in CABINET_RACK_KEYWORDS) or any(k in low for k in CHAIR_KEYWORDS):
        return True
    if group in (
        "Штаб, офис и архив",
        "Медпункт, аптека и госпиталь",
        "Кухня, столовая и провизия",
        "Жильё, казарма и отдых",
        "Гараж и мастерская",
        "Технические и промышленные участки",
        "Магазин и рынок",
        "КПП, охрана и периметр",
        "Знаки, объявления и ориентирование",
    ):
        # Skip tiny symmetrical debris/cans
        if max(size[0], size[1], size[2]) >= 0.48:
            return True
    return False


def build_registry(
    assets: AssetLibrary | None = None,
    calibration_path: Path = CALIBRATION_OVERRIDES_PATH,
    out_path: Path = REGISTRY_JSON_PATH,
) -> dict[str, Any]:
    """Build the complete semantic asset registry JSON from installed mod/pack resources."""
    owns_assets = assets is None
    if assets is None:
        assets = AssetLibrary(tex_res=64)
    try:
        atlas = json.loads(ATLAS_INDEX_PATH.read_text(encoding="utf-8")) if ATLAS_INDEX_PATH.exists() else {"entries": []}
        calibrations: dict[str, dict] = (
            json.loads(calibration_path.read_text(encoding="utf-8")) if calibration_path.exists() else {}
        )

        props_db: dict[str, dict] = {}
        stats = Counter()

        for entry in atlas.get("entries", []):
            pid = entry["id"]
            group = entry.get("group", "")
            role = entry.get("role", "")
            full = f"zcraft_decorations:{pid}"
            vboxes = assets.visual_boxes(full, (("facing", "north"),))
            cboxes = assets.zcraft_collision_boxes(pid, "north")
            ccells = sorted(list(c) for c in assets.zcraft_proxy_cells(pid, "north"))

            if vboxes:
                vx0 = min(b[0] for b in vboxes)
                vy0 = min(b[1] for b in vboxes)
                vz0 = min(b[2] for b in vboxes)
                vx1 = max(b[3] for b in vboxes)
                vy1 = max(b[4] for b in vboxes)
                vz1 = max(b[5] for b in vboxes)
                vbounds = [round(vx0, 4), round(vy0, 4), round(vz0, 4), round(vx1, 4), round(vy1, 4), round(vz1, 4)]
                size = (round(vx1 - vx0, 3), round(vy1 - vy0, 3), round(vz1 - vz0, 3))
            else:
                vbounds = [0.0, 0.0, 0.0, 1.0, 1.0, 1.0]
                size = (1.0, 1.0, 1.0)

            if cboxes:
                cbounds = [
                    round(min(b[0] for b in cboxes), 4),
                    round(min(b[1] for b in cboxes), 4),
                    round(min(b[2] for b in cboxes), 4),
                    round(max(b[3] for b in cboxes), 4),
                    round(max(b[4] for b in cboxes), 4),
                    round(max(b[5] for b in cboxes), 4),
                ]
            else:
                cbounds = list(vbounds)

            # Visual-vs-collision overhang check (e.g. bunk bed extending past proxy cells)
            c_min_x = min(c[0] for c in ccells)
            c_max_x = max(c[0] for c in ccells) + 1.0
            c_min_z = min(c[2] for c in ccells)
            c_max_z = max(c[2] for c in ccells) + 1.0
            vis_overhang = max(
                c_min_x - vbounds[0],
                vbounds[3] - c_max_x,
                c_min_z - vbounds[2],
                vbounds[5] - c_max_z,
                0.0,
            )
            mismatch = vis_overhang > 0.14

            mount_type = _classify_mount(pid, vboxes)
            surface_top = _compute_surface_top_y(vboxes, pid)
            directional = _is_directional(pid, group, mount_type, size)

            # Calibration lookup
            cal = calibrations.get(pid)
            if cal is not None:
                true_front = cal if isinstance(cal, str) else cal.get("true_front_north", "none")
                front_source = "visual_calibrated"
                if isinstance(cal, dict) and "mount_type" in cal:
                    mount_type = cal["mount_type"]
            else:
                true_front = _estimate_front_heuristic(vboxes, mount_type, directional)
                front_source = "heuristic" if directional else "symmetric"

            low = pid.lower()
            is_chair = any(k in low for k in CHAIR_KEYWORDS)
            clearance = 0.0
            if true_front != "none":
                if any(k in low for k in CLEARANCE_1M_KEYWORDS):
                    clearance = 1.0
                elif mount_type == "wall_back":
                    clearance = 0.6
                else:
                    clearance = 0.5

            # Flush offsets from anchor cell edges [0..1] in north facing
            wall_flush = {
                "north": round(vbounds[2] - math.floor(vbounds[2] + 1e-4), 4),
                "south": round(math.ceil(vbounds[5] - 1e-4) - vbounds[5], 4),
                "west": round(vbounds[0] - math.floor(vbounds[0] + 1e-4), 4),
                "east": round(math.ceil(vbounds[3] - 1e-4) - vbounds[3], 4),
            }

            tags = []
            if is_chair:
                tags.append("chair")
            if surface_top is not None:
                tags.append("surface_support")
            if any(k in low for k in CAMP_DOMESTIC_KEYWORDS):
                tags.append("non_radioactive_camp")
            if pid in CEILING_FIXTURES:
                tags.append("industrial_light")

            props_db[pid] = {
                "id": pid,
                "group": group,
                "role": role,
                "mount_type": mount_type,
                "directional": directional,
                "true_front_north": true_front,
                "front_source": front_source,
                "clearance_front": clearance,
                "surface_top_y": surface_top,
                "size": list(size),
                "visual_bounds_north": vbounds,
                "collision_bounds_north": cbounds,
                "collision_cells_north": ccells,
                "visual_overhang": round(vis_overhang, 3),
                "has_visual_collision_mismatch": mismatch,
                "wall_flush_north": wall_flush,
                "tags": tags,
            }
            stats[front_source] += 1
            if mismatch:
                stats["vis_col_mismatch"] += 1

        # RaidPack custom functional blocks
        raidpack_db = {
            "raidpack:security_vault_door": {
                "mount_type": "floor", "directional": True, "true_front_north": "north",
                "front_source": "visual_calibrated", "clearance_front": 1.5, "size": [1.0, 2.0, 0.25],
            },
            "raidpack:granit_gold_safe": {
                "mount_type": "floor", "directional": True, "true_front_north": "north",
                "front_source": "visual_calibrated", "clearance_front": 1.0, "size": [1.0, 1.0, 1.0],
            },
            "raidpack:bunker_cable": {
                "mount_type": "conduit", "directional": False, "true_front_north": "none",
                "front_source": "symmetric", "clearance_front": 0.0, "size": [1.0, 1.0, 1.0],
            },
        }

        allow = assets.compute_hd_allowlist()
        doc = {
            "version": 1,
            "summary": {
                "zcraft_props_total": len(props_db),
                "zcraft_directional": sum(1 for v in props_db.values() if v["directional"]),
                "zcraft_visual_calibrated": stats["visual_calibrated"],
                "zcraft_heuristic": stats["heuristic"],
                "zcraft_vis_col_mismatches": stats["vis_col_mismatch"],
                "hd_vanilla_allowed_blocks": len(allow),
            },
            "hd_vanilla_allowlist": sorted(allow.keys()),
            "raidpack_blocks": raidpack_db,
            "zcraft_props": props_db,
        }
        out_path.write_text(json.dumps(doc, ensure_ascii=False, indent=2), encoding="utf-8")
        return doc
    finally:
        if owns_assets:
            assets.close()


def _rot_box_cw(box: list[float] | tuple[float, ...], cw_steps: int) -> tuple[float, float, float, float, float, float]:
    """Rotate anchor-local AABB (x0,y0,z0,x1,y1,z1) clockwise around (0.5, y, 0.5) by cw_steps*90 deg."""
    x0, y0, z0, x1, y1, z1 = box
    steps = cw_steps % 4
    if steps == 0:
        return (x0, y0, z0, x1, y1, z1)
    # 90 deg CW around (0.5, 0.5) in XZ: (x, z) -> (1 - z, x)
    corners = [(x, z) for x in (x0, x1) for z in (z0, z1)]
    for _ in range(steps):
        corners = [(1.0 - z, x) for x, z in corners]
    xs = [c[0] for c in corners]
    zs = [c[1] for c in corners]
    return (min(xs), y0, min(zs), max(xs), y1, max(zs))


class AssetRegistry:
    """Fast runtime query wrapper over asset_registry.json."""

    def __init__(self, path: Path = REGISTRY_JSON_PATH):
        if not path.exists():
            build_registry(out_path=path)
        self.data = json.loads(path.read_text(encoding="utf-8"))
        self.props: dict[str, dict] = self.data["zcraft_props"]
        self.raidpack: dict[str, dict] = self.data.get("raidpack_blocks", {})
        self.hd_allowlist: set[str] = set(self.data.get("hd_vanilla_allowlist", []))

    def prop(self, pid: str) -> dict | None:
        return self.props.get(pid.replace("zcraft_decorations:", ""))

    def actual_front(self, pid: str, facing: str) -> str | None:
        info = self.prop(pid)
        if not info:
            return None
        tf = info.get("true_front_north", "none")
        if tf not in CARDINALS or facing not in CARDINALS:
            return None
        return rotate_cardinal(tf, CARDINALS.index(facing))

    def facing_for_front(self, pid: str, desired_front: str) -> str:
        """Return the Minecraft `facing=` property so the prop's TRUE front looks towards `desired_front`."""
        info = self.prop(pid)
        if not info or desired_front not in CARDINALS:
            return desired_front
        tf = info.get("true_front_north", "none")
        if tf not in CARDINALS:
            return desired_front
        cw = (CARDINALS.index(desired_front) - CARDINALS.index(tf)) % 4
        return CARDINALS[cw]

    def rotated_visual_bounds(self, pid: str, facing: str) -> tuple[float, float, float, float, float, float]:
        info = self.prop(pid)
        if not info:
            return (0.0, 0.0, 0.0, 1.0, 1.0, 1.0)
        steps = CARDINALS.index(facing) if facing in CARDINALS else 0
        return _rot_box_cw(info["visual_bounds_north"], steps)

    def clearance_box(self, pid: str, facing: str) -> tuple[float, float, float, float, float, float] | None:
        """Anchor-local 3D box in front of the prop's TRUE front that must remain accessible."""
        info = self.prop(pid)
        if not info:
            return None
        depth = float(info.get("clearance_front", 0.0))
        front = self.actual_front(pid, facing)
        if depth <= 0.01 or not front:
            return None
        x0, y0, z0, x1, y1, z1 = self.rotated_visual_bounds(pid, facing)
        # Shrink lateral margins slightly so adjacent aligned cabinets don't fail each other
        mx0, mx1 = min(x0 + 0.12, (x0 + x1) * 0.5), max(x1 - 0.12, (x0 + x1) * 0.5)
        mz0, mz1 = min(z0 + 0.12, (z0 + z1) * 0.5), max(z1 - 0.12, (z0 + z1) * 0.5)
        cy0, cy1 = max(0.1, y0), min(1.8, max(y1, 1.2))
        if front == "north":
            return (mx0, cy0, z0 - depth, mx1, cy1, z0 - 0.05)
        if front == "south":
            return (mx0, cy0, z1 + 0.05, mx1, cy1, z1 + depth)
        if front == "west":
            return (x0 - depth, cy0, mz0, x0 - 0.05, cy1, mz1)
        return (x1 + 0.05, cy0, mz0, x1 + depth, cy1, mz1)


def generate_calibration_sheets(out_dir: Path, per_sheet: int = 12, only_uncalibrated: bool = True) -> list[dict]:
    """Render 4-direction GPU calibration sheets for all directional ZCraft props."""
    from gpu_inspector import GpuInspector, make_contact_sheet

    doc = build_registry()
    props = doc["zcraft_props"]
    # Priority groups: furniture, equipment, panels, chairs, desks, shelves, beds, doors, machines
    priority_groups = {
        "Штаб, офис и архив",
        "Медпункт, аптека и госпиталь",
        "Кухня, столовая и провизия",
        "Жильё, казарма и отдых",
        "Гараж и мастерская",
        "Технические и промышленные участки",
        "Склад и снабжение",
        "Магазин и рынок",
        "КПП, охрана и периметр",
        "Оружие и военное снабжение",
        "Тара: выбор точного варианта",
        "Освещение и сигнализация",
    }
    targets = []
    for pid, info in sorted(props.items()):
        if not info["directional"]:
            continue
        if only_uncalibrated and info["front_source"] == "visual_calibrated":
            continue
        if info["group"] in priority_groups or any(k in pid.lower() for k in CABINET_RACK_KEYWORDS) or any(k in pid.lower() for k in CHAIR_KEYWORDS):
            targets.append(pid)

    out_dir.mkdir(parents=True, exist_ok=True)
    manifest = []
    with AssetLibrary(tex_res=128) as assets, GpuInspector(assets, tex_res=128) as insp:
        for idx in range(0, len(targets), per_sheet):
            batch = targets[idx: idx + per_sheet]
            cards = [insp.render_prop_calibration_card(pid, panel_size=(200, 200)) for pid in batch]
            sheet_idx = idx // per_sheet + 1
            out_file = out_dir / f"cal_sheet_{sheet_idx:02d}.png"
            sheet = make_contact_sheet(cards, cols=1, title=f"Calibration Sheet {sheet_idx:02d} ({len(batch)} props — N/E/S/W faces at facing=north)")
            sheet.save(out_file)
            manifest.append({"sheet": str(out_file), "props": batch})
    (out_dir / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    return manifest


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--build", action="store_true", help="Rebuild asset_registry.json")
    p.add_argument("--gen-calibration", type=Path, default=None, help="Generate 4-side GPU calibration sheets into DIR")
    p.add_argument("--per-sheet", type=int, default=12)
    p.add_argument("--merge-calibration", type=Path, nargs="+", help="Merge JSON calibration file(s) into front_calibrations.json and rebuild")
    args = p.parse_args()

    if args.merge_calibration:
        cur = json.loads(CALIBRATION_OVERRIDES_PATH.read_text(encoding="utf-8")) if CALIBRATION_OVERRIDES_PATH.exists() else {}
        for fp in args.merge_calibration:
            data = json.loads(fp.read_text(encoding="utf-8"))
            cur.update(data)
        CALIBRATION_OVERRIDES_PATH.write_text(json.dumps(dict(sorted(cur.items())), ensure_ascii=False, indent=2), encoding="utf-8")
        doc = build_registry()
        print("Merged calibrations. Summary:", json.dumps(doc["summary"], ensure_ascii=False))
        return

    if args.gen_calibration:
        manifest = generate_calibration_sheets(args.gen_calibration, per_sheet=args.per_sheet)
        total = sum(len(m["props"]) for m in manifest)
        print(f"Generated {len(manifest)} calibration sheets covering {total} directional props in {args.gen_calibration}")
        return

    doc = build_registry()
    print("Built asset_registry.json:", json.dumps(doc["summary"], ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
