"""Comprehensive automated test suite for Project Y Map Studio v2.

Verifies every defect class from NII Agroprom & Svalka against map_verify,
asset_registry, layout_solver, arch_kit, whitebox, and gpu_inspector.
100% synthetic + read-only: never modifies saves/projecty-world!
"""
from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path

MAP_STUDIO = Path(__file__).resolve().parent
MAP_ADAPT = MAP_STUDIO.parent / "map-adapt"
for p in (MAP_STUDIO, MAP_ADAPT):
    if str(p) not in sys.path:
        sys.path.insert(0, str(p))

from arch_kit import StudioWorkbench, make_collapsible_be, make_collapsible_state  # noqa: E402
from asset_registry import AssetRegistry  # noqa: E402
from dress_agroprom import state  # noqa: E402
from gpu_inspector import CadOverlayData, GpuInspector, build_gpu_mesh, render_beauty_vs_cad_pair  # noqa: E402
from layout_solver import LayoutSolver  # noqa: E402
from map_verify import verify_region  # noqa: E402
from scene_assets import AssetLibrary, PlanOverlay  # noqa: E402
import vignettes  # noqa: E402
import whitebox  # noqa: E402


class SyntheticWorldView:
    """Minimal in-memory WorldView stub for testing StudioWorkbench without touching disk."""

    def __init__(self, blocks: dict[tuple[int, int, int], dict] | None = None):
        self._blocks = blocks or {}
        self.entities: dict[tuple[int, int, int], dict] = {}
        self._air = state("air")

    def block(self, pos: tuple[int, int, int]) -> dict:
        return self._blocks.get(pos, self._air)

    def root(self, x: int, z: int):
        return None


def make_room_blocks(x0: int, x1: int, yf: int, yc: int, z0: int, z1: int) -> dict[tuple[int, int, int], dict]:
    """Create a solid stone_bricks room shell with smooth_stone floor and air interior."""
    blocks: dict[tuple[int, int, int], dict] = {}
    st_wall = state("stone_bricks")
    st_floor = state("smooth_stone")
    st_air = state("air")
    for x in range(x0, x1 + 1):
        for y in range(yf - 1, yc + 1):
            for z in range(z0, z1 + 1):
                if y == yf - 1:
                    blocks[(x, y, z)] = st_floor if (x0 < x < x1 and z0 < z < z1) else st_wall
                elif y == yc or x in (x0, x1) or z in (z0, z1):
                    blocks[(x, y, z)] = st_wall
                else:
                    blocks[(x, y, z)] = st_air
    return blocks


