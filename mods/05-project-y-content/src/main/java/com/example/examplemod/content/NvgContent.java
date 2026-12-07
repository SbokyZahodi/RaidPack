package com.example.examplemod.content;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.NvgItem;
import com.example.examplemod.inventory.NvgProfile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.RegistryObject;

/** Wearable night-vision devices; slot storage and rendering live in core. */
public final class NvgContent {
    public static final RegistryObject<Item> MAKESHIFT_NVG = ExampleMod.ITEMS.register(
            "makeshift_nvg", () -> new GogglesItem(NvgProfile.MAKESHIFT));

    private NvgContent() {
    }

    /** Load before the shared item register is attached to the mod bus. */
    public static void register() {
    }

    public static final class GogglesItem extends Item implements NvgItem {
        private final NvgProfile profile;

        public GogglesItem(NvgProfile profile) {
            super(new Item.Properties().stacksTo(1));
            this.profile = profile;
        }

        @Override
        public NvgProfile nvgProfile(ItemStack stack) {
            return profile;
        }
    }
}
