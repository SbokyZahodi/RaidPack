package com.raidpack.content;

import com.raidpack.ExampleMod;
import com.raidpack.simulation.api.Faction;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.RegistryObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Sell-only valuables found during raids and accepted by the fence. */
public final class TradeLootContent {
    /**
     * Broad item families used by category contracts. One item may belong to
     * several families: a dosimeter is both technical and medical salvage.
     */
    public enum LootCategory {
        DOCUMENTS("documents"),
        SURVIVAL("survival"),
        TECH("tech"),
        MEDICAL("medical"),
        VALUABLES("valuables"),
        GEAR("gear");

        private final String id;

        LootCategory(String id) {
            this.id = id;
        }

        /** Stable contract-target id, independent of enum order. */
        public String id() {
            return id;
        }

        public static LootCategory byId(String id) {
            if (id == null || id.isBlank()) {
                return null;
            }
            for (LootCategory category : values()) {
                if (category.id.equals(id)) {
                    return category;
                }
            }
            return null;
        }
    }

    public record Definition(String id, Rarity rarity, int price, int weight, boolean bulky,
                             Set<LootCategory> categories) {
        public Definition {
            categories = categories == null || categories.isEmpty()
                    ? Set.of() : Set.copyOf(categories);
        }

        public Definition(String id, Rarity rarity, int price, int weight) {
            this(id, rarity, price, weight, false, Set.of());
        }

        public Definition(String id, Rarity rarity, int price, int weight, boolean bulky) {
            this(id, rarity, price, weight, bulky, Set.of());
        }

        public Definition(String id, Rarity rarity, int price, int weight,
                          LootCategory... categories) {
            this(id, rarity, price, weight, false, Set.of(categories));
        }

        public Definition(String id, Rarity rarity, int price, int weight, boolean bulky,
                          LootCategory... categories) {
            this(id, rarity, price, weight, bulky, Set.of(categories));
        }
    }

    /** The footprint belongs to the item, including stacks created with /give. */
    public static final class LootItem extends Item {
        private final boolean bulky;
        private final Set<LootCategory> categories;

        private LootItem(Properties properties, Definition definition) {
            super(properties);
            this.bulky = definition.bulky();
            this.categories = definition.categories();
        }

        public boolean isBulky() {
            return bulky;
        }

        /** Contract families this item can satisfy. */
        public Set<LootCategory> categories() {
            return categories;
        }

        @Override
        public void appendHoverText(ItemStack stack, @Nullable Level level,
                                    List<Component> tooltip, TooltipFlag flag) {
            super.appendHoverText(stack, level, tooltip, flag);
            if (categories.isEmpty()) return;
            MutableComponent names = Component.empty();
            boolean first = true;
            for (LootCategory category : LootCategory.values()) {
                if (!categories.contains(category)) continue;
                if (!first) names.append(", ");
                first = false;
                names.append(Component.translatable(categoryLabelKey(category)));
            }
            tooltip.add(Component.translatable("tooltip.raidpack.loot.type", names)
                    .withStyle(ChatFormatting.GRAY));
        }

        private static String categoryLabelKey(LootCategory category) {
            return "pda.raidpack.contract.category." + category.id();
        }
    }

    public record Entry(Definition definition, RegistryObject<Item> item) {
    }