class TestMapStudioV2(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.assets = AssetLibrary(tex_res=64)
        cls.reg = AssetRegistry()

    @classmethod
    def tearDownClass(cls):
        cls.assets.close()

    def test_01_hd_allowlist_and_workbench_enforcement(self):
        # Strictly reject vanilla lights, 16x16 blocks, chains, barrels, signs, transparent coal_block
        for bad_blk, bad_props in [
            ("minecraft:lantern", {}),
            ("minecraft:sea_lantern", {}),
            ("minecraft:end_rod", {}),
            ("minecraft:deepslate_bricks", {}),
            ("minecraft:copper_block", {}),
            ("minecraft:chain", {}),
            ("minecraft:barrel", {}),
            ("minecraft:coal_block", {}),
            ("minecraft:spruce_door", {}),
            ("minecraft:oak_wall_sign", {}),
            ("minecraft:redstone_lamp", {"lit": "true"}),
        ]:
            ok, _ = self.assets.is_block_allowed(bad_blk, bad_props)
            self.assertFalse(ok, f"Should DENY {bad_blk} {bad_props}")

        for good_blk, good_props in [
            ("minecraft:stone_bricks", {}),
            ("minecraft:smooth_stone", {}),
            ("minecraft:green_wool", {}),
            ("minecraft:redstone_lamp", {"lit": "false"}),
            ("minecraft:iron_door", {}),
            ("minecraft:oak_door", {}),
            ("minecraft:spruce_wood", {}),
            ("raidpack:bunker_cable", {"axis": "x", "mount": "ceiling"}),
        ]:
            ok, reason = self.assets.is_block_allowed(good_blk, good_props)
            self.assertTrue(ok, f"Should ALLOW {good_blk}: {reason}")

        # Workbench must reject banned camo inside FramedBlocks too!
        wb = StudioWorkbench(SyntheticWorldView(), (0, 10, 0, 10, 0, 10), strict_hd=True)
        try:
            with self.assertRaises(AssertionError):
                wb.put_collapsible((2, 5, 2), "deepslate_bricks", "down", (8, 8, 8, 8))
            with self.assertRaises(AssertionError):
                wb.set_block(2, 2, 2, "lantern")
        finally:
            wb.close()

    def test_02_one_way_staircase_trap_and_u_staircase_fix(self):
        # Broken staircase with a 2-block sheer vertical drop (RES west staircase defect!)
        blocks = make_room_blocks(0, 12, 10, 20, 0, 6)
        # Upper landing at X=1..2, Y=15 (floor at 14); lower floor at X=3..11, Y=10 (floor at 9)
        for x in (1, 2):
            for z in range(1, 6):
                for y in range(9, 15):
                    blocks[(x, y, z)] = state("stone_bricks")
        # Only 1 step down at X=3, Y=13 (drop of 2 from 15->13, then drop of 3 from 13->10 -> impossible to climb back up!)
        for z in range(1, 6):
            for y in range(9, 13):
                blocks[(3, y, z)] = state("stone_bricks")
            blocks[(3, 12, z)] = state("stone_brick_stairs", facing="west", half="bottom")
        ov = PlanOverlay(edits=blocks)
        rep = verify_region(ov, (0, 12, 9, 20, 0, 6), assets=self.assets, registry=self.reg, spec={"entrances": [(1, 15, 3)]}, check_composition=False)
        codes = {e["code"] for e in rep["errors"]}
        self.assertIn("ONE_WAY_DROP_TRAP", codes, f"Expected ONE_WAY_DROP_TRAP, got {codes}")

        # Now build a clean U-staircase using StudioWorkbench.build_u_staircase -> 0 traps, 0 stair headroom errors!
        base = {
            (x, y, z): state("stone_bricks")
            for x in range(0, 14) for y in range(0, 18) for z in range(0, 14)
        }
        wb = StudioWorkbench(SyntheticWorldView(base), (0, 13, 0, 17, 0, 13))
        try:
            wb.build_u_staircase(
                top_landing_pos=(2, 12, 2),
                first_dir="east", first_steps=3,
                turn_dir="south", second_steps=3,
                width=2,
            )
            # Carve bottom exit room at Y=6 starting right at Z=7 (end of 3-step flight Z=4..6)
            wb.fill(5, 8, 6, 8, 7, 10, "air")
            wb.fill(5, 8, 5, 5, 7, 10, "smooth_stone")
            rep_ok = wb.verify((0, 13, 4, 16, 0, 13), spec={"entrances": [(2, 12, 2)], "targets": [(6, 6, 9)]})
            bad = [e for e in rep_ok["errors"] if e["code"] in ("ONE_WAY_DROP_TRAP", "UNREACHABLE_TARGET", "STAIR_LOW_HEADROOM")]
            self.assertEqual(bad, [], f"Parametric U-staircase should be bidirectionally walkable! Got {bad}")
        finally:
            wb.close()

    def test_03_sealed_ladder_and_low_framed_slope_headroom(self):
        blocks = make_room_blocks(0, 8, 1, 8, 0, 8)
        # Ladder on east wall X=6 climbing Y=1..5, sealed at Y=6 by ceiling!
        for y in range(1, 6):
            blocks[(6, y, 4)] = state("ladder", facing="west")
        # Low hanging FramedBlocks slope at Y=2 (only 1.25m headroom over floor Y=1)
        blocks[(3, 2, 4)] = make_collapsible_state("down")
        bes = {(3, 2, 4): make_collapsible_be(3, 2, 4, "stone_bricks", "down", (12, 12, 12, 12))}
        ov = PlanOverlay(edits=blocks, bes=bes)
        rep = verify_region(ov, (0, 8, 0, 8, 0, 8), assets=self.assets, registry=self.reg, check_composition=False)
        codes = {e["code"] for e in rep["errors"]}
        self.assertIn("LADDER_TOP_SEALED", codes, f"Expected LADDER_TOP_SEALED, got {codes}")
        # Check physics accurately blocks standing under the low 12/16 hanging slope at (3, 1, 4)
        walk_coords = {(t["x"], int(round(t["y"])), t["z"]) for t in rep["overlay_data"]["walk_tiles"]}
        self.assertNotIn((3, 1, 4), walk_coords, "Player must NOT fit under 1.25m low FramedBlocks slope!")

    def test_04_doorway_on_precarious_ledge(self):
        # Depot crane-ledge bug: door opens onto an isolated 1x1 block with air cliff all around!
        blocks = make_room_blocks(0, 6, 5, 9, 0, 6)
        blocks[(6, 5, 3)] = state("raidpack:security_vault_door", facing="east", half="lower", lock="svalka_depot", sealed="true")
        blocks[(6, 6, 3)] = state("raidpack:security_vault_door", facing="east", half="upper", lock="svalka_depot", sealed="true")
        # Isolated 1x1 block outside door at (7, 4, 3), air everywhere else outside
        blocks[(7, 4, 3)] = state("stone_bricks")
        ov = PlanOverlay(edits=blocks)
        rep = verify_region(ov, (0, 10, 0, 10, 0, 8), assets=self.assets, registry=self.reg, check_composition=False)
        codes = {e["code"] for e in rep["errors"]}
        self.assertIn("DOORWAY_PRECARIOUS_LEDGE", codes, f"Expected DOORWAY_PRECARIOUS_LEDGE, got {codes}")

    def test_05_dangling_roof_stubs_floating_island_cable_stub_and_dirt_ceiling(self):
        blocks = make_room_blocks(0, 10, 1, 7, 0, 10)
        # 1. Dangling framed_post hanging from ceiling Y=7 down into Y=6 (Depot 63-stub defect)
        blocks[(4, 6, 4)] = state("framedblocks:framed_post", axis="y")
        # 2. Floating 2-block structural island mid-air at Y=4
        blocks[(6, 4, 6)] = state("black_concrete")
        blocks[(7, 4, 6)] = state("black_concrete")
        # 3. 1-block dangling bunker_cable stub on north wall
        blocks[(3, 4, 1)] = state("raidpack:bunker_cable", axis="x", mount="wall_north")
        # 4. Raw dirt exposed on ceiling
        blocks[(5, 7, 5)] = state("dirt")
        # 5. Banned vanilla lantern & 16x16 deepslate
        blocks[(2, 5, 2)] = state("lantern", hanging="true")
        blocks[(2, 2, 0)] = state("deepslate_bricks")

        ov = PlanOverlay(edits=blocks)
        rep = verify_region(ov, (0, 10, 0, 7, 0, 10), assets=self.assets, registry=self.reg, check_composition=False)
        codes = {e["code"] for e in rep["errors"]}
        for expected in (
            "DANGLING_STRUCTURAL_STUB",
            "FLOATING_STRUCTURAL_ISLAND",
            "CABLE_STUB",
            "EXPOSED_DIRT_CEILING",
            "FORBIDDEN_VANILLA_LIGHT",
            "LOWRES_16PX_BLOCK",
        ):
            self.assertIn(expected, codes, f"Missing expected error {expected}; got {codes}")

    def test_06_empty_center_hall_detector(self):
        # Bare 11x11 interior -> EMPTY_CENTER_HALL warning
        blocks = make_room_blocks(0, 12, 1, 6, 0, 12)
        ov = PlanOverlay(edits=blocks)
        rep = verify_region(ov, (0, 12, 0, 6, 0, 12), assets=self.assets, registry=self.reg, check_composition=True)
        wcodes = {w["code"] for w in rep["warnings"]}
        self.assertIn("EMPTY_CENTER_HALL", wcodes, f"Expected EMPTY_CENTER_HALL on bare 11x11 room, got {wcodes}")

        # Add a central dominant pillar/island -> warning disappears!
        for x in (5, 6, 7):
            for z in (5, 6, 7):
                for y in (1, 2, 3):
                    blocks[(x, y, z)] = state("gray_wool")
        ov2 = PlanOverlay(edits=blocks)
        rep2 = verify_region(ov2, (0, 12, 0, 6, 0, 12), assets=self.assets, registry=self.reg, check_composition=True)
        wcodes2 = {w["code"] for w in rep2["warnings"]}
        self.assertNotIn("EMPTY_CENTER_HALL", wcodes2)

    def test_07_whitebox_gate_and_declarative_room_e2e(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp_p = Path(tmp)
            # A. Whitebox blueprint test
            bp = {
                "name": "Тестовый диспетчерский отсек",
                "bounds": [0, 14, 0, 7, 0, 12],
                "radioactive": True,
                "lore_note": "Пост аварийной консервации (без жилого лагеря)",
                "rooms": [
                    {
                        "id": "control_hall",
                        "box": [1, 13, 1, 6, 1, 11],
                        "purpose": "Диспетчерский контроль и архив",
                        "dominants": [{"label": "Центральный пульт", "box": [6, 8, 1, 2, 5, 7]}],
                    }
                ],
                "entrances": [{"pos": [1, 1, 6], "facing": "east", "note": "Вход"}],
            }
            wb_res = whitebox.run_whitebox_gate(bp, tmp_p / "wb")
            self.assertEqual(wb_res["status"], "PASS", f"Whitebox failed: {wb_res['report']['errors']}")
            for k in ("plan_2d", "cutaway_3d", "pov_3d"):
                self.assertTrue(Path(wb_res["outputs"][k]).exists())

            # B. End-to-end declarative room with StudioWorkbench + LayoutSolver + Vignettes + GPU CAD render
            base = make_room_blocks(0, 14, 1, 6, 0, 12)
            workbench = StudioWorkbench(SyntheticWorldView(base), (0, 14, 0, 6, 0, 12))
            try:
                workbench.build_monolithic_beam(axis="z", span_min=1, span_max=11, cross_coord=5, y_beam=5, material="stone_bricks", depth=8)
                workbench.build_monolithic_beam(axis="z", span_min=1, span_max=11, cross_coord=9, y_beam=5, material="stone_bricks", depth=8)
                workbench.route_bunker_cable((1, 5, 2), (13, 5, 2), mount="ceiling")
                workbench.place_prop("deng_1", (7, 5, 6), "north", allow_floating=True)

                solver = workbench.create_solver()
                # Reserve central 3-block E-W walkway
                solver.reserve_corridor(1, 13, 1, 5, 7, label="main_walkway")
                # Declarative furniture placement
                vignettes.place_operator_desk(solver, "north", wall_coord=0, along_center=4, floor_y=1)
                vignettes.place_archive_wall(solver, "south", wall_coord=12, along_start=3, along_end=11, floor_y=1, count=4)
                vignettes.place_debris_for_theme(solver, "office", [(3, 1, 2), (10, 1, 10)])

                prev = workbench.preview_gpu(tmp_p / "e2e_gpu", (0, 14, 0, 6, 0, 12), title="E2E Declarative Bunker")
                self.assertEqual(prev["verify"]["status"], "PASS", f"E2E declarative room failed: {prev['verify']['errors']}")
                self.assertTrue(Path(prev["cad"]).exists())
            finally:
                workbench.close()


    def test_08_calibrated_backwards_cabinet_detection_and_solver_fix(self):
        # sfz_wenjiangui has visually calibrated true_front_north == "south"!
        self.assertEqual(self.reg.prop("sfz_wenjiangui")["true_front_north"], "south")
        self.assertEqual(self.reg.prop("sfz_wenjiangui")["front_source"], "visual_calibrated")
        # Against north wall (want drawers facing south into room) -> facing MUST be "north"
        self.assertEqual(self.reg.facing_for_front("sfz_wenjiangui", "south"), "north")
        # Against south wall (want drawers facing north into room) -> facing MUST be "south"
        self.assertEqual(self.reg.facing_for_front("sfz_wenjiangui", "north"), "south")

        # Placing it BACKWARDS against north wall (facing="south" -> drawers look north into wall!) MUST FAIL map_verify!
        blocks = make_room_blocks(0, 8, 1, 5, 0, 8)
        blocks[(4, 1, 1)] = state("zcraft_decorations:sfz_wenjiangui", facing="south")
        ov_bad = PlanOverlay(edits=blocks)
        rep_bad = verify_region(ov_bad, (0, 8, 0, 5, 0, 8), assets=self.assets, registry=self.reg, check_composition=False)
        codes_bad = {e["code"] for e in rep_bad["errors"]}
        self.assertIn("PROP_FRONT_BLOCKED", codes_bad, f"Backwards sfz_wenjiangui must trigger PROP_FRONT_BLOCKED! Got {codes_bad}")

        # Placing it via LayoutSolver.place_against_wall auto-orients drawers into the room -> 0 front errors!
        wb = StudioWorkbench(SyntheticWorldView(make_room_blocks(0, 8, 1, 5, 0, 8)), (0, 8, 0, 5, 0, 8))
        try:
            solver = wb.create_solver()
            item = solver.place_against_wall("sfz_wenjiangui", "north", wall_coord=0, along_candidates=4, floor_y=1)
            self.assertIsNotNone(item)
            self.assertEqual(item.true_front, "south")
            rep_ok = wb.verify((0, 8, 0, 5, 0, 8))
            front_errs = [e for e in rep_ok["errors"] if e["code"] == "PROP_FRONT_BLOCKED"]
            self.assertEqual(front_errs, [], f"LayoutSolver should orient cabinet cleanly! Got {front_errs}")
        finally:
            wb.close()


if __name__ == "__main__":
    unittest.main(verbosity=2)
