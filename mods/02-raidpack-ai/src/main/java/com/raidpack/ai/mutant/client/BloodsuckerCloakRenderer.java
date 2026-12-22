package com.raidpack.ai.mutant.client;

import com.google.common.collect.ImmutableMap;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.math.Axis;
import com.raidpack.ExampleMod;
import com.raidpack.ai.mutant.BloodsuckerRules;
import com.raidpack.ai.mutant.MutantEntity;
import com.raidpack.client.CompletedWorldRender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.io.IOException;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

/**
 * Late-pass pure optical-refraction transition renderer for bloodsuckers.
 *
 * <p>Runs inside {@link CompletedWorldRender} after Oculus/Iris has composited
 * the world and before the first-person hand clears depth. Solid flesh is always
 * drawn inside the native {@link MutantRenderer} pass so Hysteria/Oculus lighting
 * and atmospheric fog match the world 1:1. Fully cloaked bloodsuckers draw zero
 * pixels; this pass only draws the brief air-refraction wave along the active
 * dissolve frontier and short transition wake, with zero vanilla particles.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class BloodsuckerCloakRenderer {
    private static final ResourceLocation SHADER_ID = new ResourceLocation(ExampleMod.MODID, "bloodsucker_cloak");
    private static final long WAKE_DURATION_NANOS = 200_000_000L;
    private static final int MAX_WAKES = 10;

    /**
     * Private vertex format so Oculus/Iris never extends these late-pass
     * triangles with world-entity tangent attributes.
     */
    static final VertexFormat CLOAK_FORMAT = new VertexFormat(ImmutableMap.<String, VertexFormatElement>builder()
            .put("Position", DefaultVertexFormat.ELEMENT_POSITION)
            .put("Color", DefaultVertexFormat.ELEMENT_COLOR)
            .put("UV0", DefaultVertexFormat.ELEMENT_UV0)
            .put("Normal", DefaultVertexFormat.ELEMENT_NORMAL)
            .put("Padding", DefaultVertexFormat.ELEMENT_PADDING)
            .build());

    private static volatile ShaderInstance cloakShader;
    private static final BufferBuilder BUILDER = new BufferBuilder(524288);
    private static final List<PendingCloak> PENDING = new ArrayList<>(4);
    private static final List<RefractionWake> WAKES = new ArrayList<>(MAX_WAKES);
    private static final CloakSceneCapture CAPTURE = new CloakSceneCapture();

    private record PendingCloak(
            MutantModel model,
            float[][] posed,
            double x, double y, double z,
            float bodyYaw,
            float groundMinY,
            float cloakAmount,
            float cloakGlitch,
            byte cloakState,
            double distSqr
    ) {}

    private record RefractionWake(
            MutantModel model,
            float[][] posed,
            double x, double y, double z,
            float bodyYaw,
            float groundMinY,
            long createdNanos
    ) {}

    private BloodsuckerCloakRenderer() {}

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> CompletedWorldRender.register(BloodsuckerCloakRenderer::renderCompletedWorld));
    }

    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) {
        cloakShader = null;
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(), SHADER_ID, CLOAK_FORMAT),
                    shader -> cloakShader = shader);
        } catch (IOException error) {
            ExampleMod.LOGGER.warn("Bloodsucker optical cloak shader {} failed to load", SHADER_ID, error);
        }
    }

    static boolean isReady() {
        return cloakShader != null;
    }

    /** Enqueues a transitioning bloodsucker for the brief frontier refraction pass. */
    static void enqueue(MutantEntity entity, MutantModel model, float partial,
                        float bodyYaw, float cloakAmount, float cloakGlitch, double distSqr,
                        boolean captureWake) {
        if (entity == null || model == null || entity.hasCorpse() || entity.deathTime > 0) return;
        double x = Mth.lerp(partial, entity.xOld, entity.getX());
        double y = Mth.lerp(partial, entity.yOld, entity.getY());
        double z = Mth.lerp(partial, entity.zOld, entity.getZ());
        float[][] snapshot = model.snapshot();
        if (captureWake) {
            addWake(model, snapshot, x, y, z, bodyYaw, model.groundMinY);
        }
        PENDING.add(new PendingCloak(model, snapshot, x, y, z, bodyYaw, model.groundMinY,
                cloakAmount, cloakGlitch, entity.cloakState(), distSqr));
    }

    /** Captures a short air-refraction wake when a bloodsucker finishes snapping visible or vanishes. */
    static void captureWakeOnly(MutantEntity entity, MutantModel model, float partial, float bodyYaw) {
        if (entity == null || model == null || entity.hasCorpse() || entity.deathTime > 0) return;
        double x = Mth.lerp(partial, entity.xOld, entity.getX());
        double y = Mth.lerp(partial, entity.yOld, entity.getY());
        double z = Mth.lerp(partial, entity.zOld, entity.getZ());
        addWake(model, model.snapshot(), x, y, z, bodyYaw, model.groundMinY);
    }

    private static void addWake(MutantModel model, float[][] snapshot, double x, double y, double z,
                                float bodyYaw, float groundMinY) {
        if (WAKES.size() >= MAX_WAKES) {
            WAKES.remove(0);
        }
        WAKES.add(new RefractionWake(model, snapshot, x, y, z, bodyYaw, groundMinY, System.nanoTime()));
    }

    static void invalidateAll() {
        PENDING.clear();
        WAKES.clear();
        RenderSystem.recordRenderCall(CAPTURE::destroy);
    }

    private static void pruneWakes(long nowNanos) {
        if (WAKES.isEmpty()) return;
        Iterator<RefractionWake> it = WAKES.iterator();
        while (it.hasNext()) {
            if (nowNanos - it.next().createdNanos() >= WAKE_DURATION_NANOS) {
                it.remove();
            }
        }
    }

    private static void renderCompletedWorld(Minecraft mc, float partial, PoseStack worldPose,
                                             Matrix4f worldProjection) {
        long nowNanos = System.nanoTime();
        pruneWakes(nowNanos);
        if (PENDING.isEmpty() && WAKES.isEmpty()) {
            return;
        }
        ShaderInstance shader = cloakShader;
        if (shader == null || mc.level == null || mc.player == null) {
            PENDING.clear();
            return;
        }
        RenderTarget main = mc.getMainRenderTarget();
        if (main == null || main.width <= 0 || main.height <= 0) {
            PENDING.clear();
            return;
        }
        boolean hasBodies = !PENDING.isEmpty();
        if (!CAPTURE.capture(main, hasBodies)) {
            PENDING.clear();
            return;
        }
        int sceneColorTex = CAPTURE.colorTextureId();
        if (sceneColorTex <= 0) {
            PENDING.clear();
            return;
        }
        boolean depthRestorable = hasBodies && CAPTURE.hasDepth();
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        float timeSeconds = (float) (((mc.level.getGameTime() % 24000L) + partial) / 20.0D);

        PENDING.sort(Comparator.comparingDouble(PendingCloak::distSqr).reversed());

        boolean wroteDepth = false;
        try (CloakRenderPass ignored = new CloakRenderPass(mc, worldProjection)) {
            setUniform2(shader, "OutSize", CAPTURE.width(), CAPTURE.height());
            setUniform1(shader, "CloakTime", timeSeconds);

            Matrix4f worldView = worldPose.last().pose();

            // 1. Short pure-air collapse wake against clean world depth.
            for (int i = 0; i < WAKES.size(); i++) {
                RefractionWake wake = WAKES.get(i);
                float age = (nowNanos - wake.createdNanos()) / (float) WAKE_DURATION_NANOS;
                if (age >= 1.0F) continue;
                float wakeAlpha = (1.0F - age) * (1.0F - age) * 0.42F;
                drawWake(shader, sceneColorTex, worldView, camera, wake, wakeAlpha);
            }

            // 2. Frontier optical refraction along transitioning bloodsucker silhouettes.
            for (int i = 0; i < PENDING.size(); i++) {
                PendingCloak item = PENDING.get(i);
                drawTransitionWave(shader, sceneColorTex, worldView, camera, item, depthRestorable);
                if (depthRestorable) wroteDepth = true;
            }
        } finally {
            PENDING.clear();
            if (wroteDepth) {
                CAPTURE.restoreDepth(main);
            }
        }
    }

    private static void drawWake(ShaderInstance shader, int sceneColorTex,
                                 Matrix4f worldView, Vec3 camera, RefractionWake wake, float wakeAlpha) {
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        applyEntityTransform(modelView, worldView, wake.x() - camera.x, wake.y() - camera.y,
                wake.z() - camera.z, wake.bodyYaw(), wake.groundMinY());
        RenderSystem.applyModelViewMatrix();
        try {
            bindSceneSampler(shader, sceneColorTex);
            setUniform1(shader, "CloakAmount", 1.0F);
            setUniform1(shader, "CloakGlitch", 0.0F);
            setUniform1(shader, "DissolveDir", 1.0F);
            setUniform1(shader, "DepthOnly", 0.0F);
            setUniform1(shader, "WakeAlpha", wakeAlpha);

            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.enableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShader(() -> shader);

            submitModelTriangles(wake.model(), wake.posed());
        } finally {
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
        }
    }

    private static void drawTransitionWave(ShaderInstance shader, int sceneColorTex,
                                           Matrix4f worldView, Vec3 camera, PendingCloak item,
                                           boolean useDepthPrepass) {
        float dissolveDir = item.cloakState() == BloodsuckerRules.CLOAK_AMBUSH ? -1.0F : 1.0F;

        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        applyEntityTransform(modelView, worldView, item.x() - camera.x, item.y() - camera.y,
                item.z() - camera.z, item.bodyYaw(), item.groundMinY());
        RenderSystem.applyModelViewMatrix();
        try {
            bindSceneSampler(shader, sceneColorTex);
            setUniform1(shader, "CloakAmount", item.cloakAmount());
            setUniform1(shader, "CloakGlitch", item.cloakGlitch());
            setUniform1(shader, "DissolveDir", dissolveDir);
            setUniform1(shader, "WakeAlpha", 0.0F);
            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
            RenderSystem.setShader(() -> shader);

            if (useDepthPrepass) {
                // Pass 1: closest front-surface depth (prevents internal limb overlap on the wave).
                setUniform1(shader, "DepthOnly", 1.0F);
                RenderSystem.colorMask(false, false, false, false);
                RenderSystem.depthMask(true);
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
                RenderSystem.disableBlend();
                submitModelTriangles(item.model(), item.posed());

                // Pass 2: shade pure refraction frontier where depth matches front surface.
                setUniform1(shader, "DepthOnly", 0.0F);
                RenderSystem.colorMask(true, true, true, true);
                RenderSystem.depthMask(false);
                RenderSystem.depthFunc(GL11.GL_EQUAL);
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                submitModelTriangles(item.model(), item.posed());
            } else {
                setUniform1(shader, "DepthOnly", 0.0F);
                RenderSystem.colorMask(true, true, true, true);
                RenderSystem.depthMask(false);
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                submitModelTriangles(item.model(), item.posed());
            }
        } finally {
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
        }
    }

    private static void applyEntityTransform(PoseStack modelView, Matrix4f worldView,
                                             double relX, double relY, double relZ,
                                             float bodyYaw, float groundMinY) {
        modelView.setIdentity();
        modelView.last().pose().set(worldView);
        modelView.translate(relX, relY, relZ);
        modelView.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
        modelView.translate(0.0D, -groundMinY, 0.0D);
    }

    private static void submitModelTriangles(MutantModel model, float[][] posed) {
        BUILDER.begin(VertexFormat.Mode.TRIANGLES, CLOAK_FORMAT);
        model.emitCloakTriangles(BUILDER, posed);
        BufferUploader.drawWithShader(BUILDER.end());
    }

    private static void bindSceneSampler(ShaderInstance shader, int sceneColorTex) {
        shader.setSampler("SceneColor", sceneColorTex);
        // Invalidate GlStateManager's cached texture binding after raw-GL shader pipelines (Oculus).
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GlStateManager._bindTexture(0);
    }

    private static void setUniform1(ShaderInstance shader, String name, float v) {
        var u = shader.getUniform(name);
        if (u != null) u.set(v);
    }

    private static void setUniform2(ShaderInstance shader, String name, float x, float y) {
        var u = shader.getUniform(name);
        if (u != null) u.set(x, y);
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
    public static final class ForgeLifecycle {
        private ForgeLifecycle() {}

        @SubscribeEvent
        public static void onRenderTickEnd(TickEvent.RenderTickEvent event) {
            if (event.phase == TickEvent.Phase.END && !PENDING.isEmpty()) {
                PENDING.clear();
            }
        }

        @SubscribeEvent
        public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
            invalidateAll();
        }

        @SubscribeEvent
        public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
            invalidateAll();
        }
    }

    /** Preserves and restores all OpenGL / RenderSystem state around the completed-world pass. */
    private static final class CloakRenderPass implements AutoCloseable {
        private final int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        private final int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        private final int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        private final boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        private final boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        private final boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        private final boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        private final int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        private final int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        private final int dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        private final int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        private final int dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        private final int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        private final int boundTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        private final int texUnit0;
        private final int shaderTex0 = RenderSystem.getShaderTexture(0);
        private final ShaderInstance shader = RenderSystem.getShader();
        private final float[] color = RenderSystem.getShaderColor().clone();
        private final Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        private final VertexSorting sorting = RenderSystem.getVertexSorting();
        private final int[] viewport = new int[4];
        private final int[] colorMask = new int[4];

        CloakRenderPass(Minecraft mc, Matrix4f worldProjection) {
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            GL11.glGetIntegerv(GL11.GL_COLOR_WRITEMASK, colorMask);
            RenderSystem.activeTexture(GL13.GL_TEXTURE0);
            texUnit0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            mc.getMainRenderTarget().bindWrite(true);
            RenderSystem.setProjectionMatrix(new Matrix4f(worldProjection), VertexSorting.DISTANCE_TO_ORIGIN);
            PoseStack modelView = RenderSystem.getModelViewStack();
            modelView.pushPose();
            modelView.setIdentity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.colorMask(true, true, true, true);
        }

        @Override
        public void close() {
            RenderSystem.getModelViewStack().popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.setShaderTexture(0, shaderTex0);
            RenderSystem.activeTexture(GL13.GL_TEXTURE0);
            GlStateManager._bindTexture(texUnit0);
            RenderSystem.activeTexture(activeTexture);
            GlStateManager._bindTexture(boundTexture);
            GlStateManager._glUseProgram(program);
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.depthMask(depthMask);
            RenderSystem.depthFunc(depthFunc);
            RenderSystem.colorMask(colorMask[0] != 0, colorMask[1] != 0, colorMask[2] != 0, colorMask[3] != 0);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        }
    }

    /** Captures scene color and (optionally) depth for refraction + clean depth restoration. */
    private static final class CloakSceneCapture {
        private TextureTarget copy;
        private int depthFormat;
        private int sourceDepth = -1;
        private int sourceFramebuffer = -1;
        private boolean depthReady;
        private boolean depthCaptured;

        boolean capture(RenderTarget main, boolean includeDepth) {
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
                        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
                        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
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
                                    stencil ? GL30.GL_DEPTH_STENCIL : GL30.GL_DEPTH_COMPONENT,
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
                    } else {
                        depthReady = false;
                    }
                }
                boolean canBlitDepth = wantDepth && depthReady && copy.getDepthTextureId() > 0;
                int mask = canBlitDepth
                        ? (GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT)
                        : GL11.GL_COLOR_BUFFER_BIT;
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, copy.frameBufferId);
                GlStateManager._glBlitFrameBuffer(
                        0, 0, main.width, main.height,
                        0, 0, copy.width, copy.height,
                        mask, GL11.GL_NEAREST);
                depthCaptured = canBlitDepth;
                return copy.getColorTextureId() != 0;
            } finally {
                GlStateManager._bindTexture(texture);
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
                RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            }
        }

        /** Restores unmodified world depth back to the main target after front-face depth pre-passes. */
        void restoreDepth(RenderTarget main) {
            if (!depthCaptured || copy == null || main == null
                    || copy.width != main.width || copy.height != main.height
                    || copy.getDepthTextureId() <= 0) {
                return;
            }
            int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            try {
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, copy.frameBufferId);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, main.frameBufferId);
                GlStateManager._glBlitFrameBuffer(
                        0, 0, copy.width, copy.height,
                        0, 0, main.width, main.height,
                        GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);
            } finally {
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            }
        }

        boolean hasDepth() {
            return depthCaptured && copy != null && copy.getDepthTextureId() > 0;
        }

        int colorTextureId() {
            return copy == null ? 0 : copy.getColorTextureId();
        }

        int width() {
            return copy == null ? 1 : copy.width;
        }

        int height() {
            return copy == null ? 1 : copy.height;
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
            depthCaptured = false;
        }
    }
}
