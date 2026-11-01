package com.example.examplemod.client.vegetation;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/** Immutable color/depth snapshot before drawing grass: no framebuffer feedback or old grass. */
final class GrassScene implements AutoCloseable {
    private TextureTarget snapshot;
    private int depthFormat;
    private int sourceDepth = -1, sourceFramebuffer = -1;

    /** The snapshot from the previous capture, reused on throttled frames. */
    RenderTarget last() { return snapshot; }

    RenderTarget capture(RenderTarget world) {
        if (snapshot == null || snapshot.width != world.width || snapshot.height != world.height
                || snapshot.isStencilEnabled() != world.isStencilEnabled()) {
            close();
            snapshot = new TextureTarget(world.width, world.height, true, Minecraft.ON_OSX);
            if (world.isStencilEnabled()) snapshot.enableStencil();
            snapshot.setFilterMode(GL11.GL_LINEAR);
        }
        // Depth blits require identical formats; shader pipelines can replace the main depth texture.
        boolean changed = sourceDepth != world.getDepthTextureId() || sourceFramebuffer != world.frameBufferId;
        if (changed) {
            int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GlStateManager._bindTexture(world.getDepthTextureId());
            int sourceFormat = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_INTERNAL_FORMAT);
            if (sourceFormat != depthFormat) {
                GlStateManager._bindTexture(snapshot.getDepthTextureId());
                boolean stencil = sourceFormat == GL30.GL_DEPTH24_STENCIL8 || sourceFormat == GL30.GL_DEPTH32F_STENCIL8;
                int type = stencil ? (sourceFormat == GL30.GL_DEPTH32F_STENCIL8 ? GL30.GL_FLOAT_32_UNSIGNED_INT_24_8_REV
                        : GL30.GL_UNSIGNED_INT_24_8) : GL11.GL_FLOAT;
                GlStateManager._texImage2D(GL11.GL_TEXTURE_2D, 0, sourceFormat, world.width, world.height, 0,
                        stencil ? GL30.GL_DEPTH_STENCIL : GL11.GL_DEPTH_COMPONENT, type, (java.nio.IntBuffer) null);
                depthFormat = sourceFormat;
            }
            GlStateManager._bindTexture(texture);
            sourceDepth = world.getDepthTextureId();
            sourceFramebuffer = world.frameBufferId;
        }
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, world.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, snapshot.frameBufferId);
        if (changed && GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Grass scene framebuffer is incomplete");
        }
        GL30.glBlitFramebuffer(0, 0, world.width, world.height, 0, 0, snapshot.width, snapshot.height,
                GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);
        world.bindWrite(false);
        return snapshot;
    }
    @Override public void close() {
        if (snapshot != null) {
            int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            try { snapshot.destroyBuffers(); }
            finally {
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
            }
            snapshot = null;
        }
        depthFormat = 0;
        sourceDepth = sourceFramebuffer = -1;
    }
}
