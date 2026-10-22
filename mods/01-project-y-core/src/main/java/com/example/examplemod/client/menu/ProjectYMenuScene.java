package com.example.examplemod.client.menu;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;

import java.io.IOException;

/**
 * Real perspective geometry rendered into a private depth framebuffer, then presented behind Modern UI.
 * This first prototype uses its own small shader, not an Oculus world/shader-pack pipeline or a ClientLevel.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ProjectYMenuScene implements AutoCloseable {
    private static ShaderInstance shader;
    private static int revision;
    private static int failedRevision = -1;
    // BufferBuilder owns unmanaged native memory and has no close() in 1.20.1.
    // Reuse one render-thread scratch pair across title-screen instances instead of leaking it on every return.
    private static final BufferBuilder builder = new BufferBuilder(256 * 1024);
    private static final BufferBuilder presentation = new BufferBuilder(256);
    private final Screen owner;
    private TextureTarget target;
    private VertexBuffer courtyard, puddles, weather;
    private RainSound rainSound;
    private int builtRevision = -1;
    private long firstFrameNanos, lastFrameNanos;

    public ProjectYMenuScene(Screen owner) {
        this.owner = owner;
    }

    @SubscribeEvent
    public static void registerShaders(RegisterShadersEvent event) {
        shader = null;
        revision++;
        failedRevision = -1;
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(ExampleMod.MODID, "menu_scene"), DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL) {
                @Override public void apply() {
                    super.apply();
                    // Other renderers can change physical blend factors behind BlendMode's cache.
                    RenderSystem.enableBlend();
                    RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                            GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
                }
            }, loaded -> shader = loaded);
        } catch (IOException | RuntimeException exception) {
            failedRevision = revision;
            ExampleMod.LOGGER.warn("Project Y menu scene shader unavailable; retaining the image background", exception);
        }
    }

    /** False asks the caller to use its existing image background. Controls never depend on this renderer. */
    public boolean draw(GuiGraphics graphics, int width, int height) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!MenuSceneConfig.ENABLED.get() || shader == null || failedRevision == revision
                || minecraft.level != null || width < 1 || height < 1) {
            close();
            return false;
        }
        graphics.flush();
        MenuSceneRenderState state = new MenuSceneRenderState();
        boolean drawn = false;
        try {
            long now = System.nanoTime();
            if (firstFrameNanos == 0) firstFrameNanos = now;
            MenuSceneLayout.Size size = MenuSceneLayout.targetSize(
                    minecraft.getWindow().getWidth(), minecraft.getWindow().getHeight());
            boolean rebuild = builtRevision != revision || courtyard == null;
            if (rebuild) {
                releaseBuffers();
                buildMeshes();
                builtRevision = revision;
            }
            boolean resized = target == null || target.width != size.width() || target.height != size.height();
            if (resized) {
                if (target != null) target.destroyBuffers();
                target = null;
                target = new TextureTarget(size.width(), size.height(), true, Minecraft.ON_OSX);
                target.setFilterMode(GL11.GL_LINEAR);
            }
            if (rebuild || resized || now - lastFrameNanos >= 1_000_000_000L / MenuSceneConfig.MAX_FPS.get()) {
                renderFrame((now - firstFrameNanos) / 1_000_000_000.0);
                lastFrameNanos = now;
            }
            // Composite into the actual caller FBO, not necessarily Minecraft's main target.
            state.restore();
            present(graphics, width, height);
            drawn = true;
        } catch (RuntimeException | LinkageError exception) {
            failedRevision = revision;
            discardPendingBuffers();
            ExampleMod.LOGGER.warn("Project Y 3D menu unavailable; retaining the image background until resource reload", exception);
        } finally {
            state.restore();
        }
        if (!drawn) close();
        updateSound(drawn);
        return drawn;
    }

    private void buildMeshes() {
        MenuSceneMesh mesh = new MenuSceneMesh(builder);
        courtyard = new VertexBuffer(VertexBuffer.Usage.STATIC);
        mesh.courtyard();
        courtyard.bind();
        courtyard.upload(builder.end());
        puddles = new VertexBuffer(VertexBuffer.Usage.STATIC);
        mesh.puddles();
        puddles.bind();
        puddles.upload(builder.end());
        weather = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        VertexBuffer.unbind();
        BufferUploader.invalidate();
    }

    private void renderFrame(double seconds) {
        RenderSystem.disableScissor();
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.depthMask(true);
        RenderSystem.clearDepth(1);
        target.setClearColor(.37F, .405F, .40F, 1);
        target.clear(Minecraft.ON_OSX);
        target.bindWrite(true);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.disableCull();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
        GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
        RenderSystem.setShader(() -> shader);
        RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);

        // Restrained camera movement is independent of pointer movement, so button targeting stays calm.
        float eyeX = 2.3F + .025F * (float) Math.sin(seconds * .19);
        float eyeY = 1.72F + .012F * (float) Math.sin(seconds * .27);
        Vector3f eye = new Vector3f(eyeX, eyeY, 9.8F);
        Matrix4f view = new Matrix4f().lookAt(eye, new Vector3f(.5F, 2.1F, -25), new Vector3f(0, 1, 0));
        Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(64),
                target.width / (float) target.height, .05F, 140);
        shader.safeGetUniform("SceneTime").set((float) (seconds % 3600));
        shader.safeGetUniform("CameraPosition").set(eye);
        shader.safeGetUniform("ScenePass").set(0F);
        draw(courtyard, view, projection);
        RenderSystem.depthMask(false);
        shader.safeGetUniform("ScenePass").set(2F);
        draw(puddles, view, projection);
        shader.safeGetUniform("ScenePass").set(1F);
        new MenuSceneMesh(builder).weather(seconds);
        weather.bind();
        weather.upload(builder.end());
        draw(weather, view, projection);
        VertexBuffer.unbind();
        BufferUploader.invalidate();
    }

    private static void draw(VertexBuffer buffer, Matrix4f view, Matrix4f projection) {
        buffer.bind();
        buffer.drawWithShader(view, projection, shader);
    }

    private void present(GuiGraphics graphics, int width, int height) {
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.disableScissor();
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        RenderSystem.disableBlend();
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, target.getColorTextureId());
        Matrix4f pose = graphics.pose().last().pose();
        presentation.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        presentation.vertex(pose, 0, 0, 0).uv(0, 1).endVertex();
        presentation.vertex(pose, 0, height, 0).uv(0, 0).endVertex();
        presentation.vertex(pose, width, height, 0).uv(1, 0).endVertex();
        presentation.vertex(pose, width, 0, 0).uv(1, 1).endVertex();
        BufferUploader.drawWithShader(presentation.end());
    }

    private void updateSound(boolean drawn) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!drawn || !MenuSceneConfig.RAIN_SOUND.get()) {
            if (rainSound != null) minecraft.getSoundManager().stop(rainSound);
            rainSound = null;
        } else if (rainSound == null) {
            rainSound = new RainSound(owner);
            minecraft.getSoundManager().play(rainSound);
        }
    }

    private void discardPendingBuffers() {
        if (builder.building()) builder.end().release();
        if (presentation.building()) presentation.end().release();
    }

    private void releaseBuffers() {
        if (courtyard != null) { courtyard.close(); courtyard = null; }
        if (puddles != null) { puddles.close(); puddles = null; }
        if (weather != null) { weather.close(); weather = null; }
        BufferUploader.invalidate();
        builtRevision = -1;
    }

    @Override public void close() {
        updateSound(false);
        if (target == null && courtyard == null && puddles == null && weather == null) return;
        MenuSceneRenderState state = new MenuSceneRenderState();
        try {
            releaseBuffers();
            if (target != null) { target.destroyBuffers(); target = null; }
        } finally {
            state.restore();
        }
        lastFrameNanos = 0;
    }

    private static final class RainSound extends AbstractTickableSoundInstance {
        private final Screen owner;

        RainSound(Screen owner) {
            super(SoundEvents.WEATHER_RAIN_ABOVE, SoundSource.WEATHER, RandomSource.create());
            this.owner = owner;
            looping = true;
            relative = true;
            attenuation = SoundInstance.Attenuation.NONE;
            volume = .16F;
            pitch = .98F;
        }

        @Override public void tick() {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.screen != owner || minecraft.level != null || !MenuSceneConfig.RAIN_SOUND.get()
                    || !MenuSceneConfig.ENABLED.get()) stop();
        }
    }
}
