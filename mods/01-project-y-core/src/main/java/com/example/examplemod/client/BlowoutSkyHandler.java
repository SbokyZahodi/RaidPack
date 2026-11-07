package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.blowout.BlowoutPhase;
import com.example.examplemod.blowout.BlowoutPresentation;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Camera;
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
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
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
    private static final ResourceLocation SKY_TEXTURE_ID =
            new ResourceLocation(ExampleMod.MODID, "textures/environment/blowout_sky.png");

    private static volatile ShaderInstance gradeShader;
    private static volatile ShaderInstance skyShader;
    private static volatile ShaderInstance skyboxShader;
    private static volatile ShaderInstance flashShader;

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
            register(event, GRADE_SHADER_ID, DefaultVertexFormat.POSITION_COLOR, shader -> gradeShader = shader);
            register(event, SKY_SHADER_ID, DefaultVertexFormat.POSITION_COLOR, shader -> skyShader = shader);
            register(event, SKYBOX_SHADER_ID, DefaultVertexFormat.POSITION, shader -> skyboxShader = shader);
            register(event, FLASH_SHADER_ID, DefaultVertexFormat.POSITION_COLOR, shader -> flashShader = shader);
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
    public static void renderCompletedWorld(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        BlowoutClient.Snapshot snapshot = BlowoutClient.snapshot();
        if (mc.level == null || mc.player == null || !snapshot.active()
                || !mc.level.dimension().equals(Level.OVERWORLD)
                || mc.gameRenderer.getMainCamera().getFluidInCamera() != FogType.NONE) {
            return;
        }
        float intensity = BlowoutClient.visualIntensity(partialTick);
        float pulse = BlowoutOverlay.pulse(partialTick);
        if (intensity + pulse <= 0.01F) {
            return;
        }
        // A missing or broken shader must never fall back to a core draw inside
        // the Oculus frame: that fallback is what whitewashed the frame with
        // Hysteria. Skipping keeps fog, shake and sound.
        ShaderInstance grade = gradeShader;
        ShaderInstance sky = skyShader;
        ShaderInstance skybox = skyboxShader;
        ShaderInstance flash = flashShader;
        if (grade == null && sky == null && skybox == null && flash == null) {
            return;
        }

        AbstractTexture skyTexture = null;
        if (skybox != null) {
            skyTexture = mc.getTextureManager().getTexture(SKY_TEXTURE_ID);
            if (skyTexture == null || skyTexture.getId() <= 0) {
                skybox = null;
            }
        }

        ShaderInstance skyboxPass = skybox;
        float flashAmount = BlowoutSkyCurve.flash(pulse, intensity);
        float skyAlpha = BlowoutSkyCurve.skyboxAlpha(intensity);
        float hazeAlpha = BlowoutSkyCurve.hazeAlpha(intensity, pulse, skyboxPass != null);
        float flashAlpha = BlowoutSkyCurve.flashOverlayAlpha(pulse);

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
        int boundTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        float[] color = RenderSystem.getShaderColor().clone();
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting sorting = RenderSystem.getVertexSorting();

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

            if (grade != null) {
                RenderSystem.setShader(() -> grade);
                // Multiplication darkens existing daylight instead of adding an opaque red veil.
                // Apply after Oculus's final composition so its lighting cannot overwrite it.
                RenderSystem.disableDepthTest();
                RenderSystem.blendFuncSeparate(GL11.GL_DST_COLOR, GL11.GL_ZERO, GL11.GL_ZERO, GL11.GL_ONE);
                int red = Math.round(255.0F * BlowoutPresentation.lightMultiplier(
                        Math.min(1.0F, intensity + pulse * 0.45F), 0));
                int green = Math.round(255.0F * BlowoutPresentation.lightMultiplier(
                        Math.min(1.0F, intensity + pulse * 0.45F), 1));
                int blue = Math.round(255.0F * BlowoutPresentation.lightMultiplier(
                        Math.min(1.0F, intensity + pulse * 0.45F), 2));
                builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                builder.vertex(pose, -1, 1, 1).color(red, green, blue, 255).endVertex();
                builder.vertex(pose, 1, 1, 1).color(red, green, blue, 255).endVertex();
                builder.vertex(pose, 1, -1, 1).color(red, green, blue, 255).endVertex();
                builder.vertex(pose, -1, -1, 1).color(red, green, blue, 255).endVertex();
                BufferUploader.drawWithShader(builder.end());
            }

            if (skyboxPass != null && skyTexture != null && skyAlpha > 0.001F) {
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11.GL_EQUAL);
                RenderSystem.depthMask(false);
                RenderSystem.disableCull();
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShader(() -> skyboxPass);
                int textureId = skyTexture.getId();
                GlStateManager._bindTexture(textureId);
                // The panorama wraps horizontally; the poles must clamp, not mirror.
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
                skyboxPass.setSampler("Sampler0", skyTexture);
                RenderSystem.setShaderTexture(0, textureId);
                bindSkyboxUniforms(skyboxPass, mc, partialTick, projection, intensity, flashAmount, skyAlpha);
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
            GlStateManager._bindTexture(boundTexture);
            GlStateManager._glUseProgram(program);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        }
    }

    private static void bindSkyboxUniforms(ShaderInstance shader, Minecraft mc, float partialTick,
                                           Matrix4f projection, float intensity, float flash, float skyAlpha) {
        Camera camera = mc.gameRenderer.getMainCamera();
        // Forge's ComputeCameraAngles handler stores only yaw/pitch back into the
        // camera (setAnglesInternal keeps the up/left/look vectors pre-shake; the
        // roll is never stored at all). Sampling the panorama with those vectors
        // kept the stretched sky still while the shaken terrain tilted around it,
        // which read as the world trembling under a fixed eye. Rebuild the basis
        // from the final pose angles: the world pose applies the roll, then
        // pitch, then yaw, so its transposed view-basis is yaw(-y-180) * pitch(-x)
        // * roll(-z) in world axes. With no shake this degrades exactly to the
        // pre-shake camera vectors.
        BlowoutOverlay.Shudder shudder = BlowoutOverlay.shudder(partialTick);
        Matrix3f frame = new Matrix3f();
        frame.rotationY(-Mth.DEG_TO_RAD * (camera.getYRot() + 180.0F));
        frame.rotateX(-Mth.DEG_TO_RAD * camera.getXRot());
        frame.rotateZ(-Mth.DEG_TO_RAD * shudder.roll());
        Vector3f forward = frame.transform(new Vector3f(0.0F, 0.0F, -1.0F), new Vector3f());
        Vector3f up = frame.transform(new Vector3f(0.0F, 1.0F, 0.0F), new Vector3f());
        Vector3f right = frame.transform(new Vector3f(1.0F, 0.0F, 0.0F), new Vector3f());
        setUniform(shader, "CameraForward", forward.x, forward.y, forward.z);
        setUniform(shader, "CameraRight", right.x, right.y, right.z);
        setUniform(shader, "CameraUp", up.x, up.y, up.z);

        float tanHalfFov;
        float aspect;
        float m11 = projection.m11();
        float m00 = projection.m00();
        if (Math.abs(m11) > 1.0E-4F && Math.abs(m00) > 1.0E-4F) {
            // For a standard perspective matrix m11 = 1/tan(fovY/2) and
            // m00 = 1/(tan(fovY/2)*aspect). This tracks Oculus and FOV effects.
            tanHalfFov = 1.0F / Math.abs(m11);
            aspect = Math.abs(m11 / m00);
        } else {
            tanHalfFov = (float) Math.tan(Math.toRadians(mc.options.fov().get()) * 0.5D);
            aspect = (float) mc.getWindow().getWidth() / Math.max(1.0F, (float) mc.getWindow().getHeight());
        }
        setUniform(shader, "TanHalfFov", Mth.clamp(tanHalfFov, 0.05F, 5.0F));
        setUniform(shader, "Aspect", Mth.clamp(aspect, 0.1F, 10.0F));
        setUniform(shader, "Intensity", intensity);
        setUniform(shader, "Flash", flash);
        setUniform(shader, "SkyAlpha", skyAlpha);
        double gameTime = mc.level == null ? 0.0D : mc.level.getGameTime();
        setUniform(shader, "SkyDrift", BlowoutSkyCurve.drift(gameTime, partialTick));
        setUniform(shader, "ShimmerTime", BlowoutSkyCurve.shimmerTime(gameTime, partialTick));
    }

    private static void setUniform(ShaderInstance shader, String name, float value) {
        var uniform = shader.getUniform(name);
        if (uniform != null) {
            uniform.set(value);
        }
    }

    private static void setUniform(ShaderInstance shader, String name, float x, float y, float z) {
        var uniform = shader.getUniform(name);
        if (uniform != null) {
            uniform.set(x, y, z);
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
        if (intensity <= 0.01F) {
            return;
        }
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
        targetR = Math.min(1.0F, targetR + flash * 0.20F);
        targetG = Math.min(1.0F, targetG + flash * 0.08F);
        targetB = Math.min(1.0F, targetB + flash * 0.03F);
        float blend = intensity * 0.9F;
        event.setRed(Mth.lerp(blend, event.getRed(), targetR));
        event.setGreen(Mth.lerp(blend, event.getGreen(), targetG));
        event.setBlue(Mth.lerp(blend, event.getBlue(), targetB));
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
        if (intensity <= 0.01F) {
            return;
        }
        // Oppressive red wall closing in: far plane collapses faster than near.
        event.scaleFarPlaneDistance(1.0F - 0.55F * intensity);
        event.scaleNearPlaneDistance(1.0F - 0.35F * intensity);
        event.setCanceled(true);
    }
}
