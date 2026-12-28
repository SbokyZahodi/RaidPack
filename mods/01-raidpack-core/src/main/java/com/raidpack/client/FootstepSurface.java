package com.raidpack.client;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure surface classification and playback-dynamics model for Project Y footsteps.
 *
 * <p>Maps Minecraft block IDs using the real visual materials of {@code STALKER_X256_PACK}
 * (where concrete, Soviet tile, rusted sheet metal, drainage grates, asphalt and glass blocks
 * occupy vanilla wool/terracotta/snow/obsidian/ore block IDs) with a clean fallback to vanilla
 * block step sound paths for modded blocks.</p>
 */
public enum FootstepSurface {
    GRASS("grass"),
    DIRT("dirt"),
    GRAVEL("gravel"),
    ASPHALT("asphalt"),
    CONCRETE("concrete"),
    TILE("tile"),
    WOOD("wood"),
    METAL_SHEET("metal_sheet"),
    METAL_GRATE("metal_grate"),
    LEAVES("leaves"),
    SAND("sand"),
    MUD("mud"),
    GLASS("glass");

    private final String id;
    private final String eventPath;

    FootstepSurface(String id) {
        this.id = id;
        this.eventPath = "footstep." + id + ".step";
    }

    public String id() {
        return id;
    }

    /** SoundEvent path under {@code raidpack:} (ends in {@code .step} so {@code RainFoleyClient} layers wet spray). */
    public String eventPath() {
        return eventPath;
    }

    public record StepParams(float volume, float pitch) {
    }

    private static final Set<String> METAL_GRATE_BLOCKS = Set.of(
            "minecraft:orange_concrete",          // STALKER_X256 rusted open floor grating
            "minecraft:black_glazed_terracotta",  // Granit dark industrial drainage grate
            "minecraft:lime_terracotta",          // Granit industrial floor channel grating
            "minecraft:iron_bars",
            "minecraft:iron_trapdoor",
            "minecraft:chain",
            "minecraft:heavy_weighted_pressure_plate",
            "minecraft:light_weighted_pressure_plate"
    );

    private static final Set<String> METAL_SHEET_BLOCKS = Set.of(
            "minecraft:iron_block",
            "minecraft:cyan_terracotta",          // STALKER_X256 dirty sheet steel
            "minecraft:redstone_ore",             // STALKER_X256 riveted steel sheets
            "minecraft:deepslate_redstone_ore",
            "minecraft:black_concrete",           // STALKER_X256 dark riveted steel plate
            "minecraft:nether_bricks",            // STALKER_X256 dark rusted steel plate
            "minecraft:nether_brick_stairs",
            "minecraft:nether_brick_slab",
            "minecraft:terracotta",               // STALKER_X256 dark rusted steel plate
            "minecraft:blue_wool",                // STALKER_X256 rusted sheet metal
            "minecraft:brown_wool",               // STALKER_X256 heavy rust steel
            "minecraft:cyan_wool",                // STALKER_X256 peeled paint on metal
            "minecraft:green_terracotta",         // STALKER_X256 military profiled metal panel
            "minecraft:gray_terracotta",          // STALKER_X256 ribbed metal panel
            "minecraft:cyan_concrete",            // STALKER_X256 corrugated sheet metal
            "minecraft:bone_block",               // STALKER_X256 rusted corrugated sheet
            "minecraft:emerald_ore",              // STALKER_X256 hazard-striped steel threshold
            "minecraft:iron_door",
            "minecraft:anvil",
            "minecraft:chipped_anvil",
            "minecraft:damaged_anvil",
            "minecraft:hopper",
            "minecraft:cauldron",
            "minecraft:blast_furnace",
            "minecraft:smithing_table",
            "minecraft:furnace",
            "minecraft:dispenser",
            "minecraft:dropper",
            "minecraft:beacon",
            "minecraft:hay_block",                // STALKER_X256 Soviet radio/instrument cabinet
            "minecraft:orange_glazed_terracotta",
            "minecraft:light_gray_glazed_terracotta",
            "minecraft:white_glazed_terracotta",
            "minecraft:rail",
            "minecraft:powered_rail",
            "minecraft:detector_rail",
            "minecraft:activator_rail",
            "raidpack:bunker_cable",
            "raidpack:granit_bulkhead",
            "raidpack:granit_vault_door",
            "raidpack:granit_gold_safe",
            "raidpack:psy_emitter"
    );

