"""Fast Whitebox / Graybox Layout Generator & Pre-Detailing Approval Gate for Project Y.

Before spending time on fine detailing, FramedBlocks coves, and props, build and
inspect a pure massing Graybox (walls, heights, entrances +10m exterior context,
staircases, corridors, central focal dominants, locked vaults, and lore logic).

Runs `map_verify` immediately and produces:
  - 2D annotated schematic floorplan PNG
  - 3D GPU Clay/Whitebox Cutaway + Player-POV renders (< 2 sec on RTX 3060 Ti)
  - Structured layout audit (empty dancefloors, doorway landings, vault spacing, bidirectional nav)

Usage:
    py -3 _dev/tools/map-studio/whitebox.py --blueprint blueprint.json --out-dir preview/
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

from PIL import Image, ImageDraw, ImageFont

MAP_STUDIO = Path(__file__).resolve().parent
MAP_ADAPT = MAP_STUDIO.parent / "map-adapt"
for p in (MAP_STUDIO, MAP_ADAPT):
    if str(p) not in sys.path:
        sys.path.insert(0, str(p))

from dress_agroprom import state  # noqa: E402
from gpu_inspector import (  # noqa: E402
    CadOverlayData,
    GpuInspector,
    auto_cameras_from_report,
    build_gpu_mesh,
    make_contact_sheet,
    render_cutaway_sheet,
)
from map_verify import print_verify_summary, verify_region  # noqa: E402
from scene_assets import CARDINAL_VEC, WORLD_DEFAULT, AssetLibrary, PlanOverlay, WorldView  # noqa: E402


def build_whitebox_overlay(blueprint: dict[str, Any], base_view: WorldView | None = None) -> tuple[PlanOverlay, tuple[int, int, int, int, int, int]]:
    """Construct an in-memory Whitebox PlanOverlay from a declarative room/route/dominant blueprint."""
    edits: dict[tuple[int, int, int], dict] = {}
    x0, x1, y0, y1, z0, z1 = blueprint["bounds"]

    def fill(bx0, bx1, by0, by1, bz0, bz1, mat, **props):
        st = state(mat, **props)
        for x in range(bx0, bx1 + 1):
            for y in range(by0, by1 + 1):
                for z in range(bz0, bz1 + 1):
                    edits[(x, y, z)] = st

    # 1. Optional solid rock fill if pure underground sandbox (when base_view is None)
    if base_view is None and blueprint.get("solid_matrix", True):
        fill(x0, x1, y0, y1, z0, z1, "stone_bricks")

    # 2. Carve rooms (floor + walls + ceiling + open interior)
    for rm in blueprint.get("rooms", []):
        rx0, rx1, yf, yc, rz0, rz1 = rm["box"]
        fill(rx0, rx1, yf - 1, yc, rz0, rz1, "stone_bricks")
        fill(rx0 + 1, rx1 - 1, yf, yc - 1, rz0 + 1, rz1 - 1, "air")
        fill(rx0 + 1, rx1 - 1, yf - 1, yf - 1, rz0 + 1, rz1 - 1, "smooth_stone")
        # Carve ceiling height cleanly
        fill(rx0 + 1, rx1 - 1, yc, yc, rz0 + 1, rz1 - 1, "quartz_block")

        # Place massing volumes for central dominants (equipment blocks, pillars, partitions, islands)
        for dom in rm.get("dominants", []):
            dx0, dx1, dy0, dy1, dz0, dz1 = dom["box"]
            mat = dom.get("material", "gray_wool")
            fill(dx0, dx1, dy0, dy1, dz0, dz1, mat)

    # 3. Carve corridors
    for cor in blueprint.get("corridors", []):
        cx0, cx1, yf, yc, cz0, cz1 = cor["box"]
        fill(cx0, cx1, yf - 1, yf - 1, cz0, cz1, "smooth_stone")
        fill(cx0, cx1, yf, yc - 1, cz0, cz1, "air")
        fill(cx0, cx1, yc, yc, cz0, cz1, "quartz_block")

    # 4. Carve doorways / portals & mark doors in amber (iron_door / security_vault_door)
    for ent in blueprint.get("entrances", []):
        ex, ey, ez = ent["pos"]
        fac = ent.get("facing", "north")
        w = int(ent.get("width", 1))
        h = int(ent.get("height", 2))
        vx, vz = CARDINAL_VEC.get(fac, (0, -1))
        px, pz = -vz, vx
        for s in range(-1, 2):
            for dw in range(w):
                for dh in range(h):
                    edits[(ex + vx * s + px * dw, ey + dh, ez + vz * s + pz * dw)] = state("air")
                edits[(ex + vx * s + px * dw, ey - 1, ez + vz * s + pz * dw)] = state("smooth_stone")
        if ent.get("door", True):
            edits[(ex, ey, ez)] = state("iron_door", facing=fac, half="lower", hinge="left", open="false", powered="false")
            edits[(ex, ey + 1, ez)] = state("iron_door", facing=fac, half="upper", hinge="left", open="false", powered="false")

    # 5. Simple staircase massing
    for stc in blueprint.get("staircases", []):
        sx, sy, sz = stc["start"]
        sdir = stc["direction"]
        steps = int(stc["steps"])
        width = int(stc.get("width", 2))
        going_up = bool(stc.get("up", True))
        vx, vz = CARDINAL_VEC[sdir]
        px, pz = -vz, vx
        stair_fac = sdir if going_up else {"north": "south", "south": "north", "east": "west", "west": "east"}[sdir]
        for i in range(steps):
            ty = sy + i if going_up else sy - i
            for w in range(width):
                tx, tz = sx + vx * i + px * w, sz + vz * i + pz * w
                edits[(tx, ty - 1, tz)] = state("stone_bricks")
                edits[(tx, ty, tz)] = state("stone_brick_stairs", facing=stair_fac, half="bottom", shape="straight", waterlogged="false")
                for cy in range(ty + 1, ty + 4):
                    edits[(tx, cy, tz)] = state("air")
                edits[(tx, ty + 4, tz)] = state("stone_bricks")

    return PlanOverlay(view=base_view, edits=edits), (x0, x1, y0, y1, z0, z1)


def render_2d_blueprint_plan(blueprint: dict[str, Any], out_path: Path, scale: int = 22) -> Image.Image:
    """Emit a crisp annotated 2D architectural schematic PNG for quick human Whitebox approval."""
    x0, x1, _y0, _y1, z0, z1 = blueprint["bounds"]
    pad = 48
    w = (x1 - x0 + 1) * scale + pad * 2
    h = (z1 - z0 + 1) * scale + pad * 2 + 56
    im = Image.new("RGB", (w, h), (18, 21, 26))
    draw = ImageDraw.Draw(im)

    try:
        f_title = ImageFont.truetype("C:/Windows/Fonts/arialbd.ttf", 18)
        f_lbl = ImageFont.truetype("C:/Windows/Fonts/arialbd.ttf", 13)
        f_sm = ImageFont.truetype("C:/Windows/Fonts/arial.ttf", 11)
    except Exception:
        f_title = f_lbl = f_sm = ImageFont.load_default()

    def to_px(wx: float, wz: float) -> tuple[int, int]:
        return int(pad + (wx - x0) * scale), int(pad + 44 + (wz - z0) * scale)

    # Header
    title = f"WHITEBOX PLAN: {blueprint.get('name', 'Location')}  |  Radioactive={blueprint.get('radioactive', False)}"
    draw.text((14, 10), title, font=f_title, fill=(244, 216, 146))
    if blueprint.get("lore_note"):
        draw.text((14, 34), f"Lore: {blueprint['lore_note'][:110]}", font=f_sm, fill=(180, 192, 206))

    # Grid lines every 4 blocks
    for gx in range(x0, x1 + 1, 4):
        px, py0 = to_px(gx, z0)
        _, py1 = to_px(gx, z1 + 1)
        draw.line((px, py0, px, py1), fill=(32, 37, 44), width=1)
        draw.text((px + 2, py0 - 15), str(gx), font=f_sm, fill=(110, 120, 134))
    for gz in range(z0, z1 + 1, 4):
        px0, py = to_px(x0, gz)
        px1, _ = to_px(x1 + 1, gz)
        draw.line((px0, py, px1, py), fill=(32, 37, 44), width=1)
        draw.text((4, py + 2), str(gz), font=f_sm, fill=(110, 120, 134))

    # Rooms
    for rm in blueprint.get("rooms", []):
        rx0, rx1, yf, yc, rz0, rz1 = rm["box"]
        p0 = to_px(rx0, rz0)
        p1 = to_px(rx1 + 1, rz1 + 1)
        draw.rectangle((p0[0], p0[1], p1[0], p1[1]), fill=(44, 52, 62), outline=(170, 184, 200), width=2)
        draw.text((p0[0] + 6, p0[1] + 6), f"{rm.get('id', '')} ({rx1-rx0-1}x{rz1-rz0-1}m, H={yc-yf})", font=f_lbl, fill=(236, 240, 246))
        if rm.get("purpose"):
            draw.text((p0[0] + 6, p0[1] + 22), rm["purpose"][:40], font=f_sm, fill=(166, 206, 178))
        for dom in rm.get("dominants", []):
            dx0, dx1, _dy0, _dy1, dz0, dz1 = dom["box"]
            dp0 = to_px(dx0, dz0)
            dp1 = to_px(dx1 + 1, dz1 + 1)
            draw.rectangle((dp0[0], dp0[1], dp1[0], dp1[1]), fill=(78, 108, 146), outline=(146, 188, 232), width=2)
            if dom.get("label"):
                draw.text((dp0[0] + 4, dp0[1] + 4), dom["label"][:22], font=f_sm, fill=(255, 255, 255))

    # Corridors (green tint)
    for cor in blueprint.get("corridors", []):
        cx0, cx1, _yf, _yc, cz0, cz1 = cor["box"]
        cp0 = to_px(cx0, cz0)
        cp1 = to_px(cx1 + 1, cz1 + 1)
        draw.rectangle((cp0[0], cp0[1], cp1[0], cp1[1]), outline=(74, 210, 120), width=2)

    # Entrances / Doors (amber)
    for ent in blueprint.get("entrances", []):
        ex, _ey, ez = ent["pos"]
        ep0 = to_px(ex, ez)
        ep1 = to_px(ex + 1, ez + 1)
        draw.rectangle((ep0[0], ep0[1], ep1[0], ep1[1]), fill=(238, 152, 42), outline=(255, 226, 140), width=2)
        draw.text((ep0[0] + 2, ep1[1] + 2), ent.get("note", "DOOR")[:18], font=f_sm, fill=(255, 204, 102))

    # Locked vaults (gold star/box)
    for v in blueprint.get("vaults", []):
        if "safe" in v:
            sx, _sy, sz = v["safe"]
            sp0 = to_px(sx, sz)
            sp1 = to_px(sx + 1, sz + 1)
            draw.rectangle((sp0[0], sp0[1], sp1[0], sp1[1]), fill=(236, 198, 52), outline=(255, 245, 180), width=2)
            draw.text((sp0[0] + 2, sp0[1] - 14), f"SAFE:{v.get('id','')}", font=f_sm, fill=(255, 228, 92))

    out_path.parent.mkdir(parents=True, exist_ok=True)
    im.save(out_path)
    return im


def run_whitebox_gate(blueprint: dict[str, Any], out_dir: Path, *, use_world: Path | None = None) -> dict[str, Any]:
    """Build in-memory Whitebox, verify navigation/layout, and render 2D + 3D Clay preview sheets."""
    base_view = WorldView(use_world) if use_world else None
    overlay, bbox = build_whitebox_overlay(blueprint, base_view=base_view)

    spec = {
        "entrances": [e["pos"] for e in blueprint.get("entrances", [])],
        "targets": [t for t in blueprint.get("targets", [])],
        "vaults": blueprint.get("vaults", []),
        "clean_floor_exception": True,  # Whitebox has no clutter yet!
    }

    out_dir.mkdir(parents=True, exist_ok=True)
    with AssetLibrary(tex_res=128) as assets, GpuInspector(assets, tex_res=128) as insp:
        rep = verify_region(overlay, bbox, assets=assets, spec=spec, check_hd=True, check_composition=True)
        cad = CadOverlayData.from_verify_report(rep)

        plan_2d = out_dir / "whitebox_2d_plan.png"
        render_2d_blueprint_plan(blueprint, plan_2d)

        cutaway_path = out_dir / "whitebox_3d_cutaway.png"
        cut_im = render_cutaway_sheet(
            insp, overlay, bbox,
            clip_y=bbox[3] - 1,
            cad_overlay=cad,
            whitebox=True,
            title=f"WHITEBOX 3D Cutaway & CAD — {blueprint.get('name', '')}",
            size=(760, 480),
        )
        cut_im.save(cutaway_path)

        pov_path = out_dir / "whitebox_3d_pov.png"
        cams = auto_cameras_from_report(bbox, rep, max_views=6)
        mesh = build_gpu_mesh(overlay, assets, bbox, whitebox=True)
        imgs = insp.render_views(mesh, cams, size=(760, 440), whitebox=True, cad_overlay=cad)
        make_contact_sheet(imgs, cols=2, title=f"WHITEBOX Player-POV — {blueprint.get('name', '')}").save(pov_path)

        rep_path = out_dir / "whitebox_verify.json"
        rep_path.write_text(json.dumps(rep, ensure_ascii=False, indent=2), encoding="utf-8")

    return {
        "status": rep["status"],
        "counts": rep["counts"],
        "outputs": {
            "plan_2d": str(plan_2d),
            "cutaway_3d": str(cutaway_path),
            "pov_3d": str(pov_path),
            "verify_json": str(rep_path),
        },
        "report": rep,
    }


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--blueprint", type=Path, required=True)
    p.add_argument("--out-dir", type=Path, required=True)
    p.add_argument("--world", type=Path, default=None, help="Optional world to overlay onto (default: pure synthetic sandbox)")
    args = p.parse_args()

    bp = json.loads(args.blueprint.read_text(encoding="utf-8"))
    res = run_whitebox_gate(bp, args.out_dir, use_world=args.world)
    print_verify_summary(res["report"])
    print("Whitebox outputs:", json.dumps(res["outputs"], ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