    private static final List<Definition> DEFINITIONS = List.of(
            new Definition("copper_wire", Rarity.COMMON, 500, 12, LootCategory.TECH),
            new Definition("battery_pack", Rarity.COMMON, 650, 12, LootCategory.TECH),
            new Definition("lighter", Rarity.COMMON, 400, 12, LootCategory.SURVIVAL),
            new Definition("electrical_tape", Rarity.COMMON, 700, 12, LootCategory.TECH),
            new Definition("spark_plug", Rarity.COMMON, 800, 12, LootCategory.TECH),
            new Definition("precision_screwdriver_set", Rarity.COMMON, 1_200, 12, LootCategory.TECH),
            new Definition("cigarettes", Rarity.COMMON, 900, 12, LootCategory.SURVIVAL),
            new Definition("wristwatch", Rarity.COMMON, 1_400, 12, LootCategory.VALUABLES),
            new Definition("sewing_kit", Rarity.COMMON, 600, 12,
                    LootCategory.SURVIVAL, LootCategory.MEDICAL),
            // Gun oil keeps the legacy registry id so existing loot stacks survive the replacement.
            new Definition("brass_door_handle", Rarity.COMMON, 1_100, 12, LootCategory.VALUABLES),
            new Definition("army_radio_tube", Rarity.UNCOMMON, 3_500, 4, LootCategory.TECH),
            new Definition("optical_lens_set", Rarity.UNCOMMON, 4_500, 4, LootCategory.TECH),
            new Definition("silver_cigarette_case", Rarity.UNCOMMON, 5_000, 4, LootCategory.VALUABLES),
            new Definition("pocket_dosimeter", Rarity.UNCOMMON, 6_500, 4,
                    LootCategory.TECH, LootCategory.MEDICAL),
            new Definition("encrypted_flash_drive", Rarity.UNCOMMON, 7_000, 4,
                    LootCategory.DOCUMENTS, LootCategory.TECH),
            new Definition("flight_recorder_module", Rarity.RARE, 16_000, 1,
                    LootCategory.DOCUMENTS, LootCategory.TECH),
            new Definition("prototype_night_optics", Rarity.RARE, 22_000, 1,
                    LootCategory.TECH, LootCategory.GEAR),
            new Definition("sealed_research_container", Rarity.RARE, 28_000, 1, LootCategory.VALUABLES),
            new Definition("dead_laptop", Rarity.COMMON, 4_800, 6, true,
                    LootCategory.DOCUMENTS, LootCategory.TECH),
            new Definition("hard_drive", Rarity.COMMON, 1_500, 12,
                    LootCategory.DOCUMENTS, LootCategory.TECH),
            new Definition("empty_magazine_box", Rarity.COMMON, 900, 12, LootCategory.GEAR),
            new Definition("armor_parts", Rarity.COMMON, 6_400, 6, true, LootCategory.GEAR),
            new Definition("empty_syringe", Rarity.COMMON, 200, 12, LootCategory.MEDICAL),
            new Definition("wedding_ring_box", Rarity.RARE, 18_000, 1, LootCategory.VALUABLES),
            new Definition("personal_dog_tag", Rarity.COMMON, 1_800, 12, LootCategory.VALUABLES),
            new Definition("field_radio", Rarity.UNCOMMON, 4_200, 4, LootCategory.TECH, LootCategory.GEAR),
            new Definition("gold_chain", Rarity.UNCOMMON, 4_500, 4, LootCategory.VALUABLES),
            new Definition("field_compass", Rarity.COMMON, 1_800, 12, LootCategory.TECH, LootCategory.GEAR),
            new Definition("gas_mask_filter", Rarity.COMMON, 1_600, 12,
                    LootCategory.SURVIVAL, LootCategory.MEDICAL, LootCategory.GEAR),
            new Definition("water_purification_tablets", Rarity.COMMON, 900, 12,
                    LootCategory.SURVIVAL, LootCategory.MEDICAL),
            new Definition("solid_fuel", Rarity.COMMON, 600, 12, LootCategory.SURVIVAL),
            new Definition("army_canteen", Rarity.COMMON, 1_200, 12,
                    LootCategory.SURVIVAL, LootCategory.GEAR),
            new Definition("field_binoculars", Rarity.UNCOMMON, 3_800, 4, LootCategory.TECH, LootCategory.GEAR),
            new Definition("tagged_keys", Rarity.COMMON, 800, 12, LootCategory.DOCUMENTS),
            new Definition("facility_pass", Rarity.COMMON, 1_200, 12, LootCategory.DOCUMENTS),
            new Definition("technical_blueprints", Rarity.COMMON, 1_500, 12, LootCategory.DOCUMENTS),
            new Definition("audio_cassette", Rarity.UNCOMMON, 3_200, 4, LootCategory.DOCUMENTS),
            new Definition("building_plan", Rarity.UNCOMMON, 4_500, 4, LootCategory.DOCUMENTS),
            new Definition("secret_file", Rarity.RARE, 12_000, 1,
                    LootCategory.DOCUMENTS, LootCategory.VALUABLES),
            new Definition("object_y_folder", Rarity.RARE, 20_000, 1,
                    LootCategory.DOCUMENTS, LootCategory.VALUABLES),
            new Definition("substation_resonator", Rarity.RARE, 34_000, 1,
                    LootCategory.TECH, LootCategory.VALUABLES),
            new Definition("convoy_cipher", Rarity.RARE, 38_000, 1,
                    LootCategory.DOCUMENTS, LootCategory.TECH));

