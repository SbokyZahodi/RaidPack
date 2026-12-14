package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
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
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Caches Modern UI SDF-rendered inventory cells into premultiplied offscreen
 * textures so every identical cell in a grid batches into a single draw call
 * instead of flushing GuiGraphics twice per cell.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
final class FieldCellCache {
    private static final int MAX_ENTRIES = 64;
    private static final int PAD = 2;
    private static final Map<CellKey, Entry> ENTRIES = new LinkedHashMap<>(64, 0.75F, true);
    private static final MultiBufferSource.BufferSource CAPTURE = MultiBufferSource.immediate(new BufferBuilder(4096));
    private static ShaderInstance sourceShader;
    private static boolean failed;

    private FieldCellCache() { }

    @SubscribeEvent
    public static void reloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resources -> {
            if (RenderSystem.isOnRenderThread()) clear();
            else RenderSystem.recordRenderCall(FieldCellCache::clear);
        });
    }

    private static void clear() {
        if (!ENTRIES.isEmpty()) {
            try (GuiSceneRenderState ignored = new GuiSceneRenderState()) {
                for (Entry entry : ENTRIES.values()) entry.close();
            }
        }
        ENTRIES.clear();
        sourceShader = null;
        failed = false;
    }

    static boolean draw(GuiGraphics graphics, int left, int top, int right, int bottom,
                        int fillColor, int borderColor, float strokeWidth,
                        float fillRadius, float borderRadius) {
        ShaderInstance captureShader = FieldHudRingCache.captureShader();
        ShaderInstance replayShader = FieldHudRingCache.replayShader();
        ShaderInstance currentRoundRect = GuiRenderType.getShaderRoundRect();
        int width = right - left;
        int height = bottom - top;
        if (failed || graphics == null || width <= 0 || height <= 0
                || captureShader == null || replayShader == null || currentRoundRect == null
                || Minecraft.useShaderTransparency()) {
            return false;
        }
        Matrix4f pose = graphics.pose().last().pose();
        if (pose.m01() != 0 || pose.m02() != 0 || pose.m10() != 0 || pose.m12() != 0
                || pose.m00() <= 0 || pose.m11() <= 0) {
            return false;
        }
        float guiScale = (float) Minecraft.getInstance().getWindow().getGuiScale();
        float scaleX = pose.m00() * guiScale;
        float scaleY = pose.m11() * guiScale;
        int pixelWidth = Math.max(1, Math.round((width + PAD * 2) * scaleX));
        int pixelHeight = Math.max(1, Math.round((height + PAD * 2) * scaleY));
        if (pixelWidth > 1024 || pixelHeight > 1024) {
            return false;
        }
        if (sourceShader != currentRoundRect) {
            if (!ENTRIES.isEmpty()) {
                graphics.flush();
                clear();
            }
            sourceShader = currentRoundRect;
        }

        CellKey key = new CellKey(width, height, pixelWidth, pixelHeight, fillColor, borderColor,
                Float.floatToRawIntBits(strokeWidth), Float.floatToRawIntBits(fillRadius),
                Float.floatToRawIntBits(borderRadius));
        Entry entry = ENTRIES.get(key);
        if (entry == null) {
            graphics.flush();
            while (ENTRIES.size() >= MAX_ENTRIES) {
                var oldest = ENTRIES.entrySet().iterator().next();
                ENTRIES.remove(oldest.getKey());
                try (GuiSceneRenderState ignored = new GuiSceneRenderState()) {
                    oldest.getValue().close();
                }
            }
            entry = rebuild(width, height, pixelWidth, pixelHeight, scaleX, scaleY,
                    fillColor, borderColor, strokeWidth, fillRadius, borderRadius, captureShader);
            if (entry == null) {
                return false;
            }
            ENTRIES.put(key, entry);
        }

        float x0 = left - PAD;
        float y0 = top - PAD;
        float x1 = x0 + pixelWidth / scaleX;
        float y1 = y0 + pixelHeight / scaleY;
        var out = graphics.bufferSource().getBuffer(entry.type);
        out.vertex(pose, x0, y1, 0.0F).uv(0.0F, 0.0F).endVertex();
        out.vertex(pose, x1, y1, 0.0F).uv(1.0F, 0.0F).endVertex();
        out.vertex(pose, x1, y0, 0.0F).uv(1.0F, 1.0F).endVertex();
        out.vertex(pose, x0, y0, 0.0F).uv(0.0F, 1.0F).endVertex();
        return true;
    }

    private static Entry rebuild(int width, int height, int pixelWidth, int pixelHeight,
                                 float scaleX, float scaleY, int fillColor, int borderColor,
                                 float strokeWidth, float fillRadius, float borderRadius,
                                 ShaderInstance captureShader) {
        TextureTarget target = null;
        ShaderInstance original = GuiRenderType.getShaderRoundRect();
        try (GuiSceneRenderState ignored = new GuiSceneRenderState()) {
            RenderSystem.disableScissor();
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            RenderSystem.colorMask(true, true, true, true);
            target = new TextureTarget(pixelWidth, pixelHeight, false, Minecraft.ON_OSX);
            target.setFilterMode(GL11.GL_LINEAR);
            target.setClearColor(0.0F, 0.0F, 0.0F, 0.0F);
            target.clear(Minecraft.ON_OSX);
            target.bindWrite(true);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            PoseStack modelView = RenderSystem.getModelViewStack();
            modelView.setIdentity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(
                    new Matrix4f().setOrtho(0.0F, pixelWidth, pixelHeight, 0.0F, -1000.0F, 1000.0F),
                    VertexSorting.ORTHOGRAPHIC_Z);
            GuiRenderType.setShaderRoundRect(captureShader);
            try {
                GuiGraphics offscreen = new GuiGraphics(Minecraft.getInstance(), CAPTURE);
                offscreen.pose().scale(scaleX, scaleY, 1.0F);
                ExtendedGuiGraphics ui = new ExtendedGuiGraphics(offscreen);
                if (fillColor != 0) {
                    ui.setColor(fillColor);
                    ui.fillRoundRect(PAD + 1, PAD + 1, PAD + width - 1, PAD + height - 1, fillRadius);
                }
                if (borderColor != 0 && strokeWidth > 0.0F) {
                    ui.setColor(borderColor);
                    ui.setStrokeWidth(strokeWidth);
                    ui.strokeRoundRect(PAD + 0.5F, PAD + 0.5F,
                            PAD + width - 0.5F, PAD + height - 0.5F, borderRadius);
                }
                offscreen.flush();
            } finally {
                GuiRenderType.setShaderRoundRect(original);
            }
            return new Entry(target);
        } catch (RuntimeException | LinkageError exception) {
            failed = true;
            try { CAPTURE.endBatch(); } catch (RuntimeException | LinkageError cleanup) { exception.addSuppressed(cleanup); }
            if (target != null) {
                try (GuiSceneRenderState ignored = new GuiSceneRenderState()) {
                    target.destroyBuffers();
                }
            }
            ExampleMod.LOGGER.warn("Inventory cell cache unavailable; drawing cells live", exception);
            return null;
        }
    }

    private record CellKey(int width, int height, int pixelWidth, int pixelHeight,
                           int fillColor, int borderColor, int strokeBits,
                           int fillRadiusBits, int borderRadiusBits) { }

    private static final class Entry extends RenderStateShard {
        final TextureTarget target;
        final RenderType type;

        Entry(TextureTarget target) {
            super("projecty_cached_cell", () -> { }, () -> { });
            this.target = target;
            var texture = new EmptyTextureStateShard(
                    () -> RenderSystem.setShaderTexture(0, target.getColorTextureId()), () -> { });
            var transparency = new TransparencyStateShard("premultiplied_cell", () -> {
                RenderSystem.enableBlend();
                RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA,
                        GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            }, () -> {
                RenderSystem.disableBlend();
                RenderSystem.defaultBlendFunc();
            });
            type = RenderType.create("projecty_cached_cell", DefaultVertexFormat.POSITION_TEX,
                    VertexFormat.Mode.QUADS, 256, false, false,
                    RenderType.CompositeState.builder()
                            .setShaderState(new ShaderStateShard(FieldHudRingCache::replayShader))
                            .setTextureState(texture)
                            .setTransparencyState(transparency)
                            .setCullState(NO_CULL)
                            .setDepthTestState(LEQUAL_DEPTH_TEST)
                            .setWriteMaskState(COLOR_WRITE)
                            .createCompositeState(false));
        }

        void close() {
            try { target.destroyBuffers(); } catch (RuntimeException ignored) { }
        }
    }
}
