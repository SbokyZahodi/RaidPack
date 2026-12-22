package com.raidpack.hideout.client;

import com.raidpack.client.ArmorPlayerSkin;
import com.raidpack.content.LegacyArmorItem;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Existing suit geometry on a neutral standing pose; upgrades never add model parts. */
public final class WorkshopArmorFigure {
    private static PlayerModel<?> pose;
    private WorkshopArmorFigure() { }
    public static void draw(GuiGraphics g, ItemStack stack, int centerX, int feetY, int height) {
        draw(g, stack, centerX, feetY, height, -12.0F, 0.0F);
    }

    public static void draw(GuiGraphics g, ItemStack stack, int centerX, int feetY, int height,
                            float yawDegrees, float timeSec) {
        if (!(stack.getItem() instanceof LegacyArmorItem item)) return;
        Minecraft mc = Minecraft.getInstance();
        if (pose == null) pose = new PlayerModel<>(mc.getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
        pose.setAllVisible(true);
        pose.young = false; pose.crouching = false; pose.swimAmount = 0; pose.attackTime = 0;
        pose.head.resetPose(); pose.body.resetPose(); pose.hat.resetPose();
        pose.leftArm.resetPose(); pose.rightArm.resetPose(); pose.leftLeg.resetPose(); pose.rightLeg.resetPose();
        float breathe = timeSec > 0.0F ? (float) Math.sin(timeSec * 1.6F) : 0.0F;
        pose.head.xRot = breathe * 0.022F;
        pose.hat.copyFrom(pose.head);
        pose.leftArm.zRot = -.08F - breathe * 0.014F;
        pose.rightArm.zRot = .08F + breathe * 0.014F;
        pose.leftArm.xRot = -breathe * 0.02F;
        pose.rightArm.xRot = breathe * 0.02F;
        var model = ArmorPlayerSkin.model(item);
        model.setPoseSource(pose); model.setDetailGroupsEnabled(true);
        g.flush(); g.pose().pushPose();
        float[] previousColor = RenderSystem.getShaderColor().clone();
        try {
            float scale = height / (35F / 16);
            g.pose().translate(centerX, feetY, 100);
            g.pose().scale(scale, scale, -scale);
            g.pose().mulPose(Axis.ZP.rotationDegrees(180));
            g.pose().mulPose(Axis.YP.rotationDegrees(yawDegrees));
            g.pose().scale(-1, -1, 1); g.pose().translate(0, -1.5, 0);
            Lighting.setupForEntityInInventory(); RenderSystem.enableDepthTest(); RenderSystem.depthMask(true);
            RenderSystem.clearDepth(1); RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, false);
            var buffers = mc.renderBuffers().bufferSource();
            ResourceLocation texture = new ResourceLocation("raidpack", item.definition().textureResourcePath());
            RenderSystem.setShaderLights(new org.joml.Vector3f(.25F, .7F, 1).normalize(), new org.joml.Vector3f(-.7F, .3F, 1).normalize());
            RenderSystem.setShaderColor(1.55F, 1.55F, 1.55F, 1);
            model.renderPreview(g.pose(), buffers.getBuffer(RenderType.entityCutoutNoCull(texture)),
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            buffers.endBatch();
        } finally {
            RenderSystem.setShaderColor(previousColor[0],previousColor[1],previousColor[2],previousColor[3]);
            g.pose().popPose(); Lighting.setupFor3DItems(); RenderSystem.disableDepthTest();
        }
    }
}
