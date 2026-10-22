package com.example.examplemod.content;

import com.example.examplemod.ExampleMod;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.registries.RegistryObject;

/** Physical armor modification supplies; workshop effects are defined separately. */
public final class ModificationKitContent {
    public static final RegistryObject<Item> KIT = ExampleMod.ITEMS.register("modification_kit",
            KitItem::new);

    private ModificationKitContent() { }

    public static void register() { }

    public static final class KitItem extends Item {
        private KitItem() {
            super(new Item.Properties().stacksTo(1).rarity(Rarity.RARE));
        }
    }
}
