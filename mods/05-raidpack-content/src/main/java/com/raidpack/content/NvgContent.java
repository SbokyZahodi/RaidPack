package com.raidpack.content;

import com.raidpack.ExampleMod;
import com.raidpack.inventory.HeadlampItem;
import com.raidpack.inventory.HeadlampProfile;
import com.raidpack.inventory.NvgItem;
import com.raidpack.inventory.NvgProfile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.RegistryObject;

/** Wearable head devices (night-vision goggles and headlamps); slot storage and rendering live in core. */
public final class NvgContent {
    public static final RegistryObject<Item> MAKESHIFT_NVG = ExampleMod.ITEMS.register(
            "makeshift_nvg", () -> new GogglesItem(NvgProfile.MAKESHIFT));
    public static final RegistryObject<Item> HEADLAMP = ExampleMod.ITEMS.register(
            "headlamp", () -> new HeadlampDeviceItem(HeadlampProfile.STALKER_LED));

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

    public static final class HeadlampDeviceItem extends Item implements HeadlampItem {
        private final HeadlampProfile profile;

        public HeadlampDeviceItem(HeadlampProfile profile) {
            super(new Item.Properties().stacksTo(1));
            this.profile = profile;
        }

        @Override
        public HeadlampProfile headlampProfile(ItemStack stack) {
            return profile;
        }
    }
}
