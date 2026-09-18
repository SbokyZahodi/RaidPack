package com.example.examplemod.compat.zcraft;

import com.example.examplemod.trade.ProjectYTradeCatalog.Sub;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Item ids sold by the trader for the optional ZCraft Decorations mod.
 *
 * <p>This class deliberately depends only on registry paths. ZCraft stays an
 * external mod and is not a compile-time dependency of Project Y; the trade
 * catalog resolves these paths through Forge's item registry and hides an
 * offer when the corresponding block is not installed.</p>
 */
public final class ZcraftFurnitureCatalog {
    public record Entry(String path, Sub sub, int price, int minReputation) {
        public String offerId() {
            return "zcraft_furniture_" + path;
        }
    }

    private static final List<Entry> ENTRIES = buildEntries();

    private ZcraftFurnitureCatalog() {
    }

    public static List<Entry> entries() {
        return ENTRIES;
    }

    private static List<Entry> buildEntries() {
        List<Entry> entries = new ArrayList<>();

        // Storage: crates, cabinets, safes and shelves for a personal stash.
        add(entries, Sub.FURNITURE_STORAGE, 600,
                "box_2", "cardbox_1", "cardbox_2", "cardbox_3", "cardbox_4",
                "cardbox_5", "cardboxbig", "sfz_zhixiang", "sfz_zhixiangdui");
        add(entries, Sub.FURNITURE_STORAGE, 900,
                "woodcarate_1", "sfz_muxiang", "sfz_mutouxiangzi", "sfz_cangkuxiangzi");
        add(entries, Sub.FURNITURE_STORAGE, 1_200,
                "sfz_zm_xiang_zi_1", "sfz_zmxiangzi_2", "sfz_zmxiangzi_3",
                "sfz_zmxiangzi_4", "sfz_zmxiangzi_5", "sfz_zmxiangzi_6");
        add(entries, Sub.FURNITURE_STORAGE, 2_500,
                "sfz_wuqimuxiang", "weaponboxbig_1", "weaponboxbig_2", "weaponboxbig_3",
                "weaponboxbig_4", "weaponboxbig_5", "weaponboxbig_6");
        add(entries, Sub.FURNITURE_STORAGE, 4_000,
                "sfz_qiangguizi", "sfz_zmguizi", "sfz_zmdaguizi", "sfz_wenjiangui",
                "sfz_xiaowenjiangui", "wardrobe_2", "oldwardrobe_1");
        add(entries, Sub.FURNITURE_STORAGE, 1_800,
                "warehouse_shelves", "warehouseshelves_1", "warehouseshelves_2",
                "warehouseshelves_3", "warehouseshelves_4", "full_warehouse_shelves",
                "fullshelves", "shelves");

        // Living space: beds, tables, chairs and small household details.
        add(entries, Sub.FURNITURE_LIVING, 2_000,
                "bunk_bed", "junkbed", "scavbed", "sleepingbag", "sfz_mubanchuang",
                "sfz_mubanchuang_2", "sfz_tiejiachuang", "sfz_tiejiachuang_2",
                "sfz_xuejibed");
        add(entries, Sub.FURNITURE_LIVING, 700,
                "folding_chair_1", "folding_chair_2", "stackedchairs_1", "stackedchairs_2",
                "stackedchairs_3", "sfz_publicseats", "sfz_publicseats_1", "sfz_yingerdengzi");
        add(entries, Sub.FURNITURE_LIVING, 1_200,
                "folding_table", "sfz_zhuozi", "sfz_zhuozi_2", "sfz_zhuozi_3",
                "sfz_zhuozi_4", "sfz_zhuozi_5", "sfz_lansezhuozi", "sfz_zmzhuozi");
        add(entries, Sub.FURNITURE_LIVING, 600,
                "coathanger_1", "coathanger_2", "coathanger_3", "coathanger_4",
                "coathanger_5", "clock", "showcase_1");

        // Kitchen and pantry: a compact set for making the hideout feel lived in.
        add(entries, Sub.FURNITURE_KITCHEN, 2_500,
                "range_1", "range_2", "sfz_zaotai");
        add(entries, Sub.FURNITURE_KITCHEN, 1_800,
                "foodcabinet_1", "ful_ltallfoodcabint", "tallfoodcabint",
                "foodfrozer", "sfz_bingxiang", "sfz_shipingui", "sfz_kongshipingui");

        // Workshop and utility furniture: workstations, electronics and lamps.
        add(entries, Sub.FURNITURE_WORKSHOP, 2_000,
                "toolbox_1", "toolcart_1", "sfz_lantugongjutai");
        add(entries, Sub.FURNITURE_WORKSHOP, 2_800,
                "controlltable_1", "controlltable_2", "controlltable_3", "controlltable_4",
                "controlltable_5", "controlltable_6", "controlltable_7", "controlltable_8");
        add(entries, Sub.FURNITURE_WORKSHOP, 1_500,
                "electric_box_1", "electric_box_2", "alternator", "mainframe_box_1",
                "mainframe_box_2", "monitor_1", "monitor_2", "monitor_3", "monitor_4",
                "old_monitor_1", "old_monitor_2", "old_monitor_3", "old_monitor_4");
        add(entries, Sub.FURNITURE_WORKSHOP, 900,
                "heater_1", "heater_2", "heating_1", "heating_2", "operatinglamp",
                "sterilizinglamp_1", "sterilizinglamp_2", "sterilizinglamproof");

        // Bathroom and washroom fixtures.
        add(entries, Sub.FURNITURE_BATHROOM, 1_100,
                "toilet_1", "toilet_2", "urinal", "washbasin", "washbasinalt", "sfz_xishouchi");
        add(entries, Sub.FURNITURE_BATHROOM, 1_600,
                "showerblock_1", "showerblock_2", "showerblock_3", "showerblock_4");

        // Base dressing: windows, curtains, partitions, fences and tents.
        add(entries, Sub.FURNITURE_BASE, 1_000,
                "window_1", "window_2", "curtain_1", "curtain_2", "curtain_3",
                "curtain_4", "curtain_5", "curtain_6", "curtain_7", "curtain_8",
                "curtain_9", "curtaineddoor", "doorseal");
        add(entries, Sub.FURNITURE_BASE, 1_200,
                "woodenfence_1", "woodenfence_2", "woodenfence_3", "woodenfence_4",
                "woodenfence_5", "woodenfence_6", "barrierwood", "camouflagenet");
        add(entries, Sub.FURNITURE_BASE, 2_200,
                "campnice_1", "campnice_2", "campnice_3", "campnice_4", "campnice_5",
                "sfz_militarytent", "sfz_zhangp", "sfz_zhangp_2", "sfz_micaizhangpeng");

        return Collections.unmodifiableList(entries);
    }

    private static void add(List<Entry> entries, Sub sub, int price, String... paths) {
        for (String path : paths) {
            entries.add(new Entry(path, sub, price, 0));
        }
    }
}
