package com.example.examplemod;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

// An example config class. This is not required, but it's a good idea to have one to keep your config organized.
// Demonstrates how to use Forge's config APIs
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public class Config
{
    /**
     * Zcraft Decorations blocks treated as loot crates by default: military
     * and wooden crates, ammo/weapon boxes, safes, toolboxes, supply and
     * medicine boxes, suitcases and cardboard boxes.
     */
    private static final List<String> DEFAULT_DECOR_CRATE_BLOCKS = List.of(
            "sfz_baoxiangui", "sfz_baoxianxiang", "sfz_wuqibaoxianxiang",
            "sfz_cangkuxiangzi", "sfz_csdanyaoxiang", "sfz_csfanbuxiang", "sfz_csmuxiang",
            "sfz_mutouxiangzi", "sfz_muxiang", "sfz_wuqimuxiang",
            "sfz_daxinggongjuxiang", "sfz_gongjuxiang",
            "sfz_duidiepeijianxiang", "sfz_duidiewuqimuxiang", "sfz_peijianxiang",
            "sfz_daxingwuqixiang", "sfz_lvsewuqixiang", "sfz_wqx_11",
            "sfz_zhixiang", "sfz_zhixiangdui", "sfz_yiliaoxiangzi",
            "sfz_xlx_1", "sfz_xlx_2", "sfz_xlx_3", "sfz_xlx_4", "sfz_xlx_5",
            "sfz_qiangguizi", "sfz_zm_xiang_zi_1", "sfz_zmxiangzi_2", "sfz_zmxiangzi_3",
            "sfz_zmxiangzi_4", "sfz_zmxiangzi_5", "sfz_zmxiangzi_6", "sfz_zmguizi", "sfz_zmdaguizi",
            "zhi_xiang_1", "zhi_xiang_2", "yi_yao_xiang", "yi_lao_xiang_1",
            "zi_liao_xiang_1", "xing_li_xiang_1", "xin_li_xiang_2",
            "wu_zi_xiang_1", "wu_zi_xiang_2", "wu_zi_xiang_3", "wu_zi_xiang_4", "wu_zi_xiang_5",
            "wu_zi_xiang_6", "wu_zi_xiang_7", "wu_zi_xiang_8", "wu_zi_xiang_9", "wu_zi_xiang_10",
            "wu_zi_xiang_11",
            "wu_liao_he_1", "wu_liao_he_2",
            "yao_xiang_1", "yao_xiang_2", "yao_xiang_3", "yao_xiang_4", "yao_xiang_6");

    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    private static final ForgeConfigSpec.BooleanValue LOG_DIRT_BLOCK = BUILDER
            .comment("Whether to log the dirt block on common setup")
            .define("logDirtBlock", true);

    private static final ForgeConfigSpec.IntValue MAGIC_NUMBER = BUILDER
            .comment("A magic number")
            .defineInRange("magicNumber", 42, 0, Integer.MAX_VALUE);

    public static final ForgeConfigSpec.ConfigValue<String> MAGIC_NUMBER_INTRODUCTION = BUILDER
            .comment("What you want the introduction message to be for the magic number")
            .define("magicNumberIntroduction", "The magic number is... ");

    // a list of strings that are treated as resource locations for items
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> ITEM_STRINGS = BUILDER
            .comment("A list of items to log on common setup.")
            .defineListAllowEmpty("items", List.of("minecraft:iron_ingot"), Config::validateItemName);

    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> DECOR_CRATE_BLOCKS = BUILDER
            .comment("Blocks that open a 27-slot loot inventory when right-clicked.",
                    "Entries without a namespace are treated as zcraft_decorations blocks.")
            .defineListAllowEmpty("decorCrateBlocks", DEFAULT_DECOR_CRATE_BLOCKS, Config::validateBlockName);

    static final ForgeConfigSpec SPEC = BUILDER.build();

    public static boolean logDirtBlock;
    public static int magicNumber;
    public static String magicNumberIntroduction;
    public static Set<Item> items;
    /** Normalized full block ids ("namespace:path") that act as loot crates. */
    public static Set<String> decorCrateBlocks;

    private static boolean validateItemName(final Object obj)
    {
        return obj instanceof final String itemName && ForgeRegistries.ITEMS.containsKey(new ResourceLocation(itemName));
    }

    // Only syntax is validated here: config loads before every registry entry is guaranteed to exist.
    private static boolean validateBlockName(final Object obj)
    {
        if (!(obj instanceof final String blockName) || blockName.isBlank())
            return false;
        return ResourceLocation.isValidResourceLocation(normalizeBlockName(blockName));
    }

    private static String normalizeBlockName(final String blockName)
    {
        return blockName.indexOf(':') < 0 ? "zcraft_decorations:" + blockName : blockName;
    }

    @SubscribeEvent
    static void onLoad(final ModConfigEvent event)
    {
        logDirtBlock = LOG_DIRT_BLOCK.get();
        magicNumber = MAGIC_NUMBER.get();
        magicNumberIntroduction = MAGIC_NUMBER_INTRODUCTION.get();

        // convert the list of strings into a set of items
        items = ITEM_STRINGS.get().stream()
                .map(itemName -> ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemName)))
                .collect(Collectors.toSet());

        decorCrateBlocks = DECOR_CRATE_BLOCKS.get().stream()
                .map(name -> normalizeBlockName((String) name))
                .collect(Collectors.toSet());
    }
}
