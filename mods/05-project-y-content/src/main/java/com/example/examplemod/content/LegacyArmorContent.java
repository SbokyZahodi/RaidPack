package com.example.examplemod.content;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.armor.ArmorStats;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.RegistryObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Registration catalog for existing and imported wearable armor suits.
 * Balance numbers live in {@link LegacyArmorBalance} (pure data, unit
 * tested); this class only registers items and feeds the shared
 * {@link ArmorStats} registry.
 */
public final class LegacyArmorContent {
    /** Suit data; see {@link LegacyArmorBalance} for the balance rationale. */
    public static final List<LegacyArmorDefinition> DEFINITIONS = LegacyArmorBalance.DEFINITIONS;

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
        for (LegacyArmorDefinition definition : DEFINITIONS) {
            ArmorStats.register(definition.id(), definition.stats());
        }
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
        return LegacyArmorBalance.definition(id);
    }
}
