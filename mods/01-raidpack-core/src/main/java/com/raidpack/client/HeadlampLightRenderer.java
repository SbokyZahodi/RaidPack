package com.raidpack.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.raidpack.ExampleMod;
import com.raidpack.compat.oculus.OculusHeadlampUniforms;
import com.raidpack.inventory.HeadlampProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.io.IOException;

/**
 * Per-frame deferred spotlight pass for wearable headlamps.
 *
 * <p>Runs in {@link CompletedWorldRender} (after world/Oculus composition, before
 * the first-person hand pass clears depth) so the beam updates every rendered
 * frame with zero chunk rebuilds, zero voxel grid stepping, real depth-normal
 * shading, and full shader-pack independence.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class HeadlampLightRenderer {
    private static final ResourceLocation SHADER_ID = new ResourceLocation(ExampleMod.MODID, "headlamp_light");
    private static final double POWER_ON_TAU_SEC = 0.026;
    private static final double POWER_OFF_TAU_SEC = 0.034;
    private static final double AMBIENT_TAU_SEC = 0.22;
    private static final double IDLE_RELEASE_SEC = 3.0;

    private static volatile ShaderInstance shader;
    private static volatile boolean shaderFailed;
    private static HeadlampProfile lastProfile = HeadlampProfile.STALKER_LED;
    private static boolean lastWasNvgIr;
    private static float smoothedPower;
    private static float smoothedAmbient;
    private static boolean ambientInitialized;
    private static long lastFrameNanos;
    private static double idleSeconds;
    private static ClientLevel lastLevel;

    private HeadlampLightRenderer() {
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModBus {
        private ModBus() {
        }

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> CompletedWorldRender.register(HeadlampLightRenderer::renderCompletedWorld));
        }

        @SubscribeEvent
        public static void onRegisterShaders(RegisterShadersEvent event) {
            shader = null;
            shaderFailed = false;
            try {
                event.registerShader(new ShaderInstance(event.getResourceProvider(), SHADER_ID,
                        DefaultVertexFormat.POSITION), loaded -> {
                            shader = loaded;
                            ExampleMod.LOGGER.info("Loaded headlamp spotlight shader {}", SHADER_ID);
                        });
            } catch (IOException exception) {
                shaderFailed = true;
                ExampleMod.LOGGER.warn("Headlamp spotlight shader {} is unavailable", SHADER_ID, exception);
            }
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        reset();
    }

    private static void reset() {
        smoothedPower = 0.0F;
        lastWasNvgIr = false;
        smoothedAmbient = 0.0F;
        ambientInitialized = false;
        lastFrameNanos = 0L;
        idleSeconds = 0.0;
        lastLevel = null;
        OculusHeadlampUniforms.reset();
        com.raidpack.compat.oculus.OculusAnomalyLightUniforms.reset();
        HeadlampSceneCapture.release();
    }

    public static void renderCompletedWorld(Minecraft mc, float partialTick,
                                            PoseStack worldPose, Matrix4f worldProjection) {
        if (mc.level == null || mc.player == null) {
            reset();
            return;
        }
        // When an Oculus shaderpack (Hysteria / Zone Lite) is actively consuming our native
        // G-buffer headlamp uniforms, step aside so lighting uses true unlit albedo & normals.
        if (OculusHeadlampUniforms.isNativeShaderConsuming()) {
            smoothedPower = 0.0F;
            HeadlampSceneCapture.release();
            return;
        }
        if (lastLevel != mc.level) {
            lastLevel = mc.level;
            ambientInitialized = false;
            lastFrameNanos = 0L;
            smoothedPower = 0.0F;
            lastWasNvgIr = false;
        }

        long now = System.nanoTime();
        double dt = 0.0;
        if (lastFrameNanos != 0L && !mc.isPaused()) {
            dt = Math.min(0.10, Math.max(0.0, (now - lastFrameNanos) * 1.0e-9));
        }
        lastFrameNanos = now;

        boolean allowed = (mc.player.isAlive() || PlayerDeathClient.preserveScreenEffects(mc.player))
                && !mc.player.isSpectator();
        HeadlampProfile activeProfile = allowed ? ProjectYNvgClient.activeHeadEmitterProfile(mc) : null;
        boolean nvgIr = activeProfile != null && ProjectYNvgClient.isActiveEmitterNvgIr(mc);
        if (activeProfile != null) {
            lastProfile = activeProfile;
        }
        if (nvgIr) {
            float w = ProjectYNvgClient.warmup(partialTick);
            float t = Mth.clamp(w / 0.22F, 0.0F, 1.0F);
            smoothedPower = t * t * (3.0F - 2.0F * t);
            lastWasNvgIr = true;
        } else if (lastWasNvgIr) {
            smoothedPower = 0.0F;
            lastWasNvgIr = false;
            if (activeProfile != null) {
                smoothedPower = advanceSmooth(smoothedPower, 1.0F, dt, POWER_ON_TAU_SEC);
            }
        } else {
            float targetPower = activeProfile != null ? 1.0F : 0.0F;
            smoothedPower = advanceSmooth(smoothedPower, targetPower, dt,
                    targetPower > smoothedPower ? POWER_ON_TAU_SEC : POWER_OFF_TAU_SEC);
        }

        if (smoothedPower <= 0.002F) {
            smoothedPower = 0.0F;
            idleSeconds += dt;
            if (idleSeconds >= IDLE_RELEASE_SEC) {
                HeadlampSceneCapture.release();
            }
            return;
        }
        idleSeconds = 0.0;

        ShaderInstance activeShader = shader;
        if (activeShader == null || shaderFailed || lastProfile == null) {
            return;
        }

        Vec3 eyePos = mc.player.getEyePosition(partialTick);
        float ambientTarget = sampleAmbientHint(mc.level, eyePos);
        if (!ambientInitialized) {
            smoothedAmbient = ambientTarget;
            ambientInitialized = true;
        } else {
            smoothedAmbient = advanceSmooth(smoothedAmbient, ambientTarget, dt, AMBIENT_TAU_SEC);
        }

        boolean firstPerson = mc.options.getCameraType().isFirstPerson();
        Vector3f lightPosView = new Vector3f();
        Vector3f lightDirView = new Vector3f();
        computeViewBeam(mc, partialTick, worldPose.last().pose(), firstPerson, eyePos, lightPosView, lightDirView);

        boolean underwater = mc.gameRenderer.getMainCamera().getFluidInCamera() == FogType.WATER;
        if (!HeadlampSceneCapture.capture(mc.getMainRenderTarget()) || !HeadlampSceneCapture.ready()) {
            return;
        }

        Matrix4f invProj = new Matrix4f(worldProjection).invert();
        try {
            drawSpotlight(mc, activeShader, worldProjection, invProj, lastProfile,
                    lightPosView, lightDirView, smoothedPower, smoothedAmbient, underwater, firstPerson);
        } catch (RuntimeException exception) {
            shaderFailed = true;
            ExampleMod.LOGGER.warn("Headlamp spotlight pass disabled until resource reload", exception);
        }
    }

    static float advanceSmooth(float current, float target, double dtSeconds, double tauSeconds) {
        if (dtSeconds <= 0.0 || tauSeconds <= 1.0e-6) {
            return current;
        }
        float alpha = (float) (1.0 - Math.exp(-dtSeconds / tauSeconds));
        float next = current + (target - current) * alpha;
        if (Math.abs(target - next) < 0.0015F) {
            return target;
        }
        return Mth.clamp(next, 0.0F, 1.0F);
    }

    private static float sampleAmbientHint(ClientLevel level, Vec3 eyePos) {
        BlockPos pos = BlockPos.containing(eyePos);
        if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos)) {
            return 0.0F;
        }
        float sky = level.getBrightness(LightLayer.SKY, pos) / 15.0F;
        float block = level.getBrightness(LightLayer.BLOCK, pos) / 15.0F;
        float daylight = Mth.clamp(1.0F - level.getSkyDarken() / 11.0F, 0.0F, 1.0F);
        return Mth.clamp(Math.max(sky * daylight, block * 0.80F), 0.0F, 1.0F);
    }

    private static void computeViewBeam(Minecraft mc, float partialTick, Matrix4f worldView,
                                        boolean firstPerson, Vec3 eyePos,
                                        Vector3f outPos, Vector3f outDir) {
        if (firstPerson) {
            // Forehead offset above the eyes gives subtle 3D relief on ledges, stairs and pipes
            // while tracking head rotation 1:1 on every single rendered frame.
            outPos.set(0.014F, 0.088F, -0.045F);
            outDir.set(0.0F, -0.022F, -1.0F).normalize();
            return;
        }
        Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
        Vec3 look = mc.player.getViewVector(partialTick).normalize();
        Vec3 lampWorld = eyePos.add(0.0, 0.095, 0.0).add(look.scale(0.16));
        worldView.transformPosition(
                (float) (lampWorld.x - camPos.x),
                (float) (lampWorld.y - camPos.y),
                (float) (lampWorld.z - camPos.z),
                outPos);
        worldView.transformDirection((float) look.x, (float) look.y, (float) look.z, outDir).normalize();
    }

    private static void drawSpotlight(Minecraft mc, ShaderInstance activeShader,
                                      Matrix4f projection, Matrix4f invProjection,
                                      HeadlampProfile profile,
                                      Vector3f lightPos, Vector3f lightDir,
                                      float power, float ambientHint,
                                      boolean underwater, boolean firstPerson) {
        int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
        int tex0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        RenderSystem.activeTexture(GL13.GL_TEXTURE1);
        int tex1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
        int oldShaderTex0 = RenderSystem.getShaderTexture(0);
        int oldShaderTex1 = RenderSystem.getShaderTexture(1);
        ShaderInstance oldShader = RenderSystem.getShader();
        int[] viewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);

        try {
            mc.getMainRenderTarget().bindWrite(true);
            activeShader.setSampler("SceneColor", HeadlampSceneCapture.colorTextureId());
            activeShader.setSampler("SceneDepth", HeadlampSceneCapture.depthTextureId());
            setMatrix(activeShader, "LightProjMat", projection);
            setMatrix(activeShader, "InverseProjMat", invProjection);
            setUniform2(activeShader, "OutSize", HeadlampSceneCapture.width(), HeadlampSceneCapture.height());
            setUniform3(activeShader, "LightPos", lightPos.x, lightPos.y, lightPos.z);
            setUniform3(activeShader, "LightDir", lightDir.x, lightDir.y, lightDir.z);

            float rangeScale = underwater ? 0.62F : 1.0F;
            setUniform4(activeShader, "BeamParams",
                    profile.range() * rangeScale,
                    profile.innerCos(),
                    profile.outerCos(),
                    profile.intensity());
            setUniform4(activeShader, "SpillParams",
                    profile.spillRange() * rangeScale,
                    profile.spillOuterCos(),
                    profile.spillIntensity(),
                    profile.dustScatter() * (underwater ? 1.45F : 1.0F));
            setUniform3(activeShader, "LightColor",
                    profile.coreR() * (underwater ? 0.85F : 1.0F),
                    profile.coreG() * (underwater ? 0.97F : 1.0F),
                    profile.coreB() * (underwater ? 1.06F : 1.0F));
            setUniform4(activeShader, "EnvParams",
                    power,
                    ambientHint,
                    underwater ? 1.0F : 0.0F,
                    firstPerson ? 1.0F : 0.0F);

            // Invalidate GlStateManager's cache so ShaderInstance.apply() always issues real GL binds after Oculus.
            GlStateManager._activeTexture(GL13.GL_TEXTURE1);
            GlStateManager._bindTexture(0);
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            GlStateManager._bindTexture(0);

            RenderSystem.disableScissor();
            RenderSystem.disableBlend();
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.setShader(() -> activeShader);
            BufferBuilder buffer = Tesselator.getInstance().getBuilder();
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            buffer.vertex(-1.0D, -1.0D, 0.0D).endVertex();
            buffer.vertex(1.0D, -1.0D, 0.0D).endVertex();
            buffer.vertex(1.0D, 1.0D, 0.0D).endVertex();
            buffer.vertex(-1.0D, 1.0D, 0.0D).endVertex();
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            RenderSystem.setShader(() -> oldShader);
            RenderSystem.setShaderTexture(0, oldShaderTex0);
            RenderSystem.setShaderTexture(1, oldShaderTex1);
            RenderSystem.activeTexture(GL13.GL_TEXTURE1);
            GlStateManager._bindTexture(tex1);
            RenderSystem.activeTexture(GL13.GL_TEXTURE0);
            GlStateManager._bindTexture(tex0);
            RenderSystem.activeTexture(activeTexture);
            GlStateManager._bindTexture(texture);
            GlStateManager._glUseProgram(program);
            RenderSystem.depthMask(depthMask);
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (scissor) GlStateManager._enableScissorTest();
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        }
    }

    private static void setMatrix(ShaderInstance s, String name, Matrix4f value) {
        if (s.getUniform(name) != null) s.getUniform(name).set(value);
    }

    private static void setUniform2(ShaderInstance s, String name, float x, float y) {
        if (s.getUniform(name) != null) s.getUniform(name).set(x, y);
    }

    private static void setUniform3(ShaderInstance s, String name, float x, float y, float z) {
        if (s.getUniform(name) != null) s.getUniform(name).set(x, y, z);
    }

    private static void setUniform4(ShaderInstance s, String name, float x, float y, float z, float w) {
        if (s.getUniform(name) != null) s.getUniform(name).set(x, y, z, w);
    }
}
