package com.example.examplemod.inventory;

import com.example.examplemod.ExampleMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import java.util.HashMap;
import java.util.Map;

/** Registrations shared by the client foley player and runtime asset generator. */
public final class LootFoleySounds {
    private static final DeferredRegister<SoundEvent> EVENTS = DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, ExampleMod.MODID);
    private static final Map<String, RegistryObject<SoundEvent>> SOUNDS = new HashMap<>();
    static {
        for (LootSoundProfile profile : LootSoundProfile.values()) {
            for (int ticks : LootSoundProfile.DURATIONS) add("loot_foley_search_" + profile.key() + "_" + ticks);
        }
        for (LootItemMaterial material : LootItemMaterial.values()) add("loot_foley_item_" + material.key());
        for (ItemPickupCatalog.Definition definition : ItemPickupCatalog.definitions()) add("item_pickup_" + definition.key());
    }

    private LootFoleySounds() { }
    private static void add(String key) {
        SOUNDS.put(key, EVENTS.register(key, () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, key))));
    }
    public static void register(IEventBus bus) { EVENTS.register(bus); }
    public static SoundEvent search(LootSoundProfile profile, int ticks) {
        return SOUNDS.get("loot_foley_search_" + profile.key() + "_" + ticks).get();
    }
    public static SoundEvent item(LootItemMaterial material) {
        return SOUNDS.get("loot_foley_item_" + material.key()).get();
    }
    public static SoundEvent pickup(String key) {
        return SOUNDS.get("item_pickup_" + key).get();
    }
}
