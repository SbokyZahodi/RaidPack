package com.example.examplemod.content;

import com.example.examplemod.ExampleMod;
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
 * Artefacts adapted from the StalCraft reference client ({@code stalcraft_pre}).
 *
 * <p>Inventory icons come from {@code stalker/textures/items/artefacts/*.mic}
 * converted to PNG with {@code sc-file} ({@code .mic} is a PNG with a replaced
 * 8-byte signature) and remain in {@code textures/item/artefact/} as flat
 * fallbacks. The 3D sources ({@code stalker/models/artefacts/*.mcsa} +
 * {@code *.ol} textures) are baked by {@code _dev/tools/bake-artefact-obj.py}
 * into {@code forge:obj} item models ({@code models/item/artefact_<id>.json} +
 * {@code models/item/artefacts/<id>.obj/.mtl} +
 * {@code textures/models/artefacts/<id>[__<mat>].png}); all 34 artefacts use
 * 3D models, {@code dist*} refraction shells become translucent glass maps,
 * and texture-less materials stay flat {@code Kd} colours.</p>
 *
 * <p>Icon-to-artefact mapping is provisional (the reference {@code .t} configs
 * are encrypted, so numeric icon ids like {@code 11000.mic} cannot be resolved
 * automatically): icons are assigned by anomaly group in sorted order, see
 * {@code _dev/tools/import-artefacts.ps1}. Swapping an icon is just replacing
 * one PNG in {@code textures/item/artefact/}.</p>
 */
public final class ArtefactContent {
    public record Definition(String id, Rarity rarity, int price) {
    }

    public record Entry(Definition definition, RegistryObject<Item> item) {
    }

    private static final List<Definition> DEFINITIONS = List.of(
            // Electra group (icons 11000-11004)
            new Definition("batareyka", Rarity.COMMON, 2_500),
            new Definition("bengal", Rarity.COMMON, 2_000),
            new Definition("moonlight", Rarity.COMMON, 3_000),
            new Definition("snejinka", Rarity.COMMON, 2_800),
            new Definition("vspyshka_electra", Rarity.COMMON, 3_200),
            // Jarka group (icons 11050-11055)
            new Definition("kaplya", Rarity.COMMON, 2_200),
            new Definition("mamybusi", Rarity.COMMON, 3_500),
            new Definition("ogneny_shar", Rarity.COMMON, 3_000),
            new Definition("plamya", Rarity.COMMON, 2_600),
            new Definition("solnce", Rarity.COMMON, 3_400),
            new Definition("vslezy", Rarity.COMMON, 2_400),
            // Carousel group (icons 11100-11105)
            new Definition("dusha", Rarity.UNCOMMON, 6_500),
            new Definition("gnilec", Rarity.UNCOMMON, 5_500),
            new Definition("jelch_kamnya", Rarity.UNCOMMON, 6_000),
            new Definition("krov_kamnya", Rarity.UNCOMMON, 7_000),
            new Definition("lomot_masa", Rarity.UNCOMMON, 5_200),
            new Definition("prujina", Rarity.UNCOMMON, 7_500),
            // Kissel group (icons 11150-11157)
            new Definition("plenka", Rarity.UNCOMMON, 5_000),
            new Definition("puzir", Rarity.UNCOMMON, 5_800),
            new Definition("sliz", Rarity.UNCOMMON, 5_400),
            new Definition("sliznyak", Rarity.UNCOMMON, 6_200),
            new Definition("slyda", Rarity.UNCOMMON, 5_600),
            new Definition("studen", Rarity.UNCOMMON, 6_800),
            new Definition("svetlyak", Rarity.UNCOMMON, 7_200),
            new Definition("ulitka", Rarity.UNCOMMON, 6_000),
            // Puh group (icon 11200)
            new Definition("koluchka", Rarity.COMMON, 1_800),
            // Trump group (icons 11250-11252)
            new Definition("kametsvet", Rarity.RARE, 15_000),
            new Definition("meduza", Rarity.RARE, 14_000),
            new Definition("night_star", Rarity.RARE, 20_000),
            // Voronka group (icons 11300-11303) + crystal (11304)
            new Definition("goldfish", Rarity.RARE, 18_000),
            new Definition("gravi", Rarity.RARE, 16_000),
            new Definition("vivert", Rarity.RARE, 13_000),
            new Definition("yantar", Rarity.RARE, 17_000),
            new Definition("kristal", Rarity.EPIC, 30_000));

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
                    .displayItems((parameters, output) -> entries().stream()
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

    /**
     * Rare and epic artefacts only: the safe-crate bonus roll. Pure metadata,
     * safe to call in unit tests without Forge registries.
     */
    static List<Definition> rareDefinitions() {
        List<Definition> rare = new ArrayList<>();
        for (Definition definition : DEFINITIONS) {
            if (definition.rarity() == Rarity.RARE || definition.rarity() == Rarity.EPIC) {
                rare.add(definition);
            }
        }
        return Collections.unmodifiableList(rare);
    }

    /**
     * Uniform roll of one rare/epic artefact, or {@link ItemStack#EMPTY} when
     * the registry entries are absent (unit tests) or the roll misses.
     */
    public static ItemStack randomRareLoot(net.minecraft.util.RandomSource random) {
        List<Definition> rare = rareDefinitions();
        if (rare.isEmpty() || entries.isEmpty()) {
            return ItemStack.EMPTY;
        }
        Definition selected = rare.get(random.nextInt(rare.size()));
        for (Entry entry : entries) {
            if (entry.definition() == selected) {
                return new ItemStack(entry.item().get());
            }
        }
        return ItemStack.EMPTY;
    }

    static List<Definition> definitions() {
        return DEFINITIONS;
    }
}
