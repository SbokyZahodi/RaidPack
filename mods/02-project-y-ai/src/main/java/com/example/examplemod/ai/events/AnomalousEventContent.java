package com.example.examplemod.ai.events;

import com.example.examplemod.ExampleMod;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.RegistryObject;

public final class AnomalousEventContent {
    /** Separate tracking budget for the airborne canopy; ordinary quest bags keep their original range. */
    public static final RegistryObject<EntityType<com.example.examplemod.ai.LootBackpackEntity>> CARGO = ExampleMod.ENTITY_TYPES.register(
            "airdrop_cargo", () -> EntityType.Builder.<com.example.examplemod.ai.LootBackpackEntity>of(
                    com.example.examplemod.ai.LootBackpackEntity::new, MobCategory.MISC)
                    .sized(1.58F, 1.09F).clientTrackingRange(32).updateInterval(3).build("airdrop_cargo"));
    public static final RegistryObject<EntityType<AnomalousDeviceEntity>> DEVICE = ExampleMod.ENTITY_TYPES.register(
            "anomalous_device", () -> EntityType.Builder.<AnomalousDeviceEntity>of(AnomalousDeviceEntity::new, MobCategory.MISC)
                    .sized(1.1F, 1.25F).clientTrackingRange(12).updateInterval(10).build("anomalous_device"));
    public static final RegistryObject<Item> ARTEFACT_CASE = ExampleMod.ITEMS.register("rift_artefact_case",
            () -> new AnomalousContainerItem(false));
    public static final RegistryObject<Item> UNSTABLE_CASE = ExampleMod.ITEMS.register("unstable_artefact_case",
            () -> new AnomalousContainerItem(true));
    private AnomalousEventContent() { }
    public static void register() { RaidEventSounds.register(); }
}
