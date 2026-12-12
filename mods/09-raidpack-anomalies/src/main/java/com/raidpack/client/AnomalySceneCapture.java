package com.raidpack.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;

final class AnomalySceneCapture {
    private static TextureTarget copy;
    private static int depthFormat;
    private static int sourceDepth = -1;
    private static int sourceFramebuffer = -1;
    private static boolean depthFramebufferReady;
    private static boolean depthCaptured;

    private AnomalySceneCapture() {
    }

    static boolean capture() {
        return capture(false);
    }

    static boolean capture(boolean includeDepth) {
        Minecraft minecraft = Minecraft.getInstance();
        RenderTarget main = minecraft.getMainRenderTarget();
        if (main == null || main.width <= 0 || main.height <= 0) {
            depthCaptured = false;
            return false;
        }
        boolean wantDepth = includeDepth && main.useDepth && main.getDepthTextureId() > 0;
        boolean recreated = copy == null || copy.width != main.width || copy.height != main.height
                || copy.useDepth != wantDepth
                || (wantDepth && copy.isStencilEnabled() != main.isStencilEnabled());
        boolean depthChanged = wantDepth && (recreated || sourceDepth != main.getDepthTextureId()
                || sourceFramebuffer != main.frameBufferId);
        // Only query GL state when allocating/resizing or inspecting a new depth target.
        if (recreated || depthChanged) {
            int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            int[] viewport = new int[4];
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            try {
                if (recreated) {
                    destroyCopy();
                    copy = new TextureTarget(main.width, main.height, wantDepth, Minecraft.ON_OSX);
                    if (wantDepth && main.isStencilEnabled()) {
                        copy.enableStencil();
                    }
                    if (copy.getColorTextureId() != 0) {
                        GlStateManager._bindTexture(copy.getColorTextureId());
                        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
                        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
                        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                    }
                }
                if (wantDepth && copy.getDepthTextureId() > 0) {
                    GlStateManager._bindTexture(main.getDepthTextureId());
                    int srcFmt = GL11.glGetTexLevelParameteri(
                            GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_INTERNAL_FORMAT);
                    if (srcFmt != 0 && srcFmt != depthFormat) {
                        GlStateManager._bindTexture(copy.getDepthTextureId());
                        boolean stencil = srcFmt == GL30.GL_DEPTH24_STENCIL8
                                || srcFmt == GL30.GL_DEPTH32F_STENCIL8;
                        int type = stencil
                                ? (srcFmt == GL30.GL_DEPTH32F_STENCIL8
                                        ? GL30.GL_FLOAT_32_UNSIGNED_INT_24_8_REV
                                        : GL30.GL_UNSIGNED_INT_24_8)
                                : GL11.GL_FLOAT;
                        GlStateManager._texImage2D(GL11.GL_TEXTURE_2D, 0, srcFmt,
                                main.width, main.height, 0,
                                stencil ? GL30.GL_DEPTH_STENCIL : GL30.GL_DEPTH_COMPONENT,
                                type, (java.nio.IntBuffer) null);
                        depthFormat = srcFmt;
                    }
                    sourceDepth = main.getDepthTextureId();
                    sourceFramebuffer = main.frameBufferId;
                    GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, copy.frameBufferId);
                    depthFramebufferReady = GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER)
                            == GL30.GL_FRAMEBUFFER_COMPLETE;
                    GlStateManager._bindTexture(copy.getDepthTextureId());
                    GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                    GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                    GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                    GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                } else {
                    depthFramebufferReady = false;
                }
            } finally {
                GlStateManager._bindTexture(texture);
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
                RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            }
        }
        boolean canBlitDepth = wantDepth && depthFramebufferReady && copy.getDepthTextureId() > 0;
        int mask = canBlitDepth
                ? (GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT)
                : GL11.GL_COLOR_BUFFER_BIT;
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, copy.frameBufferId);
        GlStateManager._glBlitFrameBuffer(
                0, 0, main.width, main.height,
                0, 0, copy.width, copy.height,
                mask, GL11.GL_NEAREST);
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, main.frameBufferId);
        depthCaptured = canBlitDepth;
        return copy.getColorTextureId() != 0;
    }

    /** Refresh only the color snapshot (e.g., after deferred anomaly lighting, before refraction). */
    static boolean captureColorOnly() {
        Minecraft minecraft = Minecraft.getInstance();
        RenderTarget main = minecraft.getMainRenderTarget();
        if (main == null || copy == null || copy.width != main.width || copy.height != main.height) {
            return capture(false);
        }
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, copy.frameBufferId);
        GlStateManager._glBlitFrameBuffer(
                0, 0, main.width, main.height,
                0, 0, copy.width, copy.height,
                GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, main.frameBufferId);
        return copy.getColorTextureId() != 0;
    }

    private static void destroyCopy() {
        if (copy != null) {
            copy.destroyBuffers();
            copy = null;
        }
        depthFormat = 0;
        sourceDepth = -1;
        sourceFramebuffer = -1;
        depthFramebufferReady = false;
        depthCaptured = false;
    }

    static boolean hasDepth() {
        return depthCaptured && copy != null && copy.getDepthTextureId() > 0;
    }

    static int depthTextureId() {
        return copy == null ? 0 : copy.getDepthTextureId();
    }

    static TextureTarget target() {
        return copy;
    }

    static int width() {
        return copy == null ? 1 : copy.width;
    }

    static int height() {
        return copy == null ? 1 : copy.height;
    }
}
