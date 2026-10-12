package com.example.examplemod.content;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.compat.tacz.WeaponLightBlock;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.registries.RegistryObject;

public final class WeaponFlashlightContent {
    // Retain the registry ID so previously saved light blocks can clean themselves up.
    // Open Lights now owns all flashlight rendering; no code creates these blocks.
    public static final RegistryObject<Block> LIGHT = ExampleMod.BLOCKS.register("weapon_flashlight_light", WeaponLightBlock::new);

    private WeaponFlashlightContent() { }

    /** Force registration before the shared block register is attached to the mod bus. */
    public static void register() { }
}
