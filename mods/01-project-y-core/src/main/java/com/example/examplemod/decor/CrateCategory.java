package com.example.examplemod.decor;

import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Logical loot groups for Zcraft decorative crates.
 *
 * <p>Pure Java (no Minecraft/Forge references) so category mapping stays
 * unit-testable without bootstrapping the game. {@link RaidCrateLoot}
 * resolves a block path to one of these and rolls matching contents:
 * medicine only in medical boxes, ammo/guns/attachments in weapon boxes,
 * technical junk in toolboxes, valuables in safes and so on.</p>
 */
public enum CrateCategory {
    MEDICAL,
    WEAPON,
    AMMO,
    TOOL,
    SAFE,
    ARCHIVE,
    SUPPLY,
    PERSONAL,
    GENERIC;

    private static final Map<String, CrateCategory> BY_PATH;
    private static final Map<CrateCategory, Set<String>> PATHS_BY_CATEGORY;

    static {
        Map<String, CrateCategory> map = new HashMap<>();
        // Medical: medicine only.
        for (String path : new String[]{
                "sfz_yiliaoxiangzi",
                "yi_yao_xiang", "yi_lao_xiang_1",
                "yao_xiang_1", "yao_xiang_2", "yao_xiang_3", "yao_xiang_4", "yao_xiang_6"}) {
            map.put(path, MEDICAL);
        }
        // Weapon cabinets and weapon crates: ammo, rare guns, real attachments.
        for (String path : new String[]{
                "sfz_wuqibaoxianxiang",
                "sfz_wuqimuxiang", "sfz_duidiewuqimuxiang",
                "sfz_daxingwuqixiang", "sfz_lvsewuqixiang", "sfz_wqx_11",
                "sfz_qiangguizi"}) {
            map.put(path, WEAPON);
        }
        // Dedicated ammo box.
        map.put("sfz_csdanyaoxiang", AMMO);
        // Toolboxes and spare-part crates: technical junk.
        for (String path : new String[]{
                "sfz_daxinggongjuxiang", "sfz_gongjuxiang",
                "sfz_duidiepeijianxiang", "sfz_peijianxiang"}) {
            map.put(path, TOOL);
        }
        // Safes and ordinary cabinets: PDA, valuables, rare artefacts.
        for (String path : new String[]{
                "sfz_baoxiangui", "sfz_baoxianxiang",
                "sfz_zmguizi", "sfz_zmdaguizi", "granit_gold_safe"}) {
            map.put(path, SAFE);
        }
        map.put("sfz_wenjiangui", ARCHIVE);
        map.put("zi_liao_xiang_1", ARCHIVE);
        // Warehouse and supply boxes: food and field supplies. The shelter
        // fridge, cryo chamber and food cabinets belong to the same group.
        for (String path : new String[]{
                "sfz_cangkuxiangzi",
                "sfz_bingxiang", "sfz_lengdongcang",
                "sfz_shipingui", "sfz_daxingshipingui", "sfz_kongshipingui",
                "wu_zi_xiang_1", "wu_zi_xiang_2", "wu_zi_xiang_3", "wu_zi_xiang_4",
                "wu_zi_xiang_5", "wu_zi_xiang_6", "wu_zi_xiang_7", "wu_zi_xiang_8",
                "wu_zi_xiang_9", "wu_zi_xiang_10", "wu_zi_xiang_11",
                "wu_liao_he_1", "wu_liao_he_2"}) {
            map.put(path, SUPPLY);
        }
        // Backpacks and suitcases: personal mix (food, common junk, rare PDA).
        // The surprise box is a decorative personal container as well.
        for (String path : new String[]{
                "sfz_dengshanbao", "sfz_dengshanbao_2",
                "sfz_heisebeibao", "sfz_heisebeibao_2", "sfz_lvsebeibao",
                "sfz_caidanxiang",
                "sfz_xlx_1", "sfz_xlx_2", "sfz_xlx_3", "sfz_xlx_4", "sfz_xlx_5",
                "xing_li_xiang_1", "xin_li_xiang_2"}) {
            map.put(path, PERSONAL);
        }
        BY_PATH = Collections.unmodifiableMap(map);

        Map<CrateCategory, Set<String>> reverse = new EnumMap<>(CrateCategory.class);
        for (CrateCategory category : values()) {
            reverse.put(category, new HashSet<>());
        }
        for (Map.Entry<String, CrateCategory> entry : map.entrySet()) {
            reverse.get(entry.getValue()).add(entry.getKey());
        }
        Map<CrateCategory, Set<String>> frozen = new EnumMap<>(CrateCategory.class);
        for (Map.Entry<CrateCategory, Set<String>> entry : reverse.entrySet()) {
            frozen.put(entry.getKey(), Collections.unmodifiableSet(entry.getValue()));
        }
        PATHS_BY_CATEGORY = Collections.unmodifiableMap(frozen);
    }

    /**
     * Resolves a registry path ({@code sfz_yiliaoxiangzi}) to a category.
     * Unknown and blank paths fall back to {@link #GENERIC}.
     */
    public static CrateCategory categoryForPath(String path) {
        if (path == null || path.isBlank()) {
            return GENERIC;
        }
        return BY_PATH.getOrDefault(path, GENERIC);
    }

    /**
     * Resolves a full block id ({@code zcraft_decorations:sfz_yiliaoxiangzi}
     * or a bare path) to a category. Unknown ids fall back to
     * {@link #GENERIC} so custom config blocks stay lootable with mixed loot.
     */
    public static CrateCategory categoryForId(String blockId) {
        if (blockId == null || blockId.isBlank()) {
            return GENERIC;
        }
        int colon = blockId.indexOf(':');
        String path = colon < 0 ? blockId : blockId.substring(colon + 1);
        return categoryForPath(path);
    }

    /** Block paths mapped to the given category (unmodifiable, may be empty for GENERIC). */
    public static Set<String> pathsFor(CrateCategory category) {
        return PATHS_BY_CATEGORY.getOrDefault(category, Set.of());
    }

    /** All explicitly mapped block paths (GENERIC has none by definition). */
    public static Set<String> mappedPaths() {
        return BY_PATH.keySet();
    }
}
