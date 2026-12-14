package com.raidpack.content;

import com.raidpack.ExampleMod;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.registries.RegistryObject;

/** Raid-found kits consumed by the hideout workshop: large for specialization, small for a full branch. */
public final class ModificationKitContent {
    public static final RegistryObject<Item> KIT = ExampleMod.ITEMS.register("modification_kit",
            KitItem::new);
    public static final RegistryObject<Item> SMALL_KIT = ExampleMod.ITEMS.register("small_modification_kit",
            SmallKitItem::new);

    private ModificationKitContent() { }

    public static void register() { }

    public static final class KitItem extends Item {
        private KitItem() {
            super(new Item.Properties().stacksTo(1).rarity(Rarity.RARE));
        }
    }

    public static final class SmallKitItem extends Item {
        private SmallKitItem() {
            super(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON));
        }
    }
}
