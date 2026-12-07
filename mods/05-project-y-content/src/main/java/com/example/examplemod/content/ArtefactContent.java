package com.example.examplemod.content;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.artefact.ArtefactItem;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.registries.RegistryObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Artefacts adapted from the StalCraft reference clients.
 *
 * <p>The inventory icon of every artefact is a flat PNG in
 * {@code textures/item/artefact/<id>.png}. Icons from the 2019 source are
 * resolved directly from item definitions. The item models are flat
 * ({@code minecraft:item/generated} to {@code examplemod:item/artefact/<id>}).</p>
 *
 * <p>In the world the same item uses its baked 3D mesh: the
 * {@code forge:obj} model from {@code models/item/artefacts/<id>.json} is
 * selected by {@code client/ArtefactModels} for every display context except
 * the GUI, so dropped artefacts, item frames and the item in hand keep the
 * original geometry. The 3D sources ({@code stalker/models/artefacts/*.mcsa} +
 * {@code *.ol} textures) are baked by {@code _dev/tools/bake-artefact-obj.py}
 * into {@code models/item/artefacts/<id>.obj/.mtl} and
 * {@code textures/models/artefacts/<id>[__<mat>].png}. Unsupported {@code dist*}
 * refraction shells are omitted so they cannot hide the visible core; the
 * original normal maps help reconstruct colour-only materials.</p>
 */
public final class ArtefactContent {
    public record Definition(String id, Rarity rarity, int price) {
    }

    public record Entry(Definition definition, RegistryObject<Item> item) {
    }

    private static final List<Definition> DEFINITIONS = ArtefactCatalog.entries().stream()
            .map(entry -> new Definition(entry.id(), Rarity.valueOf(entry.tier().name()), entry.price()))
            .toList();

    private static RegistryObject<CreativeModeTab> artefactTab;

    /**
     * Registers the creative tab. Called once from {@link ExampleMod} during
     * mod construction; kept separate from {@link #register()} so class
     * loading stays free of Forge registries and pure unit tests can read
     * {@link #rareDefinitions()} without bootstrapping the game.
     */
    public static synchronized RegistryObject<CreativeModeTab> registerTab() {
        if (artefactTab == null) {
            artefactTab = ExampleMod.CREATIVE_MODE_TABS.register("artefacts", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.examplemod.artefacts"))
                    .icon(() -> Items.NETHER_STAR.getDefaultInstance())
                    .displayItems((parameters, output) -> lootEntries().stream()
                            .map(Entry::item)
                            .map(RegistryObject::get)
                            .forEach(output::accept))
                    .build());
        }
        return artefactTab;
    }

    private static List<Entry> entries = List.of();

    private ArtefactContent() {
    }

    /** Must run before the shared item deferred register is attached to the mod bus. */
    public static void register() {
        if (!entries.isEmpty()) {
            return;
        }
        List<Entry> registered = new ArrayList<>(DEFINITIONS.size());
        for (Definition definition : DEFINITIONS) {
            RegistryObject<Item> item = ExampleMod.ITEMS.register("artefact_" + definition.id(),
                    () -> new ArtefactItem(new Item.Properties().stacksTo(1).rarity(definition.rarity()),
                            ArtefactCatalog.entry(definition.id())));
            registered.add(new Entry(definition, item));
        }
        entries = Collections.unmodifiableList(registered);
    }

    public static List<Entry> entries() {
        return entries;
    }

    public static List<Entry> lootEntries() {
        return entries.stream()
                .filter(entry -> ArtefactCatalog.availableAsLoot(entry.definition().id()))
                .toList();
    }

    public static int price(Item item) {
        for (Entry entry : entries) {
            if (item == entry.item().get()) {
                return entry.definition().price();
            }
        }
        return 0;
    }

    /**
     * Rare and epic artefacts only: the safe-crate bonus roll. Pure metadata,
     * safe to call in unit tests without Forge registries.
     */
    static List<Definition> rareDefinitions() {
        List<Definition> rare = new ArrayList<>();
        for (Definition definition : DEFINITIONS) {
            if (ArtefactCatalog.availableAsLoot(definition.id())
                    && (definition.rarity() == Rarity.RARE || definition.rarity() == Rarity.EPIC)) {
                rare.add(definition);
            }
        }
        return Collections.unmodifiableList(rare);
    }

    /**
     * Price-weighted roll of one rare/epic artefact, or {@link ItemStack#EMPTY} when
     * the registry entries are absent (unit tests) or the roll misses.
     */
    public static ItemStack randomRareLoot(net.minecraft.util.RandomSource random) {
        List<Definition> rare = rareDefinitions();
        if (rare.isEmpty() || entries.isEmpty()) {
            return ItemStack.EMPTY;
        }
        int totalWeight = rare.stream().mapToInt(value -> ArtefactCatalog.entry(value.id()).weight()).sum();
        Definition selected = rareDefinitionForTicket(random.nextInt(totalWeight));
        for (Entry entry : entries) {
            if (entry.definition() == selected) {
                return ArtefactItem.createFind(entry.item().get(), random);
            }
        }
        return ItemStack.EMPTY;
    }

    static List<Definition> definitions() {
        return DEFINITIONS;
    }

    static Definition rareDefinitionForTicket(int ticket) {
        for (Definition definition : rareDefinitions()) {
            ticket -= ArtefactCatalog.entry(definition.id()).weight();
            if (ticket < 0) {
                return definition;
            }
        }
        throw new IllegalArgumentException("Rare artefact ticket outside pool");
    }
}
