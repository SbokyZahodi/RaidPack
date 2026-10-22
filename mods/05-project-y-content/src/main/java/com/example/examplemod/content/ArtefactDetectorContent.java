package com.example.examplemod.content;

import com.example.examplemod.ExampleMod;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.RegistryObject;

/** Device items; proximity sensing belongs to the Zone module. */
public final class ArtefactDetectorContent {
    // Keep the original registry ID so existing saves and trade offers retain the renamed Pisklya.
    public static final RegistryObject<Item> OTKLIK = ExampleMod.ITEMS.register(
            "detector_otklik", () -> new Item(new Item.Properties().stacksTo(1)));

    private ArtefactDetectorContent() { }

    /** Load before the shared item register is attached to the mod bus. */
    public static void register() { }
}
