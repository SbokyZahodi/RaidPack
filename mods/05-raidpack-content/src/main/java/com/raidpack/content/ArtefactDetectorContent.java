package com.raidpack.content;

import com.raidpack.ExampleMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.RegistryObject;

/** Device items; proximity sensing belongs to the Zone module. */
public final class ArtefactDetectorContent {
    // Keep the original registry ID so existing saves and trade offers retain the renamed Pisklya.
    public static final RegistryObject<Item> OTKLIK = ExampleMod.ITEMS.register(
            "detector_otklik", () -> new Item(new Item.Properties().stacksTo(1)));

    public static final RegistryObject<Item> RADAR = ExampleMod.ITEMS.register(
            "detector_radar", () -> new RadarDetectorItem(new Item.Properties().stacksTo(1)));

    public static final RegistryObject<SoundEvent> OTKLIK_BEEP = sound("otklik_beep");
    public static final RegistryObject<SoundEvent> RADAR_POWER_ON = sound("radar_power_on");
    public static final RegistryObject<SoundEvent> RADAR_PING = sound("radar_ping");
    public static final RegistryObject<SoundEvent> RADAR_PING_RARE = sound("radar_ping_rare");

    private ArtefactDetectorContent() { }

    private static RegistryObject<SoundEvent> sound(String name) {
        return ExampleMod.SOUND_EVENTS.register(name,
                () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, name)));
    }

    public static boolean isAnyDetector(net.minecraft.world.item.ItemStack stack) {
        return stack.is(OTKLIK.get()) || stack.is(RADAR.get());
    }

    /** Load before the shared item register is attached to the mod bus. */
    public static void register() { }
}