    private static final Map<LootCategory, List<Definition>> BY_CATEGORY = buildCategories();

    private static Map<LootCategory, List<Definition>> buildCategories() {
        Map<LootCategory, List<Definition>> result = new EnumMap<>(LootCategory.class);
        for (LootCategory category : LootCategory.values()) {
            List<Definition> pool = DEFINITIONS.stream()
                    .filter(definition -> definition.categories().contains(category))
                    .toList();
            result.put(category, Collections.unmodifiableList(pool));
        }
        return Collections.unmodifiableMap(result);
    }

    private static List<Entry> entries = List.of();

    /** Documents and personal traces found in archive containers. */
    private static final java.util.Set<String> ARCHIVE_IDS = java.util.Set.of(
            "tagged_keys", "facility_pass", "technical_blueprints", "audio_cassette",
            "building_plan", "secret_file", "object_y_folder", "encrypted_flash_drive", "hard_drive");

    /**
     * Technical junk for toolboxes and spare-part crates: wiring, power,
     * fasteners and field electronics. Pure id sets so loot grouping stays
     * testable without Forge registries.
     */
    private static final java.util.Set<String> TECH_IDS = java.util.Set.of(
            "copper_wire", "battery_pack", "electrical_tape", "spark_plug",
            "precision_screwdriver_set", "army_radio_tube", "optical_lens_set",
            "pocket_dosimeter", "encrypted_flash_drive", "dead_laptop",
            "hard_drive");

    /** Weapon-crate salvage: optics, empty magazines and armor parts. */
    private static final java.util.Set<String> WEAPON_JUNK_IDS = java.util.Set.of(
            "optical_lens_set", "army_radio_tube", "prototype_night_optics",
            "precision_screwdriver_set", "electrical_tape", "empty_magazine_box", "armor_parts",
            "field_compass", "gas_mask_filter", "field_binoculars");

    /** Medical-flavoured junk for medical crates. */
    private static final java.util.Set<String> MEDICAL_JUNK_IDS = java.util.Set.of(
            "pocket_dosimeter", "sewing_kit", "optical_lens_set", "empty_syringe",
            "gas_mask_filter", "water_purification_tablets");

    /** High-price valuables for safes: cases, recorders, sealed research goods. */
    private static final java.util.Set<String> VALUABLE_IDS = java.util.Set.of(
            "silver_cigarette_case", "encrypted_flash_drive",
            "flight_recorder_module", "prototype_night_optics",
            "sealed_research_container", "optical_lens_set", "pocket_dosimeter", "wedding_ring_box");

    /** Everyday junk, including bulky salvage, for backpacks and generic crates. */
    private static final java.util.Set<String> COMMON_JUNK_IDS = java.util.Set.of(
            "copper_wire", "battery_pack", "lighter", "electrical_tape",
            "spark_plug", "precision_screwdriver_set", "cigarettes",
            "wristwatch", "sewing_kit", "brass_door_handle", "dead_laptop",
            "hard_drive", "empty_magazine_box", "armor_parts", "empty_syringe",
            "field_compass", "gas_mask_filter", "water_purification_tablets",
            "solid_fuel", "army_canteen", "field_binoculars");

    /** Military field supplies and electronics; legacy brass_door_handle is gun oil. */
    private static final java.util.Set<String> MILITARY_IDS = java.util.Set.of(
            "battery_pack", "wristwatch", "brass_door_handle", "army_radio_tube",
            "optical_lens_set", "encrypted_flash_drive",
            "prototype_night_optics", "field_compass", "gas_mask_filter",
            "water_purification_tablets", "solid_fuel", "army_canteen", "field_binoculars");

    private static final java.util.Set<String> MILITARY_FACTION_IDS = java.util.Set.of(
            "personal_dog_tag", "field_radio");
    private static final java.util.Set<String> BANDIT_FACTION_IDS = java.util.Set.of("gold_chain");
    private static final java.util.Set<String> STALKER_FACTION_IDS = java.util.Set.of("pocket_dosimeter");

