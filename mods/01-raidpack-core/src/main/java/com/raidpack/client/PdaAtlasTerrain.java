package com.raidpack.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.joml.Matrix4f;
import org.lwjgl.opengl.EXTTextureFilterAnisotropic;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Native tiled aerial orthophoto terrain renderer for the PDA map.
 * Draws pre-rendered sector tiles with full GPU mipmaps, seamless edge clamping,
 * and alpha-safe blending for the offscreen 3D PDA display.
 * Falls back to an optional external terrain provider outside baked sectors.
 */
final class PdaAtlasTerrain implements PdaTaskMap.Terrain {
    private static final BufferBuilder QUAD = new BufferBuilder(256);
    private static final Map<AbstractTexture, Integer> PREPARED_TILES = new IdentityHashMap<>();

    private final PdaTaskMap.Terrain fallback;
    private PdaMapAtlas.Sector lastSector;
    private boolean closed;

    PdaAtlasTerrain(PdaTaskMap.Terrain fallback) {
        this.fallback = fallback;
    }

    static void clearTextureCache() {
        PREPARED_TILES.clear();
    }

    PdaMapAtlas.Sector activeSector() {
        return lastSector;
    }

    @Override
    public PdaTaskMap.View render(GuiGraphics graphics, ResourceKey<Level> dimension,
                                  PdaTaskMap.View view, int left, int top) {
        if (closed || dimension == null) return null;
        Minecraft mc = Minecraft.getInstance();
        String dimensionId = dimension.location().toString();
        boolean hasPlayer = mc.player != null;
        double anchorX = hasPlayer ? mc.player.getX() : view.centerX();
        double anchorZ = hasPlayer ? mc.player.getZ() : view.centerZ();

        PdaMapAtlas.Sector sector = PdaMapAtlas.current().selectSector(
                dimensionId, anchorX, anchorZ, view.centerX(), view.centerZ(), hasPlayer);
        lastSector = sector;

        if (sector == null) {
            return fallback != null ? fallback.render(graphics, dimension, view, left, top) : null;
        }

        List<PdaMapAtlas.TileQuad> quads = sector.visibleTiles(
                view.centerX(), view.centerZ(), view.scale(), left, top, view.width(), view.height());
        if (!quads.isEmpty()) {
            drawTiles(graphics, sector, quads, mc.getTextureManager());
        }
        return view;
    }

    private static void drawTiles(GuiGraphics graphics, PdaMapAtlas.Sector sector,
                                  List<PdaMapAtlas.TileQuad> quads, TextureManager textures) {
        int prevBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);

        Matrix4f pose = graphics.pose().last().pose();
        try {
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            // Keep opaque destination alpha intact for the 3D PDA offscreen display framebuffer.
            RenderSystem.blendFuncSeparate(
                    GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.setShader(GameRenderer::getPositionTexShader);

            for (PdaMapAtlas.TileQuad quad : quads) {
                AbstractTexture texture = textures.getTexture(sector.tileTexture(quad.tx(), quad.ty()));
                prepareTileTexture(texture);
                RenderSystem.setShaderTexture(0, texture.getId());
                drawQuad(pose, quad.x0(), quad.y0(), quad.x1(), quad.y1());
            }
        } finally {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            if (!prevBlend) RenderSystem.disableBlend();
            RenderSystem.bindTexture(prevBinding);
        }
    }

    private static void prepareTileTexture(AbstractTexture texture) {
        int id = texture.getId();
        texture.bind();
        if (!Integer.valueOf(id).equals(PREPARED_TILES.get(texture))) {
            int width = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
            int height = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            if (width > 0 && height > 0) {
                int levels = 31 - Integer.numberOfLeadingZeros(Math.max(1, Math.max(width, height)));
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, levels);
                GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
            }
            // Counteract double resampling (tile -> display FBO -> tilted 3D PDA glass) so detail stays crisp.
            GL11.glTexParameterf(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_LOD_BIAS, -0.85F);
            if (GL.getCapabilities().GL_EXT_texture_filter_anisotropic) {
                float maxAniso = GL11.glGetFloat(EXTTextureFilterAnisotropic.GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT);
                GL11.glTexParameterf(GL11.GL_TEXTURE_2D,
                        EXTTextureFilterAnisotropic.GL_TEXTURE_MAX_ANISOTROPY_EXT, Math.min(8.0F, maxAniso));
            }
            PREPARED_TILES.put(texture, id);
        }
        texture.setFilter(true, true);
    }

    private static void drawQuad(Matrix4f pose, float x0, float y0, float x1, float y1) {
        QUAD.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        QUAD.vertex(pose, x0, y1, 1.0F).uv(0, 1).endVertex();
        QUAD.vertex(pose, x1, y1, 1.0F).uv(1, 1).endVertex();
        QUAD.vertex(pose, x1, y0, 1.0F).uv(1, 0).endVertex();
        QUAD.vertex(pose, x0, y0, 1.0F).uv(0, 0).endVertex();
        BufferUploader.drawWithShader(QUAD.end());
    }

    @Override
    public void close() {
        closed = true;
        lastSector = null;
        if (fallback != null) {
            fallback.close();
        }
    }
}
