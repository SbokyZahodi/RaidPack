package com.example.examplemod.content;

import com.example.examplemod.ExampleMod;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.RegistryObject;

public final class ConstructionTools {
    public static final RegistryObject<Item> SLEDGEHAMMER = ExampleMod.ITEMS.register(
            "construction_sledgehammer", () -> new Item(new Item.Properties().stacksTo(1)));

    private ConstructionTools() { }
    public static void register() { }
}
