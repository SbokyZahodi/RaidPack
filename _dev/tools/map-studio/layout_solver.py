"""Declarative Constraint Layout Solver & Spatial Reservation Engine for Project Y.

Replaces error-prone raw coordinate furniture placement with relational constraints:
  - Hard reservations for corridors, doorways, stairs, and sightlines
  - Automatic calibrated true_front orientation via AssetRegistry
  - Flush wall snapping using exact 3D visual bounds (0 wall clipping, 0 floating gaps)
  - Exact 3D collision & visual-box overlap rejection + front clearance verification
  - Relational workstation, wall-row, tabletop, island-row, and debris-cluster solvers
"""
from __future__ import annotations

import math
import random
import sys
from dataclasses import dataclass, field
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
    PASSABLE_BLOCKS,
    AssetLibrary,
    PlanOverlay,
    opposite_cardinal,
)


def _boxes_overlap(a: tuple[float, ...], b: tuple[float, ...], eps: float = 0.05) -> bool:
    return (
        a[0] + eps < b[3] and b[0] + eps < a[3]
        and a[1] + eps < b[4] and b[1] + eps < a[4]
        and a[2] + eps < b[5] and b[2] + eps < a[5]
    )


@dataclass
class PlacedItem:
    pid: str
    pos: tuple[int, int, int]
    facing: str
    true_front: str | None
    visual_aabb: tuple[float, float, float, float, float, float]
    group: str = ""
    role: str = ""


