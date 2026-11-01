package com.example.examplemod.hideout;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;

import java.util.List;

/** Surveyed station locations. Site limits constrain assembly; only model cells are reserved. */
public final class HideoutLayout {
    public static final BlockPos LEGACY_BOARD = new BlockPos(-5360, 71, 2719);
    public static final BlockPos LEGACY_WALL_BOARD = new BlockPos(-5358, 72, 2719);
    public static final BlockPos BOARD = new BlockPos(-5358, 71, 2719);
    public static final BlockPos KITCHEN = new BlockPos(-5363, 71, 2720);
    public static final BlockPos LAPTOP = new BlockPos(-5363, 71, 2727);
    public record Site(String id, String title, AABB bounds, BlockPos anchor) {
        public boolean intersects(AABB other) { return bounds.intersects(other); }
    }
    public static final List<Site> SITES = List.of(
            area("kitchen", "кухню", -5363, 71, 2719, -5360, 73, 2723, KITCHEN),
            area("laptop", "ноутбук", -5363, 71, 2726, -5360, 73, 2729, LAPTOP),
            area("workshop", "мастерскую", -5344, 71, 2719, -5342, 73, 2722,
                    new BlockPos(-5342, 71, 2720)),
            area("radio", "радиостанцию", -5359, 71, 2730, -5357, 73, 2732,
                    new BlockPos(-5358, 71, 2732)),
            area("laboratory", "лабораторию", -5363, 75, 2719, -5357, 77, 2723,
                    new BlockPos(-5363, 75, 2720)),
            area("board", "стенд обустройства", -5359, 71, 2719, -5357, 73, 2721, BOARD));

    private HideoutLayout() { }
    public enum Mount { FLOOR, TABLE, WALL }
    public record Equipment(String block, BlockPos pos, Direction facing, Mount mount) {
        public Equipment(String block, BlockPos pos, Direction facing) { this(block, pos, facing, Mount.FLOOR); }
    }
    /** Complete ZCraft models: their screens, worktops and supports belong to the same model. */
    public static List<Equipment> equipment(String kind) {
        return switch (kind) {
            case "board" -> List.of(new Equipment("gao_shi_pai_1", BOARD, Direction.SOUTH));
            case "laptop" -> List.of(new Equipment("dian_nao_zhuo", LAPTOP, Direction.EAST));
            case "kitchen" -> List.of(new Equipment("sfz_zaotai", KITCHEN, Direction.EAST),
                    new Equipment("sfz_xishouchi", KITCHEN.south(), Direction.EAST),
                    new Equipment("sfz_bingxiang", KITCHEN.south(2), Direction.EAST));
            case "workshop" -> List.of(new Equipment("gong_zuo_tai_3", new BlockPos(-5343, 71, 2720), Direction.WEST));
            case "radio" -> List.of(new Equipment("sfz_zhuozi_5", new BlockPos(-5358, 71, 2731), Direction.NORTH),
                    new Equipment("sfz_laoshishouyinji", new BlockPos(-5358, 72, 2731), Direction.NORTH, Mount.TABLE));
            case "laboratory" -> List.of(new Equipment("dian_nao_zhuo", new BlockPos(-5363, 75, 2720), Direction.EAST),
                    new Equipment("yao_xiang_2", new BlockPos(-5363, 75, 2722), Direction.EAST),
                    new Equipment("sfz_qiangshangyiliaoxiang", new BlockPos(-5358, 76, 2719), Direction.SOUTH, Mount.WALL));
            default -> List.of();
        };
    }
    /** The scientist occupies his own two cells, not the entire laboratory work area. */
    public static List<AABB> occupants(String kind) {
        return kind.equals("laboratory") ? List.of(new AABB(-5360.8, 75, 2720.2, -5360.2, 76.8, 2720.8)) : List.of();
    }
    private static Site area(String id, String title, int x1, int y1, int z1,
                                    int x2, int y2, int z2, BlockPos anchor) {
        return new Site(id, title, new AABB(x1, y1, z1, x2 + 1, y2 + 1, z2 + 1), anchor);
    }
    public static Site site(String id) {
        return SITES.stream().filter(r -> r.id.equals(id)).findFirst().orElseThrow();
    }
}
