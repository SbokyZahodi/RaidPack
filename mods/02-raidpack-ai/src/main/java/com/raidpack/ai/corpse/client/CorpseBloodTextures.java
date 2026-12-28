package com.raidpack.ai.corpse.client;

import com.raidpack.ai.corpse.CorpseBloodPattern;
import com.raidpack.ai.corpse.CorpseTextureCache;
import com.raidpack.ai.mutant.client.MutantTextureFilter;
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
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Optional;

/** Reuses baked blood textures across bodies without adding another geometry pass. */
@Mod.EventBusSubscriber(modid = "raidpack", value = Dist.CLIENT)
public final class CorpseBloodTextures {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long MAX_BYTES = 128L * 1024 * 1024;
    private static final int MAX_DIMENSION = 1024;
    private static final long IDLE_NANOS = 30_000_000_000L;
    private record Key(ResourceLocation source, int variant, boolean playerSkin) { }
    private record Entry(ResourceLocation location, long size) { }
    private static volatile boolean oculusPbrChecked;
    private static final CorpseTextureCache<Key, Entry> CACHE = new CorpseTextureCache<>(
            MAX_BYTES, (long) MAX_DIMENSION * MAX_DIMENSION * 4, IDLE_NANOS, System::nanoTime, Entry::size,
            entry -> {
                if (entry.size() != 0) Minecraft.getInstance().getTextureManager().release(entry.location());
            });

    /** Named texture subclass so Oculus PBRTextureLoaderRegistry can attach matching _n/_s maps. */
    static final class CorpseBakedTexture extends AbstractTexture {
        final ResourceLocation source;
        final int variant;
        final boolean playerSkin;
        final int width;
        final int height;

        CorpseBakedTexture(ResourceLocation source, int variant, boolean playerSkin, int width, int height) {
            this.source = source;
            this.variant = variant;
            this.playerSkin = playerSkin;
            this.width = width;
            this.height = height;
        }

        @Override public void load(ResourceManager resources) { }
    }

    private static final class UploadedPbrTexture extends AbstractTexture {
        @Override public void load(ResourceManager resources) { }
    }

    private CorpseBloodTextures() { }

    public static ResourceLocation texture(ResourceLocation source, int variant, boolean playerSkin) {
        if (variant < 0) return source; // Living meshes always retain their original texture.
        Key key = new Key(source, Math.floorMod(variant, CorpseBloodPattern.VARIANTS), playerSkin);
        Entry entry = CACHE.getOrCreate(key, () -> bake(key));
        return entry == null ? source : entry.location();
    }

