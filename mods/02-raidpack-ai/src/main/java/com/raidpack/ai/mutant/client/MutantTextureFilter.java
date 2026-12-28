package com.raidpack.ai.mutant.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.EXTTextureFilterAnisotropic;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Generates GPU mipmaps and enables trilinear + anisotropic filtering on high-resolution
 * mutant textures (and their Oculus labPBR _n/_s companions) to eliminate subpixel shimmer
 * and white specular aliasing sparkles under sunlight and motion.
 */
public final class MutantTextureFilter {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<Integer> PREPARED_IDS = ConcurrentHashMap.newKeySet();

    private static volatile boolean oculusResolved;
    private static Object pbrManagerInstance;
    private static Method getHolderMethod;
    private static Method normalTextureMethod;
    private static Method specularTextureMethod;

    private MutantTextureFilter() { }

    public static void invalidateAll() {
        PREPARED_IDS.clear();
    }

    public static void invalidate(int glId) {
        if (glId > 0) PREPARED_IDS.remove(glId);
    }

    public static boolean isCutoutDetail(ResourceLocation location) {
        if (location == null) return false;
        String path = location.getPath();
        return path.endsWith("_fur.png") || path.endsWith("_teeth.png");
    }

    /** Prepares the diffuse mutant texture with mipmaps before RenderType binds it with (blur=true, mipmap=true). */
    public static void prepareBeforeBind(ResourceLocation location) {
        if (location == null || !RenderSystem.isOnRenderThread()) return;
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(location);
        if (texture == null) return;
        int id = texture.getId();
        if (id > 0 && !PREPARED_IDS.contains(id)) {
            prepareTextureId(id, isCutoutDetail(location));
        }
    }

    /**
     * After Oculus binds a mutant texture, ensures its paired labPBR _n.png and _s.png
     * textures also have GPU mipmaps + trilinear + anisotropic filtering instead of GL_NEAREST.
     */
    public static void preparePbrAfterBind(ResourceLocation location) {
        if (location == null || !RenderSystem.isOnRenderThread()) return;
        resolveOculusPbr();
        if (pbrManagerInstance == null || getHolderMethod == null) return;
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(location);
        if (texture == null) return;
        int diffuseId = texture.getId();
        if (diffuseId <= 0) return;
        try {
            Object holder = getHolderMethod.invoke(pbrManagerInstance, diffuseId);
            if (holder == null) return;
            Object normObj = normalTextureMethod.invoke(holder);
            if (normObj instanceof AbstractTexture normTex) {
                int normId = normTex.getId();
                if (normId > 0 && !PREPARED_IDS.contains(normId)) {
                    prepareTextureId(normId, false);
                }
            }
            Object specObj = specularTextureMethod.invoke(holder);
            if (specObj instanceof AbstractTexture specTex) {
                int specId = specTex.getId();
                if (specId > 0 && !PREPARED_IDS.contains(specId)) {
                    prepareTextureId(specId, false);
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            LOGGER.debug("Skipping Oculus PBR mipmap setup for {}", location, error);
        }
    }

    /** Generates mipmaps and enables trilinear + up to 8x anisotropic filtering on a 2D GL texture. */
    public static void prepareTextureId(int glId, boolean cutoutDetail) {
        if (glId <= 0 || !RenderSystem.isOnRenderThread() || !GL.getCapabilities().OpenGL30) return;
        int prevBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, glId);
            int width = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
            int height = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
            if (width <= 0 || height <= 0) return;
            // Skip 1x1 Oculus fallback placeholders and crisp 64x64 pixel-art skins.
            if (Math.max(width, height) < 128) {
                PREPARED_IDS.add(glId);
                return;
            }
            int fullLevels = 31 - Integer.numberOfLeadingZeros(Math.max(width, height));
            int maxLevel = cutoutDetail ? Math.min(fullLevels, 3) : Math.min(fullLevels, 7);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, maxLevel);
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            if (GL.getCapabilities().GL_EXT_texture_filter_anisotropic) {
                float maxAniso = GL11.glGetFloat(EXTTextureFilterAnisotropic.GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT);
                GL11.glTexParameterf(GL11.GL_TEXTURE_2D,
                        EXTTextureFilterAnisotropic.GL_TEXTURE_MAX_ANISOTROPY_EXT,
                        Math.min(8.0F, Math.max(1.0F, maxAniso)));
            }
            PREPARED_IDS.add(glId);
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevBinding);
        }
    }

    private static void resolveOculusPbr() {
        if (oculusResolved) return;
        oculusResolved = true;
        try {
            ClassLoader cl = MutantTextureFilter.class.getClassLoader();
            Class<?> managerClass = Class.forName("net.irisshaders.iris.texture.pbr.PBRTextureManager", false, cl);
            Class<?> holderClass = Class.forName("net.irisshaders.iris.texture.pbr.PBRTextureHolder", false, cl);
            pbrManagerInstance = managerClass.getField("INSTANCE").get(null);
            getHolderMethod = managerClass.getMethod("getOrLoadHolder", int.class);
            normalTextureMethod = holderClass.getMethod("normalTexture");
            specularTextureMethod = holderClass.getMethod("specularTexture");
        } catch (ClassNotFoundException ignored) {
            // Oculus not installed.
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            LOGGER.debug("Could not resolve Oculus PBRTextureManager for mipmap filtering", error);
        }
    }
}
