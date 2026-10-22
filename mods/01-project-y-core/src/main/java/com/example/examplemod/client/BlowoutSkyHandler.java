package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.blowout.BlowoutPhase;
import com.example.examplemod.blowout.BlowoutPresentation;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.io.IOException;

/**
 * Grades the completed world before the HUD, after Oculus composition.
 * AFTER_LEVEL is still inside the world pipeline and cannot safely receive
 * these fullscreen framebuffer blend passes.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BlowoutSkyHandler {
    private static final ResourceLocation GRADE_SHADER_ID = new ResourceLocation(ExampleMod.MODID, "blowout_grade");
    private static volatile ShaderInstance gradeShader;
    private static final ResourceLocation SKY_SHADER_ID = new ResourceLocation(ExampleMod.MODID, "blowout_sky");
    private static volatile ShaderInstance skyShader;

    private BlowoutSkyHandler() {
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class GradeShaderRegistration {
        private GradeShaderRegistration() {
        }

        @SubscribeEvent
        public static void onRegisterShaders(RegisterShadersEvent event) {
            gradeShader = null;
            skyShader = null;
            try {
                event.registerShader(new ShaderInstance(event.getResourceProvider(), GRADE_SHADER_ID,
                        DefaultVertexFormat.POSITION_COLOR), shader -> gradeShader = shader);
                event.registerShader(new ShaderInstance(event.getResourceProvider(), SKY_SHADER_ID,
                        DefaultVertexFormat.POSITION_COLOR), shader -> skyShader = shader);
            } catch (IOException exception) {
                ExampleMod.LOGGER.warn("Blowout world grade is unavailable; only fog and shake will render", exception);
            }
        }
    }

    /** Called after LevelRenderer returns, before the hand pass clears world depth. */
    public static void renderCompletedWorld(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        BlowoutClient.Snapshot snapshot = BlowoutClient.snapshot();
        if (mc.level == null || mc.player == null || !snapshot.active()
                || !mc.level.dimension().equals(Level.OVERWORLD)
                || mc.gameRenderer.getMainCamera().getFluidInCamera() != FogType.NONE) {
            return;
        }
        float intensity = BlowoutClient.visualIntensity(partialTick);
        if (intensity + BlowoutOverlay.pulse(partialTick) <= 0.01F) {
            return;
        }
        // A missing or broken grade shader must never fall back to a core
        // draw inside the Oculus frame: that fallback is what whitewashed
        // the frame with Hysteria. Skipping keeps fog, shake and sound.
        ShaderInstance grade = gradeShader;
        ShaderInstance sky = skyShader;
        if (grade == null || sky == null) {
            return;
        }

        float pulse = BlowoutOverlay.pulse(partialTick);
        float alpha = Math.min(0.92F, 0.78F * intensity + 0.20F * pulse);
        int topAlpha = Math.round(alpha * 255.0F);
        int bottomAlpha = Math.round(alpha * 0.72F * 255.0F);

        // World composition has returned; the main target retains world depth.
        int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        int[] viewport = new int[4];
        int[] colorMask = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        GL11.glGetIntegerv(GL11.GL_COLOR_WRITEMASK, colorMask);
        ShaderInstance shader = RenderSystem.getShader();
        float[] color = RenderSystem.getShaderColor().clone();
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting sorting = RenderSystem.getVertexSorting();

        mc.getMainRenderTarget().bindWrite(true);
        RenderSystem.setProjectionMatrix(new Matrix4f(), VertexSorting.ORTHOGRAPHIC_Z);
        RenderSystem.enableDepthTest();
        // Clip-space z=1 maps exactly to cleared depth=1. No tolerance that
        // could accidentally tint distant terrain or the first-person hand.
        RenderSystem.depthFunc(GL11.GL_EQUAL);
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.setShader(() -> grade);
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        RenderSystem.applyModelViewMatrix();

        try {
            PoseStack poses = new PoseStack();
            Matrix4f pose = poses.last().pose();
            BufferBuilder builder = Tesselator.getInstance().getBuilder();
            // Multiplication darkens existing daylight instead of adding an opaque red veil.
            // Apply after Oculus's final composition so its lighting cannot overwrite it.
            RenderSystem.disableDepthTest();
            RenderSystem.blendFuncSeparate(GL11.GL_DST_COLOR, GL11.GL_ZERO, GL11.GL_ZERO, GL11.GL_ONE);
            int red = Math.round(255.0F * BlowoutPresentation.lightMultiplier(Math.min(1.0F, intensity + pulse * 0.45F), 0));
            int green = Math.round(255.0F * BlowoutPresentation.lightMultiplier(Math.min(1.0F, intensity + pulse * 0.45F), 1));
            int blue = Math.round(255.0F * BlowoutPresentation.lightMultiplier(Math.min(1.0F, intensity + pulse * 0.45F), 2));
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            builder.vertex(pose, -1, 1, 1).color(red, green, blue, 255).endVertex();
            builder.vertex(pose, 1, 1, 1).color(red, green, blue, 255).endVertex();
            builder.vertex(pose, 1, -1, 1).color(red, green, blue, 255).endVertex();
            builder.vertex(pose, -1, -1, 1).color(red, green, blue, 255).endVertex();
            BufferUploader.drawWithShader(builder.end());
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_EQUAL);
            // ShaderInstance.apply overrides blend state from the shader JSON.
            // The sky needs its own alpha-blended instance; reusing the grade
            // instance would multiply again (or replace the frame without a blend block).
            RenderSystem.setShader(() -> sky);
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            vertex(builder, pose, -1.0F, 1.0F, topAlpha);
            vertex(builder, pose, 1.0F, 1.0F, topAlpha);
            vertex(builder, pose, 1.0F, -1.0F, bottomAlpha);
            vertex(builder, pose, -1.0F, -1.0F, bottomAlpha);
            BufferUploader.drawWithShader(builder.end());
        } finally {
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            RenderSystem.depthMask(depthMask);
            RenderSystem.depthFunc(depthFunc);
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            RenderSystem.colorMask(colorMask[0] != 0, colorMask[1] != 0, colorMask[2] != 0, colorMask[3] != 0);
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.setShader(() -> shader);
            GlStateManager._glUseProgram(program);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        }
    }

    private static void vertex(BufferBuilder builder, Matrix4f pose, float x, float y, int alpha) {
        builder.vertex(pose, x, y, 1.0F).color(218, 24, 24, alpha).endVertex();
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
        if (event.getCamera().getFluidInCamera() != FogType.NONE) return;
        float intensity = BlowoutClient.visualIntensity(event.getPartialTick());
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
        float intensity = BlowoutClient.visualIntensity(event.getPartialTick());
        if (intensity <= 0.01F) {
            return;
        }
        // Oppressive red wall closing in: far plane collapses faster than near.
        event.scaleFarPlaneDistance(1.0F - 0.55F * intensity);
        event.scaleNearPlaneDistance(1.0F - 0.35F * intensity);
        event.setCanceled(true);
    }
}
