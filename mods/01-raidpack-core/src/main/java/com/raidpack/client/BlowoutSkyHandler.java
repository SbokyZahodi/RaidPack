package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.blowout.BlowoutPhase;
import com.raidpack.blowout.BlowoutPresentation;
import com.raidpack.compat.oculus.OculusWindUniforms;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.io.IOException;
import java.util.function.Consumer;

/**
 * Grades and skies the completed world before the HUD, after Oculus composition.
 * AFTER_LEVEL is still inside the world pipeline and cannot safely receive
 * these fullscreen framebuffer blend passes.
 *
 * <p>The blowout sky is a 2048x1024 equirectangular conversion of the
 * StalCraft 2019 ejection cubemap ({@code gloomycore:sky/world0/test_ejection}).
 * It is sampled by the camera direction into a screen-space quad that is
 * masked by the cleared world depth, so terrain and the first-person hand
 * are never covered.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BlowoutSkyHandler {
    private static final ResourceLocation GRADE_SHADER_ID = new ResourceLocation(ExampleMod.MODID, "blowout_grade");
    private static final ResourceLocation SKY_SHADER_ID = new ResourceLocation(ExampleMod.MODID, "blowout_sky");
    private static final ResourceLocation SKYBOX_SHADER_ID = new ResourceLocation(ExampleMod.MODID, "blowout_skybox");
    private static final ResourceLocation FLASH_SHADER_ID = new ResourceLocation(ExampleMod.MODID, "blowout_flash");
    private static final ResourceLocation FX_ALPHA_SHADER_ID = new ResourceLocation(ExampleMod.MODID, "blowout_fx_alpha");
    private static final ResourceLocation FX_ADD_SHADER_ID = new ResourceLocation(ExampleMod.MODID, "blowout_fx_add");
    private static final ResourceLocation SKY_TEXTURE_ID =
            new ResourceLocation(ExampleMod.MODID, "textures/environment/blowout_sky.png");

    private static volatile ShaderInstance gradeShader;
    private static volatile ShaderInstance skyShader;
    private static volatile ShaderInstance skyboxShader;
    private static volatile ShaderInstance flashShader;
    private static volatile ShaderInstance fxAlphaShader;
    private static volatile ShaderInstance fxAddShader;

    private BlowoutSkyHandler() {
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class GradeShaderRegistration {
        private GradeShaderRegistration() {
        }

        @SubscribeEvent
        public static void onRegisterShaders(RegisterShadersEvent event) {
            gradeShader = null;
            skyShader = null;
            skyboxShader = null;
            flashShader = null;
            fxAlphaShader = null;
            fxAddShader = null;
            register(event, GRADE_SHADER_ID, DefaultVertexFormat.POSITION_COLOR, shader -> gradeShader = shader);
            register(event, SKY_SHADER_ID, DefaultVertexFormat.POSITION_COLOR, shader -> skyShader = shader);
            register(event, SKYBOX_SHADER_ID, DefaultVertexFormat.POSITION, shader -> skyboxShader = shader);
            register(event, FLASH_SHADER_ID, DefaultVertexFormat.POSITION_COLOR, shader -> flashShader = shader);
            register(event, FX_ALPHA_SHADER_ID, DefaultVertexFormat.POSITION_TEX_COLOR, shader -> fxAlphaShader = shader);
            register(event, FX_ADD_SHADER_ID, DefaultVertexFormat.POSITION_TEX_COLOR, shader -> fxAddShader = shader);
        }

        private static void register(RegisterShadersEvent event, ResourceLocation id, VertexFormat format,
                                     Consumer<ShaderInstance> consumer) {
            try {
                event.registerShader(new ShaderInstance(event.getResourceProvider(), id, format), consumer);
            } catch (IOException exception) {
                ExampleMod.LOGGER.warn("Blowout shader {} is unavailable", id, exception);
            }
        }
    }

    /** Called after LevelRenderer returns, before the hand pass clears world depth. */
    public static void renderCompletedWorld(float partialTick, PoseStack worldPose, Matrix4f worldProjection) {
        Minecraft mc = Minecraft.getInstance();
        CompletedWorldRender.dispatch(mc, partialTick, worldPose, worldProjection);
        BlowoutClient.Snapshot snapshot = BlowoutClient.snapshot();
        if (mc.level == null || mc.player == null || !snapshot.active()
                || !mc.level.dimension().equals(Level.OVERWORLD)
                || mc.gameRenderer.getMainCamera().getFluidInCamera() != FogType.NONE) {
            return;
        }
        float intensity = BlowoutClient.visualIntensity(partialTick);
        float overcast = BlowoutClient.visualOvercast(partialTick);
        float pulse = BlowoutOverlay.pulse(partialTick);
        float boltFlash = BlowoutEffectsClient.boltFlash(partialTick);
        boolean hasFx = BlowoutEffectsClient.hasVisibleEffects();
        if (intensity + overcast + pulse + boltFlash <= 0.01F && !hasFx) {
            return;
        }
        // A missing or broken shader must never fall back to a core draw inside
        // the Oculus frame: that fallback is what whitewashed the frame with
        // Hysteria. Skipping keeps fog, shake and sound.
        ShaderInstance grade = gradeShader;
        ShaderInstance sky = skyShader;
        ShaderInstance skybox = skyboxShader;
        ShaderInstance flash = flashShader;
        ShaderInstance fxAlpha = fxAlphaShader;
        ShaderInstance fxAdd = fxAddShader;
        if (grade == null && sky == null && skybox == null && flash == null && fxAlpha == null && fxAdd == null) {
            return;
        }

        ShaderInstance skyboxPass = skybox;
        boolean indoors = snapshot.sheltered() || BlowoutEffectsClient.isSubterranean();
        float flashAmount = BlowoutSkyCurve.flash(Math.max(pulse, boltFlash * 0.85F), intensity);
        float skyAlpha = Math.max(overcast, BlowoutSkyCurve.skyboxAlpha(intensity));
        float hazeAlpha = BlowoutSkyCurve.hazeAlpha(intensity, pulse, skyboxPass != null);
        float flashAlpha = BlowoutSkyCurve.flashOverlayAlpha(pulse, boltFlash, indoors);
        float daylight = Math.max(0.0F, Math.min(1.0F, 1.0F - mc.level.getSkyDarken() / 11.0F));

        // World composition has returned; the main target retains world depth.
        int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        int[] viewport = new int[4];
        int[] colorMask = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        GL11.glGetIntegerv(GL11.GL_COLOR_WRITEMASK, colorMask);
        ShaderInstance shader = RenderSystem.getShader();
        int shaderTexture = RenderSystem.getShaderTexture(0);
        int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int boundTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        float[] color = RenderSystem.getShaderColor().clone();
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting sorting = RenderSystem.getVertexSorting();

        mc.getMainRenderTarget().bindWrite(true);
        BlowoutDepthCapture.Capture depthCapture = BlowoutDepthCapture.prepareCompletedWorld(mc);
        mc.getMainRenderTarget().bindWrite(true);
        RenderSystem.setProjectionMatrix(new Matrix4f(), VertexSorting.ORTHOGRAPHIC_Z);
        RenderSystem.enableDepthTest();
        // Clip-space z=1 maps exactly to cleared depth=1. No tolerance that
        // could accidentally tint distant terrain or the first-person hand.
        RenderSystem.depthFunc(GL11.GL_EQUAL);
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        RenderSystem.applyModelViewMatrix();

        try {
            PoseStack poses = new PoseStack();
            Matrix4f pose = poses.last().pose();
            BufferBuilder builder = Tesselator.getInstance().getBuilder();

            if (grade != null && (intensity > 0.005F || overcast > 0.005F)) {
                RenderSystem.setShader(() -> grade);
                // Multiplication darkens existing daylight instead of adding an opaque red veil.
                // Starts as cool overcast gloom during early WARNING, then deepens into crimson.
                RenderSystem.disableDepthTest();
                RenderSystem.blendFuncSeparate(GL11.GL_DST_COLOR, GL11.GL_ZERO, GL11.GL_ZERO, GL11.GL_ONE);
                float gradeStrength = BlowoutSkyCurve.gradeIntensity(intensity, boltFlash, indoors);
                int red = Math.round(255.0F * BlowoutSkyCurve.overcastLightMultiplier(overcast, gradeStrength, 0));
                int green = Math.round(255.0F * BlowoutSkyCurve.overcastLightMultiplier(overcast, gradeStrength, 1));
                int blue = Math.round(255.0F * BlowoutSkyCurve.overcastLightMultiplier(overcast, gradeStrength, 2));
                builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                builder.vertex(pose, -1, 1, 1).color(red, green, blue, 255).endVertex();
                builder.vertex(pose, 1, 1, 1).color(red, green, blue, 255).endVertex();
                builder.vertex(pose, 1, -1, 1).color(red, green, blue, 255).endVertex();
                builder.vertex(pose, -1, -1, 1).color(red, green, blue, 255).endVertex();
                BufferUploader.drawWithShader(builder.end());
            }

            if (skyboxPass != null && skyAlpha > 0.001F) {
                boolean useMask = depthCapture.ready();
                if (useMask) {
                    RenderSystem.disableDepthTest();
                    skyboxPass.setSampler("SolidDepth", depthCapture.solidDepthTex());
                    skyboxPass.setSampler("SceneDepth", depthCapture.sceneDepthTex());
                    skyboxPass.setSampler("SceneColor", depthCapture.sceneColorTex());
                } else {
                    RenderSystem.enableDepthTest();
                    RenderSystem.depthFunc(GL11.GL_EQUAL);
                }
                RenderSystem.depthMask(false);
                RenderSystem.disableCull();
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShader(() -> skyboxPass);
                bindSkyboxUniforms(skyboxPass, worldProjection, worldPose.last().pose(),
                        daylight, intensity, flashAmount, boltFlash, skyAlpha, useMask);
                builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
                builder.vertex(pose, -1.0F, 1.0F, 1.0F).endVertex();
                builder.vertex(pose, 1.0F, 1.0F, 1.0F).endVertex();
                builder.vertex(pose, 1.0F, -1.0F, 1.0F).endVertex();
                builder.vertex(pose, -1.0F, -1.0F, 1.0F).endVertex();
                BufferUploader.drawWithShader(builder.end());
            }

            // A warm veil keeps the horizon soft; it is deliberately weak when
            // the real skybox is present, and remains the old fallback otherwise.
            // Depth-equal keeps this on sky pixels, as before, so terrain is
            // only touched by the world grade and the lightning flash.
            if (sky != null && hazeAlpha > 0.001F) {
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11.GL_EQUAL);
                RenderSystem.depthMask(false);
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShader(() -> sky);
                int topAlpha = Math.round(255.0F * hazeAlpha);
                int bottomAlpha = Math.round(255.0F * hazeAlpha * 0.72F);
                builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                vertex(builder, pose, -1.0F, 1.0F, topAlpha);
                vertex(builder, pose, 1.0F, 1.0F, topAlpha);
                vertex(builder, pose, 1.0F, -1.0F, bottomAlpha);
                vertex(builder, pose, -1.0F, -1.0F, bottomAlpha);
                BufferUploader.drawWithShader(builder.end());
            }

            if (hasFx) {
                BlowoutEffectsClient.render(mc, partialTick, worldPose, worldProjection,
                        fxAlpha, fxAdd, boltFlash, daylight, depthCapture);
            }

            if (flash != null && flashAlpha > 0.001F) {
                RenderSystem.disableDepthTest();
                RenderSystem.depthMask(false);
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShader(() -> flash);
                int alpha = Math.round(255.0F * flashAlpha);
                builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                flashVertex(builder, pose, -1.0F, 1.0F, alpha);
                flashVertex(builder, pose, 1.0F, 1.0F, alpha);
                flashVertex(builder, pose, 1.0F, -1.0F, alpha);
                flashVertex(builder, pose, -1.0F, -1.0F, alpha);
                BufferUploader.drawWithShader(builder.end());
            }
        } finally {
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            RenderSystem.depthMask(depthMask);
            RenderSystem.depthFunc(depthFunc);
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            RenderSystem.colorMask(colorMask[0] != 0, colorMask[1] != 0, colorMask[2] != 0, colorMask[3] != 0);
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderTexture(0, shaderTexture);
            RenderSystem.activeTexture(activeTexture);
            GlStateManager._bindTexture(boundTexture);
            GlStateManager._glUseProgram(program);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        }
    }

    private static void bindSkyboxUniforms(ShaderInstance shader, Matrix4f projection, Matrix4f worldView,
                                           float daylight, float intensity, float flash, float boltFlash,
                                           float skyAlpha, boolean useDepthMask) {
        // Use the exact matrices submitted to LevelRenderer, including walking
        // bob, hurt tilt, Forge camera roll and projection effects. Extracting
        // only FOV or rebuilding yaw/pitch pins the panorama during those effects.
        var inverse = shader.getUniform("InverseViewProjection");
        if (inverse != null) {
            inverse.set(BlowoutSkyView.inverseViewProjection(projection, worldView));
        }
        setUniform(shader, "SkyTime", (float) OculusWindUniforms.windTime());
        setUniform(shader, "Daylight", daylight);
        setUniform(shader, "Intensity", intensity);
        setUniform(shader, "Flash", flash);
        setUniform(shader, "BoltFlash", boltFlash);
        var flashDir = shader.getUniform("FlashDir");
        if (flashDir != null) {
            flashDir.set(BlowoutEffectsClient.flashDirX(),
                    BlowoutEffectsClient.flashDirY(),
                    BlowoutEffectsClient.flashDirZ());
        }
        setUniform(shader, "SkyAlpha", skyAlpha);
        setUniform(shader, "UseDepthMask", useDepthMask ? 1.0F : 0.0F);
    }

    private static void setUniform(ShaderInstance shader, String name, float value) {
        var uniform = shader.getUniform(name);
        if (uniform != null) {
            uniform.set(value);
        }
    }

    private static void vertex(BufferBuilder builder, Matrix4f pose, float x, float y, int alpha) {
        builder.vertex(pose, x, y, 1.0F).color(238, 62, 20, alpha).endVertex();
    }

    private static void flashVertex(BufferBuilder builder, Matrix4f pose, float x, float y, int alpha) {
        builder.vertex(pose, x, y, 1.0F).color(255, 208, 168, alpha).endVertex();
    }

    @SubscribeEvent
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        Minecraft mc = Minecraft.getInstance();
        BlowoutClient.Snapshot snapshot = BlowoutClient.snapshot();
        if (mc.level == null || mc.player == null || !snapshot.active()) {
            return;
        }
        if (!mc.level.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        if (event.getCamera().getFluidInCamera() != FogType.NONE) return;
        float intensity = BlowoutClient.visualIntensity(event.getPartialTick());
        float overcast = BlowoutClient.visualOvercast(event.getPartialTick());
        if (intensity <= 0.01F && overcast <= 0.01F) {
            return;
        }
        float day = Math.max(0.22F, Math.min(1.0F, 1.0F - mc.level.getSkyDarken() / 11.0F));
        float ovR = 0.46F * day;
        float ovG = 0.49F * day;
        float ovB = 0.53F * day;
        // Warm orange-red like the StalCraft ejection fog, not a pure red wash.
        float targetR = 0.58F;
        float targetG = 0.11F;
        float targetB = 0.01F;
        if (snapshot.phase() == BlowoutPhase.STRIKE) {
            double time = mc.level.getGameTime() + event.getPartialTick();
            float flicker = 0.06F * (0.5F + 0.5F * (float) Math.sin(time * 1.7D))
                    + 0.04F * (0.5F + 0.5F * (float) Math.sin(time * 4.3D + 1.0D));
            targetR = Math.min(1.0F, targetR + flicker);
            targetG = Math.min(1.0F, targetG + flicker * 0.35F);
            targetB = Math.min(1.0F, targetB + flicker * 0.10F);
        }
        float flash = BlowoutSkyCurve.flash(BlowoutOverlay.pulse(event.getPartialTick()), intensity);
        float boltFlash = BlowoutEffectsClient.boltFlash((float) event.getPartialTick());
        targetR = Math.min(1.0F, targetR + flash * 0.20F + boltFlash * 0.34F);
        targetG = Math.min(1.0F, targetG + flash * 0.08F + boltFlash * 0.22F);
        targetB = Math.min(1.0F, targetB + flash * 0.03F + boltFlash * 0.14F);
        float redBlend = Mth.clamp(intensity / 0.65F, 0.0F, 1.0F);
        float fogR = Mth.lerp(redBlend, Math.min(1.0F, ovR + boltFlash * 0.26F), targetR);
        float fogG = Mth.lerp(redBlend, Math.min(1.0F, ovG + boltFlash * 0.26F), targetG);
        float fogB = Mth.lerp(redBlend, Math.min(1.0F, ovB + boltFlash * 0.28F), targetB);
        float blend = Math.max(overcast * 0.68F, intensity * 0.90F);
        event.setRed(Mth.lerp(blend, event.getRed(), fogR));
        event.setGreen(Mth.lerp(blend, event.getGreen(), fogG));
        event.setBlue(Mth.lerp(blend, event.getBlue(), fogB));
    }

    @SubscribeEvent
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (event.getType() != FogType.NONE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        BlowoutClient.Snapshot snapshot = BlowoutClient.snapshot();
        if (!snapshot.active()) {
            return;
        }
        float intensity = BlowoutClient.visualIntensity(event.getPartialTick());
        float overcast = BlowoutClient.visualOvercast(event.getPartialTick());
        if (intensity <= 0.01F && overcast <= 0.01F) {
            return;
        }
        // Brewing storm mist pulls in gently during overcast WARNING, then closes in tightly at STRIKE.
        float farPull = Math.max(overcast * 0.20F, intensity * 0.55F);
        float nearPull = Math.max(overcast * 0.10F, intensity * 0.35F);
        event.scaleFarPlaneDistance(1.0F - farPull);
        event.scaleNearPlaneDistance(1.0F - nearPull);
        event.setCanceled(true);
    }
}