    private TradeLootContent() {
    }

    /** Must run before the shared item deferred register is attached to the mod bus. */
    public static void register() {
        if (!entries.isEmpty()) {
            return;
        }
        List<Entry> registered = new ArrayList<>(DEFINITIONS.size());
        for (Definition definition : DEFINITIONS) {
            RegistryObject<Item> item = ExampleMod.ITEMS.register(definition.id(),
                    () -> new LootItem(new Item.Properties().stacksTo(1).rarity(definition.rarity()),
                            definition));
            registered.add(new Entry(definition, item));
        }
        entries = Collections.unmodifiableList(registered);
    }

    public static List<Entry> entries() {
        return entries;
    }


    public static int price(Item item) {
        for (Entry entry : entries) {
            if (item == entry.item().get()) {
                return entry.definition().price();
            }
        }
        return 0;
    }

    /** Catalog definition by stable id, independent of item registration. */
    public static java.util.Optional<Definition> find(String id) {
        if (id == null || id.isBlank()) {
            return java.util.Optional.empty();
        }
        for (Definition definition : DEFINITIONS) {
            if (definition.id().equals(id)) {
                return java.util.Optional.of(definition);
            }
        }
        return java.util.Optional.empty();
    }

    /** Contract-usable items of one family, in catalog order. */
    public static List<Definition> definitionsInCategory(LootCategory category) {
        return category == null ? List.of() : BY_CATEGORY.getOrDefault(category, List.of());
    }

