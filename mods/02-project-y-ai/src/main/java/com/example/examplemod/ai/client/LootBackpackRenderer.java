package com.example.examplemod.ai.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.LootBackpackEntity;
import com.example.examplemod.compat.zcraft.QuestBackpackVisual;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** Uses a compact ZCraft black backpack for the stash quest and the legacy model otherwise. */
public final class LootBackpackRenderer extends EntityRenderer<LootBackpackEntity> {
    private static ItemStack cachedStack;
    private static ItemStack dropStack;

    public LootBackpackRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.35F;
    }

    @Override
    public void render(LootBackpackEntity entity, float entityYaw, float partialTick,
                       PoseStack pose, MultiBufferSource buffers, int packedLight) {
        if (entity.isAirdrop()) {
            if (dropStack == null) {
                var id = new ResourceLocation("zcraft_decorations", "sfz_daxingwuqixiang");
                var item = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(id);
                dropStack = item == null || item == net.minecraft.world.item.Items.AIR
                        ? new ItemStack(net.minecraft.world.level.block.Blocks.CHEST) : new ItemStack(item);
            }
            AirdropParachute.render(pose, buffers, packedLight, entity.parachuteInflation(partialTick));
            pose.pushPose();
            pose.translate(0, .28, 0);
            pose.scale(1.5F, 1.5F, 1.5F);
            Minecraft.getInstance().getItemRenderer().renderStatic(dropStack, ItemDisplayContext.FIXED,
                    packedLight, OverlayTexture.NO_OVERLAY, pose, buffers, entity.level(), entity.getId());
            pose.popPose();
            super.render(entity, entityYaw, partialTick, pose, buffers, packedLight);
            return;
        }
        // questId stays on the server; select the client model from synced entity data.
        if (entity.usesStashRaidVisual()) {
            if (QuestBackpackVisual.render(pose, buffers, packedLight, entityYaw)) {
                super.render(entity, entityYaw, partialTick, pose, buffers, packedLight);
                return;
            }
        }
        pose.pushPose();
        pose.translate(0.0D, 0.18D, 0.0D);
        pose.scale(1.45F, 1.45F, 1.45F);
        // The item never varies: reuse one stack instead of allocating per frame.
        ItemStack stack = cachedStack;
        if (stack == null) cachedStack = stack = new ItemStack(ExampleMod.LOOT_BACKPACK_ITEM.get());
        Minecraft.getInstance().getItemRenderer().renderStatic(
                stack, ItemDisplayContext.GROUND,
                LightTexture.FULL_BRIGHT,
                OverlayTexture.NO_OVERLAY, pose, buffers, entity.level(), entity.getId());
        pose.popPose();
        super.render(entity, entityYaw, partialTick, pose, buffers, packedLight);
    }

    @Override
    public ResourceLocation getTextureLocation(LootBackpackEntity entity) {
        return new ResourceLocation(ExampleMod.MODID, "textures/item/loot_backpack.png");
    }
}