class LayoutSolver:
    """Constraint-based 3D furniture & vignette composer over a StudioWorkbench."""

    def __init__(
        self,
        workbench: Any,
        *,
        assets: AssetLibrary | None = None,
        registry: AssetRegistry | None = None,
    ):
        self.wb = workbench
        self.assets = assets or AssetLibrary(tex_res=64)
        self._owns_assets = assets is None
        self.reg = registry or AssetRegistry()

        self.reservations: list[tuple[tuple[float, float, float, float, float, float], str]] = []
        self.placed: list[PlacedItem] = []
        self.placed_vboxes: list[tuple[tuple[float, ...], list[tuple[float, ...]], str]] = []
        self.rejected: list[dict] = []

    def close(self):
        if self._owns_assets:
            self.assets.close()

    def __enter__(self) -> "LayoutSolver":
        return self

    def __exit__(self, *_args):
        self.close()

    # -------------------------------------------------------------------------
    # Spatial Reservations (Corridors, Doorways, Stair Landings)
    # -------------------------------------------------------------------------

    def reserve_box(self, x0: float, y0: float, z0: float, x1: float, y1: float, z1: float, label: str = "corridor"):
        """Reserve an inclusive-like 3D volume [x0..x1, y0..y1, z0..z1] forbidden for furniture."""
        box = (min(x0, x1), min(y0, y1), min(z0, z1), max(x0, x1), max(y0, y1), max(z0, z1))
        self.reservations.append((box, label))

    def reserve_corridor(self, x0: int, x1: int, y_floor: int, z0: int, z1: int, height: int = 3, label: str = "corridor"):
        """Reserve a walkable block range (inclusive integers) so no furniture blocks movement."""
        self.reserve_box(float(x0), float(y_floor), float(z0), float(x1 + 1), float(y_floor + height), float(z1 + 1), label=label)

    def reserve_doorway(self, pos: tuple[int, int, int], facing: str, depth: int = 2, half_width: int = 1, height: int = 3, label: str = "doorway"):
        """Reserve approach volume on BOTH sides of a doorway."""
        dx, dy, dz = pos
        vx, vz = CARDINAL_VEC.get(facing, (0, -1))
        px, pz = -vz, vx  # perpendicular
        xs = [dx + vx * s + px * w for s in range(-depth, depth + 1) for w in range(-half_width, half_width + 1)]
        zs = [dz + vz * s + pz * w for s in range(-depth, depth + 1) for w in range(-half_width, half_width + 1)]
        self.reserve_corridor(min(xs), max(xs), dy, min(zs), max(zs), height=height, label=label)

    # -------------------------------------------------------------------------
    # Core 3D Constraint Validation
    # -------------------------------------------------------------------------

    def _is_solid_arch(self, pos: tuple[int, int, int]) -> bool:
        n = self.wb.name(pos)
        if n in PASSABLE_BLOCKS or n.startswith("zcraft_decorations:") or n == "raidpack:bunker_cable":
            return False
        return True

    def validate_candidate(
        self,
        pid: str,
        pos: tuple[int, int, int],
        facing: str,
        *,
        allow_tabletop: bool = False,
        allow_in_reservation: bool = False,
        require_front_clear: bool = True,
        require_floor: bool = True,
    ) -> tuple[bool, str]:
        """Strictly verify 3D bounds, proxies, reservations, wall-clipping, overlap, support, and front clearance."""
        full = f"zcraft_decorations:{pid}"
        pinfo = self.reg.prop(pid)
        mount = pinfo["mount_type"] if pinfo else "floor"

        # 1. Proxy cells & workbench bounds
        cells = self.assets.zcraft_proxy_cells(pid, facing)
        for dx, dy, dz in cells:
            q = (pos[0] + dx, pos[1] + dy, pos[2] + dz)
            if not self.wb.in_bounds(q):
                return False, f"out_of_bounds:{q}"
            if dy < 0:
                continue
            qn = self.wb.name(q)
            if qn not in AIR:
                return False, f"cell_occupied:{q}={qn}"

        # 2. Exact visual boxes vs walls/architecture & reservations & placed props
        vboxes = self.assets.visual_boxes(full, (("facing", facing),))
        if not vboxes:
            vboxes = [(0.0, 0.0, 0.0, 1.0, 1.0, 1.0)]
        wboxes = [
            (pos[0] + b[0], pos[1] + b[1], pos[2] + b[2], pos[0] + b[3], pos[1] + b[4], pos[2] + b[5])
            for b in vboxes
        ]
        waabb = (
            min(b[0] for b in wboxes), min(b[1] for b in wboxes), min(b[2] for b in wboxes),
            max(b[3] for b in wboxes), max(b[4] for b in wboxes), max(b[5] for b in wboxes),
        )

        # 2a. Reservations
        if not allow_in_reservation:
            for rbox, rlbl in self.reservations:
                if _boxes_overlap(waabb, rbox, eps=0.04):
                    return False, f"intrudes_reservation:{rlbl}"

        # 2b. Solid architecture clipping (0.08m tolerance above floor)
        eps = 0.08
        for wb in wboxes:
            for bx in range(math.floor(wb[0] + eps), math.ceil(wb[3] - eps)):
                for by in range(math.floor(wb[1] + eps), math.ceil(wb[4] - eps)):
                    for bz in range(math.floor(wb[2] + eps), math.ceil(wb[5] - eps)):
                        if by < pos[1]:
                            continue
                        if self._is_solid_arch((bx, by, bz)):
                            ox = min(wb[3], bx + 1.0) - max(wb[0], float(bx))
                            oy = min(wb[4], by + 1.0) - max(wb[1], float(by))
                            oz = min(wb[5], bz + 1.0) - max(wb[2], float(bz))
                            if ox > eps and oy > eps and oz > eps:
                                if mount in ("wall_back", "ceiling") and min(ox, oy, oz) <= 0.16:
                                    continue
                                return False, f"wall_clip:{(bx,by,bz)}"

        # 2c. Existing placed prop overlap
        for other_aabb, other_boxes, other_pid in self.placed_vboxes:
            if not _boxes_overlap(waabb, other_aabb, eps=eps):
                continue
            for b1 in wboxes:
                for b2 in other_boxes:
                    if _boxes_overlap(b1, b2, eps=eps):
                        return False, f"prop_overlap:{other_pid}"

        # 3. Support check
        if mount == "ceiling":
            if not self._is_solid_arch((pos[0], pos[1] + 1, pos[2])):
                return False, "no_ceiling_support"
        elif mount == "wall_back":
            has_w = any(self._is_solid_arch((pos[0] + dx, pos[1], pos[2] + dz)) for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            if not has_w:
                return False, "no_wall_support"
        elif require_floor:
            for dx, dy, dz in cells:
                if dy != 0:
                    continue
                below = self.wb.name((pos[0] + dx, pos[1] - 1, pos[2] + dz))
                if below in AIR:
                    return False, f"floating_over_air:{(pos[0]+dx,pos[1]-1,pos[2]+dz)}"
                if not allow_tabletop and below.startswith("zcraft_decorations:"):
                    return False, f"on_prop_without_tabletop:{below}"

        # 4. Calibrated TRUE FRONT clearance check
        if require_front_clear and pinfo and pinfo.get("clearance_front", 0.0) >= 0.6:
            cbox = self.reg.clearance_box(pid, facing)
            if cbox:
                wc = (
                    pos[0] + cbox[0], pos[1] + cbox[1], pos[2] + cbox[2],
                    pos[0] + cbox[3], pos[1] + cbox[4], pos[2] + cbox[5],
                )
                for bx in range(math.floor(wc[0] + 0.05), math.ceil(wc[3] - 0.05)):
                    for by in range(math.floor(wc[1] + 0.05), math.ceil(wc[4] - 0.05)):
                        for bz in range(math.floor(wc[2] + 0.05), math.ceil(wc[5] - 0.05)):
                            if self._is_solid_arch((bx, by, bz)):
                                return False, f"front_blocked_by_wall:{(bx,by,bz)}"

        return True, "ok"

    def try_place_exact(
        self,
        pid: str,
        pos: tuple[int, int, int],
        desired_front: str = "north",
        *,
        raw_facing: str | None = None,
        role: str = "",
        group: str = "",
        allow_tabletop: bool = False,
        allow_in_reservation: bool = False,
        require_front_clear: bool = True,
        loot_category: str | None = None,
    ) -> PlacedItem | None:
        """Place prop oriented so its CALIBRATED true_front faces `desired_front`."""
        facing = raw_facing if raw_facing is not None else self.reg.facing_for_front(pid, desired_front)
        ok, reason = self.validate_candidate(
            pid, pos, facing,
            allow_tabletop=allow_tabletop,
            allow_in_reservation=allow_in_reservation,
            require_front_clear=require_front_clear,
            require_floor=not allow_tabletop,
        )
        if not ok:
            self.rejected.append({"pid": pid, "pos": list(pos), "facing": facing, "reason": reason, "group": group})
            return None

        pinfo = self.reg.prop(pid)
        mount = pinfo["mount_type"] if pinfo else "floor"
        placed_ok = self.wb.place_prop(
            pid, pos, facing,
            role=role,
            group=group,
            allow_floating=(mount in ("ceiling", "wall_back") or allow_tabletop),
            loot_category=loot_category,
        )
        if not placed_ok:
            self.rejected.append({"pid": pid, "pos": list(pos), "facing": facing, "reason": "workbench_rejected", "group": group})
            return None

        full = f"zcraft_decorations:{pid}"
        vboxes = self.assets.visual_boxes(full, (("facing", facing),)) or [(0.0, 0.0, 0.0, 1.0, 1.0, 1.0)]
        wboxes = [
            (pos[0] + b[0], pos[1] + b[1], pos[2] + b[2], pos[0] + b[3], pos[1] + b[4], pos[2] + b[5])
            for b in vboxes
        ]
        waabb = (
            min(b[0] for b in wboxes), min(b[1] for b in wboxes), min(b[2] for b in wboxes),
            max(b[3] for b in wboxes), max(b[4] for b in wboxes), max(b[5] for b in wboxes),
        )
        item = PlacedItem(
            pid=pid,
            pos=pos,
            facing=facing,
            true_front=self.reg.actual_front(pid, facing),
            visual_aabb=waabb,
            group=group,
            role=role,
        )
        self.placed.append(item)
        self.placed_vboxes.append((waabb, wboxes, pid))
        return item

    # -------------------------------------------------------------------------
    # Relational High-Level Placement Solvers
    # -------------------------------------------------------------------------

    def _compute_wall_anchor_coord(self, pid: str, facing: str, wall_side: str, wall_coord: int) -> int:
        """Compute exact perpendicular anchor coordinate so model's back sits flush against `wall_coord` without clipping."""
        vb = self.reg.rotated_visual_bounds(pid, facing)
        # Wall block occupies [wall_coord, wall_coord + 1].
        # Interior starts at wall_coord + 1 (for north/west walls) or ends at wall_coord (for south/east walls).
        if wall_side == "north":
            # Need anchor_z + vb[2] >= wall_coord + 1 - 0.05  -> anchor_z = ceil(wall_coord + 1 - vb[2] - 0.05)
            return math.ceil(wall_coord + 1.0 - vb[2] - 0.06)
        if wall_side == "south":
            # Need anchor_z + vb[5] <= wall_coord + 0.05 -> anchor_z = floor(wall_coord - vb[5] + 0.05)
            return math.floor(wall_coord - vb[5] + 0.06)
        if wall_side == "west":
            return math.ceil(wall_coord + 1.0 - vb[0] - 0.06)
        # east
        return math.floor(wall_coord - vb[3] + 0.06)

    def place_against_wall(
        self,
        pid: str,
        wall_side: str,
        wall_coord: int,
        along_candidates: int | list[int] | range,
        floor_y: int,
        *,
        role: str = "",
        group: str = "",
        loot_category: str | None = None,
    ) -> PlacedItem | None:
        """Snap a prop's back flush to `wall_side` with its CALIBRATED front facing into the room."""
        into_room = opposite_cardinal(wall_side)
        facing = self.reg.facing_for_front(pid, into_room)
        perp = self._compute_wall_anchor_coord(pid, facing, wall_side, wall_coord)
        cands = [along_candidates] if isinstance(along_candidates, int) else list(along_candidates)

        for along in cands:
            pos = (along, floor_y, perp) if wall_side in ("north", "south") else (perp, floor_y, along)
            item = self.try_place_exact(
                pid, pos, desired_front=into_room, raw_facing=facing,
                role=role, group=group, loot_category=loot_category,
            )
            if item is not None:
                return item
        return None

    def place_wall_row(
        self,
        pids: list[str],
        wall_side: str,
        wall_coord: int,
        along_start: int,
        along_end: int,
        floor_y: int,
        *,
        gap: int = 0,
        role: str = "Пристенный ряд",
        group: str = "Хранение",
    ) -> list[PlacedItem]:
        """Place a clean aligned row of cabinets/racks along a wall, skipping busy/reserved cells."""
        step = 1 if along_end >= along_start else -1
        cursor = along_start
        results: list[PlacedItem] = []
        for pid in pids:
            into_room = opposite_cardinal(wall_side)
            facing = self.reg.facing_for_front(pid, into_room)
            vb = self.reg.rotated_visual_bounds(pid, facing)
            width = max(1, int(math.ceil((vb[3] - vb[0]) if wall_side in ("north", "south") else (vb[5] - vb[2]))))
            span = list(range(cursor, along_end + step, step))
            placed = self.place_against_wall(pid, wall_side, wall_coord, span, floor_y, role=role, group=group)
            if placed is not None:
                results.append(placed)
                placed_along = placed.pos[0] if wall_side in ("north", "south") else placed.pos[2]
                cursor = placed_along + step * (width + gap)
        return results

    def place_tabletop(
        self,
        pid: str,
        table_item: PlacedItem,
        *,
        dx: int = 0,
        dz: int = 0,
        desired_front: str | None = None,
        role: str = "Настольный предмет",
        group: str = "",
    ) -> PlacedItem | None:
        """Place a tabletop item cleanly on top of a placed desk/table/counter."""
        front = desired_front or table_item.true_front or "north"
        tx, ty, tz = table_item.pos
        pos = (tx + dx, ty + 1, tz + dz)
        return self.try_place_exact(
            pid, pos, desired_front=front,
            role=role, group=group or table_item.group,
            allow_tabletop=True, require_front_clear=False,
        )

    def place_workstation(
        self,
        wall_side: str,
        wall_coord: int,
        along_center: int,
        floor_y: int,
        *,
        desk_pid: str = "sfz_zmzhuozi",
        chair_pid: str = "sfz_dengzi",
        desktop_items: list[tuple[str, int]] | None = None,
        group: str = "Рабочее место",
    ) -> list[PlacedItem]:
        """Place a coherent desk + facing chair + tabletop equipment against a wall."""
        items: list[PlacedItem] = []
        # Try center then small shifts +-2
        cands = [along_center, along_center - 1, along_center + 1, along_center - 2, along_center + 2]
        desk = self.place_against_wall(desk_pid, wall_side, wall_coord, cands, floor_y, role="Рабочий стол", group=group)
        if desk is None:
            return items
        items.append(desk)

        into_room = opposite_cardinal(wall_side)
        vx, vz = CARDINAL_VEC[into_room]
        # Place chair directly in front of the desk's visual front, facing TOWARD the desk (wall_side)
        vb = desk.visual_aabb
        if into_room == "south":
            chair_pos = (desk.pos[0], floor_y, math.floor(vb[5] + 0.05))
        elif into_room == "north":
            chair_pos = (desk.pos[0], floor_y, math.ceil(vb[2] - 1.05))
        elif into_room == "east":
            chair_pos = (math.floor(vb[3] + 0.05), floor_y, desk.pos[2])
        else:
            chair_pos = (math.ceil(vb[0] - 1.05), floor_y, desk.pos[2])

        chair = self.try_place_exact(
            chair_pid, chair_pos, desired_front=wall_side,
            role="Рабочий стул", group=group, require_front_clear=False,
        )
        if chair is not None:
            items.append(chair)

        # Place tabletop items along desk span
        for item_pid, slot_offset in (desktop_items or []):
            dx, dz = (slot_offset, 0) if wall_side in ("north", "south") else (0, slot_offset)
            t_item = self.place_tabletop(item_pid, desk, dx=dx, dz=dz, desired_front=into_room, group=group)
            if t_item is not None:
                items.append(t_item)

        return items

    def place_island_row(
        self,
        pids: list[str],
        center_x: int,
        center_z: int,
        floor_y: int,
        *,
        axis: str = "x",
        front_dir: str = "south",
        spacing: int = 2,
        group: str = "Островная группа",
    ) -> list[PlacedItem]:
        """Place a central island row (breaks empty dancefloors while respecting reserved walkways)."""
        results: list[PlacedItem] = []
        n = len(pids)
        start_offset = -((n - 1) * spacing) // 2
        for i, pid in enumerate(pids):
            off = start_offset + i * spacing
            pos = (center_x + off, floor_y, center_z) if axis == "x" else (center_x, floor_y, center_z + off)
            item = self.try_place_exact(pid, pos, desired_front=front_dir, role="Центральная доминанта", group=group)
            if item is not None:
                results.append(item)
        return results

    def place_floor_clutter_cluster(
        self,
        pids: list[str],
        origin: tuple[int, int, int],
        *,
        radius: int = 2,
        seed: int = 42,
        group: str = "Локальный беспорядок",
    ) -> list[PlacedItem]:
        """Place coherent floor clutter around a source without ever blocking reserved corridors."""
        rng = random.Random(seed)
        ox, oy, oz = origin
        offsets = [(dx, dz) for dx in range(-radius, radius + 1) for dz in range(-radius, radius + 1)]
        offsets.sort(key=lambda d: (d[0] * d[0] + d[1] * d[1], rng.random()))
        placed: list[PlacedItem] = []
        used = set()
        for pid in pids:
            for dx, dz in offsets:
                if (dx, dz) in used:
                    continue
                pos = (ox + dx, oy, oz + dz)
                fac = CARDINALS[rng.randint(0, 3)]
                item = self.try_place_exact(
                    pid, pos, desired_front=fac,
                    role="Напольный мусор", group=group,
                    require_front_clear=False,
                )
                if item is not None:
                    used.add((dx, dz))
                    placed.append(item)
                    break
        return placed