    /** Fully-qualified item ids that satisfy a category contract. */
    public static Set<String> itemIdsInCategory(LootCategory category) {
        return definitionsInCategory(category).stream()
                .map(definition -> ExampleMod.MODID + ":" + definition.id())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    public static Set<LootCategory> categoriesOf(String id) {
        for (Definition definition : DEFINITIONS) {
            if (definition.id().equals(id)) {
                return definition.categories();
            }
        }
        return Set.of();
    }

    /** Generic junk roll; faction signatures are reserved for their NPCs and themed crates. */
    public static ItemStack randomLoot(RandomSource random) {
        return randomFrom(genericDefinitions(), random);
    }

    /** Weighted roll limited to toolbox-grade technical junk. */
    public static ItemStack randomTechLoot(RandomSource random) {
        return randomFrom(filterDefinitions(TECH_IDS), random);
    }

    /** Weighted roll limited to weapon-crate salvage. */
    public static ItemStack randomWeaponJunkLoot(RandomSource random) {
        return randomFrom(filterDefinitions(WEAPON_JUNK_IDS), random);
    }

    /** Weighted roll limited to medical-flavoured junk. */
    public static ItemStack randomMedicalJunkLoot(RandomSource random) {
        return randomFrom(filterDefinitions(MEDICAL_JUNK_IDS), random);
    }

    /** Weighted roll limited to high-price safe valuables. */
    public static ItemStack randomValuableLoot(RandomSource random) {
        return randomFrom(filterDefinitions(VALUABLE_IDS), random);
    }

    public static ItemStack randomArchiveLoot(RandomSource random) {
        return randomFrom(filterDefinitions(ARCHIVE_IDS), random);
    }

    /** Exclusive Tier-2 Svalka trophies (never rolled in Agroprom ordinary tables). */
    public static ItemStack randomSvalkaRareLoot(RandomSource random) {
        return randomFrom(filterDefinitions(SVALKA_ONLY_IDS), random);
    }

    /** Weighted roll limited to everyday junk and bulky salvage. */
    public static ItemStack randomCommonLoot(RandomSource random) {
        return randomFrom(filterDefinitions(COMMON_JUNK_IDS), random);
    }

    /** Legacy military field-supply pool without another faction's signature items. */
    public static ItemStack randomMilitaryLoot(RandomSource random) {
        return randomFrom(filterDefinitions(MILITARY_IDS), random);
    }

    /** Half of existing NPC junk rolls use faction signatures; rank/quantity stays with the NPC table. */
    public static ItemStack randomFactionLoot(Faction faction, RandomSource random) {
        var signatures = factionIds(faction);
        if (!signatures.isEmpty() && random.nextBoolean()) {
            return randomFrom(filterDefinitions(signatures), random);
        }
        return randomFrom(npcFallbackDefinitions(faction), random);
    }

    /** NPC budget planners use the same prices and faction pools as the fence. */
    public static List<Definition> npcDefinitions(Faction faction) {
        var signatures = factionIds(faction);
        var fallback = npcFallbackDefinitions(faction);
        return DEFINITIONS.stream().filter(definition -> signatures.contains(definition.id())
                || fallback.contains(definition)).toList();
    }

    public static boolean isFactionSignature(Definition definition, Faction faction) {
        return factionIds(faction).contains(definition.id());
    }

    /** Resolve a planned catalog item only when actual NPC supplies are created. */
    public static ItemStack stackFor(Definition definition) {
        for (Entry entry : entries) {
            if (entry.definition().equals(definition)) {
                return new ItemStack(entry.item().get());
            }
        }
        return ItemStack.EMPTY;
    }

    static List<Definition> npcFallbackDefinitions(Faction faction) {
        return faction == Faction.MILITARY ? filterDefinitions(MILITARY_IDS) : genericDefinitions();
    }

    static java.util.Set<String> factionIds(Faction faction) {
        if (faction == null) return java.util.Set.of();
        return switch (faction) {
            case MILITARY -> MILITARY_FACTION_IDS;
            case BANDIT -> BANDIT_FACTION_IDS;
            case STALKER -> STALKER_FACTION_IDS;
            // Mercenaries and the infected carry no signature trinkets of their own; their
            // loot comes from the generic pool, and the zombies' budget is deliberately poor.
            case MERCENARY, ZOMBIFIED, NONE -> java.util.Set.of();
        };
    }

    static List<Definition> genericDefinitions() {
        return DEFINITIONS.stream().filter(definition ->
                !MILITARY_FACTION_IDS.contains(definition.id())
                && !BANDIT_FACTION_IDS.contains(definition.id())
                && !STALKER_FACTION_IDS.contains(definition.id())
                && !ARCHIVE_ONLY_IDS.contains(definition.id())
                && !SVALKA_ONLY_IDS.contains(definition.id())).toList();
    }

    private static final java.util.Set<String> ARCHIVE_ONLY_IDS = java.util.Set.of(
            "tagged_keys", "facility_pass", "technical_blueprints", "audio_cassette",
            "building_plan", "secret_file", "object_y_folder");

    private static final java.util.Set<String> SVALKA_ONLY_IDS = java.util.Set.of(
            "substation_resonator", "convoy_cipher");

    private static ItemStack randomFrom(List<Definition> pool, RandomSource random) {
        if (pool.isEmpty()) {
            return ItemStack.EMPTY;
        }
        int totalWeight = pool.stream().mapToInt(Definition::weight).sum();
        int ticket = random.nextInt(totalWeight);
        Definition selected = definitionForTicket(pool, ticket);
        return stackFor(selected);
    }

    static List<Definition> filterDefinitions(java.util.Set<String> ids) {
        List<Definition> filtered = new ArrayList<>();
        for (Definition definition : DEFINITIONS) {
            if (ids.contains(definition.id())) {
                filtered.add(definition);
            }
        }
        return Collections.unmodifiableList(filtered);
    }

    static java.util.Set<String> techIds() {
        return TECH_IDS;
    }

    static java.util.Set<String> weaponJunkIds() {
        return WEAPON_JUNK_IDS;
    }

    static java.util.Set<String> medicalJunkIds() {
        return MEDICAL_JUNK_IDS;
    }

    static java.util.Set<String> valuableIds() {
        return VALUABLE_IDS;
    }

    static java.util.Set<String> archiveIds() {
        return ARCHIVE_IDS;
    }

    static java.util.Set<String> svalkaOnlyIds() {
        return SVALKA_ONLY_IDS;
    }

    static java.util.Set<String> commonJunkIds() {
        return COMMON_JUNK_IDS;
    }

    static Definition definitionForTicket(int ticket) {
        return definitionForTicket(DEFINITIONS, ticket);
    }

    static Definition definitionForTicket(List<Definition> pool, int ticket) {
        for (Definition definition : pool) {
            ticket -= definition.weight();
            if (ticket < 0) {
                return definition;
            }
        }
        throw new IllegalArgumentException("Trade-loot ticket is outside the weighted table");
    }

    public static List<Definition> definitions() {
        return DEFINITIONS;
    }
}
