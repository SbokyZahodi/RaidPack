package com.raidpack.client.hudshader;

import com.raidpack.ExampleMod;
import com.raidpack.client.DeathSequenceScreen;
import com.raidpack.client.PdaDeviceScene;
import com.raidpack.client.PlayerDeathClient;
import com.raidpack.client.ProjectYInventoryScreen;
import com.raidpack.client.ProjectYPdaScreen;
import com.raidpack.client.QuickRadialScreen;
import com.raidpack.infection.InfectionType;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Composable, client-only framebuffer passes; independent of the selected world shader pack. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class HudShaderSystem {
    private static final Map<ResourceLocation, Pass> PASSES = new LinkedHashMap<>();
    private static final ResourceLocation NVG_SHADER = new ResourceLocation(ExampleMod.MODID, "hud_nvg");
    private static final ResourceLocation CONTAMINATION_SHADER = new ResourceLocation(ExampleMod.MODID, "hud_contamination");
    private static final ResourceLocation LOW_HEALTH_SHADER = new ResourceLocation(ExampleMod.MODID, "hud_low_health");
    private static final ContaminationHudEffect CONTAMINATION_EFFECT = new ContaminationHudEffect();
    private static TextureTarget scene;
    private static ClientLevel level;
    private static LocalPlayer ownerPlayer;
    private static boolean registrationClosed;

    static {
        register(NVG_SHADER, new NvgHudEffect());
        register(new ResourceLocation(ExampleMod.MODID, "hud_rain"), new RainHudEffect());
        register(CONTAMINATION_SHADER, CONTAMINATION_EFFECT);
        register(LOW_HEALTH_SHADER, new LowHealthHudEffect());
        register(new ResourceLocation(ExampleMod.MODID, "hud_head_impact"), new HeadImpactHudEffect());
        register(new ResourceLocation(ExampleMod.MODID, "hud_mutant_psy"), new MutantPsyHudEffect());
    }

    /** Synchronizes a cough or painful groan with the contamination HUD shader spasm. */
    public static void triggerContaminationSymptom(boolean cough, float severity) {
        CONTAMINATION_EFFECT.triggerSymptom(cough, severity);
    }

    private HudShaderSystem() { }

    /** Register during mod construction, before the first RegisterShadersEvent. Order is draw order. */
    public static void register(ResourceLocation shaderId, HudShaderEffect effect) {
        if (registrationClosed) throw new IllegalStateException("HUD effects must register before shader loading");
        if (shaderId == null || effect == null) throw new IllegalArgumentException("Missing HUD effect or shader ID");
        if (PASSES.putIfAbsent(shaderId, new Pass(effect)) != null) {
            throw new IllegalArgumentException("Duplicate HUD shader: " + shaderId);
        }
    }

    /** Hazard renderers keep their legacy veil as a fallback if the new shader is unavailable. */
    public static boolean handlesContamination(InfectionType type) {
        if (type == null || !HudShaderConfig.ENABLED.get()) return false;
        Pass pass = PASSES.get(CONTAMINATION_SHADER);
        if (pass == null || pass.shader == null || pass.failed) return false;
        return switch (type) {
            case BIO -> HudShaderConfig.BIO_ENABLED.get() && HudShaderConfig.BIO_STRENGTH.get() > 0.0D;
            case THERMAL -> HudShaderConfig.THERMAL_ENABLED.get() && HudShaderConfig.THERMAL_STRENGTH.get() > 0.0D;
            case RADIATION -> HudShaderConfig.RADIATION_ENABLED.get() && HudShaderConfig.RADIATION_STRENGTH.get() > 0.0D;
            case PSI -> HudShaderConfig.PSI_ENABLED.get() && HudShaderConfig.PSI_STRENGTH.get() > 0.0D;
        };
    }

    public static boolean handlesLowHealth() {
        if (!HudShaderConfig.ENABLED.get() || !HudShaderConfig.LOW_HEALTH_ENABLED.get()
                || HudShaderConfig.LOW_HEALTH_STRENGTH.get() <= 0.0D) {
            return false;
        }
        Pass pass = PASSES.get(LOW_HEALTH_SHADER);
        return pass != null && pass.shader != null && !pass.failed;
    }

    public static boolean canRenderNvg(Minecraft minecraft) {
        Pass pass = PASSES.get(NVG_SHADER);
        return canRenderWorldEffects(minecraft) && HudShaderConfig.ENABLED.get()
                && HudShaderConfig.NVG_ENABLED.get() && pass.shader != null && !pass.failed
                && (minecraft.screen == null || minecraft.screen instanceof QuickRadialScreen
                        || minecraft.screen instanceof ProjectYInventoryScreen
                        || minecraft.screen instanceof DeathSequenceScreen)
                && !PdaDeviceScene.ownsHands(minecraft.player);
    }

    private static boolean canRenderWorldEffects(Minecraft minecraft) {
        return minecraft.level != null && minecraft.player != null && !minecraft.options.hideGui
                && minecraft.options.getCameraType().isFirstPerson()
                && (minecraft.player.isAlive() || PlayerDeathClient.preserveScreenEffects(minecraft.player))
                && !minecraft.player.isSpectator();
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ShaderRegistration {
        private ShaderRegistration() { }

        @SubscribeEvent
        public static void shaders(RegisterShadersEvent event) {
            registrationClosed = true;
            releaseScene();
            PASSES.forEach((id, pass) -> {
                // Minecraft owns shader disposal. Recreate on resource reload; a broken optional pass fails open.
                pass.shader = null;
                pass.failed = false;
                try {
                    event.registerShader(new ShaderInstance(event.getResourceProvider(), id,
                            DefaultVertexFormat.POSITION), shader -> {
                                pass.shader = shader;
                                ExampleMod.LOGGER.info("Loaded HUD shader {}", id);
                            });
                } catch (IOException exception) {
                    ExampleMod.LOGGER.warn("Cannot load HUD shader {}; this pass is disabled", id, exception);
                }
            });
        }
    }

    // Consume field contacts after the hazard modules have published their snapshot this tick.
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != level || minecraft.player != ownerPlayer) {
            reset();
            level = minecraft.level;
            ownerPlayer = minecraft.player;
        }
        if (minecraft.level == null || minecraft.player == null || !HudShaderConfig.ENABLED.get()) {
            reset();
            return;
        }
        if (!minecraft.isPaused()) PASSES.values().forEach(pass -> pass.effect.tick(minecraft));
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
        level = null;
        ownerPlayer = null;
        if (RenderSystem.isOnRenderThread()) releaseScene();
        else RenderSystem.recordRenderCall(HudShaderSystem::releaseScene);
    }

    private static void reset() {
        PASSES.values().forEach(pass -> pass.effect.reset());
        HudContaminationExposure.reset();
    }

    /**
     * World/character screen shaders stay active during live gameplay, the death
     * sequence, and the first-person 3D PDA (which composites in RenderGuiEvent.Pre
     * at HIGHEST priority before this pass runs).
     */
    public static boolean allowsWorldEffectScreen(Screen screen, boolean pdaUsingDevice) {
        return screen == null
                || screen instanceof DeathSequenceScreen
                || (screen instanceof ProjectYPdaScreen && pdaUsingDevice);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void render(RenderGuiEvent.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || !HudShaderConfig.ENABLED.get()) {
            releaseScene();
            return;
        }
        if (!canRenderWorldEffects(minecraft)) return;
        // Freeze sub-tick animation together with the simulation when paused.
        float partialTick = minecraft.isPaused() ? 0.0F : event.getPartialTick();
        boolean drew = false;
        boolean allowScreenPass = allowsWorldEffectScreen(minecraft.screen, PdaDeviceScene.useDevice());
        for (Map.Entry<ResourceLocation, Pass> entry : PASSES.entrySet()) {
            if (NVG_SHADER.equals(entry.getKey()) ? !canRenderNvg(minecraft) : !allowScreenPass) continue;
            Pass pass = entry.getValue();
            if (pass.shader == null || pass.failed || !pass.effect.active(partialTick)) continue;
            event.getGuiGraphics().flush();
            try {
                if (capture(minecraft.getMainRenderTarget())) {
                    draw(pass, partialTick);
                    drew = true;
                }
            } catch (RuntimeException exception) {
                pass.failed = true;
                ExampleMod.LOGGER.warn("HUD shader {} disabled until resource reload", entry.getKey(), exception);
            }
        }
        if (!drew) releaseScene();
    }

    private static boolean capture(RenderTarget main) {
        if (main.width <= 0 || main.height <= 0) return false;
        int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        float[] clear = new float[4];
        GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, clear);
        int[] viewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        try {
            // Allocation enables depth testing and clears its target; blits obey the scissor too.
            RenderSystem.disableScissor();
            if (scene == null) scene = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
            else if (scene.width != main.width || scene.height != main.height) {
                scene.resize(main.width, main.height, Minecraft.ON_OSX);
            }
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, scene.frameBufferId);
            GlStateManager._glBlitFrameBuffer(0, 0, main.width, main.height, 0, 0, scene.width, scene.height,
                    GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
            GlStateManager._bindTexture(scene.getColorTextureId());
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, scene.getColorTextureId());
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            return true;
        } finally {
            GlStateManager._bindTexture(texture);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            RenderSystem.clearColor(clear[0], clear[1], clear[2], clear[3]);
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (scissor) GlStateManager._enableScissorTest();
        }
    }

    private static void draw(Pass pass, float partialTick) {
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        ShaderInstance oldShader = RenderSystem.getShader();
        int oldTexture = RenderSystem.getShaderTexture(0);
        int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            RenderSystem.disableDepthTest();
            RenderSystem.disableScissor();
            RenderSystem.disableCull();
            RenderSystem.depthMask(false);
            RenderSystem.disableBlend();
            RenderSystem.setShader(() -> pass.shader);
            RenderSystem.setShaderTexture(0, scene.getColorTextureId());
            pass.shader.safeGetUniform("OutSize").set((float) scene.width, (float) scene.height);
            pass.effect.uniforms(pass.shader, partialTick);
            BufferBuilder buffer = Tesselator.getInstance().getBuilder();
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            buffer.vertex(-1.0D, -1.0D, 0.0D).endVertex();
            buffer.vertex(1.0D, -1.0D, 0.0D).endVertex();
            buffer.vertex(1.0D, 1.0D, 0.0D).endVertex();
            buffer.vertex(-1.0D, 1.0D, 0.0D).endVertex();
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            RenderSystem.setShader(() -> oldShader);
            RenderSystem.setShaderTexture(0, oldTexture);
            GlStateManager._bindTexture(texture);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            RenderSystem.depthMask(depthMask);
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (scissor) GlStateManager._enableScissorTest();
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
        }
    }

    private static void releaseScene() {
        if (scene == null) return;
        int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        scene.destroyBuffers();
        scene = null;
        GlStateManager._bindTexture(texture);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
    }

    private static final class Pass {
        final HudShaderEffect effect;
        ShaderInstance shader;
        boolean failed;

        Pass(HudShaderEffect effect) { this.effect = effect; }
    }
}
