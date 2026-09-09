"""Build cover value -> modern blockstate map for FramedBlocks camo."""
import json, os

WOOL = ['white', 'orange', 'magenta', 'light_blue', 'yellow', 'lime', 'pink', 'gray',
        'light_gray', 'cyan', 'purple', 'blue', 'brown', 'green', 'red', 'black']
PLANKS = ['oak_planks', 'spruce_planks', 'birch_planks', 'jungle_planks', 'acacia_planks', 'dark_oak_planks']
LOGS = ['oak_log', 'spruce_log', 'birch_log', 'jungle_log']


def wool(m):
    return {'Name': 'minecraft:%s_wool' % WOOL[m & 15]}


def terracotta(m):
    return {'Name': 'minecraft:%s_terracotta' % WOOL[m & 15]}


def planks(m):
    return {'Name': 'minecraft:' + PLANKS[m & 5 if False else (m & 15 if (m & 15) < 6 else 0)]}


def log(m):
    return {'Name': 'minecraft:' + LOGS[m & 3]}


def slab_full(m):
    # 44/43 slab metas -> full block equivalents
    m = m & 7
    names = ['smooth_stone', 'sandstone', 'oak_planks', 'cobblestone', 'bricks', 'stone_bricks', 'nether_bricks', 'quartz_block']
    return {'Name': 'minecraft:' + names[m]}


def sandstone(m):
    m &= 15
    if m >= 3:
        return {'Name': 'minecraft:sandstone'}
    return {'Name': 'minecraft:' + ['sandstone', 'chiseled_sandstone', 'smooth_sandstone'][m]}


def stone_bricks(m):
    return {'Name': 'minecraft:' + ['stone_bricks', 'mossy_stone_bricks', 'cracked_stone_bricks', 'chiseled_stone_bricks'][m & 3]}


def quartz(m):
    m &= 15
    if m >= 2:
        return {'Name': 'minecraft:quartz_pillar'}
    return {'Name': 'minecraft:' + ['quartz_block', 'chiseled_quartz_block'][m]}


def pumpkin(m):
    return {'Name': 'minecraft:pumpkin'}


def jack(m):
    return {'Name': 'minecraft:jack_o_lantern'}


PLAIN = {
    1: ('stone',), 2: ('grass_block',), 3: ('dirt',), 4: ('cobblestone',),
    12: ('sand',), 13: ('gravel',), 14: ('gold_ore',), 15: ('iron_ore',), 16: ('coal_ore',),
    19: ('sponge',), 20: ('glass',), 21: ('lapis_ore',), 22: ('lapis_block',),
    41: ('gold_block',), 42: ('iron_block',), 45: ('bricks',), 47: ('bookshelf',),
    48: ('mossy_cobblestone',), 49: ('obsidian',), 57: ('diamond_block',), 79: ('ice',),
    80: ('snow_block',), 82: ('clay',), 87: ('netherrack',), 88: ('soul_sand',),
    89: ('glowstone',), 99: ('red_mushroom_block',), 100: ('brown_mushroom_block',),
    101: ('iron_bars',), 103: ('melon',), 112: ('nether_bricks',), 123: ('redstone_lamp',),
    129: ('emerald_ore',), 133: ('emerald_block',), 152: ('redstone_block',),
    153: ('nether_quartz_ore',), 170: ('hay_block',), 172: ('terracotta',), 173: ('coal_block',),
    # chisel
    2762: ('stone',), 2777: ('oak_planks',), 2779: ('birch_planks',), 2796: ('nether_bricks',),
    2799: ('stone_bricks',), 2794: ('lapis_block',), 2795: ('emerald_block',), 2797: ('netherrack',),
    2838: ('obsidian',),
}

SPECIAL = {
    5: planks, 17: log, 35: wool, 43: slab_full, 44: slab_full, 126: planks,
    24: sandstone, 98: stone_bricks, 155: quartz, 159: terracotta,
    86: pumpkin, 91: jack,
}

EXTRA = {
    7: 'bedrock', 102: 'glass', 121: 'end_stone',
    173: 'black_wool',  # original coal-block cover renders as flat black; pack-textured wool keeps it dark but detailed
}


def decode(v):
    if v is None:
        return None
    v &= 0xFFFF
    return (v & 0xFFF, v >> 12)


def map_cover(v):
    if not v:
        return None
    bid, meta = decode(v)
    if bid in SPECIAL:
        return SPECIAL[bid](meta)
    if bid in EXTRA:
        return {'Name': 'minecraft:' + EXTRA[bid]}
    if bid in PLAIN:
        return {'Name': 'minecraft:' + PLAIN[bid][0]}
    return None


COVERS = [112, 8197, -8157, 16543, 45, 1, 80, 12323, -16349, 16, 153, -20445, 173, -32733, 42, 5, 87, -8033, 44,
          -28513, 2, 41, 101, 16428, 49, 4251, -12129, 103, 155, 14, 24620, -28637, 99, 24611, 21, 7, 0, 16419,
          31451, 89, 13, -32609, 28707, 35, 24619, -16225, 102, 15, 20, 57, 31468, 159, 6892, 31449, 19, 24, 8351,
          12293, 8227, -20321, 126, 12, 4101, 79, -12253, -3937, -4061, -8149, 43, 129, 133, 12447, 12374, 88, 98,
          6858, 28827, 10954, 28831, 8278, 152, 86, 4, 17, 4113, 27353, 4255, 172, 16427, 4182, 3, 47, 8216, 123,
          10988, 100, 20497, 20515, 170, 20524, 8318, 8290, 48, 22, 24593, -9489, 12443, -28655, -17703, 16401,
          12305, -32751, 121, 12379, -12245, 4187, 4194, 20523, 24735, 126]

out = {}
unmapped = []
for v in sorted(set(COVERS)):
    if v == 0:
        continue
    st = map_cover(v)
    bid, meta = decode(v)
    if st is None:
        unmapped.append((v, bid, meta))
        st = {'Name': 'minecraft:oak_planks'}
    out[str(v)] = st

dst = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'cover_map.json')
with open(dst, 'w', encoding='utf-8') as f:
    json.dump(out, f, indent=1)
print('mapped:', len(out), 'unmapped:', unmapped)
