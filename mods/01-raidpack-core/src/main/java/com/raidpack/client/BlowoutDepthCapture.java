package com.raidpack.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.raidpack.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.IntBuffer;

/**
 * Provides pre-translucent ("solid") depth alongside completed-world scene color/depth
 * during active blowouts so the procedural blowout sky, lightning bolts, and outdoor
 * hurricane wind particles remain visible through translucent glass windows while still
 * being occluded by opaque walls, roofs, terrain, and trees.
 *
 * <ul>
 *   <li>With Oculus/Iris shaders active: reads Iris's native {@code depthtex1}
 *       ({@code RenderTargets.getDepthTextureNoTranslucents()}) with zero extra depth blit.</li>
 *   <li>Without Oculus (Vanilla/Embeddium): blits the main depth buffer at
 *       {@link RenderLevelStageEvent.Stage#AFTER_BLOCK_ENTITIES}, strictly before
 *       translucent blocks are drawn.</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
final class BlowoutDepthCapture {
    record Capture(int solidDepthTex, int sceneDepthTex, int sceneColorTex, int width, int height) {
        static final Capture NONE = new Capture(0, 0, 0, 1, 1);

        boolean ready() {
            return solidDepthTex > 0 && sceneDepthTex > 0 && sceneColorTex > 0 && width > 0 && height > 0;
        }
    }

    private static final DepthTargetHolder SCENE_COPY = new DepthTargetHolder();
    private static final DepthTargetHolder VANILLA_SOLID_DEPTH = new DepthTargetHolder();

    private static boolean vanillaSolidCaptured;
    private static int vanillaSolidFrameWidth;
    private static int vanillaSolidFrameHeight;

    private static boolean irisResolved;
    private static Method irisGetPipelineManager;
    private static Method pipelineManagerGetPipelineNullable;
    private static Class<?> irisRenderingPipelineClass;
    private static Field irisRenderTargetsField;
    private static Method renderTargetsGetNoTranslucents;
    private static Method renderTargetsGetCurrentWidth;
    private static Method renderTargetsGetCurrentHeight;
    private static Method depthTextureGetId;

    private BlowoutDepthCapture() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        vanillaSolidCaptured = false;
        Minecraft mc = Minecraft.getInstance();
        BlowoutClient.Snapshot snapshot = BlowoutClient.snapshot();
        if (mc.level == null || mc.player == null || !snapshot.active()
                || !mc.level.dimension().equals(Level.OVERWORLD)
                || mc.gameRenderer.getMainCamera().getFluidInCamera() != FogType.NONE) {
            return;
        }
        RenderTarget main = mc.getMainRenderTarget();
        if (main == null || main.width <= 0 || main.height <= 0) {
            return;
        }
        // When Oculus/Iris is running a shaderpack, its native depthtex1 already holds
        // pre-translucent depth; skip the extra Vanilla blit.
        if (resolveOculusSolidDepth(main.width, main.height) > 0) {
            return;
        }
        if (VANILLA_SOLID_DEPTH.capture(main, false, true)) {
            vanillaSolidCaptured = true;
            vanillaSolidFrameWidth = main.width;
            vanillaSolidFrameHeight = main.height;
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        release();
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        release();
    }

    static void release() {
        vanillaSolidCaptured = false;
        RenderSystem.recordRenderCall(() -> {
            SCENE_COPY.destroy();
            VANILLA_SOLID_DEPTH.destroy();
        });
    }

    /**
     * Captures the pre-grade scene color and full scene depth (including glass) and pairs them
     * with the pre-translucent solid depth for the current frame.
     */
    static Capture prepareCompletedWorld(Minecraft mc) {
        RenderTarget main = mc.getMainRenderTarget();
        if (main == null || main.width <= 0 || main.height <= 0 || !main.useDepth || main.getDepthTextureId() <= 0) {
            vanillaSolidCaptured = false;
            return Capture.NONE;
        }

        int solidTex = resolveOculusSolidDepth(main.width, main.height);
        if (solidTex <= 0 && vanillaSolidCaptured
                && vanillaSolidFrameWidth == main.width
                && vanillaSolidFrameHeight == main.height) {
            solidTex = VANILLA_SOLID_DEPTH.depthTextureId();
        }
        vanillaSolidCaptured = false;

        if (solidTex <= 0) {
            return Capture.NONE;
        }
        if (!SCENE_COPY.capture(main, true, true)) {
            return Capture.NONE;
        }
        int sceneDepthTex = SCENE_COPY.depthTextureId();
        int sceneColorTex = SCENE_COPY.colorTextureId();
        if (sceneDepthTex <= 0 || sceneColorTex <= 0) {
            return Capture.NONE;
        }
        return new Capture(solidTex, sceneDepthTex, sceneColorTex, main.width, main.height);
    }

    private static int resolveOculusSolidDepth(int expectedWidth, int expectedHeight) {
        if (!irisResolved) {
            irisResolved = true;
            try {
                Class<?> irisClass = Class.forName("net.irisshaders.iris.Iris");
                irisGetPipelineManager = irisClass.getMethod("getPipelineManager");
                Class<?> managerClass = Class.forName("net.irisshaders.iris.pipeline.PipelineManager");
                pipelineManagerGetPipelineNullable = managerClass.getMethod("getPipelineNullable");
                irisRenderingPipelineClass = Class.forName("net.irisshaders.iris.pipeline.IrisRenderingPipeline");
                irisRenderTargetsField = irisRenderingPipelineClass.getDeclaredField("renderTargets");
                irisRenderTargetsField.setAccessible(true);
                Class<?> renderTargetsClass = Class.forName("net.irisshaders.iris.targets.RenderTargets");
                renderTargetsGetNoTranslucents = renderTargetsClass.getMethod("getDepthTextureNoTranslucents");
                renderTargetsGetCurrentWidth = renderTargetsClass.getMethod("getCurrentWidth");
                renderTargetsGetCurrentHeight = renderTargetsClass.getMethod("getCurrentHeight");
                Class<?> depthTexClass = Class.forName("net.irisshaders.iris.targets.DepthTexture");
                depthTextureGetId = depthTexClass.getMethod("getTextureId");
            } catch (ReflectiveOperationException | LinkageError ignored) {
                irisGetPipelineManager = null;
            }
        }
        if (irisGetPipelineManager == null) {
            return 0;
        }
        try {
            Object manager = irisGetPipelineManager.invoke(null);
            if (manager == null) {
                return 0;
            }
            Object pipeline = pipelineManagerGetPipelineNullable.invoke(manager);
            if (pipeline == null || !irisRenderingPipelineClass.isInstance(pipeline)) {
                return 0;
            }
            Object renderTargets = irisRenderTargetsField.get(pipeline);
            if (renderTargets == null) {
                return 0;
            }
            int w = (int) renderTargetsGetCurrentWidth.invoke(renderTargets);
            int h = (int) renderTargetsGetCurrentHeight.invoke(renderTargets);
            if (w != expectedWidth || h != expectedHeight) {
                return 0;
            }
            Object depthTex = renderTargetsGetNoTranslucents.invoke(renderTargets);
            if (depthTex == null) {
                return 0;
            }
            return (int) depthTextureGetId.invoke(depthTex);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return 0;
        }
    }

    private static final class DepthTargetHolder {
        private TextureTarget copy;
        private int depthFormat;
        private int sourceDepth = -1;
        private int sourceFramebuffer = -1;
        private boolean depthReady;

        boolean capture(RenderTarget main, boolean includeColor, boolean includeDepth) {
            if (main == null || main.width <= 0 || main.height <= 0) {
                return false;
            }
            boolean wantDepth = includeDepth && main.useDepth && main.getDepthTextureId() > 0;
            if (includeDepth && !wantDepth) {
                return false;
            }
            boolean recreated = copy == null || copy.width != main.width || copy.height != main.height
                    || copy.useDepth != wantDepth
                    || (wantDepth && copy.isStencilEnabled() != main.isStencilEnabled());
            boolean depthChanged = wantDepth && (recreated || sourceDepth != main.getDepthTextureId()
                    || sourceFramebuffer != main.frameBufferId);

            int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            int[] viewport = new int[4];
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);

            try {
                if (recreated) {
                    destroy();
                    copy = new TextureTarget(main.width, main.height, wantDepth, Minecraft.ON_OSX);
                    if (wantDepth && main.isStencilEnabled()) {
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

                if (wantDepth && (!depthReady || copy.getDepthTextureId() <= 0)) {
                    return false;
                }
                int mask = (includeColor ? GL11.GL_COLOR_BUFFER_BIT : 0)
                        | (wantDepth ? GL11.GL_DEPTH_BUFFER_BIT : 0);
                if (mask == 0) {
                    return false;
                }
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, copy.frameBufferId);
                GlStateManager._glBlitFrameBuffer(
                        0, 0, main.width, main.height,
                        0, 0, copy.width, copy.height,
                        mask, GL11.GL_NEAREST);
                return (!includeColor || copy.getColorTextureId() > 0)
                        && (!wantDepth || copy.getDepthTextureId() > 0);
            } finally {
                GlStateManager._bindTexture(texture);
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
                RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            }
        }

        int depthTextureId() {
            return copy == null ? 0 : copy.getDepthTextureId();
        }

        int colorTextureId() {
            return copy == null ? 0 : copy.getColorTextureId();
        }

        void destroy() {
            if (copy != null) {
                copy.destroyBuffers();
                copy = null;
            }
            depthFormat = 0;
            sourceDepth = -1;
            sourceFramebuffer = -1;
            depthReady = false;
        }
    }
}