    private static final Set<String> TILE_BLOCKS = Set.of(
            "minecraft:purpur_block",             // STALKER_X256 Soviet octagonal floor tile
            "minecraft:purpur_pillar",            // STALKER_X256 chipped Soviet floor tile
            "minecraft:purpur_stairs",
            "minecraft:purpur_slab",
            "minecraft:pink_glazed_terracotta",   // STALKER_X256 beige square corridor tile
            "minecraft:brown_glazed_terracotta",  // STALKER_X256 brown square floor tile
            "minecraft:lime_glazed_terracotta",   // STALKER_X256 light floor tile
            "minecraft:gray_glazed_terracotta",
            "minecraft:end_stone",                // STALKER_X256 white lab/canteen floor tile
            "minecraft:end_stone_bricks",
            "minecraft:end_stone_brick_stairs",
            "minecraft:end_stone_brick_slab",
            "minecraft:prismarine",
            "minecraft:prismarine_bricks",        // STALKER_X256 Soviet turquoise ceramic tile
            "minecraft:dark_prismarine",
            "minecraft:purple_terracotta",        // STALKER_X256 large ceramic tile
            "minecraft:packed_ice",
            "minecraft:blue_ice",
            "minecraft:ice"
    );

    private static final Set<String> ASPHALT_ALWAYS_BLOCKS = Set.of(
            "minecraft:snow",                     // STALKER_X256 dark gray asphalt
            "minecraft:snow_block",               // STALKER_X256 dark gray asphalt
            "minecraft:obsidian",                 // STALKER_X256 charcoal asphalt / dark curb
            "minecraft:crying_obsidian",
            "minecraft:gray_concrete",
            "minecraft:light_gray_concrete",
            "minecraft:cobblestone",              // STALKER_X256 heavily cracked asphalt/concrete
            "minecraft:mossy_cobblestone",
            "minecraft:cobblestone_stairs",
            "minecraft:cobblestone_slab",
            "minecraft:mossy_cobblestone_stairs",
            "minecraft:mossy_cobblestone_slab"
    );

    private static final Set<String> ROAD_OR_CONCRETE_BLOCKS = Set.of(
            "minecraft:stone",
            "minecraft:andesite",
            "minecraft:andesite_stairs",
            "minecraft:andesite_slab"
    );

    private static final Set<String> CONCRETE_BLOCKS = Set.of(
            "minecraft:smooth_stone",
            "minecraft:smooth_stone_slab",
            "minecraft:stone_bricks",
            "minecraft:chiseled_stone_bricks",
            "minecraft:cracked_stone_bricks",
            "minecraft:mossy_stone_bricks",
            "minecraft:stone_brick_stairs",
            "minecraft:stone_brick_slab",
            "minecraft:stone_stairs",
            "minecraft:stone_slab",
            "minecraft:clay",                     // STALKER_X256 damp stained concrete floor
            "minecraft:netherrack",               // STALKER_X256 damp stained concrete floor
            "minecraft:quartz_block",
            "minecraft:chiseled_quartz_block",
            "minecraft:quartz_pillar",
            "minecraft:smooth_quartz",
            "minecraft:quartz_stairs",
            "minecraft:quartz_slab",
            "minecraft:diorite",
            "minecraft:polished_diorite",
            "minecraft:granite",
            "minecraft:polished_granite",
            "minecraft:polished_andesite",
            "minecraft:bricks",
            "minecraft:brick_stairs",
            "minecraft:brick_slab",
            "minecraft:red_nether_bricks",
            "minecraft:gray_wool",                // STALKER_X256 concrete panels
            "minecraft:magenta_wool",             // STALKER_X256 dark concrete panels
            "minecraft:green_wool",               // STALKER_X256 Soviet painted plaster
            "minecraft:lime_wool",
            "minecraft:light_blue_wool",
            "minecraft:brown_terracotta",         // STALKER_X256 PO-2 concrete slab
            "minecraft:black_terracotta",
            "minecraft:light_blue_terracotta",
            "minecraft:yellow_terracotta",
            "minecraft:white_concrete",
            "minecraft:yellow_concrete",
            "minecraft:purple_glazed_terracotta",
            "minecraft:coal_ore",
            "minecraft:gold_ore",
            "minecraft:redstone_block",
            "minecraft:bedrock"
    );

    private static final Set<String> GRASS_BLOCKS = Set.of(
            "minecraft:grass_block",
            "minecraft:moss_block",
            "minecraft:moss_carpet",
            "minecraft:grass",
            "minecraft:tall_grass",
            "minecraft:fern",
            "minecraft:large_fern",
            "minecraft:azalea",
            "minecraft:flowering_azalea"
    );

    private static final Set<String> DIRT_BLOCKS = Set.of(
            "minecraft:dirt",
            "minecraft:coarse_dirt",
            "minecraft:dirt_path",
            "minecraft:podzol",
            "minecraft:rooted_dirt",
            "minecraft:farmland",
            "minecraft:mycelium",
            "minecraft:lapis_ore"                 // STALKER_X256 military tarp
    );

    private static final Set<String> GRAVEL_BLOCKS = Set.of(
            "minecraft:gravel"
    );

