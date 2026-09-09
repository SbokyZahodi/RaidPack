package com.example.examplemod.content;

import com.example.examplemod.ExampleMod;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.RegistryObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Registration catalog for the 28 wearable OFT Legacy armor suits. */
public final class LegacyArmorContent {
    public static final List<LegacyArmorDefinition> DEFINITIONS = List.of(
            new LegacyArmorDefinition("abo", "АБО", "abo", "abo_diff.png", "abo.png"),
            new LegacyArmorDefinition("alba_h", "Альба H", "alba_h", "alba_h.png", "alba_h.png"),
            new LegacyArmorDefinition("alba_l", "Альба L", "alba_l", "alba_l.png", "alba_l.png"),
            new LegacyArmorDefinition("alba_m", "Альба M", "alba_m", "albam_diff.png", "alba_m.png"),
            new LegacyArmorDefinition("albatros_scout", "Альбатрос — разведчик", "albatros_scout", "albatros_scout_diff.png", "albatros_scout.png"),
            new LegacyArmorDefinition("altyn", "Алтын", "altyn", "altyn_diff.png", "altyn.png"),
            new LegacyArmorDefinition("ao1", "АО-1", "ao1", "ao1_diff.png", "ao1.png"),
            new LegacyArmorDefinition("ao2", "АО-2", "ao2", "ao2_diff.png", "ao2.png"),
            new LegacyArmorDefinition("ao3", "АО-3", "ao3", "ao3_diff.png", "ao3.png"),
            new LegacyArmorDefinition("ao4", "АО-4", "ao4", "ao4_diff.png", "ao4.png"),
            new LegacyArmorDefinition("ao5", "АО-5", "ao5", "ao5_diff.png", "ao5.png"),
            new LegacyArmorDefinition("atlas", "Атлас", "atlas", "atlas_diff.png", "atlas.png"),
            new LegacyArmorDefinition("berill", "Берилл", "berill", "berill_diff.png", "berill.png"),
            new LegacyArmorDefinition("bover", "Боец в ОВЕР", "bover", "bover_diff.png", "bover.png"),
            new LegacyArmorDefinition("bover_balon", "Боец в ОВЕР — баллон", "bover", "bover_diff.png", "bover_balon.png"),
            new LegacyArmorDefinition("bronj", "Бронежилет", "bronj", "bronj_diff.png", "bronj.png"),
            new LegacyArmorDefinition("bulat", "Булат", "bulat", "bulat_diff.png", "bulat.png"),
            new LegacyArmorDefinition("dio", "ДИО", "dio", "dio_diff.png", "dio.png"),
            new LegacyArmorDefinition("gorka", "Горка", "gorka", "gorka.png", "gorka.png"),
            new LegacyArmorDefinition("kyrtka", "Куртка", "kyrtka", "kyrtka_layer_1.png", "kyrtka.png"),
            new LegacyArmorDefinition("legion", "Легион", "legion", "legion_diff.png", "legion.png"),
            new LegacyArmorDefinition("ozk", "ОЗК", "ozk", "ozk_diff.png", "ozk.png"),
            new LegacyArmorDefinition("rigel", "Ригель", "rigel", "world_diff.png", "rigel.png"),
            new LegacyArmorDefinition("seva", "СЕВА", "seva", "seva_diff.png", "seva.png"),
            new LegacyArmorDefinition("tonga", "Тонга", "tonga", "tonga.png", "tonga.png"),
            new LegacyArmorDefinition("zarya", "Заря", "zarya", "zarya_diff.png", "zarya.png"),
            new LegacyArmorDefinition("zivcas", "ZIVCAS", "zivcas", "zivcas.png", "zivcas.png"),
            new LegacyArmorDefinition("zseva", "Z-СЕВА", "zseva", "zseva_diff.png", "placeholder.png")
    );

    private static final Map<String, RegistryObject<LegacyArmorItem>> ARMOR_ITEMS = new LinkedHashMap<>();

    public static final RegistryObject<CreativeModeTab> ARMOR_TAB =
            ExampleMod.CREATIVE_MODE_TABS.register("legacy_armor", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.examplemod.legacy_armor"))
                    .icon(() -> Items.IRON_CHESTPLATE.getDefaultInstance())
                    .displayItems((parameters, output) -> ARMOR_ITEMS.values().stream()
                            .map(RegistryObject::get)
                            .forEach(output::accept))
                    .build());

    private LegacyArmorContent() {
    }

    public static void register() {
        if (!ARMOR_ITEMS.isEmpty()) {
            return;
        }
        for (LegacyArmorDefinition definition : DEFINITIONS) {
            String registryId = "legacy_armor_" + definition.id();
            ARMOR_ITEMS.put(definition.id(), ExampleMod.ITEMS.register(registryId,
                    () -> new LegacyArmorItem(definition)));
        }
    }

    public static Map<String, RegistryObject<LegacyArmorItem>> armorItems() {
        return Collections.unmodifiableMap(ARMOR_ITEMS);
    }

    /** Finds the suit definition by id, or {@code null} when unknown. */
    public static LegacyArmorDefinition definition(String id) {
        if (id == null) {
            return null;
        }
        for (LegacyArmorDefinition definition : DEFINITIONS) {
            if (definition.id().equals(id)) {
                return definition;
            }
        }
        return null;
    }
}
