package com.example.examplemod.compat.zcraft;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Light emission levels for ZCraft Decorations light fixtures.
 *
 * <p>ZCraft registers its blocks through {@code ModelBasedFacingBlock} without a
 * {@code lightLevel} property, so lamps and campfires emit 0 light by default.
 * An optional Forge coremod delegates {@code IForgeBlock.getLightEmission} here.</p>
 */
public final class ZcraftLight {
    private ZcraftLight() {
    }

    /** Called by the injected Forge {@code getLightEmission} hook on both logical sides. */
    public static int lightEmission(BlockState state) {
        if (state == null) {
            return 0;
        }
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        return id == null ? 0 : lightLevelForBlockId(id.toString());
    }

    /** Returns the emitted block light level (0..15) for a full registry id. */
    public static int lightLevelForBlockId(String blockId) {
        if (blockId == null) {
            return 0;
        }
        return switch (blockId) {
            case "zcraft_decorations:deng_1",
                    "zcraft_decorations:deng_3",
                    "zcraft_decorations:tan_zhao_deng_1",
                    "zcraft_decorations:lu_deng_3",
                    "zcraft_decorations:sfz_gouhuo",
                    "zcraft_decorations:sfz_zhaomingsheshi" -> 15;
            case "zcraft_decorations:sfz_taidenggao" -> 14;
            case "zcraft_decorations:sfz_taidengai" -> 13;
            case "zcraft_decorations:sfz_yingguangbang",
                    "zcraft_decorations:sfz_jingdeng",
                    "zcraft_decorations:sfz_jingdeng_2" -> 10;
            default -> 0;
        };
    }
}
