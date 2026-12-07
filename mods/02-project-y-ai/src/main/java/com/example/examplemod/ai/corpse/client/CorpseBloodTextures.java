package com.example.examplemod.ai.corpse.client;

import com.example.examplemod.ai.corpse.CorpseBloodPattern;
import com.example.examplemod.ai.corpse.CorpseTextureCache;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.io.IOException;

/** Reuses baked blood textures across bodies without adding another geometry pass. */
@Mod.EventBusSubscriber(modid = "examplemod", value = Dist.CLIENT)
public final class CorpseBloodTextures {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long MAX_BYTES = 128L * 1024 * 1024;
    private static final int MAX_DIMENSION = 1024;
    private static final long IDLE_NANOS = 30_000_000_000L;
    private record Key(ResourceLocation source, int variant, boolean playerSkin) { }
    private record Entry(ResourceLocation location, long size) { }
    private static final CorpseTextureCache<Key, Entry> CACHE = new CorpseTextureCache<>(
            MAX_BYTES, (long) MAX_DIMENSION * MAX_DIMENSION * 4, IDLE_NANOS, System::nanoTime, Entry::size,
            entry -> {
                if (entry.size() != 0) Minecraft.getInstance().getTextureManager().release(entry.location());
            });

    private CorpseBloodTextures() { }

    public static ResourceLocation texture(ResourceLocation source, int variant, boolean playerSkin) {
        if (variant < 0) return source; // Living meshes always retain their original texture.
        Key key = new Key(source, Math.floorMod(variant, CorpseBloodPattern.VARIANTS), playerSkin);
        Entry entry = CACHE.getOrCreate(key, () -> bake(key));
        return entry == null ? source : entry.location();
    }

    private static Entry bake(Key key) {
        var minecraft = Minecraft.getInstance();
        try (var stream = minecraft.getResourceManager().open(key.source);
             NativeImage decoded = NativeImage.read(stream);
             NativeImage image = corpseCopy(decoded)) {
            long size = (long) image.getWidth() * image.getHeight() * 4;
            byte[] mask = CorpseBloodPattern.mask(image.getWidth(), image.getHeight(),
                    key.variant, key.playerSkin);
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int alpha = mask[y * image.getWidth() + x] & 255;
                    if (alpha != 0) image.setPixelRGBA(x, y,
                            CorpseBloodPattern.stain(image.getPixelRGBA(x, y), alpha));
                }
            }
            ResourceLocation location = new ResourceLocation("examplemod", "corpse_blood/"
                    + (key.playerSkin ? "skin/" : "mesh/") + key.variant + "/"
                    + key.source.getNamespace() + "/" + key.source.getPath());
            // Baked pixels never change. Keep the GPU texture and close the native image after upload.
            var texture = new AbstractTexture() {
                @Override public void load(ResourceManager resources) { }
            };
            try {
                TextureUtil.prepareImage(texture.getId(), image.getWidth(), image.getHeight());
                image.upload(0, 0, 0, false);
                minecraft.getTextureManager().register(location, texture);
            } catch (RuntimeException | Error error) {
                texture.releaseId();
                throw error;
            }
            return new Entry(location, size);
        } catch (IOException | RuntimeException error) {
            LOGGER.warn("Could not prepare corpse blood texture for {}", key.source, error);
            return new Entry(key.source, 0);
        }
    }

    /** Bound corpse-only copies; living models and source assets keep their full resolution. */
    private static NativeImage corpseCopy(NativeImage source) {
        double scale = Math.min(1.0, (double) MAX_DIMENSION / Math.max(source.getWidth(), source.getHeight()));
        int width = Math.max(1, (int) (source.getWidth() * scale));
        int height = Math.max(1, (int) (source.getHeight() * scale));
        NativeImage copy = new NativeImage(width, height, false);
        try {
            if (scale == 1.0) copy.copyFrom(source);
            else source.resizeSubRectTo(0, 0, source.getWidth(), source.getHeight(), copy);
            return copy;
        } catch (RuntimeException | Error error) {
            copy.close();
            throw error;
        }
    }

    /** Called after the frame has finished, when no buffered draw can reference an evicted texture. */
    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.END) trimAfterFrame();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        invalidateAll();
    }

    public static void trimAfterFrame() {
        CACHE.endFrame();
    }

    public static void invalidateAll() {
        CACHE.clear();
    }
}
