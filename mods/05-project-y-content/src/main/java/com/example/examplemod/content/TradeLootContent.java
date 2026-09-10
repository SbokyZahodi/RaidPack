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
        int totalWeight = DEFINITIONS.stream().mapToInt(Definition::weight).sum();
        Definition selected = definitionForTicket(random.nextInt(totalWeight));
        for (Entry entry : entries) {
            if (entry.definition() == selected) {
                return new ItemStack(entry.item().get());
            }
        }
        return ItemStack.EMPTY;
    }

    static Definition definitionForTicket(int ticket) {
        for (Definition definition : DEFINITIONS) {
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
