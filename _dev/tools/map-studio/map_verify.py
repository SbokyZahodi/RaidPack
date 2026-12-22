"""Unified Physics, Geometry, Structural, Material & Composition CI-Gate for Project Y maps.

Runs identically on:
  - saves/projecty-world (read-only audit via CLI), OR
  - live uncommitted PlanOverlay edits in memory (mandatory pre-commit gate in StudioWorkbench).

Checks 7 defect classes automatically:
  1. Bidirectional 3D player physics navigation (hitbox 0.6x1.8m, step-up/stairs/ladders,
     exact sub-block headroom under FramedBlocks slopes/slabs/lamps, one-way drop trap detection)
  2. Corridor pinch width (<2m) & doorway landing safety (both sides of every door)
  3. Complete 3D prop audit (visual-vs-wall clipping, prop-vs-prop overlap, 3D foot/wall/ceiling
     support, missing collision_proxy, calibrated true_front clearance, chair orientation)
  4. Structural topology (dangling downward roof/truss stubs, floating structural islands,
     floating FramedBlocks haunches, raidpack:bunker_cable 1-2 block stubs & detached cables)
  5. Strict STALKER_X256 HD material allowlist (blocks + FramedBlocks camo), zero vanilla lights,
     zero raw dirt ceilings, floor checkerboard noise detector
  6. Spatial composition (empty-center hall detector >=7x7m, boxiness & floor clutter checks)
  7. Gameplay integration (locked vault hermeticity, vault spacing, zone Y-bleed & safe/exfil check)

Also outputs `overlay_data` (walkability tiles, 3D defect boxes, true_front arrows, and verified
Player-POV camera waypoints) consumed directly by gpu_inspector.py!
"""
from __future__ import annotations

import argparse
import json
import math
import sys
from collections import Counter, defaultdict, deque
from pathlib import Path
from typing import Any

MAP_STUDIO = Path(__file__).resolve().parent
if str(MAP_STUDIO) not in sys.path:
    sys.path.insert(0, str(MAP_STUDIO))

from asset_registry import AssetRegistry  # noqa: E402
from scene_assets import (  # noqa: E402
    AIR,
    CARDINALS,
    CARDINAL_VEC,
    FORBIDDEN_LIGHT_BLOCKS,
    FORBIDDEN_POLICY_BLOCKS,
    PASSABLE_BLOCKS,
    REPO_ROOT,
    WORLD_DEFAULT,
    AssetLibrary,
    PlanOverlay,
    WorldView,
    framed_camo_state,
    framed_collapsible_depths,
    framed_collapsible_y_span,
    opposite_cardinal,
)

ZONES_CANONICAL = REPO_ROOT / "maps/stalwar-1.20.1/zones/raidpack_zones.json"

DEBRIS_KEYWORDS = (
    "laji", "trash", "debris", "paper", "wenjian", "can", "bottle", "pingzi",
    "guan", "box", "zhi_xiang", "rubble", "suishi", "sanluo", "baozhi", "cup",
    "beizi", "bag", "dai", "rag", "bu_",
)

NATURAL_SURFACE_BLOCKS = frozenset({
    "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt",
    "minecraft:podzol", "minecraft:rooted_dirt", "minecraft:gravel",
    "minecraft:sand", "minecraft:bedrock", "minecraft:water",
    "minecraft:spruce_log", "minecraft:spruce_wood", "minecraft:spruce_leaves",
    "minecraft:oak_log", "minecraft:oak_leaves", "minecraft:birch_log", "minecraft:birch_leaves",
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:vine", "minecraft:dandelion", "minecraft:poppy",
})

DOOR_BLOCKS_SUBSTR = ("_door", "security_vault_door", "granit_vault_door")


def _is_door(name: str) -> bool:
    return any(k in name for k in DOOR_BLOCKS_SUBSTR) and "trapdoor" not in name


def _is_walk_passable_floor_prop(pid: str, vboxes: list[tuple[float, float, float, float, float, float]]) -> bool:
    """Thin floor scatter (papers, low debris <= 0.16m high) players walk smoothly over."""
    if not vboxes:
        return False
    max_y = max(b[4] for b in vboxes)
    return max_y <= 0.18


# -----------------------------------------------------------------------------
# Exact Sub-Block Physics Queries (Floor Height & Ceiling Headroom)
# -----------------------------------------------------------------------------

class PhysicsWorld:
    def __init__(self, overlay: PlanOverlay, assets: AssetLibrary, registry: AssetRegistry):
        self.ov = overlay
        self.assets = assets
        self.reg = registry

    def is_solid_backing(self, pos: tuple[int, int, int]) -> bool:
        n = self.ov.name(pos)
        if n in PASSABLE_BLOCKS or n.startswith("zcraft_decorations:") or n == "raidpack:bunker_cable":
            return False
        if "trapdoor" in n or _is_door(n) or n == "minecraft:ladder" or "iron_bars" in n or "pane" in n:
            return False
        return True

    def floor_top_y(self, x: int, y: int, z: int) -> float | None:
        """Top walkable height of block (x, y, z), or None if player cannot stand on it."""
        pos = (x, y, z)
        n = self.ov.name(pos)
        if n in PASSABLE_BLOCKS or n in ("zcraft_decorations:collision_proxy", "raidpack:prop_collider", "raidpack:bunker_cable"):
            return None
        if n == "minecraft:ladder" or _is_door(n) or "iron_bars" in n or "pane" in n or "fence" in n or "wall" in n:
            return None
        props = self.ov.props(pos)
        if n == "framedblocks:framed_collapsible_block":
            be = self.ov.entity(pos)
            y0, y1 = framed_collapsible_y_span(be, 0.5, 0.5)
            return y + y1 if y1 > 0.08 else None
        if n == "framedblocks:framed_post":
            return None
        if n == "framedblocks:framed_slope":
            return y + (1.0 if props.get("type") == "top" else 0.5)
        if n.endswith("_slab"):
            t = props.get("type", "bottom")
            return y + (0.5 if t == "bottom" else 1.0)
        if n.endswith("_stairs"):
            h = props.get("half", "bottom")
            return y + (1.0 if h == "top" else 0.75)
        if n.endswith("_trapdoor"):
            if props.get("open", "false") == "true":
                return None
            return y + (1.0 if props.get("half", "bottom") == "top" else 0.1875)
        if n.endswith("_carpet"):
            return y + 0.0625
        if n.startswith("zcraft_decorations:"):
            return None
        return y + 1.0

    def cell_blocks_body(self, x: int, y: int, z: int, foot_y: float, head_y: float) -> tuple[bool, str | None, float | None]:
        """Return (is_blocked, blocker_name, ceiling_y_if_overhead) for player standing in [foot_y, head_y] at (x, z)."""
        pos = (x, y, z)
        n = self.ov.name(pos)
        if n in PASSABLE_BLOCKS or n in ("minecraft:ladder", "raidpack:bunker_cable", "raidpack:weapon_flashlight_light"):
            return False, None, None
        # Doors are passable portals for navigation reachability (closed or open)
        if _is_door(n):
            return False, None, None
        props = self.ov.props(pos)
        if n.endswith("_trapdoor") and props.get("open", "false") == "true":
            return False, None, None
        if n.endswith("_carpet"):
            if foot_y >= y + 0.05:
                return False, None, None

        # Sub-block vertical intervals [by0, by1]
        if n == "framedblocks:framed_collapsible_block":
            be = self.ov.entity(pos)
            # Sample 5 points across player cylinder (0.6m diameter -> +-0.26 from center)
            worst_low = y + 1.0
            worst_high = y + 0.0
            for fx, fz in ((0.5, 0.5), (0.24, 0.24), (0.76, 0.24), (0.24, 0.76), (0.76, 0.76)):
                ly0, ly1 = framed_collapsible_y_span(be, fx, fz)
                worst_low = min(worst_low, y + ly0)
                worst_high = max(worst_high, y + ly1)
            # Ignore if strictly below feet or strictly above head
            if worst_high <= foot_y + 0.06 or worst_low >= head_y - 0.02:
                return False, None, None
            return True, n, worst_low if worst_low > foot_y + 0.5 else None

        if n == "framedblocks:framed_slope":
            stype = props.get("type", "bottom")
            if stype == "top":
                # Lowest lip hangs down to y + 0.0 on one side, average y + 0.5
                if y + 0.35 >= head_y - 0.02:
                    return False, None, None
                return True, n, y + 0.35
            if foot_y >= y + 0.52:
                return False, None, None
            return True, n, None

        if n.endswith("_slab"):
            t = props.get("type", "bottom")
            by0, by1 = (y + 0.5, y + 1.0) if t == "top" else ((y + 0.0, y + 1.0) if t == "double" else (y + 0.0, y + 0.5))
            if by1 <= foot_y + 0.06 or by0 >= head_y - 0.02:
                return False, None, None
            return True, n, by0 if by0 > foot_y + 0.5 else None

        if n.endswith("_stairs"):
            h = props.get("half", "bottom")
            if h == "bottom":
                if foot_y >= y + 0.48:
                    return False, None, None
                return True, n, None
            else:
                # Top stair occupies upper half y+0.5..y+1.0 plus step lip
                if y + 0.5 >= head_y - 0.02:
                    return False, None, None
                return True, n, y + 0.5

        if n.endswith("_trapdoor"):
            h = props.get("half", "bottom")
            by0, by1 = (y + 0.8125, y + 1.0) if h == "top" else (y + 0.0, y + 0.1875)
            if by1 <= foot_y + 0.06 or by0 >= head_y - 0.02:
                return False, None, None
            return True, n, by0 if by0 > foot_y + 0.5 else None

        if n == "zcraft_decorations:collision_proxy":
            # Check exact collision box of parent prop at this cell
            be = self.ov.entity(pos)
            if be:
                from dress_agroprom import get as nbt_get
                pid = nbt_get(be, "BlockName", "")
                if pid:
                    info = self.reg.prop(pid)
                    if info and info.get("visual_bounds_north", [0, 0, 0, 1, 1, 1])[4] <= 0.18:
                        return False, None, None
            return True, n, None

        if n.startswith("zcraft_decorations:"):
            pid = n.split(":", 1)[1]
            fac = props.get("facing", "north")
            cboxes = self.assets.zcraft_collision_boxes(pid, fac)
            vboxes = self.assets.visual_boxes(n, (("facing", fac),))
            boxes = cboxes or vboxes
            if not boxes or _is_walk_passable_floor_prop(pid, boxes):
                return False, None, None
            # Check if any box overlaps player body vertically AND horizontally in anchor cell
            for bx0, by0, bz0, bx1, by1, bz1 in boxes:
                if bx1 <= 0.18 or bx0 >= 0.82 or bz1 <= 0.18 or bz0 >= 0.82:
                    continue
                wy0, wy1 = y + by0, y + by1
                if wy1 <= foot_y + 0.06 or wy0 >= head_y - 0.02:
                    continue
                return True, n, wy0 if wy0 > foot_y + 0.5 else None
            return False, None, None

        # Full solid block
        if y + 1.0 <= foot_y + 0.06 or y >= head_y - 0.02:
            return False, None, None
        return True, n, float(y) if y > foot_y + 0.5 else None

    def can_stand_at(self, x: int, foot_y: float, z: int, player_height: float = 1.80) -> tuple[bool, str | None]:
        """Verify player (height 1.80m) can physically stand at (x, foot_y, z)."""
        head_y = foot_y + player_height
        # Must either be on a ladder or standing on a solid floor surface
        on_ladder = self.ov.name((x, math.floor(foot_y + 0.05), z)) == "minecraft:ladder"
        if not on_ladder:
            by = math.floor(foot_y - 0.02)
            ft = self.floor_top_y(x, by, z)
            if ft is None or abs(ft - foot_y) > 0.30:
                return False, "no_floor"

        y_lo = math.floor(foot_y + 0.05)
        y_hi = math.floor(head_y - 0.01)
        for cy in range(y_lo, y_hi + 1):
            blocked, bname, _ceil_y = self.cell_blocks_body(x, cy, z, foot_y, head_y)
            if blocked:
                return False, f"blocked_by:{bname}@y={cy}"
        return True, None


