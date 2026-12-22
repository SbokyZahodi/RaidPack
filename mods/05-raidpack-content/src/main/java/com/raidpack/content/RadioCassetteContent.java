package com.raidpack.content;

import com.raidpack.ExampleMod;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.registries.RegistryObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Collectible music cassettes found during raids and loaded into a level 2+
 * hideout radio station to permanently unlock additional playlist tracks.
 * Tracks 0..2 are built into the receiver; tracks 3..9 drop as cassettes.
 */
public final class RadioCassetteContent {
    public static final int DEFAULT_UNLOCKED_MASK = 0b0000000111; // tracks 0, 1, 2
    public static final int FENCE_PRICE = 4_500;

    public record Definition(int trackIndex, String id, String trackKey) { }

    public record Entry(Definition definition, RegistryObject<Item> item) { }

    public static final class CassetteItem extends Item {
        private final Definition definition;

        private CassetteItem(Definition definition) {
            super(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON));
            this.definition = definition;
        }

        public int trackIndex() {
            return definition.trackIndex();
        }

        public String trackKey() {
            return definition.trackKey();
        }
    }

    public static final List<Definition> DEFINITIONS = List.of(
            new Definition(3, "radio_cassette_vladimir_central", "g2.radio.track.mikhail_krug_vladimir_central"),
            new Definition(4, "radio_cassette_shira_abakan", "g2.radio.track.pyatiletka_shira_abakan"),
            new Definition(5, "radio_cassette_alliance_at_dawn", "g2.radio.track.alliance_at_dawn"),
            new Definition(6, "radio_cassette_kino_blood_group", "g2.radio.track.kino_blood_group"),
            new Definition(7, "radio_cassette_firelake_time_to_live", "g2.radio.track.firelake_time_to_live"),
            new Definition(8, "radio_cassette_dispetcher_2000_bucks", "g2.radio.track.dispetcher_2000_bucks"),
            new Definition(9, "radio_cassette_vodkasalo_choice", "g2.radio.track.vodkasalo_choice"));

    private static List<Entry> entries = List.of();

    private RadioCassetteContent() { }

    public static void register() {
        if (!entries.isEmpty()) return;
        List<Entry> registered = new ArrayList<>(DEFINITIONS.size());
        for (Definition def : DEFINITIONS) {
            RegistryObject<Item> item = ExampleMod.ITEMS.register(def.id(), () -> new CassetteItem(def));
            registered.add(new Entry(def, item));
        }
        entries = Collections.unmodifiableList(registered);
    }

    public static List<Entry> entries() {
        return entries;
    }

    public static boolean isCassette(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof CassetteItem;
    }

    public static int trackIndex(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return -1;
        return stack.getItem() instanceof CassetteItem cassette ? cassette.trackIndex() : -1;
    }

    public static ItemStack randomCassette(RandomSource random) {
        if (entries.isEmpty()) return ItemStack.EMPTY;
        Entry pick = entries.get(random.nextInt(entries.size()));
        return new ItemStack(pick.item().get());
    }
}
