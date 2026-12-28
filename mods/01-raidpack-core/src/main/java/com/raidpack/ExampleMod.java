package com.raidpack;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.RegisterEvent;
import net.minecraftforge.registries.RegistryObject;
import net.minecraftforge.registries.MissingMappingsEvent;
import org.slf4j.Logger;
import com.raidpack.ai.LootBackpackEntity;
import com.raidpack.region.ZoneWandItem;
import com.raidpack.network.ModNetworking;
import com.raidpack.content.LegacyArmorContent;
import com.raidpack.content.TradeLootContent;
import com.raidpack.content.ArtefactContent;
import com.raidpack.content.food.EnergyDrinkContent;
import com.raidpack.content.food.FoodSounds;
import com.raidpack.medical.MedicalContent;

import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

// The value here should match an entry in the META-INF/mods.toml file
@Mod(ExampleMod.MODID)
public class ExampleMod
{
    // Define mod id in a common place for everything to reference
    public static final String MODID = "raidpack";
    /**
     * Namespace used before the mod was renamed to RaidPack. Registry snapshots,
     * block entity NBT and other world data written by older versions carry it.
     */
    public static final String LEGACY_MODID = "examplemod";
    private static final Set<String> REMOVED_FOODS = Set.of(
            "example_item", "synthetic", "canned_corn", "chocolate", "protein_bar",
            "trail_breakfast", "hearty_stew", "mushroom_buckwheat", "berry_tea");
    private static final Set<String> REMOVED_ITEMS = Set.of(
            "cash_roubles");
    private static final Set<String> REMOVED_FOOD_SOUNDS = Set.of(
            "food_synthetic", "food_chocolate", "food_porridge", "food_tea",
            "synthetic_twist_one", "synthetic_twist_two", "synthetic_cap_lift", "synthetic_sip_one", "synthetic_sip_two",
            "item_pickup_flask", "item_pickup_cooked_meal", "item_pickup_tea");
    // Directly reference a slf4j logger
    public static final Logger LOGGER = LogUtils.getLogger();
    // Create a Deferred Register to hold Blocks which will all be registered under the "raidpack" namespace
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, MODID);
    // Create a Deferred Register to hold Items which will all be registered under the "raidpack" namespace
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, MODID);
    // Create a Deferred Register to hold CreativeModeTabs which will all be registered under the "raidpack" namespace
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);
    public static final DeferredRegister<MenuType<?>> MENU_TYPES = DeferredRegister.create(ForgeRegistries.MENU_TYPES, MODID);
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MODID);
    public static final DeferredRegister<net.minecraft.sounds.SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, MODID);
    public static final DeferredRegister<net.minecraft.core.particles.ParticleType<?>> PARTICLE_TYPES =
            DeferredRegister.create(ForgeRegistries.PARTICLE_TYPES, MODID);

    // Creates a new Block with the id "raidpack:example_block", combining the namespace and path
    public static final RegistryObject<Block> EXAMPLE_BLOCK = BLOCKS.register("example_block", () -> new Block(BlockBehaviour.Properties.of().mapColor(MapColor.STONE)));
    // Creates a new BlockItem with the id "raidpack:example_block", combining the namespace and path
    public static final RegistryObject<Item> EXAMPLE_BLOCK_ITEM = ITEMS.register("example_block", () -> new BlockItem(EXAMPLE_BLOCK.get(), new Item.Properties()));

    /** Creative-only authoring tool for defining server-side gameplay regions. */
    public static final RegistryObject<Item> ZONE_WAND = ITEMS.register("zone_wand", ZoneWandItem::new);

    /** Creative-only authoring tool for placing single anomalies in the world. */
    public static final RegistryObject<Item> ANOMALY_WAND =
            ITEMS.register("anomaly_wand", com.raidpack.anomalies.AnomalyWandItem::new);

    /** Item model used by the world loot-backpack renderer. */
    public static final RegistryObject<Item> LOOT_BACKPACK_ITEM = ITEMS.register(
            "loot_backpack", () -> new Item(new Item.Properties().stacksTo(1)));

    /** Quest-only PDA handed over by an informant and consumed at the base. */
    public static final RegistryObject<Item> QUEST_PDA = ITEMS.register(
            "quest_pda", () -> new Item(new Item.Properties().stacksTo(1)));

    /** Quest-only sealed artifact container looted from a dead stalker's body. */
    public static final RegistryObject<Item> ARTIFACT_CONTAINER = ITEMS.register(
            "artifact_container", () -> new Item(new Item.Properties().stacksTo(1)));

    /** Loot PDA carried by raid NPCs; a valuable extraction item. */
    public static final RegistryObject<Item> LOOT_PDA = ITEMS.register(
            "loot_pda", () -> new Item(new Item.Properties().stacksTo(1)));

    /** Recovered mercenary PDA with the customer's correspondence. */
    public static final RegistryObject<Item> VECTOR_PDA = ITEMS.register(
            "vector_pda", () -> new com.raidpack.item.VectorPdaItem(new Item.Properties().stacksTo(1)));

    /** Sealed army case looted only from a cleared hot zone vault on the Svalka. */
    public static final RegistryObject<Item> METAL_CASE = ITEMS.register(
            "metal_case", () -> new Item(new Item.Properties().stacksTo(1)));

    /** One-shot wax key that unseals the Granit special-storage door. */
    public static final RegistryObject<Item> GRANIT_VAULT_KEY = ITEMS.register(
            "granit_vault_key", () -> new Item(new Item.Properties().stacksTo(1)));

    /** One-shot blood-stained white magnetic pass required to enter the Granit dungeon instance. */
    public static final RegistryObject<Item> GRANIT_DUNGEON_PASS = ITEMS.register(
            "granit_dungeon_pass", () -> new Item(new Item.Properties().stacksTo(1)
                    .rarity(net.minecraft.world.item.Rarity.EPIC)));

    /** Automated emergency data carrier recovered from Level III of the Granit dungeon (250 000 RUB / future quests). */
    public static final RegistryObject<Item> GRANIT_INCIDENT_REPORT = ITEMS.register(
            "granit_incident_report", () -> new Item(new Item.Properties().stacksTo(1)
                    .rarity(net.minecraft.world.item.Rarity.EPIC)));

    /** One-shot North Trail Map required for each deployment to Tier 2 (Middle Belt / Svalka). */
    public static final RegistryObject<Item> TIER2_PASS = ITEMS.register(
            "tier2_pass", () -> new Item(new Item.Properties().stacksTo(1)
                    .rarity(net.minecraft.world.item.Rarity.RARE)));

    /** One-shot key for the locked storage room inside Forest Bunker B-12. */
    public static final RegistryObject<Item> BUNKER_B12_KEY = ITEMS.register(
            "bunker_b12_key", () -> new Item(new Item.Properties().stacksTo(1)
                    .rarity(net.minecraft.world.item.Rarity.RARE)));

    /** One-shot key for the locked archive / server room in the NII underground lab. */
    public static final RegistryObject<Item> NII_ARCHIVE_KEY = ITEMS.register(
            "nii_archive_key", () -> new Item(new Item.Properties().stacksTo(1)
                    .rarity(net.minecraft.world.item.Rarity.RARE)));

    /** One-shot keycard for the locked special laboratory block under NII Agroprom. */
    public static final RegistryObject<Item> NII_LAB_KEY = ITEMS.register(
            "nii_lab_key", () -> new Item(new Item.Properties().stacksTo(1)
                    .rarity(net.minecraft.world.item.Rarity.RARE)));

    /** One-shot key for the Depot Manager Office on Svalka (Tier 2). */
    public static final RegistryObject<Item> SVALKA_DEPOT_KEY = ITEMS.register(
            "svalka_depot_key", () -> new Item(new Item.Properties().stacksTo(1)
                    .rarity(net.minecraft.world.item.Rarity.RARE)));

    /** One-shot magnetic card for the North ATP Special Archive on Svalka (Tier 2). */
    public static final RegistryObject<Item> SVALKA_ATP_KEY = ITEMS.register(
            "svalka_atp_key", () -> new Item(new Item.Properties().stacksTo(1)
                    .rarity(net.minecraft.world.item.Rarity.RARE)));

    /** One-shot high-voltage key for the Underground Cable Vault under Substation RES (Tier 2). */
    public static final RegistryObject<Item> SVALKA_SUBSTATION_KEY = ITEMS.register(
            "svalka_substation_key", () -> new Item(new Item.Properties().stacksTo(1)
                    .rarity(net.minecraft.world.item.Rarity.RARE)));

    /** Detector click of the field dosimeter, played locally while irradiated. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> GEIGER_CLICK =
            SOUND_EVENTS.register("geiger_click", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "geiger_click")));

    public static final RegistryObject<net.minecraft.sounds.SoundEvent> CONTAMINATION_BIO =
            SOUND_EVENTS.register("contamination_bio", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "contamination_bio")));
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> CONTAMINATION_PSI =
            SOUND_EVENTS.register("contamination_psi", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "contamination_psi")));

    public static final RegistryObject<net.minecraft.sounds.SoundEvent> INFECTION_COUGH =
            SOUND_EVENTS.register("infection_cough", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "infection_cough")));
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> INFECTION_GROAN =
            SOUND_EVENTS.register("infection_groan", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "infection_groan")));

    /** Rustling cloth of rummaging through a container during the search sequence. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> LOOT_SEARCH =
            SOUND_EVENTS.register("loot_search", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "loot_search")));

    /** Wet cutting/slicing sound replacing the cloth rustle when skinning a mutant. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> LOOT_SKIN =
            SOUND_EVENTS.register("loot_skin", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "loot_skin")));

    /** Soft handling sound played as each found loot stack is revealed. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> LOOT_FOUND =
            SOUND_EVENTS.register("loot_found", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "loot_found")));

    /** Short sampled PDA cue used when a field notification arrives. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> NOTIFICATION_PING =
            SOUND_EVENTS.register("notification_ping", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "notification_ping")));

    public static final RegistryObject<net.minecraft.sounds.SoundEvent> NOTIFICATION_COMPLETE = uiSound("notification_complete");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> NOTIFICATION_ITEM = uiSound("notification_item");
    /** Short receiver-static burst played instead of the ping for radio messages. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> NOTIFICATION_RADIO = uiSound("notification_radio");
    /** Deep metallic resonance cue played when an achievement is unlocked. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> NOTIFICATION_ACHIEVEMENT = uiSound("notification_achievement");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_BACKPACK_OPEN = uiSound("ui_backpack_open");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_BACKPACK_CLOSE = uiSound("ui_backpack_close");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_ITEM_PICKUP = uiSound("ui_item_pickup");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_ITEM_PLACE = uiSound("ui_item_place");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_ITEM_DENY = uiSound("ui_item_deny");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_ITEM_DROP = uiSound("ui_item_drop");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_ARMOR_EQUIP = uiSound("ui_armor_equip");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_WEAPON_DRAW = uiSound("ui_weapon_draw");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_QUICKSLOT = uiSound("ui_quickslot");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_CLICK = uiSound("ui_click");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_SORT = uiSound("ui_sort");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_PDA_OPEN = uiSound("ui_pda_open");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_PDA_POWER_ON = uiSound("ui_pda_power_on");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_PDA_POWER_OFF = uiSound("ui_pda_power_off");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_PDA_CLOSE = uiSound("ui_pda_close");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_PDA_TAB = uiSound("ui_pda_tab");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_CONFIRM = uiSound("ui_confirm");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_COIN = uiSound("ui_coin");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_NVG_ON = uiSound("ui_nvg_on");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_NVG_OFF = uiSound("ui_nvg_off");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_HEADLAMP_ON = uiSound("ui_headlamp_on");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UI_HEADLAMP_OFF = uiSound("ui_headlamp_off");

    /** Phase audio from Audio Expansion; source paths and processing live in audio/blowout. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_CROWS = uiSound("blowout_crows");

    /** Rare sound-of-the-world layer: distant mutant roars (Audio Expansion). */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> ZONE_DISTANT_ROAR = uiSound("zone_distant_roar");

    /** Failing-vitals heartbeat at critical health, played on the belt channel. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> ZONE_HEARTBEAT = uiSound("zone_heartbeat");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_BEGIN = uiSound("blowout_begin");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_DISTANT = uiSound("blowout_distant");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_SIREN = uiSound("blowout_siren");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_WIND = uiSound("blowout_wind");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_IMPACT = uiSound("blowout_impact");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_OUTRO = uiSound("blowout_outro");
    /** Full emission roar, reserved for the damaging phase and its release. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_WAVE = uiSound("blowout_wave");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_STORM = uiSound("blowout_storm");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_SHELTER = uiSound("blowout_shelter");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_CRACK = uiSound("blowout_crack");
    /** Positional 3D mono lightning bolt cracks synced to visual strikes. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_BOLT = uiSound("blowout_bolt");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_BOLT_SHELTER = uiSound("blowout_bolt_shelter");

    /** Continuous pressure underneath the strike. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_RUMBLE =
            SOUND_EVENTS.register("blowout_rumble", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "blowout_rumble")));

    /** Spaced emission booms, without a second vanilla thunder layer. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_STRIKE =
            SOUND_EVENTS.register("blowout_strike", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "blowout_strike")));

    /**
     * Blowout psy pressure. Sourced from the Stalcraft_pre reference
     * ({@code stalker/sound/psy_voices_1.ogg}, 15.9 s whisper bed),
     * layered quietly over STRIKE.
     */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> BLOWOUT_PSY =
            SOUND_EVENTS.register("blowout_psy", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "blowout_psy")));

    /** Wet body impact replacing the vanilla player-hurt oof for combat hits. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> COMBAT_FLESH_HIT =
            SOUND_EVENTS.register("combat_flesh_hit", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "combat_flesh_hit")));

    public static final RegistryObject<net.minecraft.sounds.SoundEvent> COMBAT_MUTANT_HIT =
            SOUND_EVENTS.register("combat_mutant_hit", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "combat_mutant_hit")));

    /** Quiet listener-relative tinnitus; the combat envelope controls fade and lifetime. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> COMBAT_EAR_RING =
            SOUND_EVENTS.register("combat_ear_ring", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "combat_ear_ring")));

    /** Short plate impact for bullets stopped by a worn suit. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> COMBAT_ARMOR_HIT =
            SOUND_EVENTS.register("combat_armor_hit", () -> net.minecraft.sounds.SoundEvent
                    .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, "combat_armor_hit")));

    /** First-person death choreography audio layers (non-positional client cues). */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> DEATH_COUGH_FULL = uiSound("death_cough_full");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> DEATH_FALL_SIDE = uiSound("death_fall_side");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> DEATH_FALL_KNEES = uiSound("death_fall_knees");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> DEATH_FALL_BACK = uiSound("death_fall_back");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> DEATH_HEADSHOT_SNAP = uiSound("death_headshot_snap");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> DEATH_CLOTH_LIFT = uiSound("death_cloth_lift");

    /** Hideout login intro foley layers (recorded CC0 sofa and clothing cues). */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> HIDEOUT_INTRO_CLOTH = uiSound("hideout_intro_cloth");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> HIDEOUT_INTRO_SOFA_LEAN = uiSound("hideout_intro_sofa_lean");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> HIDEOUT_INTRO_SOFA_RISE = uiSound("hideout_intro_sofa_rise");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> HIDEOUT_INTRO_GEAR_STAND = uiSound("hideout_intro_gear_stand");

    /**
     * Ambient music pool for the global Zone atmosphere player
     * ({@link com.raidpack.client.AmbientMusicClient}). All tracks
     * are CC0 from OpenGameArt:
     * <ul>
     * <li>empty_city — Redefinity "Empty City", devastated-city dark loop;</li>
     * <li>stalker — Ruskerdax "The Stalker", dark electronic;</li>
     * <li>creep — Ruskerdax "The Creep", Quake-style creepy ambience;</li>
     * <li>corrupt — Tsorthan Grove "Corrupt Data Stream", dark cyberpunk;</li>
     * <li>paranoia — Tsorthan Grove "Paranoid Truth", survival-horror dread;</li>
     * <li>dirty_rain — Tsorthan Grove "Dirty Rain", background post-nuclear drone.</li>
     * </ul>
     */
    public static final List<RegistryObject<net.minecraft.sounds.SoundEvent>> AMBIENT_MUSIC = List.of(
            musicTrack("ambient_zone_empty_city"),
            musicTrack("ambient_zone_stalker"),
            musicTrack("ambient_zone_creep"),
            musicTrack("ambient_zone_corrupt"),
            musicTrack("ambient_zone_paranoia"),
            musicTrack("ambient_zone_dirty_rain"));

    /**
     * Subterranean and laboratory ambience layers ({@link com.raidpack.client.UndergroundAmbienceClient}),
     * modeled on S.T.A.L.K.E.R. X-18: continuous concrete room tone, three crossfading dark drones,
     * and six families of rare spatial 3D diegetic one-shots.
     */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UNDERGROUND_ROOM_LOOP =
            uiSound("underground_room_loop");
    public static final List<RegistryObject<net.minecraft.sounds.SoundEvent>> UNDERGROUND_DRONES = List.of(
            uiSound("underground_drone_1"),
            uiSound("underground_drone_2"),
            uiSound("underground_drone_3"));
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UNDERGROUND_FX_METAL =
            uiSound("underground_fx_metal");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UNDERGROUND_FX_THUD =
            uiSound("underground_fx_thud");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UNDERGROUND_FX_DRIP =
            uiSound("underground_fx_drip");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UNDERGROUND_FX_DRAFT =
            uiSound("underground_fx_draft");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UNDERGROUND_FX_ELECTRIC =
            uiSound("underground_fx_electric");
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> UNDERGROUND_FX_EERIE =
            uiSound("underground_fx_eerie");

    /** 13 real-recorded (CC0) surface footstep sets routed by {@link com.raidpack.client.FootstepSurfaceClient}. */
    public static final java.util.Map<com.raidpack.client.FootstepSurface, RegistryObject<net.minecraft.sounds.SoundEvent>> FOOTSTEP_SOUNDS =
            registerFootstepSounds();

    /** Shelter record player playlist, streaming long tracks in shuffled cycles. */
    public static final List<RegistryObject<net.minecraft.sounds.SoundEvent>> RADIO_MUSIC = List.of(
            musicTrack("radio_music_1"),
            musicTrack("radio_music_2"),
            musicTrack("radio_music_3"),
            musicTrack("radio_music_4"),
            musicTrack("radio_music_5"),
            musicTrack("radio_music_6"),
            musicTrack("radio_music_7"),
            musicTrack("radio_music_8"),
            musicTrack("radio_music_9"),
            musicTrack("radio_music_10"));

    /** Soft radio-air interlude between shelter broadcast tracks. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> RADIO_INTERLUDE =
            musicTrack("radio_interlude");
    /** Mechanical switch + tuning brush on power-on or manual track skip. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> RADIO_TUNE =
            musicTrack("radio_tune");
    /** Mechanical toggle click when switching the shelter radio off. */
    public static final RegistryObject<net.minecraft.sounds.SoundEvent> RADIO_POWER_OFF =
            musicTrack("radio_power_off");

    public static final RegistryObject<EntityType<LootBackpackEntity>> LOOT_BACKPACK =
            ENTITY_TYPES.register("loot_backpack", () -> EntityType.Builder
                    .<LootBackpackEntity>of(LootBackpackEntity::new, MobCategory.MISC)
                    .sized(0.72F, 0.38F)
                    .clientTrackingRange(8)
                    .updateInterval(10)
                    .build("loot_backpack"));

    /** Stationary humanoid trader owned by the AI module (base only). */
    public static final RegistryObject<EntityType<com.raidpack.ai.trade.TraderEntity>> TRADER =
            ENTITY_TYPES.register("trader", () -> EntityType.Builder
                    .<com.raidpack.ai.trade.TraderEntity>of(
                            com.raidpack.ai.trade.TraderEntity::new, MobCategory.MISC)
                    .sized(0.6F, 1.9F)
                    .clientTrackingRange(10)
                    .updateInterval(3)
                    .build("trader"));

    /** Stationary fence (Скупщик) owned by the AI module: buys loot for roubles. */
    public static final RegistryObject<EntityType<com.raidpack.ai.trade.FenceEntity>> FENCE =
            ENTITY_TYPES.register("fence", () -> EntityType.Builder
                    .<com.raidpack.ai.trade.FenceEntity>of(
                            com.raidpack.ai.trade.FenceEntity::new, MobCategory.MISC)
                    .sized(0.6F, 1.9F)
                    .clientTrackingRange(10)
                    .updateInterval(3)
                    .build("fence"));

    /** Field informant NPC owned by the quest director: stationary, in an Albatros scout suit. */
    public static final RegistryObject<EntityType<com.raidpack.ai.trade.InformantEntity>> INFORMANT =
            ENTITY_TYPES.register("informant", () -> EntityType.Builder
                    .<com.raidpack.ai.trade.InformantEntity>of(
                            com.raidpack.ai.trade.InformantEntity::new, MobCategory.MISC)
                    .sized(0.6F, 1.9F)
                    .clientTrackingRange(10)
                    .updateInterval(3)
                    .build("informant"));

    /** Server-backed inventory facade rendered by the Project Y client screen. */
    public static final RegistryObject<MenuType<com.raidpack.inventory.ProjectYInventoryMenu>> INVENTORY_MENU =
            MENU_TYPES.register("inventory", () -> IForgeMenuType.create(com.raidpack.inventory.ProjectYInventoryMenu::new));

    /** Sell staging menu rendered by the fence client screen. */
    public static final RegistryObject<MenuType<com.raidpack.trade.ProjectYFenceMenu>> FENCE_MENU =
            MENU_TYPES.register("fence", () -> IForgeMenuType.create(com.raidpack.trade.ProjectYFenceMenu::new));

    // Project Y items and authoring tools.
    public static final RegistryObject<CreativeModeTab> EXAMPLE_TAB = CREATIVE_MODE_TABS.register("example_tab", () -> CreativeModeTab.builder()
            .withTabsBefore(CreativeModeTabs.COMBAT)
            .icon(() -> EnergyDrinkContent.ENERGY_DRINK.get().getDefaultInstance())
            .displayItems((parameters, output) -> {
                output.accept(ZONE_WAND.get());
                output.accept(ANOMALY_WAND.get());
                output.accept(LOOT_BACKPACK_ITEM.get());
                output.accept(MedicalContent.MEDKIT.get());
                output.accept(MedicalContent.ARMY_MEDKIT.get());
                output.accept(MedicalContent.SCI_MEDKIT.get());
                output.accept(MedicalContent.MED_COCKTAIL.get());
                output.accept(MedicalContent.CAFFEINE_TABLETS.get());
                output.accept(MedicalContent.ANTIRAD_TABLETS.get());
                output.accept(MedicalContent.BIO_SORBENT_TABLETS.get());
                output.accept(MedicalContent.PSI_BLOCKER_TABLETS.get());
                output.accept(EnergyDrinkContent.ENERGY_DRINK.get());
                output.accept(LOOT_PDA.get());
                output.accept(VECTOR_PDA.get());
                output.accept(METAL_CASE.get());
                output.accept(TIER2_PASS.get());
                output.accept(GRANIT_VAULT_KEY.get());
                output.accept(GRANIT_DUNGEON_PASS.get());
                output.accept(GRANIT_INCIDENT_REPORT.get());
                output.accept(com.raidpack.content.structures.PsyEmitterBlock.ITEM.get());
                output.accept(BUNKER_B12_KEY.get());
                output.accept(NII_ARCHIVE_KEY.get());
                output.accept(NII_LAB_KEY.get());
                output.accept(SVALKA_DEPOT_KEY.get());
                output.accept(SVALKA_ATP_KEY.get());
                output.accept(SVALKA_SUBSTATION_KEY.get());
                output.accept(com.raidpack.content.ArtefactDetectorContent.OTKLIK.get());
                output.accept(com.raidpack.content.ArtefactDetectorContent.RADAR.get());
                output.accept(com.raidpack.content.NvgContent.HEADLAMP.get());
                output.accept(com.raidpack.content.NvgContent.MAKESHIFT_NVG.get());
                output.accept(com.raidpack.content.ConstructionTools.SLEDGEHAMMER.get());
                output.accept(com.raidpack.content.ModificationKitContent.KIT.get());
                output.accept(com.raidpack.content.ModificationKitContent.SMALL_KIT.get());
                TradeLootContent.entries().forEach(entry -> output.accept(entry.item().get()));
                com.raidpack.content.RadioCassetteContent.entries().forEach(entry -> output.accept(entry.item().get()));
                output.accept(com.raidpack.content.HideoutStorageContent.JUNK_BOX_ITEM.get());
                output.accept(com.raidpack.content.HideoutStorageContent.AMMO_BOX_ITEM.get());
                output.accept(com.raidpack.content.HideoutStorageContent.MED_CABINET_ITEM.get());
                output.accept(com.raidpack.content.HideoutStorageContent.VAULT_SAFE_ITEM.get());
                output.accept(com.raidpack.content.artefact.ArtefactContainerContent.MAKESHIFT.get());
                output.accept(com.raidpack.content.artefact.ArtefactContainerContent.STALKER.get());
                output.accept(com.raidpack.content.artefact.ArtefactContainerContent.MASTERWORK.get());
                ArtefactContent.lootEntries().forEach(entry -> output.accept(entry.item().get()));
                // Harvested mutant parts, sellable to the fence.
                com.raidpack.ai.mutant.MutantContent.KINDS.forEach(kind ->
                        output.accept(com.raidpack.ai.mutant.MutantContent.part(kind.type().get())));
            }).build());

    public ExampleMod(FMLJavaModLoadingContext context)
    {
        IEventBus modEventBus = context.getModEventBus();
        MinecraftForge.EVENT_BUS.addListener(ExampleMod::onMissingMappings);
        modEventBus.addListener(EventPriority.LOWEST, ExampleMod::registerLegacyAliases);

        // Register the wearable OFT Legacy armor catalog before the shared
        // item and creative-tab registers are attached to the mod bus.
        LegacyArmorContent.register();
        TradeLootContent.register();
        com.raidpack.content.RadioCassetteContent.register();
        com.raidpack.content.HideoutStorageContent.register();
        com.raidpack.ai.events.AnomalousEventContent.register();
        com.raidpack.content.ModificationKitContent.register();
        ArtefactContent.register();
        com.raidpack.content.artefact.ArtefactContainerContent.register();
        ArtefactContent.registerTab();
        com.raidpack.content.ArtefactDetectorContent.register();
        com.raidpack.content.NvgContent.register();
        com.raidpack.content.ConstructionTools.register();
        com.raidpack.content.structures.StorageTankContent.register(modEventBus);
        com.raidpack.content.structures.GranitBulkheadBlock.register(modEventBus);
        com.raidpack.content.structures.GranitVaultDoorBlock.register(modEventBus);
        com.raidpack.content.structures.GranitGoldSafeBlock.register(modEventBus);
        com.raidpack.content.structures.SecurityVaultDoorBlock.register(modEventBus);
        com.raidpack.content.structures.BunkerCableBlock.register(modEventBus);
        com.raidpack.content.structures.PsyEmitterBlock.register(modEventBus);
        com.raidpack.extraction.granit.GranitDungeonInstance.bootstrap();
        com.raidpack.extraction.granit.GranitDungeonDirector.bootstrap();
        // Register field medicine items on the same shared item register.
        MedicalContent.register();
        com.raidpack.content.MutagenContent.register();
        com.raidpack.medical.MedicalEffects.register(modEventBus);
        com.raidpack.medical.RaidMutagenEffects.register(modEventBus);
        com.raidpack.hideout.HideoutContent.register();
        EnergyDrinkContent.register();
        com.raidpack.medical.HideoutMealEffects.register(modEventBus);
        FoodSounds.register();
        com.raidpack.content.structures.VaultSounds.register();
        com.raidpack.content.WeaponFlashlightContent.register();
        com.raidpack.ai.mutant.MutantContent.register(modEventBus);
        // Human NPC ragdolls come from Ragdollified; Project Y registers only
        // the custom lootable mutant corpse type here.
        com.raidpack.ai.corpse.CorpseContent.register();
        // Register anomaly field sounds on the shared sound register.
        com.raidpack.anomalies.AnomalySounds.register(SOUND_EVENTS);
        // Register anomaly field particles on the shared particle register.
        com.raidpack.anomalies.AnomalyParticles.register(PARTICLE_TYPES);
        com.raidpack.extraction.ExtractionParticles.register(PARTICLE_TYPES);

        // Register the commonSetup method for modloading
        modEventBus.addListener(this::commonSetup);

        // Register the Deferred Register to the mod event bus so blocks get registered
        BLOCKS.register(modEventBus);
        // Register the Deferred Register to the mod event bus so items get registered
        ITEMS.register(modEventBus);
        // Register the quest/world loot backpack entity; NPC deaths use corpses.
        ENTITY_TYPES.register(modEventBus);
        // Register sound events (dosimeter clicks and future device audio).
        SOUND_EVENTS.register(modEventBus);
        com.raidpack.inventory.LootFoleySounds.register(modEventBus);
        // Register texture-backed particle types (anomaly sparks, flames, dust).
        PARTICLE_TYPES.register(modEventBus);
        // Register the Deferred Register to the mod event bus so tabs get registered
        CREATIVE_MODE_TABS.register(modEventBus);

        // Register ourselves for server and other game events we are interested in
        MinecraftForge.EVENT_BUS.register(this);

        // Register the item to a creative tab
        modEventBus.addListener(this::addCreative);

        // Register custom menu types used by the server-authoritative UI.
        MENU_TYPES.register(modEventBus);

        // Carry over settings from the pre-rename config before Forge creates the new file.
        migrateLegacyConfig();

        // Register our mod's ForgeConfigSpec so that Forge can create and load the config file for us
        context.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
        context.registerConfig(ModConfig.Type.CLIENT, com.raidpack.content.GrassConfig.SPEC, "projecty-grass-client.toml");
        context.registerConfig(ModConfig.Type.CLIENT, com.raidpack.client.hudshader.HudShaderConfig.SPEC, "projecty-hud-shaders-client.toml");
    }

    /**
     * Copies the common config written before the rename so existing settings survive.
     * Forge never overwrites an existing config file, so the copy is only made when
     * the current file is absent. Failure is logged and never shown to the player.
     */
    private static void migrateLegacyConfig() {
        Path configDirectory = FMLPaths.CONFIGDIR.get();
        Path legacy = configDirectory.resolve(LEGACY_MODID + "-common.toml");
        Path current = configDirectory.resolve(MODID + "-common.toml");
        if (Files.exists(current) || !Files.exists(legacy)) return;
        try {
            Files.copy(legacy, current);
            LOGGER.info("Migrated legacy config {} to {}", legacy.getFileName(), current.getFileName());
        } catch (IOException exception) {
            LOGGER.warn("Could not migrate legacy config {}", legacy, exception);
        }
    }

    private void commonSetup(final FMLCommonSetupEvent event)
    {
        // Some common setup code
        LOGGER.info("HELLO FROM COMMON SETUP");

        event.enqueueWork(ModNetworking::register);

        if (Config.logDirtBlock)
            LOGGER.info("DIRT BLOCK >> {}", ForgeRegistries.BLOCKS.getKey(Blocks.DIRT));

        LOGGER.info(Config.magicNumberIntroduction + Config.magicNumber);

        Config.items.forEach((item) -> LOGGER.info("ITEM >> {}", item.toString()));
    }

    // Add the example block item to the building blocks tab
    private void addCreative(BuildCreativeModeTabContentsEvent event)
    {
        if (event.getTabKey() == CreativeModeTabs.BUILDING_BLOCKS)
            event.accept(EXAMPLE_BLOCK_ITEM);
    }

    private static final Set<ResourceKey<?>> LEGACY_ALIAS_REGISTRIES = Set.of(
            ForgeRegistries.Keys.BLOCKS,
            ForgeRegistries.Keys.ITEMS,
            ForgeRegistries.Keys.ENTITY_TYPES,
            ForgeRegistries.Keys.MOB_EFFECTS,
            ForgeRegistries.Keys.SOUND_EVENTS
    );

    /**
     * Registers permanent {@code examplemod:* -> raidpack:*} aliases before registries
     * freeze. {@link MissingMappingsEvent} only fires for entries already recorded in
     * a world's {@code level.dat} registry snapshot, so blocks written straight into
     * chunk NBT (like the Granit vault door and gold safe in the base map template)
     * would otherwise deserialize as air when a new character world loads.
     */
    private static void registerLegacyAliases(RegisterEvent event) {
        if (event.getForgeRegistry() instanceof ForgeRegistry<?> registry) {
            addLegacyAliases(event.getRegistryKey(), registry);
        }
    }

    static void addLegacyAliases(ResourceKey<?> registryKey, ForgeRegistry<?> registry) {
        if (!LEGACY_ALIAS_REGISTRIES.contains(registryKey)) {
            return;
        }
        for (ResourceLocation key : new ArrayList<>(registry.getKeys())) {
            if (MODID.equals(key.getNamespace())) {
                registry.addAlias(new ResourceLocation(LEGACY_MODID, key.getPath()), key);
            }
        }
        if (ForgeRegistries.Keys.ITEMS.equals(registryKey)) {
            ResourceLocation target = new ResourceLocation(MODID, "artefact_krov_kamnya");
            if (registry.containsKey(target)) {
                registry.addAlias(new ResourceLocation(LEGACY_MODID, "artefact_sc2019_25160"), target);
                registry.addAlias(new ResourceLocation(MODID, "artefact_sc2019_25160"), target);
            }
        }
    }

    private static void onMissingMappings(MissingMappingsEvent event) {
        // Old worlds may have these entries in their Forge registry snapshots.
        for (var mapping : event.getMappings(ForgeRegistries.Keys.ITEMS, MODID)) {
            String path = mapping.getKey().getPath();
            if (REMOVED_FOODS.contains(path) || REMOVED_ITEMS.contains(path)) {
                mapping.ignore();
            } else if (path.equals("artefact_sc2019_25160")) {
                // Keep already spawned or collected quest artefacts valid.
                mapping.remap(ForgeRegistries.ITEMS.getValue(
                        new net.minecraft.resources.ResourceLocation(MODID, "artefact_krov_kamnya")));
            }
        }
        for (var mapping : event.getMappings(ForgeRegistries.Keys.SOUND_EVENTS, MODID)) {
            if (REMOVED_FOOD_SOUNDS.contains(mapping.getKey().getPath())) mapping.ignore();
        }

        // Snapshots written before the rename still name the legacy namespace.
        for (var mapping : event.getMappings(ForgeRegistries.Keys.BLOCKS, LEGACY_MODID)) {
            remapToCurrent(mapping, ForgeRegistries.BLOCKS.getValue(currentId(mapping)));
        }
        for (var mapping : event.getMappings(ForgeRegistries.Keys.ITEMS, LEGACY_MODID)) {
            String path = mapping.getKey().getPath();
            if (REMOVED_FOODS.contains(path) || REMOVED_ITEMS.contains(path)) {
                mapping.ignore();
            } else if (path.equals("artefact_sc2019_25160")) {
                remapToCurrent(mapping, ForgeRegistries.ITEMS.getValue(
                        new net.minecraft.resources.ResourceLocation(MODID, "artefact_krov_kamnya")));
            } else {
                remapToCurrent(mapping, ForgeRegistries.ITEMS.getValue(
                        new net.minecraft.resources.ResourceLocation(MODID, path)));
            }
        }
        // Mutant, corpse and backpack entities placed in old chunks.
        for (var mapping : event.getMappings(ForgeRegistries.Keys.ENTITY_TYPES, LEGACY_MODID)) {
            remapToCurrent(mapping, ForgeRegistries.ENTITY_TYPES.getValue(currentId(mapping)));
        }
        // Effects are stored on players and mobs by name, so their ids must survive.
        for (var mapping : event.getMappings(ForgeRegistries.Keys.MOB_EFFECTS, LEGACY_MODID)) {
            remapToCurrent(mapping, ForgeRegistries.MOB_EFFECTS.getValue(currentId(mapping)));
        }
        for (var mapping : event.getMappings(ForgeRegistries.Keys.SOUND_EVENTS, LEGACY_MODID)) {
            if (REMOVED_FOOD_SOUNDS.contains(mapping.getKey().getPath())) {
                mapping.ignore();
            } else {
                remapToCurrent(mapping, ForgeRegistries.SOUND_EVENTS.getValue(currentId(mapping)));
            }
        }
    }

    private static net.minecraft.resources.ResourceLocation currentId(MissingMappingsEvent.Mapping<?> mapping) {
        return new net.minecraft.resources.ResourceLocation(MODID, mapping.getKey().getPath());
    }

    /** Points an old entry at its renamed counterpart, or drops it when that is gone. */
    private static <T> void remapToCurrent(MissingMappingsEvent.Mapping<T> mapping, T target) {
        if (target == null) {
            mapping.ignore();
        } else {
            mapping.remap(target);
        }
    }

    private static RegistryObject<net.minecraft.sounds.SoundEvent> uiSound(String name) {
        return SOUND_EVENTS.register(name, () -> net.minecraft.sounds.SoundEvent
                .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, name)));
    }

    private static java.util.Map<com.raidpack.client.FootstepSurface, RegistryObject<net.minecraft.sounds.SoundEvent>> registerFootstepSounds() {
        java.util.EnumMap<com.raidpack.client.FootstepSurface, RegistryObject<net.minecraft.sounds.SoundEvent>> map =
                new java.util.EnumMap<>(com.raidpack.client.FootstepSurface.class);
        for (com.raidpack.client.FootstepSurface surface : com.raidpack.client.FootstepSurface.values()) {
            map.put(surface, uiSound(surface.eventPath()));
        }
        return java.util.Collections.unmodifiableMap(map);
    }

    private static RegistryObject<net.minecraft.sounds.SoundEvent> musicTrack(String name) {
        return SOUND_EVENTS.register(name, () -> net.minecraft.sounds.SoundEvent
                .createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(MODID, name)));
    }

    // You can use SubscribeEvent and let the Event Bus discover methods to call
    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event)
    {
        // Do something when the server starts
        LOGGER.info("HELLO from server starting");
    }

    // You can use EventBusSubscriber to automatically register all static methods in the class annotated with @SubscribeEvent
    @Mod.EventBusSubscriber(modid = MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class ClientModEvents
    {
        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event)
        {
            // Some client setup code
            LOGGER.info("HELLO FROM CLIENT SETUP");
            LOGGER.info("MINECRAFT NAME >> {}", Minecraft.getInstance().getUser().getName());
        }
    }
}
