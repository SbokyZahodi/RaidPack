package com.example.examplemod.inventory;

import com.example.examplemod.decor.CrateCategory;
import java.util.Set;

/** Physical container sounds; independent of search duration, loot rarity and UI colour. */
public enum LootSoundProfile {
    BAG("bag"), CONTENTS("contents"), WOOD("wood"), METAL("metal"), TOOLS("tools");

    public static final int[] DURATIONS = {10, 23, 25, 33, 36};
    private static final Set<String> WOODEN = Set.of("sfz_muxiang", "sfz_wuqimuxiang", "sfz_duidiewuqimuxiang");
    private static final Set<String> HARD_SUPPLY = Set.of("sfz_bingxiang", "sfz_lengdongcang",
            "sfz_shipingui", "sfz_daxingshipingui", "sfz_kongshipingui");
    private final String key;

    LootSoundProfile(String key) { this.key = key; }
    public String key() { return key; }

    public static LootSoundProfile forContainer(LootContainerKind kind, String blockId) {
        if (kind == LootContainerKind.BODY || kind == LootContainerKind.BACKPACK) return BAG;
        String path = blockId == null ? "" : blockId.substring(blockId.indexOf(':') + 1);
        if (WOODEN.contains(path) || path.equals("chest") || path.equals("trapped_chest") || path.equals("barrel")) return WOOD;
        if (path.equals("sfz_zhixiang")) return CONTENTS;
        if (HARD_SUPPLY.contains(path)) return METAL;
        return switch (CrateCategory.categoryForPath(path)) {
            case PERSONAL -> BAG;
            case ARCHIVE, MEDICAL, SUPPLY -> CONTENTS;
            case TOOL -> TOOLS;
            case SAFE, WEAPON, AMMO -> METAL;
            case GENERIC -> kind == LootContainerKind.SAFE ? METAL : CONTENTS;
        };
    }
}
