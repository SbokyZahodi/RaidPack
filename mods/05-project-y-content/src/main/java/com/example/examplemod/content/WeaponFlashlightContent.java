package com.example.examplemod.content;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.compat.tacz.WeaponLightBlock;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.registries.RegistryObject;

public final class WeaponFlashlightContent {
    // Keep the same registry ID for native transient lights and old-save cleanup.
    public static final RegistryObject<Block> LIGHT = ExampleMod.BLOCKS.register("weapon_flashlight_light", WeaponLightBlock::new);

    private WeaponFlashlightContent() { }

    /** Force registration before the shared block register is attached to the mod bus. */
    public static void register() { }
}