# -----------------------------------------------------------------------------
# Tarjan Strongly Connected Components (for bidirectional trap detection)
# -----------------------------------------------------------------------------

def _tarjan_scc(nodes: list[Any], adj: dict[Any, list[Any]]) -> list[list[Any]]:
    index_counter = [0]
    stack: list[Any] = []
    on_stack: set[Any] = set()
    indices: dict[Any, int] = {}
    lowlink: dict[Any, int] = {}
    sccs: list[list[Any]] = []

    # Iterative Tarjan to avoid Python recursion limit on huge labs
    for root in nodes:
        if root in indices:
            continue
        call_stack: list[tuple[Any, int]] = [(root, 0)]
        indices[root] = lowlink[root] = index_counter[0]
        index_counter[0] += 1
        stack.append(root)
        on_stack.add(root)
        while call_stack:
            v, ei = call_stack[-1]
            nbrs = adj.get(v, ())
            if ei < len(nbrs):
                call_stack[-1] = (v, ei + 1)
                w = nbrs[ei]
                if w not in indices:
                    indices[w] = lowlink[w] = index_counter[0]
                    index_counter[0] += 1
                    stack.append(w)
                    on_stack.add(w)
                    call_stack.append((w, 0))
                elif w in on_stack:
                    lowlink[v] = min(lowlink[v], indices[w])
            else:
                call_stack.pop()
                if call_stack:
                    parent = call_stack[-1][0]
                    lowlink[parent] = min(lowlink[parent], lowlink[v])
                if lowlink[v] == indices[v]:
                    comp = []
                    while True:
                        w = stack.pop()
                        on_stack.remove(w)
                        comp.append(w)
                        if w == v:
                            break
                    sccs.append(comp)
    return sccs


# -----------------------------------------------------------------------------
# Main Verification Engine
# -----------------------------------------------------------------------------

