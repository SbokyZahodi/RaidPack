package com.raidpack.hideout;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;

import java.util.List;

/** Surveyed station locations. Site limits constrain assembly; only model cells are reserved. */
public final class HideoutLayout {
    public static final BlockPos LEGACY_BOARD = new BlockPos(-5360, 71, 2719);
    public static final BlockPos LEGACY_WALL_BOARD = new BlockPos(-5358, 72, 2719);
    public static final BlockPos BOARD = new BlockPos(-5358, 71, 2719);
    static final BlockPos LEGACY_WORKSHOP = new BlockPos(-5343, 71, 2720);
    static final BlockPos LEGACY_WORKSHOP_MARKER = new BlockPos(-5342, 71, 2720);
    static final BlockPos PREVIOUS_WORKSHOP = new BlockPos(-5345, 71, 2720);
    static final String LEGACY_WORKSHOP_BLOCK = "gong_zuo_tai_3";
    static final BlockPos WORKSHOP = PREVIOUS_WORKSHOP.north();
    static final BlockPos LAPTOP_DESK = new BlockPos(-5361, 71, 2731);
    static final BlockPos LAPTOP_UNIT = new BlockPos(-5361, 72, 2731);
    static final String LAPTOP_DESK_BLOCK = "sfz_zhuozi_5";
    static final String PREVIOUS_LAPTOP_BLOCK = "sfz_diannao";
    static final BlockPos MEDBAY = new BlockPos(-5363, 71, 2721);
    static final BlockPos MEDBAY_KIT = new BlockPos(-5363, 71, 2723);
    static final BlockPos MEDBAY_IV_STAND = new BlockPos(-5363, 71, 2719);
    static final String MEDBAY_KIT_BLOCK = "sfz_dakaideyiliaoxiang";
    static final String PREVIOUS_MEDBAY_BLOCK = "yao_xiang_2";
    static final List<Equipment> RETIRED_WORKSHOP_DECOR = List.of(
            new Equipment("wu_zi_xiang_3", new BlockPos(-5342, 71, 2720), Direction.WEST),
            new Equipment("sfz_peijianxiang", new BlockPos(-5348, 71, 2719), Direction.SOUTH),
            new Equipment("sfz_laji_4", new BlockPos(-5342, 71, 2722), Direction.SOUTH));

    public record Site(String id, String title, AABB bounds, BlockPos anchor) {
        public boolean intersects(AABB other) { return bounds.intersects(other); }
    }

    public static final List<Site> SITES = List.of(
            area("workshop", "g2.workshop.title_acc", -5346, 71, 2719, -5343, 73, 2720, WORKSHOP),
            area("radio", "g2.radio.title_acc", -5359, 71, 2730, -5357, 73, 2732,
                    new BlockPos(-5358, 71, 2732)),
            area("laptop", "g2.laptop.title_acc", -5362, 71, 2730, -5360, 73, 2732,
                    new BlockPos(-5361, 71, 2731)),
            area("medbay", "g2.medbay.title_acc", -5363, 71, 2719, -5362, 73, 2723, MEDBAY),
            area("board", "g2.board.title", -5359, 71, 2719, -5357, 73, 2721, BOARD));

    private HideoutLayout() { }

    public enum Mount { FLOOR, TABLE, WALL }

    public record Equipment(String block, BlockPos pos, Direction facing, Mount mount) {
        public Equipment(String block, BlockPos pos, Direction facing) { this(block, pos, facing, Mount.FLOOR); }
    }

    /** Complete ZCraft models: their screens, worktops and supports belong to the same model. */
    public static List<Equipment> equipment(String kind) {
        return switch (kind) {
            case "board" -> List.of(new Equipment("gao_shi_pai_1", BOARD, Direction.SOUTH));
            case "workshop" -> List.of(
                    new Equipment(HideoutContent.WORKSHOP_BLOCK, WORKSHOP, Direction.SOUTH),
                    new Equipment("sfz_huojiaman", new BlockPos(-5343, 71, 2719), Direction.SOUTH));
            case "radio" -> List.of(
                    new Equipment("sfz_zhuozi_5", new BlockPos(-5358, 71, 2731), Direction.NORTH),
                    new Equipment("sfz_laoshishouyinji", new BlockPos(-5358, 72, 2731), Direction.NORTH, Mount.TABLE));
            case "laptop" -> List.of(
                    new Equipment(LAPTOP_DESK_BLOCK, LAPTOP_DESK, Direction.NORTH),
                    new Equipment("bi_ji_ben", LAPTOP_UNIT, Direction.NORTH, Mount.TABLE));
            case "medbay" -> List.of(
                    new Equipment(HideoutContent.MEDBAY_BLOCK, MEDBAY, Direction.WEST),
                    new Equipment(MEDBAY_KIT_BLOCK, MEDBAY_KIT, Direction.EAST),
                    new Equipment(HideoutContent.IV_STAND_BLOCK, MEDBAY_IV_STAND, Direction.EAST));
            default -> List.of();
        };
    }

    public static List<AABB> occupants(String kind) {
        return List.of();
    }

    private static Site area(String id, String title, int x1, int y1, int z1,
                             int x2, int y2, int z2, BlockPos anchor) {
        return new Site(id, title, new AABB(x1, y1, z1, x2 + 1, y2 + 1, z2 + 1), anchor);
    }

    public static Site site(String id) {
        return SITES.stream().filter(r -> r.id.equals(id)).findFirst().orElseThrow();
    }

    /** Compile-time string constants only: safe to call before Forge registries bootstrap. */
    public static boolean isCustomZcraftBlock(String block) {
        return HideoutContent.WORKSHOP_BLOCK.equals(block)
                || HideoutContent.MEDBAY_BLOCK.equals(block)
                || HideoutContent.IV_STAND_BLOCK.equals(block);
    }
}