    private static final Set<String> SAND_BLOCKS = Set.of(
            "minecraft:sand",
            "minecraft:red_sand",
            "minecraft:sponge",                   // STALKER_X256 sandbags
            "minecraft:wet_sponge"
    );

    private static final Set<String> MUD_BLOCKS = Set.of(
            "minecraft:mud",
            "minecraft:muddy_mangrove_roots",
            "minecraft:soul_sand",
            "minecraft:soul_soil",
            "minecraft:packed_mud"
    );

    private static final Set<String> WOOD_EXACT_BLOCKS = Set.of(
            "minecraft:emerald_block",            // STALKER_X256 wooden military cargo crate
            "minecraft:crafting_table",
            "minecraft:bookshelf",
            "minecraft:barrel",
            "minecraft:chest",
            "minecraft:trapped_chest",
            "minecraft:composter",
            "minecraft:lectern",
            "minecraft:loom",
            "minecraft:jukebox",
            "minecraft:note_block",
            "minecraft:scaffolding"
    );

    private static final Map<String, FootstepSurface> VANILLA_SOUND_PREFIX = Map.ofEntries(
            Map.entry("block.grass.", GRASS),
            Map.entry("block.moss.", GRASS),
            Map.entry("block.moss_carpet.", GRASS),
            Map.entry("block.azalea.", GRASS),
            Map.entry("block.azalea_leaves.", LEAVES),
            Map.entry("block.cherry_leaves.", LEAVES),
            Map.entry("block.gravel.", DIRT),
            Map.entry("block.rooted_dirt.", DIRT),
            Map.entry("block.sand.", SAND),
            Map.entry("block.mud.", MUD),
            Map.entry("block.muddy_mangrove_roots.", MUD),
            Map.entry("block.soul_sand.", MUD),
            Map.entry("block.soul_soil.", MUD),
            Map.entry("block.wood.", WOOD),
            Map.entry("block.bamboo_wood.", WOOD),
            Map.entry("block.cherry_wood.", WOOD),
            Map.entry("block.nether_wood.", WOOD),
            Map.entry("block.scaffolding.", WOOD),
            Map.entry("block.metal.", METAL_SHEET),
            Map.entry("block.copper.", METAL_SHEET),
            Map.entry("block.anvil.", METAL_SHEET),
            Map.entry("block.netherite_block.", METAL_SHEET),
            Map.entry("block.lantern.", METAL_SHEET),
            Map.entry("block.chain.", METAL_GRATE),
            Map.entry("block.glass.", GLASS),
            Map.entry("block.snow.", ASPHALT),
            Map.entry("block.wool.", CONCRETE)
    );

    /**
     * Returns true when a {@code PlaySoundEvent} sound location is a vanilla/modded block
     * step or fall cue that should be routed through Project Y's surface audio.
     */
    public static boolean isInterceptableStepOrFall(String namespace, String path) {
        if (namespace == null || path == null || "raidpack".equals(namespace)) {
            return false;
        }
        if (!path.startsWith("block.")) {
            return false;
        }
        if (!(path.endsWith(".step") || path.endsWith(".fall"))) {
            return false;
        }
        // Keep ladder climbing rungs and vine rustles untouched (handled by LadderClimbClient).
        return !path.startsWith("block.ladder.") && !path.startsWith("block.vine.");
    }