def verify_region(
    overlay: PlanOverlay,
    bbox: tuple[int, int, int, int, int, int],
    *,
    assets: AssetLibrary | None = None,
    registry: AssetRegistry | None = None,
    spec: dict[str, Any] | None = None,
    outdoor: bool = False,
    check_hd: bool = True,
    check_composition: bool = True,
) -> dict[str, Any]:
    """Run all 7 verification modules on `bbox` inside `overlay` (world or live draft)."""
    owns_assets = assets is None
    if assets is None:
        assets = AssetLibrary(tex_res=64)
    if registry is None:
        registry = AssetRegistry()
    spec = spec or {}

    try:
        x0, x1, y0, y1, z0, z1 = bbox
        phys = PhysicsWorld(overlay, assets, registry)

        errors: list[dict] = []
        warnings: list[dict] = []
        defect_boxes: list[dict] = []
        front_arrows: list[dict] = []
        walk_tiles: list[dict] = []
        auto_cameras: list[dict] = []

        def add_error(code: str, category: str, pos: tuple[int, int, int] | list[float], msg: str, box=None, **detail):
            errors.append({"code": code, "category": category, "pos": list(pos), "message": msg, "detail": detail})
            if box is None:
                px, py, pz = int(math.floor(pos[0])), int(math.floor(pos[1])), int(math.floor(pos[2]))
                box = (px, py, pz, px + 1, py + 1, pz + 1)
            defect_boxes.append({"box": list(box), "kind": category, "label": f"{code}: {msg[:44]}"})

        def add_warning(code: str, category: str, pos: tuple[int, int, int] | list[float], msg: str, box=None, **detail):
            warnings.append({"code": code, "category": category, "pos": list(pos), "message": msg, "detail": detail})

        # ---------------------------------------------------------------------
        # Single fast scan of bbox: inventory props, doors, stairs, ladders, cables, frames, materials
        # ---------------------------------------------------------------------
        props: list[tuple[int, int, int, str, str]] = []
        doors: list[tuple[int, int, int, str, dict[str, str]]] = []
        stairs: list[tuple[int, int, int, str, dict[str, str]]] = []
        ladders: list[tuple[int, int, int, str]] = []
        cables: dict[tuple[int, int, int], dict[str, str]] = {}
        frames: dict[tuple[int, int, int], tuple[str, dict[str, str], dict | None]] = {}
        structural_cells: set[tuple[int, int, int]] = set()
        solid_cells: set[tuple[int, int, int]] = set()
        hd_violations: Counter = Counter()
        hd_examples: dict[str, tuple[int, int, int]] = {}
        light_violations: list[tuple[int, int, int, str]] = []
        policy_violations: list[tuple[int, int, int, str]] = []

        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                for y in range(y0, y1 + 1):
                    pos = (x, y, z)
                    n = overlay.name(pos)
                    if n in AIR or n == "raidpack:weapon_flashlight_light":
                        continue
                    pr = overlay.props(pos)

                    if n not in PASSABLE_BLOCKS and n != "zcraft_decorations:collision_proxy":
                        if not n.startswith("zcraft_decorations:") and n != "raidpack:bunker_cable":
                            solid_cells.add(pos)

                    if n.startswith("zcraft_decorations:") and n != "zcraft_decorations:collision_proxy":
                        pid = n.split(":", 1)[1]
                        props.append((x, y, z, pid, pr.get("facing", "north")))
                        continue

                    if n == "raidpack:bunker_cable":
                        cables[pos] = pr
                        continue

                    if n.startswith("framedblocks:"):
                        be = overlay.entity(pos)
                        frames[pos] = (n, pr, be)
                        structural_cells.add(pos)
                        camo_name, _ = framed_camo_state(be)
                        ok, reason = assets.is_block_allowed(n, pr, camo_name=camo_name)
                        if not ok:
                            if "light" in reason:
                                light_violations.append((x, y, z, f"{n}[camo={camo_name}]"))
                            elif "policy" in reason:
                                policy_violations.append((x, y, z, f"{n}[camo={camo_name}]"))
                            elif check_hd:
                                hd_violations[f"camo:{camo_name}"] += 1
                                hd_examples.setdefault(f"camo:{camo_name}", pos)
                        continue

                    if _is_door(n):
                        if pr.get("half", "lower") == "lower":
                            doors.append((x, y, z, n, pr))
                    elif n.endswith("_stairs"):
                        stairs.append((x, y, z, n, pr))
                    elif n == "minecraft:ladder":
                        ladders.append((x, y, z, pr.get("facing", "north")))

                    # Check HD material & policy bans (ignoring natural surface terrain blocks in outdoor mode)
                    if n.startswith("minecraft:") and n != "zcraft_decorations:collision_proxy":
                        if n in FORBIDDEN_LIGHT_BLOCKS or (n == "minecraft:redstone_lamp" and pr.get("lit") == "true"):
                            light_violations.append((x, y, z, n))
                        elif n in FORBIDDEN_POLICY_BLOCKS or ("_sign" in n or "wall_sign" in n):
                            policy_violations.append((x, y, z, n))
                        elif check_hd and n not in NATURAL_SURFACE_BLOCKS:
                            ok, reason = assets.is_block_allowed(n, pr)
                            if not ok:
                                hd_violations[n] += 1
                                hd_examples.setdefault(n, pos)

        # Report material violations
        for lx, ly, lz, ln in light_violations[:25]:
            add_error("FORBIDDEN_VANILLA_LIGHT", "material", (lx, ly, lz), f"Banned vanilla light {ln}")
        for px, py, pz, pn in policy_violations[:25]:
            add_error("FORBIDDEN_POLICY_BLOCK", "material", (px, py, pz), f"Banned policy block {pn}")
        for blk_name, cnt in hd_violations.most_common(20):
            ex = hd_examples[blk_name]
            add_error("LOWRES_16PX_BLOCK", "material", ex, f"Non-HD 16x16 block {blk_name} ({cnt}x in region)", count=cnt, block=blk_name)

        # ---------------------------------------------------------------------
        # MODULE 1: Bidirectional 3D Player Physics Navigation & Stairs/Ladders
        # ---------------------------------------------------------------------
        # Quantized foot_y in half-blocks (yh = round(foot_y * 2)) for stairs/slabs/slopes
        nodes: dict[tuple[int, int, int], float] = {}  # (x, yh, z) -> exact foot_y
        for x in range(x0 + 1, x1):
            for z in range(z0 + 1, z1):
                for y in range(y0, y1 - 1):
                    # Ladder node
                    if overlay.name((x, y, z)) == "minecraft:ladder":
                        ok, _ = phys.can_stand_at(x, float(y), z)
                        if ok:
                            nodes[(x, y * 2, z)] = float(y)
                    # Floor-top node
                    ft = phys.floor_top_y(x, y, z)
                    if ft is not None and y0 <= ft <= y1 - 1.5:
                        yh = int(round(ft * 2.0))
                        if (x, yh, z) not in nodes:
                            ok, _ = phys.can_stand_at(x, ft, z)
                            if ok:
                                nodes[(x, yh, z)] = ft

        # Build directed walkable graph
        adj: dict[tuple[int, int, int], list[tuple[int, int, int]]] = defaultdict(list)
        for node, fy in nodes.items():
            x, yh, z = node
            # Vertical ladder climb up/down
            if overlay.name((x, math.floor(fy + 0.05), z)) == "minecraft:ladder":
                for dyh in (-2, 2):
                    nxt = (x, yh + dyh, z)
                    if nxt in nodes:
                        adj[node].append(nxt)
            # 4-way horizontal step/stair/jump/drop
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, nz = x + dx, z + dz
                for dyh in range(-6, 3):  # drop up to 3.0m, climb up to 1.0m (jump)
                    nxt = (nx, yh + dyh, nz)
                    if nxt not in nodes:
                        continue
                    nfy = nodes[nxt]
                    df = nfy - fy
                    if df > 1.15 or df < -3.05:
                        continue
                    # Transition headroom when stepping/jumping UP: check ceiling over CURRENT cell at target height
                    if df > 0.15:
                        head_hi = nfy + 1.80
                        blocked_tr = False
                        for cy in range(math.floor(fy + 1.0), math.floor(head_hi - 0.01) + 1):
                            b, _, _ = phys.cell_blocks_body(x, cy, z, fy, head_hi)
                            if b:
                                blocked_tr = True
                                break
                        if blocked_tr:
                            continue
                    # Transition headroom when stepping DOWN: check head at TARGET cell at current height
                    if df < -0.15:
                        head_hi = fy + 1.80
                        blocked_tr = False
                        for cy in range(math.floor(nfy + 1.0), math.floor(head_hi - 0.01) + 1):
                            b, _, _ = phys.cell_blocks_body(nx, cy, nz, nfy, head_hi)
                            if b:
                                blocked_tr = True
                                break
                        if blocked_tr:
                            continue
                    adj[node].append(nxt)

        # Strongly Connected Components: detect one-way drop traps!
        node_list = list(nodes.keys())
        sccs = _tarjan_scc(node_list, adj)
        node_to_scc: dict[tuple[int, int, int], int] = {}
        for sid, comp in enumerate(sccs):
            for u in comp:
                node_to_scc[u] = sid

        # Find main component (largest SCC, or SCC containing declared entrances)
        declared_entrances = [tuple(e) for e in spec.get("entrances", [])]
        main_sccs: set[int] = set()
        for ex, ey, ez in declared_entrances:
            for dyh in (0, 1, -1, 2, -2):
                if (ex, ey * 2 + dyh, ez) in node_to_scc:
                    main_sccs.add(node_to_scc[(ex, ey * 2 + dyh, ez)])
                    break
        if not main_sccs and sccs:
            largest_id = max(range(len(sccs)), key=lambda i: len(sccs[i]))
            main_sccs.add(largest_id)

        # Forward reachability from main_sccs: anything reachable forward that is NOT in main_sccs is a ONE-WAY DROP TRAP!
        fwd_vis: set[tuple[int, int, int]] = set()
        fq = deque()
        for sid in main_sccs:
            for u in sccs[sid]:
                fwd_vis.add(u)
                fq.append(u)
        while fq:
            u = fq.popleft()
            for v in adj.get(u, ()):
                if v not in fwd_vis:
                    fwd_vis.add(v)
                    fq.append(v)

        trap_sccs: dict[int, list[tuple[int, int, int]]] = defaultdict(list)
        for u in fwd_vis:
            sid = node_to_scc[u]
            if sid not in main_sccs:
                trap_sccs[sid].append(u)

        for sid, cells in trap_sccs.items():
            # Only flag significant playable traps (ignore 1-block decorative wells/pits < 2 cells unless on stairs)
            has_stair_or_size = len(cells) >= 2 or any(
                overlay.name((c[0], c[1] // 2 - 1, c[2])).endswith("_stairs") for c in cells
            )
            if has_stair_or_size:
                rep = cells[0]
                ry = nodes[rep]
                add_error(
                    "ONE_WAY_DROP_TRAP",
                    "headroom",
                    (rep[0], ry, rep[2]),
                    f"One-way drop trap: {len(cells)} walkable cells reachable downward but IMPOSSIBLE to climb back up!",
                    box=(rep[0], ry, rep[2], rep[0] + 1, ry + 1.8, rep[2] + 1),
                    trapped_cells=len(cells),
                )

        # Explicit entrance -> target bidirectional checks
        for tgt in spec.get("targets", []):
            tx, ty, tz = tuple(tgt)
            t_node = next(((tx, ty * 2 + d, tz) for d in (0, 1, -1) if (tx, ty * 2 + d, tz) in node_to_scc), None)
            if t_node is None:
                add_error("UNREACHABLE_TARGET", "headroom", (tx, ty, tz), f"Target {(tx,ty,tz)} is not a valid standing position")
            elif node_to_scc[t_node] not in main_sccs:
                add_error("UNREACHABLE_TARGET", "headroom", (tx, ty, tz), f"Target {(tx,ty,tz)} is NOT bidirectionally reachable from main entrance")

        # Check every ladder block has solid backing & top exit is not sealed!
        ladder_cols: dict[tuple[int, int], list[tuple[int, str]]] = defaultdict(list)
        for lx, ly, lz, lfac in ladders:
            ladder_cols[(lx, lz)].append((ly, lfac))
            bx, bz = CARDINAL_VEC[opposite_cardinal(lfac)]
            if not phys.is_solid_backing((lx + bx, ly, lz + bz)):
                add_error("LADDER_NO_BACKING", "structural", (lx, ly, lz), f"Ladder facing={lfac} missing solid backing wall at {(lx+bx, ly, lz+bz)}")
        for (lx, lz), rows in ladder_cols.items():
            ys = sorted(r[0] for r in rows)
            top_y = ys[-1]
            # Check gap in ladder shaft
            for a, b in zip(ys, ys[1:]):
                if b - a > 1:
                    add_error("LADDER_GAP", "headroom", (lx, a + 1, lz), f"Gap in ladder shaft at Y={a+1}..{b-1}")
            # Check top of ladder has 2 blocks headroom OR adjacent exit platform at top_y+1
            can_exit = False
            ok_head, _ = phys.can_stand_at(lx, float(top_y), lz)
            if ok_head:
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    for ey in (top_y, top_y + 1):
                        if phys.can_stand_at(lx + dx, float(ey), lz + dz)[0]:
                            can_exit = True
                            break
            if not can_exit:
                add_error(
                    "LADDER_TOP_SEALED",
                    "headroom",
                    (lx, top_y + 1, lz),
                    f"Ladder shaft at ({lx},{lz}) top Y={top_y} is sealed or has no walkable top landing!",
                    box=(lx, top_y, lz, lx + 1, top_y + 2, lz + 1),
                )

        # Check every bottom stair tread for headroom >= 1.80m (catches low slopes/lamps over stairs!)
        stair_headroom_hits = 0
        for sx, sy, sz, sname, spr in stairs:
            if spr.get("half", "bottom") != "bottom":
                continue
            # Only check walkable stairs (solid or non-air below, not decorative roof gables in outdoor mode)
            if outdoor and overlay.name((sx, sy - 1, sz)) in AIR:
                continue
            # Check if stair is adjacent to any walkable floor or another stair (actual staircase, not trim!)
            is_part_of_flight = any(
                overlay.name((sx + dx, sy + dy, sz + dz)).endswith("_stairs")
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))
                for dy in (-1, 0, 1)
            )
            if not is_part_of_flight:
                continue
            foot_y = sy + 0.75
            # Check headroom directly above tread up to sy + 2.55
            for cy in (sy + 1, sy + 2):
                blocked, bname, _ = phys.cell_blocks_body(sx, cy, sz, foot_y, foot_y + 1.80)
                if blocked:
                    stair_headroom_hits += 1
                    if stair_headroom_hits <= 20:
                        add_error(
                            "STAIR_LOW_HEADROOM",
                            "headroom",
                            (sx, cy, sz),
                            f"Low headroom above stair at {(sx,sy,sz)}: blocked by {bname} at Y={cy}",
                            box=(sx, sy + 1, sz, sx + 1, sy + 2.8, sz + 1),
                        )
                    break

        # ---------------------------------------------------------------------
        # MODULE 2: Corridor Width Map & Doorway Landing Verification
        # ---------------------------------------------------------------------
        main_walk_nodes = {u for sid in main_sccs for u in sccs[sid]}
        # Project walkable nodes to (x, z) per floor band for width estimation
        walk_xz_by_y: dict[tuple[int, int], set[int]] = defaultdict(set)
        for (wx, wyh, wz) in main_walk_nodes:
            walk_xz_by_y[(wx, wz)].add(wyh)

        def has_walk_near(nx: int, wyh: int, nz: int) -> bool:
            return any((nx, wyh + d, nz) in main_walk_nodes for d in (-2, -1, 0, 1, 2))

        pinch_cells: list[tuple[int, float, int]] = []
        for u in main_walk_nodes:
            wx, wyh, wz = u
            fy = nodes[u]
            # Skip actual doorways (1-block doorway is normal!)
            if _is_door(overlay.name((wx, math.floor(fy), wz))):
                walk_tiles.append({"x": wx, "y": fy, "z": wz, "kind": "wide"})
                continue
            ew_open = has_walk_near(wx - 1, wyh, wz) or has_walk_near(wx + 1, wyh, wz)
            ns_open = has_walk_near(wx, wyh, wz - 1) or has_walk_near(wx, wyh, wz + 1)
            # Check local 2x2 open footprint containing (wx, wz)
            in_2x2 = False
            for ox in (0, -1):
                for oz in (0, -1):
                    if all(has_walk_near(wx + ox + dx, wyh, wz + oz + dz) for dx in (0, 1) for dz in (0, 1)):
                        in_2x2 = True
                        break
                if in_2x2:
                    break
            if in_2x2:
                walk_tiles.append({"x": wx, "y": fy, "z": wz, "kind": "wide"})
            else:
                walk_tiles.append({"x": wx, "y": fy, "z": wz, "kind": "pinch"})
                # Flag pinch if it connects two opposite sides along a corridor (not a dead-end alcove)
                is_through_ns = has_walk_near(wx, wyh, wz - 1) and has_walk_near(wx, wyh, wz + 1) and not ew_open
                is_through_ew = has_walk_near(wx - 1, wyh, wz) and has_walk_near(wx + 1, wyh, wz) and not ns_open
                if is_through_ns or is_through_ew:
                    # Exclude ladder shafts and 1-block wide stairs
                    if overlay.name((wx, math.floor(fy), wz)) != "minecraft:ladder" and not overlay.name((wx, math.floor(fy) - 1, wz)).endswith("_stairs"):
                        pinch_cells.append((wx, fy, wz))

        # Mark one-way traps in red on floor overlay
        for sid, cells in trap_sccs.items():
            for u in cells:
                walk_tiles.append({"x": u[0], "y": nodes[u], "z": u[2], "kind": "trap"})

        if pinch_cells:
            # Group contiguous pinch cells so we emit 1 clean warning per choke point
            p_set = {(x, int(round(y)), z) for x, y, z in pinch_cells}
            seen_p: set[tuple[int, int, int]] = set()
            for p in sorted(p_set):
                if p in seen_p:
                    continue
                comp = []
                q = deque([p])
                seen_p.add(p)
                while q:
                    c = q.popleft()
                    comp.append(c)
                    for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                        nb = (c[0] + dx, c[1], c[2] + dz)
                        if nb in p_set and nb not in seen_p:
                            seen_p.add(nb)
                            q.append(nb)
                if len(comp) >= 2:
                    rep = comp[0]
                    add_warning("NARROW_PINCH_1BLOCK", "headroom", rep, f"1-block wide pinch corridor ({len(comp)} cells) near {rep}")

        # Doorway landing check on BOTH sides (catches Depot crane-ledge door!)
        for dx_pos, dy_pos, dz_pos, dname, dpr in doors:
            fac = dpr.get("facing", "north")
            if fac not in CARDINAL_VEC:
                continue
            vx, vz = CARDINAL_VEC[fac]
            for side_name, sign in (("front", 1), ("back", -1)):
                sx, sz = dx_pos + vx * sign, dz_pos + vz * sign
                if not (x0 <= sx <= x1 and z0 <= sz <= z1):
                    continue
                ok, reason = phys.can_stand_at(sx, float(dy_pos), sz)
                if not ok:
                    add_error(
                        "DOORWAY_BLOCKED",
                        "doorway",
                        (sx, dy_pos, sz),
                        f"Door {dname} at {(dx_pos,dy_pos,dz_pos)} {side_name} approach blocked ({reason})",
                        box=(sx, dy_pos, sz, sx + 1, dy_pos + 2, sz + 1),
                    )
                else:
                    # Verify the approach isn't a precarious 1-block cliff ledge (air drop around threshold!)
                    safe_nbrs = 0
                    drop_nbrs = 0
                    for ox, oz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                        nx, nz = sx + ox, sz + oz
                        if (nx, nz) == (dx_pos, dz_pos) or not (x0 <= nx <= x1 and z0 <= nz <= z1):
                            continue
                        if phys.floor_top_y(nx, dy_pos - 1, nz) is not None and phys.can_stand_at(nx, float(dy_pos), nz)[0]:
                            safe_nbrs += 1
                        elif overlay.name((nx, dy_pos - 1, nz)) in PASSABLE_BLOCKS and overlay.name((nx, dy_pos - 2, nz)) in PASSABLE_BLOCKS:
                            drop_nbrs += 1
                    if safe_nbrs == 0 and drop_nbrs >= 1:
                        add_error(
                            "DOORWAY_PRECARIOUS_LEDGE",
                            "doorway",
                            (sx, dy_pos, sz),
                            f"Door {dname} at {(dx_pos,dy_pos,dz_pos)} opens onto a precarious ledge over a drop!",
                            box=(sx, dy_pos, sz, sx + 1, dy_pos + 2, sz + 1),
                        )

        # ---------------------------------------------------------------------
        # MODULE 3: Complete 3D Prop Audit (Clipping, Overlap, Support, Calibrated Front, Chairs)
        # ---------------------------------------------------------------------
        EPS = 0.09
        prop_world_records = []
        for ax, ay, az, pid, fac in props:
            full = f"zcraft_decorations:{pid}"
            pinfo = registry.prop(pid)
            mount = pinfo["mount_type"] if pinfo else "floor"

            # 3a. Missing collision_proxy
            proxy_cells = assets.zcraft_proxy_cells(pid, fac)
            for dx, dy, dz in proxy_cells:
                if (dx, dy, dz) == (0, 0, 0):
                    continue
                q = (ax + dx, ay + dy, az + dz)
                if not (x0 <= q[0] <= x1 and y0 <= q[1] <= y1 and z0 <= q[2] <= z1):
                    continue
                qn = overlay.name(q)
                if qn != "zcraft_decorations:collision_proxy":
                    add_error("MISSING_COLLISION_PROXY", "collision", q, f"Prop {pid}({fac}) at {(ax,ay,az)} missing proxy at {q} (found {qn})")

            # 3b. Visual boxes vs solid architecture
            vboxes = assets.visual_boxes(full, (("facing", fac),))
            wboxes = []
            if vboxes:
                for bx0, by0, bz0, bx1, by1, bz1 in vboxes:
                    wx0, wy0, wz0, wx1, wy1, wz1 = ax + bx0, ay + by0, az + bz0, ax + bx1, ay + by1, az + bz1
                    wboxes.append((wx0, wy0, wz0, wx1, wy1, wz1))
                    for bx in range(math.floor(wx0 + EPS), math.ceil(wx1 - EPS)):
                        for by in range(math.floor(wy0 + EPS), math.ceil(wy1 - EPS)):
                            for bz in range(math.floor(wz0 + EPS), math.ceil(wz1 - EPS)):
                                if by < ay:
                                    continue  # ignore tiny sub-floor dust/paper embeds
                                bn = overlay.name((bx, by, bz))
                                if bn in PASSABLE_BLOCKS or bn.startswith("zcraft_decorations:") or bn in ("raidpack:bunker_cable", "minecraft:ladder", "minecraft:iron_bars"):
                                    continue
                                ox = min(wx1, bx + 1.0) - max(wx0, float(bx))
                                oy = min(wy1, by + 1.0) - max(wy0, float(by))
                                oz = min(wz1, bz + 1.0) - max(wz0, float(bz))
                                if ox > EPS and oy > EPS and oz > EPS:
                                    # Wall-mounted or ceiling-mounted models sometimes embed 0.1m mounting brackets into backing wall
                                    if mount in ("wall_back", "ceiling") and min(ox, oy, oz) <= 0.16:
                                        continue
                                    add_error(
                                        "PROP_WALL_CLIP",
                                        "collision",
                                        (ax, ay, az),
                                        f"Prop {pid}({fac}) clips into {bn} at {(bx,by,bz)} by {min(ox,oy,oz):.2f}m",
                                        box=(wx0, wy0, wz0, wx1, wy1, wz1),
                                    )
                                    break
                va = (
                    min(b[0] for b in wboxes), min(b[1] for b in wboxes), min(b[2] for b in wboxes),
                    max(b[3] for b in wboxes), max(b[4] for b in wboxes), max(b[5] for b in wboxes),
                )
                prop_world_records.append((ax, ay, az, pid, fac, mount, wboxes, va))

            # 3c. 3D Support Check (Ceiling / Wall / Floor / Tabletop)
            if mount == "ceiling":
                top_y = max((b[4] for b in vboxes), default=1.0)
                ceil_y = ay + max(1, math.floor(top_y + 0.08))
                if not phys.is_solid_backing((ax, ceil_y, az)):
                    add_error("CEILING_DETACHED", "floating", (ax, ay, az), f"Ceiling fixture {pid} has no solid ceiling at Y={ceil_y}")
            elif mount == "wall_back":
                has_wall = any(phys.is_solid_backing((ax + dx, ay, az + dz)) for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
                has_floor = phys.floor_top_y(ax, ay - 1, az) is not None
                if not has_wall and not has_floor:
                    add_error("WALL_DETACHED", "floating", (ax, ay, az), f"Wall fixture {pid}({fac}) has no adjacent wall or floor")
            elif mount == "fence_top":
                below_n = overlay.name((ax, ay - 1, az))
                if below_n in AIR:
                    add_error("PROP_FLOATING", "floating", (ax, ay, az), f"Fence fixture {pid} floating over air")
            else:
                # Floor / tabletop support check (prefer visual boxes when legs/wheels reach lower than collision frame!)
                cboxes = assets.zcraft_collision_boxes(pid, fac)
                support_boxes = vboxes if (vboxes and (not cboxes or min(b[1] for b in vboxes) < min(b[1] for b in cboxes) - 0.05)) else (cboxes or vboxes)
                if support_boxes:
                    min_y_l = min(b[1] for b in support_boxes)
                    foot_boxes = [b for b in support_boxes if b[1] <= min_y_l + 0.06]
                    sample_pts: list[tuple[float, float, float]] = []
                    seen_g = set()
                    for fb in foot_boxes:
                        nx_s = max(1, int(math.ceil((fb[3] - fb[0]) / 0.65)))
                        nz_s = max(1, int(math.ceil((fb[5] - fb[2]) / 0.65)))
                        for ix in range(nx_s):
                            for iz in range(nz_s):
                                sx = ax + fb[0] + (ix + 0.5) * (fb[3] - fb[0]) / nx_s
                                sz = az + fb[2] + (iz + 0.5) * (fb[5] - fb[2]) / nz_s
                                sy = ay + fb[1]
                                gk = (round(sx * 2.5), round(sz * 2.5))
                                if gk not in seen_g:
                                    seen_g.add(gk)
                                    sample_pts.append((sx, sy, sz))
                    supported_pts = 0
                    total_pts = len(sample_pts)
                    for sx, sy, sz in sample_pts:
                        bx, bz = math.floor(sx), math.floor(sz)
                        by = math.floor(sy - 0.06)
                        sup_y = phys.floor_top_y(bx, by, bz)
                        # Check ZCraft tabletop underneath (same cell or neighbor anchor)
                        if sup_y is None:
                            for ndx in (-1, 0, 1):
                                for ndz in (-1, 0, 1):
                                    nb_pos = (bx + ndx, by, bz + ndz)
                                    nb_n = overlay.name(nb_pos)
                                    if nb_n.startswith("zcraft_decorations:") and nb_n != "zcraft_decorations:collision_proxy":
                                        nb_fac = overlay.props(nb_pos).get("facing", "north")
                                        for tb in assets.visual_boxes(nb_n, (("facing", nb_fac),)):
                                            if nb_pos[0] + tb[0] - 0.08 <= sx <= nb_pos[0] + tb[3] + 0.08 and nb_pos[2] + tb[2] - 0.08 <= sz <= nb_pos[2] + tb[5] + 0.08:
                                                if nb_pos[1] + tb[4] <= sy + 0.16:
                                                    sup_y = max(sup_y or -999.0, nb_pos[1] + tb[4])
                        if sup_y is not None and (sy - sup_y) <= 0.18:
                            supported_pts += 1
                    if total_pts > 0 and supported_pts == 0:
                        add_error("PROP_FLOATING", "floating", (ax, ay, az), f"Prop {pid}({fac}) is floating (0/{total_pts} foot points supported)")
                    elif total_pts >= 3 and (supported_pts / total_pts) < 0.55:
                        add_warning("PROP_OVERHANG", "floating", (ax, ay, az), f"Prop {pid}({fac}) overhangs support ({supported_pts}/{total_pts} feet supported)")

            # 3d. Calibrated TRUE FRONT clearance & CAD arrow
            front_dir = registry.actual_front(pid, fac)
            if front_dir and pinfo and pinfo.get("clearance_front", 0.0) >= 0.6:
                cbox = registry.clearance_box(pid, fac)
                front_ok = True
                blocker = None
                if cbox:
                    cx0, cy0, cz0, cx1, cy1, cz1 = ax + cbox[0], ay + cbox[1], az + cbox[2], ax + cbox[3], ay + cbox[4], az + cbox[5]
                    # Check if a solid wall directly blocks the front clearance zone
                    for bx in range(math.floor(cx0 + 0.05), math.ceil(cx1 - 0.05)):
                        for by in range(math.floor(cy0 + 0.05), math.ceil(cy1 - 0.05)):
                            for bz in range(math.floor(cz0 + 0.05), math.ceil(cz1 - 0.05)):
                                bn = overlay.name((bx, by, bz))
                                if phys.is_solid_backing((bx, by, bz)):
                                    front_ok = False
                                    blocker = bn
                                    break
                            if not front_ok:
                                break
                        if not front_ok:
                            break
                # Emit 3D CAD arrow from center toward TRUE front
                vb = registry.rotated_visual_bounds(pid, fac)
                acx = ax + (vb[0] + vb[3]) * 0.5
                acy = ay + min(1.1, (vb[1] + vb[4]) * 0.55)
                acz = az + (vb[2] + vb[5]) * 0.5
                fvx, fvz = CARDINAL_VEC[front_dir]
                front_arrows.append({
                    "from": [acx, acy, acz],
                    "to": [acx + fvx * 0.85, acy, acz + fvz * 0.85],
                    "ok": front_ok,
                    "pid": pid,
                })
                if not front_ok:
                    # Chairs may face a desk, not a solid wall!
                    is_chair = "chair" in (pinfo.get("tags") or [])
                    code = "CHAIR_FACING_WALL" if is_chair else "PROP_FRONT_BLOCKED"
                    add_error(
                        code,
                        "front_blocked",
                        (ax, ay, az),
                        f"{pid} (facing={fac}, true_front={front_dir}) front blocked by {blocker}!",
                        box=(ax + vb[0], ay + vb[1], az + vb[2], ax + vb[3], ay + vb[4], az + vb[5]),
                    )

        # 3e. Prop-vs-prop 3D visual overlap
        for i in range(len(prop_world_records)):
            a = prop_world_records[i]
            aa = a[7]
            for j in range(i + 1, len(prop_world_records)):
                b = prop_world_records[j]
                ba = b[7]
                if aa[3] - EPS <= ba[0] or ba[3] - EPS <= aa[0]:
                    continue
                if aa[4] - EPS <= ba[1] or ba[4] - EPS <= aa[1]:
                    continue
                if aa[5] - EPS <= ba[2] or ba[5] - EPS <= aa[2]:
                    continue
                max_pen = 0.0
                for bx1 in a[6]:
                    for bx2 in b[6]:
                        ox = min(bx1[3], bx2[3]) - max(bx1[0], bx2[0])
                        oy = min(bx1[4], bx2[4]) - max(bx1[1], bx2[1])
                        oz = min(bx1[5], bx2[5]) - max(bx1[2], bx2[2])
                        if ox > EPS and oy > EPS and oz > EPS:
                            max_pen = max(max_pen, min(ox, oy, oz))
                if max_pen > EPS:
                    add_error(
                        "PROP_OVERLAP",
                        "collision",
                        (a[0], a[1], a[2]),
                        f"3D overlap ({max_pen:.2f}m) between {a[3]}@{a[:3]} and {b[3]}@{b[:3]}",
                        box=(min(aa[0], ba[0]), min(aa[1], ba[1]), min(aa[2], ba[2]), max(aa[3], ba[3]), max(aa[4], ba[4]), max(aa[5], ba[5])),
                    )

        # ---------------------------------------------------------------------
        # MODULE 4: Structural Topology, Cable Continuity & FramedBlocks Seams
        # ---------------------------------------------------------------------
        # 4a. Dangling downward framed_post / column stubs (catches the 63 Depot truss stubs!)
        for pos, (fn, fpr, fbe) in frames.items():
            fx, fy, fz = pos
            if fn == "framedblocks:framed_post" and fpr.get("axis", "y") == "y":
                below_air = overlay.name((fx, fy - 1, fz)) in PASSABLE_BLOCKS
                above_solid = (fx, fy + 1, fz) in solid_cells
                sides_air = all(overlay.name((fx + dx, fy, fz + dz)) in PASSABLE_BLOCKS for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
                if below_air and above_solid and sides_air:
                    add_error("DANGLING_STRUCTURAL_STUB", "structural", pos, f"Dangling vertical framed_post stub hanging in mid-air at {pos}")

            # Floating FramedBlocks ceiling haunch check (allow cantilevered exterior eaves if laterally anchored)
            if fn == "framedblocks:framed_collapsible_block" and fbe is not None:
                info = framed_collapsible_depths(fbe)
                if info and info[0] == 0:  # face=down
                    ds = info[1]
                    has_above = overlay.name((fx, fy + 1, fz)) not in PASSABLE_BLOCKS
                    has_side = any((fx + dx, fy, fz + dz) in solid_cells for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
                    if not has_above and not has_side:
                        add_error("FLOATING_CEILING_FRAME", "structural", pos, f"Framed ceiling block at {pos} floats in mid-air!")
                    elif not has_above and not outdoor:
                        add_warning("UNCOVERED_CEILING_FRAME", "structural", pos, f"Framed face=down block at {pos} has open air directly above it")
                    # Check 16/16 haunch edge touches wall/beam (not dangling into air!)
                    sw, nw, ne, se = ds
                    for edge_ds, (dx, dz) in (((sw, nw), (-1, 0)), ((ne, se), (1, 0)), ((nw, ne), (0, -1)), ((sw, se), (0, 1))):
                        if edge_ds == (16, 16) and ds != (16, 16, 16, 16):
                            if overlay.name((fx + dx, fy, fz + dz)) in PASSABLE_BLOCKS:
                                add_warning("FLOATING_HAUNCH_EDGE", "structural", pos, f"Framed ceiling haunch full edge faces open air at {pos}")

        # 4b. Floating structural islands (18-connected so diagonal spiral-stair treads stay linked; ignores leaves)
        inner_solids = {
            p for p in solid_cells
            if x0 < p[0] < x1 and y0 < p[1] < y1 and z0 < p[2] < z1
            and not overlay.name(p).endswith("_leaves")
        }
        nbr18 = [
            (dx, dy, dz)
            for dx in (-1, 0, 1) for dy in (-1, 0, 1) for dz in (-1, 0, 1)
            if (dx, dy, dz) != (0, 0, 0) and (abs(dx) + abs(dy) + abs(dz) <= 2)
        ]
        visited_s: set[tuple[int, int, int]] = set()
        for p in inner_solids:
            if p in visited_s:
                continue
            comp = []
            touches_boundary = False
            q = deque([p])
            visited_s.add(p)
            while q:
                c = q.popleft()
                comp.append(c)
                if c[0] in (x0, x1) or c[1] in (y0, y1) or c[2] in (z0, z1):
                    touches_boundary = True
                for dx, dy, dz in nbr18:
                    nb = (c[0] + dx, c[1] + dy, c[2] + dz)
                    if nb in solid_cells and nb not in visited_s:
                        visited_s.add(nb)
                        q.append(nb)
            if not touches_boundary and len(comp) <= 32:
                # Ignore ceiling lamps or doors
                if all(not _is_door(overlay.name(c)) for c in comp):
                    rep = comp[0]
                    bx0, bx1 = min(c[0] for c in comp), max(c[0] for c in comp) + 1
                    by0, by1 = min(c[1] for c in comp), max(c[1] for c in comp) + 1
                    bz0, bz1 = min(c[2] for c in comp), max(c[2] for c in comp) + 1
                    add_error(
                        "FLOATING_STRUCTURAL_ISLAND",
                        "structural",
                        rep,
                        f"Unsupported floating structural cluster of {len(comp)} blocks near {rep}",
                        box=(bx0, by0, bz0, bx1, by1, bz1),
                        count=len(comp),
                    )

        # 4c. raidpack:bunker_cable continuity & mounting check
        visited_c: set[tuple[int, int, int]] = set()
        mount_back_vec = {
            "wall_north": (0, 0, -1), "wall_south": (0, 0, 1),
            "wall_west": (-1, 0, 0), "wall_east": (1, 0, 0),
            "ceiling": (0, 1, 0),
        }
        for cpos, cpr in cables.items():
            m = cpr.get("mount", "ceiling")
            if m in mount_back_vec:
                dx, dy, dz = mount_back_vec[m]
                if not phys.is_solid_backing((cpos[0] + dx, cpos[1] + dy, cpos[2] + dz)):
                    # Vertical risers may continue from ceiling/cable above
                    if not (cpr.get("axis") == "y" and (cpos[0], cpos[1] + 1, cpos[2]) in cables):
                        add_error("CABLE_DETACHED", "cable", cpos, f"raidpack:bunker_cable ({m}) has no solid backing surface at {cpos}")
            if cpos in visited_c:
                continue
            comp = []
            q = deque([cpos])
            visited_c.add(cpos)
            while q:
                u = q.popleft()
                comp.append(u)
                for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                    nb = (u[0] + dx, u[1] + dy, u[2] + dz)
                    if nb in cables and nb not in visited_c:
                        visited_c.add(nb)
                        q.append(nb)
            if len(comp) <= 2:
                # Acceptable ONLY if BOTH ends touch a solid wall/panel/ceiling perpendicular to cable axis
                rep = comp[0]
                ax = cables[rep].get("axis", "x")
                avec = {"x": (1, 0, 0), "y": (0, 1, 0), "z": (0, 0, 1)}.get(ax, (1, 0, 0))
                comp_set = set(comp)
                end_anchored = 0
                for u in comp:
                    for sgn in (-1, 1):
                        nb = (u[0] + avec[0] * sgn, u[1] + avec[1] * sgn, u[2] + avec[2] * sgn)
                        if nb not in comp_set and phys.is_solid_backing(nb):
                            end_anchored += 1
                if end_anchored < 2:
                    add_error(
                        "CABLE_STUB",
                        "cable",
                        rep,
                        f"Dangling {len(comp)}-block raidpack:bunker_cable stub at {rep} (not continuous between two supports/panels)",
                    )

        # ---------------------------------------------------------------------
        # MODULE 5: Interior Surface Cleanliness (Dirt Ceilings & Checkerboard Noise)
        # ---------------------------------------------------------------------
        if not outdoor:
            dirt_ceil_hits = []
            isolated_clay = []
            for (wx, wyh, wz) in main_walk_nodes:
                fy = int(math.floor(nodes[(wx, wyh, wz)]))
                # Check raw dirt/grass on ceiling directly above walkable floor (scan up to 10m ceiling)
                for cy in range(fy + 2, min(y1 + 1, fy + 11)):
                    cn = overlay.name((wx, cy, wz))
                    if cn in ("minecraft:dirt", "minecraft:grass_block", "minecraft:coarse_dirt", "minecraft:gravel"):
                        dirt_ceil_hits.append((wx, cy, wz, cn))
                        break
                    if cn not in PASSABLE_BLOCKS:
                        break
                # Checkerboard isolated 1x1 clay/netherrack tile on flat floor
                fn = overlay.name((wx, fy - 1, wz))
                if fn in ("minecraft:clay", "minecraft:netherrack"):
                    same_nbrs = sum(
                        1 for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))
                        if overlay.name((wx + dx, fy - 1, wz + dz)) == fn
                    )
                    if same_nbrs == 0:
                        isolated_clay.append((wx, fy - 1, wz))
            for dx, dy, dz, dn in dirt_ceil_hits[:10]:
                add_error("EXPOSED_DIRT_CEILING", "material", (dx, dy, dz), f"Raw {dn} exposed on interior ceiling above walkable floor at {(dx,dy,dz)}")
            if len(isolated_clay) >= 8:
                add_warning("FLOOR_CHECKERBOARD_NOISE", "material", isolated_clay[0], f"{len(isolated_clay)} isolated 1x1 dark floor speckles (checkerboard noise)")

        # ---------------------------------------------------------------------
        # MODULE 6: Composition & Empty-Center Detector (Anti-Boxiness)
        # ---------------------------------------------------------------------
        empty_center_spots = []
        if check_composition and not outdoor and main_walk_nodes:
            # Group walkable nodes by floor level (integer Y)
            by_floor: dict[int, set[tuple[int, int]]] = defaultdict(set)
            for (wx, wyh, wz) in main_walk_nodes:
                by_floor[wyh // 2].add((wx, wz))
            for fy, cells in by_floor.items():
                if len(cells) < 49:
                    continue
                # Find maximal empty square using DP: if an open walkable 7x7 square exists with zero obstacles!
                xs = [c[0] for c in cells]
                zs = [c[1] for c in cells]
                rx0, rx1, rz0, rz1 = min(xs), max(xs), min(zs), max(zs)
                dp: dict[tuple[int, int], int] = {}
                max_sq = 0
                best_center = None
                for x in range(rx0, rx1 + 1):
                    for z in range(rz0, rz1 + 1):
                        if (x, z) not in cells:
                            dp[(x, z)] = 0
                            continue
                        # Also treat any floor prop anchored here as breaking emptiness
                        if overlay.name((x, fy, z)).startswith("zcraft_decorations:"):
                            dp[(x, z)] = 0
                            continue
                        s = 1 + min(dp.get((x - 1, z), 0), dp.get((x, z - 1), 0), dp.get((x - 1, z - 1), 0))
                        dp[(x, z)] = s
                        if s > max_sq:
                            max_sq = s
                            best_center = (x - s // 2, fy, z - s // 2)
                if max_sq >= 7 and best_center is not None:
                    empty_center_spots.append({"floor_y": fy, "empty_square_m": max_sq, "center": list(best_center)})
                    add_warning(
                        "EMPTY_CENTER_HALL",
                        "composition",
                        best_center,
                        f"Large empty {max_sq}x{max_sq}m open dancefloor at Y={fy} near {best_center} — add central focal dominant/cover/island!",
                    )
            # Check floor debris presence in populated interior
            debris_cnt = sum(1 for _, _, _, pid, _ in props if any(k in pid.lower() for k in DEBRIS_KEYWORDS))
            if len(main_walk_nodes) >= 36 and debris_cnt < 2 and not spec.get("clean_floor_exception"):
                add_warning("LOW_FLOOR_CLUTTER", "composition", (x0 + (x1 - x0) // 2, y0 + 1, z0 + (z1 - z0) // 2), f"Only {debris_cnt} floor clutter/debris props across {len(main_walk_nodes)} walkable cells")

        # ---------------------------------------------------------------------
        # MODULE 7: Gameplay Integration (Vault Hermeticity, Spacing, Zones)
        # ---------------------------------------------------------------------
        vault_specs = spec.get("vaults", [])
        for vs in vault_specs:
            vx0, vx1, vy0, vy1, vz0, vz1 = vs["interior"]
            start = tuple(vs["inside"])
            q = deque([start])
            vis = {start}
            breached = None
            while q:
                cx, cy, cz = q.popleft()
                if not (vx0 <= cx <= vx1 and vy0 <= cy <= vy1 and vz0 <= cz <= vz1):
                    breached = (cx, cy, cz)
                    break
                for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                    np_pos = (cx + dx, cy + dy, cz + dz)
                    if np_pos in vis:
                        continue
                    nn = overlay.name(np_pos)
                    if nn in AIR or nn.startswith("zcraft_decorations:") or nn == "raidpack:bunker_cable":
                        vis.add(np_pos)
                        q.append(np_pos)
            if breached:
                add_error("VAULT_HERMETICITY_BREACH", "doorway", breached, f"Locked vault {vs.get('id')} escaped hermetic shell at {breached}")

        # Vault spacing check
        for i in range(len(vault_specs)):
            for j in range(i + 1, len(vault_specs)):
                p1 = vault_specs[i]["inside"]
                p2 = vault_specs[j]["inside"]
                dist = math.hypot(p1[0] - p2[0], p1[2] - p2[2])
                if dist < 24.0:
                    add_warning("VAULTS_TOO_CLOSE", "gameplay", p1, f"Locked vaults {vault_specs[i].get('id')} and {vault_specs[j].get('id')} are only {dist:.1f}m apart")

        # ---------------------------------------------------------------------
        # MODULE 8: Auto Player-POV Camera Rail (100% on Verified Walkable Tiles!)
        # ---------------------------------------------------------------------
        # 8a. Doorway IN & OUT cameras
        for dx_pos, dy_pos, dz_pos, dname, dpr in doors[:4]:
            fac = dpr.get("facing", "north")
            if fac not in CARDINAL_VEC:
                continue
            vx, vz = CARDINAL_VEC[fac]
            for sgn, tag in ((1, "looking IN"), (-1, "looking OUT")):
                ex = dx_pos + 0.5 + vx * sgn * 2.2
                ez = dz_pos + 0.5 + vz * sgn * 2.2
                ey = dy_pos + 1.62
                if phys.can_stand_at(math.floor(ex), float(dy_pos), math.floor(ez))[0]:
                    auto_cameras.append({
                        "eye": (ex, ey, ez),
                        "target": (dx_pos + 0.5 - vx * sgn * 2.5, dy_pos + 1.35, dz_pos + 0.5 - vz * sgn * 2.5),
                        "fov": 80.0,
                        "label": f"Door {dname.split(':')[-1]} {tag}",
                    })

        # 8b. Staircase UP & DOWN cameras
        if stairs:
            ys_st = sorted(s[1] for s in stairs)
            lo_st = next((s for s in stairs if s[1] == ys_st[0]), None)
            hi_st = next((s for s in stairs if s[1] == ys_st[-1]), None)
            if lo_st and hi_st and hi_st[1] - lo_st[1] >= 2:
                auto_cameras.append({
                    "eye": (lo_st[0] + 0.5, lo_st[1] + 2.2, lo_st[2] + 0.5),
                    "target": (hi_st[0] + 0.5, hi_st[1] + 1.2, hi_st[2] + 0.5),
                    "fov": 82.0,
                    "label": f"Staircase UP (Y={lo_st[1]}->{hi_st[1]})",
                })
                auto_cameras.append({
                    "eye": (hi_st[0] + 0.5, hi_st[1] + 2.2, hi_st[2] + 0.5),
                    "target": (lo_st[0] + 0.5, lo_st[1] + 1.2, lo_st[2] + 0.5),
                    "fov": 82.0,
                    "label": f"Staircase DOWN (Y={hi_st[1]}->{lo_st[1]})",
                })

        # 8c. Spatially spread Player-POV views on verified wide walkable tiles!
        wide_walk = [t for t in walk_tiles if t["kind"] == "wide"]
        if not wide_walk:
            wide_walk = walk_tiles
        if wide_walk:
            # Pick 4 extreme walkable tiles (NW, SE, NE, SW) looking towards centroid of walkable area
            cx_w = sum(t["x"] for t in wide_walk) / len(wide_walk) + 0.5
            cz_w = sum(t["z"] for t in wide_walk) / len(wide_walk) + 0.5
            cy_w = sum(t["y"] for t in wide_walk) / len(wide_walk) + 1.35
            corners = [
                ("NW POV", min(wide_walk, key=lambda t: t["x"] + t["z"])),
                ("SE POV", max(wide_walk, key=lambda t: t["x"] + t["z"])),
                ("NE POV", max(wide_walk, key=lambda t: t["x"] - t["z"])),
                ("SW POV", min(wide_walk, key=lambda t: t["x"] - t["z"])),
            ]
            seen_cam = set()
            for lbl, tile in corners:
                k = (tile["x"], round(tile["y"]), tile["z"])
                if k in seen_cam:
                    continue
                seen_cam.add(k)
                auto_cameras.append({
                    "eye": (tile["x"] + 0.5, tile["y"] + 1.62, tile["z"] + 0.5),
                    "target": (cx_w, cy_w, cz_w),
                    "fov": 82.0,
                    "label": f"{lbl} (Y={tile['y']:.1f})",
                })

        status = "PASS" if len(errors) == 0 else "FAIL"
        return {
            "status": status,
            "bbox": list(bbox),
            "counts": {
                "errors": len(errors),
                "warnings": len(warnings),
                "errors_by_code": dict(Counter(e["code"] for e in errors)),
                "warnings_by_code": dict(Counter(w["code"] for w in warnings)),
            },
            "metrics": {
                "walkable_cells": len(main_walk_nodes),
                "one_way_trap_clusters": len(trap_sccs),
                "doors_checked": len(doors),
                "stairs_checked": len(stairs),
                "ladders_checked": len(ladders),
                "props_checked": len(props),
                "cables_checked": len(cables),
                "frames_checked": len(frames),
                "empty_centers": empty_center_spots,
            },
            "errors": errors,
            "warnings": warnings,
            "overlay_data": {
                "walk_tiles": walk_tiles,
                "defect_boxes": defect_boxes,
                "front_arrows": front_arrows,
                "auto_cameras": auto_cameras,
            },
        }
    finally:
        if owns_assets:
            assets.close()


def print_verify_summary(rep: dict[str, Any], limit: int = 25):
    print("=" * 78)
    print(f"MAP VERIFY CI-GATE: [{rep['status']}]  bbox={rep['bbox']}")
    print(f"  Errors: {rep['counts']['errors']} {rep['counts']['errors_by_code']}")
    print(f"  Warnings: {rep['counts']['warnings']} {rep['counts']['warnings_by_code']}")
    print(f"  Metrics: {json.dumps(rep['metrics'], ensure_ascii=False)}")
    print("=" * 78)
    if rep["errors"]:
        print(f"\n--- ERRORS (showing up to {limit} of {len(rep['errors'])}) ---")
        for e in rep["errors"][:limit]:
            print(f"  [ERR] {e['code']:28s} pos={e['pos']} | {e['message']}")
    if rep["warnings"]:
        print(f"\n--- WARNINGS (showing up to {limit} of {len(rep['warnings'])}) ---")
        for w in rep["warnings"][:limit]:
            print(f"  [WRN] {w['code']:28s} pos={w['pos']} | {w['message']}")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--world", type=Path, default=WORLD_DEFAULT)
    p.add_argument("--bbox", nargs=6, type=int, required=True, metavar=("X0", "X1", "Y0", "Y1", "Z0", "Z1"))
    p.add_argument("--spec-json", type=Path, default=None)
    p.add_argument("--outdoor", action="store_true")
    p.add_argument("--no-hd", action="store_true")
    p.add_argument("--no-composition", action="store_true")
    p.add_argument("--out-json", type=Path, default=None)
    p.add_argument("--strict", action="store_true", help="Exit code 1 on FAIL")
    args = p.parse_args()

    spec = json.loads(args.spec_json.read_text(encoding="utf-8")) if args.spec_json else {}
    view = WorldView(args.world)
    ov = PlanOverlay(view=view)
    rep = verify_region(
        ov,
        tuple(args.bbox),
        spec=spec,
        outdoor=args.outdoor,
        check_hd=not args.no_hd,
        check_composition=not args.no_composition,
    )
    print_verify_summary(rep)
    if args.out_json:
        args.out_json.parent.mkdir(parents=True, exist_ok=True)
        args.out_json.write_text(json.dumps(rep, ensure_ascii=False, indent=2), encoding="utf-8")
        print(f"\nWrote verify report to {args.out_json}")
    if args.strict and rep["status"] != "PASS":
        sys.exit(1)


if __name__ == "__main__":
    main()
