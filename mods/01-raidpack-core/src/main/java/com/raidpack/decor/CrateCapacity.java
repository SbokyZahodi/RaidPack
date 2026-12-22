package com.raidpack.decor;

import com.raidpack.inventory.LootGridLayout;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashMap;
import java.util.Map;

/** Capacity is keyed by the complete registry ID; unrelated mods keep the default. */
public final class CrateCapacity {
    private static final Map<String, Integer> CAPACITIES = capacities();
    private CrateCapacity() {}
    private static Map<String, Integer> capacities() {
        Map<String, Integer> map = new HashMap<>();
        add(map, 18, "sfz_mutouxiangzi", "sfz_yiliaoxiangzi", "sfz_csdanyaoxiang", "sfz_caidanxiang", "sfz_zhixiang", "sfz_gongjuxiang", "sfz_peijianxiang", "sfz_xlx_1", "sfz_xlx_2", "sfz_xlx_3", "sfz_xlx_4", "sfz_xlx_5");
        add(map, 24, "sfz_wenjiangui");
        add(map, LootGridLayout.DEFAULT_CAPACITY, "sfz_cangkuxiangzi", "sfz_wuqimuxiang", "sfz_wqx_11", "sfz_lvsewuqixiang");
        add(map, 36, "sfz_baoxiangui", "sfz_daxinggongjuxiang", "sfz_duidiepeijianxiang", "sfz_zhixiangdui");
        map.put("raidpack:granit_gold_safe", 36);
        map.put("raidpack:hideout_med_cabinet", 108);
        map.put("raidpack:hideout_ammo_box", 120);
        map.put("raidpack:hideout_junk_box", 132);
        map.put("raidpack:hideout_vault_safe", LootGridLayout.MAX_CAPACITY);
        add(map, 42, "sfz_duidiewuqimuxiang", "sfz_daxingwuqixiang", "sfz_zmdaguizi");
        add(map, 48, "sfz_wuqibaoxianxiang", "sfz_kongshipingui", "sfz_kong_ju_zi");
        add(map, 54, "sfz_qiangguizi", "sfz_shipingui", "sfz_ju_zi", "sfz_mu_yi_ju_guan", "tie_gui_2");
        add(map, 60, "sfz_daxingshipingui");
        add(map, 66, "sfz_bingxiang");
        add(map, 72, "sfz_lengdongcang");
        return Map.copyOf(map);
    }
    private static void add(Map<String, Integer> map, int capacity, String... ids) {
        for (String id : ids) map.put("zcraft_decorations:" + id, capacity);
    }
    /** Zero distinguishes an unknown ID from an explicitly configured default-sized crate. */
    public static int configured(String id) {
        return id == null ? 0 : CAPACITIES.getOrDefault(id, 0);
    }
    public static int forId(String id) {
        int capacity = configured(id);
        return capacity == 0 ? LootGridLayout.DEFAULT_CAPACITY : capacity;
    }
    public static int forBlock(Block block) {
        ResourceLocation id = block == null ? null : ForgeRegistries.BLOCKS.getKey(block);
        return forId(id == null ? null : id.toString());
    }
    public static int price(int capacity) {
        return switch (capacity) {
            case 18 -> 1500; case 24 -> 2250; case LootGridLayout.DEFAULT_CAPACITY -> 3000; case 36 -> 3750;
            case 42 -> 4500; case 48 -> 5500; case 54 -> 6500; case 60 -> 7750;
            case 66 -> 9500; case 72 -> 12000;
            default -> throw new IllegalArgumentException("Unsupported storage capacity: " + capacity);
        };
    }
}
