package com.raidpack.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

import java.nio.IntBuffer;

/**
 * Captures the completed-world color and depth buffers for the per-frame
 * deferred headlamp spotlight pass. Mirrors {@code AnomalySceneCapture} so it
 * works identically under Vanilla, Embeddium, Zone Lite and Oculus/Hysteria.
 */
final class HeadlampSceneCapture {
    private static TextureTarget copy;
    private static int depthFormat;
    private static int sourceDepth = -1;
    private static int sourceFramebuffer = -1;
    private static boolean depthReady;
    private static boolean depthCaptured;

    private HeadlampSceneCapture() {
    }

    static boolean capture(RenderTarget main) {
        if (main == null || main.width <= 0 || main.height <= 0 || !main.useDepth || main.getDepthTextureId() <= 0) {
            depthCaptured = false;
            return false;
        }
        boolean recreated = copy == null || copy.width != main.width || copy.height != main.height
                || !copy.useDepth
                || copy.isStencilEnabled() != main.isStencilEnabled();
        boolean depthChanged = recreated || sourceDepth != main.getDepthTextureId()
                || sourceFramebuffer != main.frameBufferId;

        int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int[] viewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);

        try {
            if (recreated) {
                destroyInternal();
                copy = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
                if (main.isStencilEnabled()) {
                    copy.enableStencil();
                }
                if (copy.getColorTextureId() != 0) {
                    GlStateManager._bindTexture(copy.getColorTextureId());
                    GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                    GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                    GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                    GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                }
            }
            if (depthChanged) {
                if (copy.getDepthTextureId() > 0) {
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
                                stencil ? GL30.GL_DEPTH_STENCIL : GL11.GL_DEPTH_COMPONENT,
                                type, (IntBuffer) null);
                        depthFormat = srcFmt;
                    }
                    sourceDepth = main.getDepthTextureId();
                    sourceFramebuffer = main.frameBufferId;
                    GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, copy.frameBufferId);
                    depthReady = GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER)
                            == GL30.GL_FRAMEBUFFER_COMPLETE;
                    GlStateManager._bindTexture(copy.getDepthTextureId());
                    GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                    GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                    GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                    GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                    GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
                } else {
                    depthReady = false;
                }
            }
            if (!depthReady || copy.getColorTextureId() <= 0 || copy.getDepthTextureId() <= 0) {
                depthCaptured = false;
                return false;
            }
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, copy.frameBufferId);
            GlStateManager._glBlitFrameBuffer(
                    0, 0, main.width, main.height,
                    0, 0, copy.width, copy.height,
                    GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT,
                    GL11.GL_NEAREST);
            depthCaptured = true;
            return true;
        } finally {
            GlStateManager._bindTexture(texture);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        }
    }

    static void release() {
        if (copy == null) {
            return;
        }
        if (RenderSystem.isOnRenderThread()) {
            destroyInternal();
        } else {
            RenderSystem.recordRenderCall(HeadlampSceneCapture::destroyInternal);
        }
    }

    private static void destroyInternal() {
        if (copy != null) {
            copy.destroyBuffers();
            copy = null;
        }
        depthFormat = 0;
        sourceDepth = -1;
        sourceFramebuffer = -1;
        depthReady = false;
        depthCaptured = false;
    }

    static boolean ready() {
        return depthCaptured && copy != null && copy.getColorTextureId() > 0 && copy.getDepthTextureId() > 0;
    }

    static int colorTextureId() {
        return copy == null ? 0 : copy.getColorTextureId();
    }

    static int depthTextureId() {
        return copy == null ? 0 : copy.getDepthTextureId();
    }

    static int width() {
        return copy == null ? 1 : copy.width;
    }

    static int height() {
        return copy == null ? 1 : copy.height;
    }
}