    private static Entry bake(Key key) {
        ensureOculusPbrLoaderRegistered();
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
            ResourceLocation location = new ResourceLocation("raidpack", "corpse_blood/"
                    + (key.playerSkin ? "skin/" : "mesh/") + key.variant + "/"
                    + key.source.getNamespace() + "/" + key.source.getPath());
            // Baked pixels never change. Keep the GPU texture and close the native image after upload.
            var texture = new CorpseBakedTexture(key.source, key.variant, key.playerSkin,
                    image.getWidth(), image.getHeight());
            try {
                int glId = texture.getId();
                MutantTextureFilter.invalidate(glId);
                TextureUtil.prepareImage(glId, image.getWidth(), image.getHeight());
                image.upload(0, 0, 0, false);
                if (!key.playerSkin) {
                    MutantTextureFilter.prepareTextureId(glId, MutantTextureFilter.isCutoutDetail(key.source));
                }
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

    /**
     * Registers a reflection-bridged Oculus PBRTextureLoader for {@link CorpseBakedTexture}
     * so dead mutants and NPCs retain their source _n/_s maps and gain wet-gloss fresh blood.
     */
    private static void ensureOculusPbrLoaderRegistered() {
        if (oculusPbrChecked) return;
        oculusPbrChecked = true;
        try {
            ClassLoader cl = CorpseBloodTextures.class.getClassLoader();
            Class<?> registryClass = Class.forName("net.irisshaders.iris.texture.pbr.loader.PBRTextureLoaderRegistry", false, cl);
            Class<?> loaderInterface = Class.forName("net.irisshaders.iris.texture.pbr.loader.PBRTextureLoader", false, cl);
            Class<?> consumerInterface = Class.forName("net.irisshaders.iris.texture.pbr.loader.PBRTextureLoader$PBRTextureConsumer", false, cl);
            Object registry = registryClass.getField("INSTANCE").get(null);
            Method registerMethod = registryClass.getMethod("register", Class.class, loaderInterface);
            Method acceptNormal = consumerInterface.getMethod("acceptNormalTexture", AbstractTexture.class);
            Method acceptSpecular = consumerInterface.getMethod("acceptSpecularTexture", AbstractTexture.class);

            Object proxyLoader = Proxy.newProxyInstance(cl, new Class<?>[]{loaderInterface}, (proxy, method, args) -> {
                if ("load".equals(method.getName()) && args != null && args.length == 3
                        && args[0] instanceof CorpseBakedTexture corpseTex
                        && args[1] instanceof ResourceManager resources
                        && args[2] != null) {
                    loadCorpsePbrTextures(corpseTex, resources, args[2], acceptNormal, acceptSpecular);
                }
                return null;
            });
            registerMethod.invoke(registry, CorpseBakedTexture.class, proxyLoader);
            LOGGER.info("Registered Oculus PBR loader for RaidPack corpse textures");
        } catch (ClassNotFoundException ignored) {
            // Oculus not installed: no PBR maps to bind.
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            LOGGER.warn("Could not register Oculus PBR loader for corpse textures", error);
        }
    }

    private static void loadCorpsePbrTextures(CorpseBakedTexture corpseTex, ResourceManager resources,
                                              Object consumer, Method acceptNormal, Method acceptSpecular) {
        // 1. Forward source _n.png (if present) so corpses keep full muscle/wrinkle/AO relief.
        ResourceLocation normalLoc = withPbrSuffix(corpseTex.source, "_n");
        Optional<net.minecraft.server.packs.resources.Resource> normalRes = resources.getResource(normalLoc);
        if (normalRes.isPresent()) {
            try (InputStream stream = normalRes.get().open();
                 NativeImage decoded = NativeImage.read(stream);
                 NativeImage copy = corpseCopy(decoded)) {
                AbstractTexture normalTex = uploadPbrImage(copy);
                try {
                    acceptNormal.invoke(consumer, normalTex);
                } catch (Throwable error) {
                    normalTex.releaseId();
                    throw error;
                }
            } catch (Throwable error) {
                LOGGER.debug("Could not load corpse normal map {}", normalLoc, error);
            }
        }

        // 2. Load source _s.png (or start from dry matte base) and stamp wet fresh blood stains.
        ResourceLocation specLoc = withPbrSuffix(corpseTex.source, "_s");
        Optional<net.minecraft.server.packs.resources.Resource> specRes = resources.getResource(specLoc);
        try (NativeImage specImg = loadOrCreateSpecular(specRes, corpseTex.width, corpseTex.height)) {
            byte[] mask = CorpseBloodPattern.mask(specImg.getWidth(), specImg.getHeight(),
                    corpseTex.variant, corpseTex.playerSkin);
            for (int y = 0; y < specImg.getHeight(); y++) {
                for (int x = 0; x < specImg.getWidth(); x++) {
                    int alpha = mask[y * specImg.getWidth() + x] & 255;
                    int orig = specImg.getPixelRGBA(x, y);
                    int updated = CorpseBloodPattern.stainSpecular(orig, alpha);
                    if (updated != orig) specImg.setPixelRGBA(x, y, updated);
                }
            }
            AbstractTexture specTex = uploadPbrImage(specImg);
            try {
                acceptSpecular.invoke(consumer, specTex);
            } catch (Throwable error) {
                specTex.releaseId();
                throw error;
            }
        } catch (Throwable error) {
            LOGGER.debug("Could not prepare corpse specular map for {}", corpseTex.source, error);
        }
    }

    private static NativeImage loadOrCreateSpecular(Optional<net.minecraft.server.packs.resources.Resource> specRes,
                                                    int width, int height) throws IOException {
        if (specRes.isPresent()) {
            try (InputStream stream = specRes.get().open();
                 NativeImage decoded = NativeImage.read(stream)) {
                return corpseCopy(decoded);
            }
        }
        NativeImage dry = new NativeImage(width, height, false);
        dry.fillRect(0, 0, width, height, CorpseBloodPattern.DRY_SPECULAR_ABGR);
        return dry;
    }

    private static AbstractTexture uploadPbrImage(NativeImage image) {
        UploadedPbrTexture texture = new UploadedPbrTexture();
        try {
            int glId = texture.getId();
            MutantTextureFilter.invalidate(glId);
            TextureUtil.prepareImage(glId, image.getWidth(), image.getHeight());
            image.upload(0, 0, 0, false);
            MutantTextureFilter.prepareTextureId(glId, false);
            return texture;
        } catch (RuntimeException | Error error) {
            texture.releaseId();
            throw error;
        }
    }

    private static ResourceLocation withPbrSuffix(ResourceLocation source, String suffix) {
        return new ResourceLocation(source.getNamespace(),
                CorpseBloodPattern.appendPbrSuffix(source.getPath(), suffix));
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
        MutantTextureFilter.invalidateAll();
    }
}
