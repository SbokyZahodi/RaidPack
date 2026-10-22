package com.example.examplemod.compat.zcraft;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.registries.ForgeRegistries;

/** Optional ZCraft model for the stash quest; the entity remains the loot container. */
public final class QuestBackpackVisual {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static final ResourceLocation MODEL_BLOCK =
            new ResourceLocation("zcraft_decorations", "sfz_heisebeibao_2");
    private static boolean reported;

    private QuestBackpackVisual() {
    }

    public static boolean render(PoseStack pose, MultiBufferSource buffers, int packedLight, float yaw) {
        Block block = ForgeRegistries.BLOCKS.getValue(MODEL_BLOCK);
        if (block == null || block == Blocks.AIR) {
            report("ZCraft black backpack block is not registered: " + MODEL_BLOCK
                    + " — the quest stash keeps the legacy trader bag visual.");
            return false;
        }
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-yaw));
        pose.scale(0.8F, 0.8F, 0.8F);
        // The lying model spans x=2..15, y=0..6, z=2..14 model pixels.
        // Centre it on the entity and keep its bottom on the ground.
        pose.translate(-8.5D / 16.0D, 0.0D, -0.5D);
        try {
            Minecraft.getInstance().getBlockRenderer().renderSingleBlock(
                    block.defaultBlockState(), pose, buffers, packedLight, OverlayTexture.NO_OVERLAY);
            report("quest stash renders the ZCraft black backpack: " + MODEL_BLOCK);
        } catch (RuntimeException error) {
            LOGGER.error("[ProjectY][stash_visual] failed to render the ZCraft backpack; "
                    + "falling back to the legacy trader bag", error);
            pose.popPose();
            return false;
        }
        pose.popPose();
        return true;
    }

    /** Logs the resolution outcome once per session so latest.log stays readable. */
    private static synchronized void report(String outcome) {
        if (reported) {
            return;
        }
        reported = true;
        LOGGER.info("[ProjectY][stash_visual] " + outcome);
    }
}
