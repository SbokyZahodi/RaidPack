package com.raidpack;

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
     * medicine boxes, suitcases, cardboard boxes, hiking/backpacks, and the
     * shelter containers (fridge, food cabinets, cupboards, document cabinet).
     */
    private static final List<String> DEFAULT_DECOR_CRATE_BLOCKS = List.of(
            "sfz_baoxiangui", "sfz_baoxianxiang", "sfz_wuqibaoxianxiang",
            "sfz_cangkuxiangzi", "sfz_csdanyaoxiang", "sfz_csfanbuxiang", "sfz_csmuxiang",
            "sfz_mutouxiangzi", "sfz_muxiang", "sfz_wuqimuxiang",
            "sfz_daxinggongjuxiang", "sfz_gongjuxiang",
            "sfz_duidiepeijianxiang", "sfz_duidiewuqimuxiang", "sfz_peijianxiang",
            "sfz_daxingwuqixiang", "sfz_lvsewuqixiang", "sfz_wqx_11",
            "sfz_dengshanbao", "sfz_dengshanbao_2",
            "sfz_heisebeibao", "sfz_heisebeibao_2", "sfz_lvsebeibao",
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
            "yao_xiang_1", "yao_xiang_2", "yao_xiang_3", "yao_xiang_4", "yao_xiang_6",
            // Shelter containers added later: fridge, food cabinets, cupboards and
            // the document cabinet. See RaidCrateLoot.ALWAYS_LOOT_CRATES so old
            // config files pick them up without being overwritten.
            "sfz_bingxiang", "sfz_lengdongcang",
            "sfz_shipingui", "sfz_daxingshipingui", "sfz_kongshipingui",
            "sfz_ju_zi", "sfz_kong_ju_zi", "sfz_mu_yi_ju_guan",
            "sfz_wenjiangui", "sfz_caidanxiang", "tie_gui_2");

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
            .comment("Blocks that open a 30-slot loot inventory when right-clicked.",
                    "Entries without a namespace are treated as zcraft_decorations blocks.")
            .defineListAllowEmpty("decorCrateBlocks", DEFAULT_DECOR_CRATE_BLOCKS, Config::validateBlockName);

    private static final ForgeConfigSpec.BooleanValue BLOWOUT_ENABLED = BUILDER
            .comment("Global blowout (emission) timer. Manual /raidpack blowout commands work regardless.")
            .define("blowoutEnabled", true);

    private static final ForgeConfigSpec.IntValue BLOWOUT_INTERVAL_MIN_SEC = BUILDER
            .comment("Minimum calm time between blowouts, in seconds.")
            .defineInRange("blowoutIntervalMinSec", 1080, 60, 86400);

    private static final ForgeConfigSpec.IntValue BLOWOUT_INTERVAL_MAX_SEC = BUILDER
            .comment("Maximum calm time between blowouts, in seconds.")
            .defineInRange("blowoutIntervalMaxSec", 1800, 60, 86400);

    private static final ForgeConfigSpec.IntValue BLOWOUT_WARNING_SEC = BUILDER
            .comment("Warning duration in seconds, capped at 120. Low radiation starts halfway through the warning.")
            .defineInRange("blowoutWarningSec", 120, 10, 600);

    private static final ForgeConfigSpec.IntValue BLOWOUT_STRIKE_SEC = BUILDER
            .comment("Strike duration, in seconds. Outside shelter radiation builds up fast; a roof stops it.")
            .defineInRange("blowoutStrikeSec", 60, 10, 600);

    private static final ForgeConfigSpec.IntValue BLOWOUT_FADING_SEC = BUILDER
            .comment("Aftermath calm before the next countdown, in seconds.")
            .defineInRange("blowoutFadingSec", 15, 5, 300);

    private static final ForgeConfigSpec.IntValue BLOWOUT_FERTILE_SEC = BUILDER
            .comment("Fertile window after the strike when anomalies can surface artefacts, in seconds.")
            .defineInRange("blowoutFertileSec", 600, 60, 3600);

    private static final ForgeConfigSpec.BooleanValue ZONE_WEATHER_ENABLED = BUILDER
            .comment("Zone atmosphere director: slow cycles of overcast, mist, drizzle and rain.",
                    "Commands /raidpack weather always work.")
            .define("zoneWeatherEnabled", true);

    private static final ForgeConfigSpec.DoubleValue ARTEFACT_INITIAL_CHANCE = BUILDER
            .comment("Starter roll per anomaly field right after the strike (0-1).")
            .defineInRange("artefactInitialChance", 0.10D, 0.0D, 1.0D);

    private static final ForgeConfigSpec.IntValue ARTEFACT_RETICK_SEC = BUILDER
            .comment("Cadence of repeat rolls inside the fertile window, in seconds.")
            .defineInRange("artefactRetickSec", 120, 20, 3600);

    private static final ForgeConfigSpec.DoubleValue ARTEFACT_RETICK_BASE_CHANCE = BUILDER
            .comment("Repeat-roll base per field before the linear decay (0-1).")
            .defineInRange("artefactRetickBaseChance", 0.025D, 0.0D, 1.0D);

    private static final ForgeConfigSpec.IntValue ARTEFACT_MAX_PER_BLOWOUT = BUILDER
            .comment("Server-wide cap of artefacts surfaced per blowout.")
            .defineInRange("artefactMaxPerBlowout", 10, 1, 200);

    private static final ForgeConfigSpec.IntValue ARTEFACT_LIFETIME_SEC = BUILDER
            .comment("Ground lifetime of a surfaced artefact before it decays, in seconds.")
            .defineInRange("artefactLifetimeSec", 1800, 60, 86400);

    private static final ForgeConfigSpec.BooleanValue NATURAL_REGENERATION_ENABLED = BUILDER
            .comment("Keep vanilla health regeneration from hunger.",
                    "When false the naturalRegeneration gamerule is forced off at every server start.",
                    "Medical module healing (medkits, stimulants) is not affected.")
            .define("naturalRegenerationEnabled", false);

    private static final ForgeConfigSpec.DoubleValue HUNGER_EXHAUSTION_FACTOR = BUILDER
            .comment("Multiplier applied to hunger exhaustion gains.", 
                    "1.0 = vanilla pace, 0.35 = hunger lasts roughly three times longer.")
            .defineInRange("hungerExhaustionFactor", 0.35D, 0.0D, 1.0D);

    static final ForgeConfigSpec SPEC = BUILDER.build();

    public static boolean logDirtBlock;
    public static int magicNumber;
    public static String magicNumberIntroduction;
    public static Set<Item> items;
    /** Normalized full block ids ("namespace:path") that act as loot crates. */
    public static Set<String> decorCrateBlocks;
    /** Global blowout timer switch (commands always work). */
    public static boolean blowoutEnabled;
    public static int blowoutIntervalMinSec;
    public static int blowoutIntervalMaxSec;
    public static int blowoutWarningSec;
    public static int blowoutStrikeSec;
    public static int blowoutFadingSec;
    public static int blowoutFertileSec;
    /** Zone atmosphere weather director switch (commands always work). */
    public static boolean zoneWeatherEnabled;
    public static double artefactInitialChance;
    public static int artefactRetickSec;
    public static double artefactRetickBaseChance;
    public static int artefactMaxPerBlowout;
    public static int artefactLifetimeSec;
    /** Vanilla food-based health regeneration gate. */
    public static boolean naturalRegenerationEnabled;
    /** Multiplier for hunger exhaustion gains (1.0 = vanilla drain pace). */
    public static double hungerExhaustionFactor;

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

        blowoutEnabled = BLOWOUT_ENABLED.get();
        blowoutIntervalMinSec = Math.max(1, BLOWOUT_INTERVAL_MIN_SEC.get());
        blowoutIntervalMaxSec = Math.max(blowoutIntervalMinSec, BLOWOUT_INTERVAL_MAX_SEC.get());
        blowoutWarningSec = Math.max(1, BLOWOUT_WARNING_SEC.get());
        blowoutStrikeSec = Math.max(1, BLOWOUT_STRIKE_SEC.get());
        blowoutFadingSec = Math.max(1, BLOWOUT_FADING_SEC.get());
        blowoutFertileSec = Math.max(1, BLOWOUT_FERTILE_SEC.get());
        zoneWeatherEnabled = ZONE_WEATHER_ENABLED.get();
        artefactInitialChance = Math.min(1.0D, Math.max(0.0D, ARTEFACT_INITIAL_CHANCE.get()));
        artefactRetickSec = Math.max(1, ARTEFACT_RETICK_SEC.get());
        artefactRetickBaseChance = Math.min(1.0D, Math.max(0.0D, ARTEFACT_RETICK_BASE_CHANCE.get()));
        artefactMaxPerBlowout = Math.max(1, ARTEFACT_MAX_PER_BLOWOUT.get());
        artefactLifetimeSec = Math.max(1, ARTEFACT_LIFETIME_SEC.get());
        naturalRegenerationEnabled = NATURAL_REGENERATION_ENABLED.get();
        hungerExhaustionFactor = Math.min(1.0D, Math.max(0.0D, HUNGER_EXHAUSTION_FACTOR.get()));
    }
}
