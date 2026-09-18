package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.blowout.BlowoutPhase;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/**
 * Blowout sky presentation: the sky itself turns red through fog color and
 * density, not through a fullscreen GUI tint.
 *
 * <p>The synced intensity is applied to fog and to a translucent layer
 * immediately after vanilla sky rendering. Terrain is rendered afterwards
 * and stays in front of that layer, so the effect reads as a red sky rather
 * than a red fullscreen HUD filter.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BlowoutSkyHandler {
    private BlowoutSkyHandler() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        BlowoutClient.Snapshot snapshot = BlowoutClient.snapshot();
        if (mc.level == null || mc.player == null || !snapshot.active()
                || !mc.level.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        float intensity = Mth.clamp(snapshot.intensity(), 0.0F, 1.0F);
        if (intensity <= 0.01F) {
            return;
        }

        int width = mc.getWindow().getWidth();
        int height = mc.getWindow().getHeight();
        float alpha = 0.78F * intensity;
        int topAlpha = Math.round(alpha * 255.0F);
        int bottomAlpha = Math.round(alpha * 0.72F * 255.0F);

        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(
                new Matrix4f().setOrtho(0.0F, width, height, 0.0F, -100.0F, 100.0F),
                VertexSorting.ORTHOGRAPHIC_Z);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        RenderSystem.applyModelViewMatrix();

        try {
            PoseStack poses = new PoseStack();
            Matrix4f pose = poses.last().pose();
            BufferBuilder builder = Tesselator.getInstance().getBuilder();
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            vertex(builder, pose, 0.0F, 0.0F, topAlpha);
            vertex(builder, pose, width, 0.0F, topAlpha);
            vertex(builder, pose, width, height, bottomAlpha);
            vertex(builder, pose, 0.0F, height, bottomAlpha);
            BufferUploader.drawWithShader(builder.end());
        } finally {
            RenderSystem.disableBlend();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.restoreProjectionMatrix();
        }
    }

    private static void vertex(BufferBuilder builder, Matrix4f pose, float x, float y, int alpha) {
        builder.vertex(pose, x, y, 0.0F).color(218, 24, 24, alpha).endVertex();
    }

    @SubscribeEvent
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        Minecraft mc = Minecraft.getInstance();
        BlowoutClient.Snapshot snapshot = BlowoutClient.snapshot();
        if (mc.level == null || mc.player == null || !snapshot.active()) {
            return;
        }
        if (!mc.level.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        float intensity = Mth.clamp(snapshot.intensity(), 0.0F, 1.0F);
        if (intensity <= 0.01F) {
            return;
        }
        // Keep the target color stable between WARNING and STRIKE; only the
        // synced intensity changes, avoiding a second color jump at the phase
        // boundary.
        float targetR = 0.48F;
        float targetG = 0.03F;
        float targetB = 0.03F;
        if (snapshot.phase() == BlowoutPhase.STRIKE) {
            double time = mc.level.getGameTime() + event.getPartialTick();
            float flicker = 0.06F * (0.5F + 0.5F * (float) Math.sin(time * 1.7D))
                    + 0.04F * (0.5F + 0.5F * (float) Math.sin(time * 4.3D + 1.0D));
            targetR = Math.min(1.0F, targetR + flicker);
        }
        float blend = intensity * 0.9F;
        event.setRed(Mth.lerp(blend, event.getRed(), targetR));
        event.setGreen(Mth.lerp(blend, event.getGreen(), targetG));
        event.setBlue(Mth.lerp(blend, event.getBlue(), targetB));
    }

    @SubscribeEvent
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (event.getType() != FogType.NONE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        BlowoutClient.Snapshot snapshot = BlowoutClient.snapshot();
        if (!snapshot.active()) {
            return;
        }
        float intensity = Mth.clamp(snapshot.intensity(), 0.0F, 1.0F);
        if (intensity <= 0.01F) {
            return;
        }
        // Oppressive red wall closing in: far plane collapses faster than near.
        event.scaleFarPlaneDistance(1.0F - 0.55F * intensity);
        event.scaleNearPlaneDistance(1.0F - 0.35F * intensity);
        event.setCanceled(true);
    }
}
