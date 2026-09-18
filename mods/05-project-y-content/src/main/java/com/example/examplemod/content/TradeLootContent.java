package com.example.examplemod.content;

import com.example.examplemod.ExampleMod;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.registries.RegistryObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Sell-only valuables found during raids and accepted by the fence. */
public final class TradeLootContent {
    public record Definition(String id, Rarity rarity, int price, int weight) {
    }

    public record Entry(Definition definition, RegistryObject<Item> item) {
    }

    private static final List<Definition> DEFINITIONS = List.of(
            new Definition("copper_wire", Rarity.COMMON, 500, 12),
            new Definition("battery_pack", Rarity.COMMON, 650, 12),
            new Definition("lighter", Rarity.COMMON, 400, 12),
            new Definition("electrical_tape", Rarity.COMMON, 700, 12),
            new Definition("spark_plug", Rarity.COMMON, 800, 12),
            new Definition("precision_screwdriver_set", Rarity.COMMON, 1_200, 12),
            new Definition("cigarettes", Rarity.COMMON, 900, 12),
            new Definition("wristwatch", Rarity.COMMON, 1_400, 12),
            new Definition("sewing_kit", Rarity.COMMON, 600, 12),
            new Definition("brass_door_handle", Rarity.COMMON, 1_100, 12),
            new Definition("army_radio_tube", Rarity.UNCOMMON, 3_500, 4),
            new Definition("optical_lens_set", Rarity.UNCOMMON, 4_500, 4),
            new Definition("silver_cigarette_case", Rarity.UNCOMMON, 5_000, 4),
            new Definition("pocket_dosimeter", Rarity.UNCOMMON, 6_500, 4),
            new Definition("encrypted_flash_drive", Rarity.UNCOMMON, 7_000, 4),
            new Definition("flight_recorder_module", Rarity.RARE, 16_000, 1),
            new Definition("prototype_night_optics", Rarity.RARE, 22_000, 1),
            new Definition("sealed_research_container", Rarity.RARE, 28_000, 1));

    private static List<Entry> entries = List.of();

    /**
     * Technical junk for toolboxes and spare-part crates: wiring, power,
     * fasteners and field electronics. Pure id sets so loot grouping stays
     * testable without Forge registries.
     */
    private static final java.util.Set<String> TECH_IDS = java.util.Set.of(
            "copper_wire", "battery_pack", "electrical_tape", "spark_plug",
            "precision_screwdriver_set", "army_radio_tube", "optical_lens_set",
            "pocket_dosimeter", "encrypted_flash_drive");

    /** Optic-flavoured junk for weapon crates (lenses, tubes, night optics). */
    private static final java.util.Set<String> WEAPON_JUNK_IDS = java.util.Set.of(
            "optical_lens_set", "army_radio_tube", "prototype_night_optics",
            "precision_screwdriver_set", "electrical_tape");

    /** Medical-flavoured junk for medical crates: dosimeter and sewing kit. */
    private static final java.util.Set<String> MEDICAL_JUNK_IDS = java.util.Set.of(
            "pocket_dosimeter", "sewing_kit", "optical_lens_set");

    /** High-price valuables for safes: cases, recorders, sealed research goods. */
    private static final java.util.Set<String> VALUABLE_IDS = java.util.Set.of(
            "silver_cigarette_case", "encrypted_flash_drive",
            "flight_recorder_module", "prototype_night_optics",
            "sealed_research_container", "optical_lens_set", "pocket_dosimeter");

    /** Cheap everyday items for backpacks, suitcases and generic crates. */
    private static final java.util.Set<String> COMMON_JUNK_IDS = java.util.Set.of(
            "copper_wire", "battery_pack", "lighter", "electrical_tape",
            "spark_plug", "precision_screwdriver_set", "cigarettes",
            "wristwatch", "sewing_kit", "brass_door_handle");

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
                    () -> new Item(new Item.Properties().stacksTo(1).rarity(definition.rarity())));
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

    /** Weighted roll: common 120, uncommon 20 and rare 3 tickets. */
    public static ItemStack randomLoot(RandomSource random) {
        return randomFrom(DEFINITIONS, random);
    }

    /** Weighted roll limited to toolbox-grade technical junk. */
    public static ItemStack randomTechLoot(RandomSource random) {
        return randomFrom(filterDefinitions(TECH_IDS), random);
    }

    /** Weighted roll limited to optic-flavoured weapon-crate junk. */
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

    /** Weighted roll limited to cheap everyday items. */
    public static ItemStack randomCommonLoot(RandomSource random) {
        return randomFrom(filterDefinitions(COMMON_JUNK_IDS), random);
    }

    private static ItemStack randomFrom(List<Definition> pool, RandomSource random) {
        if (pool.isEmpty()) {
            return ItemStack.EMPTY;
        }
        int totalWeight = pool.stream().mapToInt(Definition::weight).sum();
        int ticket = random.nextInt(totalWeight);
        Definition selected = definitionForTicket(pool, ticket);
        for (Entry entry : entries) {
            if (entry.definition() == selected) {
                return new ItemStack(entry.item().get());
            }
        }
        return ItemStack.EMPTY;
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

    static List<Definition> definitions() {
        return DEFINITIONS;
    }
}
