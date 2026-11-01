package com.example.examplemod.ai.mutant;

import com.example.examplemod.ExampleMod;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.common.ForgeMod;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.RegistryObject;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.eventbus.api.IEventBus;

/** AI-domain mutants registered through Core's shared registries. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class MutantContent {
    private static final float SIZE_SCALE = 1.5F;
    public record Kind(String id, float width, float height, double health, double speed,
                       double damage, RegistryObject<EntityType<MutantEntity>> type,
                       RegistryObject<? extends Item> egg) {}
    public static final List<Kind> KINDS = new ArrayList<>();
    /** One harvested body part per kind; drops on death and sells to the fence. */
    private static final Map<String, RegistryObject<Item>> PARTS = new HashMap<>();
    /** Fence payout per part in roubles; rarity follows the kill's difficulty. */
    private static final Map<String, Integer> PART_PRICES = new HashMap<>();
    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, "projecty_mutants");
    private static final Map<String, RegistryObject<SoundEvent>> SOUND_EVENTS = new HashMap<>();
    public static void register(IEventBus bus) {
        add("boar", 1.1F, 1.0F, 100, 7, 2_000);
        add("flesh", 1.1F, 1.1F, 75, 4, 1_800);
        add("dog", .65F, .7F, 40, 4, 2_200);
        add("pseudodog", .8F, .85F, 70, 6, 3_500);
        add("snork", .75F, 1.1F, 90, 7, 5_000);
        add("krovosos", .8F, 1.9F, 150, 9, 8_000);
        add("chimera", 1.3F, 1.5F, 250, 12, 12_000);
        add("pseudogigant", 1.8F, 2.1F, 500, 16, 15_000);
        add("tushkan", .4F, .35F, 15, 2, 800);
        add("cat", .6F, .6F, 35, 3, 1_200);
        SOUNDS.register(bus);
    }
    private static void add(String id, float baseWidth, float baseHeight, double hp, double damage, int partPrice) {
        // The humanoid bloodsucker keeps its original 1.9 m height. Scaling it
        // like the other mutants made its mesh, hitbox and corpse 2.85 m tall.
        float sizeScale = "krovosos".equals(id) ? 1.0F : SIZE_SCALE;
        float width = baseWidth * sizeScale;
        float height = baseHeight * sizeScale;
        var type = ExampleMod.ENTITY_TYPES.register("mutant_" + id, () -> EntityType.Builder
                .<MutantEntity>of(MutantEntity::new, MobCategory.MONSTER).sized(width, height)
                .clientTrackingRange(10).updateInterval(3).build("mutant_" + id));
        RegistryObject<ForgeSpawnEggItem> egg = ExampleMod.ITEMS.register("mutant_" + id + "_spawn_egg", () ->
                new ForgeSpawnEggItem(type, 0x514C39, 0x9D8061, new Item.Properties()));
        RegistryObject<Item> part = ExampleMod.ITEMS.register("mutant_part_" + id, () ->
                new Item(new Item.Properties().stacksTo(16)));
        KINDS.add(new Kind(id, width, height, hp, MutantCombatRules.baseSpeed(id), damage, type, egg));
        PARTS.put(id, part);
        PART_PRICES.put(id, partPrice);
        for (String state : List.of("idle", "pain", "death", "attack")) {
            String key = id + "." + state;
            SOUND_EVENTS.put(key, SOUNDS.register(key, () -> SoundEvent.createVariableRangeEvent(
                    new ResourceLocation("projecty_mutants", key))));
        }
    }
    public static SoundEvent sound(EntityType<?> type, String state) {
        return SOUND_EVENTS.get(kind(type).id() + "." + state).get();
    }
    /** Per-frame hot path (renderers call this for every visible mutant), so cache the lookup. */
    private static final Map<EntityType<?>, Kind> BY_TYPE = new java.util.IdentityHashMap<>();
    public static Kind kind(EntityType<?> type) {
        synchronized (BY_TYPE) {
            Kind cached = BY_TYPE.get(type);
            if (cached != null) return cached;
            Kind found = KINDS.stream().filter(k -> k.type().get() == type).findFirst().orElseThrow();
            BY_TYPE.put(type, found);
            return found;
        }
    }
    /** The harvested part item of a mutant kind. */
    public static Item part(EntityType<?> type) {
        return PARTS.get(kind(type).id()).get();
    }
    /**
     * Fence payout of a mutant part by item, or 0 for anything else. Resolved
     * through the registry name so it is safe to call before registration.
     */
    public static int partPrice(Item item) {
        ResourceLocation name = ForgeRegistries.ITEMS.getKey(item);
        if (name == null || !"examplemod".equals(name.getNamespace())
                || !name.getPath().startsWith("mutant_part_")) return 0;
        Integer price = PART_PRICES.get(name.getPath().substring("mutant_part_".length()));
        return price != null ? price : 0;
    }
    /** Kind for a simulation template {@code mutant_<id>}, or null for other templates. */
    public static Kind find(String template) {
        if (template == null || !template.startsWith("mutant_")) return null;
        String id = template.substring("mutant_".length());
        return KINDS.stream().filter(k -> k.id().equals(id)).findFirst().orElse(null);
    }
    @SubscribeEvent
    public static void attributes(EntityAttributeCreationEvent event) {
        for (Kind kind : KINDS) event.put(kind.type().get(), Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, kind.health()).add(Attributes.MOVEMENT_SPEED, kind.speed())
                .add(Attributes.ATTACK_DAMAGE, kind.damage()).add(Attributes.FOLLOW_RANGE, 40)
                .add(ForgeMod.STEP_HEIGHT_ADDITION.get(), MutantSlopeRules.STEP_BONUS).build());
    }
    @SubscribeEvent
    public static void eggs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS)
            KINDS.forEach(kind -> event.accept(kind.egg().get()));
    }
}
