"""Library of reusable, lore-accurate Project Y scene vignettes (Prefabs).

Built on top of LayoutSolver so every placed vignette automatically respects:
  - Reserved corridors & doorways
  - Visually calibrated true_front orientations (no backwards cabinets/chairs!)
  - Flush wall snapping and 0% 3D wall/prop clipping
  - Coherent localized floor clutter tied to the activity of each station
"""
from __future__ import annotations

import sys
from pathlib import Path

MAP_STUDIO = Path(__file__).resolve().parent
if str(MAP_STUDIO) not in sys.path:
    sys.path.insert(0, str(MAP_STUDIO))

from layout_solver import LayoutSolver, PlacedItem  # noqa: E402
from scene_assets import CARDINAL_VEC, opposite_cardinal  # noqa: E402

# Verified ZCraft floor clutter sets by room role
CLUTTER_THEMES: dict[str, list[str]] = {
    "office": ["sfz_wenjian_33", "sfz_wenjian_36", "sfz_laji_4", "sfz_laji_5"],
    "archive": ["sfz_wenjian_33", "sfz_wenjian_36", "sfz_wenjian_35", "sfz_laji_4"],
    "warehouse": ["zhi_xiang_1", "sfz_laji_5", "sfz_laji_4", "sfz_zhixiang"],
    "medbay": ["sfz_sanluoyaopin_2", "sfz_laji_4", "sfz_wenjian_33"],
    "industrial": ["sfz_laji_5", "sfz_laji_4", "sfz_gongjuxiang"],
    "checkpoint": ["sfz_laji_4", "sfz_laji_5", "sfz_wenjian_33"],
}


def place_operator_desk(
    solver: LayoutSolver,
    wall_side: str,
    wall_coord: int,
    along_center: int,
    floor_y: int,
    *,
    with_clutter: bool = True,
    group: str = "Пост оператора",
) -> list[PlacedItem]:
    """Desk flush to wall + facing chair + laptop, desk lamp & radio + localized paper scatter."""
    items = solver.place_workstation(
        wall_side, wall_coord, along_center, floor_y,
        desk_pid="sfz_zmzhuozi",
        chair_pid="sfz_dengzi",
        desktop_items=[("sfz_taidengai", -1), ("bi_ji_ben", 0), ("sfz_laoshishouyinji", 1)],
        group=group,
    )
    if with_clutter and items:
        desk = items[0]
        items.extend(solver.place_floor_clutter_cluster(
            ["sfz_wenjian_33", "sfz_laji_4"], desk.pos, radius=2, seed=along_center * 13, group=group,
        ))
    return items


def place_archive_wall(
    solver: LayoutSolver,
    wall_side: str,
    wall_coord: int,
    along_start: int,
    along_end: int,
    floor_y: int,
    *,
    count: int = 4,
    with_safe: bool = True,
    with_clutter: bool = True,
    group: str = "Архивный ряд",
) -> list[PlacedItem]:
    """Aligned row of calibrated filing cabinets (+ optional safe) with localized paper scatter."""
    pids = ["sfz_wenjiangui"] * max(1, count - (1 if with_safe else 0))
    if with_safe:
        pids.append("sfz_baoxiangui")
    items = solver.place_wall_row(pids, wall_side, wall_coord, along_start, along_end, floor_y, gap=0, role="Архив", group=group)
    if with_clutter and items:
        items.extend(solver.place_floor_clutter_cluster(
            ["sfz_wenjian_33", "sfz_wenjian_36"], items[0].pos, radius=2, seed=along_start * 17, group=group,
        ))
    return items


def place_warehouse_wall(
    solver: LayoutSolver,
    wall_side: str,
    wall_coord: int,
    along_start: int,
    along_end: int,
    floor_y: int,
    *,
    with_clutter: bool = True,
    group: str = "Складской ряд",
) -> list[PlacedItem]:
    """Industrial warehouse racks + military/supply crates flush to wall + unpacking clutter."""
    pids = ["sfz_huojiaman", "sfz_tiejiazi", "sfz_cangkuxiangzi", "sfz_huojiaman"]
    items = solver.place_wall_row(pids, wall_side, wall_coord, along_start, along_end, floor_y, gap=1, role="Склад", group=group)
    if with_clutter and items:
        items.extend(solver.place_floor_clutter_cluster(
            ["zhi_xiang_1", "sfz_laji_5"], items[-1].pos, radius=2, seed=along_start * 23, group=group,
        ))
    return items


def place_medbay_unit(
    solver: LayoutSolver,
    wall_side: str,
    wall_coord: int,
    along_center: int,
    floor_y: int,
    *,
    group: str = "Карантинный медпост",
) -> list[PlacedItem]:
    """Diagnostic analyzer + med cabinet + wall-flush supplies without clipping."""
    items = solver.place_wall_row(
        ["yao_xiang_2", "sfz_yiliaoxiangzi", "sfz_yaojiazi"],
        wall_side, wall_coord, along_center - 2, along_center + 3, floor_y,
        gap=1, role="Медоборудование", group=group,
    )
    if items:
        items.extend(solver.place_floor_clutter_cluster(
            ["sfz_sanluoyaopin_2", "sfz_laji_4"], items[0].pos, radius=2, seed=along_center * 31, group=group,
        ))
    return items


def place_substation_bay(
    solver: LayoutSolver,
    wall_side: str,
    wall_coord: int,
    along_start: int,
    along_end: int,
    floor_y: int,
    *,
    group: str = "Энергоузел",
) -> list[PlacedItem]:
    """Electrical switchboards facing outward + workbench + tool case + industrial clutter."""
    pids = ["dian_xiang_6", "gong_zuo_tai_2", "dian_xiang_6", "sfz_gongjuxiang"]
    items = solver.place_wall_row(pids, wall_side, wall_coord, along_start, along_end, floor_y, gap=1, role="Электрооборудование", group=group)
    if items:
        items.extend(solver.place_floor_clutter_cluster(
            ["sfz_laji_5", "sfz_peijianxiang"], items[0].pos, radius=2, seed=along_start * 37, group=group,
        ))
    return items


def place_debris_for_theme(
    solver: LayoutSolver,
    theme: str,
    origins: list[tuple[int, int, int]],
    *,
    radius: int = 2,
) -> list[PlacedItem]:
    """Place multiple linked floor clutter clusters matching a room theme."""
    pool = CLUTTER_THEMES.get(theme, CLUTTER_THEMES["industrial"])
    out: list[PlacedItem] = []
    for i, orig in enumerate(origins):
        pick = [pool[(i + k) % len(pool)] for k in range(min(2, len(pool)))]
        out.extend(solver.place_floor_clutter_cluster(pick, orig, radius=radius, seed=101 + i * 29, group=f"Мусор ({theme})"))
    return out
