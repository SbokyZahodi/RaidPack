"""Architectural, security-bay, and narrative overhaul of Granit's Special Storage Vault.

Vault interior: X -5513..-5497, Z 2122..2134, Y 73..78 (outer shell X -5514..-5496, Z 2121..2135, Y 72..79).
Preserves examplemod:granit_vault_door (X=-5496, Z=2127..2129, Y=73..76),
examplemod:granit_gold_safe (-5513, 74, 2128), and all 12 existing ZCraft props/containers.
Zero vanilla light-emitting blocks added (respects Project Y flashlight policy).
Dry-run by default; pass --apply for locked, staged, SHA-256 backed-up write.
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

MAP_STUDIO = Path(__file__).resolve().parents[1] / "map-studio"
if str(MAP_STUDIO) not in sys.path:
    sys.path.insert(0, str(MAP_STUDIO))

from arch_kit import StudioWorkbench, commit_workbench, det_hash  # noqa: E402
from dress_agroprom import AIR, WorldView  # noqa: E402

VAULT_BOUNDS = (-5515, -5495, 71, 80, 2120, 2136)


def build_granit_vault_overhaul(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, VAULT_BOUNDS)
    wb.scan_existing_props(*VAULT_BOUNDS)

    # =========================================================================
    # 1. ARMORED VAULT SHELL (5-tier high-security bunker walls & coffered ceiling)
    #    Keep East wall X=-5496 armory-facing features & granit_vault_door safe!
    # =========================================================================
    wb.dress_room_shell(
        -5514, -5496, 73, 79, 2121, 2135,
        plinth="magenta_wool",           # Heavy dark armored concrete base
        dado="redstone_ore",             # Riveted blue-steel armor plating
        mid_wall="quartz_block",         # Thick horizontal concrete bunker slabs
        upper_wall="gray_wool",          # Vertical concrete slab frieze
        pilaster_mat="gray_wool",        # Calm, heavy armored concrete piers (no harsh black spots)
        pilaster_step=4,
        ceiling_mat="purple_glazed_terracotta",  # Coffered concrete vault ceiling
        beam_mat="gray_wool",
        beam_axis="z",
        beam_step=4,
        floor_base="smooth_stone",
        floor_border="clay",
        weather_mats=("clay", "netherrack"),
        weather_chance=0.10,
        salt=951,
        # Protect the East wall X=-5496 completely so Armory side & vault door aren't altered
        protected_boxes=[(-5496, -5496, 72, 79, 2121, 2135)],
    )
    # 3D structural ceiling ribs (polished_andesite_slab + stone_brick_stairs corbels) & centered industrial lamps
    wb.add_ceiling_ribs_and_fixtures(
        -5514, -5496, 79, 2121, 2135,
        axis="z", step=4, rib_slab="polished_andesite_slab",
        corbel_stair="stone_brick_stairs", add_dead_lamps=True, lamp_mode="zcraft_deng",
    )
    # Overhead armored HVAC duct along north ceiling & continuous twin chain conduits along south ceiling
    wb.add_overhead_duct((-5513, 78, 2122), (-5497, 78, 2122))
    wb.add_overhead_pipe((-5513, 78, 2134), (-5497, 78, 2134), material="chain")
    wb.add_wall_vent((-5514, 77, 2122), "east")
    wb.add_wall_vent((-5514, 77, 2134), "east")

    # =========================================================================
    # 2. FLOOR ZONING: Central Security Runway + Recessed Technical Cable Trenches
    # =========================================================================
    # Central 3-block ceremonial/access runner (Z=2127..2129) straight from Blast Door -> Golden Safe
    for x in range(-5512, -5496):
        wb.set_block(x, 72, 2126, "chiseled_stone_bricks")
        wb.set_block(x, 72, 2130, "chiseled_stone_bricks")
        for z in (2127, 2128, 2129):
            if x == -5497 or x == -5512:
                wb.set_block(x, 72, z, "emerald_ore")  # Yellow-black hazard threshold at door & safe dais
            elif x % 4 == 0:
                wb.set_block(x, 72, z, "chiseled_stone_bricks")
            else:
                wb.set_block(x, 72, z, "clay" if z == 2128 else "smooth_stone")
    # Recessed rusty industrial cable/drain grates flanking the central runway
    wb.add_floor_drain_channel(
        [(x, 2125) for x in range(-5511, -5499)]
        + [(x, 2131) for x in range(-5511, -5503)],
        y_floor=73,
    )
    wb.add_manhole(-5504, 73, 2128)

    # =========================================================================
    # 3. HERO FOCAL ALTAR: Armored Niche framing examplemod:granit_gold_safe (-5513, 74, 2128)
    # =========================================================================
    # Upgrade the 3-block pedestal directly beneath the Golden Safe (-5513, 73, 2127..2129)
    wb.set_block(-5513, 73, 2127, "redstone_ore")
    wb.set_block(-5513, 73, 2128, "black_concrete")
    wb.set_block(-5513, 73, 2129, "redstone_ore")
    # Flanking armored steel columns (X=-5513, Z=2126 & Z=2130, Y=73..78)
    for z in (2126, 2130):
        wb.set_block(-5513, 73, z, "magenta_wool")
        wb.set_block(-5513, 74, z, "redstone_ore")
        wb.set_block(-5513, 75, z, "redstone_ore")
        wb.set_block(-5513, 76, z, "gray_wool")
        wb.set_block(-5513, 77, z, "gray_wool")
        wb.set_block(-5513, 78, z, "magenta_wool")
    # Armored canopy/lintel framing the niche above the Golden Safe (Y=77..78, Z=2127..2129)
    for z in (2127, 2128, 2129):
        wb.set_block(-5513, 77, z, "redstone_ore")
        wb.set_block(-5513, 78, z, "gray_wool")
        wb.set_block(-5512, 78, z, "polished_andesite_slab", type="top")
    # Armored backing panel directly behind the Golden Safe (West wall X=-5514, Z=2127..2129)
    for z in (2127, 2128, 2129):
        wb.set_block(-5514, 73, z, "magenta_wool")
        wb.set_block(-5514, 74, z, "nether_bricks")
        wb.set_block(-5514, 75, z, "nether_bricks")
        wb.set_block(-5514, 76, z, "redstone_ore")
    # Protective bunker lamp centered right above the Golden Safe!
    wb.place_prop("tan_zhao_deng_1", (-5513, 76, 2128), "east",
                  role="Защищённый светильник над золотым сейфом", group="Спецхранилище: ниша сейфа", allow_floating=True)
    # Flanking Soviet security monitoring & alarm switchboards embedded in West wall (Z=2125 & Z=2131)
    wb.add_wall_panel_bay((-5514, 74, 2125), "east", "electric")
    wb.add_wall_panel_bay((-5514, 75, 2125), "east", "gauges")
    wb.add_wall_panel_bay((-5514, 74, 2131), "east", "radio")
    wb.add_wall_panel_bay((-5514, 75, 2131), "east", "gauges")
    # Grounded steel security grille wings flanking the dais (X=-5512, Z=2126 & Z=2130, Y=73..76)
    for z in (2126, 2130):
        for y in range(73, 77):
            wb.set_block(-5512, y, z, "iron_bars", north="false", south="false", east="false", west="true", waterlogged="false")

    # =========================================================================
    # 4. STRUCTURED SECURITY BAYS & STORYTELLING VIGNETTES (All 12 existing props kept!)
    # =========================================================================
    # Partial grounded steel cage dividers on North storage side (X=-5509 & X=-5501, Z=2122..2123)
    # cleanly separate the North wall into 3 numbered armored compartments without blocking movement!
    for x in (-5509, -5501):
        for y in range(73, 77):
            if wb.name((x, y, 2122)) in AIR:
                wb.set_block(x, y, 2122, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
            if wb.name((x, y, 2123)) in AIR:
                wb.set_block(x, y, 2123, "gray_wool" if y == 73 else "iron_bars",
                             **({} if y == 73 else {"north": "true", "south": "false", "east": "false", "west": "false", "waterlogged": "false"}))
        wb.set_block(x, 77, 2122, "gray_wool")
        wb.set_block(x, 77, 2123, "gray_wool")

    # North-East security power cabinet & wall conduit panel
    wb.place_prop("dian_xiang_5", (-5498, 73, 2122), "south",
                  role="Силовой шкаф охранной сигнализации", group="Спецхранилище: охрана")
    wb.place_prop("dian_xiang_2", (-5505, 75, 2122), "south",
                  role="Настенная разводка датчиков хранилища", group="Спецхранилище: охрана", allow_floating=True)
    # Wall electrical/telemetry accent on South wall
    wb.add_wall_panel_bay((-5507, 74, 2135), "north", "electric")
    wb.add_wall_panel_bay((-5502, 74, 2135), "north", "gauges")

    # South tactical inspection & interrupted evacuation vignette (around existing desk -5501, 73, 2130)
    wb.place_prop("sfz_daoxiadehongdengzi", (-5503, 73, 2130), "east",
                  role="Опрокинутый стул у стола описи", group="Спецхранилище: опись")
    wb.place_prop("wu_zi_xiang_10", (-5507, 73, 2132), "north",
                  role="Вскрытая партия спецконтейнеров", group="Спецхранилище: южный отсек")
    wb.place_prop("ti_zi_1", (-5511, 73, 2124), "south",
                  role="Стремянка доступа к верхним датчикам", group="Спецхранилище: обслуживание")
    wb.place_prop("sfz_dishangmeiqiguan", (-5498, 73, 2133), "west",
                  role="Баллон системы пожаротушения", group="Спецхранилище: пожаротушение")

    # Inner Vault Door framing & controls (X=-5497, Z=2126..2130)
    wb.place_prop("tan_zhao_deng_1", (-5497, 77, 2128), "west",
                  role="Аварийный светильник над дверью спецхранилища", group="Спецхранилище: шлюз", allow_floating=True)
    wb.place_prop("sfz_qiangshangyiliaoxiang", (-5497, 75, 2131), "west",
                  role="Аварийная аптечка спецхранилища", group="Спецхранилище: шлюз", allow_floating=True)
    wb.place_sign((-5497, 75, 2126), "west", ["СПЕЦХРАНИЛИЩЕ", "СЕКТОР «ГРАНИТ-0»", "ОПЕЧАТАНО 03:24", "ДОСТУП ПО КАРТЕ"])

    # Readable Top-Secret Vault Inventory Logbook in barrel next to south evidence bay
    wb.place_lore_barrel(
        (-5503, 73, 2134), "north",
        "Опись спецхранилища",
        "Опись №04-С — Спецхранилище «Гранит»",
        "Капитан И. Сафонов",
        [
            "СОВЕРШЕННО СЕКРЕТНО\nОбъект «Гранит» — Сектор 0\n\nПринято на хранение из НИИ «Агропром»:\n1. Сейф особой категории (ниша Запад-0).\n2. Два комплекта опытной оптики.\n3. Опечатанный контейнер №14.",
            "03:18. После обрыва связи и выстрелов у КПП эвакуация спецгруза сорвана. Бронемашина сопровождения не вышла на точку.\n\nВывозить контейнер на неисправном УРАЛе запретил лично.",
            "03:24. Активировали блокировку гермодвери. Основную ключ-карту забрала группа отхода.\n\nТот, кто вскроет хранилище — уходи через северный склад, двор простреливается.",
        ],
    )

    wb.notes.append("Overhauled Granit Special Storage Vault with armored 5-tier shell, Golden Safe security alcove, north cage dividers, floor trenches, and classified inventory logbook.")
    return wb


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()
    commit_workbench(
        build_granit_vault_overhaul,
        apply=args.apply,
        backup_prefix="projecty-granit-vault-studio-",
        description="Architectural, security-alcove, and narrative overhaul of Granit Special Storage Vault",
    )


if __name__ == "__main__":
    main()
