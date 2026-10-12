package com.example.examplemod.client.vegetation;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.util.ArrayList;
import java.util.List;

/** Persistent root history in shared RGBA16F pages; framebuffer changes are per page, not per tile. */
final class GrassLightCache implements AutoCloseable {
    private static final List<Page> PAGES = new ArrayList<>();
    private final int size;
    private Region region;

    GrassLightCache(int slots) { size = (int) Math.ceil(Math.sqrt(Math.max(1, slots))); }

    void inherit(GrassLightCache source) {
        if (source.size == size && source.region != null) {
            region = source.region;
            region.users++;
        }
    }

    void queue(VertexBuffer roots, int rootCount, Matrix4f view) {
        if (region == null) region = allocate(size);
        if (region.roots == null) {
            region.source = region.current;
            region.page.pending.add(region);
        }
        // During a LOD fade both meshes share stable light indices. Evaluate the
        // denser root set once so the outgoing mesh also retains all its samples.
        if (region.roots == null || rootCount > region.rootCount) {
            region.roots = roots;
            region.rootCount = rootCount;
            region.view = view;
        }
    }

    static void flush(Matrix4f projection, Matrix4f inverseProjection, Matrix3f normalMatrix, RenderTarget scene, int lightmap, float day) {
        ShaderInstance shader = GrassShaders.light;
        var atlasSize = shader.getUniform("AtlasSize");
        var origin = shader.getUniform("AtlasOrigin");
        var history = shader.getUniform("HistoryValid");
        var captureBlend = shader.getUniform("CaptureBlend");
        shader.PROJECTION_MATRIX.set(projection);
        shader.getUniform("InverseProjMat").set(inverseProjection);
        shader.getUniform("NormalMat").set(normalMatrix);
        shader.getUniform("ViewportSize").set((float) scene.width, (float) scene.height);
        shader.getUniform("Daylight").set(day);
        shader.getUniform("ShaderPack").set(1f);
        shader.setSampler("SceneColor", scene.getColorTextureId());
        shader.setSampler("SceneDepth", scene.getDepthTextureId());
        shader.setSampler("Sampler2", lightmap);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableBlend();
        long now = System.nanoTime();
        try {
            for (Page page : PAGES) {
                // A hidden tile does not swap history. Group by its source parity;
                // the two passes touch disjoint regions and never sample their target.
                for (int source = 0; source < 2; source++) {
                    boolean applied = false;
                    for (Region entry : page.pending) {
                        if (entry.source != source) continue;
                        if (!applied) {
                            page.targets[1 - source].bindWrite(true);
                            shader.setSampler("PreviousLight", page.targets[source].getColorTextureId());
                            shader.getUniform("PageSize").set((float) page.size);
                            shader.apply();
                            GrassShaders.bindTexture(3, lightmap);
                            RenderSystem.disableBlend();
                            applied = true;
                        }
                        atlasSize.set((float) entry.size); atlasSize.upload();
                        origin.set((float) entry.slot.x(), (float) entry.slot.y()); origin.upload();
                        history.set(entry.initialized ? 1f : 0f); history.upload();
                        float blend = entry.previousUpdate == 0 ? 1 : (float) (1 - Math.exp(-Math.max(0, now - entry.previousUpdate) / 80_000_000.0));
                        captureBlend.set(blend); captureBlend.upload();
                        shader.MODEL_VIEW_MATRIX.set(entry.view); shader.MODEL_VIEW_MATRIX.upload();
                        entry.roots.bind();
                        GL11.glDrawArrays(GL11.GL_POINTS, 0, entry.rootCount);
                        entry.current = 1 - source;
                        entry.initialized = true;
                        entry.previousUpdate = now;
                    }
                    if (applied) shader.clear();
                }
            }
        } finally {
            shader.clear();
            for (Page page : PAGES) {
                for (Region entry : page.pending) { entry.roots = null; entry.view = null; }
                page.pending.clear();
            }
        }
    }

    int texture() { return region.page.targets[region.current].getColorTextureId(); }
    int size() { return size; }
    int x() { return region.slot.x(); }
    int y() { return region.slot.y(); }

    private static Region allocate(int size) {
        for (Page page : PAGES) {
            GrassAtlasLayout.Slot slot = page.layout.allocate(size);
            if (slot != null) return page.region(slot, size);
        }
        int pageSize = 1024;
        while (pageSize < size) pageSize *= 2;
        Page page = new Page(pageSize);
        PAGES.add(page);
        return page.region(page.layout.allocate(size), size);
    }

    @Override public void close() {
        if (region == null) return;
        Region released = region;
        region = null;
        if (--released.users != 0) return;
        Page page = released.page;
        page.pending.remove(released);
        page.layout.release(released.slot);
        if (--page.users == 0) { PAGES.remove(page); page.close(); }
    }

    private static final class Region {
        final Page page;
        final GrassAtlasLayout.Slot slot;
        final int size;
        int users = 1, current, source, rootCount;
        boolean initialized;
        long previousUpdate;
        VertexBuffer roots;
        Matrix4f view;

        Region(Page page, GrassAtlasLayout.Slot slot, int size) { this.page = page; this.slot = slot; this.size = size; }
    }

    private static final class Page implements AutoCloseable {
        final int size;
        final GrassAtlasLayout layout;
        final TextureTarget[] targets = new TextureTarget[2];
        final List<Region> pending = new ArrayList<>();
        int users;

        Page(int size) {
            this.size = size;
            layout = new GrassAtlasLayout(size);
            try { targets[0] = create(); targets[1] = create(); }
            catch (RuntimeException | LinkageError exception) { close(); throw exception; }
        }

        Region region(GrassAtlasLayout.Slot slot, int logicalSize) {
            users++;
            // Recycled slots must not inherit samples of a different location.
            // Clear both histories, including unused high-LOD indices, once at allocation.
            try {
                GL11.glEnable(GL11.GL_SCISSOR_TEST);
                GL11.glScissor(slot.x(), slot.y(), slot.size(), slot.size());
                RenderSystem.clearColor(0, 0, 0, 0);
                for (TextureTarget target : targets) {
                    target.bindWrite(false);
                    RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
                }
                return new Region(this, slot, logicalSize);
            } catch (RuntimeException | LinkageError exception) {
                layout.release(slot);
                if (--users == 0) { PAGES.remove(this); close(); }
                throw exception;
            } finally { GL11.glDisable(GL11.GL_SCISSOR_TEST); }
        }

        private TextureTarget create() {
            TextureTarget target = new TextureTarget(size, size, false, Minecraft.ON_OSX);
            try {
                GlStateManager._bindTexture(target.getColorTextureId());
                GlStateManager._texImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, size, size, 0,
                        GL11.GL_RGBA, GL11.GL_FLOAT, (java.nio.IntBuffer) null);
                target.setFilterMode(GL11.GL_NEAREST);
                return target;
            } catch (RuntimeException | LinkageError exception) { target.destroyBuffers(); throw exception; }
        }

        @Override public void close() {
            int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            // Allocation can fail with our own target bound. Do not restore a deleted FBO.
            for (TextureTarget target : targets) if (target != null) {
                if (read == target.frameBufferId) read = 0;
                if (draw == target.frameBufferId) draw = 0;
            }
            try { for (TextureTarget target : targets) if (target != null) target.destroyBuffers(); }
            finally {
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
            }
        }
    }
}
