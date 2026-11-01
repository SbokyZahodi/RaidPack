package com.example.examplemod.ai.corpse.client;

import com.example.examplemod.ai.corpse.CorpseBloodPattern;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Iterator;
import java.util.Map;

/** Reuses baked blood textures across bodies without adding another geometry pass. */
@Mod.EventBusSubscriber(modid = "examplemod", value = Dist.CLIENT)
public final class CorpseBloodTextures {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long MAX_BYTES = 128L * 1024 * 1024;
    private record Key(ResourceLocation source, int variant, boolean playerSkin) { }
    private record Entry(ResourceLocation location, long size) { }
    private static final Map<Key, Entry> CACHE = new LinkedHashMap<>(16, 0.75F, true);
    private static long bytes;

    private CorpseBloodTextures() { }

    public static ResourceLocation texture(ResourceLocation source, int variant, boolean playerSkin) {
        if (variant < 0) return source; // Living meshes always retain their original texture.
        return CACHE.computeIfAbsent(new Key(source, Math.floorMod(variant, CorpseBloodPattern.VARIANTS),
                playerSkin), CorpseBloodTextures::bake).location();
    }

    private static Entry bake(Key key) {
        var minecraft = Minecraft.getInstance();
        try (var stream = minecraft.getResourceManager().open(key.source);
             NativeImage image = NativeImage.read(stream)) {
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
            // TextureManager owns the copy; try-with-resources closes the decoded image.
            NativeImage copy = new NativeImage(image.getWidth(), image.getHeight(), false);
            copy.copyFrom(image);
            ResourceLocation location = new ResourceLocation("examplemod", "corpse_blood/"
                    + (key.playerSkin ? "skin/" : "mesh/") + key.variant + "/"
                    + key.source.getNamespace() + "/" + key.source.getPath());
            minecraft.getTextureManager().register(location, new DynamicTexture(copy));
            bytes += size;
            return new Entry(location, size);
        } catch (IOException | RuntimeException error) {
            LOGGER.warn("Could not prepare corpse blood texture for {}", key.source, error);
            return new Entry(key.source, 0);
        }
    }

    /** Called after the frame has finished, when no buffered draw can reference an evicted texture. */
    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.END) trimAfterFrame();
    }

    public static void trimAfterFrame() {
        if (bytes <= MAX_BYTES) return;
        var textures = Minecraft.getInstance().getTextureManager();
        Iterator<Entry> entries = CACHE.values().iterator();
        while (bytes > MAX_BYTES && entries.hasNext()) {
            Entry entry = entries.next();
            entries.remove();
            if (entry.size() != 0) {
                textures.release(entry.location());
                bytes -= entry.size();
            }
        }
    }

    public static void invalidateAll() {
        var textures = Minecraft.getInstance().getTextureManager();
        CACHE.forEach((key, entry) -> {
            if (entry.size() != 0) textures.release(entry.location());
        });
        CACHE.clear();
        bytes = 0;
    }
}
