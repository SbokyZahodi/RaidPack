package com.raidpack.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.logging.LogUtils;
import com.raidpack.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Caches fresh scarlet blood textures for dying players:
 * - baked scarlet copies of resource-pack suit/armor textures;
 * - standalone 64x64 scarlet overlay textures for any player skin (including dynamic skins).
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class PlayerDeathBloodTextures {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_DIMENSION = 1024;

    private record ArmorKey(ResourceLocation source, int variant) { }

    private static final Map<ArmorKey, ResourceLocation> ARMOR_CACHE = new ConcurrentHashMap<>();
    private static final Map<Integer, ResourceLocation> SKIN_OVERLAY_CACHE = new ConcurrentHashMap<>();

    private PlayerDeathBloodTextures() {
    }

    /** Returns a cached scarlet-stained copy of an armor/suit texture, falling back to {@code source}. */
    public static ResourceLocation armorTexture(ResourceLocation source, int variant) {
        if (source == null) {
            return null;
        }
        int safeVariant = Math.floorMod(variant, PlayerDeathBloodPattern.VARIANTS);
        return ARMOR_CACHE.computeIfAbsent(new ArmorKey(source, safeVariant), PlayerDeathBloodTextures::bakeArmor);
    }

    /** Returns a cached 64x64 transparent scarlet blood overlay for player skin UV layout. */
    public static ResourceLocation skinOverlay(int variant) {
        int safeVariant = Math.floorMod(variant, PlayerDeathBloodPattern.VARIANTS);
        return SKIN_OVERLAY_CACHE.computeIfAbsent(safeVariant, PlayerDeathBloodTextures::bakeSkinOverlay);
    }

    private static ResourceLocation bakeArmor(ArmorKey key) {
        Minecraft minecraft = Minecraft.getInstance();
        try (var stream = minecraft.getResourceManager().open(key.source);
             NativeImage decoded = NativeImage.read(stream);
             NativeImage image = boundedCopy(decoded)) {
            byte[] mask = PlayerDeathBloodPattern.mask(image.getWidth(), image.getHeight(), key.variant, false);
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int alpha = mask[y * image.getWidth() + x] & 255;
                    if (alpha != 0) {
                        image.setPixelRGBA(x, y, PlayerDeathBloodPattern.stainScarlet(image.getPixelRGBA(x, y), alpha));
                    }
                }
            }
            ResourceLocation location = new ResourceLocation(ExampleMod.MODID,
                    "player_death_blood/armor/" + key.variant + "/"
                            + key.source.getNamespace() + "/" + key.source.getPath());
            uploadTexture(minecraft, location, image);
            return location;
        } catch (IOException | RuntimeException error) {
            LOGGER.warn("Could not bake scarlet player death blood texture for {}", key.source, error);
            return key.source;
        }
    }

    private static ResourceLocation bakeSkinOverlay(int variant) {
        Minecraft minecraft = Minecraft.getInstance();
        int size = 64;
        try (NativeImage image = new NativeImage(size, size, true)) {
            byte[] mask = PlayerDeathBloodPattern.mask(size, size, variant, true);
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    int alpha = mask[y * size + x] & 255;
                    image.setPixelRGBA(x, y, PlayerDeathBloodPattern.overlayScarlet(x, y, alpha, variant));
                }
            }
            ResourceLocation location = new ResourceLocation(ExampleMod.MODID,
                    "player_death_blood/skin_overlay/" + variant);
            uploadTexture(minecraft, location, image);
            return location;
        } catch (RuntimeException error) {
            LOGGER.warn("Could not bake scarlet player skin overlay {}", variant, error);
            return new ResourceLocation("minecraft", "textures/misc/white.png");
        }
    }

    private static void uploadTexture(Minecraft minecraft, ResourceLocation location, NativeImage image) {
        AbstractTexture texture = new AbstractTexture() {
            @Override
            public void load(ResourceManager resources) {
            }
        };
        try {
            TextureUtil.prepareImage(texture.getId(), image.getWidth(), image.getHeight());
            image.upload(0, 0, 0, false);
            minecraft.getTextureManager().register(location, texture);
        } catch (RuntimeException | Error error) {
            texture.releaseId();
            throw error;
        }
    }

    private static NativeImage boundedCopy(NativeImage source) {
        double scale = Math.min(1.0D, (double) MAX_DIMENSION / Math.max(source.getWidth(), source.getHeight()));
        int width = Math.max(1, (int) (source.getWidth() * scale));
        int height = Math.max(1, (int) (source.getHeight() * scale));
        NativeImage copy = new NativeImage(width, height, false);
        try {
            if (scale == 1.0D) {
                copy.copyFrom(source);
            } else {
                source.resizeSubRectTo(0, 0, source.getWidth(), source.getHeight(), copy);
            }
            return copy;
        } catch (RuntimeException | Error error) {
            copy.close();
            throw error;
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        Minecraft minecraft = Minecraft.getInstance();
        for (ResourceLocation loc : ARMOR_CACHE.values()) {
            minecraft.getTextureManager().release(loc);
        }
        ARMOR_CACHE.clear();
        for (ResourceLocation loc : SKIN_OVERLAY_CACHE.values()) {
            minecraft.getTextureManager().release(loc);
        }
        SKIN_OVERLAY_CACHE.clear();
    }
}
