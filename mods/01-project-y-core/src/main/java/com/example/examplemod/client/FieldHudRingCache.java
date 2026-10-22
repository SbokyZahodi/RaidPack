package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import icyllis.modernui.mc.GuiRenderType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.io.IOException;

/** Shared offscreen HUD cache shaders and GL state; the compass ring itself is no longer drawn. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class FieldHudRingCache {
    private static ShaderInstance captureShader, replayShader, sourceShader;
    private static TextureTarget target;
    private static final BufferBuilder builder = new BufferBuilder(4096);
    private static final MultiBufferSource.BufferSource scratch = MultiBufferSource.immediate(new BufferBuilder(4096));
    private static float cachedRadius, cachedScale, cachedPhaseX, cachedPhaseY;
    private static boolean valid, failed;
    private static final State STATE = new State();

    private FieldHudRingCache() { }

    /** Shared capture/replay shader pair, reused by other HUD caches. */
    static ShaderInstance captureShader() { return captureShader; }
    static ShaderInstance replayShader() { return replayShader; }

    @SubscribeEvent
    public static void shaders(RegisterShadersEvent event) {
        valid = false;
        failed = false;
        captureShader = replayShader = null;
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(ExampleMod.MODID, "hud_ring_capture"), DefaultVertexFormat.POSITION_COLOR) {
                @Override public void apply() {
                    super.apply();
                    // RenderType resets blending for each primitive, while BlendMode caches apply().
                    // Force source-over alpha after that cached application, for every Modern UI draw.
                    RenderSystem.enableBlend();
                    RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                            GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
                }
            }, s -> captureShader = s);
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(ExampleMod.MODID, "hud_ring_cached"), DefaultVertexFormat.POSITION_TEX), s -> replayShader = s);
        } catch (IOException | RuntimeException exception) {
            failed = true;
            com.mojang.logging.LogUtils.getLogger().warn("Project Y compass cache shaders unavailable; using Modern UI geometry", exception);
        }
    }

    static void release() {
        if (target != null) {
            State state = STATE.capture();
            try { target.destroyBuffers(); target = null; }
            finally { state.restore(); }
        }
        valid = false;
    }

    static void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, float cx, float cy, float radius, float scale) {
        int size = (int) Math.ceil((radius * 2 + 20) * scale);
        if (failed || captureShader == null || replayShader == null || GuiRenderType.getShaderRoundRect() == null
                || size < 1 || size > 1024) {
            drawGeometry(ui, cx, cy, radius);
            return;
        }
        float phaseX = cx * scale - (float) Math.floor(cx * scale);
        float phaseY = cy * scale - (float) Math.floor(cy * scale);
        graphics.flush();
        State state = STATE.capture();
        try {
            if (!valid || cachedRadius != radius || cachedScale != scale || cachedPhaseX != phaseX || cachedPhaseY != phaseY
                    || sourceShader != GuiRenderType.getShaderRoundRect()) {
                rebuild(size, radius, scale, phaseX, phaseY);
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
            RenderSystem.setShaderColor(state.color[0], state.color[1], state.color[2], state.color[3]);
            RenderSystem.setShader(() -> replayShader);
            RenderSystem.setShaderTexture(0, target.getColorTextureId());
            float left = cx - (size * .5F + phaseX) / scale;
            float top = cy - (size * .5F + phaseY) / scale;
            float right = left + size / scale, bottom = top + size / scale;
            Matrix4f pose = graphics.pose().last().pose();
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            builder.vertex(pose, left, top, 0).uv(0, 1).endVertex();
            builder.vertex(pose, left, bottom, 0).uv(0, 0).endVertex();
            builder.vertex(pose, right, bottom, 0).uv(1, 0).endVertex();
            builder.vertex(pose, right, top, 0).uv(1, 1).endVertex();
            BufferUploader.drawWithShader(builder.end());
        } catch (RuntimeException | LinkageError exception) {
            failed = true;
            if (builder.building()) builder.end().release();
            com.mojang.logging.LogUtils.getLogger().warn("Project Y compass cache unavailable; using Modern UI geometry", exception);
        } finally {
            state.restore();
        }
        if (failed) drawGeometry(ui, cx, cy, radius);
    }

    private static void rebuild(int size, float radius, float scale, float phaseX, float phaseY) {
        valid = false;
        if (target == null) target = new TextureTarget(size, size, false, Minecraft.ON_OSX);
        else if (target.width != size) target.resize(size, size, Minecraft.ON_OSX);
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
            RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, size, size, 0, -1000, 1000), VertexSorting.ORTHOGRAPHIC_Z);
            // Same Modern UI SDF shader, with correct source-over alpha for a transparent cache.
            GuiRenderType.setShaderRoundRect(captureShader);
            GuiGraphics offscreen = new GuiGraphics(Minecraft.getInstance(), scratch);
            offscreen.pose().scale(scale, scale, 1);
            drawGeometry(new ExtendedGuiGraphics(offscreen), (size * .5F + phaseX) / scale,
                    (size * .5F + phaseY) / scale, radius);
            offscreen.flush();
        } finally {
            GuiRenderType.setShaderRoundRect(original);
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
        }
        sourceShader = original;
        cachedRadius = radius; cachedScale = scale; cachedPhaseX = phaseX; cachedPhaseY = phaseY;
        valid = true;
    }

    private static void drawGeometry(ExtendedGuiGraphics ui, float cx, float cy, float radius) {
        ui.setStrokeWidth(.6F);
        ui.setColor(0xC5BAB8AD);
        ui.strokeCircle(cx, cy, radius);
        for (int tick = 0; tick < 60; tick++) {
            double angle = Math.PI * 2 * tick / 60 - Math.PI / 2;
            boolean cardinal = tick % 15 == 0;
            float start = radius + 3, end = start + (cardinal ? 3 : tick % 5 == 0 ? 2 : 1);
            float x = (float) Math.cos(angle), y = (float) Math.sin(angle);
            FieldHudArt.line(ui, cx + x * start, cy + y * start, cx + x * end, cy + y * end,
                    cardinal ? .8F : .45F, cardinal ? FieldHudArt.AMBER : FieldHudArt.MUTED);
        }
    }

    /** RenderTarget allocation and Modern UI draws change both logical and physical GL state. */
    static final class State {
        int draw, read, program, active, logicalTexture, texture;
        final int[] viewport = new int[4];
        final float[] clear = new float[4], color = new float[4];
        ShaderInstance shader;
        boolean blend, depth, cull, scissor, stencil, depthMask;
        int src, dst, srcAlpha, dstAlpha, equationRgb, equationAlpha;
        final java.nio.ByteBuffer mask = org.lwjgl.BufferUtils.createByteBuffer(4);
        State capture() {
            draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING); read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM); active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            logicalTexture = RenderSystem.getShaderTexture(0); shader = RenderSystem.getShader();
            System.arraycopy(RenderSystem.getShaderColor(), 0, color, 0, 4);
            blend = GL11.glIsEnabled(GL11.GL_BLEND); depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            cull = GL11.glIsEnabled(GL11.GL_CULL_FACE); scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            stencil = GL11.glIsEnabled(GL11.GL_STENCIL_TEST); depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
            src = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB); dst = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
            srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA); dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
            equationRgb = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB); equationAlpha = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, clear);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, mask);
            return this;
        }
        void restore() {
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            RenderSystem.clearColor(clear[0], clear[1], clear[2], clear[3]);
            RenderSystem.colorMask(mask.get(0) != 0, mask.get(1) != 0, mask.get(2) != 0, mask.get(3) != 0);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.setShader(() -> shader);
            GlStateManager._glUseProgram(program);
            RenderSystem.setShaderTexture(0, logicalTexture);
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            GlStateManager._bindTexture(texture);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GlStateManager._activeTexture(active);
            RenderSystem.blendFuncSeparate(src, dst, srcAlpha, dstAlpha);
            GL20.glBlendEquationSeparate(equationRgb, equationAlpha);
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            if (scissor) GlStateManager._enableScissorTest(); else RenderSystem.disableScissor();
            if (stencil) GL11.glEnable(GL11.GL_STENCIL_TEST); else GL11.glDisable(GL11.GL_STENCIL_TEST);
            RenderSystem.depthMask(depthMask);
        }
    }
}
