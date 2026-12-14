package com.raidpack.ai.client;

import com.raidpack.ExampleMod;
import com.raidpack.ai.LootBackpackEntity;
import com.raidpack.compat.zcraft.QuestBackpackVisual;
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
    private static final double GROUND_FAR_SQR = 48 * 48;
    private static final double ROPE_FAR_SQR = 72 * 72;
    private static ItemStack cachedStack;

    public LootBackpackRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.35F;
    }

    private static double distSqr(LootBackpackEntity entity) {
        try {
            var at = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double dx = entity.getX() - at.x, dy = entity.getY() - at.y, dz = entity.getZ() - at.z;
            return dx * dx + dy * dy + dz * dz;
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    @Override
    public void render(LootBackpackEntity entity, float entityYaw, float partialTick,
                       PoseStack pose, MultiBufferSource buffers, int packedLight) {
        if (entity.isAirdrop()) {
            boolean shadowPass = com.raidpack.compat.oculus.ShadowPassState.active();
            pose.pushPose();
            pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(entity.getYRot()));
            float landedAge = entity.airdropLandedAge(partialTick);
            float time = entity.airdropAge(partialTick);
            pose.pushPose();
            float airborne = landedAge < 0 ? 1 : (float)Math.exp(-landedAge / 4);
            pose.translate(0, com.raidpack.ai.events.EventPresentation.settle(landedAge), 0);
            pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(airborne * 1.4F * (float)Math.sin(time * .031)));
            pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(airborne * .8F * (float)Math.sin(time * .024 + 1)));
            EventEquipmentMesh.render("air_cargo", pose, buffers, packedLight);
            pose.popPose();
            if (!shadowPass) {
                float inflation = entity.parachuteInflation(partialTick);
                AirdropParachute.render(pose, buffers, packedLight, inflation, time, distSqr(entity) <= ROPE_FAR_SQR);
            }
            pose.popPose();
            if (!shadowPass) {
                EventSceneEffects.cargo(entity, partialTick, pose, buffers, packedLight);
            }
            super.render(entity, entityYaw, partialTick, pose, buffers, packedLight);
            return;
        }
        // Small ground backpacks add negligible shadow detail and drop out past 48 m.
        if (com.raidpack.compat.oculus.ShadowPassState.active() || distSqr(entity) > GROUND_FAR_SQR) {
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
    public boolean shouldRender(LootBackpackEntity entity, net.minecraft.client.renderer.culling.Frustum frustum,
                                double x, double y, double z) {
        if (!entity.isAirdrop()) return super.shouldRender(entity, frustum, x, y, z);
        return entity.shouldRender(x,y,z) && frustum.isVisible(entity.getBoundingBox().inflate(5, 8, 5));
    }

    @Override
    public ResourceLocation getTextureLocation(LootBackpackEntity entity) {
        return new ResourceLocation(ExampleMod.MODID, "textures/item/loot_backpack.png");
    }
}
