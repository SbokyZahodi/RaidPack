package com.raidpack.decor;

import java.util.HashSet;
import java.util.Set;

/**
 * Pure mapping checks for logical crate loot; no Forge or Minecraft bootstrap.
 */
public final class CrateCategoryTest {
    private CrateCategoryTest() {
    }

    public static void main(String[] args) {
        // Medical boxes hold medicine only.
        check(CrateCategory.categoryForPath("sfz_yiliaoxiangzi") == CrateCategory.MEDICAL, "med crate");
        check(CrateCategory.categoryForPath("yao_xiang_1") == CrateCategory.MEDICAL, "med crate 2");
        check(CrateCategory.categoryForPath("yi_yao_xiang") == CrateCategory.MEDICAL, "med crate 3");
        // Weapon boxes hold ammo, rare guns and attachments.
        check(CrateCategory.categoryForPath("sfz_wuqimuxiang") == CrateCategory.WEAPON, "weapon crate");
        check(CrateCategory.categoryForPath("sfz_qiangguizi") == CrateCategory.WEAPON, "weapon cabinet");
        check(CrateCategory.categoryForPath("sfz_wuqibaoxianxiang") == CrateCategory.WEAPON, "weapon safe");
        // Dedicated ammo box.
        check(CrateCategory.categoryForPath("sfz_csdanyaoxiang") == CrateCategory.AMMO, "ammo crate");
        // Toolboxes hold technical junk.
        check(CrateCategory.categoryForPath("sfz_gongjuxiang") == CrateCategory.TOOL, "tool crate");
        check(CrateCategory.categoryForPath("sfz_peijianxiang") == CrateCategory.TOOL, "parts crate");
        // Safes hold cash and valuables.
        check(CrateCategory.categoryForPath("sfz_baoxiangui") == CrateCategory.SAFE, "safe");
        check(CrateCategory.categoryForPath("zi_liao_xiang_1") == CrateCategory.ARCHIVE, "docs crate");
        check(CrateCategory.categoryForPath("sfz_wenjiangui") == CrateCategory.ARCHIVE, "document cabinet");
        // Supply boxes hold food; the shelter fridge/freezer and food cabinets join them.
        check(CrateCategory.categoryForPath("wu_zi_xiang_1") == CrateCategory.SUPPLY, "supply crate");
        check(CrateCategory.categoryForPath("wu_liao_he_2") == CrateCategory.SUPPLY, "supply box");
        check(CrateCategory.categoryForPath("sfz_bingxiang") == CrateCategory.SUPPLY, "fridge");
        check(CrateCategory.categoryForPath("sfz_lengdongcang") == CrateCategory.SUPPLY, "cryo chamber");
        check(CrateCategory.categoryForPath("sfz_shipingui") == CrateCategory.SUPPLY, "food cabinet");
        check(CrateCategory.categoryForPath("sfz_daxingshipingui") == CrateCategory.SUPPLY, "large food cabinet");
        check(CrateCategory.categoryForPath("sfz_kongshipingui") == CrateCategory.SUPPLY, "empty food cabinet");
        // Backpacks and suitcases hold the personal mix; the surprise box joins them.
        check(CrateCategory.categoryForPath("sfz_dengshanbao") == CrateCategory.PERSONAL, "backpack");
        check(CrateCategory.categoryForPath("sfz_xlx_1") == CrateCategory.PERSONAL, "suitcase");
        check(CrateCategory.categoryForPath("sfz_caidanxiang") == CrateCategory.PERSONAL, "surprise box");
        // Generic fallback for wooden/cardboard boxes and unknown ids.
        check(CrateCategory.categoryForPath("sfz_muxiang") == CrateCategory.GENERIC, "wooden crate is generic");
        check(CrateCategory.categoryForPath("sfz_zhixiang") == CrateCategory.GENERIC, "cardboard is generic");
        check(CrateCategory.categoryForPath("unknown_block_xyz") == CrateCategory.GENERIC, "unknown is generic");
        check(CrateCategory.categoryForPath(null) == CrateCategory.GENERIC, "null is generic");
        check(CrateCategory.categoryForPath("") == CrateCategory.GENERIC, "blank is generic");
        // Full-id resolution keeps the namespace-agnostic behaviour.
        check(CrateCategory.categoryForId("zcraft_decorations:sfz_yiliaoxiangzi") == CrateCategory.MEDICAL,
                "full medical id");
        check(CrateCategory.categoryForId("zcraft_decorations:sfz_csdanyaoxiang") == CrateCategory.AMMO,
                "full ammo id");
        check(CrateCategory.categoryForId("minecraft:chest") == CrateCategory.GENERIC, "vanilla chest generic");
        check(CrateCategory.categoryForId(null) == CrateCategory.GENERIC, "null id generic");
        // Every non-generic category owns at least one block path.
        for (CrateCategory category : CrateCategory.values()) {
            if (category == CrateCategory.GENERIC) {
                check(CrateCategory.pathsFor(category).isEmpty(), "generic owns no paths");
            } else {
                check(!CrateCategory.pathsFor(category).isEmpty(), category + " owns paths");
            }
        }
        // No block path belongs to two categories at once.
        Set<String> seen = new HashSet<>();
        for (CrateCategory category : CrateCategory.values()) {
            for (String path : CrateCategory.pathsFor(category)) {
                check(seen.add(path), "duplicate mapping for " + path);
            }
        }
        check(!CrateCategory.mappedPaths().isEmpty(), "mapped paths are not empty");
        // Granit dungeon pass drop rates by location and crate category.
        check(RaidCrateLoot.granitDungeonPassChance(com.raidpack.pda.QuestLocation.AGROPROM, CrateCategory.SAFE) == 0.005D,
                "Agroprom safe Granit pass chance is 0.5%");
        check(RaidCrateLoot.granitDungeonPassChance(com.raidpack.pda.QuestLocation.AGROPROM, CrateCategory.ARCHIVE) == 0.005D,
                "Agroprom archive Granit pass chance is 0.5%");
        check(RaidCrateLoot.granitDungeonPassChance(com.raidpack.pda.QuestLocation.SVALKA, CrateCategory.SAFE) == 0.015D,
                "Svalka safe Granit pass chance is 1.5%");
        check(RaidCrateLoot.granitDungeonPassChance(com.raidpack.pda.QuestLocation.SVALKA, CrateCategory.ARCHIVE) == 0.015D,
                "Svalka archive Granit pass chance is 1.5%");
        check(RaidCrateLoot.granitDungeonPassChance(com.raidpack.pda.QuestLocation.SVALKA, CrateCategory.WEAPON) == 0.0D,
                "Non-safe/archive crates do not roll Granit pass");
        System.out.println("CrateCategoryTest OK: " + CrateCategory.mappedPaths().size() + " mapped paths");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
