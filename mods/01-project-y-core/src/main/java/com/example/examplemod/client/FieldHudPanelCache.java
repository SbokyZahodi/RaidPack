package com.example.examplemod.client;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import icyllis.modernui.mc.GuiRenderType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.function.Consumer;

/** Retains static instrument art (plates, rulers, glyphs) at framebuffer resolution; numbers and meters stay live. */
final class FieldHudPanelCache {
    private static final BufferBuilder builder = new BufferBuilder(4096);
    private static final MultiBufferSource.BufferSource scratch = MultiBufferSource.immediate(new BufferBuilder(4096));
    private static TextureTarget target;
    private static long cachedKey;
    private static int cachedWidth, cachedHeight;
    private static ShaderInstance sourceShader;
    private static boolean valid, failed;
    private static final FieldHudRingCache.State STATE = new FieldHudRingCache.State();

    private FieldHudPanelCache() { }

    /**
     * Replays the static art of one HUD region as a single textured quad, rebuilding the cache when
     * the key changes. The painter draws art in absolute scaled HUD coordinates, anchored at
     * (anchorX, anchorY). Returns false when the cache is unavailable and the caller must draw live.
     */
    static boolean replay(GuiGraphics graphics, long key, int regionWidth, int regionHeight, float scale,
                          float anchorX, float anchorY, Consumer<ExtendedGuiGraphics> painter) {
        ShaderInstance captureShader = FieldHudRingCache.captureShader();
        ShaderInstance replayShader = FieldHudRingCache.replayShader();
        // The overlay uses GUI coordinates; its cache must use physical pixels.
        // Otherwise GUI scale 3 rasterizes a glyph at one third of its displayed size.
        float pixelScale = scale * (float) Minecraft.getInstance().getWindow().getGuiScale();
        int width = Math.max(1, Math.round(regionWidth * pixelScale));
        int height = Math.max(1, Math.round(regionHeight * pixelScale));
        if (failed || captureShader == null || replayShader == null || GuiRenderType.getShaderRoundRect() == null
                || width > 1024 || height > 1024) {
            return false;
        }
        graphics.flush();
        FieldHudRingCache.State state = STATE.capture();
        try {
            if (!valid || key != cachedKey || cachedWidth != width || cachedHeight != height
                    || sourceShader != GuiRenderType.getShaderRoundRect()) {
                rebuild(key, width, height, pixelScale, anchorX, anchorY, painter, captureShader);
                // Replay into the caller's actual framebuffer, including other HUD passes.
                state.restore();
            }
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            // A previous HUD renderer can change the GL factors without changing BlendMode's cache.
            RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.setShader(() -> replayShader);
            RenderSystem.setShaderTexture(0, target.getColorTextureId());
            Matrix4f pose = graphics.pose().last().pose();
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            builder.vertex(pose, anchorX, anchorY, 0).uv(0, 1).endVertex();
            builder.vertex(pose, anchorX, anchorY + regionHeight, 0).uv(0, 0).endVertex();
            builder.vertex(pose, anchorX + regionWidth, anchorY + regionHeight, 0).uv(1, 0).endVertex();
            builder.vertex(pose, anchorX + regionWidth, anchorY, 0).uv(1, 1).endVertex();
            BufferUploader.drawWithShader(builder.end());
        } catch (RuntimeException | LinkageError exception) {
            failed = true;
            if (builder.building()) builder.end().release();
            com.mojang.logging.LogUtils.getLogger().warn("Project Y HUD panel cache unavailable; drawing instruments live", exception);
            return false;
        } finally {
            state.restore();
        }
        return true;
    }

    private static void rebuild(long key, int width, int height, float scale, float anchorX, float anchorY,
                                Consumer<ExtendedGuiGraphics> painter, ShaderInstance captureShader) {
        valid = false;
        if (target == null) target = new TextureTarget(width, height, false, Minecraft.ON_OSX);
        else if (target.width != width || target.height != height) target.resize(width, height, Minecraft.ON_OSX);
        // Fractional HUD scaling must interpolate the SDF's soft edge coverage.
        target.setFilterMode(GL11.GL_LINEAR);
        target.setClearColor(0, 0, 0, 0);
        RenderSystem.disableScissor();
        RenderSystem.colorMask(true, true, true, true);
        target.clear(Minecraft.ON_OSX);
        target.bindWrite(true);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting sorting = RenderSystem.getVertexSorting();
        PoseStack modelView = RenderSystem.getModelViewStack();
        ShaderInstance original = GuiRenderType.getShaderRoundRect();
        modelView.pushPose();
        try {
            modelView.setIdentity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, width, height, 0, -1000, 1000), VertexSorting.ORTHOGRAPHIC_Z);
            // Same Modern UI SDF shader, with correct source-over alpha for a transparent cache.
            GuiRenderType.setShaderRoundRect(captureShader);
            GuiGraphics offscreen = new GuiGraphics(Minecraft.getInstance(), scratch);
            // PoseStack ops post-multiply: scaling first turns (hud - anchor) into pixels;
            // the reverse order would offset unscaled pixels and push the art out of the capture.
            offscreen.pose().scale(scale, scale, 1);
            offscreen.pose().translate(-anchorX, -anchorY, 0);
            painter.accept(new ExtendedGuiGraphics(offscreen));
            offscreen.flush();
        } finally {
            GuiRenderType.setShaderRoundRect(original);
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
        }
        sourceShader = original;
        cachedKey = key; cachedWidth = width; cachedHeight = height;
        valid = true;
    }
}
