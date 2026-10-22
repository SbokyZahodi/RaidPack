package com.example.examplemod.client.menu;

import com.example.examplemod.ExampleMod;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Original MP4 playback without scaling, frame-rate conversion or lossy video re-encoding. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ProjectYMenuVideo implements AutoCloseable {
    private static final ResourceLocation INDEX = new ResourceLocation(ExampleMod.MODID, "video/title_rain.json");
    private static final ResourceLocation VIDEO = new ResourceLocation(ExampleMod.MODID, "video/title_rain.mp4");
    private static final Object CACHE_LOCK = new Object();
    private static volatile int revision;
    private static MenuVideoDecoder.Input cached;
    private static int cachedRevision = -1;
    private final Screen owner;
    private MenuVideoDecoder decoder;
    private DynamicTexture texture;
    private ResourceLocation textureLocation;
    private RainSound sound;
    private int failedRevision = -1;

    public ProjectYMenuVideo(Screen owner) { this.owner = owner; }

    @SubscribeEvent
    public static void reloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> {
            revision++;
            synchronized (CACHE_LOCK) { cached = null; cachedRevision = -1; }
        });
    }

    public boolean draw(GuiGraphics graphics, int width, int height) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!MenuSceneConfig.ENABLED.get() || minecraft.level != null || width < 1 || height < 1) {
            close();
            return false;
        }
        if (decoder != null && decoder.revision != revision) close();
        if (failedRevision == revision) return false;
        if (decoder == null) {
            var manager = minecraft.getResourceManager();
            int expectedRevision = revision;
            decoder = new MenuVideoDecoder(() -> asset(manager, expectedRevision), expectedRevision);
        }
        if (decoder.failure != null) {
            fail(decoder.failure);
            return false;
        }
        var next = decoder.take();
        if (next != null) {
            graphics.flush();
            MenuSceneRenderState state = new MenuSceneRenderState();
            var source = decoder.input.source();
            Throwable uploadFailure = null;
            try {
                GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
                if (texture == null) {
                    texture = new DynamicTexture(source.width, source.height, false);
                    textureLocation = minecraft.getTextureManager().register("project_y_menu_video", texture);
                }
                texture.bind();
                RenderSystem.pixelStore(GL11.GL_UNPACK_ALIGNMENT, 1);
                RenderSystem.pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
                RenderSystem.pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
                RenderSystem.pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
                GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, source.width, source.height,
                        GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, next);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                texture.setFilter(true, false);
                decoder.startClock(System.nanoTime());
            } catch (RuntimeException | LinkageError exception) {
                uploadFailure = exception;
            } finally {
                decoder.release(next);
                state.restore();
            }
            if (uploadFailure != null) { fail(uploadFailure); return false; }
        }
        if (textureLocation == null) return false;
        var asset = decoder.input.source();
        float scale = Math.max(width / (float) asset.width, height / (float) asset.height);
        graphics.pose().pushPose();
        try {
            graphics.pose().translate((width - asset.width * scale) * .5F, (height - asset.height * scale) * .5F, 0);
            graphics.pose().scale(scale, scale, 1);
            graphics.blit(textureLocation, 0, 0, 0, 0, asset.width, asset.height, asset.width, asset.height);
        } finally { graphics.pose().popPose(); }
        updateSound();
        return true;
    }

    private void fail(Throwable failure) {
        failedRevision = revision;
        ExampleMod.LOGGER.warn("Project Y menu video unavailable; retaining the image background until resource reload", failure);
        close();
    }

    private void updateSound() {
        var manager = Minecraft.getInstance().getSoundManager();
        if (!MenuSceneConfig.RAIN_SOUND.get()) {
            if (sound != null) manager.stop(sound);
            sound = null;
        } else if (sound == null) {
            sound = new RainSound(owner);
            manager.play(sound);
        }
    }

    @Override public void close() {
        if (decoder != null) { decoder.close(); decoder = null; }
        if (sound != null) { Minecraft.getInstance().getSoundManager().stop(sound); sound = null; }
        if (texture != null) {
            MenuSceneRenderState state = new MenuSceneRenderState();
            try {
                state.deletedTexture(texture.getId());
                if (textureLocation != null) Minecraft.getInstance().getTextureManager().release(textureLocation);
                else texture.close();
                texture = null;
                textureLocation = null;
            } finally { state.restore(); }
        }
    }

    private static MenuVideoDecoder.Input asset(ResourceManager manager, int expectedRevision) throws IOException {
        synchronized (CACHE_LOCK) {
            if (cached != null && cachedRevision == expectedRevision) return cached;
            JsonObject index;
            try (var reader = new InputStreamReader(manager.getResourceOrThrow(INDEX).open(), StandardCharsets.UTF_8)) {
                index = JsonParser.parseReader(reader).getAsJsonObject();
            }
            var source = new MenuVideoSource(index);
            Path directory = Minecraft.getInstance().gameDirectory.toPath().resolve("projecty/menu");
            Files.createDirectories(directory);
            Path video = directory.resolve("title_rain.mp4");
            if (!source.matches(video)) {
                Path staging = Files.createTempFile(directory, "title-rain-", ".tmp");
                try {
                    try (var input = manager.getResourceOrThrow(VIDEO).open()) {
                        Files.copy(input, staging, StandardCopyOption.REPLACE_EXISTING);
                    }
                    if (!source.matches(staging)) throw new IOException("Original menu MP4 checksum mismatch");
                    Files.move(staging, video, StandardCopyOption.REPLACE_EXISTING);
                } finally { Files.deleteIfExists(staging); }
            }
            Path locator = directory.resolve("ffmpeg-path.txt");
            String executable = Files.isRegularFile(locator) ? Files.readString(locator).trim() : "ffmpeg";
            var loaded = new MenuVideoDecoder.Input(video, source, executable);
            if (revision == expectedRevision) { cached = loaded; cachedRevision = expectedRevision; }
            return loaded;
        }
    }

    private static final class RainSound extends AbstractTickableSoundInstance {
        private final Screen owner;
        RainSound(Screen owner) {
            super(ExampleMod.MENU_VIDEO_RAIN.get(), SoundSource.WEATHER, RandomSource.create());
            this.owner = owner;
            looping = true; relative = true; attenuation = SoundInstance.Attenuation.NONE;
            volume = .35F; pitch = 1;
        }
        @Override public void tick() {
            var minecraft = Minecraft.getInstance();
            if (minecraft.screen != owner || minecraft.level != null || !MenuSceneConfig.ENABLED.get()
                    || !MenuSceneConfig.RAIN_SOUND.get()) stop();
        }
    }
}