    /**
     * Classifies a stepped block ID (after unwrapping FramedBlocks camo) into a Project Y surface.
     *
     * @param blockId                  registry ID such as {@code minecraft:pink_glazed_terracotta}, or null
     * @param outdoors                 true when the block has sky visibility (splits outdoor asphalt vs indoor concrete)
     * @param fallbackVanillaSoundPath original sound path such as {@code block.stone.step}, or null
     */
    public static FootstepSurface classifyBlockId(String blockId, boolean outdoors, String fallbackVanillaSoundPath) {
        if (blockId != null && !blockId.isEmpty()) {
            String id = blockId.toLowerCase(Locale.ROOT);
            if (METAL_GRATE_BLOCKS.contains(id)) return METAL_GRATE;
            if (METAL_SHEET_BLOCKS.contains(id) || id.startsWith("raidpack:storage_tank")) return METAL_SHEET;
            if (TILE_BLOCKS.contains(id)) return TILE;
            if (ASPHALT_ALWAYS_BLOCKS.contains(id)) return ASPHALT;
            if (ROAD_OR_CONCRETE_BLOCKS.contains(id)) return outdoors ? ASPHALT : CONCRETE;
            if (CONCRETE_BLOCKS.contains(id)) return CONCRETE;
            if (GRASS_BLOCKS.contains(id)) return GRASS;
            if (DIRT_BLOCKS.contains(id)) return DIRT;
            if (GRAVEL_BLOCKS.contains(id)) return GRAVEL;
            if (SAND_BLOCKS.contains(id)) return SAND;
            if (MUD_BLOCKS.contains(id)) return MUD;
            if (WOOD_EXACT_BLOCKS.contains(id)) return WOOD;
            if ("minecraft:purple_wool".equals(id)) return GLASS;

            int colon = id.indexOf(':');
            String path = colon >= 0 ? id.substring(colon + 1) : id;

            if (path.endsWith("_leaves")) return LEAVES;
            if (path.contains("glass") && !path.contains("spyglass")) return GLASS;
            if (path.endsWith("_concrete_powder")) return GRAVEL;
            if (path.contains("sandstone")) return SAND;
            if (path.contains("copper")) return METAL_SHEET;
            if (isWoodPath(path)) return WOOD;
            if (path.contains("deepslate") || path.contains("tuff") || path.contains("basalt")
                    || path.contains("blackstone") || path.contains("calcite")) {
                return CONCRETE;
            }
        }

        if (fallbackVanillaSoundPath != null && !fallbackVanillaSoundPath.isEmpty()) {
            String sp = fallbackVanillaSoundPath.toLowerCase(Locale.ROOT);
            for (Map.Entry<String, FootstepSurface> entry : VANILLA_SOUND_PREFIX.entrySet()) {
                if (sp.startsWith(entry.getKey())) {
                    return entry.getValue();
                }
            }
            if (sp.startsWith("block.stone.") || sp.startsWith("block.deepslate")
                    || sp.startsWith("block.tuff.") || sp.startsWith("block.basalt.")
                    || sp.startsWith("block.nether_bricks.") || sp.startsWith("block.netherrack.")) {
                return outdoors ? ASPHALT : CONCRETE;
            }
        }

        return outdoors ? ASPHALT : CONCRETE;
    }

    private static boolean isWoodPath(String path) {
        if (path.endsWith("_planks") || path.endsWith("_log") || path.endsWith("_wood")
                || path.endsWith("_hyphae") || path.endsWith("_stem")
                || path.endsWith("_fence") || path.endsWith("_fence_gate")) {
            return true;
        }
        if ((path.endsWith("_door") || path.endsWith("_trapdoor") || path.endsWith("_stairs")
                || path.endsWith("_slab") || path.endsWith("_pressure_plate"))
                && !path.startsWith("iron_") && !path.startsWith("stone_") && !path.startsWith("cobblestone_")
                && !path.startsWith("brick_") && !path.startsWith("quartz_") && !path.startsWith("purpur_")
                && !path.startsWith("prismarine_") && !path.startsWith("sandstone_") && !path.startsWith("nether_brick_")
                && !path.startsWith("deepslate_") && !path.startsWith("blackstone_") && !path.startsWith("polished_")
                && !path.startsWith("smooth_") && !path.startsWith("cut_") && !path.startsWith("copper_")
                && !path.startsWith("waxed_") && !path.startsWith("oxidized_") && !path.startsWith("weathered_")
                && !path.startsWith("exposed_") && !path.startsWith("andesite_") && !path.startsWith("diorite_")
                && !path.startsWith("granite_") && !path.startsWith("end_stone_") && !path.startsWith("mud_brick_")
                && !path.startsWith("mossy_") && !path.startsWith("red_")) {
            return path.startsWith("oak_") || path.startsWith("spruce_") || path.startsWith("birch_")
                    || path.startsWith("jungle_") || path.startsWith("acacia_") || path.startsWith("dark_oak_")
                    || path.startsWith("mangrove_") || path.startsWith("cherry_") || path.startsWith("bamboo_")
                    || path.startsWith("crimson_") || path.startsWith("warped_");
        }
        return false;
    }

    /**
     * Computes realistic playback volume and gentle natural pitch variation.
     * Real foley recordings lose believability when pitch-shifted hard, so spread stays within +/-5%.
     */
    public static StepParams computeParams(
            boolean isFall,
            boolean isLocalPlayer,
            boolean sprinting,
            boolean crouching,
            float originalVolume,
            float random01) {
        float r = Math.max(0.0F, Math.min(1.0F, random01));
        if (isFall) {
            float vol = isLocalPlayer
                    ? clamp(originalVolume * 0.85F, 0.30F, 0.65F)
                    : clamp(originalVolume * 0.78F, 0.24F, 0.58F);
            float pitch = 0.83F + r * 0.08F;
            return new StepParams(vol, pitch);
        }
        if (isLocalPlayer) {
            if (crouching) {
                return new StepParams(0.11F, 0.94F + r * 0.05F);
            }
            if (sprinting) {
                return new StepParams(0.28F, 1.01F + r * 0.06F);
            }
            return new StepParams(0.20F, 0.96F + r * 0.08F);
        }
        float vol = clamp(originalVolume * 1.35F, 0.14F, 0.44F);
        float pitch = 0.95F + r * 0.10F;
        return new StepParams(vol, pitch);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
